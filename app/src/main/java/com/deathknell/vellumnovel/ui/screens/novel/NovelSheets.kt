package com.deathknell.vellumnovel.ui.screens.novel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FileDownloadOff
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.HowToReg
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Spellcheck
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.data.local.CategoryEntity
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.ui.components.ChoiceRow
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.Pill
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.Segments
import com.deathknell.vellumnovel.ui.components.SwitchRow

private val choices = listOf(ContentRating.NSFW, ContentRating.SAFE, null)

/** The names readers know. The five main shelves are stored as older versions wrote them. */
internal fun shelfTitle(shelf: CategoryEntity): String = when (shelf.id) {
    2L -> "Plan to read"
    3L -> "Finished"
    4L -> "On hold"
    else -> shelf.name
}

@Composable
internal fun ColumnScope.NovelMenu(ui: NovelPageUi, alreadyRead: Boolean, ask: (Ask) -> Unit, on: NovelPageActions) {
    val list = ui.chapters
    val hasText = (list?.savedCount ?: 0) > 0
    Column(modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
        MenuTitle("Is this book NSFW?")
        Segments(
            options = listOf("NSFW", "Not NSFW", "Let app decide"),
            selectedIndex = choices.indexOf(ContentRating.of(ui.rating?.userChoice)),
            onSelect = { on.setRating(choices[it]) },
            modifier = Modifier.padding(horizontal = Dimens.Page)
        )
        HelpText(ratingText(ui.rating), Modifier.padding(horizontal = Dimens.Page, vertical = 10.dp))

        RowDivider()
        MenuTitle("Yours")
        MenuRow("Edit title, author and cover", Icons.Rounded.Edit, "Also tags and description", on.openEdit)
        MenuRow("Notes", Icons.Rounded.EditNote, null, on.openNotes)
        SwitchRow(
            title = "Already read",
            subtitle = "Discover leaves it out",
            icon = Icons.Rounded.HowToReg,
            checked = alreadyRead,
            onCheckedChange = on.setAlreadyRead
        )
        if (list != null && list.size > 0) {
            MenuRow("Mark as finished", Icons.Rounded.Flag, null) { ask(Ask.FINISHED) }
            if (isStarted(ui.novel) || list.readCount > 0) {
                MenuRow("Mark as not started", Icons.Rounded.RestartAlt, null) { ask(Ask.NOT_STARTED) }
            }
        }

        RowDivider()
        MenuTitle("Chapters and file")
        if (ui.site.online && !ui.site.gone) MenuRow("Look for new chapters", Icons.Rounded.Refresh, null, on.refresh)
        if (hasText) MenuRow("Fix this book's text", Icons.Rounded.Spellcheck, "Odd characters, broken lines, ads", on.fixText)
        MenuRow("Move to another source", Icons.Rounded.DriveFileMove, "Your place and notes move with it", on.move)
        if (hasText) MenuRow("Save as an e-book file", Icons.Rounded.SaveAlt, "To keep, or to open in another app") {
            if (list!!.savedCount < list.size) ask(Ask.EXPORT_PART) else on.saveAsFile()
        }

        RowDivider()
        MenuTitle("Share and open")
        if (ui.novel.sourceUrl.startsWith("http")) {
            MenuRow("Open the site", Icons.Rounded.OpenInBrowser, null, on.openSite)
            MenuRow("Share a link", Icons.Rounded.Link, null, on.shareLink)
        }
        MenuRow("Share as a picture", Icons.Rounded.Image, "Cover, title and description", on.sharePicture)

        RowDivider()
        if (ui.novel.inLibrary) MenuRow("Remove from library", Icons.Rounded.BookmarkRemove, "It stays in the app with your place and notes") { ask(Ask.REMOVE) }
        MenuRow("Delete from the app", Icons.Rounded.DeleteOutline, "The book, its text and your notes", danger = true) { ask(Ask.DELETE) }
    }
}

/** Steps that need a yes first. */
internal enum class Ask { FINISHED, NOT_STARTED, REMOVE, DELETE, EXPORT_PART }

@Composable
private fun MenuTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = Dimens.Page, end = Dimens.Page, top = 16.dp, bottom = 8.dp).semantics { heading() }
    )
}

/** Does something at once, so it has no arrow. */
@Composable
private fun MenuRow(title: String, icon: ImageVector, subtitle: String? = null, onClick: () -> Unit) =
    MenuRow(title, icon, subtitle, danger = false, onClick = onClick)

@Composable
private fun MenuRow(title: String, icon: ImageVector, subtitle: String?, danger: Boolean, onClick: () -> Unit) {
    val red = MaterialTheme.colorScheme.error
    ListRow(
        title = title,
        subtitle = subtitle,
        icon = icon,
        iconTint = if (danger) red else MaterialTheme.colorScheme.onSurfaceVariant,
        titleColor = if (danger) red else MaterialTheme.colorScheme.onSurface,
        onClick = onClick,
        trailing = {}
    )
}

@Composable
internal fun ColumnScope.ShelfPicker(
    shelves: List<CategoryEntity>,
    currentId: Long,
    onPick: (CategoryEntity) -> Unit,
    onNew: (String) -> Unit,
    onRemove: () -> Unit,
    startWithNew: Boolean = false
) {
    var naming by remember { mutableStateOf(startWithNew) }
    var name by remember { mutableStateOf("") }
    Column(modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
        shelves.forEach { shelf -> ChoiceRow(shelfTitle(shelf), selected = shelf.id == currentId, onClick = { onPick(shelf) }) }
        RowDivider()
        if (naming) {
            Column(modifier = Modifier.padding(horizontal = Dimens.Page, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val done = { if (name.isNotBlank()) onNew(name) }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    label = { Text("Name of the new shelf") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { done() }),
                    modifier = Modifier.fillMaxWidth()
                )
                MainButton("Make shelf and put it there", onClick = done, enabled = name.isNotBlank(), modifier = Modifier.fillMaxWidth())
            }
        } else {
            MenuRow("New shelf", Icons.Rounded.Add) { naming = true }
        }
        MenuRow("Remove from library", Icons.Rounded.BookmarkRemove, onClick = onRemove)
    }
}

@Composable
internal fun ColumnScope.OfflineChoices(ui: NovelPageUi, on: NovelPageActions, onRemoveAll: () -> Unit) {
    val list = ui.chapters ?: return
    val d = ui.download
    if (d?.isActive == true) {
        Column(modifier = Modifier.padding(horizontal = Dimens.Page, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ProgressCard("Saving for offline", d.completed, d.total, unit = "chapter", stopLabel = "Stop", onStop = on.stopSaving)
            HelpText("You can keep reading or leave this page. What is saved stays when you stop.")
        }
        return
    }
    val from = remember(ui.novel, list) { readButton(ui.novel, list, ui.site).chapterIndex }
    val next = remember(list, from) { chaptersToSave(list, from, unreadOnly = false, limit = 50) }
    val unread = remember(list) { chaptersToSave(list, 0, unreadOnly = true) }
    val left = list.size - list.savedCount
    HelpText(
        "Saved chapters open without internet. " + when (list.savedCount) {
            0 -> "None are saved yet."
            list.size -> "All ${numberText(list.size.toLong())} are saved."
            else -> "${numberText(list.savedCount.toLong())} of ${numberText(list.size.toLong())} are saved."
        },
        Modifier.padding(horizontal = Dimens.Page).padding(bottom = 8.dp)
    )
    if (next.isNotEmpty() && next.size < left) {
        MenuRow(if (next.size == 50) "Next 50 chapters" else "Next ${chaptersText(next.size)}", Icons.Rounded.Download, "From where you are") {
            on.saveOffline(next.map { it.id })
        }
    }
    if (unread.isNotEmpty() && unread.size < left) {
        MenuRow("Everything not read yet", Icons.Rounded.Download, chaptersText(unread.size)) { on.saveOffline(unread.map { it.id }) }
    }
    if (left > 0) {
        MenuRow(if (list.savedCount == 0) "The whole book" else "The rest of the book", Icons.Rounded.DownloadForOffline, "${chaptersText(left)}, about ${minutesToSave(left)}") {
            on.saveOffline(null)
        }
    }
    if (list.savedCount > 0) {
        RowDivider()
        MenuRow("Remove the saved chapters", Icons.Rounded.FileDownloadOff, "Frees space. Your place stays", onClick = onRemoveAll)
    }
}

/** The app waits between chapters so the site isn't flooded. */
private fun minutesToSave(chapters: Int): String {
    val minutes = (chapters * 1.2f / 60f).toInt().coerceAtLeast(1)
    return if (minutes == 1) "a minute" else "$minutes minutes"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.AllTags(tags: List<String>, onTag: (String) -> Unit) {
    Column(modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = Dimens.Page), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        HelpText("Tap one to find more like it.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            tags.forEach { tag -> Pill(tag, selected = false, onClick = { onTag(tag) }) }
        }
    }
}
