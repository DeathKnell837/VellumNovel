package com.deathknell.vellumnovel.ui.screens.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.engine.DictionaryResult
import com.deathknell.vellumnovel.data.engine.LookUp
import com.deathknell.vellumnovel.data.local.HighlightNoteEntity
import com.deathknell.vellumnovel.data.reader.QuoteRange
import com.deathknell.vellumnovel.ui.components.ConfirmDialog
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.MainButton
import kotlinx.coroutines.launch

/**
 * What you can do with a paragraph, or with some words of it. Tapping a word picks it, tapping
 * another one picks all between them.
 */
@Composable
internal fun ParagraphBody(state: ReaderState, container: AppContainer, paragraph: PickedParagraph, onMessage: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val text = paragraph.text
    val marks = state.highlightsAt(paragraph.spot)
    var picked by remember(paragraph) {
        mutableStateOf(marks.lastOrNull()?.let { QuoteRange.of(text, it.quoteText) }?.takeUnless { QuoteRange.isWhole(text, it) })
    }
    val range = picked ?: text.indices
    val words = text.substring(range.first, (range.last + 1).coerceAtMost(text.length))
    val current = marks.lastOrNull { QuoteRange.overlap(QuoteRange.of(text, it.quoteText), range) }
    var note by remember(paragraph, current?.id) { mutableStateOf(current?.noteText.orEmpty()) }
    var meaning by remember(paragraph) { mutableStateOf<LookUp?>(null) }
    var looking by remember(paragraph) { mutableStateOf(false) }
    var asked by remember(paragraph) { mutableStateOf("") }
    var askRemove by remember { mutableStateOf(false) }

    fun save(color: String, withNote: String, message: String) {
        val base = current ?: HighlightNoteEntity(
            novelId = state.novelId, chapterIndex = paragraph.spot.chapter, paragraphIndex = paragraph.spot.paragraph, quoteText = words
        )
        state.saveHighlight(base.copy(quoteText = words, colorHex = color, noteText = withNote.trim()))
        onMessage(message)
    }

    Column(
        Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = Dimens.Page),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Passage(text, picked, current?.colorHex) { at -> picked = QuoteRange.afterTap(text, picked, at) }
        if (picked == null) {
            HelpText("The whole paragraph is picked. Tap a word to pick only that, then another to pick all between.")
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HelpText("Tap another word to pick all between.", Modifier.weight(1f))
                TextButton({ picked = null }, Modifier.heightIn(min = 48.dp)) { Text("Pick it all") }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            HighlightColors.forEach { (hex, name) ->
                ColorDot(name, hex, selected = current?.colorHex == hex) {
                    save(hex, note, if (current == null) "Highlight saved" else "Highlight changed")
                }
            }
            Box(Modifier.weight(1f))
            if (current != null) {
                TextButton(
                    {
                        if (current.noteText.isBlank()) state.removeHighlight(current) else askRemove = true
                    },
                    Modifier.heightIn(min = 48.dp)
                ) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            }
        }

        OutlinedTextField(
            value = note,
            onValueChange = { note = it },
            label = { Text("Your note") },
            shape = RoundedCornerShape(16.dp),
            maxLines = 5,
            modifier = Modifier.fillMaxWidth()
        )
        if (note.trim() != current?.noteText.orEmpty().trim()) {
            MainButton("Save note", { save(current?.colorHex ?: HighlightColors.first().first, note, "Note saved") }, Modifier.fillMaxWidth())
        }

        Row(Modifier.fillMaxWidth()) {
            Action("Copy", Icons.Rounded.ContentCopy) {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Text from a book", words))
                onMessage("Copied")
                onClose()
            }
            Action("Share", Icons.Rounded.Share) {
                val from = listOfNotNull(state.novel?.title, paragraph.chapterTitle.ifBlank { null }).joinToString(", ")
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "“$words”\n$from")
                runCatching { context.startActivity(Intent.createChooser(send, "Share these words")) }
                onClose()
            }
            Action("Meaning", Icons.AutoMirrored.Rounded.MenuBook) {
                val one = picked?.takeIf { QuoteRange.isOneWord(text, it) }
                if (one == null) {
                    meaning = LookUp.NotAWord
                } else {
                    asked = words
                    looking = true
                    meaning = null
                    scope.launch {
                        meaning = container.dictionaryService.lookUp(words)
                        looking = false
                    }
                }
            }
            Action("Listen", Icons.Rounded.Headphones) {
                state.listenFrom(paragraph.spot.copy(char = range.first))
                onClose()
            }
            val marked = state.bookmarkAt(paragraph.spot) != null
            Action("Bookmark", if (marked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder) { state.toggleBookmark(paragraph.spot) }
        }
        if (looking) CircularProgressIndicator(Modifier.size(28.dp).align(Alignment.CenterHorizontally), strokeWidth = 3.dp)
        meaning?.let { Meaning(it, asked) }
    }

    if (askRemove && current != null) {
        ConfirmDialog(
            title = "Remove this highlight?",
            text = "The note you wrote with it goes too. The book itself does not change.",
            confirmLabel = "Remove",
            danger = true,
            onConfirm = {
                askRemove = false
                state.removeHighlight(current)
            },
            onDismiss = { askRemove = false }
        )
    }
}

@Composable
private fun Passage(text: String, picked: IntRange?, colorHex: String?, onTap: (Int) -> Unit) {
    val paper = MaterialTheme.colorScheme.background
    val back = if (colorHex != null) highlightColor(colorHex, paper) else MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
    val shown = remember(text, picked, back) {
        AnnotatedString.Builder(text).apply {
            if (picked != null) addStyle(SpanStyle(background = back), picked.first, (picked.last + 1).coerceAtMost(text.length))
        }.toAnnotatedString()
    }
    var laid by remember { mutableStateOf<TextLayoutResult?>(null) }
    val tap by rememberUpdatedState(onTap)
    val ink = MaterialTheme.colorScheme.onBackground
    Surface(
        color = if (picked == null && colorHex != null) back else paper,
        shape = RoundedCornerShape(Dimens.CardRadius),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(Modifier.heightIn(max = 210.dp).verticalScroll(rememberScrollState()).padding(16.dp)) {
            BasicText(
                shown,
                style = MaterialTheme.typography.bodyLarge,
                color = { ink },
                onTextLayout = { laid = it },
                modifier = Modifier.fillMaxWidth().pointerInput(Unit) {
                    detectTapGestures { at -> laid?.let { tap(it.getOffsetForPosition(at)) } }
                }
            )
        }
    }
}

@Composable
private fun ColorDot(name: String, hex: String, selected: Boolean, onClick: () -> Unit) {
    val color = highlightColor(hex, Color.Black).copy(alpha = 1f)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = "$name highlight" }
            .padding(4.dp)
            .background(color, CircleShape)
            .border(if (selected) 3.dp else 0.dp, if (selected) MaterialTheme.colorScheme.onSurface else color, CircleShape)
    ) {
        if (selected) Icon(Icons.Rounded.Check, contentDescription = null, tint = Color(0xFF1B1B1B))
    }
}

@Composable
private fun RowScope.Action(label: String, icon: ImageVector, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
        modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 64.dp)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible)
    }
}

@Composable
internal fun Meaning(found: LookUp, asked: String) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(Dimens.CardRadius), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when (found) {
                is LookUp.Found -> Found(found.result)
                is LookUp.NotFound -> {
                    Text("No meaning found", style = MaterialTheme.typography.titleMedium)
                    HelpText("“$asked” is not in the English dictionary. It may be a name.")
                }
                LookUp.Offline -> {
                    Text("The dictionary can't be reached", style = MaterialTheme.typography.titleMedium)
                    HelpText("New words need internet. Words you looked up before work without it.")
                }
                LookUp.NotAWord -> {
                    Text("Pick one word first", style = MaterialTheme.typography.titleMedium)
                    HelpText("Tap a word in the text above, then tap Meaning again.")
                }
            }
        }
    }
}

@Composable
private fun Found(r: DictionaryResult) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
        Text(r.word, style = MaterialTheme.typography.titleLarge)
        val how = listOf(r.partOfSpeech, r.phonetic).filter { it.isNotBlank() }.joinToString("  ")
        Text(how, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val lines = r.definition.split('\n').filter { it.isNotBlank() }
    lines.forEachIndexed { i, line ->
        Text(if (lines.size > 1) "${i + 1}. $line" else line, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Normal)
    }
    if (r.example.isNotBlank()) HelpText("“${r.example}”")
}
