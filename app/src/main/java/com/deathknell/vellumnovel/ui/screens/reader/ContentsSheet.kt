package com.deathknell.vellumnovel.ui.screens.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.BookmarkEntity
import com.deathknell.vellumnovel.data.local.ChapterRow
import com.deathknell.vellumnovel.data.local.HighlightNoteEntity
import com.deathknell.vellumnovel.data.reader.Spot
import com.deathknell.vellumnovel.ui.components.ConfirmDialog
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.Segments

/** Chapters, bookmarks and highlights of the open book. */
@Composable
internal fun ContentsBody(state: ReaderState, container: AppContainer, onClose: () -> Unit, startTab: Int = 0) {
    var tab by remember { mutableIntStateOf(startTab) }
    Column(Modifier.fillMaxWidth().fillMaxHeight(0.86f).imePadding()) {
        Segments(listOf("Chapters", "Bookmarks", "Highlights"), tab, { tab = it }, Modifier.padding(horizontal = Dimens.Page))
        Spacer(Modifier.height(10.dp))
        when (tab) {
            0 -> Chapters(state, container, onClose)
            1 -> Bookmarks(state, onClose)
            else -> Highlights(state, onClose)
        }
    }
}

/** Chapters whose name holds the words, or the one with that number. */
internal fun chaptersMatching(rows: List<ChapterRow>, words: String): List<IndexedValue<ChapterRow>> {
    val all = rows.withIndex().toList()
    val q = words.trim()
    if (q.isEmpty()) return all
    val number = q.toIntOrNull()
    val exact = if (number == null) emptyList() else all.filter { it.index + 1 == number }
    return (exact + all.filter { it.value.title.contains(q, ignoreCase = true) }).distinctBy { it.index }
}

@Composable
private fun Chapters(state: ReaderState, container: AppContainer, onClose: () -> Unit) {
    var rows by remember { mutableStateOf<List<ChapterRow>?>(null) }
    var words by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { container.database.chapterDao().observeChapterRows(state.novelId).collect { rows = it } }
    val all = rows ?: return
    val shown = remember(all, words) { chaptersMatching(all, words) }
    val now = state.chapterIndex
    val start = remember { all.indexOfFirst { it.chapterIndex == now }.coerceAtLeast(0) }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (start - 2).coerceAtLeast(0))
    LaunchedEffect(words) { if (words.isNotEmpty()) list.scrollToItem(0) }

    SearchField(words, { words = it }, "Chapter name or number", Modifier.padding(horizontal = Dimens.Page))
    Spacer(Modifier.height(8.dp))
    if (shown.isEmpty()) {
        EmptyWords("No chapter like that", "Try another word, or only the number.")
        return
    }
    LazyColumn(state = list, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
        items(shown, key = { it.value.id }, contentType = { "chapter" }) { (n, row) ->
            val here = row.chapterIndex == now
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (here) Modifier.background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(14.dp)) else Modifier)
                    .clickable {
                        if (here) onClose() else {
                            onClose()
                            state.jumpTo(Spot(row.chapterIndex))
                        }
                    }
                    .heightIn(min = 60.dp)
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${n + 1}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.width(42.dp)
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        row.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (here) FontWeight.Bold else FontWeight.Medium,
                        color = if (row.isRead && !here) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val note = listOfNotNull(
                        "You are here".takeIf { here },
                        "Read".takeIf { row.isRead },
                        "Loads from the internet".takeIf { !row.isDownloaded }
                    ).joinToString(" · ")
                    if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Bookmarks(state: ReaderState, onClose: () -> Unit) {
    var removing by remember { mutableStateOf<BookmarkEntity?>(null) }
    if (state.bookmarks.isEmpty()) {
        EmptyWords("No bookmarks yet", "Tap the bookmark at the top of a page to keep a spot. It then shows here.")
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        items(state.bookmarks, key = { it.id }, contentType = { "bookmark" }) { b ->
            MarkRow(
                title = b.label.ifBlank { "Chapter ${state.numberOf(b.chapterIndex)}" },
                text = b.excerpt,
                note = "",
                color = null,
                icon = Icons.Rounded.DeleteOutline,
                iconLabel = "Remove this bookmark",
                onIcon = { removing = b },
                onClick = {
                    onClose()
                    state.jumpTo(Spot(b.chapterIndex, b.paragraphIndex), b.excerpt.take(40).ifBlank { null })
                }
            )
        }
    }
    removing?.let { b ->
        ConfirmDialog(
            title = "Remove this bookmark?",
            text = "Only the bookmark goes. The chapter and your highlights stay.",
            confirmLabel = "Remove",
            danger = true,
            onConfirm = {
                state.removeBookmark(b)
                removing = null
            },
            onDismiss = { removing = null }
        )
    }
}

@Composable
private fun Highlights(state: ReaderState, onClose: () -> Unit) {
    if (state.highlightList.isEmpty()) {
        EmptyWords("No highlights yet", "Double tap a paragraph to color it or write a note. It then shows here.")
        return
    }
    val names = remember(state.titles) { state.titles.associate { it.chapterIndex to it.title } }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        items(state.highlightList, key = { it.id }, contentType = { "highlight" }) { h: HighlightNoteEntity ->
            MarkRow(
                title = names[h.chapterIndex] ?: "Chapter ${state.numberOf(h.chapterIndex)}",
                text = h.quoteText,
                note = h.noteText,
                color = h.colorHex,
                icon = Icons.Rounded.Edit,
                iconLabel = "Change this highlight",
                onIcon = {
                    onClose()
                    state.openHighlight(h)
                },
                onClick = {
                    onClose()
                    state.jumpTo(Spot(h.chapterIndex, h.paragraphIndex), h.quoteText.take(40).ifBlank { null })
                }
            )
        }
    }
}

@Composable
private fun MarkRow(
    title: String,
    text: String,
    note: String,
    color: String?,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconLabel: String,
    onIcon: () -> Unit,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = Dimens.Page, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (color != null) {
            Box(Modifier.size(14.dp).background(highlightColor(color, MaterialTheme.colorScheme.surface).copy(alpha = 1f), CircleShape))
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (note.isNotBlank()) {
                Text("Note: $note", style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.primary, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        IconButton(onIcon) { Icon(icon, contentDescription = iconLabel, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
internal fun EmptyWords(title: String, text: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun SearchField(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        trailingIcon = if (value.isEmpty()) null else {
            { IconButton({ onChange("") }) { Icon(Icons.Rounded.Close, contentDescription = "Clear") } }
        },
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth()
    )
}
