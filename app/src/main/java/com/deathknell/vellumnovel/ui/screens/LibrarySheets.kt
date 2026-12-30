package com.deathknell.vellumnovel.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.data.local.CategoryEntity
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.LibraryLayoutMode
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.Shelves
import com.deathknell.vellumnovel.data.local.shelfName
import com.deathknell.vellumnovel.data.local.wasOpened
import com.deathknell.vellumnovel.data.sources.SourceNames
import com.deathknell.vellumnovel.data.work.DeleteState
import com.deathknell.vellumnovel.ui.components.ChoiceRow
import com.deathknell.vellumnovel.ui.components.ConfirmDialog
import com.deathknell.vellumnovel.ui.screens.more.countText
import com.deathknell.vellumnovel.ui.screens.more.sizeText
import com.deathknell.vellumnovel.ui.components.ConfirmDialog
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.Pill
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.components.Segments
import com.deathknell.vellumnovel.ui.components.SwitchRow
import com.deathknell.vellumnovel.ui.components.VellumSheet
import kotlinx.coroutines.launch

@Composable
private fun ColumnScope.Scrolling(content: @Composable ColumnScope.() -> Unit) {
    Column(modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), content = content)
}

@Composable
internal fun ColumnScope.FilterSheetBody(
    choices: LibraryChoices,
    layout: LibraryLayoutMode,
    sites: List<String>,
    hasNeedsFile: Boolean,
    allOffline: Boolean,
    hideNsfw: Boolean,
    onHideNsfw: (Boolean) -> Unit,
    onChange: (LibraryChoices) -> Unit,
    onLayout: (LibraryLayoutMode) -> Unit,
    onEditShelves: () -> Unit
) = Scrolling {
    val margin = Modifier.padding(horizontal = Dimens.Page)
    SectionTitle("Sort by", margin)
    Pills(margin) {
        LibrarySort.entries.forEach { sort -> Pill(sort.label, selected = sort == choices.sort, onClick = { onChange(choices.copy(sort = sort)) }) }
    }
    SectionTitle("Show as", margin.padding(top = 12.dp))
    val layouts = listOf(LibraryLayoutMode.LIST, LibraryLayoutMode.BENTO, LibraryLayoutMode.GRID)
    Segments(
        options = listOf("List", "2 covers", "3 covers"),
        selectedIndex = layouts.indexOf(layout).let { if (it < 0) 2 else it },
        onSelect = { onLayout(layouts[it]) },
        modifier = margin
    )

    val showOffline = !allOffline || choices.offlineOnly
    val showNeedsFile = hasNeedsFile || choices.needsFile
    val showSites = sites.isNotEmpty() || choices.site.isNotEmpty()
    SectionTitle(
        "Only show",
        margin.padding(top = 12.dp),
        actionLabel = if (choices.filterCount > 0) "Clear" else null,
        onAction = { onChange(choices.withoutFilters()) }
    )
    SwitchRow("Not started", choices.notStarted, { onChange(choices.copy(notStarted = it)) }, subtitle = "Books you have not opened yet")
    if (showOffline) {
        SwitchRow("Saved offline", choices.offlineOnly, { onChange(choices.copy(offlineOnly = it)) }, subtitle = "Every chapter is on this phone")
    }
    if (showNeedsFile) {
        SwitchRow("Needs its file", choices.needsFile, { onChange(choices.copy(needsFile = it)) }, subtitle = "Came from another app without the book itself")
    }
    SwitchRow("Hide NSFW books", hideNsfw, onHideNsfw, subtitle = "They stay on your phone, out of sight")
    if (showSites) {
        HelpText("From one place", margin.padding(top = 8.dp, bottom = 10.dp))
        Pills(margin) {
            Pill("Any", selected = choices.site.isEmpty(), onClick = { onChange(choices.copy(site = "")) })
            (listOf("local") + sites).forEach { id ->
                Pill(SourceNames.of(id), selected = choices.site == id, onClick = { onChange(choices.copy(site = id)) })
            }
        }
    }
    SectionTitle("Shelves", margin.padding(top = 12.dp))
    ListRow("Edit shelves", subtitle = "Make, rename or delete your own", icon = Icons.Rounded.CollectionsBookmark, onClick = onEditShelves)
}

@Composable
private fun Pills(modifier: Modifier, content: @Composable () -> Unit) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) { content() }
}

@Composable
internal fun ColumnScope.BookMenuBody(
    book: NovelEntity,
    isNsfw: Boolean,
    onRead: () -> Unit,
    onOpen: () -> Unit,
    onMove: () -> Unit,
    onFinished: () -> Unit,
    onNotStarted: () -> Unit,
    onRate: (ContentRating) -> Unit,
    onKinds: () -> Unit,
    onSaveOffline: () -> Unit,
    onSelect: () -> Unit,
    onRemove: () -> Unit
) = Scrolling {
    if (!book.isTrackedOnly) {
        ListRow(if (book.wasOpened) "Continue reading" else "Start reading", icon = Icons.AutoMirrored.Rounded.MenuBook, onClick = onRead, trailing = {})
    }
    ListRow("Open the book page", icon = Icons.Rounded.Info, onClick = onOpen, trailing = {})
    ListRow("Move to a shelf", icon = Icons.AutoMirrored.Rounded.DriveFileMove, onClick = onMove, trailing = {})
    if (book.categoryId != Shelves.FINISHED) ListRow("Mark as finished", icon = Icons.Rounded.TaskAlt, onClick = onFinished, trailing = {})
    if (book.wasOpened || book.categoryId == Shelves.FINISHED) {
        ListRow("Mark as not started", icon = Icons.Rounded.RestartAlt, onClick = onNotStarted, trailing = {})
    }
    if (isNsfw) {
        ListRow("NSFW categories", icon = Icons.Rounded.Category, onClick = onKinds, trailing = {})
        ListRow("Take the 18+ tag off", icon = Icons.Rounded.Visibility, onClick = { onRate(ContentRating.SAFE) }, trailing = {})
    } else ListRow("Mark as 18+", icon = Icons.Rounded.VisibilityOff, onClick = { onRate(ContentRating.NSFW) }, trailing = {})
    if (canSaveOffline(book)) ListRow("Save for offline reading", icon = Icons.Rounded.Download, onClick = onSaveOffline, trailing = {})
    ListRow("Select more books", icon = Icons.Rounded.Checklist, onClick = onSelect, trailing = {})
    ListRow(
        "Remove from library",
        icon = Icons.Rounded.RemoveCircleOutline,
        iconTint = MaterialTheme.colorScheme.error,
        titleColor = MaterialTheme.colorScheme.error,
        onClick = onRemove,
        trailing = {}
    )
}

@Composable
internal fun ColumnScope.SelectionMoreBody(
    canSaveOffline: Boolean,
    anyNsfw: Boolean,
    onChangeSource: () -> Unit,
    onNotNsfw: () -> Unit,
    onNotStarted: () -> Unit,
    onSaveOffline: () -> Unit,
    onRemove: () -> Unit,
    onDeleteFiles: () -> Unit
) {
    ListRow("Change source", icon = Icons.Rounded.SwapHoriz, onClick = onChangeSource, trailing = {})
    if (anyNsfw) ListRow("Take the 18+ tag off", icon = Icons.Rounded.Visibility, onClick = onNotNsfw, trailing = {})
    ListRow("Mark as not started", icon = Icons.Rounded.RestartAlt, onClick = onNotStarted, trailing = {})
    if (canSaveOffline) ListRow("Save for offline reading", icon = Icons.Rounded.Download, onClick = onSaveOffline, trailing = {})
    ListRow(
        "Remove from library",
        icon = Icons.Rounded.RemoveCircleOutline,
        iconTint = MaterialTheme.colorScheme.error,
        titleColor = MaterialTheme.colorScheme.error,
        onClick = onRemove,
        trailing = {}
    )
    ListRow(
        "Delete books and their files",
        icon = Icons.Rounded.Delete,
        iconTint = MaterialTheme.colorScheme.error,
        titleColor = MaterialTheme.colorScheme.error,
        onClick = onDeleteFiles,
        trailing = {}
    )
}

/** Everything about deleting books with their files: what was found, the question, and how it went. */
@Composable
internal fun DeleteFilesDialog(state: DeleteState, onYes: () -> Unit, onClose: () -> Unit) {
    fun books(n: Int) = countText(n, "book", "books")
    fun files(n: Int) = countText(n, "file", "files")
    when (state) {
        DeleteState.Idle -> Unit
        DeleteState.Looking -> ConfirmDialog("Looking for the files", "Nothing is deleted yet.", null, {}, onClose)
        is DeleteState.Ask -> ConfirmDialog(
            title = "Delete ${books(state.novelIds.size)}" + (if (state.files.isEmpty()) "?" else " and ${files(state.files.size)}?"),
            text = when {
                !state.mayLook -> "The app has no access to your files, so only the books in the app would go. To delete the files too, allow it under Add books first."
                state.files.isEmpty() -> "None of their files were found on this phone, so only the books in the app go."
                else -> "The files (${sizeText(state.bytes)}) go from your phone's folders too, also from Download."
            } + " Their saved chapters, your place, bookmarks and notes go as well. This can't be undone.",
            confirmLabel = "Delete", onConfirm = onYes, onDismiss = onClose, danger = true
        )
        is DeleteState.Deleting -> ConfirmDialog("Deleting", "${state.done} of ${books(state.total)}", null, {}, {}, dismissLabel = null)
        is DeleteState.Done -> ConfirmDialog(
            "Deleted",
            books(state.books) + (if (state.files.count > 0) " and ${files(state.files.count)}" else "") + " are gone." +
                (if (state.files.failed > 0) " ${files(state.files.failed)} could not be deleted." else ""),
            null, {}, onClose, dismissLabel = "OK"
        )
        DeleteState.Failed -> ConfirmDialog("That did not work", "Not everything was deleted. Try again.", null, {}, onClose, dismissLabel = "OK")
    }
}

@Composable
internal fun MoveToShelfSheet(
    shelves: List<CategoryEntity>,
    currentShelf: Long?,
    title: String,
    onNewShelf: suspend (String) -> Long,
    onPick: (Long, String) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var naming by remember { mutableStateOf(false) }
    VellumSheet(title, onDismiss) {
        Scrolling {
            shelves.forEach { shelf -> ChoiceRow(shelf.shelfName, selected = shelf.id == currentShelf, onClick = { onPick(shelf.id, shelf.shelfName) }) }
            ListRow("New shelf", icon = Icons.Rounded.Add, onClick = { naming = true }, trailing = {})
        }
    }
    if (naming) {
        ShelfNameDialog("New shelf", "", "Make it", shelves, onDismiss = { naming = false }) { name ->
            naming = false
            scope.launch { onPick(onNewShelf(name), name) }
        }
    }
}

@Composable
internal fun EditShelvesSheet(
    shelves: List<CategoryEntity>,
    counts: Map<Long, Int>,
    onAdd: (String) -> Unit,
    onRename: (CategoryEntity, String) -> Unit,
    onDelete: (CategoryEntity) -> Unit,
    onDismiss: () -> Unit
) {
    var naming by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<CategoryEntity?>(null) }
    var deleting by remember { mutableStateOf<CategoryEntity?>(null) }
    VellumSheet("Your shelves", onDismiss) {
        EditShelvesBody(shelves, counts, onAdd = { naming = true }, onRename = { renaming = it }, onDelete = { deleting = it })
    }
    if (naming) ShelfNameDialog("New shelf", "", "Make it", shelves, onDismiss = { naming = false }) { naming = false; onAdd(it) }
    renaming?.let { shelf ->
        ShelfNameDialog("Rename shelf", shelf.name, "Save", shelves - shelf, onDismiss = { renaming = null }) { renaming = null; onRename(shelf, it) }
    }
    deleting?.let { shelf ->
        val count = counts[shelf.id] ?: 0
        ConfirmDialog(
            title = "Delete \"${shelf.name}\"?",
            text = if (count == 0) "The shelf is empty." else
                "Only the shelf goes. ${if (count == 1) "Its book stays" else "Its $count books stay"} in your library, under Reading or Want to read.",
            confirmLabel = "Delete shelf",
            onConfirm = { deleting = null; onDelete(shelf) },
            onDismiss = { deleting = null },
            danger = true
        )
    }
}

@Composable
internal fun ColumnScope.EditShelvesBody(
    shelves: List<CategoryEntity>,
    counts: Map<Long, Int>,
    onAdd: () -> Unit,
    onRename: (CategoryEntity) -> Unit,
    onDelete: (CategoryEntity) -> Unit
) = Scrolling {
    HelpText(
        "Reading, Want to read, Finished, On hold and Dropped are always there. Shelves you make yourself are listed here.",
        Modifier.padding(horizontal = Dimens.Page).padding(bottom = 8.dp)
    )
    shelves.filterNot { it.isSystem }.forEach { shelf ->
        ListRow(shelf.name, subtitle = booksText(counts[shelf.id] ?: 0), trailing = {
            Row {
                IconButton(onClick = { onRename(shelf) }) { Icon(Icons.Rounded.Edit, contentDescription = "Rename ${shelf.name}") }
                IconButton(onClick = { onDelete(shelf) }) { Icon(Icons.Rounded.Delete, contentDescription = "Delete ${shelf.name}") }
            }
        })
    }
    ListRow("New shelf", icon = Icons.Rounded.Add, onClick = onAdd, trailing = {})
}

@Composable
private fun ShelfNameDialog(title: String, start: String, confirmLabel: String, others: List<CategoryEntity>, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(start) }
    val clean = name.trim()
    val taken = others.any { it.name.equals(clean, ignoreCase = true) || it.shelfName.equals(clean, ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(30) },
                label = { Text("Name") },
                singleLine = true,
                isError = taken,
                supportingText = { if (taken) Text("You already have a shelf with that name") },
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = { TextButton(enabled = clean.isNotEmpty() && !taken, onClick = { onConfirm(clean) }) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

internal fun newShelf(name: String, shelves: List<CategoryEntity>) =
    CategoryEntity(name = name, sortOrder = (shelves.maxOfOrNull { it.sortOrder } ?: 0) + 1)
