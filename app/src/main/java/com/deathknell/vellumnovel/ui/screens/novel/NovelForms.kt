package com.deathknell.vellumnovel.ui.screens.novel

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.data.edits.BookDetails
import com.deathknell.vellumnovel.data.edits.ShownTags
import com.deathknell.vellumnovel.data.edits.details
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.ConfirmDialog
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.NovelCover
import com.deathknell.vellumnovel.ui.components.SecondButton

/** Tags the app keeps for itself stay, though the reader never sees them. */
internal fun tagsAfterEdit(novel: NovelEntity, typed: String): String {
    val shown = ShownTags.of(novel.tags).toSet()
    val kept = novel.tags.filter { it !in shown }
    val wanted = typed.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
    return if (wanted == ShownTags.of(novel.tags)) novel.tagsCsv else (wanted + kept).joinToString(",")
}

@Composable
internal fun EditDetailsPage(novel: NovelEntity, pickedCover: String?, wasEdited: Boolean, onClose: () -> Unit, on: NovelPageActions) {
    var title by rememberSaveable(novel.id) { mutableStateOf(novel.title) }
    var author by rememberSaveable(novel.id) { mutableStateOf(novel.author.takeIf { authorText(it) == it.trim() }.orEmpty()) }
    var synopsis by rememberSaveable(novel.id) { mutableStateOf(novel.synopsis) }
    var tags by rememberSaveable(novel.id) { mutableStateOf(ShownTags.of(novel.tags).joinToString(", ")) }
    var asking by rememberSaveable { mutableStateOf(false) }
    val wanted = BookDetails(
        title = title.trim().ifEmpty { novel.title },
        author = author.trim().ifEmpty { novel.author },
        synopsis = if (synopsis.trim() == novel.synopsis.trim()) novel.synopsis else synopsis.trim(),
        tagsCsv = tagsAfterEdit(novel, tags),
        coverPath = pickedCover ?: novel.localCoverPath
    )
    val changed = wanted != novel.details()
    var leaving by rememberSaveable { mutableStateOf(false) }
    val close = { if (changed) leaving = true else onClose() }
    BackHandler(onBack = close)

    BackPage(title = "Edit this book", onBack = close, actions = {
        TextButton(onClick = { on.saveDetails(wanted) }, enabled = changed) { Text("Save") }
    }) {
        item(key = "cover") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                NovelCover(novel.copy(title = wanted.title, localCoverPath = wanted.coverPath), modifier = Modifier.width(96.dp).height(144.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondButton("Choose a cover", on.pickCover, icon = Icons.Rounded.Image, modifier = Modifier.fillMaxWidth())
                    HelpText("Any picture on your phone. Tall ones fit best.")
                }
            }
        }
        item(key = "title") { Field("Title", title, singleLine = false) { title = it.replace('\n', ' ') } }
        item(key = "author") { Field("Author", author) { author = it } }
        item(key = "tags") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Field("Tags", tags, singleLine = false) { tags = it }
                HelpText("Put a comma between them.")
            }
        }
        item(key = "synopsis") { Field("Description", synopsis, singleLine = false, minLines = 5) { synopsis = it } }
        item(key = "save") {
            Column(modifier = Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                HelpText("Your changes stay when the book is refreshed.")
                MainButton("Save", { on.saveDetails(wanted) }, Modifier.fillMaxWidth(), enabled = changed)
                if (wasEdited) SecondButton("Go back to the original details", { asking = true }, Modifier.fillMaxWidth())
            }
        }
    }
    if (asking) {
        ConfirmDialog(
            title = "Go back to the original details?",
            text = "The title, author, cover, tags and description you changed are replaced by the ones the book came with. Your place, bookmarks and notes stay.",
            confirmLabel = "Go back",
            onConfirm = { asking = false; on.resetDetails() },
            onDismiss = { asking = false }
        )
    }
    if (leaving) {
        ConfirmDialog(
            title = "Leave without saving?",
            text = "What you changed on this page is lost.",
            confirmLabel = "Leave",
            onConfirm = { leaving = false; onClose() },
            onDismiss = { leaving = false }
        )
    }
}

@Composable
private fun Field(label: String, value: String, singleLine: Boolean = true, minLines: Int = 1, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = singleLine,
        minLines = minLines,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
internal fun NotesPage(novel: NovelEntity, onClose: () -> Unit, on: NovelPageActions) {
    var text by rememberSaveable(novel.id) { mutableStateOf(novel.userNotes) }
    // Leaving saves, so nothing written here gets lost.
    val done = { if (text.trim() != novel.userNotes.trim()) on.saveNotes(text.trim()); onClose() }
    BackHandler(onBack = done)
    BackPage(title = "Notes", onBack = done, actions = { TextButton(onClick = done) { Text("Done") } }) {
        item(key = "help") { HelpText("Only you see these. They are saved when you leave this page.") }
        item(key = "text") { Field("Your notes on this book", text, singleLine = false, minLines = 10) { text = it } }
    }
}
