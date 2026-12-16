package com.example.myapplication

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalBookTest {
    @Test fun formattedArabicBookSurvivesClosingAndLibraryReload() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = PersonalBookStore(context)
        val id = UUID.randomUUID().toString()
        store.save(id, NoteDocument())
        val expected = NoteDocument("<div dir=\"rtl\" style=\"text-align:justify\"><b>كتابي</b> <i style=\"color:#e66969;font-size:24px\">الجديد</i></div>", "كتابي الجديد", 180)
        NoteWriter(store, id, store.read(id)).use { writer ->
            repeat(20) { writer.update(NoteDocument("<div>$it</div>", "$it")) }
            writer.update(expected)
        }
        assertEquals(expected, PersonalBookStore(context).read(id))
        val library = LibraryStore(context)
        val book = Book("soul-note://$id", "My book", noteId = id)
        library.save(listOf(Shelf(name = "My book", books = listOf(book))))
        assertEquals(id, LibraryStore(context).read().single().books.single().noteId)
        assertEquals(expected, store.read(id))
    }
    @Test fun flushKeepsLatestEditAndClosedWriterCannotOverwriteIt() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = PersonalBookStore(context)
        val id = UUID.randomUUID().toString()
        store.save(id, NoteDocument())
        val writer = NoteWriter(store, id, store.read(id))
        val first = NoteDocument("<div>First</div>", "First")
        writer.update(first); writer.flush()
        assertEquals(first, store.read(id))
        val last = NoteDocument("<div>Last</div>", "Last")
        writer.update(last); writer.close()
        writer.update(first)
        assertEquals(last, store.read(id))
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsPathsOutsideBookStorage() {
        PersonalBookStore(ApplicationProvider.getApplicationContext()).save("../library", NoteDocument())
    }
}
