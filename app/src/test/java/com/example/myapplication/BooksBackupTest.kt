package com.example.myapplication

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.*
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
class BooksBackupTest {
    @Test fun aSingleFileCollectionAndStandaloneBookKeepTheirTypes() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val source = File(ctx.cacheDir,"chapter.pdf").apply { writeText("chapter") }
        val book = Book(source.toURI().toASCIIString(),source.name)
        val group = LibraryRules.importCollection(emptyList(),listOf(book),"content://folder").single()
        val library = LibraryRules.importBooks(listOf(group), listOf(book))
        assertEquals(listOf(true,false), library.map { it.grouped })
        val archive = BooksBackup(ctx)
        val bytes = ByteArrayOutputStream()
        archive.write(library,FileOrder.NUMBER,bytes,"password")
        val restored = archive.restore(emptyList(),bytes.toByteArray().inputStream(),"password").first
        assertEquals(listOf(true,false),restored.map { it.grouped })
        assertEquals(restored.first().books.single().uri,restored.last().books.single().uri)
        val store = LibraryStore(ctx)
        assertEquals(restored,store.decode(store.encode(restored)))
        assertEquals(restored,archive.restore(restored,bytes.toByteArray().inputStream(),"password").first)
    }

    @Test fun roundTripMergeAndAuthentication() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        fun book(name:String) = Book(File(ctx.cacheDir,name).apply { writeText(name) }.toURI().toASCIIString(),name,pages=10,page=4,seen=setOf(1,4),bookmarks=setOf(2))
        val a=book("A.pdf"); val b=book("B.pdf")
        val id=UUID.randomUUID().toString()
        val doc=NoteDocument("<div>كتاب</div>","كتاب")
        PersonalBookStore(ctx).save(id,doc)
        val n=Book("soul-note://$id","Writing",noteId=id)
        val shelf=Shelf(name="First",books=listOf(b,a),lastBook=b.uri)
        val archive=BooksBackup(ctx)
        val bytes=ByteArrayOutputStream()
        archive.write(listOf(shelf,Shelf(name="Second",books=listOf(n))),FileOrder.NAME,bytes,"password")
        fun restore(existing:List<Shelf>, pass:String="password") = archive.restore(existing,ByteArrayInputStream(bytes.toByteArray()),pass).first
        File(ctx.filesDir,"personal-books/$id.json").delete()
        assertTrue(runCatching { restore(emptyList(),"wrongpass") }.isFailure)
        val restored=restore(emptyList())
        assertEquals(listOf("A.pdf","B.pdf"),restored.first().books.map { it.name })
        assertEquals(doc,PersonalBookStore(ctx).read(id))
        assertEquals(restored.first().books.last().uri,restored.first().lastBook)
        assertEquals(4,restored.first().books.last().page)
        assertEquals(restored,restore(restored))
        val local=Shelf(name="Local",books=listOf(a.copy(page=8)))
        val merged=restore(listOf(local))
        assertEquals(local,merged.first())
        assertTrue(merged[1].grouped)
        assertEquals(listOf(a.uri, merged[1].books.last().uri), merged[1].books.map { it.uri })
        assertEquals("B.pdf", merged[1].books.last().name)
        assertEquals(8, merged[1].books.first().page)
        assertEquals(merged, restore(merged))
        val partial = restored.first().copy(books=listOf(restored.first().books.last()))
        val completed = restore(listOf(partial)).first()
        assertEquals(listOf("A.pdf","B.pdf"), completed.books.map { it.name })
        assertEquals(partial.lastBook, completed.lastBook)
        val reset=shelf.resetReading(setOf(b.uri))
        assertEquals(0,reset.books.first().page)
        assertEquals(a,reset.books.last())
        assertEquals(setOf(2),reset.books.first().bookmarks)
        assertNull(shelf.resetReading(setOf(a.uri,b.uri)).lastBook)
    }

    @Test fun folderBackupVerifiesBytesAndSkipsMissingBooks() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val destination = File(ctx.cacheDir, "archive.soulbooks")
        val provider = BackupTestProvider(destination)
        provider.attachInfo(ctx, android.content.pm.ProviderInfo().apply { authority = "books.test" })
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal("books.test", provider)
        val tree = android.provider.DocumentsContract.buildTreeDocumentUri("books.test","root")
        val bytes = kotlin.random.Random(8).nextBytes(900000)
        val source = File(ctx.cacheDir,"large.pdf").apply { writeBytes(bytes) }
        val book = Book(source.toURI().toASCIIString(),source.name)
        val missing = Book(File(ctx.cacheDir,"missing.pdf").toURI().toASCIIString(),"missing.pdf")
        val group = Shelf(name="Group", books=listOf(missing,book), grouped=true, lastBook=missing.uri)
        val states = mutableListOf<BackupProgress>()
        val backup = BooksBackup(ctx, progress = { states.add(it) })
        val report = backup.writeToFolder(tree,listOf(group),FileOrder.NAME,"password")
        assertEquals(1, report.saved)
        assertEquals(listOf("missing.pdf"), report.skipped)
        assertEquals(destination.name,report.name)
        assertEquals("Books", report.location)
        assertEquals("Verifying backup",states.last().stage)
        assertTrue(destination.length() > 3*262144)
        val result = destination.inputStream().use { backup.restore(emptyList(),it,"password") }.first.single()
        assertTrue(result.grouped)
        assertNull(result.lastBook)
        assertArrayEquals(bytes,File(java.net.URI(result.books.single().uri)).readBytes())

        check(destination.delete()) // The fake provider uses one slot per scenario.
        var writing = false
        val cancellable = BooksBackup(ctx, progress = { writing = it.stage.startsWith("Backing up") },
            active = { if (writing) throw java.util.concurrent.CancellationException() })
        val cancelled = runCatching { cancellable.writeToFolder(tree,listOf(group),FileOrder.NAME,"password") }
        assertTrue(cancelled.exceptionOrNull() is java.util.concurrent.CancellationException)
        assertFalse(destination.exists())
        assertTrue(source.exists())

        provider.truncate = true
        val failed = runCatching { backup.writeToFolder(tree,listOf(group),FileOrder.NAME,"password") }
        assertTrue(failed.exceptionOrNull() is EOFException)
        assertFalse(destination.exists())
        val unavailable = runCatching {
            backup.writeToFolder(tree,listOf(group.copy(books=listOf(missing))),FileOrder.NAME,"password")
        }
        assertEquals(listOf("missing.pdf"), (unavailable.exceptionOrNull() as NoBooksAvailable).missing)
        assertFalse(destination.exists())
    }

    @Test fun acceptsLegacyHashNamedEntries() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val book = Book("content://old/book","Book.pdf",pages=7,page=3)
        val archive = ByteArrayOutputStream()
        val content = "original".toByteArray()
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }
        val info = org.json.JSONObject().put("order","NAME")
            .put("assets",org.json.JSONObject().put(book.uri,org.json.JSONObject().put("pdf",hash)))
            .put("shelves", LibraryStore(ctx).encode(listOf(Shelf(name="Old",books=listOf(book)))))
        ArchiveCipher.write(archive,"password",{}) { out ->
            java.util.zip.ZipOutputStream(out).use {
                it.putNextEntry(java.util.zip.ZipEntry(hash))
                it.write(content)
                it.putNextEntry(java.util.zip.ZipEntry("library"))
                it.write(info.toString().toByteArray())
            }
        }
        val result = BooksBackup(ctx).restore(emptyList(),archive.toByteArray().inputStream(),"password")
        val restored = result.first.single().books.single()
        assertEquals(3,restored.page)
        assertArrayEquals(content,File(java.net.URI(restored.uri)).readBytes())
    }
}

private class BackupTestProvider(val file: File) : android.content.ContentProvider() {
    var truncate = false
    override fun onCreate() = true
    override fun call(method: String, arg: String?, extras: android.os.Bundle?): android.os.Bundle {
        val result = android.os.Bundle()
        when (method) {
            "android:createDocument" -> {
                check(file.createNewFile())
                result.putParcelable("uri",android.net.Uri.parse("content://books.test/tree/root/document/archive"))
            }
            "android:deleteDocument" -> check(file.delete())
            else -> error(method)
        }
        return result
    }
    override fun openFile(uri: android.net.Uri, mode: String): android.os.ParcelFileDescriptor {
        if (mode == "r" && truncate) RandomAccessFile(file,"rw").use { it.setLength(12) }
        return android.os.ParcelFileDescriptor.open(file,android.os.ParcelFileDescriptor.parseMode(mode))
    }
    override fun query(uri: android.net.Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?) =
        android.database.MatrixCursor(arrayOf("_display_name")).apply {
            addRow(arrayOf(if (uri.lastPathSegment=="root") "Books" else file.name))
        }
    override fun insert(uri: android.net.Uri, values: android.content.ContentValues?) = error("insert")
    override fun update(uri: android.net.Uri, values: android.content.ContentValues?, selection: String?, selectionArgs: Array<out String>?) = error("update")
    override fun delete(uri: android.net.Uri, selection: String?, selectionArgs: Array<out String>?) = error("delete")
    override fun getType(uri: android.net.Uri) = "application/octet-stream"
}
