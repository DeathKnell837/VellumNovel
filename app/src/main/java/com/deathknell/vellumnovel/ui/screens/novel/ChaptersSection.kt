package com.deathknell.vellumnovel.ui.screens.novel

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.FileDownloadOff
import androidx.compose.material.icons.rounded.MarkEmailRead
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.data.local.ChapterRow
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.IconPill
import com.deathknell.vellumnovel.ui.components.Pill
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** What this list holds, and which way round it is. */
@Composable
internal fun ChapterCountRow(list: ChapterList, shown: Int, narrowed: Boolean, newestFirst: Boolean, showSaved: Boolean, lockedNote: String?, onFlip: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(start = NovelSide, end = 12.dp, top = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = when {
                    narrowed -> "${numberText(shown.toLong())} of ${chaptersText(list.size)}"
                    list.readCount == 0 -> chaptersText(list.size)
                    else -> "${chaptersText(list.size)}, ${numberText(list.readCount.toLong())} read"
                },
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onFlip) {
                Icon(Icons.Rounded.SwapVert, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (newestFirst) "Newest first" else "Oldest first", maxLines = 1)
            }
        }
        if (showSaved && list.savedCount > 0) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 4.dp)) {
                Icon(Icons.Rounded.DownloadDone, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (list.savedCount == list.size) "All of them open without internet" else "${numberText(list.savedCount.toLong())} open without internet",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (lockedNote != null) HelpText(lockedNote, Modifier.padding(end = 8.dp, bottom = 8.dp))
    }
}

/** Stays at the top while the list scrolls. */
@Composable
internal fun ChapterTools(
    unreadOnly: Boolean,
    onUnreadOnly: () -> Unit,
    savedOnly: Boolean,
    /** Null when a list of saved chapters would show nothing new. */
    onSavedOnly: (() -> Unit)?,
    canFindPlace: Boolean,
    onMyPlace: () -> Unit,
    onGoTo: () -> Unit,
    searching: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    onSearch: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).heightIn(min = 60.dp), contentAlignment = Alignment.CenterStart) {
        if (searching) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            OutlinedTextField(
                value = query,
                onValueChange = onQuery,
                placeholder = { Text("Chapter name or number") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = { IconButton(onClick = { onSearch(false) }) { Icon(Icons.Rounded.Close, contentDescription = "Close search") } },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth().padding(horizontal = NovelSide, vertical = 4.dp).focusRequester(focus)
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(start = NovelSide, end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Pill("Unread", selected = unreadOnly, onClick = onUnreadOnly)
                    if (onSavedOnly != null) IconPill(Icons.Rounded.DownloadDone, "Saved chapters only", selected = savedOnly, onClick = onSavedOnly)
                    Pill("Go to", selected = false, onClick = onGoTo)
                    if (canFindPlace) IconPill(Icons.Rounded.MyLocation, "My place", selected = false, onClick = onMyPlace)
                }
                IconButton(onClick = { onSearch(true) }, modifier = Modifier.padding(end = 8.dp).size(Dimens.Touch)) {
                    Icon(Icons.Rounded.Search, contentDescription = "Search chapters")
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChapterLine(
    row: ChapterRow,
    isHere: Boolean,
    showSaved: Boolean,
    /** The site is gone and this chapter was never saved. */
    outOfReach: Boolean,
    selecting: Boolean,
    isSelected: Boolean,
    onTap: () -> Unit,
    onHold: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isSelected) colors.secondaryContainer else if (isHere) colors.surfaceContainerHigh else colors.background)
            .combinedClickable(onClick = onTap, onLongClick = onHold, onLongClickLabel = "Select")
            .semantics {
                stateDescription = if (row.isRead) "Read" else "Not read"
                if (selecting) selected = isSelected
            }
            .heightIn(min = 60.dp)
            .padding(start = NovelSide, end = 40.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selecting) {
            Icon(
                if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (isSelected) colors.primary else colors.onSurfaceVariant,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.width(14.dp))
        } else {
            // A dot means still to read, as in a mailbox.
            Box(Modifier.width(20.dp)) {
                if (!row.isRead) Box(Modifier.size(8.dp).clip(CircleShape).background(if (outOfReach) colors.outline else colors.primary))
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = row.title.ifBlank { "Chapter ${row.chapterIndex + 1}" },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isHere) FontWeight.SemiBold else FontWeight.Normal,
                color = if (row.isRead || outOfReach) colors.onSurfaceVariant.copy(alpha = 0.75f) else colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (isHere) Text("You are here", style = MaterialTheme.typography.labelMedium, color = colors.primary)
            else if (outOfReach) Text("Not saved on this phone", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        }
        if (showSaved && row.isDownloaded) {
            Spacer(Modifier.width(10.dp))
            Icon(Icons.Rounded.DownloadDone, contentDescription = "Opens without internet", tint = colors.primary, modifier = Modifier.size(20.dp))
        }
    }
}

/** A handle at the right edge. Dragging it goes through thousands of chapters in one move. */
@Composable
internal fun ChapterScrollHandle(
    listState: LazyListState,
    firstRow: Int,
    rowCount: Int,
    stickyHeight: Int,
    labelAt: (Int) -> String,
    modifier: Modifier = Modifier
) {
    if (rowCount < 30) return
    val inList by remember(firstRow) { derivedStateOf { listState.firstVisibleItemIndex >= firstRow - 1 } }
    if (!inList) return
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var dragged by remember { mutableStateOf<Float?>(null) }
    val label by rememberUpdatedState(labelAt)

    BoxWithConstraints(modifier = modifier.fillMaxHeight().width(200.dp)) {
        val handle = 52.dp
        val travel = with(density) { (maxHeight - handle).toPx() }.coerceAtLeast(1f)
        val place by remember(firstRow, rowCount) {
            derivedStateOf {
                val visible = listState.layoutInfo.visibleItemsInfo.size
                val at = (listState.firstVisibleItemIndex - firstRow).coerceAtLeast(0)
                (at.toFloat() / (rowCount - visible).coerceAtLeast(1)).coerceIn(0f, 1f)
            }
        }
        val position = { dragged ?: place }
        Box(
            contentAlignment = Alignment.CenterEnd,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset { IntOffset(0, (position() * travel).roundToInt()) }
                .size(width = 36.dp, height = handle)
                .semantics { contentDescription = "Drag to move through the chapters" }
                .pointerInput(firstRow, rowCount, travel, stickyHeight) {
                    detectVerticalDragGestures(
                        onDragStart = { dragged = place },
                        onDragEnd = { dragged = null },
                        onDragCancel = { dragged = null }
                    ) { change, amount ->
                        change.consume()
                        val now = ((dragged ?: place) + amount / travel).coerceIn(0f, 1f)
                        dragged = now
                        scope.launch { listState.scrollToItem(firstRow + (now * (rowCount - 1)).roundToInt(), -stickyHeight) }
                    }
                }
        ) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp),
                modifier = Modifier.size(width = 26.dp, height = 48.dp)
            ) {
                Icon(Icons.Rounded.UnfoldMore, contentDescription = null, modifier = Modifier.padding(3.dp))
            }
        }
        val at = dragged
        if (at != null) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(-44.dp.roundToPx(), (position() * travel).roundToInt() + 4.dp.roundToPx()) }
            ) {
                Text(
                    label((at * (rowCount - 1)).roundToInt()),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                )
            }
        }
    }
}

@Composable
internal fun GoToChapterDialog(list: ChapterList, onGo: (Int) -> Unit, onDismiss: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    val go = { typed.toIntOrNull()?.let { onGo(list.positionOfNumber(it)) } ?: Unit }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Go to chapter", style = MaterialTheme.typography.headlineSmall) },
        text = {
            OutlinedTextField(
                value = typed,
                onValueChange = { typed = it.filter(Char::isDigit).take(5) },
                label = { Text("Number, up to ${numberText(list.lastNumber.toLong())}") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { go() }),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = { TextButton(onClick = go, enabled = typed.isNotEmpty()) { Text("Show it") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** What can be done with the chapters that were picked. */
@Composable
internal fun SelectionBar(
    oneOnly: Boolean,
    canSave: Boolean,
    canRemove: Boolean,
    onRead: () -> Unit,
    onUnread: () -> Unit,
    onReadUpTo: () -> Unit,
    onSave: () -> Unit,
    onRemove: () -> Unit
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.navigationBarsPadding().padding(horizontal = 6.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            BarAction("Read", Icons.Rounded.Visibility, onRead, Modifier.weight(1f))
            BarAction("Not read", Icons.Rounded.VisibilityOff, onUnread, Modifier.weight(1f))
            if (oneOnly) BarAction("Read up to here", Icons.Rounded.MarkEmailRead, onReadUpTo, Modifier.weight(1.2f))
            if (canSave) BarAction("Save", Icons.Rounded.Download, onSave, Modifier.weight(1f))
            if (canRemove) BarAction("Remove copy", Icons.Rounded.FileDownloadOff, onRemove, Modifier.weight(1f))
        }
    }
}

@Composable
private fun BarAction(label: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).heightIn(min = 64.dp).padding(horizontal = 2.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
    }
}
