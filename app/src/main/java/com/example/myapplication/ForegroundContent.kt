package com.example.myapplication

import android.app.DownloadManager
import android.app.job.JobScheduler
import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/** Dispose synchronously on STOP, even when Compose's frame clock is already paused. */
@Composable internal fun ForegroundContent(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val parent = rememberCompositionContext()
    val current by rememberUpdatedState(content)
    val view = remember(context) { ComposeView(context) }
    AndroidView(factory = { view.apply { setParentCompositionContext(parent) } }, modifier = Modifier.fillMaxSize())
    DisposableEffect(view, lifecycle) {
        fun show() { view.setContent { current() } }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> show()
                Lifecycle.Event.ON_STOP -> view.disposeComposition()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) show()
        onDispose { lifecycle.removeObserver(observer); view.disposeComposition() }
    }
}

internal object ForegroundWork {
    // Cancel leftover jobs/downloads from pre-1.5 installs. Android scopes this query to our UID.
    fun cancelScheduled(context: Context) {
        context.getSystemService(JobScheduler::class.java)?.cancelAll()
        val downloads = context.getSystemService(DownloadManager::class.java) ?: return
        runCatching {
            downloads.query(DownloadManager.Query().setFilterByStatus(DownloadManager.STATUS_PENDING or DownloadManager.STATUS_RUNNING or DownloadManager.STATUS_PAUSED))?.use { cursor ->
                val column = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
                val ids = mutableListOf<Long>()
                while (cursor.moveToNext()) ids.add(cursor.getLong(column))
                if (ids.isNotEmpty()) downloads.remove(*ids.toLongArray())
            }
        }
    }
}
