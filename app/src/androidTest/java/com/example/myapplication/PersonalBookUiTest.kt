package com.example.myapplication

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PersonalBookUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    @Test fun createsPersonalBookAndKeepsItAfterRecreation() {
        compose.onNodeWithTag("add-collection").performClick()
        compose.onNodeWithText("Create personal book").performClick()
        compose.onNodeWithText("Book title").performTextInput("My writing")
        compose.onNodeWithText("Create", useUnmergedTree = true).performClick()
        compose.waitUntil(5000) { LibraryStore(compose.activity).read().any { it.name == "My writing" } }
        compose.onNodeWithContentDescription("Back to collection").performClick()
        val book = LibraryStore(compose.activity).read().first { it.name == "My writing" }.books.single()
        assertNotNull(book.noteId)
        assertEquals("", PersonalBookStore(compose.activity).read(book.noteId!!).text)
        compose.activityRule.scenario.recreate(); compose.waitForIdle()
        compose.onNodeWithText("Personal book · Tap to write").assertExists()
    }
}
