package com.deathknell.vellumnovel.ui.screens.novel

import androidx.activity.compose.BackHandler
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.data.repository.DownloadRange
import com.deathknell.vellumnovel.ui.components.ConfirmDialog
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.Segments
import kotlinx.coroutines.launch

internal enum class NovelTab(val label: String) { CHAPTERS("Chapters"), ABOUT("About"), REVIEWS("Reviews") }

/** Items above the first chapter in the list: header, tabs, count, tools. */
private const val FIRST_CHAPTER_ITEM = 4

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun NovelPage(
    ui: NovelPageUi,
    on: NovelPageActions,
    listState: LazyListState,
    /** A soft tint from the cover behind the top of the page. Null for none. */
    glow: Color? = null,
    startTab: NovelTab = NovelTab.CHAPTERS
) {
    val scope = rememberCoroutineScope()
    val list = ui.chapters
    val button = remember(ui.novel, list, ui.site) { readButton(ui.novel, list, ui.site) }

    val tabs = remember(ui.site.hasReviews) { NovelTab.entries.filter { it != NovelTab.REVIEWS || ui.site.hasReviews } }
    var tab by rememberSaveable(ui.novel.id) { mutableStateOf(startTab) }
    if (tab !in tabs) tab = NovelTab.CHAPTERS

    var unreadOnly by rememberSaveable(ui.novel.id) { mutableStateOf(false) }
    var savedOnly by rememberSaveable(ui.novel.id) { mutableStateOf(false) }
    var newestFirst by rememberSaveable(ui.novel.id) { mutableStateOf(false) }
    var searching by rememberSaveable(ui.novel.id) { mutableStateOf(false) }
    var query by rememberSaveable(ui.novel.id) { mutableStateOf("") }
    var goingTo by remember { mutableStateOf(false) }
    var picked by remember(ui.novel.id) { mutableStateOf<Set<String>>(emptySet()) }
    var removing by remember { mutableStateOf(false) }
    var toolsHeight by remember { mutableIntStateOf(0) }

    val shown = remember(list, unreadOnly, savedOnly, newestFirst, query) {
        if (list == null) emptyList() else visibleChapters(list, unreadOnly, newestFirst, query, savedOnly)
    }
    val here = if (button.kind == ReadKind.CONTINUE) button.chapterIndex else -1

    /** Shows this place of the whole list just under the tools. */
    fun jumpTo(position: Int) {
        val all = list ?: return
        unreadOnly = false
        savedOnly = false
        searching = false
        query = ""
        val at = if (newestFirst) all.size - 1 - position else position
        scope.launch {
            withFrameNanos { } // the full list has to be back before it can be scrolled
            listState.scrollToItem(FIRST_CHAPTER_ITEM + at.coerceIn(0, all.size - 1), -toolsHeight)
        }
    }

    BackHandler(enabled = searching || picked.isNotEmpty()) {
        if (picked.isNotEmpty()) picked = emptySet() else {
            searching = false
            query = ""
        }
    }

    val background = MaterialTheme.colorScheme.background
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(background)
            .drawBehind {
                if (glow == null || listState.firstVisibleItemIndex > 0) return@drawBehind
                val height = 340.dp.toPx()
                val top = -listState.firstVisibleItemScrollOffset.toFloat()
                drawRect(
                    Brush.verticalGradient(listOf(glow.copy(alpha = 0.26f), Color.Transparent), startY = top, endY = top + height),
                    topLeft = Offset(0f, 0f),
                    size = Size(size.width, (top + height).coerceAtLeast(0f))
                )
            }
            .imePadding()
    ) {
        if (picked.isEmpty()) {
            val titleVisible by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 260 } }
            NovelTopBar(ui.novel.title, titleVisible, on)
        } else {
            SelectionTopBar(picked.size, onClose = { picked = emptySet() }, onAll = { picked = shown.mapTo(HashSet()) { list!!.rows[it].id } })
        }

        Box(modifier = Modifier.weight(1f)) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp + if (picked.isEmpty()) WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else 0.dp)
            ) {
                item(key = "header", contentType = "header") { NovelHeader(ui, button, on) }
                item(key = "tabs", contentType = "tabs") {
                    Segments(
                        options = tabs.map { it.label },
                        selectedIndex = tabs.indexOf(tab),
                        onSelect = { tab = tabs[it]; picked = emptySet() },
                        modifier = Modifier.padding(start = NovelSide, end = NovelSide, top = 22.dp)
                    )
                }
                when (tab) {
                    NovelTab.ABOUT -> item(key = "about", contentType = "about") { AboutSection(ui, on) }
                    NovelTab.REVIEWS -> {
                        item(key = "reviews_top", contentType = "space") { Spacer(Modifier.padding(top = 8.dp)) }
                        reviewItems(ui.reviews, ui.site.name, on)
                    }
                    NovelTab.CHAPTERS -> if (list == null || list.size == 0) {
                        item(key = "no_chapters", contentType = "empty") { NoChapters(ui) }
                    } else {
                        item(key = "count", contentType = "count") {
                            ChapterCountRow(list, shown.size, unreadOnly || savedOnly || query.isNotBlank(), newestFirst, ui.site.online, ui.stats?.lockedNote(ui.site.name)) { newestFirst = !newestFirst }
                        }
                        stickyHeader(key = "tools", contentType = "tools") {
                            ChapterTools(
                                unreadOnly = unreadOnly,
                                onUnreadOnly = { unreadOnly = !unreadOnly },
                                savedOnly = savedOnly,
                                onSavedOnly = if (savedOnly || (ui.site.online && list.savedCount in 1 until list.size)) ({ savedOnly = !savedOnly }) else null,
                                canFindPlace = here >= 0,
                                onMyPlace = { jumpTo(list.positionOf(here).coerceAtLeast(0)) },
                                onGoTo = { goingTo = true },
                                searching = searching,
                                query = query,
                                onQuery = { query = it },
                                onSearch = { searching = it; if (!it) query = "" },
                                modifier = Modifier.onSizeChanged { toolsHeight = it.height }
                            )
                        }
                        items(shown, key = { list.rows[it].id }, contentType = { "chapter" }) { position ->
                            val row = list.rows[position]
                            val toggle = { picked = if (row.id in picked) picked - row.id else picked + row.id }
                            ChapterLine(
                                row = row,
                                isHere = row.chapterIndex == here,
                                showSaved = ui.site.online,
                                outOfReach = ui.site.gone && !row.isDownloaded,
                                selecting = picked.isNotEmpty(),
                                isSelected = row.id in picked,
                                onTap = { if (picked.isNotEmpty()) toggle() else on.read(row.chapterIndex) },
                                onHold = toggle
                            )
                        }
                        if (shown.isEmpty()) {
                            item(key = "nothing", contentType = "empty") {
                                EmptyText(if (query.isNotBlank()) "No chapter with that name or number." else if (savedOnly) "No saved chapter fits." else "Every chapter is read.")
                            }
                        }
                    }
                }
            }
            if (tab == NovelTab.CHAPTERS && list != null) {
                ChapterScrollHandle(
                    listState = listState,
                    firstRow = FIRST_CHAPTER_ITEM,
                    rowCount = shown.size,
                    stickyHeight = toolsHeight,
                    labelAt = { at -> shown.getOrNull(at)?.let { p -> list.numberAt(p)?.let { "Chapter $it" } ?: list.rows[p].title.take(18) }.orEmpty() },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 68.dp, bottom = 8.dp)
                        .navigationBarsPadding()
                )
            }
        }

        if (picked.isNotEmpty() && list != null) {
            val rows = remember(picked, list) { list.rows.filter { it.id in picked } }
            val close = { picked = emptySet() }
            SelectionBar(
                oneOnly = rows.size == 1,
                canSave = ui.canSaveOffline && rows.any { !it.isDownloaded },
                canRemove = ui.canSaveOffline && rows.any { it.isDownloaded },
                onRead = { on.markRead(rows.map { it.id }, true); close() },
                onUnread = { on.markRead(rows.map { it.id }, false); close() },
                onReadUpTo = {
                    val last = rows.first().chapterIndex
                    on.markRead(list.rows.filter { it.chapterIndex <= last && !it.isRead }.map { it.id }, true)
                    close()
                },
                onSave = { on.saveOffline(DownloadRange.Only(rows.filter { !it.isDownloaded }.mapTo(HashSet()) { it.id })); close() },
                onRemove = { removing = true }
            )
        }
    }

    if (goingTo && list != null) {
        GoToChapterDialog(list, onGo = { goingTo = false; jumpTo(it) }, onDismiss = { goingTo = false })
    }
    if (removing && list != null) {
        val saved = list.rows.filter { it.id in picked && it.isDownloaded }.map { it.id }
        ConfirmDialog(
            title = "Remove the saved text?",
            text = "${chaptersText(saved.size)} will need internet again to open. Your place, read marks and notes stay.",
            confirmLabel = "Remove",
            danger = true,
            onConfirm = { removing = false; picked = emptySet(); on.removeSaved(saved) },
            onDismiss = { removing = false }
        )
    }
    LaunchedEffect(tab) {
        if (tab == NovelTab.REVIEWS && !ui.reviews.loadedOnce && !ui.reviews.loading) on.loadReviews(true)
    }
}



@Composable
private fun NovelTopBar(title: String, titleVisible: Boolean, on: NovelPageActions) {
    Row(
        modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp).heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = on.back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
        Box(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
            androidx.compose.animation.AnimatedVisibility(visible = titleVisible, enter = fadeIn(), exit = fadeOut()) {
                Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IconButton(onClick = on.openMenu) { Icon(Icons.Rounded.MoreVert, contentDescription = "Menu for this book") }
    }
}

@Composable
private fun SelectionTopBar(count: Int, onClose: () -> Unit, onAll: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp).heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, contentDescription = "Stop selecting") }
        Spacer(Modifier.width(4.dp))
        Text("${numberText(count.toLong())} selected", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        TextButton(onClick = onAll) { Text("Select all") }
    }
}

@Composable
private fun NoChapters(ui: NovelPageUi) {
    when {
        ui.chapters == null -> Waiting(null)
        ui.siteState == SiteState.Asking -> Waiting("Getting the chapters from ${ui.site.name}")
        // The header already says what is wrong and what to do.
        ui.siteState != SiteState.Quiet || ui.site.gone || ui.novel.isTrackedOnly -> EmptyText("The chapters will be listed here.")
        ui.site.online -> EmptyText("${ui.site.name} has no chapters for this novel yet.")
        else -> Notice(
            text = "This file has no chapters the app can read. Choose the book file again, or pick another copy of it.",
            modifier = Modifier.padding(horizontal = NovelSide, vertical = 18.dp)
        )
    }
}

@Composable
private fun Waiting(text: String?) {
    Column(modifier = Modifier.fillMaxWidth().padding(36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator()
        if (text != null) {
            Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 16.dp))
        }
    }
}

@Composable
private fun EmptyText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = NovelSide, vertical = 32.dp)
    )
}
