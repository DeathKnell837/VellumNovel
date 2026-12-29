package com.deathknell.vellumnovel.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ImportContacts
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.data.engine.AutoFixConfig
import com.deathknell.vellumnovel.data.migration.BulkImportCoordinator
import com.deathknell.vellumnovel.data.migration.BulkImportState
import com.deathknell.vellumnovel.data.migration.DirectStorageScanner
import com.deathknell.vellumnovel.data.migration.FoundOnPhone
import com.deathknell.vellumnovel.data.migration.ImportPhase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * The one place to add books. It shows the ways to add them, then the progress, then the result.
 * The import runs in the app, not in this sheet, so closing it stops nothing.
 */
@Composable
fun BulkImportSheet(
    hasAllFilesAccess: Boolean,
    autoFixConfig: AutoFixConfig,
    coordinator: BulkImportCoordinator,
    onRequestAllFilesAccess: () -> Unit,
    onPickSafFolder: () -> Unit,
    onPickMultiFiles: () -> Unit,
    onPickBackupFile: () -> Unit,
    onDismiss: () -> Unit
) {
    val state by coordinator.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val access = hasAllFilesAccess || DirectStorageScanner.hasAllFilesPermission(context)
    var onPhone by rememberSaveable { mutableStateOf(false) }
    var found by remember { mutableStateOf<FoundOnPhone?>(null) }

    LaunchedEffect(onPhone, access) {
        if (onPhone && access && found == null) {
            found = coordinator.compareWithLibrary(withContext(Dispatchers.IO) { DirectStorageScanner.scanStorage() })
        }
    }
    LaunchedEffect(state.isActive) {
        // What was found is out of date once an import has run.
        if (state.isActive) {
            onPhone = false
            found = null
        }
    }
    val close = {
        if (state.summaryMessage != null) coordinator.dismissBanner()
        onDismiss()
    }

    val title = when {
        state.isActive -> "Adding books"
        state.summaryMessage != null -> resultTitle(state)
        onPhone -> "Books on this phone"
        else -> "Add books"
    }
    VellumSheet(title, onDismiss = close) {
        when {
            state.isActive -> AddingBody(state, onHide = onDismiss, onStop = coordinator::cancelImport)
            state.summaryMessage != null -> ResultBody(
                state = state,
                onDone = close,
                onRetry = { coordinator.retryFailed(autoFixConfig) },
                onAddMore = coordinator::dismissBanner
            )
            onPhone && !access -> AccessBody(onAllow = onRequestAllFilesAccess, onBack = { onPhone = false })
            onPhone -> FoundBody(
                found = found,
                onAdd = { books, backups -> coordinator.importDirectFiles(books, backups, autoFixConfig) },
                onBack = { onPhone = false; found = null }
            )
            else -> WaysBody(
                onPhone = { onPhone = true },
                onFiles = onPickMultiFiles,
                onFolder = onPickSafFolder,
                onBackup = onPickBackupFile
            )
        }
    }
}

private val margin = Modifier.padding(horizontal = Dimens.Page)

@Composable
internal fun ColumnScope.WaysBody(onPhone: () -> Unit, onFiles: () -> Unit, onFolder: () -> Unit, onBackup: () -> Unit) {
    ListRow("Find books on this phone", subtitle = "Looks through your folders and shows what is new", icon = Icons.Rounded.PhoneAndroid, onClick = onPhone)
    ListRow("Pick files", subtitle = "One or many at once", icon = Icons.Rounded.Description, onClick = onFiles)
    ListRow("Pick a folder", subtitle = "Adds every book inside it", icon = Icons.Rounded.CreateNewFolder, onClick = onFolder)
    ListRow("From another reader", subtitle = "Bring your list and your place from a QuickNovel, NeoQN or VellumNovel backup", icon = Icons.Rounded.SwapHoriz, onClick = onBackup)
    HelpText("EPUB, FB2 and text files work. Your files stay where they are, the app reads from its own copy.", margin.padding(top = 10.dp, bottom = 8.dp))
}

@Composable
internal fun ColumnScope.AccessBody(onAllow: () -> Unit, onBack: () -> Unit) {
    Text(
        "To look through your folders, the app needs to be allowed to see files. Your phone asks for it once.",
        style = MaterialTheme.typography.bodyLarge,
        modifier = margin
    )
    HelpText("The app only looks for books and backups. It does not change or delete your files.", margin.padding(top = 10.dp, bottom = 20.dp))
    MainButton("Open the setting", onClick = onAllow, modifier = margin.fillMaxWidth())
    TextLink("Other ways to add books", onBack)
}

@Composable
internal fun ColumnScope.FoundBody(found: FoundOnPhone?, onAdd: (List<File>, List<File>) -> Unit, onBack: () -> Unit) {
    if (found == null) {
        Row(modifier = margin.padding(vertical = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
            Spacer(Modifier.width(16.dp))
            Text("Looking through your folders", style = MaterialTheme.typography.bodyLarge)
        }
        TextLink("Other ways to add books", onBack)
        return
    }
    // What is left out is kept, so everything new starts out picked.
    var left by remember(found) { mutableStateOf(emptySet<String>()) }
    var withRemoved by remember(found) { mutableStateOf(false) }
    val folders = remember(found) { found.folders.sortedByDescending { it.newFiles.size } }
    val removed = found.folders.sumOf { it.removedFiles.size }
    val picked = found.folders.filter { it.folder.dirPath !in left }
    val books = picked.flatMap { it.newFiles } + if (withRemoved) picked.flatMap { it.removedFiles } else emptyList()
    val backups = found.backups.filter { it.file.path !in left }.map { it.file }
    fun flip(id: String) { left = if (id in left) left - id else left + id }

    LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
        if (found.folders.isEmpty() && found.backups.isEmpty()) item {
            HelpText("No books were found in your folders. If yours are somewhere else, pick the files or the folder yourself.", margin.padding(bottom = 16.dp))
        }
        items(folders, key = { "folder:" + it.folder.dirPath }) { item ->
            val fresh = item.newFiles.size
            PickRow(
                title = item.folder.displayPath.ifBlank { "Main folder" },
                subtitle = when {
                    fresh == 0 && item.inLibrary > 0 -> "All ${booksText(item.inLibrary)} already in your library"
                    fresh == 0 -> "Only books you removed before"
                    item.inLibrary > 0 -> "${number(fresh)} new, ${number(item.inLibrary)} already in your library"
                    else -> "${number(fresh)} new"
                },
                checked = item.folder.dirPath !in left && (fresh > 0 || (withRemoved && item.removedFiles.isNotEmpty())),
                enabled = fresh > 0 || (withRemoved && item.removedFiles.isNotEmpty()),
                onToggle = { flip(item.folder.dirPath) }
            )
        }
        if (removed > 0) item(key = "removed") {
            SwitchRow("Also add ${booksText(removed)} you removed before", withRemoved, { withRemoved = it })
        }
        if (found.backups.isNotEmpty()) item(key = "backups") {
            SectionTitle("Backups from other readers", margin.padding(top = 12.dp))
        }
        items(found.backups, key = { "backup:" + it.file.path }) { backup ->
            PickRow(
                title = backup.file.name,
                subtitle = "Brings back your list and your place",
                checked = backup.file.path !in left,
                enabled = true,
                onToggle = { flip(backup.file.path) }
            )
        }
    }
    Spacer(Modifier.height(12.dp))
    if (found.folders.isNotEmpty() || found.backups.isNotEmpty()) {
        val nothingNew = found.folders.all { it.newFiles.isEmpty() } && found.backups.isEmpty() && !withRemoved
        MainButton(
            text = when {
                nothingNew -> "Nothing new to add"
                books.isEmpty() && backups.isNotEmpty() -> if (backups.size == 1) "Read the backup" else "Read ${backups.size} backups"
                else -> "Add ${booksText(books.size)}"
            },
            onClick = { onAdd(books, backups) },
            enabled = books.isNotEmpty() || backups.isNotEmpty(),
            modifier = margin.fillMaxWidth()
        )
    }
    TextLink("Other ways to add books", onBack)
}

@Composable
internal fun ColumnScope.AddingBody(state: BulkImportState, onHide: () -> Unit, onStop: () -> Unit) {
    val counted = state.totalFiles > 0
    Column(modifier = margin) {
        if (counted) Text("${number(state.processedFiles)} of ${number(state.totalFiles)}", style = MaterialTheme.typography.headlineMedium)
        Text(
            state.currentFileName,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
        )
        val bar = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape)
        if (counted) {
            LinearProgressIndicator(
                progress = { state.processedFiles.toFloat() / state.totalFiles },
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                gapSize = 0.dp,
                drawStopIndicator = {},
                modifier = bar
            )
        } else {
            LinearProgressIndicator(trackColor = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = bar)
        }
        HelpText("You can close this and use the app. Books show up in your library as soon as they are ready.", Modifier.padding(top = 16.dp, bottom = 20.dp))
        MainButton("Keep going in the background", onClick = onHide, modifier = Modifier.fillMaxWidth())
    }
    TextLink("Stop adding", onStop)
}

@Composable
internal fun ColumnScope.ResultBody(state: BulkImportState, onDone: () -> Unit, onRetry: () -> Unit, onAddMore: () -> Unit) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
        if (state.phase == ImportPhase.FAILED) {
            item { HelpText(state.summaryMessage.orEmpty(), margin.padding(bottom = 8.dp)) }
        } else {
            if (state.phase == ImportPhase.CANCELLED) item {
                HelpText("You stopped before the end. Add the same files again to go on, books that are done are skipped.", margin.padding(bottom = 8.dp))
            }
            item {
                val added = state.importedCount > 0
                ResultLine(state.importedCount, "added to your library", if (added) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline, if (added) MaterialTheme.colorScheme.primary else quiet, always = true)
                ResultLine(state.skippedCount, "already here", Icons.Rounded.ImportContacts, quiet)
                ResultLine(state.mergedCount, "got your place back", Icons.Rounded.SwapHoriz, quiet)
                ResultLine(state.trackedCount, "still need their file", Icons.Rounded.Description, quiet)
                ResultLine(state.removedBeforeCount, "left out, you removed them before", Icons.Rounded.DeleteOutline, quiet)
                ResultLine(state.failedCount, "could not be read", Icons.Rounded.ErrorOutline, MaterialTheme.colorScheme.error)
            }
        }
        items(state.failures) { failure ->
            Column(modifier = margin.padding(start = 40.dp, top = 6.dp, bottom = 8.dp)) {
                Text(failure.fileName, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(failure.reason, style = MaterialTheme.typography.bodyMedium, color = quiet)
            }
        }
    }
    if (state.importedCount > 0) HelpText("New books are on the Want to read shelf until you open them.", margin.padding(top = 10.dp))
    Spacer(Modifier.height(16.dp))
    MainButton("Done", onClick = onDone, modifier = margin.fillMaxWidth())
    if (state.canRetry) TextLink("Try the ones that failed again", onRetry) else TextLink("Add more books", onAddMore)
}

private fun resultTitle(state: BulkImportState) = when (state.phase) {
    ImportPhase.CANCELLED -> "Stopped"
    ImportPhase.FAILED -> "That did not work"
    else -> if (state.importedCount + state.mergedCount + state.trackedCount > 0) "Your books are in" else "No new books"
}

@Composable
private fun ResultLine(count: Int, text: String, icon: ImageVector, tint: Color, always: Boolean = false) {
    if (count == 0 && !always) return
    Row(modifier = margin.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Text("${number(count)} $text", style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun PickRow(title: String, subtitle: String, checked: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(horizontal = Dimens.Page, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(16.dp))
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun ColumnScope.TextLink(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp).heightIn(min = Dimens.Touch)) { Text(text) }
}

private fun number(n: Int) = "%,d".format(Locale.US, n)
private fun booksText(n: Int) = if (n == 1) "1 book" else "${number(n)} books"
