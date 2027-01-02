package com.deathknell.vellumnovel.ui.screens.media

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.data.media.MediaCenter
import com.deathknell.vellumnovel.data.media.MediaDownload
import com.deathknell.vellumnovel.data.media.MediaItem
import com.deathknell.vellumnovel.data.media.MediaKind
import com.deathknell.vellumnovel.data.media.MediaSection
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.ConfirmDialog
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.Pill
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.screens.more.sizeText

/** What the only part of a film or a single comic is called in its source. */
private val WHOLE = setOf("Play", "Read")

/** Everything kept on the phone for Comics or Watch: how far it is, pausing, trying again and deleting. */
@Composable
fun MediaDownloadsScreen(
    center: MediaCenter,
    start: MediaSection,
    onBack: () -> Unit,
    onOpenItem: (MediaItem) -> Unit,
    onMessage: (String) -> Unit
) {
    val list by center.downloads.list.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(start) }
    var asking by remember { mutableStateOf<Pair<String, Set<String>>?>(null) }
    val here: (MediaDownload) -> Boolean = { MediaKind.of(it.item.kind)?.section == tab }
    val shown = list.filter { here(it) && center.mayShow(it.item) }
    val word = if (tab.isVideo) "episode" else "chapter"

    BackPage(title = "Downloads", onBack = onBack) {
        item(key = "tabs") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { MediaSection.entries.forEach { s -> Pill(s.label, tab == s, { tab = s }) } }
        }
        if (shown.isEmpty()) {
            item(key = "none") {
                HelpText(
                    "Nothing is saved here. Titles that may be kept have a Download button on their page. " +
                        "Most sources don't allow copies, so most titles have none."
                )
            }
            return@BackPage
        }
        item(key = "sum") {
            val open = shown.count { it.isOpen }
            val stopped = shown.count { it.state == MediaDownload.State.PAUSED || it.state == MediaDownload.State.FAILED }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                HelpText("${sizeText(shown.sumOf { it.bytes })} on this phone. It all opens without a connection.")
                if (open > 0) SecondButton("Pause all", { center.downloads.pauseAll(here) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Pause)
                else if (stopped > 0) SecondButton("Go on with all", { center.downloads.goOnAll(here) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.PlayArrow)
            }
        }
        // What is being saved goes first.
        val titles = shown.groupBy { it.item.key }.values.sortedWith(compareBy({ g -> g.none { it.isOpen } }, { it.first().item.title.lowercase() }))
        titles.forEach { group ->
            item(key = group.first().item.key) {
                val item = group.first().item
                GroupCard {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 14.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        MediaCover(item, MediaKind.of(item.kind)?.coverRatio() ?: 1f, Modifier.width(if (tab.isVideo) 92.dp else 52.dp), coverStore = center.covers)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                (if (group.size > 1) "${group.size} ${word}s, " else if (group[0].part.title in WHOLE) "" else "1 $word, ") + sizeText(group.sumOf { it.bytes }),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { asking = item.title to group.mapTo(HashSet()) { it.key } }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete ${item.title} from this phone", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    group.sortedBy { it.part.index }.forEach { d ->
                        RowDivider()
                        PartRow(
                            if (d.part.title in WHOLE) d.part.copy(title = if (tab.isVideo) "Whole film" else "Whole comic") else d.part, here = false, finished = false, download = d, mayKeep = false,
                            onOpen = { onOpenItem(item) }, onMenu = { asking = (d.part.title.takeIf { it !in WHOLE } ?: item.title) to setOf(d.key) },
                            onDownload = { if (d.isOpen) center.downloads.pause(d.key) else if (d.state != MediaDownload.State.DONE) center.downloads.goOn(d.key) },
                            menuIcon = Icons.Rounded.DeleteOutline, menuLabel = "Delete ${d.part.title} from this phone"
                        )
                    }
                }
            }
        }
    }
    asking?.let { (name, keys) ->
        ConfirmDialog(
            title = "Delete $name?", text = "Only the copy on this phone goes away. It stays in your library, with the place where you stopped.",
            confirmLabel = "Delete", danger = true,
            onConfirm = { asking = null; center.downloads.remove(keys); onMessage("Deleted from this phone") }, onDismiss = { asking = null }
        )
    }
}
