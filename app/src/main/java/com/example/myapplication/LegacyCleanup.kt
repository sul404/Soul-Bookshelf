package com.example.myapplication

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** One-time removal of packs downloaded by 1.3/1.4, without loading the removed SDK. */
internal suspend fun removeLegacyTranslation(context: Context) = withContext(Dispatchers.IO) {
    val prefs = context.getSharedPreferences("maintenance", Context.MODE_PRIVATE)
    if (prefs.getBoolean("translation_removed_15", false)) return@withContext
    val parent = context.noBackupFilesDir.canonicalFile
    val root = File(parent, "com.google.mlkit.translate.models").canonicalFile
    if (root.parentFile != parent) return@withContext
    var removed = true
    if (root.exists()) root.walkBottomUp().forEach { file ->
        ensureActive()
        val resolved = file.canonicalFile
        if (resolved == root || resolved.path.startsWith(root.path + File.separator)) {
            if (!file.delete() && file.exists()) removed = false
        } else removed = false
    }
    context.getSharedPreferences("translation", Context.MODE_PRIVATE).edit().clear().apply()
    if (removed) prefs.edit().putBoolean("translation_removed_15", true).apply()
}
