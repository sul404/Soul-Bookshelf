package com.example.myapplication

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28], qualifiers="w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryLayoutTest {
    @get:Rule val compose=createAndroidComposeRule<MainActivity>()
    private fun seed(): List<Shelf> {
        val shelves=(1..3).map { n ->
            val b=Book("content://test/book$n","Book $n.pdf",pages=20,page=7,offset=.4f,seen=setOf(1,2,7))
            Shelf(id="s$n",name="Collection $n",books=listOf(b),lastBook=b.uri,lastRead=n.toLong())
        }
        compose.runOnIdle { LibraryStore(compose.activity).save(shelves) }
        compose.activityRule.scenario.recreate();compose.waitForIdle()
        return shelves
    }
    @Test fun longPressRemovalRequiresConfirmationPreservesProgressAndShrinksSection() {
        val shelves=seed()
        val before=compose.onNodeWithTag("collections-divider").fetchSemanticsNode().boundsInRoot.top
        compose.onNodeWithTag("resume-s1").performTouchInput { longClick() }
        compose.onNodeWithText("Remove from continue reading?").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        assertFalse(LibraryStore(compose.activity).read().first().resumeHidden)
        compose.onNodeWithTag("resume-s1").performTouchInput { longClick() }
        compose.onNodeWithText("Remove",useUnmergedTree=true).performClick()
        compose.onNodeWithTag("resume-s1").assertDoesNotExist()
        val after=compose.onNodeWithTag("collections-divider").fetchSemanticsNode().boundsInRoot.top
        assertTrue(after<before)
        val stored=LibraryStore(compose.activity).read().first()
        assertTrue(stored.resumeHidden);assertEquals(shelves.first().books,stored.books)
        compose.activityRule.scenario.recreate();compose.waitForIdle()
        compose.onNodeWithTag("resume-s1").assertDoesNotExist()
        compose.onNodeWithTag("collection-s1").assertExists()
    }
    @Test fun twoOrThreePaperCardsPersistAndAreLeftToRight() {
        seed()
        val add=compose.onNodeWithTag("add-collection").fetchSemanticsNode().boundsInRoot
        val first=compose.onNodeWithTag("collection-s1").fetchSemanticsNode().boundsInRoot
        val second=compose.onNodeWithTag("collection-s2").fetchSemanticsNode().boundsInRoot
        assertEquals(.7071f,first.width/first.height,.015f)
        assertTrue(first.left>add.left);assertEquals(add.top,first.top,1f);assertTrue(second.top>first.top)
        compose.onNodeWithText("2 / row").performClick()
        compose.onNodeWithText("3 per row").performClick()
        assertEquals(3,LibraryStore(compose.activity).settings().collectionColumns)
        val firstThree=compose.onNodeWithTag("collection-s1").fetchSemanticsNode().boundsInRoot
        val secondThree=compose.onNodeWithTag("collection-s2").fetchSemanticsNode().boundsInRoot
        assertEquals(firstThree.top,secondThree.top,1f);assertTrue(secondThree.left>firstThree.left)
        assertEquals(.7071f,firstThree.width/firstThree.height,.015f)
        screenshot("library-three-columns")
        compose.activityRule.scenario.recreate();compose.waitForIdle()
        compose.onNodeWithText("3 / row").assertExists()
        assertFalse(LibraryStore(compose.activity).settings().keepAwake)
    }
    private fun screenshot(name:String) { compose.runOnIdle {
        val view=compose.activity.window.decorView
        val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap));val folder=File("build/reports/soul-ui").apply { mkdirs() }
        File(folder,"$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) };bitmap.recycle()
    } }
}
