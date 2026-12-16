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
        assertEquals("B.pdf",merged[1].books.single().name)
        val reset=shelf.resetReading(setOf(b.uri))
        assertEquals(0,reset.books.first().page)
        assertEquals(a,reset.books.last())
        assertEquals(setOf(2),reset.books.first().bookmarks)
        assertNull(shelf.resetReading(setOf(a.uri,b.uri)).lastBook)
    }
}
