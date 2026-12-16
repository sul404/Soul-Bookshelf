package com.example.myapplication

import androidx.activity.compose.BackHandler
import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable fun panelGradient(): Brush = Brush.linearGradient(listOf(lerp(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.primary, .18f), MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.surface, lerp(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.background, .55f), MaterialTheme.colorScheme.background))
@Composable fun pageGradient(): Brush = Brush.verticalGradient(listOf(MaterialTheme.colorScheme.surface, lerp(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.primary, .08f), MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.surface.copy(alpha = .7f), MaterialTheme.colorScheme.background))

@Composable fun PdfThumbnail(book: Book, modifier: Modifier, page: Int = 0, collectionCover: Boolean = false) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(null, book.uri, page, book.modified) { if (book.noteId == null) value = PdfSession.cover(context, book.uri, page, book.modified) }
    Box(modifier.clip(RoundedCornerShape(7.dp)).background(panelGradient()), contentAlignment = Alignment.Center) {
        if (bitmap != null) Image(bitmap!!.asImageBitmap(), "${book.name}, page ${page + 1}", Modifier.fillMaxSize(),
            contentScale = if (collectionCover) ContentScale.FillHeight else ContentScale.Crop,
            alignment = if (collectionCover) Alignment.CenterStart else Alignment.Center)
        else SoulIcon(if (book.noteId != null) SoulSymbol.LOGO else SoulSymbol.BOOK, modifier = Modifier.size(if (book.noteId != null) 80.dp else 24.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable fun LibraryScreen(shelves: List<Shelf>, busy: Boolean, onAdd: () -> Unit, onOpen: (Shelf) -> Unit, onResume: (Shelf) -> Unit, onSettings: () -> Unit, columns: Int = 2, onColumns: (Int) -> Unit = {}, onHideResume: (Shelf) -> Unit = {}, onRemoveSelected: (Set<String>) -> Unit = {}, backup: (List<Shelf>) -> Unit = {}, onBackupMenu: () -> Unit = {}) {
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var confirmSelected by remember { mutableStateOf(false) }
    fun toggle(id: String) { selected = if (id in selected) selected - id else selected + id }
    BackHandler(selecting) { selecting = false; selected = emptySet() }
    var query by rememberSaveable { mutableStateOf("") }
    var hidden by remember { mutableStateOf<Shelf?>(null) }
    var columnMenu by remember { mutableStateOf(false) }
    val filtered = shelves.filter { it.name.contains(query, true) || it.books.any { b -> b.name.contains(query, true) } }
    val reading = shelves.filter { it.lastBook != null && !it.completed && !it.resumeHidden && it.books.isNotEmpty() }.sortedByDescending { it.lastRead }
    BoxWithConstraints(Modifier.fillMaxSize().background(pageGradient())) {
    val readingHeight = minOf(if (reading.isEmpty()) 32.dp else (reading.size * 60).dp, maxHeight * .35f)
    Column(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
        Column(Modifier.fillMaxWidth().testTag("reading-area")) {
            Row(Modifier.height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                SoulIcon(SoulSymbol.LOGO, "Soul Bookshelf", Modifier.size(32.dp)); Spacer(Modifier.width(8.dp))
                BasicTextField(query, { query = it }, Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(10.dp)).background(panelGradient()).padding(horizontal = 10.dp),
                    singleLine = true, textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp), cursorBrush = SolidColor(SoulAccent), decorationBox = { inner ->
                        Row(verticalAlignment = Alignment.CenterVertically) { SoulIcon(SoulSymbol.SEARCH, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(8.dp)); Box { if (query.isEmpty()) Text("Search library", color = SoulMuted, fontSize = 13.sp); inner() } }
                    })
                TextButton(onClick = onBackupMenu, enabled = !busy, contentPadding = PaddingValues(horizontal = 5.dp)) { Text("Backup", fontSize = 12.sp) }
                SoulIconButton(SoulSymbol.SETTINGS, "Settings", onClick = onSettings)
            }
            Text("Continue reading", color = SoulMuted, fontSize = 11.sp, modifier = Modifier.padding(bottom = 4.dp))
            LazyColumn(Modifier.fillMaxWidth().height(readingHeight).testTag("continue-list"), verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = 4.dp)) {
                if (reading.isEmpty()) item { Text("No unfinished collections", color = SoulMuted, fontSize = 12.sp, modifier = Modifier.padding(8.dp)) }
                items(reading, key = { it.id }) { s ->
                    val book = s.books.find { it.uri == s.lastBook } ?: s.books.first()
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(panelGradient()).combinedClickable(onClick = { onResume(s) }, onLongClickLabel = "Remove from continue reading", onLongClick = { hidden = s }).height(56.dp).padding(6.dp).testTag("resume-${s.id}"), verticalAlignment = Alignment.CenterVertically) {
                        PdfThumbnail(book, Modifier.size(34.dp, 44.dp), book.page)
                        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) { Text(s.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, fontWeight = FontWeight.Medium); Text(if (book.noteId != null) "Personal book · Tap to continue writing" else "${book.name} · ${book.page + 1}/${book.pages.coerceAtLeast(1)}", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 10.sp, color = SoulMuted); LinearProgressIndicator(progress = { s.progress }, Modifier.fillMaxWidth().padding(top = 4.dp).height(2.dp)) }
                        SoulIcon(SoulSymbol.PREVIOUS, "Resume ${s.name}", Modifier.size(18.dp))
                    }
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth().testTag("collections-area")) {
            Row(Modifier.fillMaxWidth().height(40.dp).testTag("collections-divider"), verticalAlignment = Alignment.CenterVertically) {
                Text("Collections", color = SoulMuted, fontSize = 11.sp)
                HorizontalDivider(Modifier.weight(1f).padding(horizontal = 8.dp), thickness = .5.dp)
                Box {
                    TextButton(onClick = { columnMenu = true }, contentPadding = PaddingValues(horizontal = 8.dp)) { SoulIcon(SoulSymbol.WIDTH, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("$columns / row", fontSize = 11.sp) }
                    DropdownMenu(columnMenu, { columnMenu = false }) { listOf(2, 3).forEach { count ->
                        DropdownMenuItem(text = { Text("$count per row") }, onClick = { onColumns(count); columnMenu = false })
                    } }
                }
            }
            if (selecting) SelectionBar(selected.size, { backup(shelves.filter { it.id in selected }) }, null, { selected = shelves.map { it.id }.toSet() }, { selected = emptySet() }, { confirmSelected = true }, { selecting = false; selected = emptySet() })
            else TextButton(onClick = { selecting = true }, enabled = shelves.isNotEmpty()) { IconLabel(SoulSymbol.CHECK, "Select collections") }
            LazyVerticalGrid(GridCells.Fixed(columns.coerceIn(2, 3)), Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 6.dp)) {
                item(key = "add") {
                    Column(Modifier.fillMaxWidth().aspectRatio(.7071f).clip(RoundedCornerShape(12.dp)).background(panelGradient()).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)).clickable(enabled = !busy, onClick = onAdd).testTag("add-collection"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        SoulIcon(SoulSymbol.ADD, "Add collection", Modifier.size(30.dp)); Text("Add collection", fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                    }
                }
                items(filtered, key = { it.id }) { s ->
                    Box(Modifier.fillMaxWidth().aspectRatio(.7071f).clip(RoundedCornerShape(12.dp)).background(panelGradient()).combinedClickable(onClick = { if (selecting) toggle(s.id) else onOpen(s) }, onLongClick = { selecting = true; toggle(s.id) }).testTag("collection-${s.id}")) {
                        s.books.firstOrNull()?.let { PdfThumbnail(it, Modifier.fillMaxSize(), collectionCover = true) }
                        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.surface.copy(alpha = .95f), MaterialTheme.colorScheme.surface))).padding(start = 6.dp, end = 6.dp, top = 16.dp, bottom = 6.dp)) {
                            Text((if (s.grouped) "${s.books.size} files" else "Book") + " · ${(s.progress * 100).toInt()}%", color = SoulMuted, fontSize = 10.sp)
                            LinearProgressIndicator(progress = { s.progress }, Modifier.fillMaxWidth().padding(top = 4.dp).height(2.dp))
                        }
                        if (selecting) Checkbox(s.id in selected, { toggle(s.id) }, Modifier.align(Alignment.TopStart).background(MaterialTheme.colorScheme.surface.copy(alpha=.9f)))
                        if (s.completed) Surface(color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary, shape = RoundedCornerShape(20.dp), modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)) { SoulIcon(SoulSymbol.CHECK, "Collection completed", Modifier.padding(3.dp).size(17.dp)) }
                    }
                }
            }
        }
    }
    }
    if (confirmSelected) RemoveSelectionDialog(selected.size, { confirmSelected = false }) {
        onRemoveSelected(selected); selected = emptySet(); selecting = false; confirmSelected = false
    }
    hidden?.let { shelf ->
        AlertDialog(onDismissRequest = { hidden = null }, title = { Text("Remove from continue reading?") },
            text = { Text("Hide ${shelf.name} from this list. Your collection and reading progress stay saved. Reading it again brings it back.") },
            confirmButton = { TextButton(onClick = { onHideResume(shelf); hidden = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { hidden = null }) { Text("Cancel") } })
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable fun CollectionScreen(shelf: Shelf, order: FileOrder, onBack: () -> Unit, onOpen: (Book) -> Unit, onOrder: (FileOrder) -> Unit,
    onRename: (String) -> Unit, onRefresh: () -> Unit, onRemove: () -> Unit, onRemoveBooks: (Set<String>) -> Unit = {}, backup: (List<Shelf>) -> Unit = {}, reset: (Set<String>) -> Unit = {}) {
    var selecting by remember(shelf.id) { mutableStateOf(false) }
    var selected by remember(shelf.id) { mutableStateOf(emptySet<String>()) }
    var confirmSelected by remember(shelf.id) { mutableStateOf(false) }
    fun toggle(uri: String) { selected = if (uri in selected) selected - uri else selected + uri }
    BackHandler(selecting) { selecting = false; selected = emptySet() }
    var resetting by remember { mutableStateOf(emptySet<String>()) }
    var sorting by remember { mutableStateOf(false) }; var menu by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }; var remove by remember { mutableStateOf(false) }; var name by remember(shelf.id) { mutableStateOf(shelf.name) }
    Column(Modifier.fillMaxSize().background(pageGradient()).padding(horizontal = 8.dp)) {
        Row(Modifier.height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            SoulIconButton(SoulSymbol.NEXT, "Back to library", onClick = onBack)
            Column(Modifier.weight(1f)) { Text(shelf.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp); Text("${shelf.books.size} books · ${(shelf.progress * 100).toInt()}%", color = SoulMuted, fontSize = 11.sp) }
            Box { SoulIconButton(SoulSymbol.SORT, "Sort files", onClick = { sorting = true }); DropdownMenu(sorting, { sorting = false }) { FileOrder.entries.forEach { value -> DropdownMenuItem(text = { Text(value.title) }, leadingIcon = { SoulIcon(value.symbol()) }, onClick = { onOrder(value); sorting = false }) } } }
            Box { SoulIconButton(SoulSymbol.MORE, "Collection options", onClick = { menu = true }); DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text("Reset collection progress") }, onClick = { resetting = shelf.books.map { it.uri }.toSet(); menu = false })
                DropdownMenuItem(text = { Text("Select files") }, onClick = { selecting = true; menu = false })
                DropdownMenuItem(text = { Text("Rename") }, onClick = { rename = true; menu = false })
                if (shelf.folder != null) DropdownMenuItem(text = { Text("Refresh folder") }, onClick = { onRefresh(); menu = false })
                DropdownMenuItem(text = { Text("Remove collection") }, onClick = { remove = true; menu = false })
            } }
        }
        if (resetting.isNotEmpty()) AlertDialog(onDismissRequest = { resetting = emptySet() },
            title = { Text("Reset reading progress?") }, text = { Text("Start ${resetting.size} book(s) from the beginning. Bookmarks stay saved.") },
            confirmButton = { TextButton(onClick = { reset(resetting); resetting = emptySet(); selected = emptySet(); selecting = false }) { Text("Reset") } },
            dismissButton = { TextButton(onClick = { resetting = emptySet() }) { Text("Cancel") } })
        if (selecting) SelectionBar(selected.size, { backup(listOf(shelf.copy(books=shelf.books.filter { it.uri in selected }))) }, { resetting = selected }, { selected = shelf.books.map { it.uri }.toSet() }, { selected = emptySet() }, { confirmSelected = true }, { selecting = false; selected = emptySet() })
        LazyColumn(Modifier.fillMaxSize().testTag("collection-files"), verticalArrangement = Arrangement.spacedBy(5.dp), contentPadding = PaddingValues(bottom = 8.dp)) {
            items(LibraryRules.sort(shelf.books, order), key = { it.uri }) { b ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(panelGradient()).combinedClickable(onClick = { if (selecting) toggle(b.uri) else onOpen(b) }, onLongClick = { selecting = true; toggle(b.uri) }).testTag("file-${b.uri}").padding(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    PdfThumbnail(b, Modifier.size(52.dp, 70.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(b.name, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
                        Text(if (b.noteId != null) "Personal book · Tap to write" else "${(b.progress * 100).toInt()}% · ${if (b.pages == 0) "Not started" else "${b.seen.size}/${b.pages} pages"}", color = SoulMuted, fontSize = 11.sp, modifier = Modifier.padding(vertical = 5.dp))
                        LinearProgressIndicator(progress = { b.progress }, Modifier.fillMaxWidth().height(3.dp))
                    }
                    if (selecting) Checkbox(b.uri in selected, { toggle(b.uri) })
                    else SoulIcon(if (b.completed) SoulSymbol.CHECK else SoulSymbol.PREVIOUS, if (b.completed) "Completed" else "Read file", Modifier.size(20.dp))
                }
            }
        }
    }
    if (confirmSelected) RemoveSelectionDialog(selected.size, { confirmSelected = false }) {
        onRemoveBooks(selected); selected = emptySet(); selecting = false; confirmSelected = false
    }
    if (rename) AlertDialog(onDismissRequest = { rename = false }, title = { Text("Rename collection") }, text = { OutlinedTextField(name, { name = it }, singleLine = true) }, confirmButton = { TextButton(onClick = { if (name.isNotBlank()) { onRename(name.trim()); rename = false } }) { Text("Save") } }, dismissButton = { TextButton(onClick = { rename = false }) { Text("Cancel") } })
    if (remove) AlertDialog(onDismissRequest = { remove = false }, title = { Text("Remove collection?") }, text = { Text("Your original PDF files will stay on your device.") }, confirmButton = { TextButton(onClick = onRemove) { Text("Remove") } }, dismissButton = { TextButton(onClick = { remove = false }) { Text("Cancel") } })
}

@Composable private fun SelectionBar(count: Int, backup: () -> Unit, reset: (() -> Unit)?, all: () -> Unit, clear: () -> Unit, remove: () -> Unit, close: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(panelGradient())) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SoulIconButton(SoulSymbol.CLOSE, "Exit selection", onClick = close)
            Text("$count selected", Modifier.weight(1f), fontSize = 13.sp)
            TextButton(enabled=count>0,onClick=backup) { Text("Backup") }
            if (reset != null) SoulIconButton(SoulSymbol.REFRESH,"Reset progress",enabled=count>0,onClick=reset)
            SoulIconButton(SoulSymbol.DELETE, "Remove selected", enabled = count > 0, onClick = remove)
        }
        Row { TextButton(onClick = all) { Text("Select all") }; TextButton(onClick = clear, enabled = count > 0) { Text("Deselect all") } }
    }
}
@Composable private fun RemoveSelectionDialog(count: Int, dismiss: () -> Unit, remove: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text("Remove $count selected?") },
        text = { Text("Remove these items from your library? Original files stay on your device. Refreshing a source folder can add its files again.") },
        confirmButton = { TextButton(onClick = remove) { Text("Remove") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } })
}
