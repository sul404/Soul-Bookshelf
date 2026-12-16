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

    fun writeToFolder(tree: Uri, shelves: List<Shelf>, order: FileOrder, password: String): BackupReport {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val name = "Bookshelf-${System.currentTimeMillis()}.soulbooks"
        active()
        val uri = DocumentsContract.createDocument(resolver, parent, "application/octet-stream", name)
            ?: throw IOException("Cannot create archive")
        return writeDocument(uri, shelves, order, password, displayName(parent, tree.lastPathSegment.orEmpty()), name)
    }

    // Only pass a newly created document. Never remove an existing library file.
    fun writeDocument(uri: Uri, shelves: List<Shelf>, order: FileOrder, password: String,
                      location: String, name: String): BackupReport {
        var closed = false
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val output = resolver.openOutputStream(uri, "w") ?: throw IOException("Cannot write archive")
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

    fun write(shelves: List<Shelf>, order: FileOrder, output: OutputStream, password: String): BackupReport {
        val skipped = mutableListOf<String>()
        var saved = 0
        val total = shelves.sumOf { it.books.size }
        var index = 0
        progress(BackupProgress("Preparing encrypted backup"))
        ArchiveCipher.write(output, password, active) { encrypted ->
            ZipOutputStream(encrypted).use { zip ->
                val assets = JSONObject()
                val entries = JSONObject()
                val cached = mutableMapOf<String,String>()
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
                fun add(key: String, level: Int = 1, open: () -> InputStream): String? {
                    cached[key]?.let { return it }
                    val input = try { open() } catch (_: IOException) { return null } catch (_: SecurityException) { return null }
                    val entry = "data-${serial++}"
                    val digest = MessageDigest.getInstance("SHA-256")
                    val size = length(input)
                    var count = 0L
                    input.use {
                        zip.setLevel(level)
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
                            val document = add(b.uri,9) { note(id).inputStream() }
                            if (document == null) { skipped.add(b.name); return@book null }
                            info.put("note",document)
                            val pictures = JSONObject()
                            File(ctx.filesDir,"note-images/$id").listFiles()?.filter { it.extension=="jpg" }?.forEach { f ->
                                val image = add(f.path) { f.inputStream() }
                                if (image == null) skipped.add("${b.name} (image)") else pictures.put(f.name,image)
                            }
                            info.put("pictures",pictures)
                        } else {
                            val pdf = add(b.uri) { read(b.uri) }
                            if (pdf == null) { skipped.add(b.name); return@book null }
                            info.put("pdf",pdf)
                            if (b.sourceUri != b.uri && !b.sourceUri.startsWith("soul-images:")) {
                                val original = add(b.sourceUri, 6) { read(b.sourceUri) }
                                if (original != null) info.put("original",original)
                                else skipped.add("${b.name} (original only, reading copy saved)")
                            }
                        }
                        assets.put(b.uri,info)
                        saved++
                        b
                    }
                    if (books.isEmpty()) null else shelf.copy(books=books,folder=null,
                        lastBook=shelf.lastBook?.takeIf { u -> books.any { it.uri == u } })
                }
                if (saved == 0) throw NoBooksAvailable(skipped)
                progress(BackupProgress("Finishing backup", 1f))
                zip.setLevel(9)
                zip.putNextEntry(ZipEntry("library"))
                zip.write(JSONObject().put("order",order.name).put("assets",assets).put("entries",entries)
                    .put("shelves",store.encode(portable)).toString().toByteArray())
                zip.closeEntry()
            }
        }
        return BackupReport(saved,skipped)
    }
    fun restore(current: List<Shelf>, input: InputStream, password: String): Pair<List<Shelf>,FileOrder> {
        val file = temp()
        val created = mutableListOf<File>()
        try {
            progress(BackupProgress("Decrypting archive"))
            file.outputStream().buffered().use { ArchiveCipher.decrypt(input,it,password,active) }
            progress(BackupProgress("Checking existing books"))
            return ZipFile(file).use { zip ->
                fun stream(name: String) = zip.getInputStream(requireNotNull(zip.getEntry(name)))
                val bytes = ByteArrayOutputStream()
                copy(stream("library"),bytes,32L*1024*1024)
                val data = JSONObject(bytes.toString("UTF-8"))
                val incoming = store.decode(data.getString("shelves"))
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
                val singles = mutableSetOf<String>()
                val membership = mutableMapOf<String, MutableSet<String>>()
                for (item in current) {
                    val hashes = membership.getOrPut(item.id) { mutableSetOf() }
                    for (book in item.books) identify(book)?.let { hash ->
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
                    target.outputStream().use { check(copy(stream(entry),it,zip.getEntry(entry).size) == hash) }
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
