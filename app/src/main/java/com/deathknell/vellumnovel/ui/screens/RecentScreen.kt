package com.deathknell.vellumnovel.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.HistoryToggleOff
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.ui.components.ConfirmDialog
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.EmptyStatePanel
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.LocalContentLook
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.NovelCover
import com.deathknell.vellumnovel.ui.components.Segments
import com.deathknell.vellumnovel.ui.components.TabHeader
import com.deathknell.vellumnovel.ui.components.VellumSheet
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** What was read lately, by day, and the new chapters of novels from online sites. */
@Composable
fun RecentScreen(
    container: AppContainer,
    onReadChapter: (novelId: String, chapterIndex: Int) -> Unit,
    onOpenNovel: (String) -> Unit,
    onMessage: (String) -> Unit,
    onFindNovels: () -> Unit,
    onOpenLibrary: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val historyFlow = remember(container) { container.database.novelDao().observeReadingHistory(200) }
    val updatesFlow = remember(container) { container.database.chapterDao().observeRecentLibraryUpdates(1000) }
    val loadedHistory by historyFlow.collectAsStateWithLifecycle(initialValue = null)
    val loadedUpdates by updatesFlow.collectAsStateWithLifecycle(initialValue = null)
    val prefs by container.preferencesStore.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferences())
    val checking by container.libraryRepository.updateCheckRunning.collectAsStateWithLifecycle()

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var menuBook by remember { mutableStateOf<NovelEntity?>(null) }
    var askClear by remember { mutableStateOf(false) }

    val nsfwIds = LocalContentLook.current.nsfwIds
    val hidden = if (prefs.content.hideNsfwInRecent) nsfwIds else emptySet()
    val now = remember(loadedHistory, loadedUpdates) { System.currentTimeMillis() }
    val history = remember(loadedHistory, hidden) { readLately(loadedHistory.orEmpty(), hidden, now) }
    val fresh = remember(loadedUpdates, hidden) { newChapters(loadedUpdates.orEmpty(), hidden, now) }
    val freshCount = remember(fresh) { fresh.sumOf { day -> day.items.sumOf { it.chapters.size } } }
    val hiddenCount = if (tab == 0) loadedHistory.orEmpty().count { it.id in hidden } else 0
    val times = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }

    fun check() {
        container.appScope.launch {
            val count = container.libraryRepository.checkAllLibraryUpdates().sumOf { it.newChapters }
            onMessage(if (count > 0) "${chaptersText(count)} found" else "No new chapters found")
        }
    }
    fun open(book: NovelEntity) = if (canGoOn(book)) onReadChapter(book.id, book.lastReadChapterIndex) else onOpenNovel(book.id)

    Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
        TabHeader("Recent") {
            if (tab == 0) {
                if (history.isNotEmpty()) {
                    IconButton(onClick = { askClear = true }) { Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear this list") }
                }
            } else {
                if (fresh.isNotEmpty()) {
                    IconButton(onClick = {
                        scope.launch { container.database.chapterUpdateDao().clearAll() }
                        onMessage("All marked as seen")
                    }) { Icon(Icons.Rounded.DoneAll, contentDescription = "Mark all as seen") }
                }
                if (checking) {
                    Box(modifier = Modifier.size(Dimens.Touch), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    }
                } else {
                    IconButton(onClick = ::check) { Icon(Icons.Rounded.Refresh, contentDescription = "Look for new chapters") }
                }
            }
        }
        Segments(
            options = listOf("Read lately", if (freshCount > 0) "New chapters · $freshCount" else "New chapters"),
            selectedIndex = tab,
            onSelect = { tab = it },
            modifier = Modifier.padding(horizontal = Dimens.Page).padding(bottom = 8.dp)
        )

        when {
            loadedHistory == null || loadedUpdates == null || !prefs.isLoaded -> Unit
            tab == 0 && history.isEmpty() -> EmptyStatePanel(
                icon = Icons.Rounded.History,
                title = "Nothing read lately",
                subtitle = if (hiddenCount > 0) hiddenText(hiddenCount) else "Open a book and it shows up here, so you can go on with one tap.",
                action = { MainButton("Go to your library", onClick = onOpenLibrary, icon = Icons.AutoMirrored.Rounded.MenuBook) },
                modifier = Modifier.weight(1f)
            )
            tab == 1 && fresh.isEmpty() -> EmptyStatePanel(
                icon = Icons.Rounded.NewReleases,
                title = "No new chapters",
                subtitle = "When a novel you saved from an online site gets a new chapter, it shows up here.",
                action = { MainButton("Find novels online", onClick = onFindNovels) },
                modifier = Modifier.weight(1f)
            )
            else -> LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) {
                if (tab == 0) {
                    days(history, key = { it.id }) { book ->
                        RecentRow(
                            book = book,
                            line = placeLine(book),
                            quietLine = times.format(Date(book.lastReadAt)),
                            onClick = { open(book) },
                            canRead = canGoOn(book),
                            onMenu = { menuBook = book }
                        )
                    }
                    if (hiddenCount > 0) item(key = "hidden", contentType = "help") {
                        HelpText(hiddenText(hiddenCount), Modifier.padding(horizontal = Dimens.Page, vertical = 12.dp))
                    }
                } else {
                    days(fresh, key = { it.first.chapterId }) { found ->
                        RecentRow(
                            book = found.novel,
                            line = found.summary,
                            quietLine = found.startsAt,
                            onClick = { onReadChapter(found.novel.id, found.first.chapterIndex) },
                            canRead = true,
                            onMenu = { menuBook = found.novel }
                        )
                    }
                }
            }
        }
    }

    menuBook?.let { book ->
        val close = { menuBook = null }
        VellumSheet(book.title, onDismiss = close) {
            ListRow("Open the book page", icon = Icons.Rounded.Info, onClick = { close(); onOpenNovel(book.id) }, trailing = {})
            if (tab == 0) {
                ListRow(
                    "Take off this list",
                    subtitle = "Your place in the book stays",
                    icon = Icons.Rounded.HistoryToggleOff,
                    onClick = { close(); scope.launch { container.database.novelDao().clearNovelHistory(book.id) } },
                    trailing = {}
                )
            } else {
                ListRow(
                    "Mark as seen",
                    subtitle = "Takes its new chapters off this list",
                    icon = Icons.Rounded.DoneAll,
                    onClick = { close(); scope.launch { container.database.chapterUpdateDao().deleteByNovelId(book.id) } },
                    trailing = {}
                )
            }
        }
    }

    if (askClear) {
        ConfirmDialog(
            title = "Clear this list?",
            text = "Every book leaves Read lately. Your books, your place in them, bookmarks and notes stay.",
            confirmLabel = "Clear",
            onConfirm = {
                askClear = false
                scope.launch { container.database.novelDao().clearAllHistory() }
            },
            onDismiss = { askClear = false }
        )
    }
}

private fun hiddenText(count: Int) =
    "${if (count == 1) "1 NSFW book is" else "$count NSFW books are"} left out here. You can change that in More, under NSFW sorting."

@OptIn(ExperimentalFoundationApi::class)
private fun <T> LazyListScope.days(days: List<DayGroup<T>>, key: (T) -> Any, row: @Composable (T) -> Unit) {
    for (day in days) {
        stickyHeader(key = "day:${day.day}", contentType = "day") {
            Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
                Text(
                    day.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = Dimens.Page, end = Dimens.Page, top = 14.dp, bottom = 6.dp).semantics { heading() }
                )
            }
        }
        items(day.items, key = key, contentType = { "book" }) { row(it) }
    }
}

@Composable
private fun RecentRow(book: NovelEntity, line: String, quietLine: String?, canRead: Boolean, onClick: () -> Unit, onMenu: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = if (canRead) "Read" else "Open the book page", onClick = onClick)
            .padding(start = Dimens.Page, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        NovelCover(book, modifier = Modifier.width(56.dp).height(84.dp), cornerRadius = 10.dp, compactThumbnail = true)
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (quietLine != null) {
                Text(quietLine, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        if (canRead) {
            Spacer(Modifier.width(8.dp))
            // Part of the row: a tap anywhere on it opens the reader.
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = CircleShape,
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(24.dp)) }
            }
        }
        IconButton(onClick = onMenu) {
            Icon(Icons.Rounded.MoreVert, contentDescription = "Menu for ${book.title}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
