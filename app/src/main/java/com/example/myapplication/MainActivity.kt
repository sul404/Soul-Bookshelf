package com.example.myapplication

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.ensureActive
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ForegroundWork.cancelScheduled(this)
        enableEdgeToEdge(); immersive()
        setContent { CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { SoulApp() } }
    }
    override fun onStop() { super.onStop(); ForegroundWork.cancelScheduled(this) }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) immersive() }
    private fun immersive() {
        if (android.os.Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = if (android.os.Build.VERSION.SDK_INT >= 30) android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS else android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        hide(WindowInsetsCompat.Type.systemBars())
    } }
}

@Composable fun SoulApp() {
    val context = LocalContext.current
    val store = remember { LibraryStore(context.applicationContext) }
    val initial = remember { runCatching { store.read() } }
    var shelves by remember { mutableStateOf(initial.getOrDefault(emptyList())) }
    var settings by remember { mutableStateOf(store.settings()) }
    var activeShelf by rememberSaveable { mutableStateOf<String?>(null) }
    var activeBook by rememberSaveable { mutableStateOf<String?>(null) }
    var createBook by rememberSaveable { mutableStateOf(false) }
    var newBookName by rememberSaveable { mutableStateOf("") }
    var addDialog by remember { mutableStateOf(false) }
    var settingsDialog by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) scope.coroutineContext.cancelChildren() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val snackbar = remember { SnackbarHostState() }
    fun message(text: String) { scope.launch { snackbar.showSnackbar(text) } }
    fun change(transform: (List<Shelf>) -> List<Shelf>) { shelves = store.update(transform) }
    fun updateSettings(value: ReaderSettings) { settings = value; store.saveSettings(value) }
    fun open(s: Shelf, b: Book) { if (s.resumeHidden || b.noteId != null) change { all -> all.map { if (it.id == s.id) it.copy(resumeHidden = false, lastBook = b.uri, lastRead = System.currentTimeMillis()) else it } }; activeShelf = s.id; activeBook = b.uri }
    fun import(uris: List<Uri>, folder: Uri?, separate: Boolean = false, imageGroup: Boolean = false) {
        if (busy || (uris.isEmpty() && folder == null)) return
        busy = true; addDialog = false
        scope.launch {
            try {
                val books = withContext(Dispatchers.IO) {
                    val selected = if (folder != null) { store.retain(folder); store.folder(folder) { ensureActive() } }
                    else uris.distinct().map { ensureActive(); store.retain(it); store.describe(it) }
                    require(selected.isNotEmpty()) { "No supported books or images found" }
                    if (imageGroup) {
                        require(selected.all { it.format == BookFormat.IMAGE }) { "Choose image files only" }
                        val sorted = LibraryRules.sort(selected, FileOrder.NUMBER)
                        listOf(BookImport.images(context, sorted, LibraryRules.name(sorted.first().name)))
                    } else selected.map { selectedBook ->
                        ensureActive()
                        store.read().flatMap { it.books }.find { it.sourceUri == selectedBook.uri && it.modified == selectedBook.modified }
                            ?: BookImport.convert(context, selectedBook)
                    }
                }
                // Merge into the latest persisted library after the picker/IO returns, never a captured list.
                change { if (separate) LibraryRules.importBooks(it, books) else LibraryRules.importCollection(it, books, folder?.toString()) }
                message("${books.size} books added / updated")
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                message(if (e is IllegalArgumentException) e.message ?: "No supported files found" else "Cannot access this folder. Choose its PDF files directly or select it again.")
            } finally { busy = false }
        }
    }
    var selection by remember { mutableStateOf<List<Shelf>?>(null) }
    var restoring by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var choosing by remember { mutableStateOf(false) }
    fun clearBackup() { selection = null; restoring = false; password = ""; choosing = false }
    fun archiveResult(uri: Uri?) {
        if (uri == null || password.isEmpty()) { clearBackup(); return }
        busy = true
        val snapshot = shelves
        val selected = selection
        val pass = password
        clearBackup()
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val archive = BooksBackup(context.applicationContext) { ensureActive() }
                    if (selected == null) {
                        context.contentResolver.openInputStream(uri)!!.use { archive.restore(snapshot,it,pass) }
                    } else {
                        context.contentResolver.openOutputStream(uri,"w")!!.buffered().use { archive.write(selected,settings.order,it,pass) }
                        null
                    }
                }
                if (result != null) {
                    val count = result.first.sumOf { it.books.size } - snapshot.sumOf { it.books.size }
                    if (count > 0) {
                        store.save(result.first); shelves = result.first
                        if (snapshot.isEmpty()) updateSettings(settings.copy(order=result.second))
                    }
                    message("$count books added. Existing books kept.")
                } else message("Backup saved")
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                message(if (selected == null) "Restore failed. Check password, archive and storage." else "Backup failed. Check files and storage.")
            } finally { busy = false }
        }
    }
    val archiveOut = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream"), ::archiveResult)
    val archiveIn = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), ::archiveResult)
    val folders = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> if (uri != null) import(emptyList(), uri) }
    val booksFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> if (uri != null) import(emptyList(), uri, separate = true) }
    val imageFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { import(it, null, imageGroup = true) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { import(it, null) }
    var imageNoteId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingNoteImage by rememberSaveable { mutableStateOf<String?>(null) }
    var noteRevision by remember { mutableIntStateOf(0) }
    val noteImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { store.retain(uri); pendingNoteImage = uri.toString() } else imageNoteId = null
    }
    var exportSource by rememberSaveable { mutableStateOf<String?>(null) }
    var exportPrepared by rememberSaveable { mutableStateOf<String?>(null) }
    var exportDestination by rememberSaveable { mutableStateOf<String?>(null) }
    val saveImage = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) exportDestination = uri.toString() else {
            exportPrepared?.let { java.io.File(it).delete() }; exportPrepared = null; exportSource = null
        }
    }
    val shelf = shelves.find { it.id == activeShelf }
    val book = shelf?.books?.find { it.uri == activeBook }
    BackHandler(enabled = activeShelf != null) { if (activeBook != null) activeBook = null else activeShelf = null }
    LaunchedEffect(Unit) { initial.exceptionOrNull()?.let { message(it.message ?: "Cannot read the library") } }
    ForegroundContent {
    LaunchedEffect(pendingNoteImage) {
        val uri = pendingNoteImage; val id = imageNoteId
        if (uri != null && id != null) {
            busy = true
            try { withContext(Dispatchers.IO) { NoteImages.add(context.applicationContext,id,Uri.parse(uri)) }; noteRevision++; pendingNoteImage = null; imageNoteId = null }
            catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; pendingNoteImage = null; imageNoteId = null; message("Cannot insert this image. Choose a JPEG, PNG or WebP image.") }
            finally { busy = false }
        }
    }
    LaunchedEffect(exportDestination) {
        val destination = exportDestination
        val prepared = exportPrepared
        if (destination != null && prepared != null) {
            busy = true
            try {
                savePageImage(context.applicationContext, java.io.File(prepared), Uri.parse(destination))
                java.io.File(prepared).delete()
                exportDestination = null; exportPrepared = null; exportSource = null
                message("Page image saved and verified")
            } catch (e: Exception) {
                // Keep the complete PNG and destination through STOP/recreation, then retry on START.
                if (e is kotlinx.coroutines.CancellationException) throw e
                java.io.File(prepared).delete()
                exportDestination = null; exportPrepared = null; exportSource = null
                message("Image was not saved completely. Please export again to another location.")
            } finally { busy = false }
        }
    }

    LaunchedEffect(Unit) { try { removeLegacyTranslation(context.applicationContext) } catch (_: java.io.IOException) { /* Retry cleanup on next open. */ } catch (_: SecurityException) { /* Reading remains available. */ } }
    SoulTheme(settings.appearance) {
        Scaffold(containerColor = SoulBackground, contentWindowInsets = WindowInsets(0), snackbarHost = { SnackbarHost(snackbar) }) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                when {
                    shelf != null && book?.noteId != null -> if (pendingNoteImage == null) key(book.uri, noteRevision) {
                        PersonalBookScreen(book, onBack = { activeBook = null }, onAddImage = { imageNoteId = book.noteId; noteImagePicker.launch(arrayOf("image/*")) })
                    }
                    shelf != null && book != null -> {
                        val ordered = LibraryRules.sort(shelf.books, settings.order)
                        val index = ordered.indexOfFirst { it.uri == book.uri }
                        ReaderScreen(book, settings, onBack = { activeBook = null }, onFiles = { activeBook = null }, onSettings = { settingsDialog = true },
                            onProgress = { page, part, offset, count, seen -> change { all -> all.map { s -> if (s.id != shelf.id) s else s.copy(lastBook = book.uri, lastRead = System.currentTimeMillis(), resumeHidden = false, books = s.books.map { b -> if (b.uri != book.uri) b else b.copy(page = page, part = part, offset = offset, pages = count, seen = b.seen + seen) }) } } },
                            onEndReached = { change { all -> all.map { s -> if (s.id != shelf.id) s else s.copy(books = s.books.map { b -> if (b.uri == book.uri) b.copy(endReached = true) else b }) } } },
                            previousFile = ordered.getOrNull(index - 1)?.name, nextFile = ordered.getOrNull(index + 1)?.name,
                            onPreviousFile = { ordered.getOrNull(index - 1)?.let { open(shelf, it) } },
                            onNextFile = { ordered.getOrNull(index + 1)?.let { open(shelf, it) } },
                            onBookmark = { page -> change { all -> all.map { s -> if (s.id != shelf.id) s else s.copy(books = s.books.map { b ->
                                if (b.uri != book.uri) b else b.copy(bookmarks = if (page in b.bookmarks) b.bookmarks - page else b.bookmarks + page)
                            }) } } },
                            onExport = { page -> if (!busy && exportSource == null) {
                                exportSource = book.uri; busy = true
                                scope.launch {
                                    try {
                                        val file = preparePageImage(context.applicationContext, book.uri, page)
                                        exportPrepared = file.path
                                        saveImage.launch(book.name.substringBeforeLast('.').replace(Regex("[^\\p{L}\\p{N} _-]"), "_").take(100) + "-page-${page + 1}.png")
                                    } catch (e: Exception) {
                                        exportPrepared?.let { java.io.File(it).delete() }
                                        exportPrepared = null; exportSource = null
                                        if (e is kotlinx.coroutines.CancellationException) throw e
                                        message("Cannot create this page image. Try another page or reopen the PDF.")
                                    } finally { busy = false }
                                }
                            } })
                    }
                    shelf != null -> CollectionScreen(shelf, settings.order, backup = { selection = it }, reset = { ids ->
                        change { all -> all.map { if (it.id == shelf.id) it.resetReading(ids) else it } }
                    }, onBack = { activeShelf = null }, onOpen = { open(shelf, it) },
                        onOrder = { updateSettings(settings.copy(order = it)) },
                        onRename = { name -> change { all -> all.map { if (it.id == shelf.id) it.copy(name = name) else it } } },
                        onRefresh = { shelf.folder?.let { import(emptyList(), Uri.parse(it)) } },
                        onRemoveBooks = { selected -> change { all -> all.map { item -> if (item.id != shelf.id) item else {
                            val remaining = item.books.filterNot { it.uri in selected }
                            item.copy(books = remaining, lastBook = item.lastBook?.takeIf { uri -> remaining.any { it.uri == uri } })
                        } }.filter { it.books.isNotEmpty() } }; if (shelves.none { it.id == shelf.id }) activeShelf = null },
                        onRemove = { change { all -> all.filter { it.id != shelf.id } }; activeShelf = null })
                    else -> LibraryScreen(shelves, busy, backup = { selection = it }, restore = { restoring = true }, onRemoveSelected = { ids -> change { all -> all.filterNot { it.id in ids } } }, columns = settings.collectionColumns, onColumns = { updateSettings(settings.copy(collectionColumns = it)) },
                        onHideResume = { hidden -> change { all -> all.map { if (it.id == hidden.id) it.copy(resumeHidden = true) else it } } }, onAdd = { addDialog = true }, onOpen = { activeShelf = it.id },
                        onResume = { s -> (s.books.find { it.uri == s.lastBook } ?: s.books.firstOrNull())?.let { open(s, it) } }, onSettings = { settingsDialog = true })
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        if (busy) androidx.compose.ui.window.Dialog(onDismissRequest = {}) {
            Surface(shape=MaterialTheme.shapes.medium) { Column(Modifier.padding(24.dp)) { Text("Working… Keep the app open"); LinearProgressIndicator() } }
        }
        if (!choosing && (restoring || selection != null)) AlertDialog(onDismissRequest = { clearBackup() },
            title = { Text(if (restoring) "Restore backup" else "Back up ${selection?.sumOf { it.books.size }} books") },
            text = { Column {
                Text(if (restoring) "Choose a .soulbooks archive. Existing books and progress will be kept." else "Keep this password. You need it to restore on another device.")
                OutlinedTextField(password,{ password = it },singleLine=true,label={ Text("Password · 8+ characters") },
                    visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation())
            } }, confirmButton = { TextButton(enabled=password.length>=8,onClick={
                choosing = true
                if (restoring) archiveIn.launch(arrayOf("*/*")) else archiveOut.launch("Bookshelf-${System.currentTimeMillis()}.soulbooks")
            }) { Text(if (restoring) "Choose archive" else "Save backup") } },
            dismissButton = { TextButton(onClick={ clearBackup() }) { Text("Cancel") } })
        if (addDialog) AlertDialog(onDismissRequest = { addDialog = false }, title = { Text("Add collection") }, text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { addDialog = false; newBookName = ""; createBook = true }, Modifier.fillMaxWidth()) { IconLabel(SoulSymbol.TEXT, "Create personal book") }
            OutlinedButton(onClick = { booksFolder.launch(null) }, Modifier.fillMaxWidth()) { IconLabel(SoulSymbol.FOLDER, "Add books folder") }
            OutlinedButton(onClick = { imageFiles.launch(arrayOf("image/*")) }, Modifier.fillMaxWidth()) { IconLabel(SoulSymbol.IMAGE, "Add image group") }
            Text("PDF · EPUB · TXT · HTML · FB2 · DOCX · CBZ. Text books use a simple reading layout; original files stay unchanged.", style = MaterialTheme.typography.bodySmall)
            Button(onClick = { folders.launch(null) }, Modifier.fillMaxWidth()) { IconLabel(SoulSymbol.FOLDER, "Choose folder") }
            OutlinedButton(onClick = { files.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth()) { IconLabel(SoulSymbol.FILE, "Choose book files") }
        } }, confirmButton = {}, dismissButton = { TextButton(onClick = { addDialog = false }) { Text("Cancel") } })
        if (createBook) AlertDialog(onDismissRequest = { createBook = false }, title = { Text("Create personal book") }, text = {
            OutlinedTextField(newBookName, { newBookName = it.take(120) }, singleLine = true, label = { Text("Book title") })
        }, confirmButton = { TextButton(enabled = newBookName.isNotBlank() && !busy, onClick = {
            busy = true
            scope.launch {
                try {
                    val id = java.util.UUID.randomUUID().toString()
                    withContext(Dispatchers.IO) { PersonalBookStore(context).save(id, NoteDocument()) }
                    val personal = Book("soul-note://$id", newBookName.trim(), noteId = id)
                    val collection = Shelf(name = personal.name, books = listOf(personal), lastBook = personal.uri, lastRead = System.currentTimeMillis())
                    change { it + collection }; createBook = false; open(collection, personal)
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    message("Could not create the book. Check available storage.")
                } finally { busy = false }
            }
        }) { Text("Create") } }, dismissButton = { TextButton(onClick = { createBook = false }) { Text("Cancel") } })
        if (settingsDialog) SettingsDialog(settings, ::updateSettings) { settingsDialog = false }
    }
}
}
