package com.deathknell.vellumnovel.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.ui.components.EmptyStatePanel
import com.deathknell.vellumnovel.ui.components.NovelCover
import com.deathknell.vellumnovel.ui.components.SourceBadge
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale

@Composable
fun UpdatesScreen(
    container: AppContainer,
    onReadChapter: (novelId: String, chapterIndex: Int) -> Unit,
    onOpenNovel: (String) -> Unit,
    onMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val updates by container.database.chapterDao().observeRecentLibraryUpdates(80).collectAsStateWithLifecycle(initialValue = emptyList())
    val history by container.database.novelDao().observeReadingHistory(80).collectAsStateWithLifecycle(initialValue = emptyList())
    val checking by container.libraryRepository.updateCheckRunning.collectAsStateWithLifecycle()
    val activeDates by container.database.readingSessionDao().observeAllActiveDates().collectAsStateWithLifecycle(initialValue = emptyList())
    val totalSec by container.database.readingSessionDao().observeTotalSeconds().collectAsStateWithLifecycle(initialValue = 0L)
    val totalWords by container.database.readingSessionDao().observeTotalWords().collectAsStateWithLifecycle(initialValue = 0L)

    var activeTab by remember { mutableIntStateOf(0) } // 0 = Updates, 1 = History
    var showClearHistoryDialog by remember { mutableStateOf(false) }
    val dateFormat = remember { SimpleDateFormat("MMM d · h:mm a", Locale.getDefault()) }

    val streakDays = remember(activeDates) {
        val set = activeDates.toSet()
        val today = LocalDate.now()
        var d = if (today.toString() in set) today else today.minusDays(1)
        var s = 0
        while (d.toString() in set) { s++; d = d.minusDays(1) }
        s
    }

    val startUpdateCheck: () -> Unit = {
        container.appScope.launch {
            val count = container.libraryRepository.checkAllLibraryUpdates().sumOf { it.newChapters }
            onMessage(if (count > 0) "Found $count new chapters!" else "Library is up to date")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(if (activeTab == 0) "Updates" else "History", style = MaterialTheme.typography.displaySmall, maxLines = 1)
                Text(
                    if (activeTab == 0) "New chapters across Scribble Hub, Royal Road & feeds" else "Pick up right where you left off",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (activeTab == 0) {
                if (checking) {
                    CircularProgressIndicator(modifier = Modifier.padding(10.dp).size(22.dp), strokeWidth = 2.dp)
                } else {
                    IconButton(onClick = startUpdateCheck) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Check updates")
                    }
                }
            } else if (history.isNotEmpty()) {
                IconButton(onClick = { showClearHistoryDialog = true }) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear history")
                }
            }
        }

        // Compact Reading Stats Strip
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Rounded.LocalFireDepartment, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    Text("$streakDays d streak", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                }
                Text("${totalSec / 60L} min read", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                val wordsLabel = if (totalWords >= 1000) "%.1fk words".format(totalWords / 1000f) else "$totalWords words"
                Text(wordsLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            }
        }

        TabRow(selectedTabIndex = activeTab, modifier = Modifier.fillMaxWidth()) {
            Tab(selected = activeTab == 0, onClick = { activeTab = 0 }, text = { Text("Updates (${updates.size})", maxLines = 1, softWrap = false) })
            Tab(selected = activeTab == 1, onClick = { activeTab = 1 }, text = { Text("History (${history.size})", maxLines = 1, softWrap = false) })
        }

        if (activeTab == 0) {
            if (updates.isEmpty()) {
                EmptyStatePanel(
                    icon = Icons.Rounded.Update,
                    title = "No recent updates yet",
                    subtitle = "Save novels from Scribble Hub, Royal Road, Inkitt, Wattpad, or RSS serials to track new chapters here.",
                    action = {
                        Button(enabled = !checking, onClick = startUpdateCheck) {
                            Text(if (checking) "Checking…" else "Check Now")
                        }
                    },
                    modifier = Modifier.navigationBarsPadding().padding(bottom = 84.dp)
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 112.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.navigationBarsPadding()
                ) {
                    items(updates, key = { it.chapterId }) { item ->
                        val stub = remember(item.novelId, item.localCoverPath, item.coverUrl, item.novelTitle, item.sourceId) {
                            NovelEntity(
                                id = item.novelId,
                                sourceId = item.sourceId,
                                externalId = item.novelId,
                                title = item.novelTitle,
                                coverUrl = item.coverUrl,
                                localCoverPath = item.localCoverPath
                            )
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onReadChapter(item.novelId, item.chapterIndex) }
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                NovelCover(
                                    novel = stub,
                                    modifier = Modifier.width(42.dp).height(60.dp).clickable { onOpenNovel(item.novelId) },
                                    cornerRadius = 8.dp,
                                    compactThumbnail = true
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            item.novelTitle,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        SourceBadge(item.sourceId)
                                    }
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        item.chapterTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = if (item.isRead) FontWeight.Normal else FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        dateFormat.format(Date(item.updatedAt)),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                                when {
                                    item.isRead -> Icon(Icons.Rounded.CheckCircle, contentDescription = "Read", tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                                    item.isDownloaded -> Icon(Icons.Rounded.DownloadDone, contentDescription = "Offline", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        } else {
            if (history.isEmpty()) {
                EmptyStatePanel(
                    icon = Icons.Rounded.History,
                    title = "No reading history yet",
                    subtitle = "Books you open in the reader will appear here for 1-tap resume.",
                    modifier = Modifier.navigationBarsPadding().padding(bottom = 84.dp)
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 112.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.navigationBarsPadding()
                ) {
                    items(history, key = { it.id }) { novel ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenNovel(novel.id) }
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                NovelCover(
                                    novel = novel,
                                    modifier = Modifier.width(44.dp).height(64.dp),
                                    cornerRadius = 8.dp,
                                    compactThumbnail = true
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(novel.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "Ch. ${novel.lastReadChapterIndex + 1} / ${novel.totalChapters.coerceAtLeast(1)} · ${dateFormat.format(Date(novel.lastReadAt))}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { onReadChapter(novel.id, novel.lastReadChapterIndex) },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Resume", tint = MaterialTheme.colorScheme.primary)
                                }
                                IconButton(
                                    onClick = {
                                        scope.launch { container.database.novelDao().clearNovelHistory(novel.id) }
                                    },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove from history", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showClearHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showClearHistoryDialog = false },
            title = { Text("Clear Reading History?") },
            text = { Text("This clears the History list timestamps. Your saved novels, bookmarks, and chapters stay in your library.") },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        container.database.novelDao().clearAllHistory()
                        showClearHistoryDialog = false
                        onMessage("History cleared")
                    }
                }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { showClearHistoryDialog = false }) { Text("Cancel") } }
        )
    }
}
