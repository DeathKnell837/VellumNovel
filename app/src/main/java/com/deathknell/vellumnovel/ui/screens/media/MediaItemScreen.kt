package com.deathknell.vellumnovel.ui.screens.media

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.data.media.MediaCenter
import com.deathknell.vellumnovel.data.media.MediaItem
import com.deathknell.vellumnovel.data.media.MediaKind
import com.deathknell.vellumnovel.data.media.MediaPart
import com.deathknell.vellumnovel.data.media.Playable
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.components.SmallTag
import kotlinx.coroutines.launch

/** One series, film or comic: what it is, where you stopped and its chapters or episodes. */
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
    val scope = rememberCoroutineScope()
    LaunchedEffect(itemKey) {
        center.markOpened(item)
        runCatching { center.parts(item) }
            .onSuccess { loaded -> parts = loaded; center.markSeen(item, loaded) }
            .onFailure { failed = it.message ?: "Could not load the list" }
    }
    val progress = state.progress.firstOrNull { it.item.key == item.key }
    val saved = state.saved.any { it.key == item.key }
    val source = center.source(item.sourceId)
    val word = if (kind.isVideo) "episode" else "chapter"

    BackPage(item.title, onBack, actions = {
        IconButton(onClick = { center.toggleSaved(item); onMessage(if (saved) "Taken out of Saved" else "Saved") }) {
            Icon(if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, contentDescription = if (saved) "Saved" else "Save")
        }
    }) {
        // Poster look for shows and films: the picture across the page, the title under it.
        if (kind.isVideo) item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MediaCover(item, kind.coverRatio(), coverStore = center.covers)
                Text(item.title, style = MaterialTheme.typography.headlineSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold)
                Text(listOfNotNull(source?.name, item.year.takeIf { it.isNotBlank() }, item.licence.takeIf { it.isNotBlank() }).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!kind.isVideo) item {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                MediaCover(item, kind.coverRatio(), modifier = Modifier.width(118.dp), coverStore = center.covers)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(item.title, style = MaterialTheme.typography.titleLarge)
                    Text(source?.name ?: "", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (item.year.isNotBlank()) SmallTag(item.year)
                        if (item.licence.isNotBlank()) SmallTag(item.licence)
                    }
                }
            }
        }
        item {
            val list = parts.orEmpty()
            val resumeAt = progress?.partIndex?.coerceIn(0, (list.size - 1).coerceAtLeast(0)) ?: 0
            MainButton(
                text = when {
                    progress != null && list.size > 1 -> "Go on with ${progress.partTitle}"
                    progress != null -> "Go on"
                    kind.isVideo -> "Play"
                    else -> "Read"
                },
                onClick = { if (list.isNotEmpty()) onOpenPart(item, resumeAt) },
                icon = Icons.Rounded.PlayArrow,
                enabled = list.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (item.summary.isNotBlank()) item { HelpText(item.summary) }
        if (item.pageUrl.isNotBlank()) item { SecondButton("Open its page", onClick = { onOpenPage(item.pageUrl) }, icon = Icons.Rounded.OpenInBrowser) }
        failed?.let { f -> item { Notice(text = f, title = "Could not load the ${word}s", isError = true) } }
        val list = parts
        if (list == null && failed == null) item { Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() } }
        if (list != null && list.size > 1) item { SectionTitle("${list.size} ${word}s") }
        if (list != null && list.isNotEmpty()) item {
            GroupCard {
                list.forEachIndexed { i, part ->
                    if (i > 0) RowDivider()
                    val here = progress?.partId == part.id
                    val kept = center.localFile(item, part) != null
                    ListRow(
                        title = part.title,
                        subtitle = listOfNotNull(part.detail.takeIf { it.isNotBlank() }, if (here) "You are here" else null, if (kept) "On this phone" else null)
                            .joinToString(" · ").ifBlank { null },
                        titleColor = if (here) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        onClick = { onOpenPart(item, i) },
                        trailing = if (kind.isVideo && item.licence.isNotBlank()) {
                            {
                                if (kept) Icon(Icons.Rounded.CheckCircle, contentDescription = "On this phone", tint = MaterialTheme.colorScheme.primary)
                                else IconButton(onClick = {
                                    scope.launch {
                                        val video = runCatching { center.open(item, part) }.getOrNull() as? Playable.Video
                                        onMessage(if (video != null && center.download(item, part, video)) "Downloading ${part.title}" else "This one can't be downloaded")
                                    }
                                }) { Icon(Icons.Rounded.Download, contentDescription = "Download") }
                            }
                        } else null
                    )
                }
            }
        }
        if (list != null && list.isEmpty()) item { HelpText("This item has nothing the app can open. Its own page may still have it.") }
        item { Spacer(Modifier.padding(8.dp)) }
    }
}
