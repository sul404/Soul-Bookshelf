package com.example.myapplication

import android.content.Context
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

data class NoteDocument(val html: String = "<div><br></div>", val text: String = "", val scroll: Int = 0)

internal class PersonalBookStore(context: Context) {
    private val folder = File(context.filesDir, "personal-books")
    private fun file(id: String): AtomicFile {
        require(Regex("[a-fA-F0-9-]{36}").matches(id))
        check(folder.isDirectory || folder.mkdirs()) { "Cannot create books folder" }
        return AtomicFile(File(folder, "$id.json"))
    }
    fun read(id: String): NoteDocument {
        val json = JSONObject(file(id).openRead().bufferedReader(Charsets.UTF_8).use { it.readText() })
        return NoteDocument(json.getString("html"), json.optString("text"), json.optInt("scroll"))
    }
    fun save(id: String, document: NoteDocument) {
        val target = file(id)
        val output = target.startWrite()
        try {
            output.write(JSONObject().put("html", document.html).put("text", document.text).put("scroll", document.scroll).toString().toByteArray(Charsets.UTF_8))
            target.finishWrite(output)
        } catch (e: Exception) { target.failWrite(output); throw e }
    }
}

/** Coalesces typing into a checkpoint, then flushes and terminates when the editor closes. */
internal class NoteWriter(private val store: PersonalBookStore, private val id: String, initial: NoteDocument,
    private val status: (String) -> Unit = {}) : AutoCloseable {
    private val worker = Executors.newSingleThreadScheduledExecutor()
    private var scheduled: ScheduledFuture<*>? = null
    private var latest = initial
    private var dirty = false
    private var closed = false
    @Synchronized fun update(value: NoteDocument) {
        if (closed || value == latest) return
        latest = value; dirty = true; status("Saving…")
        scheduled?.cancel(false)
        scheduled = worker.schedule({ try { flush() } catch (_: Exception) { status("Save failed · Check storage") } }, 750, TimeUnit.MILLISECONDS)
    }
    @Synchronized fun flush() {
        if (!dirty) return
        store.save(id, latest); dirty = false; status("Saved on this device")
    }
    @Synchronized override fun close() {
        if (closed) return
        scheduled?.cancel(false)
        try { flush() } finally { closed = true; worker.shutdown() }
    }
}
