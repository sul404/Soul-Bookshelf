package com.example.myapplication

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PageShape(val width: Int, val height: Int)
data class DisplayPage(val source: Int, val part: Int, val split: Boolean, val rotate: Boolean, val width: Int, val height: Int)
fun displayPages(shapes: List<PageShape>, mode: SpreadMode): List<DisplayPage> = shapes.flatMapIndexed { index, s ->
    val wide = s.width > s.height * 1.15f
    when {
        wide && mode == SpreadMode.SPLIT -> (0..1).map { DisplayPage(index, it, true, false, s.width / 2, s.height) }
        wide && mode == SpreadMode.ROTATE -> listOf(DisplayPage(index, 0, false, true, s.height, s.width))
        else -> listOf(DisplayPage(index, 0, false, false, s.width, s.height))
    }
}
interface PdfPages {
    val shapes: List<PageShape>
    fun render(page: DisplayPage, requestedWidth: Int, rtl: Boolean): Bitmap
}
class PdfSession private constructor(private val renderer: PdfRenderer, private val temporary: File?, override val shapes: List<PageShape>) : PdfPages {
    @Volatile private var closing = false
    private var closed = false
    private val cache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    @Synchronized override fun render(page: DisplayPage, requestedWidth: Int, rtl: Boolean): Bitmap {
        check(!closed && !closing) { "Reader is closed" }
        val width = requestedWidth.coerceIn(100, 2200).coerceAtMost(kotlin.math.sqrt(2_000_000.0 * page.width / page.height).toInt().coerceAtLeast(100))
        val key = "${page.source}:${page.part}:${page.split}:${page.rotate}:$width:$rtl"
        cache.get(key)?.let { return it }
        renderer.openPage(page.source).use { source ->
            val scale = width.toFloat() / page.width
            val height = (page.height * scale).toInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            val matrix = Matrix()
            if (page.rotate) {
                matrix.setValues(floatArrayOf(0f, -scale, source.height * scale, scale, 0f, 0f, 0f, 0f, 1f))
            } else {
                val half = if (rtl) 1 - page.part else page.part
                matrix.setValues(floatArrayOf(scale, 0f, if (page.split) -half * source.width / 2f * scale else 0f, 0f, scale, 0f, 0f, 0f, 1f))
            }
            try { source.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
            catch (e: Exception) { bitmap.recycle(); throw e }
            cache.put(key, bitmap)
            return bitmap
        }
    }
    @Synchronized fun close() { if (!closed) { closed = true; cache.evictAll(); renderer.close(); temporary?.delete() } }
    fun closeAsync() { closing = true; closer.execute { close() } }
    companion object {
        private val thumbnails = Semaphore(2)
        private val closer = ThreadPoolExecutor(0, 1, 1, TimeUnit.SECONDS, LinkedBlockingQueue())
        suspend fun open(context: Context, uri: String, coverOnly: Boolean = false, coverPage: Int = 0): PdfSession {
            var opened: PdfSession? = null
            try { return withContext(Dispatchers.IO) {
            var temporary: File? = null
            var descriptor = context.contentResolver.openFileDescriptor(Uri.parse(uri), "r") ?: error("Cannot open file")
            val renderer = try { PdfRenderer(descriptor) } catch (e: Exception) {
                descriptor.close()
                // Some document providers return a pipe; PdfRenderer requires a seekable descriptor.
                val copy = File.createTempFile("reading-", ".pdf", context.cacheDir)
                try {
                    context.contentResolver.openInputStream(Uri.parse(uri))!!.use { input -> copy.outputStream().use { val buffer = ByteArray(64 * 1024); while (true) { coroutineContext.ensureActive(); val count = input.read(buffer); if (count < 0) break; it.write(buffer, 0, count) } } }
                    descriptor = ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY)
                    PdfRenderer(descriptor).also { temporary = copy }
                } catch (failure: Exception) { descriptor.close(); copy.delete(); throw failure }
            }
            try {
                val indices = if (coverOnly) listOf(coverPage.coerceIn(0, (renderer.pageCount - 1).coerceAtLeast(0))) else (0 until renderer.pageCount).toList()
                val shapes = indices.map { n -> coroutineContext.ensureActive(); renderer.openPage(n).use { PageShape(it.width, it.height) } }
                require(shapes.isNotEmpty()) { "This PDF has no pages" }
                PdfSession(renderer, temporary, shapes).also { opened = it }
            } catch (e: Exception) { renderer.close(); temporary?.delete(); throw e }
            } } catch (e: Exception) { opened?.closeAsync(); throw e }
        }
        suspend fun cover(context: Context, uri: String, page: Int = 0, modified: Long = 0): Bitmap? = thumbnails.withPermit { withContext(Dispatchers.IO) {
            coroutineContext.ensureActive()
            val key = MessageDigest.getInstance("SHA-256").digest("$uri:$page:$modified".toByteArray()).joinToString("") { "%02x".format(it) }
            val dir = File(context.cacheDir, "covers").apply { mkdirs() }; val file = File(dir, "$key.jpg")
            if (file.exists()) BitmapFactory.decodeFile(file.path)?.let { return@withContext it }
            var session: PdfSession? = null
            try {
                session = open(context, uri, coverOnly = true, coverPage = page)
                val target = page.coerceIn(0, session.renderer.pageCount - 1)
                val shape = session.shapes.single()
                val bitmap = session.render(DisplayPage(target, 0, false, false, shape.width, shape.height), 240, true)
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                bitmap
            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; null } finally { session?.close() }
        } }
    }
}
