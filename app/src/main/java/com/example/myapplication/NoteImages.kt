package com.example.myapplication

import android.content.Context
import android.net.Uri
import android.graphics.Bitmap
import android.webkit.WebResourceResponse
import java.io.File
import java.io.ByteArrayInputStream
import java.util.UUID
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

internal object NoteImages {
    suspend fun add(context: Context, noteId: String, uri: Uri) {
        require(Regex("[a-fA-F0-9-]{36}").matches(noteId))
        val folder = File(context.filesDir, "note-images/$noteId").apply { mkdirs() }
        val name = "${UUID.randomUUID()}.jpg"
        val output = File(folder,name)
        val bitmap = BookImport.sampledImage { context.contentResolver.openInputStream(uri) ?: error("Cannot read image") }
        try {
            coroutineContext.ensureActive()
            output.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG,90,it)) }
            coroutineContext.ensureActive()
            val store = PersonalBookStore(context); val note = store.read(noteId)
            store.save(noteId,note.copy(html = note.html + "<div><img src=\"https://soul.invalid/note-images/$noteId/$name\" alt=\"Book image\"></div><div><br></div>"))
        } catch (e: Exception) { output.delete(); throw e } finally { bitmap.recycle() }
    }
    fun response(context: Context, id: String, uri: Uri?): WebResourceResponse {
        val empty = { WebResourceResponse("text/plain","utf-8",ByteArrayInputStream(byteArrayOf())) }
        if (uri?.scheme != "https" || uri.host != "soul.invalid") return empty()
        val parts = uri.pathSegments
        if (parts.size != 3 || parts[0] != "note-images" || parts[1] != id || !Regex("[a-fA-F0-9-]{36}\\.jpg").matches(parts[2])) return empty()
        val file = File(context.filesDir,"note-images/$id/${parts[2]}")
        return if (file.isFile) WebResourceResponse("image/jpeg",null,file.inputStream()) else empty()
    }
}
