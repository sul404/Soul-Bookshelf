package com.example.myapplication

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28], qualifiers="w411dp-h891dp-xhdpi")
class BulkRemovalTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private fun seed() {
        compose.runOnIdle {
            LibraryStore(compose.activity).save(listOf(
                Shelf(id="a",name="A",books=listOf(Book("content://one","One.pdf"),Book("content://two","Two.pdf")),lastBook="content://one"),
                Shelf(id="b",name="B",books=listOf(Book("content://three","Three.pdf")))))
        }
        compose.activityRule.scenario.recreate(); compose.waitForIdle()
    }
    @Test fun librarySelectAllCancelDeselectAndManualRemove() {
        seed()
        compose.onNodeWithText("Select collections").performClick()
        compose.onNodeWithText("Select all").performClick()
        compose.onNodeWithText("2 selected").assertExists()
        compose.onNodeWithContentDescription("Remove selected").performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(2,LibraryStore(compose.activity).read().size)
        compose.onNodeWithText("Deselect all").performClick()
        compose.onNodeWithContentDescription("Remove selected").assertIsNotEnabled()
        compose.onNodeWithTag("collection-a").performClick()
        compose.onNodeWithContentDescription("Remove selected").performClick()
        compose.onNodeWithText("Remove",useUnmergedTree=true).performClick()
        assertEquals(listOf("b"),LibraryStore(compose.activity).read().map { it.id })
        compose.activityRule.scenario.recreate(); compose.waitForIdle()
        compose.onNodeWithTag("collection-a").assertDoesNotExist()
    }
    @Test fun fileSelectionRemovesResumeReferenceAndEmptyCollection() {
        seed()
        compose.onNodeWithTag("collection-a").performClick()
        compose.onNodeWithTag("file-content://one").performTouchInput { longClick() }
        compose.onNodeWithText("1 selected").assertExists()
        compose.onNodeWithContentDescription("Remove selected").performClick()
        compose.onNodeWithText("Remove",useUnmergedTree=true).performClick()
        val remaining = LibraryStore(compose.activity).read().first()
        assertNull(remaining.lastBook); assertEquals("content://two",remaining.books.single().uri)
        compose.onNodeWithContentDescription("Collection options").performClick()
        compose.onNodeWithText("Select files").performClick()
        compose.onNodeWithText("Select all").performClick()
        compose.onNodeWithContentDescription("Remove selected").performClick()
        compose.onNodeWithText("Remove",useUnmergedTree=true).performClick()
        compose.onNodeWithTag("add-collection").assertExists()
        assertEquals(listOf("b"),LibraryStore(compose.activity).read().map { it.id })
    }
}
