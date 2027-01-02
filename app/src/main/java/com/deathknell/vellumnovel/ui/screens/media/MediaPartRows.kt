package com.deathknell.vellumnovel.ui.screens.media

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RemoveDone
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.data.media.MediaDownload
import com.deathknell.vellumnovel.data.media.MediaPart
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.screens.more.sizeText

/** How far a download is, in a few words. */
internal fun downloadLine(d: MediaDownload): String = when (d.state) {
    MediaDownload.State.WAITING -> "Waiting its turn"
    MediaDownload.State.RUNNING -> "Saving, " + howFar(d)
    MediaDownload.State.PAUSED -> if (d.done > 0) "Paused at ${howFar(d)}" else "Paused"
    MediaDownload.State.FAILED -> "Not saved. ${d.problem}"
    MediaDownload.State.DONE -> "On this phone" + if (d.bytes > 0) ", ${sizeText(d.bytes)}" else ""
}

private fun howFar(d: MediaDownload): String = when {
    d.total <= 0L -> "getting ready"
    d.isVideo -> "${d.done * 100 / d.total}%"
    else -> "${d.done} of ${d.total} pages"
}

/** One chapter or episode: whether it is finished, where you are, its download and a menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PartRow(
    part: MediaPart,
    here: Boolean,
    finished: Boolean,
    download: MediaDownload?,
    mayKeep: Boolean,
    onOpen: () -> Unit,
    onMenu: () -> Unit,
    onDownload: () -> Unit,
    menuIcon: ImageVector = Icons.Rounded.MoreVert,
    menuLabel: String = "More about ${part.title}"
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().combinedClickable(onLongClickLabel = menuLabel, onLongClick = onMenu, onClick = onOpen)
            .defaultMinSize(minHeight = 64.dp).padding(start = 18.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                part.title, style = MaterialTheme.typography.titleMedium,
                color = when { here -> colors.primary; finished -> colors.onSurfaceVariant; else -> colors.onSurface }
            )
            val line = listOfNotNull(
                part.detail.takeIf { it.isNotBlank() },
                if (here) "You are here" else if (finished) "Finished" else null,
                download?.let(::downloadLine)
            ).joinToString(" · ")
            if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodyMedium, color = if (download?.state == MediaDownload.State.FAILED) colors.error else colors.onSurfaceVariant)
        }
        if (download != null || mayKeep) DownloadButton(part.title, download, onDownload)
        IconButton(onClick = onMenu) { Icon(menuIcon, contentDescription = menuLabel, tint = colors.onSurfaceVariant) }
    }
}

/** Starts, pauses, goes on or tries again, whatever fits now. */
@Composable
internal fun DownloadButton(name: String, download: MediaDownload?, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    when (download?.state) {
        null -> IconButton(onClick = onClick) { Icon(Icons.Rounded.Download, contentDescription = "Download $name") }
        MediaDownload.State.DONE -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = "On this phone", tint = colors.primary)
        }
        MediaDownload.State.WAITING, MediaDownload.State.RUNNING -> IconButton(onClick = onClick) {
            Box(contentAlignment = Alignment.Center) {
                val f = download.fraction
                if (f != null) CircularProgressIndicator(progress = { f }, modifier = Modifier.size(32.dp), strokeWidth = 2.5.dp)
                else if (download.state == MediaDownload.State.RUNNING) CircularProgressIndicator(modifier = Modifier.size(32.dp), strokeWidth = 2.5.dp)
                Icon(Icons.Rounded.Pause, contentDescription = "Pause $name", modifier = Modifier.size(18.dp))
            }
        }
        MediaDownload.State.PAUSED -> IconButton(onClick = onClick) { Icon(Icons.Rounded.PlayArrow, contentDescription = "Go on with $name", tint = colors.primary) }
        MediaDownload.State.FAILED -> IconButton(onClick = onClick) { Icon(Icons.Rounded.ErrorOutline, contentDescription = "Try $name again", tint = colors.error) }
    }
}

/** What can be done with one chapter or episode. */
@Composable
internal fun PartMenu(
    isVideo: Boolean,
    finished: Boolean,
    before: Int,
    download: MediaDownload?,
    mayKeep: Boolean,
    onFinish: (Boolean) -> Unit,
    onFinishBefore: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit
) = Column {
    val word = if (isVideo) "watched" else "read"
    ListRow(
        title = if (finished) "Mark as not $word" else "Mark as $word",
        icon = if (finished) Icons.Rounded.RemoveDone else Icons.Rounded.Done, onClick = { onFinish(!finished) }, trailing = {}
    )
    if (before > 0) {
        RowDivider()
        ListRow(title = "Mark all before it as $word", subtitle = if (before == 1) "1 before it" else "$before before it", icon = Icons.Rounded.DoneAll, onClick = onFinishBefore, trailing = {})
    }
    if (download == null && mayKeep) {
        RowDivider()
        ListRow(title = "Download", subtitle = "Opens without a connection", icon = Icons.Rounded.Download, onClick = onDownload, trailing = {})
    }
    if (download != null) {
        if (download.state != MediaDownload.State.DONE) {
            RowDivider()
            ListRow(
                title = when (download.state) { MediaDownload.State.PAUSED -> "Go on"; MediaDownload.State.FAILED -> "Try again"; else -> "Pause" },
                subtitle = downloadLine(download), icon = if (download.isOpen) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, onClick = onDownload, trailing = {}
            )
        }
        RowDivider()
        ListRow(
            title = if (download.state == MediaDownload.State.DONE) "Delete from this phone" else "Stop and delete",
            subtitle = if (download.bytes > 0) "Frees ${sizeText(download.bytes)}" else null,
            icon = Icons.Rounded.DeleteOutline, iconTint = MaterialTheme.colorScheme.error, onClick = onDelete, trailing = {}
        )
    }
}

/** How much of a series to keep. */
internal data class KeepChoice(val title: String, val parts: List<MediaPart>)

/** [from] is where the reader is. What is here already is left out. */
internal fun keepChoices(list: List<MediaPart>, from: Int, finished: Set<String>, have: Set<String>, word: String): List<KeepChoice> {
    val left = list.filter { it.id !in have }
    val next = list.drop(from.coerceAtLeast(0)).filter { it.id !in have && it.id !in finished }
    val open = left.filter { it.id !in finished }
    return buildList {
        for (n in listOf(5, 20)) if (next.size > n) add(KeepChoice("The next $n ${word}s", next.take(n)))
        if (open.isNotEmpty() && open.size < left.size) add(KeepChoice("All that are not finished", open))
        if (left.isNotEmpty()) add(KeepChoice(if (left.size == list.size) "All ${list.size} ${word}s" else "All the rest", left))
    }
}

/** Finds "12" in "Chapter 12: The door", and not in "Chapter 112". Anything else is looked for as it is. */
internal fun fitsPart(part: MediaPart, words: String): Boolean {
    val w = words.trim()
    if (w.isEmpty()) return true
    if (w.all { it.isDigit() }) return Regex("(?<!\\d)0*${w.trimStart('0').ifEmpty { "0" }}(?!\\d)").containsMatchIn(part.title) || part.index + 1 == w.toIntOrNull()
    return part.title.contains(w, ignoreCase = true)
}
