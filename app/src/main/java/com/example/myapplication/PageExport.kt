package com.example.myapplication

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Finish and decode a PNG before a document picker can create an empty destination. */
internal fun encodePageImage(bitmap: Bitmap, file: File) {
    file.outputStream().use { output ->
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "Image encoding failed" }
    }
    val decoded = BitmapFactory.decodeFile(file.path) ?: throw IOException("Invalid PNG")
    try { check(decoded.width == bitmap.width && decoded.height == bitmap.height) { "Incomplete image" } }
    finally { decoded.recycle() }
}

internal suspend fun preparePageImage(context: Context, source: String, page: Int): File {
    var prepared: File? = null
    try {
        return withContext(Dispatchers.IO) {
            val file = File.createTempFile("page-export-", ".png", context.cacheDir).also { prepared = it }
            val session = PdfSession.open(context, source, coverOnly = true, coverPage = page)
            try {
                ensureActive()
                val shape = session.shapes.single()
                val bitmap = session.render(DisplayPage(page, 0, false, false, shape.width, shape.height), 2200, false)
                ensureActive(); encodePageImage(bitmap, file); ensureActive()
                file
            } finally { session.close() }
        }
    } catch (e: Exception) { prepared?.delete(); throw e }
}

/** A paused copy can be retried from the complete local PNG when the app returns. */
internal suspend fun savePageImage(context: Context, file: File, destination: Uri) = withContext(Dispatchers.IO) {
    check(file.isFile && file.length() > 8) { "Prepared image missing" }
    val resolver = context.contentResolver
    val output = try { resolver.openOutputStream(destination, "wt") }
        catch (_: java.io.FileNotFoundException) { resolver.openOutputStream(destination, "w") }
    val expected = MessageDigest.getInstance("SHA-256")
    var written = 0L
    (output ?: throw IOException("Cannot open destination")).use { target ->
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                target.write(buffer, 0, count); expected.update(buffer, 0, count); written += count
            }
        }
        target.flush()
    }
    ensureActive()
    val actual = MessageDigest.getInstance("SHA-256")
    var read = 0L
    (resolver.openInputStream(destination) ?: throw IOException("Cannot verify destination")).use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            actual.update(buffer, 0, count); read += count
        }
    }
    check(written == file.length() && read == written && actual.digest().contentEquals(expected.digest())) { "Saved image is incomplete" }
}

internal suspend fun exportPdfPage(context: Context, source: String, page: Int, destination: Uri) {
    val file = preparePageImage(context, source, page)
    try { savePageImage(context, file, destination) } finally { file.delete() }
}
