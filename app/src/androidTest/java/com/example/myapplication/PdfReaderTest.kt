package com.example.myapplication

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PdfReaderTest {
    @Test fun rendersAndSplitsRealLandscapePdfInBothDirections() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "soul-render-test.pdf")
        val pdf = PdfDocument()
        try {
            val p = pdf.startPage(PdfDocument.PageInfo.Builder(800, 400, 1).create())
            p.canvas.drawRect(0f, 0f, 400f, 400f, Paint().apply { color = Color.RED })
            p.canvas.drawRect(400f, 0f, 800f, 400f, Paint().apply { color = Color.BLUE })
            pdf.finishPage(p); file.outputStream().use { pdf.writeTo(it) }
        } finally { pdf.close() }
        val session = PdfSession.open(context, Uri.fromFile(file).toString())
        try {
            val split = displayPages(session.shapes, SpreadMode.SPLIT)
            assertEquals(2, split.size)
            val rtl = session.render(split[0], 300, true)
            val ltr = session.render(split[0], 300, false)
            assertEquals(Color.BLUE, rtl.getPixel(150, 150))
            assertEquals(Color.RED, ltr.getPixel(150, 150))
            val rotated = session.render(displayPages(session.shapes, SpreadMode.ROTATE)[0], 300, true)
            assertEquals(600, rotated.height)
            assertEquals(Color.RED, rotated.getPixel(150, 150))
            assertEquals(Color.BLUE, rotated.getPixel(150, 450))
        } finally { session.close(); file.delete() }
    }
    @Test fun libraryRestoresExactProgressAndSettings() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = LibraryStore(context)
        val previous = store.read(); val oldSettings = store.settings()
        try {
            val book = Book("content://test/6", "jdnc 6.pdf", pages = 20, page = 12, part = 1, offset = .37f, seen = setOf(0, 12))
            store.save(listOf(Shelf(name = "jdnc", books = listOf(book), lastBook = book.uri)))
            store.saveSettings(ReaderSettings(spread = SpreadMode.SPLIT, brightness = .15f))
            val reopened = LibraryStore(context)
            assertEquals(book, reopened.read().single().books.single())
            assertEquals(SpreadMode.SPLIT, reopened.settings().spread)
            assertEquals(.15f, reopened.settings().brightness, .001f)
        } finally { store.save(previous); store.saveSettings(oldSettings) }
    }    @Test fun exportsSelectedOriginalPageAsPng() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val input = File(context.cacheDir, "export-source.pdf")
        val output = File(context.cacheDir, "export-result.png")
        val pdf = PdfDocument()
        try {
            val first = pdf.startPage(PdfDocument.PageInfo.Builder(100, 200, 1).create())
            first.canvas.drawColor(Color.GREEN); pdf.finishPage(first)
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(800, 400, 2).create())
            page.canvas.drawRect(0f, 0f, 400f, 400f, Paint().apply { color = Color.RED })
            page.canvas.drawRect(400f, 0f, 800f, 400f, Paint().apply { color = Color.BLUE })
            pdf.finishPage(page)
            input.outputStream().use { pdf.writeTo(it) }
        } finally { pdf.close() }
        try {
            exportPdfPage(context, Uri.fromFile(input).toString(), 1, Uri.fromFile(output))
            val bitmap = android.graphics.BitmapFactory.decodeFile(output.path)
            assertNotNull(bitmap)
            assertEquals(2f, bitmap.width.toFloat() / bitmap.height, .01f)
            assertTrue(bitmap.width * bitmap.height <= 2_000_000)
            assertEquals(Color.RED, bitmap.getPixel(bitmap.width / 4, bitmap.height / 2))
            assertEquals(Color.BLUE, bitmap.getPixel(bitmap.width * 3 / 4, bitmap.height / 2))
            bitmap.recycle()
        } finally { input.delete(); output.delete() }
        Unit
    }
}
