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
    fun transfer(input: InputStream, output: OutputStream, password: String, encrypt: Boolean, active: () -> Unit) {
        val src = DataInputStream(input)
        val dst = DataOutputStream(output)
        val salt = ByteArray(16)
        if (encrypt) {
            SecureRandom().nextBytes(salt)
            dst.writeUTF("SoulBookshelf/1"); dst.write(salt)
        } else {
            require(src.readUTF() == "SoulBookshelf/1")
            src.readFully(salt)
        }
        val secret = key(password,salt)
        val block = ByteArray(262144)
        var index = 0L
        while (true) {
            active()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val nonce = java.nio.ByteBuffer.allocate(12).putInt(1).putLong(index++).array()
            cipher.init(if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE,secret,GCMParameterSpec(128,nonce))
            if (encrypt) {
                val n = src.read(block).coerceAtLeast(0)
                val bytes = cipher.doFinal(block,0,n)
                dst.writeInt(bytes.size); dst.write(bytes)
                if (n == 0) break
            } else {
                val n = src.readInt()
                require(n in 16..block.size+16)
                val bytes = ByteArray(n); src.readFully(bytes)
                val data = cipher.doFinal(bytes)
                if (data.isEmpty()) { require(src.read() == -1); break }
                dst.write(data)
            }
        }
        dst.flush()
    }
}

internal fun Shelf.resetReading(ids: Set<String>): Shelf {
    val remaining = books.filter { it.uri !in ids && (it.seen.isNotEmpty() || it.page > 0 || it.offset > 0) }
    val resume = if (lastBook in ids) remaining.firstOrNull()?.uri else lastBook
    return copy(lastBook = resume, lastRead = if (resume == null) 0 else lastRead,
        books = books.map { if (it.uri in ids) it.copy(page=0,part=0,offset=0f,seen=emptySet(),endReached=false) else it })
}

internal class BooksBackup(private val ctx: Context, private val active: () -> Unit = {}) {
    private val store = LibraryStore(ctx)
    private val resolver = ctx.contentResolver
    private val buffer = ByteArray(65536)
    private fun copy(input: InputStream, output: OutputStream?, limit: Long = Long.MAX_VALUE): String {
        val digest = MessageDigest.getInstance("SHA-256")
        var size = 0L
        input.use {
            while (true) {
                active()
                val n = it.read(buffer)
                if (n < 0) break
                size += n; require(size <= limit)
                digest.update(buffer,0,n); output?.write(buffer,0,n)
            }
        }
        return java.math.BigInteger(1,digest.digest()).toString(16).padStart(64,'0')
    }
    private fun read(uri: String) = resolver.openInputStream(Uri.parse(uri)) ?: error("Missing file")
    private fun note(id: String) = File(ctx.filesDir,"personal-books/$id.json")
    private fun temp() = File.createTempFile("books-", ".tmp",ctx.cacheDir)
    fun writeToFolder(tree: Uri, shelves: List<Shelf>, order: FileOrder, password: String) {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val name = "Bookshelf-${System.currentTimeMillis()}.soulbooks"
        val uri = DocumentsContract.createDocument(resolver, parent, "application/octet-stream", name)
            ?: error("Cannot create archive")
        try {
            val output = resolver.openOutputStream(uri, "w") ?: error("Cannot write archive")
            output.buffered().use { write(shelves, order, it, password) }
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, uri) }
            throw e
        }
    }
    fun write(shelves: List<Shelf>, order: FileOrder, output: OutputStream, password: String) {
        val file = temp()
        try {
            ZipOutputStream(file.outputStream().buffered()).use { zip ->
                zip.setLevel(9)
                val saved = hashSetOf<String>()
                val assets = JSONObject()
                fun add(open: () -> InputStream): String {
                    val hash = copy(open(),null)
                    if (saved.add(hash)) {
                        zip.putNextEntry(ZipEntry(hash))
                        check(copy(open(),zip) == hash)
                        zip.closeEntry()
                    }
                    return hash
                }
                val portable = shelves.map { shelf ->
                    val books = LibraryRules.sort(shelf.books,order).map { b ->
                        val info = JSONObject()
                        val id = b.noteId
                        if (id != null) {
                            info.put("note",add { note(id).inputStream() })
                            val pictures = JSONObject()
                            File(ctx.filesDir,"note-images/$id").listFiles()?.filter { it.extension=="jpg" }?.forEach { f ->
                                pictures.put(f.name,add { f.inputStream() })
                            }
                            info.put("pictures",pictures)
                        } else {
                            info.put("pdf",add { read(b.uri) })
                            if (b.sourceUri != b.uri && !b.sourceUri.startsWith("soul-images:")) {
                                val source = runCatching { read(b.sourceUri) }.getOrNull()
                                if (source != null) { source.close(); info.put("original",add { read(b.sourceUri) }) }
                            }
                        }
                        assets.put(b.uri,info)
                        b
                    }
                    shelf.copy(books=books,folder=null, lastBook=shelf.lastBook?.takeIf { u -> books.any { it.uri == u } })
                }
                zip.putNextEntry(ZipEntry("library"))
                zip.write(JSONObject().put("order",order.name).put("assets",assets).put("shelves",store.encode(portable)).toString().toByteArray())
                zip.closeEntry()
            }
            file.inputStream().use { ArchiveCipher.transfer(it,output,password,true,active) }
        } finally { file.delete() }
    }
    fun restore(current: List<Shelf>, input: InputStream, password: String): Pair<List<Shelf>,FileOrder> {
        val file = temp()
        val created = mutableListOf<File>()
        try {
            file.outputStream().buffered().use { ArchiveCipher.transfer(input,it,password,false,active) }
            return ZipFile(file).use { zip ->
                fun stream(name: String) = zip.getInputStream(requireNotNull(zip.getEntry(name)))
                val bytes = ByteArrayOutputStream()
                copy(stream("library"),bytes,32L*1024*1024)
                val data = JSONObject(bytes.toString("UTF-8"))
                val incoming = store.decode(data.getString("shelves"))
                val assets = data.getJSONObject("assets")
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
                    target.outputStream().use { check(copy(stream(hash),it,zip.getEntry(hash).size) == hash) }
                    return target.toURI().toASCIIString()
                }
                for (s in incoming) {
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
