package com.deathknell.vellumnovel.ui.screens.novel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.data.edits.ShownTags
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.ContentRatingEntity
import com.deathknell.vellumnovel.data.repository.DownloadProgress
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.NovelCover
import com.deathknell.vellumnovel.ui.components.NsfwTag
import com.deathknell.vellumnovel.ui.components.Pill
import com.deathknell.vellumnovel.ui.components.SecondButton

/** Same side margin as the library's cards. */
internal val NovelSide = 16.dp

/** Cover, title, facts, buttons, anything that needs attention, description and tags. */
@Composable
internal fun NovelHeader(ui: NovelPageUi, button: ReadButton, on: NovelPageActions, modifier: Modifier = Modifier) {
    val novel = ui.novel
    Column(modifier = modifier.fillMaxWidth().padding(horizontal = NovelSide), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(modifier = Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            NovelCover(novel, modifier = Modifier.width(112.dp).height(168.dp), cornerRadius = 14.dp)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                var wholeTitle by rememberSaveable(novel.id) { mutableStateOf(false) }
                Text(
                    text = novel.title,
                    style = MaterialTheme.typography.headlineMedium,
                    maxLines = if (wholeTitle) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(onClickLabel = "Show the whole title") { wholeTitle = !wholeTitle }.semantics { heading() }
                )
                Text(
                    text = authorText(novel.author),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = factsLine(novel, maxOf(ui.chapters?.size ?: 0, novel.totalChapters), ui.site.name),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (novel.rating > 0f) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Star, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        Text("%.1f of 5".format(novel.rating), style = MaterialTheme.typography.labelLarge)
                    }
                }
                NsfwTag(novel.id)
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(Dimens.Gap)) {
            val empty = (ui.chapters?.size ?: 0) == 0 && ui.site.online && !ui.site.gone
            val check = ui.siteState as? SiteState.NeedsCheck
            if (empty && check != null) {
                MainButton(if (check.adultQuestion) "Open the site" else "Open site check", { on.openCheck(check) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.OpenInBrowser)
            } else if (empty && ui.siteState == SiteState.NoAnswer) {
                MainButton("Try again", on.refresh, Modifier.fillMaxWidth(), icon = Icons.Rounded.Refresh)
            } else MainButton(
                text = button.label,
                icon = when (button.kind) {
                    ReadKind.CHOOSE_FILE -> Icons.Rounded.FolderOpen
                    ReadKind.MOVE -> Icons.Rounded.SwapHoriz
                    else -> Icons.Rounded.MenuBook
                },
                enabled = button.kind != ReadKind.WAIT,
                onClick = {
                    when (button.kind) {
                        ReadKind.CHOOSE_FILE -> on.chooseFile()
                        ReadKind.MOVE -> on.move()
                        else -> on.read(button.chapterIndex)
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.Gap)) {
                SecondButton(
                    text = if (novel.inLibrary) ui.shelfName ?: "In library" else "Add to library",
                    icon = if (novel.inLibrary) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd,
                    onClick = if (novel.inLibrary) on.openShelves else on.addToLibrary,
                    modifier = Modifier.weight(1f)
                )
                if (novel.isTrackedOnly) {
                    SecondButton("Find it online", on.move, Modifier.weight(1f))
                } else if (ui.canSaveOffline && (ui.chapters?.size ?: 0) > 0) {
                    val list = ui.chapters
                    val all = list != null && list.size > 0 && list.savedCount == list.size
                    SecondButton(
                        text = when {
                            ui.download?.isActive == true -> "Saving"
                            all -> "Saved offline"
                            else -> "Save offline"
                        },
                        icon = when {
                            ui.download?.isActive == true -> Icons.Rounded.Downloading
                            all -> Icons.Rounded.DownloadDone
                            else -> Icons.Rounded.Download
                        },
                        onClick = on.openOffline,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        Notices(ui, on)
        Synopsis(novel.id, novel.synopsis)
        TagRows(ShownTags.of(novel.tags), on)
        NsfwAnswer(ui.rating, on.setRating, kinds = ui.nsfwKinds, onKinds = on.openNsfwKinds)
    }
}

/** What the app thinks and why, with the other answer one tap away. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun NsfwAnswer(
    rating: ContentRatingEntity?,
    onChoose: (ContentRating?) -> Unit,
    modifier: Modifier = Modifier,
    kinds: List<String> = emptyList(),
    onKinds: () -> Unit = {}
) {
    val chosen = rating?.userChoice != null
    val answer = rating?.effective ?: ContentRating.UNCHECKED
    val open = answer == ContentRating.UNSURE || answer == ContentRating.UNCHECKED
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(Dimens.CardRadius), modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(start = 18.dp, end = 10.dp, top = 12.dp, bottom = if (open) 6.dp else 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(ratingText(rating), style = MaterialTheme.typography.titleMedium)
                    Text(ratingReason(rating), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                when {
                    chosen -> TextButton(onClick = { onChoose(null) }) { Text("Undo") }
                    answer == ContentRating.NSFW -> TextButton(onClick = { onChoose(ContentRating.SAFE) }) { Text("It isn't") }
                    answer == ContentRating.SAFE -> TextButton(onClick = { onChoose(ContentRating.NSFW) }) { Text("It is NSFW") }
                }
            }
            if (open) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.offset(x = (-12).dp)) {
                    TextButton(onClick = { onChoose(ContentRating.NSFW) }) { Text("Yes, NSFW") }
                    TextButton(onClick = { onChoose(ContentRating.SAFE) }) { Text("No") }
                }
            }
            if (answer == ContentRating.NSFW) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 12.dp, end = 8.dp)
                ) {
                    kinds.forEach { Pill(it, selected = true, onClick = onKinds) }
                    Pill(if (kinds.isEmpty()) "Add a category" else "Change", selected = false, onClick = onKinds, leadingIcon = if (kinds.isEmpty()) Icons.Rounded.Add else Icons.Rounded.Edit)
                }
            }
        }
    }
}

/** At most what the reader can do something about, the most pressing first. */
@Composable
private fun Notices(ui: NovelPageUi, on: NovelPageActions) {
    val saved = ui.chapters?.savedCount ?: 0
    if (ui.novel.isTrackedOnly) {
        Notice(
            title = "This book needs a file",
            text = "Your place in it is kept, but the chapters are not on this phone. Choose its file, or find the book online."
        )
    }
    if (ui.site.gone) {
        Notice(
            title = "${ui.site.name} is no longer in the app",
            text = if (saved > 0) "The ${chaptersText(saved)} saved on this phone still open. To read the rest, move the book to another source."
            else "None of its chapters are saved on this phone. Your place and notes are kept. Move the book to another source to go on reading.",
            actionLabel = if (saved > 0) "Move to another source" else null,
            onAction = on.move
        )
    }
    val check = ui.siteState as? SiteState.NeedsCheck
    val listed = (ui.chapters?.size ?: 0) > 0
    if (check != null) SiteCheckNotice(check, hasChapters = listed, onOpen = on.openCheck.takeIf { listed })
    if (ui.siteState == SiteState.NoAnswer) {
        Notice(
            text = if (listed) "${ui.site.name} didn't answer. This is what was here last time. Saved chapters open without internet."
            else "${ui.site.name} didn't answer, so the chapters can't be shown yet. Check your internet and try again.",
            actionLabel = if (listed) "Try again" else null,
            onAction = on.refresh
        )
    }
    DownloadNotice(ui, on)
    ui.job?.let { ProgressCard(it.label, it.done, it.total, unit = "chapter") }
}

@Composable
internal fun SiteCheckNotice(check: SiteState.NeedsCheck, hasChapters: Boolean, /** Null when the page's main button opens it. */ onOpen: ((SiteState.NeedsCheck) -> Unit)?) {
    Notice(
        title = if (check.adultQuestion) "${check.siteName} asks about adult works" else "${check.siteName} wants a quick check",
        text = (if (check.adultQuestion) "This one is marked for adults. Open the site, answer its question, then tap Done."
        else "The site wants to see that you are a person. Open it, pass the check, then tap Done.") +
            if (hasChapters) " Saved chapters open without it." else " The chapters load by themselves after that.",
        actionLabel = if (onOpen == null) null else if (check.adultQuestion) "Open the site" else "Open site check",
        onAction = { onOpen?.invoke(check) }
    )
}

@Composable
private fun DownloadNotice(ui: NovelPageUi, on: NovelPageActions) {
    val d = ui.download ?: return
    val url = d.browserCheckUrl
    when {
        d.isActive -> DownloadCard(d, on)
        url != null && ui.siteState !is SiteState.NeedsCheck ->
            SiteCheckNotice(SiteState.NeedsCheck(url, d.browserCheckSource ?: ui.site.name, d.adultQuestion), hasChapters = true, onOpen = on.openCheck)
        url != null -> Unit
        d.error != null -> Notice(
            title = "Saving stopped",
            text = d.error + if (d.completed > 0) " ${chaptersText(d.completed)} came in before that. It goes on from there." else "",
            actionLabel = "Save offline",
            onAction = on.openOffline,
            onDismiss = on.dismissDownload
        )
        else -> Notice(text = "Done. The saved chapters open without internet.", onDismiss = on.dismissDownload)
    }
}

/** Saving at work, or waiting for its turn. */
@Composable
internal fun DownloadCard(d: DownloadProgress, on: NovelPageActions) {
    if (d.isWaiting) ProgressCard("Waits for another book to finish", 0, 0, unit = "chapter", stopLabel = "Cancel", onStop = on.stopSaving)
    else ProgressCard("Saving for offline", d.completed, d.total, unit = "chapter", stopLabel = "Stop", onStop = on.stopSaving)
}

@Composable
internal fun ProgressCard(label: String, done: Int, total: Int, unit: String, stopLabel: String? = null, onStop: () -> Unit = {}) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(Dimens.CardRadius), modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(start = 18.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label, style = MaterialTheme.typography.titleMedium)
                if (total > 1) {
                    Text(
                        "${numberText(done.toLong())} of ${numberText(total.toLong())} ${unit}s",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                LinearProgressIndicator(progress = { if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f }, modifier = Modifier.fillMaxWidth())
            }
            if (stopLabel != null) TextButton(onClick = onStop) { Text(stopLabel) }
        }
    }
}

@Composable
private fun Synopsis(novelId: String, text: String) {
    if (text.isBlank()) return
    var open by rememberSaveable(novelId) { mutableStateOf(false) }
    var longer by remember(text) { mutableStateOf(false) }
    Column {
        Text(
            text = text.trim(),
            style = MaterialTheme.typography.bodyLarge,
            maxLines = if (open) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { layout: TextLayoutResult -> if (!open) longer = layout.hasVisualOverflow }
        )
        if (longer || open) {
            TextButton(onClick = { open = !open }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                Text(if (open) "Show less" else "Show more")
            }
        }
    }
}

/** One row. What doesn't fit is behind "All tags". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagRows(tags: List<String>, on: NovelPageActions) {
    if (tags.isEmpty()) return
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge
    val density = LocalDensity.current
    BoxWithConstraints {
        val room = constraints.maxWidth
        val fit = remember(tags, room, style, density) {
            with(density) {
                val gap = 8.dp.roundToPx()
                fun widthOf(label: String) = (measurer.measure(label, style, maxLines = 1, softWrap = false).size.width + 34.dp.roundToPx()).coerceAtMost(room)
                fitInRows(tags.map(::widthOf), widthOf("All tags"), gap, room, rows = 1)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            tags.take(fit).forEach { tag -> Pill(tag, selected = false, onClick = { on.searchTag(tag) }) }
            if (fit < tags.size) Pill("All tags", selected = true, onClick = on.openTags)
        }
    }
}

/** How many of [widths] fit in [rows] rows, leaving room for the pill that opens the rest. */
internal fun fitInRows(widths: List<Int>, moreWidth: Int, gap: Int, room: Int, rows: Int): Int {
    fun fits(items: List<Int>): Boolean {
        var row = 1
        var x = 0
        for (w in items) {
            val next = if (x == 0) w else x + gap + w
            if (next <= room) {
                x = next
            } else {
                row++
                x = w
                if (row > rows) return false
            }
        }
        return true
    }
    if (fits(widths)) return widths.size
    for (n in widths.size - 1 downTo 1) if (fits(widths.take(n) + moreWidth)) return n
    return 0
}
