package com.deathknell.vellumnovel.ui.screens.novel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.ui.components.Compare
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.NovelCover
import com.deathknell.vellumnovel.ui.components.SecondButton

/** The steps between "this book needs its file" and a book that can be read. */
sealed interface LinkStep {
    /** Books already in the app that may be the same one. */
    data class Pick(val books: List<NovelEntity>) : LinkStep
    data object ReadingFile : LinkStep
    /** With [cameFromFile] the book was only added to look at it, and goes again when it is the wrong one. */
    data class Confirm(val book: NovelEntity, val cameFromFile: Boolean) : LinkStep
    data object Joining : LinkStep
    data class Failed(val why: String) : LinkStep
}

internal fun linkTitle(step: LinkStep): String = when (step) {
    is LinkStep.Pick -> "Is it one of these?"
    is LinkStep.Confirm -> "Is this the same book?"
    is LinkStep.Failed -> "That didn't work"
    LinkStep.ReadingFile, LinkStep.Joining -> "One moment"
}

@Composable
internal fun ColumnScope.LinkFileContent(
    current: NovelEntity,
    step: LinkStep,
    onPick: (NovelEntity) -> Unit,
    onChooseFile: () -> Unit,
    onYes: () -> Unit,
    onNo: () -> Unit
) {
    Column(
        modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = Dimens.Page),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        when (step) {
            is LinkStep.Pick -> {
                HelpText("These are already in your library.")
                step.books.forEach { book ->
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        NovelCover(book, modifier = Modifier.width(72.dp).height(108.dp), compactThumbnail = true)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${authorText(book.author)}, ${chaptersText(book.totalChapters)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            SecondButton("Use this one", { onPick(book) }, Modifier.padding(top = 6.dp).fillMaxWidth())
                        }
                    }
                }
                MainButton("Choose a file instead", onChooseFile, Modifier.fillMaxWidth().padding(top = 6.dp), icon = Icons.Rounded.FolderOpen)
            }
            LinkStep.ReadingFile -> Working("Reading the file. A long book can take a minute.")
            LinkStep.Joining -> Working("Moving your place and notes over.")
            is LinkStep.Confirm -> {
                val book = step.book
                Compare("", "Your book", "The file", isHead = true)
                Compare("Title", current.title, book.title)
                Compare("Author", authorText(current.author), authorText(book.author))
                Compare("Chapters", if (current.totalChapters > 0) numberText(current.totalChapters.toLong()) else "Not known", numberText(book.totalChapters.toLong()))
                if (current.lastReadChapterIndex >= book.totalChapters) {
                    Notice(
                        title = "The file is shorter",
                        text = "You were at chapter ${numberText(current.lastReadChapterIndex + 1L)}. This file ends at chapter ${numberText(book.totalChapters.toLong())}, so your place moves there.",
                        isError = true
                    )
                }
                Text(
                    "Your place, read marks, bookmarks, highlights, notes, text rules, shelf and NSFW choice go onto the file. The two become one book.",
                    style = MaterialTheme.typography.bodyLarge
                )
                MainButton("Yes, join them", onYes, Modifier.fillMaxWidth())
                SecondButton("No, it's another book", onNo, Modifier.fillMaxWidth())
            }
            is LinkStep.Failed -> {
                Notice(text = step.why, isError = true)
                MainButton("Choose another file", onChooseFile, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun Working(text: String) {
    Row(modifier = Modifier.padding(vertical = 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        CircularProgressIndicator()
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}
