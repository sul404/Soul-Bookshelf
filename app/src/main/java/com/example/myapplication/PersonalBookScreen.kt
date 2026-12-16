package com.example.myapplication

import androidx.activity.compose.BackHandler
import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.*
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream

private class NoteBridge(private val writer: NoteWriter) {
    @JavascriptInterface fun changed(html: String, text: String, scroll: Int) {
        writer.update(NoteDocument(html, text, scroll.coerceAtLeast(0)))
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable internal fun PersonalBookScreen(book: Book, onBack: () -> Unit, onAddImage: () -> Unit = {}) {
    val context = LocalContext.current
    val id = requireNotNull(book.noteId)
    val store = remember { PersonalBookStore(context.applicationContext) }
    val document by produceState<Result<NoteDocument>?>(null, id) {
        value = withContext(Dispatchers.IO) { runCatching { store.read(id) } }
    }
    val colors = MaterialTheme.colorScheme
    var saveStatus by remember(id) { mutableStateOf("Saved on this device") }
    var saveBeforeExit by remember(id) { mutableStateOf<(() -> Boolean)?>(null) }
    fun exitEditor() { if (saveBeforeExit?.invoke() != false) onBack() }
    BackHandler { exitEditor() }
    val main = remember { Handler(Looper.getMainLooper()) }
    Column(Modifier.fillMaxSize().background(pageGradient()).imePadding()) {
        Row(Modifier.fillMaxWidth().displayCutoutPadding().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            SoulIconButton(SoulSymbol.NEXT, "Back to collection", onClick = { exitEditor() })
            Column(Modifier.weight(1f)) {
                Text(book.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                Text(saveStatus, fontSize = 10.sp, color = SoulMuted)
            }
            SoulIconButton(SoulSymbol.IMAGE, "Insert image", onClick = { if (saveBeforeExit?.invoke() != false) onAddImage() })
        }
        val loaded = document
        when {
            loaded == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            loaded.isFailure -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { Text("Cannot open this personal book. Its saved content has not been changed.") }
            else -> key(id) {
                val writer = remember { NoteWriter(store, id, loaded.getOrThrow()) { done -> main.post { saveStatus = done } } }
                fun color(value: Int) = String.format("#%06X", value and 0xFFFFFF)
                val web = remember { WebView(context).apply {
                    setBackgroundColor(colors.background.toArgb())
                    settings.javaScriptEnabled = true
                    settings.allowFileAccess = false; settings.allowContentAccess = false
                    settings.blockNetworkLoads = true; settings.domStorageEnabled = false
                    settings.cacheMode = WebSettings.LOAD_NO_CACHE
                    isVerticalScrollBarEnabled = false
                    addJavascriptInterface(NoteBridge(writer), "SoulNotes")
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?) = true
                        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?) = NoteImages.response(context, id, request?.url)
                        override fun onPageFinished(view: WebView, url: String?) {
                            val note = loaded.getOrThrow()
                            val args = listOf(JSONObject.quote(note.html), note.scroll.toString(),
                                JSONObject.quote(color(colors.background.toArgb())), JSONObject.quote(color(colors.surface.toArgb())),
                                JSONObject.quote(color(colors.onSurface.toArgb())), JSONObject.quote(color(colors.outlineVariant.toArgb())))
                            view.evaluateJavascript("initialize(${args.joinToString(",")})", null)
                        }
                    }
                    loadDataWithBaseURL("https://soul.invalid/", context.assets.open("editor.html").bufferedReader().use { it.readText() }, "text/html", "utf-8", null)
                } }
                AndroidView(factory = { web }, modifier = Modifier.fillMaxWidth().weight(1f))
                DisposableEffect(web) {
                    saveBeforeExit = {
                        try { writer.flush(); true } catch (_: Exception) {
                            saveStatus = "Save failed · Check storage"; false
                        }
                    }
                    onDispose {
                        saveBeforeExit = null
                        web.removeJavascriptInterface("SoulNotes"); web.stopLoading(); web.onPause(); web.destroy()
                        try { writer.close() } catch (_: Exception) { Toast.makeText(context, "Could not save changes. Check device storage.", Toast.LENGTH_LONG).show() }
                    }
                }
            }
        }
    }
}
