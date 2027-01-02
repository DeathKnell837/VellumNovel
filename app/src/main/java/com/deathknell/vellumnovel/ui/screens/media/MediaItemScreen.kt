package com.deathknell.vellumnovel.ui.screens.media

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.data.media.MediaCenter
import com.deathknell.vellumnovel.data.media.MediaItem
import com.deathknell.vellumnovel.data.media.MediaKind
import com.deathknell.vellumnovel.data.media.MediaPart
import com.deathknell.vellumnovel.data.media.Playable
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.ui.components.BackHeader
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.components.SmallTag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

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
    var newestFirst by rememberSaveable(itemKey) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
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

    fun download(part: MediaPart) {
        scope.launch {
            val video = runCatching { center.open(item, part) }.getOrNull() as? Playable.Video
            onMessage(if (video != null && center.download(item, part, video)) "Downloading ${if (parts.orEmpty().size == 1) item.title else part.title}" else "This one can't be downloaded")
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
                val at = list.orEmpty().indexOfFirst { it.id == progress?.partId }
                    .takeIf { it >= 0 } ?: (progress?.partIndex ?: 0).coerceIn(0, (count - 1).coerceAtLeast(0))
                MainButton(
                    text = when {
                        progress != null && count > 1 -> "Go on with ${progress.partTitle}"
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
            val mayKeep = kind.isVideo && item.licence.isNotBlank()
            if (item.pageUrl.isNotBlank() || (only != null && mayKeep)) part("actions") {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (only != null && mayKeep) {
                        val kept = center.localFile(item, only) != null
                        SecondButton(
                            if (kept) "On this phone" else "Download", onClick = { download(only) }, enabled = !kept,
                            icon = if (kept) Icons.Rounded.CheckCircle else Icons.Rounded.Download, modifier = Modifier.weight(1f)
                        )
                    }
                    if (item.pageUrl.isNotBlank()) {
                        SecondButton("Open its page", onClick = { onOpenPage(item.pageUrl) }, icon = Icons.Rounded.OpenInBrowser, modifier = Modifier.weight(1f))
                    }
                }
            }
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
                        SectionTitle("${list.size} ${word}s", actionLabel = if (newestFirst) "Newest first" else "Oldest first", onAction = { newestFirst = !newestFirst })
                    }
                    items(list.size, key = { "part $it" }, contentType = { "part" }) { row ->
                        val i = if (newestFirst) list.lastIndex - row else row
                        val one = list[i]
                        val here = progress?.partId == one.id
                        val kept = center.localFile(item, one) != null
                        val r = Dimens.CardRadius
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(
                                topStart = if (row == 0) r else 0.dp, topEnd = if (row == 0) r else 0.dp,
                                bottomStart = if (row == list.lastIndex) r else 0.dp, bottomEnd = if (row == list.lastIndex) r else 0.dp
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column {
                                if (row > 0) RowDivider()
                                ListRow(
                                    title = one.title,
                                    subtitle = listOfNotNull(one.detail.takeIf { it.isNotBlank() }, if (here) "You are here" else null, if (kept) "On this phone" else null)
                                        .joinToString(" · ").ifBlank { null },
                                    titleColor = if (here) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    onClick = { onOpenPart(item, i) },
                                    trailing = if (!mayKeep) null else {
                                        {
                                            if (kept) Icon(Icons.Rounded.CheckCircle, contentDescription = "On this phone", tint = MaterialTheme.colorScheme.primary)
                                            else IconButton(onClick = { download(one) }) { Icon(Icons.Rounded.Download, contentDescription = "Download ${one.title}") }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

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
