package com.example.myapplication

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Html
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlinx.coroutines.ensureActive
import java.io.*
import java.util.UUID
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import kotlin.coroutines.coroutineContext

/** Local, bounded import. Originals remain untouched; converted books use the existing reader. */
internal object BookImport {
    private const val LIMIT = 32 * 1024 * 1024
    private fun xml(bytes: ByteArray): org.w3c.dom.Document {
        val check = android.util.Xml.newPullParser()
        check.setInput(ByteArrayInputStream(bytes), null)
        while (check.nextToken() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            require(check.eventType != org.xmlpull.v1.XmlPullParser.DOCDECL) { "DTD declarations are not supported" }
        }
        val f = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true; isExpandEntityReferences = false }
        val parser = f.newDocumentBuilder()
        parser.setEntityResolver { _, _ -> throw org.xml.sax.SAXException("External entities are disabled") }
        return parser.parse(ByteArrayInputStream(bytes))
    }
    private fun InputStream.limited(): ByteArray = use {
        val out = ByteArrayOutputStream(); val buffer = ByteArray(65536)
        while (true) { val n = read(buffer); if (n < 0) break; require(out.size() + n <= LIMIT) { "Book section is too large" }; out.write(buffer, 0, n) }
        out.toByteArray()
    }
    private fun decode(bytes: ByteArray): String = when {
        bytes.size >= 2 && bytes[0] == 0xff.toByte() && bytes[1] == 0xfe.toByte() -> String(bytes, Charsets.UTF_16LE).removePrefix("\uFEFF")
        bytes.size >= 2 && bytes[0] == 0xfe.toByte() && bytes[1] == 0xff.toByte() -> String(bytes, Charsets.UTF_16BE).removePrefix("\uFEFF")
        else -> String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
    }
    private fun plain(html: String): String = Html.fromHtml(html.replace(Regex("<(script|style)[\\s\\S]*?</\\1>", RegexOption.IGNORE_CASE), ""), Html.FROM_HTML_MODE_LEGACY).toString()
    private fun elements(root: org.w3c.dom.Document, name: String): List<Element> = root.getElementsByTagNameNS("*", name).let { nodes -> (0 until nodes.length).map { nodes.item(it) as Element } }
    private fun entry(zip: ZipFile, name: String): ByteArray = zip.getEntry(name)?.let { zip.getInputStream(it).limited() } ?: error("Missing book section: $name")
    internal fun textSections(format: BookFormat, input: File): List<String> = when (format) {
        BookFormat.TXT -> listOf(decode(input.inputStream().limited()))
        BookFormat.HTML -> listOf(plain(decode(input.inputStream().limited())))
        BookFormat.FB2 -> elements(xml(input.inputStream().limited()), "body").map { body ->
            body.getElementsByTagNameNS("*", "p").let { nodes -> (0 until nodes.length).joinToString("\n\n") { nodes.item(it).textContent } }
        }
        BookFormat.DOCX -> ZipFile(input).use { zip -> elements(xml(entry(zip, "word/document.xml")), "p").map { p ->
            p.getElementsByTagNameNS("*", "t").let { nodes -> (0 until nodes.length).joinToString("") { nodes.item(it).textContent } }
        } }
        BookFormat.EPUB -> ZipFile(input).use { zip ->
            require(zip.getEntry("META-INF/encryption.xml") == null) { "Encrypted EPUB is not supported" }
            val packagePath = elements(xml(entry(zip, "META-INF/container.xml")), "rootfile").first().getAttribute("full-path")
            val opf = xml(entry(zip, packagePath)); val base = packagePath.substringBeforeLast('/', "")
            val manifest = elements(opf, "item").associate { it.getAttribute("id") to it.getAttribute("href") }
            elements(opf, "itemref").map { ref ->
                val href = manifest[ref.getAttribute("idref")] ?: error("Missing EPUB chapter")
                val path = java.net.URI((if (base.isEmpty()) "" else "$base/") + href.substringBefore('#')).normalize().path
                plain(decode(entry(zip, path)))
            }
        }
        else -> error("Unsupported text book")
    }
    suspend fun convert(context: Context, book: Book): Book {
        require(book.format != BookFormat.UNKNOWN) { "Unsupported format: ${book.name}" }
        if (book.format == BookFormat.PDF || book.noteId != null) { return book }
        if (book.format == BookFormat.IMAGE) {
            return images(context, listOf(book), book.name).copy(sourceUri = book.sourceUri, modified = book.modified)
        }
        val temp = File.createTempFile("book-import-", ".tmp", context.cacheDir)
        try {
            context.contentResolver.openInputStream(Uri.parse(book.uri))!!.use { source -> temp.outputStream().use { out ->
                val buffer = ByteArray(65536); var total = 0L
                while (true) { coroutineContext.ensureActive(); val n = source.read(buffer); if (n < 0) break; total += n; require(total <= 512L * 1024 * 1024) { "Book exceeds 512 MB import limit" }; out.write(buffer,0,n) }
            } }
            if (book.format == BookFormat.CBZ) return comic(context, temp, book)
            val sections = textSections(book.format, temp)
            require(sections.any { it.isNotBlank() }) { "No readable text in ${book.name}" }
            return writePdf(context, book) { pdf ->
                var count = 0
                val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 18f; color = Color.BLACK }
                for (section in sections) {
                    // Bounded layouts prevent a large novel allocating one enormous layout.
                    for (chunk in section.chunked(24000)) {
                        coroutineContext.ensureActive()
                        val layout = StaticLayout.Builder.obtain(chunk, 0, chunk.length, paint, 504).setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).setLineSpacing(4f,1f).build()
                        var line = 0
                        while (line < layout.lineCount) {
                            coroutineContext.ensureActive(); require(count < 10000) { "Book has too many pages" }
                            val top = layout.getLineTop(line); var end = line + 1
                            while (end < layout.lineCount && layout.getLineBottom(end) - top <= 744) end++
                            val page = pdf.startPage(PdfDocument.PageInfo.Builder(576,816,++count).create())
                            page.canvas.drawColor(Color.WHITE); page.canvas.save(); page.canvas.clipRect(36,36,540,780)
                            page.canvas.translate(36f,36f-top); layout.draw(page.canvas); page.canvas.restore(); pdf.finishPage(page); line = end
                        }
                    }
                }
                count
            }
        } finally { temp.delete() }
    }
    private suspend fun writePdf(context: Context, original: Book, draw: suspend (PdfDocument) -> Int): Book {
        val folder = File(context.filesDir,"imported-books").apply { mkdirs() }
        val file = File(folder,"${UUID.randomUUID()}.pdf")
        val pdf = PdfDocument()
        try {
            val count = draw(pdf); require(count > 0) { "No readable pages" }; coroutineContext.ensureActive()
            file.outputStream().use { pdf.writeTo(it) }; coroutineContext.ensureActive()
            return original.copy(uri = file.toURI().toASCIIString(), format = BookFormat.PDF, pages = count, size = file.length())
        } catch (e: Exception) { file.delete(); throw e } finally { pdf.close() }
    }
    internal fun sampledImage(open: () -> InputStream): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it,null,bounds) }
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "This image format cannot be decoded on this device" }
        val options = BitmapFactory.Options().apply { inSampleSize = 1 }; while (bounds.outWidth.toLong() * bounds.outHeight / options.inSampleSize / options.inSampleSize > 2_000_000) options.inSampleSize *= 2
        var bitmap = open().use { BitmapFactory.decodeStream(it,null,options) } ?: error("Invalid image")
        val orientation = runCatching { open().use { android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,1) } }.getOrDefault(1)
        val matrix = Matrix().apply { when(orientation) {
            2 -> setScale(-1f,1f); 3 -> setRotate(180f); 4 -> setScale(1f,-1f)
            5 -> { setRotate(90f); postScale(-1f,1f) }; 6 -> setRotate(90f)
            7 -> { setRotate(-90f); postScale(-1f,1f) }; 8 -> setRotate(-90f)
        } }
        if (!matrix.isIdentity) { val oriented = Bitmap.createBitmap(bitmap,0,0,bitmap.width,bitmap.height,matrix,true); if (oriented !== bitmap) bitmap.recycle(); bitmap = oriented }
        if (bitmap.hasAlpha()) {
            val opaque = Bitmap.createBitmap(bitmap.width,bitmap.height,Bitmap.Config.RGB_565)
            Canvas(opaque).apply { drawColor(Color.WHITE); drawBitmap(bitmap,0f,0f,null) }
            bitmap.recycle(); bitmap = opaque
        }
        return bitmap
    }
    // Stream one JPEG page at a time, avoiding PdfDocument retaining an entire image album in RAM.
    private suspend fun imageBook(context: Context, original: Book, count: Int, open: (Int) -> InputStream): Book {
        require(count in 1..2000) { "Choose between 1 and 2000 images" }
        val folder = File(context.filesDir,"imported-books").apply { mkdirs() }
        val file = File(folder,"${UUID.randomUUID()}.pdf")
        try {
            file.outputStream().buffered().use { out ->
                var position = 0L
                val offsets = LongArray(3 + count * 3)
                fun bytes(data: ByteArray) { out.write(data); position += data.size }
                fun text(value: String) = bytes(value.toByteArray(Charsets.US_ASCII))
                fun obj(id: Int, body: String) { offsets[id] = position; text("$id 0 obj\n$body\nendobj\n") }
                text("%PDF-1.4\n")
                obj(1,"<< /Type /Catalog /Pages 2 0 R >>")
                obj(2,"<< /Type /Pages /Count $count /Kids [" + (0 until count).joinToString(" ") { "${3 + it * 3} 0 R" } + "] >>")
                for (index in 0 until count) {
                    coroutineContext.ensureActive()
                    val bitmap = sampledImage { open(index) }
                    try {
                        val encoded = ByteArrayOutputStream()
                        check(bitmap.compress(Bitmap.CompressFormat.JPEG,90,encoded))
                        val data = encoded.toByteArray()
                        val pageId = 3 + index * 3
                        val height = (600.0 * bitmap.height / bitmap.width).coerceIn(10.0,14400.0)
                        val h = java.lang.String.format(java.util.Locale.US,"%.3f",height)
                        obj(pageId,"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 600 $h] /Resources << /XObject << /Im ${pageId+1} 0 R >> >> /Contents ${pageId+2} 0 R >>")
                        offsets[pageId+1] = position
                        text("${pageId+1} 0 obj\n<< /Type /XObject /Subtype /Image /Width ${bitmap.width} /Height ${bitmap.height} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${data.size} >>\nstream\n")
                        bytes(data); text("\nendstream\nendobj\n")
                        val content = "q 600 0 0 $h 0 0 cm /Im Do Q\n"
                        obj(pageId+2,"<< /Length ${content.length} >>\nstream\n${content}endstream")
                    } finally { bitmap.recycle() }
                }
                val xref = position
                text("xref\n0 ${offsets.size}\n0000000000 65535 f \n")
                for (i in 1 until offsets.size) text(java.lang.String.format(java.util.Locale.US,"%010d 00000 n \n",offsets[i]))
                text("trailer\n<< /Size ${offsets.size} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
            }
            coroutineContext.ensureActive()
            return original.copy(uri=file.toURI().toASCIIString(),format=BookFormat.PDF,pages=count,size=file.length())
        } catch(e: Exception) { file.delete(); throw e }
    }
    suspend fun images(context: Context, books: List<Book>, title: String): Book = imageBook(context,Book("soul-images://${UUID.randomUUID()}",title),books.size) { index ->
        context.contentResolver.openInputStream(Uri.parse(books[index].uri)) ?: error("Cannot open image")
    }
    private suspend fun comic(context: Context, file: File, book: Book): Book = ZipFile(file).use { zip ->
        val entries = zip.entries().asSequence().filter { !it.isDirectory && BookFormat.fromName(it.name) == BookFormat.IMAGE }.toList().sortedWith { a,b -> LibraryRules.compareNumbers(a.name,b.name) }
        imageBook(context,book,entries.size) { index -> val e = entries[index]; require(e.size in 1..LIMIT.toLong()) { "Comic image is too large" }; zip.getInputStream(e) }
    }
}
