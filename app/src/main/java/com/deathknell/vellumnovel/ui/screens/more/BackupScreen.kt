package com.deathknell.vellumnovel.ui.screens.more

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Save
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.engine.BackupProblemKind
import com.deathknell.vellumnovel.data.engine.RestoreMode
import com.deathknell.vellumnovel.data.migration.BulkImportState
import com.deathknell.vellumnovel.data.migration.ImportPhase
import com.deathknell.vellumnovel.data.work.BackupRunner
import com.deathknell.vellumnovel.data.work.BackupState
import com.deathknell.vellumnovel.data.work.BackupStep
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.ChoiceRow
import com.deathknell.vellumnovel.ui.components.ConfirmDialog
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.components.SwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

@Composable
fun BackupScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    onAllowFiles: () -> Unit = {}
) {
    val care = container.care
    val setup by container.setup.state.collectAsStateWithLifecycle()
    val state by care.backups.state.collectAsStateWithLifecycle()
    val notes by care.state.notes.collectAsStateWithLifecycle()
    val imports by container.bulkImportCoordinator.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var withText by rememberSaveable { mutableStateOf(true) }
    var textBytes by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        textBytes = withContext(Dispatchers.IO) { File(context.getDatabasePath("vellum_novel.db").path).length() }
    }

    val saveTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BackupRunner.ZIP)) { uri: Uri? ->
        if (uri != null) care.backups.save(uri, withText)
    }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) care.backups.check(uri)
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            if (care.backups.useFolder(uri)) care.setAutoBackup { it.copy(autoBackup = true) }
            else onMessage("The app may not write in that folder. Choose another one.")
        }
    }
    val noFilePicker = { onMessage("This phone has no app for picking files.") }

    val ready = state as? BackupState.Ready
    BackHandler(enabled = ready != null) { care.backups.dismiss() }

    if (ready != null) {
        RestorePage(
            ready = ready,
            onBack = { care.backups.dismiss() },
            onRestore = { mode, withSettings -> care.backups.restore(ready, mode, withSettings) }
        )
        return
    }

    BackPage(title = "Backup", onBack = onBack) {
        status(
            state = state,
            onStop = { care.backups.cancel() },
            onDismiss = { care.backups.dismiss() },
            onOtherApp = { uri ->
                care.backups.dismiss()
                container.bulkImportCoordinator.importBackupUri(uri)
            }
        )
        otherAppStatus(imports) { container.bulkImportCoordinator.dismissBanner() }

        setup.found?.let { found ->
            item(key = "before") { SetupOffer(found, onBringBack = { container.setup.bringBack(onMessage) }, onDismiss = container.setup::dismiss) }
        }

        item(key = "last") {
            GroupCard {
                if (notes.lastBackupAt > 0L) {
                    ListRow(
                        title = "Last backup",
                        subtitle = "${whenText(notes.lastBackupAt)}\n${countText(notes.lastBackupBooks, "book", "books")}, ${sizeText(notes.lastBackupBytes)}",
                        icon = Icons.Rounded.History
                    )
                } else {
                    ListRow(
                        title = "No backup yet",
                        subtitle = "If this phone breaks or the app is removed, your library goes with it.",
                        icon = Icons.Rounded.Info
                    )
                }
            }
        }

        val busy = state is BackupState.Working || imports.isActive
        item(key = "save title") { SectionTitle("Save to one file") }
        item(key = "save") {
            GroupCard {
                ChoiceRow(
                    title = "Everything",
                    subtitle = "All books with their text" + if (textBytes > 40_000_000L) ". Roughly ${sizeText(textBytes / 4)}." else ".",
                    selected = withText,
                    onClick = { withText = true }
                )
                RowDivider()
                ChoiceRow(
                    title = "Small, without book text",
                    subtitle = "Keeps your place, bookmarks, notes, shelves, sources and settings. Books you added from this phone will need their files again.",
                    selected = !withText,
                    onClick = { withText = false }
                )
            }
        }
        item(key = "save button") {
            MainButton(
                "Save a backup",
                onClick = { runCatching { saveTo.launch("vellumnovel-backup-${LocalDate.now()}.zip") }.onFailure { noFilePicker() } },
                enabled = !busy,
                icon = Icons.Rounded.Save,
                modifier = Modifier.fillMaxWidth()
            )
        }

        item(key = "restore title") { SectionTitle("Bring a backup back") }
        item(key = "restore help") {
            HelpText("Nothing changes until you have seen what is in the file. Backups from QuickNovel and NeoQN work too.")
        }
        item(key = "restore button") {
            SecondButton(
                "Choose a backup file",
                onClick = { runCatching { openFile.launch(arrayOf("*/*")) }.onFailure { noFilePicker() } },
                enabled = !busy,
                icon = Icons.Rounded.FileOpen,
                modifier = Modifier.fillMaxWidth()
            )
        }

        item(key = "auto title") { SectionTitle("Automatic backup") }
        if (notes.autoBackup && notes.autoProblem.isNotEmpty()) item(key = "auto problem") {
            Notice(
                notes.autoProblem,
                icon = Icons.Rounded.ErrorOutline,
                isError = true,
                actionLabel = "Choose folder",
                onAction = { runCatching { pickFolder.launch(null) }.onFailure { noFilePicker() } }
            )
        }
        item(key = "auto") {
            GroupCard {
                SwitchRow(
                    title = "Back up once a week",
                    subtitle = "Keeps the last 3 files in a folder you choose. Your own backups are never removed.",
                    checked = notes.autoBackup,
                    onCheckedChange = { on ->
                        if (on && notes.autoFolder.isBlank()) runCatching { pickFolder.launch(null) }.onFailure { noFilePicker() }
                        else care.setAutoBackup { it.copy(autoBackup = on, autoProblem = "") }
                    }
                )
                if (notes.autoBackup) {
                    RowDivider()
                    ListRow(
                        title = "Folder",
                        subtitle = notes.autoFolderName,
                        icon = Icons.Rounded.Folder,
                        onClick = { runCatching { pickFolder.launch(null) }.onFailure { noFilePicker() } }
                    )
                    RowDivider()
                    SwitchRow(
                        title = "Include book text",
                        subtitle = "Bigger files that take longer. With a very large library the phone may stop it early.",
                        checked = notes.autoWithText,
                        onCheckedChange = { on -> care.setAutoBackup { it.copy(autoWithText = on) } }
                    )
                }
            }
        }
        item(key = "setup title") { SectionTitle("After a reinstall") }
        item(key = "setup") { SetupCopyCard(setup, onSwitch = container.setup::setOn, onAllowFiles = onAllowFiles) }
        item(key = "passwords") {
            HelpText("Passwords for feeds you added are not saved in backup files. You type them again after bringing a backup back.")
        }
    }
}

private fun LazyListScope.status(state: BackupState, onStop: () -> Unit, onDismiss: () -> Unit, onOtherApp: (Uri) -> Unit) {
    when (state) {
        is BackupState.Working -> item(key = "status") {
            val title = when (state.step) {
                BackupStep.SAVING -> "Saving your library"
                BackupStep.TESTING -> "Testing the file"
                BackupStep.CHECKING -> "Looking at the file"
                BackupStep.RESTORING -> "Bringing your library back"
            }
            val where = if (state.books > 0) "Book ${(state.book + 1).coerceAtMost(state.books)} of ${state.books}. " else ""
            ProgressCard(title, where + "You can leave this page, but keep the app open.", state.fraction, onStop = onStop)
        }
        is BackupState.Saved -> item(key = "status") {
            Notice(
                title = "Backup saved and tested",
                text = "${countText(state.books, "book", "books")}, ${sizeText(state.bytes)}. Copy the file to another phone, a computer or online storage to be safe.",
                icon = Icons.Rounded.CheckCircle,
                onDismiss = onDismiss
            )
        }
        is BackupState.Restored -> item(key = "status") {
            Notice(title = "Your library is back", text = restoredText(state), icon = Icons.Rounded.CheckCircle, onDismiss = onDismiss)
        }
        is BackupState.OtherApp -> item(key = "status") {
            Notice(
                title = "This comes from another reader app",
                text = "It holds a list of novels and how far you read. Books you already have are matched by title. The others are added as books that still need a file or a source.",
                icon = Icons.Rounded.Info,
                actionLabel = "Add its list",
                onAction = { onOtherApp(state.uri) },
                onDismiss = onDismiss
            )
        }
        is BackupState.Failed -> item(key = "status") {
            Notice(title = failedTitle(state), text = failedText(state), icon = Icons.Rounded.ErrorOutline, isError = true, onDismiss = onDismiss)
        }
        is BackupState.Stopped -> item(key = "status") {
            Notice(text = stoppedText(state), icon = Icons.Rounded.Info, onDismiss = onDismiss)
        }
        BackupState.Idle, is BackupState.Ready -> Unit
    }
}

private fun LazyListScope.otherAppStatus(imports: BulkImportState, onDismiss: () -> Unit) {
    when {
        imports.phase == ImportPhase.RECONCILING -> item(key = "other app") { ProgressCard("Adding the list", "", null) }
        imports.isActive -> item(key = "other app") {
            Notice("Books are being added right now. Wait until that is done, then make or open a backup.", icon = Icons.Rounded.Info)
        }
        imports.phase == ImportPhase.COMPLETED && imports.totalFiles == 0 && imports.mergedCount + imports.trackedCount > 0 -> item(key = "other app") {
            Notice(
                title = "The list was added",
                text = "${countText(imports.mergedCount, "book", "books")} matched, ${countText(imports.trackedCount, "new entry", "new entries")}.",
                icon = Icons.Rounded.CheckCircle,
                onDismiss = onDismiss
            )
        }
    }
}

/** What is in the file and what to do with it. */
@Composable
private fun RestorePage(ready: BackupState.Ready, onBack: () -> Unit, onRestore: (RestoreMode, Boolean) -> Unit) {
    val info = ready.summary
    var replace by rememberSaveable { mutableStateOf(false) }
    var withSettings by rememberSaveable { mutableStateOf(ready.libraryIsEmpty) }
    var ask by rememberSaveable { mutableStateOf(false) }

    BackPage(title = "This backup", onBack = onBack) {
        item(key = "info") {
            GroupCard {
                ListRow(
                    title = countText(info.books, "book", "books"),
                    subtitle = listOfNotNull(
                        info.createdAt.takeIf { it > 0L }?.let { "Saved ${whenText(it).replaceFirstChar { c -> c.lowercase() }}" },
                        if (info.withBookText) countText(info.chapters, "chapter", "chapters") else "Without the text of books added from the phone",
                        "${countText(info.bookmarks, "bookmark", "bookmarks")}, ${countText(info.highlights, "highlight", "highlights")}"
                    ).joinToString("\n"),
                    icon = Icons.Rounded.CheckCircle
                )
            }
        }
        item(key = "how title") { SectionTitle("How to bring it back") }
        item(key = "how") {
            GroupCard {
                ChoiceRow(
                    title = "Add to what I have",
                    subtitle = "Your books stay. For a book in both, the newer place wins, and nothing is doubled.",
                    selected = !replace,
                    onClick = { replace = false }
                )
                RowDivider()
                ChoiceRow(
                    title = "Replace everything",
                    subtitle = "The library on this phone is removed and this one takes its place.",
                    selected = replace,
                    onClick = { replace = true }
                )
            }
        }
        if (info.hasSettings && !replace) item(key = "settings") {
            GroupCard {
                SwitchRow(
                    title = "Use its settings too",
                    subtitle = "Colors, reading and sorting settings from the backup.",
                    checked = withSettings,
                    onCheckedChange = { withSettings = it }
                )
            }
        }
        item(key = "go") {
            MainButton(
                if (replace) "Replace my library" else "Add to my library",
                onClick = { if (replace) ask = true else onRestore(RestoreMode.ADD, withSettings) },
                modifier = Modifier.fillMaxWidth()
            )
        }
        item(key = "cancel") { SecondButton("Not now", onClick = onBack, modifier = Modifier.fillMaxWidth()) }
    }

    if (ask) ConfirmDialog(
        title = "Replace everything?",
        text = "Goes: all books, places, bookmarks, highlights, notes, shelves and settings in the app now.\n\n" +
            "Comes: the ${countText(info.books, "book", "books")} in this backup.\n\n" +
            "Book files on your phone stay. If anything goes wrong on the way, your library stays as it is.",
        confirmLabel = "Replace",
        danger = true,
        onConfirm = {
            ask = false
            onRestore(RestoreMode.REPLACE, true)
        },
        onDismiss = { ask = false }
    )
}

private fun restoredText(s: BackupState.Restored): String {
    val r = s.result
    val parts = mutableListOf<String>()
    if (s.sources > 0) parts += "${countText(s.sources, "source", "sources")} from the backup will be fetched again where they are missing."
    parts += when {
        s.mode == RestoreMode.REPLACE -> "Your library now has ${countText(r.booksAdded, "book", "books")}."
        r.booksAdded == 0 && r.booksUpdated == 0 -> "The backup had no books."
        r.booksAdded == 0 -> "You already had every book. Places, bookmarks and notes were brought up to date."
        r.booksUpdated == 0 -> "${countText(r.booksAdded, "book was", "books were")} added."
        else -> "${countText(r.booksAdded, "book was", "books were")} added, and ${r.booksUpdated} you already had ${if (r.booksUpdated == 1) "was" else "were"} brought up to date."
    }
    if (r.booksWaitingForFile > 0) {
        parts += "${countText(r.booksWaitingForFile, "book needs its", "books need their")} file. Add it again under More, Add books, and your place comes back."
    }
    return parts.joinToString(" ")
}

private fun failedTitle(s: BackupState.Failed): String = when (s.step) {
    BackupStep.SAVING, BackupStep.TESTING -> "The backup was not saved"
    BackupStep.CHECKING -> "This file can't be used"
    BackupStep.RESTORING -> "The backup was not brought back"
}

private fun failedText(s: BackupState.Failed): String {
    val saving = s.step == BackupStep.SAVING || s.step == BackupStep.TESTING
    val why = when (s.problem) {
        BackupProblemKind.NOT_A_BACKUP -> "It is not a VellumNovel backup. Look for a file that starts with \"vellumnovel-backup\"."
        BackupProblemKind.IS_A_BOOK -> "It is a book, not a backup. To add it, go to More, Add books."
        BackupProblemKind.OTHER_APP -> "It comes from another app."
        BackupProblemKind.BROKEN -> if (saving) "The file did not pass the test. Try again, or save it in another folder." else "The file is damaged. If you have another copy, try that one."
        BackupProblemKind.CUT_SHORT -> "The file is not complete. It may have been cut off while it was copied or downloaded. Copy it again."
        BackupProblemKind.TOO_NEW -> "It was made by a newer version of the app. Update VellumNovel first."
        BackupProblemKind.EMPTY -> "The file is empty."
        BackupProblemKind.CANNOT_READ -> if (saving) "The app could not reach your library or the file. Try again in another folder." else "The file could not be opened. Move it to your Download folder and choose it again."
        BackupProblemKind.CANNOT_WRITE -> "The app could not write there. Choose another folder."
        BackupProblemKind.NO_SPACE -> "There is not enough free space on the phone. Free some up under More, Storage, or delete things you no longer need."
    }
    return why + when (s.mode) {
        RestoreMode.REPLACE -> " Your library was not changed."
        RestoreMode.ADD -> " Books that were already added stay. Nothing of yours was lost."
        null -> ""
    }
}

private fun stoppedText(s: BackupState.Stopped): String = when (s.step) {
    BackupStep.SAVING, BackupStep.TESTING -> "Stopped. No backup was saved."
    BackupStep.CHECKING -> "Stopped. Nothing was changed."
    BackupStep.RESTORING ->
        if (s.mode == RestoreMode.REPLACE) "Stopped. Your library is as it was." else "Stopped. Books that were already added stay. Choose the file again to add the rest."
}
