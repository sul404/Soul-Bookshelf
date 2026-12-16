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
@Config(sdk = [28], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppearanceRegressionTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun independentPackageAndThemeSelectionSurviveRecreation() {
        assertEquals("com.soul.pdf", compose.activity.packageName)
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Dark", useUnmergedTree = true).performClick()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
        assertEquals(AppAppearance.DARK, LibraryStore(compose.activity).settings().appearance)
        screenshot("dark")
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Light", useUnmergedTree = true).performClick()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
        assertEquals(AppAppearance.LIGHT, LibraryStore(compose.activity).settings().appearance)
        screenshot("light")
        compose.activityRule.scenario.recreate()
        compose.waitForIdle()
        assertEquals(AppAppearance.LIGHT, LibraryStore(compose.activity).settings().appearance)
        compose.onNodeWithContentDescription("Settings").assertExists()
        compose.onNodeWithTag("add-collection").assertExists()
    }

    @Test fun everyIconAndNewReadingLogoInflateAndDraw() {
        val bitmap = Bitmap.createBitmap(432, 432, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        SoulSymbol.entries.forEach { symbol ->
            val drawable = compose.activity.getDrawable(symbol.resource)!!
            drawable.setBounds(0, 0, 432, 432); drawable.draw(canvas)
        }
        bitmap.eraseColor(android.graphics.Color.TRANSPARENT)
        val logo = compose.activity.getDrawable(R.mipmap.ic_launcher)!!
        logo.setBounds(0, 0, 432, 432); logo.draw(canvas)
        val folder = File("build/reports/soul-ui").apply { mkdirs() }
        File(folder, "logo.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertNotEquals(0, bitmap.getPixel(216, 216))
        bitmap.recycle()
    }

    private fun screenshot(name: String) {
        compose.runOnIdle {
            val view = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val folder = File("build/reports/soul-ui").apply { mkdirs() }
            File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }
}
