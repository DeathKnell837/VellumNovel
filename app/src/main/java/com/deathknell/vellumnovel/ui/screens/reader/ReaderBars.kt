package com.deathknell.vellumnovel.ui.screens.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deathknell.vellumnovel.ui.components.Dimens
import kotlin.math.roundToInt

/** Over the page while the menus show: where you are, and what belongs to this spot. */
@Composable
internal fun ReaderTopBar(state: ReaderState, onBack: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.statusBarsPadding().heightIn(min = 64.dp).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
            Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                Text(
                    state.chapterTitle.ifBlank { state.novel?.title.orEmpty() },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val book = state.novel?.title.orEmpty()
                if (state.chapterTitle.isNotBlank() && book.isNotBlank()) {
                    Text(
                        book,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (state.hasBook && state.problem == null) {
                val marked = state.bookmarkHere != null
                IconButton({ state.toggleBookmark() }) {
                    Icon(
                        if (marked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        contentDescription = if (marked) "Remove the bookmark" else "Bookmark this spot",
                        tint = if (marked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton({ state.sheet = Sheet.MORE }) { Icon(Icons.Rounded.MoreVert, contentDescription = "More") }
            }
        }
    }
}

/** How far you are, and the five things you do most. */
@Composable
internal fun ReaderBottomBar(state: ReaderState, padForNavigation: Boolean = true) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.then(if (padForNavigation) Modifier.navigationBarsPadding() else Modifier).padding(top = 10.dp, bottom = 6.dp)) {
            if (state.hasBook && state.problem == null) Progress(state)
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                val from = if (state.problem != null) state.problemChapter else state.chapterIndex
                BarButton("Previous", "Previous chapter", Icons.Rounded.SkipPrevious, enabled = state.previousChapter(from) != null) { state.goPrevious() }
                BarButton("Chapters", "Chapters, bookmarks and highlights", Icons.AutoMirrored.Rounded.FormatListBulleted, enabled = state.titles.isNotEmpty()) { state.sheet = Sheet.CONTENTS }
                BarButton("Text", "Text and page", Icons.Rounded.FormatSize) {
                    state.menus = false
                    state.panel = Panel.TEXT
                }
                BarButton("Listen", "Listen to the book", Icons.Rounded.Headphones, enabled = state.hasBook && state.problem == null) {
                    state.menus = false
                    state.listenFrom()
                }
                BarButton("Next", "Next chapter", Icons.Rounded.SkipNext, enabled = state.nextChapter(from) != null) { state.goNext() }
            }
        }
    }
}

@Composable
private fun Progress(state: ReaderState) {
    var dragged by remember { mutableStateOf<Float?>(null) }
    val shown = dragged ?: state.fraction
    Column(Modifier.padding(horizontal = Dimens.Page)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Chapter ${state.numberOf(state.chapterIndex)} of ${state.titles.size.coerceAtLeast(1)}",
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                if (state.paged && state.pageCount > 0 && dragged == null) "Page ${state.pageNumber} of ${state.pageCount}"
                else "${(shown * 100).roundToInt()}% of chapter",
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1
            )
        }
        Slider(
            value = shown,
            onValueChange = { dragged = it },
            onValueChangeFinished = {
                dragged?.let(state::slideTo)
                dragged = null
            },
            modifier = Modifier.semantics { contentDescription = "Place in the chapter" }
        )
        Text(
            bookShare(state.bookPart),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp)
        )
    }
}

/** A long book moves less than one percent a chapter, so small shares get a decimal. */
internal fun bookShare(part: Float): String {
    val percent = part * 100f
    return when {
        percent <= 0f -> "At the start of the book"
        percent >= 99.95f -> "All of the book read"
        percent < 10f -> "%.1f%% of the book".format(java.util.Locale.US, percent)
        else -> "${percent.toInt()}% of the book"
    }
}

/** Five names share the width of a phone, so they grow less than other text does with large letters. */
@Composable
private fun barLabel() = MaterialTheme.typography.labelMedium.let {
    val scale = LocalDensity.current.fontScale
    if (scale <= 1.1f) it else it.copy(fontSize = it.fontSize * (1.1f / scale), letterSpacing = 0.sp)
}

@Composable
private fun RowScope.BarButton(label: String, spoken: String, icon: ImageVector, enabled: Boolean = true, onClick: () -> Unit) {
    val color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.36f)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        modifier = Modifier
            .weight(1f)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = spoken
                role = Role.Button
                if (enabled) onClick { onClick(); true } else disabled()
            }
            .heightIn(min = 60.dp)
            .padding(vertical = 6.dp)
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(26.dp))
        Text(label, style = barLabel(), color = color, maxLines = 1, softWrap = false)
    }
}

/** A small floating button, such as the way back after a jump. */
@Composable
internal fun FloatingChip(text: String, icon: ImageVector?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier
    ) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

internal val WayBackIcon = Icons.AutoMirrored.Rounded.Undo

/** Shown while the page runs up by itself. */
@Composable
internal fun AutoScrollBar(state: ReaderState) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.navigationBarsPadding().padding(bottom = 20.dp)
    ) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ state.changeScrollSpeed(state.scrollSpeed - 10f, done = true) }, enabled = state.scrollSpeed > 15f) {
                Icon(Icons.Rounded.Remove, contentDescription = "Slower")
            }
            Text("Speed ${(state.scrollSpeed / 10f).roundToInt()}", style = MaterialTheme.typography.labelLarge, maxLines = 1)
            IconButton({ state.changeScrollSpeed(state.scrollSpeed + 10f, done = true) }, enabled = state.scrollSpeed < 220f) {
                Icon(Icons.Rounded.Add, contentDescription = "Faster")
            }
            IconButton({ state.autoScrolling = false }) { Icon(Icons.Rounded.Close, contentDescription = "Stop scrolling") }
        }
    }
}
