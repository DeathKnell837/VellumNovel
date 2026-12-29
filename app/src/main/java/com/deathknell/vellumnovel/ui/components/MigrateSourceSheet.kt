package com.deathknell.vellumnovel.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.migration.MigrationEligibility
import com.deathknell.vellumnovel.data.migration.MoveSearch
import com.deathknell.vellumnovel.data.migration.SiteCheckNeeded
import com.deathknell.vellumnovel.data.migration.SourceMigrationCandidate
import com.deathknell.vellumnovel.data.migration.SourceMigrationEngine
import com.deathknell.vellumnovel.data.sources.SourceNames
import com.deathknell.vellumnovel.ui.screens.novel.authorText
import com.deathknell.vellumnovel.ui.screens.novel.chaptersText
import com.deathknell.vellumnovel.ui.screens.novel.numberText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Finds the same book on another site and moves it there, with a page in between that says what happens. */
@Composable
fun MigrateSourceSheet(
    container: AppContainer,
    currentNovel: NovelEntity,
    onMigrated: (NovelEntity) -> Unit,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit
) {
    var words by remember { mutableStateOf(currentNovel.title) }
    var round by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<MoveSearch?>(null) }
    var chosen by remember { mutableStateOf<SourceMigrationCandidate?>(null) }
    var keepText by remember { mutableStateOf(true) }
    var moving by remember { mutableStateOf(false) }
    var check by remember { mutableStateOf<SiteCheckNeeded?>(null) }
    var savedChapters by remember { mutableIntStateOf(currentNovel.downloadedChapters) }

    LaunchedEffect(currentNovel.id, round) {
        result = null
        savedChapters = container.database.chapterDao().getChapterRowsOnce(currentNovel.id).count { it.isDownloaded }
        result = SourceMigrationEngine.search(currentNovel, container.sourceRegistry, words)
    }

    fun move(to: SourceMigrationCandidate) {
        moving = true
        // Not tied to the sheet, so closing it can't stop the move halfway.
        container.appScope.launch {
            container.libraryRepository.cancelDownload(currentNovel.id)
            container.libraryRepository.dismissDownloadBanner(currentNovel.id)
            val moved = SourceMigrationEngine.migrateNovelSource(
                db = container.database,
                sources = container.sourceRegistry,
                oldNovelId = currentNovel.id,
                candidate = to,
                // The page before this one said how many chapters would be missing.
                allowLowerChapters = true,
                keepSavedText = keepText,
                edits = container.novelEdits
            )
            withContext(Dispatchers.Main) {
                moving = false
                moved.onSuccess {
                    onMessage("Moved to ${to.sourceName}.")
                    onMigrated(it)
                }.onFailure { onMessage("The book could not be moved. Nothing was changed. Try again.") }
            }
        }
    }

    val candidate = chosen
    VellumSheet(title = if (candidate == null) "Move to another source" else "Move to ${candidate.sourceName}?", onDismiss = { if (!moving) onDismiss() }) {
        if (candidate == null) {
            MoveSearchContent(
                current = currentNovel,
                words = words,
                onWords = { words = it },
                onSearch = { round++ },
                result = result,
                onCheck = { check = it },
                onChoose = { chosen = it }
            )
        } else {
            MoveConfirmContent(
                current = currentNovel,
                candidate = candidate,
                savedChapters = savedChapters,
                keepText = keepText,
                onKeepText = { keepText = it },
                moving = moving,
                onMove = { move(candidate) },
                onBack = { chosen = null }
            )
        }
    }

    check?.let { site ->
        val done: () -> Unit = { check = null; round += 1 }
        SourceBrowserDialog(url = site.url, sourceName = site.sourceName, onRetry = done, onDismiss = done)
    }
}

private fun chapters(n: Int) = chaptersText(n)

private fun siteLine(novel: NovelEntity): String = when (novel.sourceId) {
    "local" -> "a file on this phone"
    "tracked" -> "a list, without its chapters"
    else -> SourceNames.of(novel.sourceId)
}

@Composable
internal fun ColumnScope.MoveSearchContent(
    current: NovelEntity,
    words: String,
    onWords: (String) -> Unit,
    onSearch: () -> Unit,
    result: MoveSearch?,
    onCheck: (SiteCheckNeeded) -> Unit,
    onChoose: (SourceMigrationCandidate) -> Unit
) {
    Column(
        modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = Dimens.Page),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        HelpText(
            "Now from ${siteLine(current)}" + (if (current.totalChapters > 0) ", ${chapters(current.totalChapters)}" else "") +
                ". Pick the same book on another site to read it from there."
        )
        OutlinedTextField(
            value = words,
            onValueChange = onWords,
            label = { Text("Title to look for") },
            singleLine = true,
            trailingIcon = { IconButton(onClick = onSearch, enabled = words.isNotBlank()) { Icon(Icons.Rounded.Search, contentDescription = "Search again") } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { if (words.isNotBlank()) onSearch() }),
            modifier = Modifier.fillMaxWidth()
        )
        if (result == null) {
            Row(modifier = Modifier.padding(vertical = 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                CircularProgressIndicator()
                Text("Looking on the other sites. This can take half a minute.", style = MaterialTheme.typography.bodyLarge)
            }
            return@Column
        }
        result.candidates.forEach { CandidateCard(it, onChoose = { onChoose(it) }) }
        if (result.candidates.isEmpty()) {
            Notice(
                title = "Not found",
                text = "No site that answered has this book. Some books go by another title, so try a shorter or different one."
            )
        }
        result.checks.forEach { site ->
            Notice(
                title = "${site.sourceName} wants a quick check",
                text = "Open the site, pass its check, then tap Done. The search runs again after that.",
                actionLabel = "Open site check",
                onAction = { onCheck(site) }
            )
        }
        if (result.unreachable.isNotEmpty()) {
            HelpText("No answer from ${result.unreachable.joinToString(" and ")}. Check your internet and search again.")
        }
    }
}

private fun authorLine(c: SourceMigrationCandidate): String = when (c.sameAuthor) {
    true -> "Same author"
    false -> "Another author: ${c.novel.author}"
    null -> c.novel.author.takeIf { it.isNotBlank() && it != "Unknown Author" }?.let { "By $it" } ?: "Author not known"
}

private fun countLine(c: SourceMigrationCandidate): String = chapters(c.verifiedChapterCount) + when {
    c.currentChapterCount <= 0 -> ""
    c.chapterDelta > 0 -> ", ${numberText(c.chapterDelta.toLong())} more than now"
    c.chapterDelta < 0 -> ", ${numberText(-c.chapterDelta.toLong())} fewer than now"
    else -> ", the same as now"
}

@Composable
private fun CandidateCard(c: SourceMigrationCandidate, onChoose: () -> Unit) {
    val fewer = c.eligibility == MigrationEligibility.FEWER_CHAPTERS
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val warn = MaterialTheme.colorScheme.error
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        NovelCover(c.novel, modifier = Modifier.width(72.dp).height(108.dp), compactThumbnail = true)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(c.sourceName, style = MaterialTheme.typography.titleMedium)
            Text(c.novel.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(authorLine(c), style = MaterialTheme.typography.bodyMedium, color = if (c.sameAuthor == false) warn else quiet)
            Text(countLine(c), style = MaterialTheme.typography.bodyMedium, color = if (fewer) warn else quiet)
            SecondButton("Look at this one", onChoose, Modifier.padding(top = 6.dp).fillMaxWidth())
        }
    }
}

@Composable
internal fun ColumnScope.MoveConfirmContent(
    current: NovelEntity,
    candidate: SourceMigrationCandidate,
    savedChapters: Int,
    keepText: Boolean,
    onKeepText: (Boolean) -> Unit,
    moving: Boolean,
    onMove: () -> Unit,
    onBack: () -> Unit
) {
    val missing = -candidate.chapterDelta
    Column(modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(modifier = Modifier.padding(horizontal = Dimens.Page), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Compare("", "Now", "After", isHead = true)
            Compare("From", siteLine(current).replaceFirstChar { it.uppercase() }, candidate.sourceName)
            Compare("Chapters", if (current.totalChapters > 0) numberText(current.totalChapters.toLong()) else "None", numberText(candidate.verifiedChapterCount.toLong()))
            Compare("Author", authorText(current.author), authorText(candidate.novel.author))
            if (missing > 0 && candidate.currentChapterCount > 0) {
                Notice(
                    title = "${chapters(missing)} fewer",
                    text = "${candidate.sourceName} doesn't have the whole book. The last ${chapters(missing)} would be gone from the app.",
                    isError = true
                )
            }
            if (candidate.sameAuthor == false) {
                Notice(title = "Another author", text = "This may be a different book with the same title. Check before you move.", isError = true)
            }
            Text(
                "Your place, read marks, bookmarks, highlights, notes, text rules, shelf, NSFW choice and your own title or cover all move with it. Chapters are matched by name and number.",
                style = MaterialTheme.typography.bodyLarge
            )
            if (current.sourceId == "local") HelpText("The file on your phone is not touched.")
        }
        if (savedChapters > 0) {
            SwitchRow(
                title = "Keep the text saved on this phone",
                subtitle = if (keepText) "Chapters that match keep the text you have now" else "All chapters come new from ${candidate.sourceName} and need internet",
                checked = keepText,
                onCheckedChange = onKeepText,
                enabled = !moving
            )
        }
        Column(modifier = Modifier.padding(horizontal = Dimens.Page), verticalArrangement = Arrangement.spacedBy(Dimens.Gap)) {
            HelpText("To undo it later, move the book back the same way" + if (current.sourceId == "local") " or import the file again." else ".")
            MainButton(if (moving) "Moving" else if (missing > 0 && candidate.currentChapterCount > 0) "Move anyway" else "Move here", onMove, Modifier.fillMaxWidth(), enabled = !moving)
            SecondButton("Back to the list", onBack, Modifier.fillMaxWidth(), enabled = !moving)
        }
    }
}

@Composable
internal fun Compare(label: String, now: String, after: String, isHead: Boolean = false) {
    val style = if (isHead) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyLarge
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, style = style, color = quiet, modifier = Modifier.width(with(LocalDensity.current) { 84.sp.toDp() }))
        Text(now, style = style, color = if (isHead) quiet else MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        Text(after, style = style, color = if (isHead) quiet else MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
    }
}
