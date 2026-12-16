package com.example.myapplication

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
class LegacyCleanupTest {
    @Test fun removesOnlyOldLanguagePacksAndKeepsLibrary() = runBlocking {
        val context=ApplicationProvider.getApplicationContext<Context>()
        val root=File(context.noBackupFilesDir,"com.google.mlkit.translate.models")
        val pack=File(root,"ar/1/model.tflite").apply { parentFile!!.mkdirs();writeText("old model") }
        val unrelated=File(context.noBackupFilesDir,"keep.pdf").apply { writeText("keep") }
        val book=Book("content://keep/file","Keep.pdf",pages=8,page=4)
        val store=LibraryStore(context)
        store.save(listOf(Shelf(name="Keep",books=listOf(book))))
        removeLegacyTranslation(context)
        assertFalse(pack.exists());assertFalse(root.exists())
        assertTrue(unrelated.exists());assertEquals(book,store.read().single().books.single())
        removeLegacyTranslation(context)
        assertTrue(unrelated.exists())
        unrelated.delete()
        Unit
    }
}
