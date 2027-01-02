package com.deathknell.vellumnovel.ui.screens.media

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.data.media.MediaCenter
import com.deathknell.vellumnovel.data.media.MediaDownload
import com.deathknell.vellumnovel.data.media.MediaItem
import com.deathknell.vellumnovel.data.media.MediaKind
import com.deathknell.vellumnovel.data.media.MediaPart
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.ui.components.BackHeader
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.Pill
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.components.SmallTag
import com.deathknell.vellumnovel.ui.components.VellumSheet
import kotlinx.coroutines.CancellationException

/** One series, film or comic: what it is, where you stopped and its chapters or episodes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MediaItemScreen(
    center: MediaCenter,
    itemKey: String,
    onBack: () -> Unit,
    onOpenPart: (MediaItem, Int) -> Unit,
    onOpenPage: (String) -> Unit,
    onMessage: (String) -> Unit
) {
    val item = remember(itemKey) { center.item(itemKey) }
    val state by center.store.state.collectAsStateWithLifecycle()
    if (item == null) {
        BackPage("Not found", onBack) { item { Notice(text = "This item is no longer here. Open it again from its source.") } }
        return
    }
    val kind = MediaKind.of(item.kind) ?: MediaKind.MANGA
    var parts by remember(itemKey) { mutableStateOf<List<MediaPart>?>(null) }
    var failed by remember(itemKey) { mutableStateOf<String?>(null) }
    var tries by remember(itemKey) { mutableIntStateOf(0) }
    val newestFirst = state.settings.newestFirst
    var find by rememberSaveable(itemKey) { mutableStateOf("") }
    var show by rememberSaveable(itemKey) { mutableStateOf(Show.ALL) }
    var menuOf by remember(itemKey) { mutableStateOf<String?>(null) }
    var askMany by remember(itemKey) { mutableStateOf(false) }
    val downloads by center.downloads.list.collectAsStateWithLifecycle()
    val mine = remember(downloads, itemKey) { downloads.filter { it.item.key == itemKey }.associateBy { it.part.id } }
    val scroll = rememberLazyListState()
    LaunchedEffect(itemKey, tries) {
        failed = null
        center.markOpened(item)
        try {
            val loaded = center.parts(item)
            parts = loaded
            center.markSeen(item, loaded)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = PlainError.of(e)
        }
    }
    val progress = state.progress.firstOrNull { it.item.key == item.key }
    val saved = state.saved.any { it.key == item.key }
    val source = center.source(item.sourceId)
    val word = if (kind.isVideo) "episode" else "chapter"
    // The title stands under the cover. It moves into the bar when that is scrolled away.
    val past by remember { derivedStateOf { scroll.firstVisibleItemIndex > 0 } }

    val finished = state.finished[itemKey].orEmpty()
    // A plugin may say only when it opens something that no copy may be kept. Its button goes away then.
    val mayKeep = remember(item, source, downloads) { center.mayKeep(item) }

    fun keep(some: List<MediaPart>) {
        center.download(item, some, parts.orEmpty())
        onMessage(if (some.size == 1) "Saving ${if (parts.orEmpty().size == 1) item.title else some[0].title}" else "Saving ${some.size} ${word}s, one after another")
    }
    fun downloadTap(part: MediaPart) {
        val d = mine[part.id]
        when {
            d == null -> keep(listOf(part))
            d.isOpen -> center.downloads.pause(d.key)
            d.state != MediaDownload.State.DONE -> center.downloads.goOn(d.key)
        }
    }

    parts.orEmpty().withIndex().firstOrNull { it.value.id == menuOf }?.let { (i, one) ->
        val close = { menuOf = null }
        VellumSheet(one.title, close) {
            PartMenu(
                isVideo = kind.isVideo, finished = one.id in finished, before = i, download = mine[one.id], mayKeep = mayKeep,
                onFinish = { center.store.finish(itemKey, setOf(one.id), it); close() },
                onFinishBefore = { center.store.finish(itemKey, parts.orEmpty().take(i).mapTo(HashSet()) { it.id }, true); close() },
                onDownload = { downloadTap(one); close() },
                onDelete = { mine[one.id]?.let { center.downloads.remove(setOf(it.key)) }; close(); onMessage("Deleted from this phone") }
            )
        }
    }
    if (askMany) VellumSheet("Download", { askMany = false }) {
        val at = parts.orEmpty().indexOfFirst { it.id == progress?.partId }
        val have = mine.values.filter { it.state == MediaDownload.State.DONE || it.isOpen }.mapTo(HashSet()) { it.part.id }
        val choices = keepChoices(parts.orEmpty(), at, finished, have, word)
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (choices.isEmpty()) HelpText("Everything is on this phone already, or on its way.", Modifier.padding(horizontal = Dimens.Page))
            choices.forEachIndexed { i, c ->
                if (i > 0) RowDivider()
                ListRow(title = c.title, subtitle = if (c.parts.size == 1) "1 $word" else "${c.parts.size} ${word}s", icon = Icons.Rounded.Download, onClick = { askMany = false; keep(c.parts) }, trailing = {})
            }
            HelpText("They are saved one after another and open without a connection. You can pause them, or delete them again, in Downloads.", Modifier.padding(horizontal = Dimens.Page, vertical = 12.dp))
        }
    }

    Column(Modifier.fillMaxSize()) {
        BackHeader(if (past) item.title else "", onBack) {
            IconButton(onClick = { center.toggleSaved(item); onMessage(if (saved) "Taken out of your library" else "Saved to your library") }) {
                Icon(if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, contentDescription = if (saved) "Saved" else "Save")
            }
        }
        // Each chapter is its own row, so a series with a thousand of them opens as fast as a short one.
        LazyColumn(
            state = scroll,
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(start = Dimens.Page, end = Dimens.Page, top = 4.dp, bottom = 32.dp)
        ) {
            fun part(key: String, content: @Composable () -> Unit) = item(key = key) { Box(Modifier.padding(bottom = 14.dp)) { content() } }

            // Poster look for shows and films: the picture across the page, the title under it.
            if (kind.isVideo) part("cover") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    MediaCover(item, kind.coverRatio(), coverStore = center.covers)
                    Text(item.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                    Text(
                        listOfNotNull(source?.name, item.yearLine.takeIf { it.isNotBlank() }, item.licence.takeIf { it.isNotBlank() }).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else part("cover") {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    MediaCover(item, kind.coverRatio(), modifier = Modifier.width(118.dp), coverStore = center.covers)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(item.title, style = MaterialTheme.typography.titleLarge)
                        if (source != null && source.name != item.title) {
                            Text(source.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (item.yearLine.isNotBlank()) SmallTag(item.yearLine)
                            if (item.licence.isNotBlank()) SmallTag(item.licence)
                        }
                    }
                }
            }
            val list = parts
            part("go") {
                val count = list.orEmpty().size
                // The list can have changed since. The chapter itself counts, and its number only when it is gone.
                val stopped = list.orEmpty().indexOfFirst { it.id == progress?.partId }
                    .takeIf { it >= 0 } ?: (progress?.partIndex ?: 0).coerceIn(0, (count - 1).coerceAtLeast(0))
                // After a finished one comes the next.
                val goesNext = progress != null && progress.partId in finished && stopped < count - 1
                val at = if (goesNext) stopped + 1 else stopped
                MainButton(
                    text = when {
                        progress != null && count > 1 -> "Go on with ${if (goesNext) list.orEmpty()[at].title else progress.partTitle}"
                        progress != null -> "Go on"
                        kind.isVideo -> "Play"
                        else -> "Read"
                    },
                    onClick = { if (count > 0) onOpenPart(item, at) },
                    icon = if (kind.isVideo) Icons.Rounded.PlayArrow else Icons.AutoMirrored.Rounded.MenuBook,
                    enabled = count > 0,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            val only = list?.singleOrNull()
            val keeps = mayKeep && !list.isNullOrEmpty()
            val oneKept = only?.let { mine[it.id] }
            if (item.pageUrl.isNotBlank() || keeps || oneKept != null) part("actions") {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (only != null && (keeps || oneKept != null)) SecondButton(
                        when (oneKept?.state) {
                            null -> "Download"
                            MediaDownload.State.DONE -> "Delete copy"
                            MediaDownload.State.PAUSED -> "Go on saving"
                            MediaDownload.State.FAILED -> "Try again"
                            else -> oneKept.fraction?.let { "Pause, ${(it * 100).toInt()}%" } ?: "Pause"
                        },
                        onClick = { if (oneKept?.state == MediaDownload.State.DONE) menuOf = only.id else downloadTap(only) },
                        icon = when {
                            oneKept == null -> Icons.Rounded.Download
                            oneKept.state == MediaDownload.State.DONE -> Icons.Rounded.CheckCircle
                            oneKept.isOpen -> Icons.Rounded.Pause
                            else -> Icons.Rounded.Download
                        },
                        modifier = Modifier.weight(1f)
                    )
                    else if (keeps) SecondButton("Download", onClick = { askMany = true }, icon = Icons.Rounded.Download, modifier = Modifier.weight(1f))
                    if (item.pageUrl.isNotBlank()) {
                        SecondButton("Open its page", onClick = { onOpenPage(item.pageUrl) }, icon = Icons.Rounded.OpenInBrowser, modifier = Modifier.weight(1f))
                    }
                }
            }
            if (oneKept != null) part("one kept") { HelpText(downloadLine(oneKept)) }
            if (item.summary.isNotBlank()) part("summary") { Summary(item.summary) }
            failed?.let { f ->
                part("failed") { Notice(text = f, title = "Could not load the ${word}s", isError = true, actionLabel = "Try again", onAction = { tries++ }) }
            }
            when {
                list == null -> if (failed == null) part("loading") {
                    Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() }
                }
                list.isEmpty() -> part("empty") { HelpText("This item has nothing the app can open. Its own page may still have it.") }
                list.size > 1 -> {
                    item(key = "title") {
                        SectionTitle(
                            "${list.size} ${word}s", actionLabel = if (newestFirst) "Newest first" else "Oldest first",
                            onAction = { center.store.settings { it.copy(newestFirst = !newestFirst) } }
                        )
                    }
                    if (list.size > FIND_FROM) item(key = "find") {
                        Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = find, onValueChange = { find = it }, placeholder = { Text("Find ${if (kind.isVideo) "an episode" else "a chapter"}") },
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                trailingIcon = { if (find.isNotEmpty()) IconButton(onClick = { find = "" }) { Icon(Icons.Rounded.Close, contentDescription = "Clear") } },
                                singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()
                            )
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Show.entries.forEach { s ->
                                    if (s != Show.HERE || mine.isNotEmpty()) Pill(s.label, show == s, { show = s })
                                }
                            }
                        }
                    }
                    val rows = list.indices.filter { i ->
                        val one = list[i]
                        fitsPart(one, find) && when (show) {
                            Show.ALL -> true
                            Show.LEFT -> one.id !in finished
                            Show.HERE -> mine[one.id] != null
                        }
                    }.let { if (newestFirst) it.asReversed() else it }
                    if (rows.isEmpty()) item(key = "none") { HelpText(if (show == Show.LEFT && find.isBlank()) "You finished all of them." else "No $word fits that.") }
                    items(rows.size, key = { "part ${rows[it]}" }, contentType = { "part" }) { row ->
                        val i = rows[row]
                        val one = list[i]
                        val r = Dimens.CardRadius
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(
                                topStart = if (row == 0) r else 0.dp, topEnd = if (row == 0) r else 0.dp,
                                bottomStart = if (row == rows.lastIndex) r else 0.dp, bottomEnd = if (row == rows.lastIndex) r else 0.dp
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column {
                                if (row > 0) RowDivider()
                                PartRow(
                                    one, here = progress?.partId == one.id, finished = one.id in finished, download = mine[one.id], mayKeep = mayKeep,
                                    onOpen = { onOpenPart(item, i) }, onMenu = { menuOf = one.id }, onDownload = { downloadTap(one) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private enum class Show(val label: String) { ALL("All"), LEFT("Not finished"), HERE("On this phone") }

/** Shorter lists are quicker to look through than to search. */
private const val FIND_FROM = 12

/** A few lines, and the rest on a tap. */
@Composable
private fun Summary(text: String) {
    var all by rememberSaveable { mutableStateOf(false) }
    var cut by remember { mutableStateOf(false) }
    Column {
        Text(
            text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = if (all) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!all) cut = it.hasVisualOverflow }
        )
        if (cut || all) TextButton(onClick = { all = !all }, contentPadding = PaddingValues(0.dp)) { Text(if (all) "Show less" else "Show more") }
    }
}
