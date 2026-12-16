package com.example.myapplication

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class ImportMode { SEPARATE, GROUP, IMAGES }
internal data class ImportPlan(val mode: ImportMode, val files: List<Book>, val folder: Uri?)

internal val Shelf.kindLabel: String get() = when {
    grouped -> "Collection · ${books.size} " + if (books.size == 1) "file" else "files"
    books.firstOrNull()?.noteId != null -> "Personal book"
    else -> "Single book"
}

@Composable internal fun BackupPicker(
    shelves: List<Shelf>, selected: Set<String>, onChange: (Set<String>) -> Unit,
    onBack: () -> Unit, onNext: (List<Shelf>) -> Unit
) {
    BackHandler(onBack = onBack)
    val chosen = remember(selected, shelves) { shelves.filter { it.id in selected } }
    Column(Modifier.fillMaxSize().background(pageGradient()).displayCutoutPadding().padding(horizontal = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SoulIconButton(SoulSymbol.NEXT, "Back to library", onClick = onBack)
            Text("Choose books to back up", style = MaterialTheme.typography.titleMedium)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("${chosen.size} of ${shelves.size}", Modifier.weight(1f), color = SoulMuted)
            TextButton(onClick = { onChange(shelves.map { it.id }.toSet()) }) { Text("Select all") }
            TextButton(onClick = { onChange(emptySet()) }, enabled = chosen.isNotEmpty()) { Text("Deselect all") }
        }
        LazyColumn(Modifier.weight(1f).testTag("backup-list"), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (shelves.isEmpty()) item { Text("Add books to your library first.") }
            items(shelves, key = { it.id }) { item ->
                val checked = item.id in selected
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(panelGradient())
                    .testTag("backup-${item.id}").toggleable(checked, role = Role.Checkbox) {
                        onChange(if (it) selected + item.id else selected - item.id)
                    }.padding(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    item.books.firstOrNull()?.let { PdfThumbnail(it, Modifier.size(46.dp,65.dp), collectionCover = true) }
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                        Text(item.kindLabel + " · ${(item.progress*100).toInt()}%", color = SoulMuted, fontSize = 12.sp)
                        LinearProgressIndicator({ item.progress }, Modifier.fillMaxWidth().padding(top = 5.dp).height(2.dp))
                    }
                    Checkbox(checked, null)
                }
            }
        }
        Button(onClick = { onNext(chosen) }, enabled = chosen.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) { Text("Continue") }
    }
}

@Composable internal fun AddBooksDialog(
    dismiss: () -> Unit, personal: () -> Unit, folder: (ImportMode) -> Unit, files: (ImportMode) -> Unit
) {
    AlertDialog(onDismissRequest = dismiss, title = { Text("Add to library") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (mode in listOf(ImportMode.SEPARATE, ImportMode.GROUP)) {
                val separate = mode == ImportMode.SEPARATE
                Text(if (separate) "Add separate books" else "Add one collection", style = MaterialTheme.typography.titleSmall)
                Text(if (separate) "Each file gets its own cover in the library." else "Group all files under one cover, like chapters of a book.",
                    style = MaterialTheme.typography.bodySmall, color = SoulMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton({ folder(mode) }, Modifier.weight(1f).testTag("folder-$mode"), contentPadding = PaddingValues(4.dp)) {
                        IconLabel(SoulSymbol.FOLDER, "Folder")
                    }
                    OutlinedButton({ files(mode) }, Modifier.weight(1f).testTag("files-$mode"), contentPadding = PaddingValues(4.dp)) {
                        IconLabel(SoulSymbol.FILE, "Files")
                    }
                }
                HorizontalDivider()
            }
            OutlinedButton({ files(ImportMode.IMAGES) }, Modifier.fillMaxWidth()) { IconLabel(SoulSymbol.IMAGE, "Images as one book") }
            Button(personal, Modifier.fillMaxWidth()) { IconLabel(SoulSymbol.TEXT, "Create personal book") }
            Text("PDF · EPUB · TXT · HTML · FB2 · DOCX · CBZ", style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = {}, dismissButton = { TextButton(dismiss) { Text("Cancel") } })
}

@Composable internal fun ConfirmImport(plan: ImportPlan, shelves: List<Shelf>, cancel: () -> Unit, confirm: () -> Unit) {
    val count = plan.files.size
    val existing = remember(plan, shelves) {
        val known = shelves.filterNot { it.grouped }.mapNotNull { it.books.singleOrNull()?.sourceUri }.toSet()
        plan.files.count { it.uri in known }
    }
    val refresh = plan.folder != null && shelves.any { it.folder == plan.folder.toString() }
    val description = when (plan.mode) {
        ImportMode.SEPARATE -> "Add ${count-existing} separate books, each with its own cover. $existing already in your library."
        ImportMode.GROUP -> if (refresh) "Refresh this collection with $count files from the folder? Files no longer in the folder will leave the collection."
            else "Add one collection with $count files under one cover?"
        ImportMode.IMAGES -> "Create one book with $count image pages in numerical order?"
    }
    AlertDialog(onDismissRequest = cancel, title = { Text("Confirm import") }, text = {
        Column {
            Text(description)
            LazyColumn(Modifier.padding(top=10.dp).heightIn(max=190.dp)) {
                items(plan.files) { Text(it.name, fontSize=13.sp, color=SoulMuted, maxLines=1, overflow=TextOverflow.Ellipsis) }
            }
        }
    }, confirmButton = { TextButton(confirm, enabled = plan.mode != ImportMode.SEPARATE || existing < count) { Text("Import") } },
        dismissButton = { TextButton(cancel) { Text("Cancel") } })
}

@Composable internal fun BackupOptions(
    count: Int, restoring: Boolean, encrypted: Boolean, password: String,
    setEncrypted: (Boolean) -> Unit, setPassword: (String) -> Unit,
    cancel: () -> Unit, restore: () -> Unit, save: (Boolean) -> Unit
) {
    val valid = if (restoring || encrypted) password.length >= 8 else true
    AlertDialog(onDismissRequest = cancel, title = {
        Text(if (restoring) "Unlock backup" else "Back up $count " + if (count == 1) "book" else "books")
    }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!restoring) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf("Fast ZIP", "Encrypted").forEachIndexed { i, label ->
                        SegmentedButton(selected = encrypted == (i == 1),
                            shape = SegmentedButtonDefaults.itemShape(i,2),
                            onClick = { if (encrypted != (i == 1)) setEncrypted(i == 1) }) { Text(label, fontSize = 13.sp) }
                    }
                }
                Text(if (encrypted) "Password-protected .soulbooks file with full verification. Keep your password for restore."
                    else "Books and library.json in one ZIP. Anyone with this file can read your books, notes and progress.",
                    style = MaterialTheme.typography.bodyMedium)
            }
            if (restoring || encrypted) {
                OutlinedTextField(password, setPassword, singleLine = true,
                    label = { Text(if (restoring) "Password" else "Password (8+ characters)") },
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
            }
            if (!restoring) TextButton(enabled = valid, onClick = { save(true) }) { Text("Save as…") }
        }
    }, confirmButton = {
        TextButton(enabled = valid, onClick = { if (restoring) restore() else save(false) }) {
            Text(if (restoring) "Restore" else "Choose folder")
        }
    }, dismissButton = { TextButton(cancel) { Text("Cancel") } })
}

internal data class ArchiveNotice(val title: String, val message: String, val skipped: List<String> = emptyList())

internal fun archiveFailure(error: Exception, restore: Boolean, state: BackupProgress?): ArchiveNotice {
    val reason = when {
        error is NoBooksAvailable -> "None of the selected books could be read. Check that the files still exist and select their source folders again."
        generateSequence<Throwable>(error) { it.cause }.any {
            it.message?.contains("ENOSPC") == true || it.message?.contains("no space",true) == true
        } -> "Storage is full. Free space or choose a different location."
        state?.stage == "Verifying backup" && error !is java.io.EOFException ->
            "The file was written but could not be verified. Check the destination or use Save as in a local folder."
        restore -> "Choose a Soul Bookshelf ZIP or .soulbooks backup. Check the password for encrypted files and available storage."
        error is java.io.EOFException -> "The saved archive was incomplete. Retry in another folder."
        error is SecurityException -> "Access denied. Re-select the folder or try Save as."
        else -> "Check free space and folder access. Try Save as and choose a local folder."
    }
    val detail = listOfNotNull(state?.stage,state?.detail?.takeIf { it.isNotBlank() }, error.javaClass.simpleName).joinToString("\n")
    return ArchiveNotice(if (restore) "Restore failed" else "Backup failed",
        "$reason\n\n$detail", (error as? NoBooksAvailable)?.missing.orEmpty())
}

@Composable internal fun ArchiveStatus(progress: BackupProgress, cancel: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = {}) {
        val view = androidx.compose.ui.platform.LocalView.current
        DisposableEffect(view) {
            val previous = view.keepScreenOn
            view.keepScreenOn = true
            onDispose { view.keepScreenOn = previous }
        }
        Surface(shape = MaterialTheme.shapes.medium) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(progress.stage, style = MaterialTheme.typography.titleMedium)
                if (progress.fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else LinearProgressIndicator({ progress.fraction },Modifier.fillMaxWidth())
                if (progress.detail.isNotEmpty()) Text(progress.detail, fontSize = 13.sp)
                Text("Keep the app open until the result appears.", color = SoulMuted, fontSize = 12.sp)
                TextButton(cancel,Modifier.align(Alignment.End)) { Text("Cancel") }
            }
        }
    }
}
@Composable internal fun ArchiveResultDialog(notice: ArchiveNotice, close: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text(notice.title) }, text = {
        LazyColumn(Modifier.heightIn(max = 380.dp)) {
            item { Text(notice.message) }
            if (notice.skipped.isNotEmpty()) {
                item { Text("Skipped (${notice.skipped.size})", Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.titleSmall) }
                items(notice.skipped) { Text(it, fontSize = 13.sp) }
            }
        }
    }, confirmButton = { TextButton(close) { Text("OK") } })
}
