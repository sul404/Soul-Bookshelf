package com.example.myapplication

import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.ComponentActivity
import android.view.View
import android.view.ViewGroup
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReaderGestureTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val document = object : PdfPages {
        override val shapes = List(4) { PageShape(300, 650) }
        override fun render(page: DisplayPage, requestedWidth: Int, rtl: Boolean) = Bitmap.createBitmap(300, 650, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.rgb(220 - page.source * 15, 225, 230)) }
    }
    @Test fun scrubAndBoundaryPullsNavigateOnlyAfterConfirmation() {
        var latestPage = 0; var previous = 0; var next = 0; var reachedEnd = false
        compose.setContent { SoulTheme(AppAppearance.DARK) { ReaderPages(document, Book("test", "test.pdf"), ReaderSettings(), Modifier.fillMaxSize(),
            onProgress = { page, _, _, _, _ -> latestPage = page }, onEndReached = { reachedEnd = true }, previousFile = "Previous.pdf", nextFile = "Next.pdf", onPreviousFile = { previous++ }, onNextFile = { next++ }) } }
        compose.waitForIdle()
        compose.onNodeWithTag("page-scrubber").performTouchInput { swipeLeft() }
        compose.waitUntil(5_000) { latestPage > 0 }
        compose.onNodeWithTag("reader-pages").performScrollToIndex(3)
        repeat(3) { compose.onNodeWithTag("reader-pages").performTouchInput { swipe(Offset(centerX, height * .65f), Offset(centerX, height * .15f), 500) }; compose.waitForIdle() }
        compose.onAllNodesWithText("Next file")[0].assertExists()
        assertTrue(reachedEnd); assertEquals(0, next)
        compose.onNodeWithText("Open").performClick(); assertEquals(1, next)
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithTag("reader-pages").performScrollToIndex(0)
        repeat(2) { compose.onNodeWithTag("reader-pages").performTouchInput { swipe(Offset(centerX, height * .2f), Offset(centerX, height * .7f), 500) }; compose.waitForIdle() }
        compose.onAllNodesWithText("Previous file")[0].assertExists()
        assertEquals(0, previous)
        compose.onNodeWithText("Open").performClick(); assertEquals(1, previous)
    }
    private fun pageViews(view: View = compose.activity.window.decorView): List<ZoomPageView> =
        if (view is ZoomPageView) listOf(view) else if (view is ViewGroup) (0 until view.childCount).flatMap { pageViews(view.getChildAt(it)) } else emptyList()

    @Test fun sharedZoomAcrossPagesAndFileButtons() {
        var latestPage=0; var previous=0; var next=0
        compose.setContent { SoulTheme(AppAppearance.DARK) { ReaderPages(document, Book("zoom", "zoom.pdf"), ReaderSettings(), Modifier.fillMaxSize(),
            onProgress={page,_,_,_,_-> latestPage=page},onEndReached={},previousFile="before.pdf",nextFile="after.pdf",onPreviousFile={previous++},onNextFile={next++}) } }
        compose.waitUntil(5000) { pageViews().isNotEmpty() }
        var originalHeight=0
        compose.runOnIdle { originalHeight=pageViews().first().height; pageViews().first().onZoom(2f) }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(originalHeight*2,pageViews().first().height) }
        compose.onNodeWithTag("reader-pages").performScrollToIndex(1)
        compose.waitUntil(5000) { latestPage==1 }
        compose.runOnIdle { assertTrue(pageViews().all { it.height==originalHeight*2 }) }
        compose.onNodeWithText("Page 2 / 4").assertExists()
        compose.onNodeWithText("Previous file").performClick()
        compose.onNodeWithText("Next file").performClick()
        assertEquals(1,previous);assertEquals(1,next)
        compose.runOnIdle { pageViews().first().onZoom(1f) }
        compose.waitForIdle()
        compose.runOnIdle { assertTrue(pageViews().all { it.height==originalHeight }) }
    }

    @Test fun bookmarkListJumpsAndExportUsesCurrentSourcePage() {
        val book = androidx.compose.runtime.mutableStateOf(Book("marked", "marked.pdf"))
        var exported = -1
        compose.setContent { SoulTheme(AppAppearance.DARK) { ReaderPages(document, book.value, ReaderSettings(), Modifier.fillMaxSize(),
            onProgress = { _, _, _, _, _ -> }, onEndReached = {}, previousFile = null, nextFile = null,
            onPreviousFile = {}, onNextFile = {}, onBookmark = { page -> book.value = book.value.copy(bookmarks =
                if (page in book.value.bookmarks) book.value.bookmarks - page else book.value.bookmarks + page) },
            onExport = { exported = it }) } }
        compose.onNodeWithTag("reader-pages").performScrollToIndex(2)
        compose.onNodeWithContentDescription("Bookmark page").performClick()
        compose.runOnIdle { assertEquals(setOf(2), book.value.bookmarks) }
        compose.onNodeWithTag("reader-pages").performScrollToIndex(0)
        compose.onNodeWithContentDescription("Page options").performClick()
        compose.onNodeWithText("Bookmarks (1)").performClick()
        compose.onNodeWithText("Page 3").performClick()
        compose.onNodeWithText("Page 3 / 4").assertExists()
        compose.onNodeWithContentDescription("Page options").performClick()
        compose.onNodeWithText("Save full page as image").performClick()
        assertEquals(2, exported)
        compose.onNodeWithContentDescription("Remove bookmark").performClick()
        compose.runOnIdle { assertTrue(book.value.bookmarks.isEmpty()) }
    }

}
