package com.example.myapplication

import android.app.Activity
import android.graphics.Bitmap
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest

@Composable
fun ReaderScreen(book: Book, settings: ReaderSettings, onBack: () -> Unit, onFiles: () -> Unit,
    onSettings: () -> Unit, onProgress: (Int, Int, Float, Int, Set<Int>) -> Unit,
    onEndReached: () -> Unit, previousFile: String?, nextFile: String?, onPreviousFile: () -> Unit, onNextFile: () -> Unit, onBookmark: (Int) -> Unit = {}, onExport: (Int) -> Unit = {}) {
    var controlsVisible by remember(book.uri) { mutableStateOf(true) }
    val context = LocalContext.current
    var session by remember(book.uri) { mutableStateOf<PdfSession?>(null) }
    var failure by remember(book.uri) { mutableStateOf<String?>(null) }
    val progress by rememberUpdatedState(onProgress)
    LaunchedEffect(book.uri) {
        try { session = PdfSession.open(context.applicationContext, book.uri) }
        catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; failure = "Cannot open this PDF. It may have moved, been deleted, or require a password. Select it again from your library." }
    }
    DisposableEffect(session) { val current = session; onDispose { current?.closeAsync() } }
    val activity = context as? Activity
    DisposableEffect(Unit) {
        val oldBrightness = activity?.window?.attributes?.screenBrightness ?: -1f
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); activity?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = oldBrightness } } }
    }
    DisposableEffect(settings.keepAwake) {
        if (settings.keepAwake) activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    LaunchedEffect(settings.brightness) { activity?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = settings.brightness.coerceAtLeast(.2f) } } }
    Box(Modifier.fillMaxSize()) {
        if (failure != null) Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) { Text(failure!!) }
        else if (session == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else key(book.uri) { ReaderPages(session!!, book, settings, Modifier.fillMaxSize(), progress, onEndReached, previousFile, nextFile, onPreviousFile, onNextFile, controlsVisible, { controlsVisible = !controlsVisible }, onBookmark, onExport) }
        if (controlsVisible) CompositionLocalProvider(LocalContentColor provides Color.White) {
            Row(Modifier.fillMaxWidth().background(readerGradient(true)).displayCutoutPadding().height(60.dp).padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                SoulIconButton(SoulSymbol.NEXT, "Back to collection", onClick = onBack)
                Text(book.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
                SoulIconButton(SoulSymbol.FOLDER, "Collection files", onClick = onFiles)
                SoulIconButton(SoulSymbol.SETTINGS, "Reading settings", onClick = onSettings)
            }
        }
    }
}

internal fun readerGradient(top: Boolean = false): Brush {
    val colors = listOf(Color.Transparent, Color.Black.copy(alpha = .2f), Color.Black.copy(alpha = .55f), Color.Black.copy(alpha = .82f), Color.Black.copy(alpha = .96f))
    return Brush.verticalGradient(if (top) colors.reversed() else colors)
}

private data class ReadingPosition(val index: Int, val fraction: Float)

@Composable
internal fun ReaderPages(session: PdfPages, book: Book, settings: ReaderSettings, modifier: Modifier,
    onProgress: (Int, Int, Float, Int, Set<Int>) -> Unit, onEndReached: () -> Unit,
    previousFile: String?, nextFile: String?, onPreviousFile: () -> Unit, onNextFile: () -> Unit,
    controlsVisible: Boolean = true, onToggleControls: () -> Unit = {}, onBookmark: (Int) -> Unit = {}, onExport: (Int) -> Unit = {}) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableFloatStateOf(0f) }
    val pages = remember(session, settings.spread) { displayPages(session.shapes, settings.spread) }
    var position by remember { mutableStateOf(ReadingPosition(pages.indexOfFirst { it.source == book.page && it.part == book.part }.coerceAtLeast(0), book.offset)) }
    val offset = remember { ReadingOffset(book.offset) }
    val pending = remember(session) { ProgressBuffer() }
    // Source-page anchors survive switching between complete, rotated, and split spreads.
    var anchor by remember { mutableStateOf(book.page to book.part) }
    var showBookmarks by remember { mutableStateOf(false) }
    var pageMenu by remember { mutableStateOf(false) }
    var jump by remember { mutableStateOf(false) }
    var pageInput by remember { mutableStateOf("") }
    var ready by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val bookList = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val callback by rememberUpdatedState(onProgress)
    val seenReady = remember(session, settings.spread) { mutableStateMapOf<Int, Boolean>() }
    val density = LocalDensity.current
    var edgePrompt by remember { mutableStateOf(0) }
    var pullDistance by remember { mutableStateOf(0f) }
    var reportedEnd by remember { mutableStateOf(book.endReached) }
    val endCallback by rememberUpdatedState(onEndReached)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val widthPx = with(density) { maxWidth.roundToPx() }
        val availableWidth = widthPx.coerceAtLeast(1)
        val baseWidth = session.shapes.first().width
        fun pageWidth(p: DisplayPage): Int = if (settings.normalize) availableWidth else
            (availableWidth * (p.width.toFloat() / baseWidth).coerceAtMost(1f)).toInt().coerceAtLeast(1)
        fun pageHeight(p: DisplayPage) = (pageWidth(p).toFloat() * p.height / p.width * zoom).toInt().coerceAtLeast(1)
        fun changeZoom(value: Float) {
            val active = if (settings.continuous) list else bookList
            val index = active.firstVisibleItemIndex
            val offset = (active.firstVisibleItemScrollOffset * value / zoom).toInt()
            zoom = value
            if (value == 1f) pan = 0f
            scope.launch { active.scrollToItem(index, offset) }
        }
        fun report(index: Int, fraction: Float) {
            val p = pages.getOrNull(index) ?: return
            offset.fraction = fraction
            if (position.index != index) position = ReadingPosition(index, 0f)
            anchor = p.source to p.part
            val visible = if (settings.continuous) list.layoutInfo.visibleItemsInfo.filter {
                it.offset < list.layoutInfo.viewportEndOffset - with(density) { 60.dp.roundToPx() } && it.offset + it.size > list.layoutInfo.viewportStartOffset
            }.map { it.index } else listOf(index)
            val viewed = visible.filter { seenReady[it] == true }.mapNotNull { pages.getOrNull(it)?.source }.toSet()
            pending.record(p.source, p.part, fraction, session.shapes.size, viewed)
        }
        LaunchedEffect(settings.spread, settings.continuous, settings.normalize, widthPx) {
            ready = false
            val index = pages.indexOfFirst { it.source == anchor.first && it.part == anchor.second }.takeIf { it >= 0 }
                ?: pages.indexOfFirst { it.source == anchor.first }.coerceAtLeast(0)
            position = ReadingPosition(index, offset.fraction)
            if (settings.continuous) list.scrollToItem(index, (offset.fraction * pageHeight(pages[index])).toInt())
            ready = true
        }
        LaunchedEffect(list, pages, settings.continuous, ready, zoom) {
            if (settings.continuous && ready) snapshotFlow { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }
                .distinctUntilChanged().collect { (index, offset) ->
                    val p = pages.getOrNull(index) ?: return@collect
                    report(index, (offset.toFloat() / pageHeight(p)).coerceIn(0f, 1f))
                }
        }
        LaunchedEffect(position.index, seenReady.size, ready, settings.continuous) {
            if (ready) { delay(180); report(position.index, offset.fraction) }
        }
        val activeList = if (settings.continuous) list else bookList
        DisposableEffect(session) { onDispose { pending.flush(callback) } }
        LaunchedEffect(activeList, position.index, seenReady.size, ready, widthPx, settings.rtl, settings.normalize) {
            snapshotFlow { activeList.isScrollInProgress }.collectLatest { scrolling ->
                if (!scrolling && ready) {
                    delay(250)
                    pending.flush(callback)
                    // Prepare just one following page after scrolling settles, never the whole document.
                    pages.getOrNull(position.index + 1)?.let { next ->
                        withContext(Dispatchers.IO) {
                            ensureActive()
                            try { session.render(next, pageWidth(next), settings.rtl) }
                            catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                        }
                    }
                }
            }
        }
        val navigationIndex by rememberUpdatedState(position.index)
        val threshold = with(density) { 54.dp.toPx() }
        val edgeConnection = remember(activeList, pages, settings.continuous, previousFile, nextFile) { object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                val atStart = !activeList.canScrollBackward && (settings.continuous || navigationIndex == 0)
                val atEnd = !activeList.canScrollForward && (settings.continuous || navigationIndex == pages.lastIndex)
                if (available.y > 0 && atStart && previousFile != null) { pullDistance = pullDistance.coerceAtLeast(0f) + available.y; if (pullDistance > threshold) edgePrompt = -1 }
                else if (available.y < 0 && atEnd && nextFile != null) { pullDistance = pullDistance.coerceAtMost(0f) + available.y; if (pullDistance < -threshold) edgePrompt = 1 }
                else if (consumed.y != 0f) { pullDistance = 0f; edgePrompt = 0 }
                return Offset.Zero
            }
        } }
        LaunchedEffect(activeList, pages, ready, seenReady[pages.lastIndex], position.index) {
            if (ready && !reportedEnd) snapshotFlow { !activeList.canScrollForward && (if (settings.continuous) activeList.layoutInfo.visibleItemsInfo.any { it.index == pages.lastIndex } else position.index == pages.lastIndex) }
                .collect { atEnd -> if (atEnd && seenReady[pages.lastIndex] == true && !reportedEnd) { reportedEnd = true; endCallback() } }
        }
        fun go(index: Int) { edgePrompt = 0; pullDistance = 0f; val n = index.coerceIn(0, pages.lastIndex); if (settings.continuous) scope.launch { list.scrollToItem(n) } else report(n, 0f) }
        val currentGo by rememberUpdatedState<(Int) -> Unit>({ go(it) })
        val currentIndex by rememberUpdatedState(position.index)
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().nestedScroll(edgeConnection)) {
                if (settings.continuous) LazyColumn(state = list, modifier = Modifier.fillMaxSize().testTag("reader-pages"), contentPadding = PaddingValues(0.dp), verticalArrangement = Arrangement.spacedBy(0.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    itemsIndexed(pages, key = { _, p -> "${p.source}:${p.part}:${p.rotate}:${p.split}" }) { index, p ->
                        PdfPage(session, p, pageWidth(p), pageHeight(p), settings, zoom, pan, { changeZoom(it) }, { pan = it }, onToggleControls, onReady = { seenReady[index] = true })
                    }
                } else {
                    val p = pages[position.index.coerceIn(0, pages.lastIndex)]
                    LaunchedEffect(position.index) { bookList.scrollToItem(0, (offset.fraction * pageHeight(p)).toInt()) }
                    LaunchedEffect(bookList, position.index, ready, zoom) {
                        if (ready) snapshotFlow { bookList.firstVisibleItemScrollOffset }.distinctUntilChanged().collect { offset ->
                            report(position.index, (offset.toFloat() / pageHeight(p)).coerceIn(0f, 1f))
                        }
                    }
                    LazyColumn(state = bookList, modifier = Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, contentPadding = PaddingValues(0.dp)) {
                        item(key = "${p.source}:${p.part}:${p.rotate}") { PdfPage(session, p, pageWidth(p), pageHeight(p), settings, zoom, pan, { changeZoom(it) }, { pan = it }, onToggleControls,
                            onReady = { seenReady[position.index] = true }, onSwipe = { left -> go(position.index + if (left) 1 else -1) }) }
                    }
                }
                // No pointer handler: dimming never blocks page gestures or scrolling.
                if (settings.brightness < .5f) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = ((.5f - settings.brightness) / .5f * .8f).coerceIn(0f, .8f))))
            }
            if (edgePrompt != 0) Surface(modifier = Modifier.align(if (edgePrompt < 0) Alignment.TopCenter else Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, top = if (edgePrompt < 0) 68.dp else 8.dp, bottom = if (edgePrompt > 0) 112.dp else 0.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp), tonalElevation = 6.dp) {
                Column(Modifier.padding(10.dp)) { Text(if (edgePrompt > 0) "Next file" else "Previous file", fontSize = 12.sp); Text(if (edgePrompt > 0) nextFile.orEmpty() else previousFile.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp); Row {
                    TextButton(onClick = { if (edgePrompt > 0) onNextFile() else onPreviousFile() }) { IconLabel(SoulSymbol.FILE, "Open") }
                    TextButton(onClick = { edgePrompt = 0; pullDistance = 0f }) { Text("Cancel") }
                } }
            }
            if (controlsVisible) CompositionLocalProvider(LocalContentColor provides Color.White) {
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(readerGradient()).padding(top = 12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(enabled = previousFile != null, onClick = onPreviousFile, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { SoulIcon(SoulSymbol.NEXT); Text("Previous file", fontSize = 12.sp) }
                TextButton(enabled = nextFile != null, onClick = onNextFile, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text("Next file", fontSize = 12.sp); SoulIcon(SoulSymbol.PREVIOUS) }
            }
            Row(Modifier.fillMaxWidth().height(48.dp).testTag("page-scrubber")
                .pointerInput(pages.size, widthPx) {
                    var start = 0; var distance = 0f
                    detectHorizontalDragGestures(onDragStart = { start = currentIndex; distance = 0f }, onHorizontalDrag = { change, amount ->
                        change.consume(); distance += amount
                        val step = (distance / (widthPx.toFloat() / minOf(pages.size.coerceAtLeast(2), 40))).toInt()
                        currentGo((start - step).coerceIn(0, pages.lastIndex))
                    })
                }, horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                val sourcePage = pages[position.index.coerceIn(0, pages.lastIndex)].source
                SoulIconButton(if (sourcePage in book.bookmarks) SoulSymbol.BOOKMARKED else SoulSymbol.BOOKMARK,
                    if (sourcePage in book.bookmarks) "Remove bookmark" else "Bookmark page", onClick = { onBookmark(sourcePage) })
                SoulIconButton(SoulSymbol.NEXT, "Previous page", enabled = position.index > 0, onClick = { go(position.index - 1) })
                TextButton(colors = ButtonDefaults.textButtonColors(contentColor = Color.White), onClick = { pageInput = (pages[position.index.coerceIn(0, pages.lastIndex)].source + 1).toString(); jump = true }) {
                    val p = pages[position.index.coerceIn(0, pages.lastIndex)]
                    Text("Page ${p.source + 1} / ${session.shapes.size}${if (p.split) " · ${p.part + 1}" else ""}", fontSize = 13.sp)
                }
                SoulIconButton(SoulSymbol.PREVIOUS, "Next page", enabled = position.index < pages.lastIndex, onClick = { go(position.index + 1) })
                Box {
                    SoulIconButton(SoulSymbol.MORE, "Page options", onClick = { pageMenu = true })
                    DropdownMenu(pageMenu, { pageMenu = false }) {
                        DropdownMenuItem(text = { Text("Bookmarks (${book.bookmarks.size})") }, leadingIcon = { SoulIcon(SoulSymbol.BOOKMARK) }, onClick = { pageMenu = false; showBookmarks = true })
                        DropdownMenuItem(text = { Text("Save full page as image") }, leadingIcon = { SoulIcon(SoulSymbol.SAVE) }, onClick = { pageMenu = false; onExport(sourcePage) })
                    }
                }
            }
            }
            }
        }
        if (showBookmarks) AlertDialog(onDismissRequest = { showBookmarks = false }, title = { Text("Bookmarks") }, text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                if (book.bookmarks.isEmpty()) item { Text("No bookmarks yet. Tap the bookmark icon to save a page.") }
                items(book.bookmarks.filter { it in session.shapes.indices }.sorted().size) { index ->
                    val page = book.bookmarks.filter { it in session.shapes.indices }.sorted()[index]
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { go(pages.indexOfFirst { it.source == page }); showBookmarks = false }, modifier = Modifier.weight(1f)) { Text("Page ${page + 1}") }
                        SoulIconButton(SoulSymbol.DELETE, "Remove bookmark for page ${page + 1}", onClick = { onBookmark(page) })
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { showBookmarks = false }) { Text("Close") } })
        if (jump) AlertDialog(onDismissRequest = { jump = false }, title = { Text("Go to page") }, text = {
            OutlinedTextField(pageInput, { pageInput = it }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text("1–${session.shapes.size}") })
        }, confirmButton = { TextButton(onClick = { val n = pageInput.toIntOrNull(); if (n != null && n in 1..session.shapes.size) { go(pages.indexOfFirst { it.source == n - 1 }); jump = false } }) { IconLabel(SoulSymbol.CHECK, "Go") } }, dismissButton = { TextButton(onClick = { jump = false }) { Text("Cancel") } })
    }
}

@Composable
private fun PdfPage(session: PdfPages, page: DisplayPage, width: Int, height: Int, settings: ReaderSettings,
    zoom: Float, pan: Float, onZoom: (Float) -> Unit, onPan: (Float) -> Unit, onTap: () -> Unit,
    onReady: () -> Unit, onSwipe: ((Boolean) -> Unit)? = null) {
    var bitmap by remember(session, page, width, settings.rtl) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(session, page) { mutableStateOf(false) }
    val readyCallback by rememberUpdatedState(onReady)
    val renderWidth = (width * zoom.coerceAtMost(2f)).toInt()
    LaunchedEffect(session, page, renderWidth, settings.rtl) {
        if (zoom > 1f) delay(200)
        try { bitmap = withContext(Dispatchers.IO) { ensureActive(); session.render(page, renderWidth, settings.rtl) }; readyCallback() }
        catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; failed = true }
    }
    val density = LocalDensity.current
    Box(Modifier.size(with(density) { width.toDp() }, with(density) { height.toDp() }).background(if (settings.invert) Color.Black else Color.White), contentAlignment = Alignment.Center) {
        if (bitmap != null) AndroidView(factory = { ZoomPageView(it) }, modifier = Modifier.fillMaxSize(), update = {
            it.bind(bitmap, settings.invert, zoom, pan); it.onSwipe = onSwipe; it.onZoom = onZoom; it.onPan = onPan; it.onTap = onTap
        }) else if (failed) Text("Unable to render page", color = Color.Gray) else SoulIcon(SoulSymbol.BOOK, modifier = Modifier.size(24.dp))
    }
}
