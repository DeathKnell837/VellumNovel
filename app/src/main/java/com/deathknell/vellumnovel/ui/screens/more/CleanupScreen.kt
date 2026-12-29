package com.deathknell.vellumnovel.ui.screens.more

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.BuildConfig
import com.deathknell.vellumnovel.data.engine.CleanupReport
import com.deathknell.vellumnovel.data.engine.FinishedFile
import com.deathknell.vellumnovel.data.engine.SameBook
import com.deathknell.vellumnovel.data.engine.SameFile
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.work.CleanupState
import com.deathknell.vellumnovel.data.work.ScanStep
import com.deathknell.vellumnovel.ui.components.BackHeader
import com.deathknell.vellumnovel.ui.components.ConfirmDialog
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.SectionTitle

@Composable
fun CleanupScreen(
    container: AppContainer,
    hasAllFilesAccess: Boolean,
    onRequestAllFilesAccess: () -> Unit,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    filesMayGo: Boolean = !BuildConfig.TEST_APP
) {
    val runner = container.care.cleanup
    val state by runner.state.collectAsStateWithLifecycle()
    val report = (state as? CleanupState.Found)?.report

    // What starts ticked: pairs the app is sure of, and exact copies of a file. Finished books are the reader's call.
    var books by remember(report) { mutableStateOf(report?.sameBooks.orEmpty().filter { it.sure }.toSet()) }
    var copies by remember(report) { mutableStateOf(if (filesMayGo) report?.sameFiles.orEmpty().toSet() else emptySet()) }
    var finished by remember(report) { mutableStateOf(emptySet<FinishedFile>()) }
    var ask by rememberSaveable { mutableStateOf(false) }

    val fileCount = copies.size + finished.size
    val fileBytes = copies.sumOf { it.bytes } + finished.sumOf { it.bytes }

    Column(Modifier.fillMaxSize()) {
        BackHeader("Clean up", onBack)
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = Dimens.Page, end = Dimens.Page, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(Dimens.Gap)
        ) {
            if (!filesMayGo) item(key = "test app") {
                Notice(
                    title = "This is the test app",
                    text = "It shows what it finds, but it never deletes files on your phone. Books inside the test app can be joined.",
                    icon = Icons.Rounded.Info
                )
            }
            when (val s = state) {
                CleanupState.Idle -> start(hasAllFilesAccess, onRequestAllFilesAccess) { runner.scan() }
                is CleanupState.Scanning -> item(key = "scan") {
                    ProgressCard(
                        title = when (s.step) {
                            ScanStep.BOOKS -> "Comparing your books"
                            ScanStep.FOLDERS -> "Looking through your folders"
                            ScanStep.FILES -> "Comparing files"
                        },
                        text = "Nothing is changed while it looks.",
                        fraction = s.fraction,
                        onStop = { runner.cancel() }
                    )
                }
                is CleanupState.Cleaning -> item(key = "cleaning") { ProgressCard("Cleaning up", "Keep the app open.", s.fraction) }
                CleanupState.Failed -> {
                    item(key = "failed") {
                        Notice(
                            title = "The search did not finish",
                            text = "Something could not be read. Try again.",
                            icon = Icons.Rounded.ErrorOutline,
                            isError = true
                        )
                    }
                    item(key = "again") { MainButton("Search again", onClick = { runner.scan() }, icon = Icons.Rounded.Search, modifier = Modifier.fillMaxWidth()) }
                }
                is CleanupState.Done -> {
                    item(key = "done") { Notice(title = "All done", text = doneText(s), icon = Icons.Rounded.CheckCircle) }
                    item(key = "again") { SecondButton("Search again", onClick = { runner.scan() }, icon = Icons.Rounded.Search, modifier = Modifier.fillMaxWidth()) }
                }
                is CleanupState.Found -> found(
                    s.report, books, copies, finished, filesMayGo,
                    onBook = { books = books.toggle(it) },
                    onCopy = { copies = copies.toggle(it) },
                    onFinished = { finished = finished.toggle(it) },
                    onAllow = onRequestAllFilesAccess,
                    hasAccessNow = hasAllFilesAccess,
                    onScan = { runner.scan() }
                )
            }
        }
        if (report != null && !report.isEmpty) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Dimens.Page, vertical = 12.dp)) {
                    MainButton(
                        text = actionText(books.size, fileCount, fileBytes),
                        onClick = { ask = true },
                        enabled = books.isNotEmpty() || fileCount > 0,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        } else Spacer(Modifier.navigationBarsPadding())
    }

    if (ask && report != null) ConfirmDialog(
        title = "Clean up now?",
        text = confirmText(books.size, copies.size, finished.size, fileBytes),
        confirmLabel = if (fileCount > 0) "Delete" else "Join",
        danger = fileCount > 0,
        onConfirm = {
            ask = false
            runner.clean(report, books.toList(), copies.toList(), finished.toList())
        },
        onDismiss = { ask = false }
    )
}

private fun <T> Set<T>.toggle(item: T): Set<T> = if (item in this) this - item else this + item

private fun LazyListScope.start(hasAccess: Boolean, onAllow: () -> Unit, onScan: () -> Unit) {
    item(key = "what") {
        HelpText(
            "Looks for three things: books that are in your library twice, files that are on your phone twice, and files of books you finished. " +
                "You choose what goes."
        )
    }
    if (!hasAccess) item(key = "access") { AccessNotice(onAllow) }
    item(key = "scan") {
        MainButton(
            if (hasAccess) "Search" else "Search my library only",
            onClick = onScan,
            icon = Icons.Rounded.Search,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun AccessNotice(onAllow: () -> Unit) {
    Notice(
        title = "Files are not included yet",
        text = "To find book files in your folders, the app needs permission to see the files on this phone.",
        icon = Icons.Rounded.Folder,
        actionLabel = "Allow",
        onAction = onAllow
    )
}

private fun LazyListScope.found(
    report: CleanupReport,
    books: Set<SameBook>,
    copies: Set<SameFile>,
    finished: Set<FinishedFile>,
    filesMayGo: Boolean,
    onBook: (SameBook) -> Unit,
    onCopy: (SameFile) -> Unit,
    onFinished: (FinishedFile) -> Unit,
    onAllow: () -> Unit,
    hasAccessNow: Boolean,
    onScan: () -> Unit
) {
    if (report.isEmpty) {
        item(key = "clean") {
            Notice(
                title = "Nothing to clean up",
                text = "Looked at ${countText(report.booksLookedAt, "book", "books")}" +
                    (if (report.sawFiles) " and ${countText(report.filesLookedAt, "file", "files")}" else "") + ". Nothing is there twice.",
                icon = Icons.Rounded.CheckCircle
            )
        }
    }
    if (!report.sawFiles) item(key = "access") {
        if (hasAccessNow) Notice("The app can see your files now. Search again to include them.", icon = Icons.Rounded.Folder, actionLabel = "Search again", onAction = onScan)
        else AccessNotice(onAllow)
    }
    if (report.sameBooks.isNotEmpty()) {
        item(key = "books title") { SectionTitle("The same book twice") }
        item(key = "books help") {
            HelpText("Joining keeps one book with the furthest place and all bookmarks, highlights, notes and reading time of both. Files on the phone are not touched.")
        }
        items(report.sameBooks, key = { "b ${it.keep.id} ${it.extra.id}" }, contentType = { "book" }) { pair ->
            PickCard(checked = pair in books, onChange = { onBook(pair) }) { SameBookText(pair) }
        }
    }
    if (report.sameFiles.isNotEmpty()) {
        item(key = "files title") { SectionTitle("The same file twice") }
        item(key = "files help") { HelpText("These files are exactly alike. One of each stays on the phone.") }
        items(report.sameFiles, key = { "f ${it.extra.path}" }, contentType = { "file" }) { pair ->
            PickCard(checked = pair in copies, onChange = { onCopy(pair) }, enabled = filesMayGo) {
                FileText("Goes", pair.extra.name, "In ${folderName(pair.extra.parentFile?.name)}, ${sizeText(pair.bytes)}")
                FileText("Stays", pair.keep.name, "In ${folderName(pair.keep.parentFile?.name)}")
            }
        }
    }
    if (report.finishedFiles.isNotEmpty()) {
        item(key = "done title") { SectionTitle("Files of books you finished") }
        item(key = "done help") { HelpText("Only the file goes. The book stays in your library with its text, and you can still read it.") }
        items(report.finishedFiles, key = { "d ${it.file.path}" }, contentType = { "done" }) { item ->
            PickCard(checked = item in finished, onChange = { onFinished(item) }, enabled = filesMayGo) {
                Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                HelpText(item.why)
                HelpText("${item.file.name}, ${sizeText(item.bytes)}")
            }
        }
    }
    if (report.isEmpty) item(key = "again") {
        SecondButton("Search again", onClick = onScan, icon = Icons.Rounded.Search, modifier = Modifier.fillMaxWidth())
    }
}

private fun folderName(name: String?): String = name?.takeIf { it.isNotBlank() && it != "0" } ?: "phone storage"

@Composable
private fun PickCard(checked: Boolean, onChange: () -> Unit, enabled: Boolean = true, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(Dimens.CardRadius)
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = shape, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .clip(shape)
                .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = { onChange() })
                .heightIn(min = 64.dp)
                .padding(start = 14.dp, end = 18.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Checkbox(checked = checked, onCheckedChange = null, enabled = enabled, modifier = Modifier.padding(top = 1.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
        }
    }
}

@Composable
private fun SameBookText(pair: SameBook) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(pair.keep.title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        HelpText(pair.why)
    }
    BookLine("Stays", pair.keep, pair.whyKeep)
    BookLine("Joined into it", pair.extra, null)
}

@Composable
private fun BookLine(label: String, novel: NovelEntity, why: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        val text = countText(novel.totalChapters, "chapter", "chapters") + if (novel.downloadedChapters == 0) ", no text" else ""
        val place = if (novel.readChapterCount == 0) "not started" else "you are at chapter ${novel.readChapterCount}"
        HelpText("$text, $place." + if (why != null) " $why" else "")
    }
}

@Composable
private fun FileText(label: String, name: String, where: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        HelpText(where)
    }
}

private fun actionText(books: Int, files: Int, bytes: Long): String = when {
    books == 0 && files == 0 -> "Nothing ticked"
    files == 0 -> "Join ${countText(books, "book", "books")}"
    books == 0 -> "Delete ${countText(files, "file", "files")}, ${sizeText(bytes)}"
    else -> "Join $books and delete ${countText(files, "file", "files")}"
}

private fun confirmText(books: Int, copies: Int, finished: Int, bytes: Long): String = buildList {
    if (books > 0) add("${countText(books, "book is", "books are")} joined with the copy you already have. Places, bookmarks, highlights and notes are kept.")
    if (copies + finished > 0) {
        val parts = listOfNotNull(
            if (copies > 0) countText(copies, "copy of a file you have twice", "copies of files you have twice") else null,
            if (finished > 0) countText(finished, "file of a book you finished", "files of books you finished") else null
        )
        add("Deleted from the phone for good: ${parts.joinToString(" and ")}, ${sizeText(bytes)} together.")
        add("Every book stays in your library.")
    }
}.joinToString("\n\n")

private fun doneText(s: CleanupState.Done): String = buildList {
    if (s.merged > 0) add("${countText(s.merged, "book was", "books were")} joined.")
    if (s.files.count > 0) add("${countText(s.files.count, "file was", "files were")} deleted, ${sizeText(s.files.bytes)} freed.")
    if (s.files.failed > 0) add("${countText(s.files.failed, "file", "files")} could not be deleted. ${if (s.files.failed == 1) "It has" else "They have"} changed or moved since the search, or the phone did not allow it.")
    if (isEmpty()) add("Nothing had to be changed.")
}.joinToString(" ")
