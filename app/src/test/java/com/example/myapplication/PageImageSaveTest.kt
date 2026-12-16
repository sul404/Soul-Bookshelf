package com.example.myapplication

import android.content.Context
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PageImageSaveTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun prepared(): File {
        val bitmap = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.BLUE)
        val file = File.createTempFile("test-page-", ".png", context.cacheDir)
        try { encodePageImage(bitmap, file) } finally { bitmap.recycle() }
        return file
    }
    @Test fun savedPngOpensAndMatchesPreparedImage() = runBlocking {
        val png = prepared(); val destination = File(context.cacheDir, "saved-page.png")
        try {
            savePageImage(context, png, Uri.fromFile(destination))
            assertArrayEquals(png.readBytes(), destination.readBytes())
            assertArrayEquals(byteArrayOf(-119,80,78,71,13,10,26,10), destination.readBytes().take(8).toByteArray())
            val decoded = BitmapFactory.decodeFile(destination.path)
            assertNotNull(decoded); assertEquals(120, decoded.width); assertEquals(80, decoded.height)
            assertEquals(Color.BLUE, decoded.getPixel(60,40)); decoded.recycle()
        } finally { png.delete(); destination.delete() }
        Unit
    }
    @Test fun cancellationKeepsPreparedPngForForegroundRetry() = runBlocking {
        val png = prepared(); val destination = File(context.cacheDir, "retry-page.png")
        try {
            val job = launch(start = CoroutineStart.LAZY) { savePageImage(context, png, Uri.fromFile(destination)) }
            job.cancelAndJoin()
            assertTrue(png.length() > 8)
            savePageImage(context, png, Uri.fromFile(destination))
            assertArrayEquals(png.readBytes(), destination.readBytes())
        } finally { png.delete(); destination.delete() }
        Unit
    }
    @Test fun rejectsTruncatedProviderOutputAndSupportsWriteOnlyMode() = runBlocking {
        val png = prepared()
        val written = File(context.cacheDir, "provider-write.png")
        val truncated = File(context.cacheDir, "provider-truncated.png").apply { writeBytes(byteArrayOf(1,2,3)) }
        val provider = object : ContentProvider() {
            override fun onCreate() = true
            override fun getType(uri: Uri) = "image/png"
            override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
            override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
            override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
                if (mode == "wt") throw java.io.FileNotFoundException("Only w supported")
                return if (mode == "r") ParcelFileDescriptor.open(truncated, ParcelFileDescriptor.MODE_READ_ONLY)
                    else ParcelFileDescriptor.open(written, ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE or ParcelFileDescriptor.MODE_WRITE_ONLY)
            }
        }
        provider.attachInfo(context, android.content.pm.ProviderInfo().apply { authority = "image-test"; exported = true })
        ShadowContentResolver.registerProviderInternal("image-test", provider)
        try {
            try { savePageImage(context, png, Uri.parse("content://image-test/page.png")); fail("Truncated image was reported as saved") }
            catch (expected: IllegalStateException) { assertTrue(expected.message!!.contains("incomplete")) }
            assertArrayEquals(png.readBytes(), written.readBytes())
        } finally { png.delete(); written.delete(); truncated.delete() }
        Unit
    }
}
