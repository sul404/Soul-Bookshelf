package com.example.myapplication

import android.app.Activity
import android.content.*
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CollectionRegressionTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun addingSecondAndThirdFoldersThroughPickerPreservesFirstAfterRestart() {
        ShadowContentResolver.registerProviderInternal("soul.test", FolderProvider())
        val store = LibraryStore(compose.activity)
        fun addFolder(id: String, expected: Int) {
            compose.onNodeWithTag("add-collection").performClick()
            compose.onNodeWithText("Choose folder").performClick()
            compose.runOnIdle {
                val launched = shadowOf(compose.activity).nextStartedActivityForResult
                shadowOf(compose.activity).receiveResult(launched.intent, Activity.RESULT_OK,
                    Intent().setData(Uri.parse("content://soul.test/tree/$id")).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION))
            }
            compose.waitUntil(10_000) { store.read().size == expected }
            compose.waitForIdle()
        }
        addFolder("one", 1); addFolder("two", 2)
        val firstIds = store.read().map { it.id }
        compose.activityRule.scenario.recreate(); compose.waitForIdle()
        addFolder("three", 3)
        assertTrue(store.read().map { it.id }.containsAll(firstIds))
        assertEquals(3, store.read().map { it.folder }.distinct().size)
        val shelf = store.read().last()
        compose.onNodeWithTag("collection-${shelf.id}").performClick()
        compose.onNodeWithTag("collection-files").assertExists()
        compose.onNodeWithText("Series 1.pdf").assertExists()
        compose.onNodeWithContentDescription("Back to library").performClick()
        val top = compose.onNodeWithTag("reading-area").fetchSemanticsNode().boundsInRoot
        val bottom = compose.onNodeWithTag("collections-area").fetchSemanticsNode().boundsInRoot
        assertTrue(bottom.height / (top.height + bottom.height) > .75f)
    }

    @Test fun booksFolderPickerSplitsCardsAndRepeatImportKeepsProgress() {
        ShadowContentResolver.registerProviderInternal("soul.test", FolderProvider())
        val store = LibraryStore(compose.activity)
        fun pick() {
            compose.onNodeWithTag("add-collection").performClick()
            compose.onNodeWithText("Add books folder").performClick()
            compose.runOnIdle {
                val launched = shadowOf(compose.activity).nextStartedActivityForResult
                shadowOf(compose.activity).receiveResult(launched.intent, Activity.RESULT_OK,
                    Intent().setData(Uri.parse("content://soul.test/tree/books")).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION))
            }
        }
        pick(); compose.waitUntil(10000) { store.read().size == 2 }
        val ids = store.read().map { it.id }
        assertEquals(listOf("Series 1", "Series 2"), store.read().map { it.name })
        compose.runOnIdle { store.update { all -> all.map { it.copy(books=listOf(it.books.single().copy(page=2, pages=7, seen=setOf(0,1,2)))) } } }
        compose.activityRule.scenario.recreate(); compose.waitForIdle()
        pick(); compose.waitForIdle()
        assertEquals(ids, store.read().map { it.id }); assertTrue(store.read().all { it.books.single().page==2 })
    }

    @Test fun completionRemovesResumeEntryOnlyWhenEveryFileIsComplete() {
        val store = LibraryStore(compose.activity)
        val first = Book("content://soul.test/a", "a.pdf", pages = 1, seen = setOf(0), endReached = true)
        val second = Book("content://soul.test/b", "b.pdf", pages = 2, seen = setOf(0), page = 1)
        val shelf = Shelf(name = "In progress", books = listOf(first, second), lastBook = second.uri)
        compose.runOnIdle { store.save(listOf(shelf)) }
        compose.activityRule.scenario.recreate(); compose.waitForIdle()
        compose.onNodeWithContentDescription("Resume In progress").assertExists()
        compose.runOnIdle { store.update { listOf(shelf.copy(books = listOf(first, second.copy(seen = setOf(0, 1), endReached = true)))) } }
        compose.activityRule.scenario.recreate(); compose.waitForIdle()
        compose.onNodeWithContentDescription("Resume In progress").assertDoesNotExist()
        compose.onNodeWithContentDescription("Collection completed").assertExists()
    }
}

class FolderProvider : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val folder = uri.pathSegments.getOrNull(1) ?: "one"
        return MatrixCursor(projection!!).apply { addRow(arrayOf<Any>("$folder/file1", "Series 1.pdf", "application/pdf", 128L, 1L)); if (folder == "books") addRow(arrayOf<Any>("$folder/file2", "Series 2.pdf", "application/pdf", 128L, 1L)) }
    }
    override fun getType(uri: Uri) = "application/pdf"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
