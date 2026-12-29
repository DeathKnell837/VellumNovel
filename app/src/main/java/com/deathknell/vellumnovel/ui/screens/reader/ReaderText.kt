package com.deathknell.vellumnovel.ui.screens.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.data.reader.AutoShelf
import com.deathknell.vellumnovel.data.reader.QuoteRange
import com.deathknell.vellumnovel.data.reader.Spot
import com.deathknell.vellumnovel.data.repository.LoadedChapter
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.SecondButton

/** The four highlight colours, with the names the paragraph sheet reads out. */
internal val HighlightColors = listOf("#E8B86D" to "Gold", "#7EC8A7" to "Green", "#9CB6D9" to "Blue", "#EA8A9E" to "Pink")

internal fun highlightColor(hex: String, paper: Color): Color {
    val c = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color(0xFFE8B86D))
    return c.copy(alpha = if (paper.luminance() > 0.5f) 0.45f else 0.28f)
}

/** The scrolling text: chapter after chapter, without a break. */
@Composable
internal fun ScrollingText(state: ReaderState, look: TextLook, margin: Dp, onLeave: () -> Unit) {
    val rows = state.rows
    LazyColumn(
        state = state.list,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = margin, end = margin, top = 20.dp, bottom = 40.dp)
    ) {
        items(count = rows.size, key = { rows[it].key }, contentType = { rows[it].kind }) { i ->
            val row = rows[i]
            when (row.kind) {
                RowKind.PREVIOUS -> PreviousLink(state, row.chapter)
                RowKind.TITLE -> ChapterTitle(row.chapter, look)
                RowKind.TEXT -> {
                    val block = row.chapter.text.blocks[row.block]
                    Column {
                        BlockText(state, row.chapter, row.block, look)
                        if (block.endsParagraph) {
                            NoteLine(state, row.chapter.index, block.paragraph)
                            Spacer(Modifier.height(with(LocalDensity.current) { look.gapPx.toDp() }))
                        }
                    }
                }
                RowKind.END -> ChapterEnd(state, row.chapter, onLeave)
            }
        }
    }
}

/** The text cut into pages, turned sideways. */
@Composable
internal fun PagedText(state: ReaderState, margin: Dp, onLeave: () -> Unit) {
    val leaves = state.leaves
    HorizontalPager(
        state = state.pager,
        key = { leaves.getOrNull(it)?.key ?: -1L - it },
        modifier = Modifier.fillMaxSize()
    ) { i ->
        val leaf = leaves.getOrNull(i)
        Box(Modifier.fillMaxSize().padding(start = margin, end = margin, top = PAGE_TOP)) {
            if (leaf == null) return@Box
            if (leaf.page == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ChapterEnd(state, leaf.chapter, onLeave) }
                return@Box
            }
            if (leaf.page.hasTitle) ChapterTitle(leaf.chapter, leaf.look)
            leaf.page.parts.forEach { part ->
                Box(
                    Modifier
                        .offset { IntOffset(0, part.yPx) }
                        .fillMaxWidth()
                        .clipToBounds()
                        .layout { measurable, constraints ->
                            val whole = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                            layout(whole.width, part.heightPx) { whole.place(0, -part.topPx) }
                        }
                ) { BlockText(state, leaf.chapter, part.block, leaf.look) }
            }
        }
    }
}

internal val PAGE_TOP = 20.dp

/** A block of text with its highlight and, while listening, the sentence being read. */
@Composable
private fun BlockText(state: ReaderState, chapter: LoadedChapter, index: Int, look: TextLook) {
    val block = chapter.text.blocks[index]
    val ink = MaterialTheme.colorScheme.onBackground
    val paper = MaterialTheme.colorScheme.background
    val spokenColor = MaterialTheme.colorScheme.primary.copy(alpha = if (paper.luminance() > 0.5f) 0.22f else 0.32f)
    val pickColor = MaterialTheme.colorScheme.surfaceContainerHighest

    // Only the blocks whose sentence changes are drawn again, not the whole screen.
    val spoken by remember(state, chapter, index) {
        derivedStateOf {
            val s = state.listening.sentence
            if (s == null || state.listening.chapterIndex != chapter.index || s.paragraph != block.paragraph) null
            else (s.start.coerceAtLeast(block.start) - block.start to s.end.coerceAtMost(block.end) - block.start).takeIf { it.first < it.second }
        }
    }
    val marks by remember(state, chapter, block) {
        derivedStateOf { state.highlights[state.markKey(chapter.index, block.paragraph)].orEmpty() }
    }
    val base = remember(look, block, marks, paper) {
        val whole = look.textOf(block)
        val parts = marks.mapNotNull { m ->
            val r = QuoteRange.of(chapter.text.paragraphs[block.paragraph], m.quoteText)
            val from = r.first.coerceAtLeast(block.start) - block.start
            val to = (r.last + 1).coerceAtMost(block.end) - block.start
            if (QuoteRange.isWhole(chapter.text.paragraphs[block.paragraph], r) || from >= to) null else Triple(m.colorHex, from, to)
        }
        if (parts.isEmpty()) whole else AnnotatedString.Builder(whole).apply {
            parts.forEach { (hex, from, to) -> addStyle(SpanStyle(background = highlightColor(hex, paper)), from, to) }
        }.toAnnotatedString()
    }
    val shown = spoken?.let { (from, to) ->
        remember(base, from, to, spokenColor) {
            AnnotatedString.Builder(base).apply { addStyle(SpanStyle(background = spokenColor), from, to) }.toAnnotatedString()
        }
    } ?: base
    val whole = remember(marks) {
        val paragraph = chapter.text.paragraphs[block.paragraph]
        marks.lastOrNull { QuoteRange.isWhole(paragraph, QuoteRange.of(paragraph, it.quoteText)) }?.colorHex
    }
    val back = whole?.let { highlightColor(it, paper) } ?: if (state.pickMode) pickColor else null

    BasicText(
        text = shown,
        style = look.body,
        color = { ink },
        modifier = Modifier
            .fillMaxWidth()
            .then(if (back == null) Modifier else Modifier.behindText(back))
    )
}

/** Colour behind a paragraph, a little wider than the text so nothing has to move for it. */
private fun Modifier.behindText(color: Color) = drawBehind {
    val side = 6.dp.toPx()
    val rim = 2.dp.toPx()
    drawRoundRect(color, Offset(-side, -rim), Size(size.width + side * 2, size.height + rim * 2), CornerRadius(6.dp.toPx()))
}

@Composable
private fun NoteLine(state: ReaderState, chapter: Int, paragraph: Int) {
    val note by remember(state, chapter, paragraph) {
        derivedStateOf { state.highlights[state.markKey(chapter, paragraph)].orEmpty().map { it.noteText.trim() }.filter { it.isNotEmpty() }.joinToString("\n") }
    }
    if (note.isBlank()) return
    Row(modifier = Modifier.padding(top = 8.dp), verticalAlignment = Alignment.Top) {
        Icon(Icons.AutoMirrored.Rounded.StickyNote2, contentDescription = "Your note", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ChapterTitle(chapter: LoadedChapter, look: TextLook) {
    val ink = MaterialTheme.colorScheme.onBackground
    Column(Modifier.fillMaxWidth().height(with(LocalDensity.current) { remember(chapter, look) { look.titleHeight(chapter) }.toDp() })) {
        BasicText(chapter.title, style = look.title, color = { ink }, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(6.dp))
        Text(
            text = lengthOf(chapter.wordCount),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

internal fun lengthOf(words: Int): String {
    val minutes = (words / 230f).toInt()
    return "%,d words, ".format(words) + if (minutes < 1) "under a minute" else if (minutes == 1) "about 1 minute" else "about $minutes minutes"
}

@Composable
private fun PreviousLink(state: ReaderState, chapter: LoadedChapter) {
    val previous = state.previousChapter(chapter.index) ?: return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { state.goPrevious() }
            .heightIn(min = 56.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(10.dp))
        Text(
            "Previous: ${previous.title}",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** The end of a chapter. The next one follows under it, so scrolling on works as well as the tap. */
@Composable
private fun ChapterEnd(state: ReaderState, chapter: LoadedChapter, onLeave: () -> Unit) {
    val next = state.nextChapter(chapter.index)
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 44.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (next != null) {
            Text("End of chapter", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = androidx.compose.material3.ripple()) { state.goNext() }
            ) {
                Row(Modifier.padding(start = 20.dp, end = 14.dp, top = 16.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Next chapter", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Text(next.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(8.dp))
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                }
            }
        } else {
            val whole = state.novel?.let { AutoShelf.isWhole(it.sourceId, it.status) } != false
            Text(if (whole) "The end" else "You are up to date", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground)
            Text(
                if (whole) "That was the last chapter of this book." else "This is the newest chapter the app knows of.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            MainButton("Back to the book", onLeave, modifier = Modifier.fillMaxWidth())
            SecondButton("Read this chapter again", { state.jumpTo(Spot(chapter.index)) }, modifier = Modifier.fillMaxWidth())
        }
    }
}
