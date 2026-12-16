package com.example.myapplication

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BookmarkExportTest {
    @Test fun bookmarksSurviveProgressUpdatesAndFolderRefresh() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = LibraryStore(context)
        val book = Book("content://test/book", "Book.pdf", pages = 10, bookmarks = setOf(0, 6))
        store.save(listOf(Shelf(name = "Books", books = listOf(book), folder = "folder")))
        store.update { shelves -> shelves.map { it.copy(books = it.books.map { b -> b.copy(page = 8, seen = setOf(8)) }) } }
        store.update { LibraryRules.importCollection(it, listOf(Book(book.uri, "New name.pdf")), "folder") }
        assertEquals(setOf(0, 6), LibraryStore(context).read().single().books.single().bookmarks)
        // Older libraries without the new property remain readable.
        val prefs = context.getSharedPreferences("soul_library", Context.MODE_PRIVATE)
        val json = org.json.JSONArray(prefs.getString("shelves", "[]"))
        json.getJSONObject(0).getJSONArray("books").getJSONObject(0).remove("bookmarks")
        prefs.edit().putString("shelves", json.toString()).commit()
        assertTrue(store.read().single().books.single().bookmarks.isEmpty())
    }
}
