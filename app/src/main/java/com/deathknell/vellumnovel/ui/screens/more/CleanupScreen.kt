package com.deathknell.vellumnovel.ui.screens.more

import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.rounded.History
import com.deathknell.vellumnovel.ui.components.NovelCover
import com.deathknell.vellumnovel.data.work.CleanupPicks
import com.deathknell.vellumnovel.data.engine.JumbledBook
import com.deathknell.vellumnovel.data.engine.BrokenBook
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
    val undo by runner.undo.collectAsStateWithLifecycle()
    val report = (state as? CleanupState.Found)?.report

    // What starts ticked: pairs the app is sure of, and exact copies of a file. Finished books are the reader's call.
    var books by remember(report) { mutableStateOf(report?.sameBooks.orEmpty().filter { it.sure }.toSet()) }
    var broken by remember(report) { mutableStateOf(report?.brokenBooks.orEmpty().filter { it.sure }.toSet()) }
    var jumbled by remember(report) { mutableStateOf(report?.jumbledBooks.orEmpty().toSet()) }
    var copies by remember(report) { mutableStateOf(if (filesMayGo) report?.sameFiles.orEmpty().toSet() else emptySet()) }
    var finished by remember(report) { mutableStateOf(emptySet<FinishedFile>()) }
    var ask by rememberSaveable { mutableStateOf(false) }

    val picks = CleanupPicks(books.toList(), broken.toList(), jumbled.toList(), copies.toList(), finished.toList())
    val bookCount = books.size + broken.size + jumbled.size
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
                CleanupState.Idle -> {
                    undo?.takeIf { !it.isEmpty }?.let { last ->
                        item(key = "undo") {
                            Notice(
                                title = "Last clean up",
                                text = "${whenText(last.at)}. You can take it back for one day.",
                                icon = Icons.Rounded.History,
                                actionLabel = "Undo",
                                onAction = { runner.undoLast() }
                            )
                        }
                    }
                    start(hasAllFilesAccess, onRequestAllFilesAccess) { runner.scan() }
                }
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
                    val canUndo = undo?.isEmpty == false
                    item(key = "done") {
                        Notice(
                            title = "All done",
                            text = doneText(s) + when {
                                !canUndo -> ""
                                s.files.count > 0 -> " Changes to your books can be undone for one day. Deleted files can't come back."
                                else -> " You can undo this for one day."
                            },
                            icon = Icons.Rounded.CheckCircle,
                            actionLabel = if (canUndo) "Undo" else null,
                            onAction = { runner.undoLast() }
                        )
                    }
                    item(key = "again") { SecondButton("Search again", onClick = { runner.scan() }, icon = Icons.Rounded.Search, modifier = Modifier.fillMaxWidth()) }
                }
                is CleanupState.Undone -> {
                    item(key = "undone") {
                        Notice(title = "Taken back", text = "Your books are as they were before the clean up.", icon = Icons.Rounded.CheckCircle)
                    }
                    item(key = "again") { SecondButton("Search again", onClick = { runner.scan() }, icon = Icons.Rounded.Search, modifier = Modifier.fillMaxWidth()) }
                }
                is CleanupState.Found -> found(
                    s.report, books, broken, jumbled, copies, finished, filesMayGo,
                    onBook = { books = books.toggle(it) },
                    onBroken = { broken = broken.toggle(it) },
                    onJumbled = { jumbled = jumbled.toggle(it) },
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
                        text = actionText(bookCount, fileCount, fileBytes),
                        onClick = { ask = true },
                        enabled = bookCount + fileCount > 0,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        } else Spacer(Modifier.navigationBarsPadding())
    }

    if (ask && report != null) ConfirmDialog(
        title = "Clean up now?",
        text = confirmText(picks, fileBytes),
        confirmLabel = if (fileCount > 0) "Clean up and delete" else "Clean up",
        danger = fileCount > 0,
        onConfirm = {
            ask = false
            runner.clean(report, picks)
        },
        onDismiss = { ask = false }
    )
}

private fun <T> Set<T>.toggle(item: T): Set<T> = if (item in this) this - item else this + item

private fun LazyListScope.start(hasAccess: Boolean, onAllow: () -> Unit, onScan: () -> Unit) {
    item(key = "what") {
        HelpText(
            "Looks for books you have twice, books with no text, chapters in the wrong order, and files on your phone you no longer need. " +
                "Nothing changes until you say so."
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
    broken: Set<BrokenBook>,
    jumbled: Set<JumbledBook>,
    copies: Set<SameFile>,
    finished: Set<FinishedFile>,
    filesMayGo: Boolean,
    onBook: (SameBook) -> Unit,
    onBroken: (BrokenBook) -> Unit,
    onJumbled: (JumbledBook) -> Unit,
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
                    (if (report.sawFiles) " and ${countText(report.filesLookedAt, "file", "files")}" else "") + ". All of it is in order.",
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
    if (report.brokenBooks.isNotEmpty()) {
        item(key = "broken title") { SectionTitle("Empty or broken books") }
        item(key = "broken help") { HelpText("Taken out of your library. The file on your phone stays, so you can look at it or get a better copy.") }
        items(report.brokenBooks, key = { "e ${it.novel.id}" }, contentType = { "one book" }) { b ->
            PickCard(checked = b in broken, onChange = { onBroken(b) }) { OneBook(b.novel, b.why) }
        }
    }
    if (report.jumbledBooks.isNotEmpty()) {
        item(key = "order title") { SectionTitle("Chapters out of order") }
        item(key = "order help") { HelpText("Puts the chapters in the order of their numbers. Your place and bookmarks move with them.") }
        items(report.jumbledBooks, key = { "o ${it.novel.id}" }, contentType = { "one book" }) { b ->
            PickCard(checked = b in jumbled, onChange = { onJumbled(b) }) { OneBook(b.novel, b.why) }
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

/** Cover, title and one sentence. */
@Composable
private fun OneBook(novel: NovelEntity, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        NovelCover(novel, Modifier.width(52.dp).height(78.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(novel.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            HelpText(text)
        }
    }
}

@Composable
private fun SameBookText(pair: SameBook) {
    OneBook(pair.keep, pair.why)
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
    files == 0 -> "Clean up ${countText(books, "book", "books")}"
    books == 0 -> "Delete ${countText(files, "file", "files")}, ${sizeText(bytes)}"
    else -> "Clean up $books, delete ${countText(files, "file", "files")}"
}

private fun confirmText(picks: CleanupPicks, bytes: Long): String = buildList {
    if (picks.books.isNotEmpty()) add("${countText(picks.books.size, "book is", "books are")} joined with the copy you already have. Places, bookmarks, highlights and notes are kept.")
    if (picks.broken.isNotEmpty()) add("${countText(picks.broken.size, "broken book leaves", "broken books leave")} your library.")
    if (picks.jumbled.isNotEmpty()) add("Chapters are put in order in ${countText(picks.jumbled.size, "book", "books")}.")
    val books = picks.books.size + picks.broken.size + picks.jumbled.size
    if (books > 0) add("You can undo ${if (books == 1) "this" else "these"} for one day.")
    if (picks.copies.size + picks.finished.size > 0) {
        val parts = listOfNotNull(
            if (picks.copies.isNotEmpty()) countText(picks.copies.size, "copy of a file you have twice", "copies of files you have twice") else null,
            if (picks.finished.isNotEmpty()) countText(picks.finished.size, "file of a book you finished", "files of books you finished") else null
        )
        add("Deleted from the phone for good: ${parts.joinToString(" and ")}, ${sizeText(bytes)} together. The books stay in your library.")
    }
}.joinToString("\n\n")

private fun doneText(s: CleanupState.Done): String = buildList {
    if (s.merged > 0) add("${countText(s.merged, "book was", "books were")} joined.")
    if (s.takenOut > 0) add("${countText(s.takenOut, "broken book", "broken books")} left your library.")
    if (s.reordered > 0) add("Chapters were put in order in ${countText(s.reordered, "book", "books")}.")
    if (s.files.count > 0) add("${countText(s.files.count, "file was", "files were")} deleted, ${sizeText(s.files.bytes)} freed.")
    if (s.files.failed > 0) add("${countText(s.files.failed, "file", "files")} could not be deleted. ${if (s.files.failed == 1) "It has" else "They have"} changed or moved since the search, or the phone did not allow it.")
    if (isEmpty()) add("Nothing had to be changed.")
}.joinToString(" ")
