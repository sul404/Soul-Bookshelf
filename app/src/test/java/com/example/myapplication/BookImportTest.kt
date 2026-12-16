package com.example.myapplication

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class BookImportTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun archive(entries: Map<String,String>): File {
        val f = File.createTempFile("format-test-", ".zip", context.cacheDir)
        ZipOutputStream(f.outputStream()).use { zip -> entries.forEach { (name,text) -> zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() } }
        return f
    }
    @Test fun epubUsesSpineRatherThanZipOrder() {
        val f = archive(mapOf(
            "META-INF/container.xml" to "<container><rootfiles><rootfile full-path='OPS/book.opf'/></rootfiles></container>",
            "OPS/book.opf" to "<package><manifest><item id='a' href='a.xhtml'/><item id='b' href='b.xhtml'/></manifest><spine><itemref idref='b'/><itemref idref='a'/></spine></package>",
            "OPS/a.xhtml" to "<p>Second chapter</p>", "OPS/b.xhtml" to "<p>الفصل الأول</p>"))
        try { val result = BookImport.textSections(BookFormat.EPUB,f); assertTrue(result[0].contains("الفصل الأول")); assertTrue(result[1].contains("Second chapter")) } finally { f.delete() }
    }
    @Test fun docxPreservesParagraphAndRunOrder() {
        val f = archive(mapOf("word/document.xml" to "<w:document xmlns:w='urn:word'><w:body><w:p><w:r><w:t>Hello </w:t></w:r><w:r><w:t>world</w:t></w:r></w:p><w:p><w:r><w:t>Next</w:t></w:r></w:p></w:body></w:document>"))
        try { assertEquals(listOf("Hello world","Next"),BookImport.textSections(BookFormat.DOCX,f)) } finally { f.delete() }
    }
    @Test fun readsUtf16AndFb2AndStripsHtmlScripts() {
        val f = File.createTempFile("text-test-", ".txt",context.cacheDir)
        try {
            f.writeBytes("\uFEFFمرحبا".toByteArray(Charsets.UTF_16LE)); assertEquals("مرحبا",BookImport.textSections(BookFormat.TXT,f).single())
            f.writeText("<FictionBook><body><section><p>One</p><p>Two</p></section></body></FictionBook>"); assertEquals("One\n\nTwo",BookImport.textSections(BookFormat.FB2,f).single())
            f.writeText("<html><script>secret()</script><p>Read me</p></html>"); val text = BookImport.textSections(BookFormat.HTML,f).single(); assertTrue(text.contains("Read me")); assertFalse(text.contains("secret"))
        } finally { f.delete() }
    }
    @Test fun booksFolderCreatesIndependentCardsAndNeverResetsProgress() {
        val first = Book("content://one", "Volume 1.pdf", pages=10, page=4, seen=setOf(4))
        val second = Book("content://two", "Volume 2.epub")
        val imported = LibraryRules.importBooks(emptyList(),listOf(second,first))
        assertEquals(listOf("Volume 1","Volume 2"), imported.map { it.name })
        assertTrue(imported.all { it.books.size == 1 })
        val again = LibraryRules.importBooks(imported,listOf(first.copy(page=0),second))
        assertEquals(imported,again)
        val store = LibraryStore(context); store.save(again)
        assertEquals(again,store.read())
    }
    @Test fun convertedSourceIdentitySurvivesReload() {
        val book = Book("file:///private/book.pdf","Novel.epub",format=BookFormat.PDF,sourceUri="content://original")
        val store = LibraryStore(context); store.save(listOf(Shelf(name="Novel",books=listOf(book))))
        assertEquals(book,store.read().single().books.single())
        assertEquals(1,LibraryRules.importBooks(store.read(),listOf(book.copy(uri="file:///new.pdf"))).size)
    }
    @Test fun imageGroupCreatesPortablePdfAndNoteImagesSurviveReopen() = kotlinx.coroutines.runBlocking {
        val first = File(context.cacheDir,"image-1.png"); val second = File(context.cacheDir,"image-2.png")
        fun png(file: File, color: Int) {
            val bitmap = android.graphics.Bitmap.createBitmap(160,240,android.graphics.Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(color); file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }; bitmap.recycle()
        }
        png(first,android.graphics.Color.RED); png(second,android.graphics.Color.BLUE)
        val books = listOf(first,second).map { Book(it.toURI().toASCIIString(),it.name,format=BookFormat.IMAGE) }
        val result = BookImport.images(context,books,"Pictures")
        val pdf = File(android.net.Uri.parse(result.uri).path!!)
        assertEquals(2,result.pages); assertEquals(BookFormat.PDF,result.format)
        val report = File("build/reports/import-tests").apply { mkdirs() }
        pdf.copyTo(File(report,"image-group.pdf"),overwrite=true)
        val zip = File(context.cacheDir,"comic.cbz")
        ZipOutputStream(zip.outputStream()).use { out ->
            out.putNextEntry(ZipEntry("chapter 10.png")); out.write(second.readBytes()); out.closeEntry()
            out.putNextEntry(ZipEntry("chapter 2.png")); out.write(first.readBytes()); out.closeEntry()
        }
        val comic = BookImport.convert(context,Book(zip.toURI().toASCIIString(),zip.name))
        File(android.net.Uri.parse(comic.uri).path!!).copyTo(File(report,"comic.pdf"),overwrite=true)
        val id = java.util.UUID.randomUUID().toString()
        PersonalBookStore(context).save(id,NoteDocument("<div>My text</div>","My text"))
        NoteImages.add(context,id,android.net.Uri.parse(first.toURI().toASCIIString()))
        val saved = PersonalBookStore(context).read(id)
        assertTrue(saved.html.startsWith("<div>My text</div>")); assertTrue(saved.html.contains("<img"))
        val src = Regex("src=\"([^\"]+)\"").find(saved.html)!!.groupValues[1]
        val response = NoteImages.response(context,id,android.net.Uri.parse(src))
        val bitmap = android.graphics.BitmapFactory.decodeStream(response.data)
        assertNotNull(bitmap); assertEquals(160,bitmap.width); bitmap.recycle()
        assertEquals(-1,NoteImages.response(context,"another-book",android.net.Uri.parse(src)).data.read())
        first.delete(); second.delete(); pdf.delete(); zip.delete()
        Unit
    }
    @Test fun xmlDoesNotLoadExternalEntities() {
        val f = File.createTempFile("entity-test-", ".fb2",context.cacheDir)
        try {
            f.writeText("<!DOCTYPE FictionBook [<!ENTITY ext SYSTEM 'file:///etc/passwd'>]><FictionBook><body><p>&ext;</p></body></FictionBook>")
            try { BookImport.textSections(BookFormat.FB2,f); fail("DTD should be rejected") } catch (_: IllegalArgumentException) { }
        } finally { f.delete() }
    }

}
