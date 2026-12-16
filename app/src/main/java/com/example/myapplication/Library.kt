package com.example.myapplication

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.util.UUID

enum class FileOrder(val title: String) {
    NUMBER("Numbers only"), NAME("Name"), MODIFIED("Modified"), SIZE("Size"), PROGRESS("Progress")
}
enum class SpreadMode(val title: String) { ORIGINAL("Full page"), ROTATE("Rotate portrait"), SPLIT("Split into two pages") }
enum class AppAppearance(val title: String) { SYSTEM("System"), DARK("Dark"), LIGHT("Light") }
data class ReaderSettings(val continuous: Boolean = true, val invert: Boolean = false,
    val normalize: Boolean = true, val spread: SpreadMode = SpreadMode.ORIGINAL,
    val rtl: Boolean = true, val brightness: Float = 1f, val order: FileOrder = FileOrder.NUMBER,
    val appearance: AppAppearance = AppAppearance.SYSTEM, val collectionColumns: Int = 2, val keepAwake: Boolean = false)
data class Book(val uri: String, val name: String, val size: Long = 0, val modified: Long = 0,
    val pages: Int = 0, val page: Int = 0, val part: Int = 0, val offset: Float = 0f,
    val seen: Set<Int> = emptySet(), val endReached: Boolean = false, val bookmarks: Set<Int> = emptySet(), val noteId: String? = null, val format: BookFormat = BookFormat.fromName(name), val images: List<String> = emptyList(), val sourceUri: String = uri) {
    val progress: Float get() = if (pages > 0) (seen.size.toFloat() / pages).coerceIn(0f, 1f) else 0f
    val completed: Boolean get() = pages > 0 && seen.size >= pages && endReached
}
data class Shelf(val id: String = UUID.randomUUID().toString(), val name: String, val books: List<Book>,
    val folder: String? = null, val lastBook: String? = null, val lastRead: Long = 0, val resumeHidden: Boolean = false,
    val grouped: Boolean = folder != null || books.size > 1) {
    val progress: Float get() = if (books.isEmpty()) 0f else books.map { it.progress }.average().toFloat()
    val completed: Boolean get() = books.isNotEmpty() && books.all { it.completed }
}
object LibraryRules {
    private fun numbers(name: String) = Regex("[0-9٠-٩۰-۹]+").findAll(name).map { match ->
        BigInteger(match.value.map { c -> Character.digit(c, 10).digitToChar() }.joinToString(""))
    }.toList()
    fun compareNumbers(a: String, b: String): Int {
        val x = numbers(a); val y = numbers(b)
        if (x.isEmpty() || y.isEmpty()) return if (x.isEmpty() && y.isEmpty()) a.compareTo(b, true) else if (x.isEmpty()) 1 else -1
        for (i in 0 until minOf(x.size, y.size)) { val d = x[i].compareTo(y[i]); if (d != 0) return d }
        return x.size.compareTo(y.size).takeIf { it != 0 } ?: a.compareTo(b, true)
    }
    fun name(file: String): String = file.replace(Regex("\\.(pdf|epub|txt|html?|xhtml|fb2|docx|cbz|jpe?g|png|webp|gif|bmp|heic|heif|avif)$", RegexOption.IGNORE_CASE), "")
        .replace(Regex("[0-9٠-٩۰-۹]+"), "").replace(Regex("[_-]+"), " ")
        .replace(Regex("\\s+"), " ").trim().ifBlank { "New collection" }
    fun importCollection(current: List<Shelf>, books: List<Book>, folder: String?): List<Shelf> {
        require(books.isNotEmpty()) { "No supported books or images found in this folder." }
        val unique = sort(books.distinctBy { it.uri }, FileOrder.NUMBER)
        val existing = folder?.let { path -> current.find { it.folder == path } }
        if (existing == null) return current + Shelf(name = name(unique.first().name), books = unique, folder = folder, grouped = true)
        val merged = unique.map { new -> existing.books.find { it.sourceUri == new.sourceUri }?.copy(uri = new.uri, name = new.name, size = new.size, modified = new.modified, format = new.format) ?: new }
        return current.map { if (it.id == existing.id) it.copy(books = merged) else it }
    }
    fun importBooks(current: List<Shelf>, books: List<Book>): List<Shelf> {
        require(books.isNotEmpty()) { "No supported books found" }
        val result = current.toMutableList()
        for (book in sort(books.distinctBy { it.sourceUri }, FileOrder.NUMBER)) {
            if (result.any { !it.grouped && it.books.singleOrNull()?.sourceUri == book.sourceUri }) continue
            result += Shelf(name = book.name.substringBeforeLast('.', book.name), books = listOf(book))
        }
        return result
    }
    fun sort(books: List<Book>, order: FileOrder): List<Book> = when (order) {
        FileOrder.NUMBER -> books.sortedWith { a, b -> compareNumbers(a.name, b.name) }
        FileOrder.NAME -> books.sortedBy { it.name.lowercase() }
        FileOrder.MODIFIED -> books.sortedByDescending { it.modified }
        FileOrder.SIZE -> books.sortedByDescending { it.size }
        FileOrder.PROGRESS -> books.sortedByDescending { it.progress }
    }
}

class LibraryStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("soul_library", Context.MODE_PRIVATE)
    fun read(): List<Shelf> {
        val raw = prefs.getString("shelves", "[]") ?: "[]"
        return try {
            decode(raw)
        } catch (e: Exception) {
            // Keep the unreadable original available for recovery, rather than silently discarding it.
            prefs.edit().putString("recovery", raw).apply()
            throw IllegalStateException("Unable to read the library. A recovery copy has been kept.", e)
        }
    }
    fun decode(raw: String): List<Shelf> = decodeArray(JSONArray(raw))
    internal fun decodeArray(array: JSONArray): List<Shelf> {
            return (0 until array.length()).map { i -> val s = array.getJSONObject(i); val books = s.getJSONArray("books")
                Shelf(s.getString("id"), s.getString("name"), (0 until books.length()).map { j ->
                    val b = books.getJSONObject(j); val seen = b.optJSONArray("seen") ?: JSONArray(); val marks = b.optJSONArray("bookmarks") ?: JSONArray()
                    Book(b.getString("uri"), b.getString("name"), b.optLong("size"), b.optLong("modified"), b.optInt("pages"),
                        b.optInt("page"), b.optInt("part"), b.optDouble("offset", 0.0).toFloat(),
                        (0 until seen.length()).map { seen.getInt(it) }.toSet(), b.optBoolean("endReached"), (0 until marks.length()).map { marks.getInt(it) }.filter { it >= 0 }.toSet(), b.optString("noteId").takeIf { it.isNotBlank() },
                        BookFormat.entries.firstOrNull { it.name == b.optString("format") } ?: BookFormat.fromName(b.getString("name")),
                        (b.optJSONArray("images") ?: JSONArray()).let { list -> (0 until list.length()).map { list.getString(it) } }, b.optString("sourceUri", b.getString("uri")))
                }, s.optString("folder").takeIf { it.isNotBlank() }, s.optString("lastBook").takeIf { it.isNotBlank() }, s.optLong("lastRead"), s.optBoolean("resumeHidden"),
                    books.length() > 1 || s.optBoolean("grouped", s.optString("folder").isNotBlank()))
            }
    }
    fun save(shelves: List<Shelf>) { prefs.edit().putString("shelves", encode(shelves)).apply() }
    fun encode(shelves: List<Shelf>): String = encodeArray(shelves).toString()
    internal fun encodeArray(shelves: List<Shelf>): JSONArray {
        val array = JSONArray()
        shelves.forEach { s -> val books = JSONArray(); s.books.forEach { b ->
            books.put(JSONObject().put("uri", b.uri).put("name", b.name).put("size", b.size).put("modified", b.modified)
                .put("pages", b.pages).put("page", b.page).put("part", b.part).put("offset", b.offset.toDouble()).put("seen", JSONArray(b.seen.sorted())).put("endReached", b.endReached).put("bookmarks", JSONArray(b.bookmarks.sorted())).put("noteId", b.noteId ?: "").put("format", b.format.name).put("images", JSONArray(b.images)).put("sourceUri", b.sourceUri))
        }; array.put(JSONObject().put("id", s.id).put("name", s.name).put("books", books).put("folder", s.folder ?: "")
            .put("lastBook", s.lastBook ?: "").put("lastRead", s.lastRead).put("resumeHidden", s.resumeHidden).put("grouped", s.grouped)) }
        return array
    }
    @Synchronized fun update(change: (List<Shelf>) -> List<Shelf>): List<Shelf> = change(read()).also(::save)
    fun settings() = ReaderSettings(prefs.getBoolean("continuous", true), prefs.getBoolean("invert", false),
        prefs.getBoolean("normalize", true), SpreadMode.entries.getOrElse(prefs.getInt("spread", 0)) { SpreadMode.ORIGINAL },
        prefs.getBoolean("rtl", true), prefs.getFloat("brightness", 1f).coerceIn(.1f, 1f),
        FileOrder.entries.getOrElse(prefs.getInt("order", 0)) { FileOrder.NUMBER },
        AppAppearance.entries.firstOrNull { it.name == prefs.getString("appearance", "SYSTEM") } ?: AppAppearance.SYSTEM, prefs.getInt("collectionColumns", 2).coerceIn(2, 3), prefs.getBoolean("keepAwake", false))
    fun saveSettings(s: ReaderSettings) { prefs.edit().putBoolean("continuous", s.continuous).putBoolean("invert", s.invert)
        .putBoolean("normalize", s.normalize).putInt("spread", s.spread.ordinal).putBoolean("rtl", s.rtl)
        .putFloat("brightness", s.brightness).putInt("order", s.order.ordinal).putString("appearance", s.appearance.name).putInt("collectionColumns", s.collectionColumns.coerceIn(2, 3)).putBoolean("keepAwake", s.keepAwake).apply() }
    fun retain(uri: Uri) { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    fun describe(uri: Uri): Book {
        var name = "Document.pdf"; var size = 0L; var modified = 0L
        context.contentResolver.query(uri, null, null, null, null)?.use { c -> if (c.moveToFirst()) {
            c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = c.getString(it) ?: name }
            c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 }?.let { size = c.getLong(it) }
            c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED).takeIf { it >= 0 }?.let { modified = c.getLong(it) }
        } }
        return Book(uri.toString(), name, size, modified, format = BookFormat.detect(name, context.contentResolver.getType(uri)))
    }
    fun folder(uri: Uri, checkActive: () -> Unit = {}): List<Book> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
        val projection = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED)
        val result = mutableListOf<Book>()
        context.contentResolver.query(children, projection, null, null, null)?.use { c -> while (c.moveToNext()) {
            checkActive()
            if (BookFormat.detect(c.getString(1), c.getString(2)) != BookFormat.UNKNOWN) {
                result += Book(DocumentsContract.buildDocumentUriUsingTree(uri, c.getString(0)).toString(), c.getString(1), c.getLong(3), c.getLong(4), format = BookFormat.detect(c.getString(1), c.getString(2)))
            }
        } }
        return LibraryRules.sort(result, FileOrder.NUMBER)
    }
}
