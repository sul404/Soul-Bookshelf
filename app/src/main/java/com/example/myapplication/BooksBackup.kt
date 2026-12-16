package com.example.myapplication

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.*
import java.security.*
import java.util.UUID
import java.util.zip.*
import javax.crypto.*
import javax.crypto.spec.*
import org.json.JSONObject

// Independently authenticated records keep memory bounded even on older Android providers.
internal object ArchiveCipher {
    private fun key(password: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, 310000, 256)
        return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded, "AES")
    }
    private fun cipher(secret: SecretKeySpec, index: Long, mode: Int): Cipher {
        val nonce = java.nio.ByteBuffer.allocate(12).putInt(1).putLong(index).array()
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, secret, GCMParameterSpec(128, nonce))
        }
    }

    // Keep the original record layout, but emit encrypted blocks as ZIP produces them.
    fun write(output: OutputStream, password: String, active: () -> Unit, body: (OutputStream) -> Unit) {
        val dst = DataOutputStream(output)
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val secret = key(password, salt)
        active()
        dst.writeUTF("SoulBookshelf/1")
        dst.write(salt)
        var index = 0L
        fun record(bytes: ByteArray, offset: Int, length: Int) {
            active()
            val encrypted = cipher(secret, index++, Cipher.ENCRYPT_MODE).doFinal(bytes, offset, length)
            dst.writeInt(encrypted.size)
            dst.write(encrypted)
        }
        val records = object : OutputStream() {
            override fun write(b: Int) = record(byteArrayOf(b.toByte()), 0, 1)
            override fun write(bytes: ByteArray, off: Int, len: Int) {
                var pos = off
                while (pos < off + len) {
                    val n = minOf(262144, off + len - pos)
                    record(bytes, pos, n)
                    pos += n
                }
            }
        }
        // The ZIP writer may close its stream. Never flush an already closed stream.
        BufferedOutputStream(records, 262144).use(body)
        record(ByteArray(0), 0, 0)
        dst.flush()
    }

    fun decrypt(input: InputStream, output: OutputStream, password: String, active: () -> Unit) {
        val src = DataInputStream(input)
        require(src.readUTF() == "SoulBookshelf/1")
        val salt = ByteArray(16)
        src.readFully(salt)
        val secret = key(password, salt)
        var index = 0L
        while (true) {
            active()
            val n = src.readInt()
            require(n in 16..262160)
            val bytes = ByteArray(n)
            src.readFully(bytes)
            val data = cipher(secret, index++, Cipher.DECRYPT_MODE).doFinal(bytes)
            if (data.isEmpty()) { require(src.read() == -1); break }
            output.write(data)
        }
        output.flush()
    }
}

internal class PasswordRequired : IOException("Encrypted backup")

// Reduce calls into the deflater for large, already-compressed books.
private class BookZip(output: OutputStream) : ZipOutputStream(output) {
    init { buf = ByteArray(65536) }
}

private class CountingSink(private val output: OutputStream) : OutputStream() {
    var bytes = 0L
        private set
    override fun write(b: Int) { output.write(b); bytes++ }
    override fun write(b: ByteArray, off: Int, len: Int) { output.write(b,off,len); bytes += len }
    override fun flush() = output.flush()
    override fun close() = output.close()
}

internal data class BackupProgress(val stage: String, val fraction: Float? = null, val detail: String = "")
internal data class BackupReport(val saved: Int, val skipped: List<String>, val name: String = "", val location: String = "")
internal class NoBooksAvailable(val missing: List<String>) : IOException("No readable books")
internal fun Shelf.resetReading(ids: Set<String>): Shelf {
    val remaining = books.filter { it.uri !in ids && (it.seen.isNotEmpty() || it.page > 0 || it.offset > 0) }
    val resume = if (lastBook in ids) remaining.firstOrNull()?.uri else lastBook
    return copy(lastBook = resume, lastRead = if (resume == null) 0 else lastRead,
        books = books.map { if (it.uri in ids) it.copy(page=0,part=0,offset=0f,seen=emptySet(),endReached=false) else it })
}

internal class BooksBackup(private val ctx: Context, private val progress: (BackupProgress) -> Unit = {}, private val active: () -> Unit = {}) {
    private val store = LibraryStore(ctx)
    private val resolver = ctx.contentResolver
    private val buffer = ByteArray(65536)
    private fun copy(input: InputStream, output: OutputStream?, limit: Long = Long.MAX_VALUE, onBytes: ((Long) -> Unit)? = null): String {
        val digest = MessageDigest.getInstance("SHA-256")
        var size = 0L
        input.use {
            while (true) {
                active()
                val n = it.read(buffer)
                if (n < 0) break
                size += n; require(size <= limit)
                digest.update(buffer,0,n); output?.write(buffer,0,n)
                onBytes?.invoke(size)
            }
        }
        return hex(digest)
    }
    private fun read(uri: String) = resolver.openInputStream(Uri.parse(uri)) ?: throw FileNotFoundException("Missing file")
    private fun note(id: String) = File(ctx.filesDir,"personal-books/$id.json")
    private fun temp() = File.createTempFile("books-", ".tmp",ctx.cacheDir)
    private fun length(input: InputStream): Long? = runCatching {
        (input as? FileInputStream)?.channel?.size()?.takeIf { it > 0 }
    }.getOrNull()

    private fun displayName(uri: Uri, fallback: String): String = runCatching {
        resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull() ?: fallback

    fun writeToFolder(tree: Uri, shelves: List<Shelf>, order: FileOrder, password: String?): BackupReport {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val ext = if (password == null) "zip" else "soulbooks"
        val name = "Bookshelf-${System.currentTimeMillis()}.$ext"
        val mime = if (password == null) "application/zip" else "application/octet-stream"
        active()
        val uri = DocumentsContract.createDocument(resolver, parent, mime, name)
            ?: throw IOException("Cannot create archive")
        return writeDocument(uri, shelves, order, password, displayName(parent, tree.lastPathSegment.orEmpty()), name)
    }

    // Only pass a newly created document. Never remove an existing library file.
    fun writeDocument(uri: Uri, shelves: List<Shelf>, order: FileOrder, password: String?,
                      location: String, name: String): BackupReport {
        var closed = false
        try {
            val output = resolver.openOutputStream(uri, "w") ?: throw IOException("Cannot write archive")
            if (password == null) {
                val sink = CountingSink(output.buffered(131072))
                val report = sink.use { write(shelves, order, it, null) }
                closed = true
                // A size query catches short local writes without re-reading gigabytes.
                val length = runCatching {
                    resolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use {
                        if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
                    }
                }.getOrNull()
                if (length != null && length >= 0 && length != sink.bytes) {
                    val actual = runCatching { resolver.openFileDescriptor(uri,"r")?.use { it.statSize } }.getOrNull()
                    if (actual != sink.bytes) {
                        // Keep a file if a remote provider cannot confirm its final length.
                        closed = actual == null || actual < 0
                        throw EOFException("Saved data is incomplete")
                    }
                }
                return report.copy(name = displayName(uri, name), location = location)
            }
            val digest = MessageDigest.getInstance("SHA-256")
            val report = DigestOutputStream(output.buffered(65536), digest).use {
                write(shelves, order, it, password)
            }
            val expected = hex(digest)
            closed = true
            val actualName = displayName(uri, name)
            progress(BackupProgress("Verifying backup", detail = actualName))
            val input = read(uri.toString())
            val length = length(input)
            var lastUpdate = 0L
            val actual = copy(input, null) { bytes ->
                val now = System.nanoTime()
                if (now - lastUpdate > 180_000_000L) {
                    progress(BackupProgress("Verifying backup", length?.let { (bytes.toFloat()/it).coerceAtMost(1f) },
                        "$actualName\n${bytes / 1048576} MB checked"))
                    lastUpdate = now
                }
            }
            if (actual != expected) {
                closed = false
                throw EOFException("Saved data is incomplete")
            }
            return report.copy(name = actualName, location = location)
        } catch (e: Exception) {
            if (!closed) runCatching { DocumentsContract.deleteDocument(resolver, uri) }
            throw e
        }
    }

    private fun hex(digest: MessageDigest) = java.math.BigInteger(1,digest.digest()).toString(16).padStart(64,'0')

    fun write(shelves: List<Shelf>, order: FileOrder, output: OutputStream, password: String?): BackupReport {
        val skipped = mutableListOf<String>()
        var saved = 0
        val total = shelves.sumOf { it.books.size }
        var index = 0
        val fast = password == null
        progress(BackupProgress(if (fast) "Preparing ZIP" else "Preparing encrypted backup"))
        fun pack(destination: OutputStream) {
            BookZip(destination).use { zip ->
                val assets = JSONObject()
                val entries = JSONObject()
                val cached = mutableMapOf<String,String>()
                val aliases = mutableMapOf<String,String>()
                var serial = 0
                var currentName = ""
                var written = 0L
                var lastUpdate = 0L
                fun update(force: Boolean = false, part: Float = 0f) {
                    val now = System.nanoTime()
                    if (force || now - lastUpdate > 180_000_000L) {
                        progress(BackupProgress("Backing up $index of $total", (index-1 + part)/total,
                            "$currentName\n${written / 1048576} MB read"))
                        lastUpdate = now
                    }
                }
                // Only source failures may be skipped. Destination failures must abort the archive.
                fun add(key: String, ext: String, level: Int = 1, open: () -> InputStream): String? {
                    cached[key]?.let { return it }
                    val input = try { open() } catch (_: IOException) { return null } catch (_: SecurityException) { return null }
                    val entry = if (fast) "books/${++serial}.$ext" else "data-${serial++}"
                    val digest = MessageDigest.getInstance("SHA-256")
                    val size = length(input)
                    var count = 0L
                    input.use {
                        zip.setLevel(if (!fast) level else when (ext) {
                            "json", "txt", "html", "htm", "xhtml", "fb2", "bmp" -> Deflater.BEST_SPEED
                            else -> Deflater.NO_COMPRESSION
                        })
                        zip.putNextEntry(ZipEntry(entry))
                        try {
                            while (true) {
                                active()
                                val n = try { it.read(buffer) } catch (_: IOException) { return null } catch (_: SecurityException) { return null }
                                if (n < 0) break
                                digest.update(buffer,0,n)
                                zip.write(buffer,0,n)
                                count += n
                                written += n
                                update(part = if (size == null) 0f else (count.toFloat()/size).coerceAtMost(0.99f))
                            }
                        } finally { zip.closeEntry() }
                    }
                    if (count == 0L) return null
                    val hash = hex(digest)
                    entries.put(hash,entry)
                    cached[key] = hash
                    return hash
                }
                val portable = shelves.mapNotNull { shelf ->
                    val books = LibraryRules.sort(shelf.books,order).mapNotNull book@{ b ->
                        active()
                        currentName = b.name
                        index++
                        update(index == 1 || index == total)
                        val info = JSONObject()
                        val id = b.noteId
                        if (id != null) {
                            val document = add(b.uri,"json",9) { note(id).inputStream() }
                            if (document == null) { skipped.add(b.name); return@book null }
                            info.put("note",document)
                            val pictures = JSONObject()
                            File(ctx.filesDir,"note-images/$id").listFiles()?.filter { it.extension=="jpg" }?.forEach { f ->
                                val image = add(f.path,"jpg") { f.inputStream() }
                                if (image == null) skipped.add("${b.name} (image)") else pictures.put(f.name,image)
                            }
                            info.put("pictures",pictures)
                        } else {
                            val pdf = add(b.uri,"pdf") { read(b.uri) }
                            if (pdf == null) { skipped.add(b.name); return@book null }
                            info.put("pdf",pdf)
                            if (b.sourceUri != b.uri && !b.sourceUri.startsWith("soul-images:")) {
                                val ext = b.name.substringAfterLast('.', "").lowercase().takeIf {
                                    BookFormat.fromName(b.name) != BookFormat.UNKNOWN
                                } ?: "bin"
                                val original = add(b.sourceUri, ext, 6) { read(b.sourceUri) }
                                if (original != null) info.put("original",original)
                                else skipped.add("${b.name} (original only, reading copy saved)")
                            }
                        }
                        val key = if (fast) aliases.getOrPut(b.uri) { "book-${aliases.size + 1}" } else b.uri
                        assets.put(key,info)
                        saved++
                        if (fast) b.copy(uri=key,sourceUri=key,images=emptyList()) else b
                    }
                    if (books.isEmpty()) null else shelf.copy(books=books,folder=null,
                        lastBook=shelf.lastBook?.let { if (fast) aliases[it] else it }?.takeIf { u -> books.any { it.uri == u } })
                }
                if (saved == 0) throw NoBooksAvailable(skipped)
                progress(BackupProgress("Finishing backup", 1f))
                zip.setLevel(if (fast) Deflater.BEST_SPEED else 9)
                zip.putNextEntry(ZipEntry(if (fast) "library.json" else "library"))
                val manifest = JSONObject().put("order",order.name).put("assets",assets).put("entries",entries)
                if (fast) manifest.put("format","SoulBookshelf/1").put("shelves",store.encodeArray(portable))
                else manifest.put("shelves",store.encode(portable))
                zip.write(manifest.toString().toByteArray())
                zip.closeEntry()
            }
        }
        if (password == null) pack(output) else ArchiveCipher.write(output, password, active, ::pack)
        return BackupReport(saved,skipped)
    }
    fun restore(current: List<Shelf>, input: InputStream, password: String?): Pair<List<Shelf>,FileOrder> {
        val source = input.buffered(65536)
        source.mark(4)
        val header = DataInputStream(source).readInt()
        source.reset()
        val fast = header == 0x504b0304
        if (!fast) {
            require(header == 0x000f536f) // Length and first two bytes of writeUTF("SoulBookshelf/1")
            if (password == null) throw PasswordRequired()
        }
        val file = temp()
        val created = mutableListOf<File>()
        try {
            progress(BackupProgress(if (fast) "Opening ZIP" else "Decrypting archive"))
            file.outputStream().buffered(65536).use { output ->
                if (fast) {
                    while (true) {
                        active()
                        val n = source.read(buffer)
                        if (n < 0) break
                        output.write(buffer,0,n)
                    }
                } else ArchiveCipher.decrypt(source,output,requireNotNull(password),active)
            }
            progress(BackupProgress("Checking existing books"))
            return ZipFile(file).use { zip ->
                fun stream(name: String) = zip.getInputStream(requireNotNull(zip.getEntry(name)))
                val bytes = ByteArrayOutputStream()
                copy(stream(if (fast) "library.json" else "library"),bytes,32L*1024*1024)
                val data = JSONObject(bytes.toString("UTF-8"))
                val incoming = if (fast) {
                    require(data.getString("format") == "SoulBookshelf/1")
                    store.decodeArray(data.getJSONArray("shelves"))
                } else store.decode(data.getString("shelves"))
                val assets = data.getJSONObject("assets")
                val entries = data.optJSONObject("entries")
                val known = mutableMapOf<String,Book>()
                val result = current.toMutableList()
                fun identify(b: Book): String? {
                    active()
                    return try {
                        if (b.noteId != null) "note-"+b.noteId else {
                            val original = b.sourceUri != b.uri && !b.sourceUri.startsWith("soul-images:")
                            val source = if (original) runCatching { read(b.sourceUri) }.getOrNull() else null
                            copy(source ?: read(b.uri),null)
                        }
                    } catch (_: IOException) { null } catch (_: SecurityException) { null }
                }
                val identified = mutableMapOf<String,String>()
                val singles = mutableSetOf<String>()
                val membership = mutableMapOf<String, MutableSet<String>>()
                for (item in current) {
                    val hashes = membership.getOrPut(item.id) { mutableSetOf() }
                    for (book in item.books) (identified[book.uri] ?: identify(book))?.let { hash ->
                        identified[book.uri] = hash
                        known[hash] = book
                        hashes.add(hash)
                        if (!item.grouped) singles.add(hash)
                    }
                }
                val prior = known.keys.toSet()
                val folder = File(ctx.filesDir,"imported-books").apply { mkdirs() }
                fun extract(hash: String, target: File): String {
                    require(hash.matches(Regex("[a-f0-9]{64}")))
                    target.parentFile!!.mkdirs()
                    check(target.createNewFile()); created.add(target)
                    val entry = entries?.getString(hash) ?: hash
                    val payload = requireNotNull(zip.getEntry(entry))
                    if (fast) {
                        require(entry.startsWith("books/") && payload.size > 0)
                        // Binary entries are stored without compression. Limit expansion of text entries.
                        val limit = when (entry.substringAfterLast('.')) {
                            "json", "txt", "html", "htm", "xhtml", "fb2", "bmp" -> maxOf(file.length(), 512L*1024*1024)
                            else -> file.length()
                        }
                        require(payload.size <= limit)
                    }
                    target.outputStream().use { check(copy(stream(entry),it,payload.size) == hash) }
                    return target.toURI().toASCIIString()
                }
                for ((i,s) in incoming.withIndex()) {
                    progress(BackupProgress("Restoring ${i+1} of ${incoming.size}",i.toFloat()/incoming.size,s.name))
                    val position = result.indexOfFirst { it.id == s.id }
                    val old = result.getOrNull(position)
                    if (old != null && (!old.grouped || old.grouped != s.grouped)) continue
                    val members = membership.getOrPut(s.id) { mutableSetOf() }
                    val mapped = mutableMapOf<String,String>()
                    val additions = mutableListOf<Book>()
                    for (b in s.books) {
                        active()
                        val info = assets.getJSONObject(b.uri)
                        val id = b.noteId
                        val hash = if (id != null) "note-$id" else info.optString("original",info.getString("pdf"))
                        val existing = known[hash]
                        if (existing != null) {
                            mapped[b.uri] = existing.uri
                            // Reuse an existing file when restoring a missing membership in a collection.
                            // The same book may legitimately appear both on its own and in a group.
                            if (!members.add(hash) || (!s.grouped && hash in singles)) continue
                            val linked = if (hash in prior) existing else
                                b.copy(uri=existing.uri,sourceUri=existing.sourceUri,format=existing.format)
                            additions.add(linked)
                            if (!s.grouped) singles.add(hash)
                            continue
                        }
                        members.add(hash)
                        if (!s.grouped) singles.add(hash)
                        val restored = if (id != null) {
                            require(UUID.fromString(id).toString()==id)
                            if (note(id).exists()) {
                                if (copy(note(id).inputStream(),null) == info.getString("note")) {
                                    val local = b.copy(uri="soul-note://$id",sourceUri="soul-note://$id")
                                    additions.add(local); mapped[b.uri]=local.uri; known[hash]=local
                                }
                                continue
                            }
                            extract(info.getString("note"),note(id))
                            val pics = info.getJSONObject("pictures")
                            pics.keys().forEach { name ->
                                require(name.matches(Regex("[a-f0-9-]{36}[.]jpg")))
                                extract(pics.getString(name),File(ctx.filesDir,"note-images/$id/$name"))
                            }
                            b.copy(uri="soul-note://$id",sourceUri="soul-note://$id")
                        } else {
                            val uri = extract(info.getString("pdf"),File(folder,"${UUID.randomUUID()}.pdf"))
                            val original = if (info.has("original")) extract(hash,File(folder,"${UUID.randomUUID()}.source")) else uri
                            b.copy(uri=uri,sourceUri=original,format=BookFormat.PDF)
                        }
                        mapped[b.uri]=restored.uri; known[hash]=restored; additions.add(restored)
                    }
                    if (additions.isEmpty()) continue
                    if (old == null) result.add(s.copy(folder=null,books=additions,lastBook=mapped[s.lastBook]?.takeIf { u -> additions.any { it.uri==u } }))
                    else {
                        val pending = additions.associateBy { it.uri }.toMutableMap()
                        val merged = mutableListOf<Book>()
                        val order = mapped.values.toList()
                        val rank = order.withIndex().associate { it.value to it.index }
                        var cursor = 0
                        for (book in old.books) {
                            val index = rank[book.uri] ?: cursor
                            while (cursor < index) pending.remove(order[cursor++])?.let { merged.add(it) }
                            merged.add(book)
                        }
                        merged.addAll(pending.values)
                        result[position] = old.copy(books=merged)
                    }
                }
                result to FileOrder.valueOf(data.getString("order"))
            }
        } catch (e: Exception) { created.forEach { it.delete() }; throw e }
        finally { file.delete() }
    }
}
