package com.deathknell.vellumnovel.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewQuilt
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.ViewComfy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.CategoryEntity
import com.deathknell.vellumnovel.data.local.LibraryLayoutMode
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.ui.components.EmptyStatePanel
import com.deathknell.vellumnovel.ui.components.NovelCover
import com.deathknell.vellumnovel.ui.components.SourceBadge
import com.deathknell.vellumnovel.ui.components.SourceBrowserDialog
import com.deathknell.vellumnovel.ui.components.pressScale
import com.deathknell.vellumnovel.ui.theme.rememberCoverAuraColor
import kotlinx.coroutines.launch
import java.io.File

private enum class LibrarySort(val label: String) {
    RECENT("Recently Read"),
    UNREAD("Most Unread"),
    TITLE("Title A–Z"),
    CHAPTERS("Most Chapters"),
    ADDED("Date Added")
}

@Composable
fun LibraryScreen(
    container: AppContainer,
    onOpenNovel: (String) -> Unit,
    onResumeReading: (String, Int) -> Unit,
    onGoDiscover: () -> Unit,
    onOpenImportHub: () -> Unit,
    onMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val libraryNovels by container.database.novelDao().observeLibrary().collectAsStateWithLifecycle(initialValue = emptyList())
    val lastReadNovel by container.database.novelDao().observeLastReadNovel().collectAsStateWithLifecycle(initialValue = null)
    val categories by container.database.categoryDao().observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val prefs by container.preferencesStore.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferences())
    val importState by container.bulkImportCoordinator.state.collectAsStateWithLifecycle()
    val downloads by container.libraryRepository.downloads.collectAsStateWithLifecycle()

    var selectedShelfKey by remember { mutableStateOf(container.sessionState.selectedShelfKey) }
    var searchQuery by remember { mutableStateOf(container.sessionState.librarySearchQuery) }
    var sortIndex by remember { mutableIntStateOf(container.sessionState.librarySortIndex) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var showNewCategoryDialog by remember { mutableStateOf(false) }
    var showMoveCategoryDialog by remember { mutableStateOf(false) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var editingCategory by remember { mutableStateOf<CategoryEntity?>(null) }
    var browserTarget by remember { mutableStateOf<Pair<String, String>?>(null) }

    val sortMode = LibrarySort.entries.getOrElse(sortIndex) { LibrarySort.RECENT }
    val multiSelectActive = selectedIds.isNotEmpty()

    BackHandler(enabled = multiSelectActive || searchQuery.isNotBlank()) {
        if (multiSelectActive) selectedIds = emptySet()
        else {
            searchQuery = ""
            container.sessionState.librarySearchQuery = ""
        }
    }

    val categoryCounts = remember(libraryNovels) {
        libraryNovels.groupingBy { it.categoryId }.eachCount()
    }
    val downloadedCount = remember(libraryNovels) {
        libraryNovels.count { it.downloadedChapters > 0 }
    }
    val trackedNeedsEpubCount = remember(libraryNovels) {
        libraryNovels.count { it.isTrackedOnly }
    }

    val filteredNovels = remember(libraryNovels, selectedShelfKey, searchQuery, sortMode) {
        val q = searchQuery.trim().lowercase()
        val base = libraryNovels.filter { novel ->
            val shelfOk = when {
                selectedShelfKey == "ALL" -> true
                selectedShelfKey == "DOWNLOADS" -> novel.downloadedChapters > 0
                selectedShelfKey == "NEEDS_EPUB" -> novel.isTrackedOnly
                selectedShelfKey.startsWith("CAT:") -> novel.categoryId == selectedShelfKey.removePrefix("CAT:").toLongOrNull()
                else -> true
            }
            val qOk = q.isEmpty() ||
                novel.title.lowercase().contains(q) ||
                novel.author.lowercase().contains(q) ||
                novel.tagsCsv.lowercase().contains(q)
            shelfOk && qOk
        }
        when (sortMode) {
            LibrarySort.RECENT -> base.sortedByDescending { maxOf(it.lastReadAt, it.updatedAt) }
            LibrarySort.UNREAD -> base.sortedByDescending { it.unreadChapters }
            LibrarySort.TITLE -> base.sortedBy { it.title.lowercase() }
            LibrarySort.CHAPTERS -> base.sortedByDescending { it.totalChapters }
            LibrarySort.ADDED -> base.sortedByDescending { it.addedAt }
        }
    }

    val listBottomPadding = 98.dp

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .imePadding()
    ) {
        if (multiSelectActive) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { selectedIds = emptySet() }, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear selection", modifier = Modifier.size(20.dp))
                    }
                    Text(
                        text = "${selectedIds.size}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                        maxLines = 1
                    )
                    IconButton(onClick = {
                        selectedIds = if (selectedIds.size == filteredNovels.size) emptySet()
                        else filteredNovels.map { it.id }.toSet()
                    }, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Rounded.SelectAll, contentDescription = "Select all", modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = {
                        val ids = selectedIds.toList()
                        val onlineIds = libraryNovels.filter { it.id in ids && it.sourceId !in setOf("local", "tracked") }.map { it.id }
                        selectedIds = emptySet()
                        onlineIds.forEach { id -> container.libraryRepository.startDownload(container.appScope, id, prefs.autoFixConfig) }
                        onMessage(if (onlineIds.isNotEmpty()) "Queued ${onlineIds.size} downloads" else "No online novels selected")
                    }, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Rounded.Download, contentDescription = "Batch download", modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = {
                        val ids = selectedIds.toList()
                        selectedIds = emptySet()
                        scope.launch {
                            val now = System.currentTimeMillis()
                            for (id in ids) {
                                val n = container.database.novelDao().getById(id) ?: continue
                                if (n.totalChapters > 0) {
                                    container.database.chapterDao().markReadUpTo(id, n.totalChapters - 1)
                                    container.database.novelDao().updateReadProgress(id, n.totalChapters - 1, 0, now)
                                }
                            }
                            onMessage("Marked ${ids.size} as read")
                        }
                    }, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Rounded.DoneAll, contentDescription = "Mark all read", modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = { showMoveCategoryDialog = true }, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.DriveFileMove, contentDescription = "Move shelf", modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = {
                        val ids = selectedIds.toList()
                        selectedIds = emptySet()
                        container.appScope.launch {
                            var fixes = 0
                            for (id in ids) fixes += container.libraryRepository.autoFixNovel(id, prefs.autoFixConfig).second
                            onMessage("Auto-Fixed ${ids.size} ${if (ids.size == 1) "book" else "books"} ($fixes fixes)")
                        }
                    }, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Rounded.AutoFixHigh, contentDescription = "Auto-fix selected", modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = { showDeleteConfirmDialog = true }, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Remove selected", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                    }
                }
            }
        } else {
            // Sleek QuickNovel-style pill search bar with embedded + Migrate/Import, Sort, and Layout toggle
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = CircleShape,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .height(50.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(start = 14.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "Search ${libraryNovels.size} ${if (libraryNovels.size == 1) "book" else "books"}…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = {
                                searchQuery = it
                                container.sessionState.librarySearchQuery = it
                            },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                searchQuery = ""
                                container.sessionState.librarySearchQuery = ""
                            },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear", modifier = Modifier.size(18.dp))
                        }
                    }
                    IconButton(onClick = onOpenImportHub, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Rounded.Add, contentDescription = "Import or Migrate QuickNovel", tint = MaterialTheme.colorScheme.primary)
                    }
                    Box {
                        IconButton(onClick = { sortMenuExpanded = true }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "Sort", modifier = Modifier.size(20.dp))
                        }
                        DropdownMenu(expanded = sortMenuExpanded, onDismissRequest = { sortMenuExpanded = false }) {
                            LibrarySort.entries.forEachIndexed { idx, mode ->
                                DropdownMenuItem(
                                    text = { Text(mode.label, fontWeight = if (idx == sortIndex) FontWeight.Bold else FontWeight.Normal) },
                                    onClick = {
                                        sortIndex = idx
                                        container.sessionState.librarySortIndex = idx
                                        sortMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = {
                            val next = when (prefs.libraryLayout) {
                                LibraryLayoutMode.LIST -> LibraryLayoutMode.BENTO
                                LibraryLayoutMode.BENTO -> LibraryLayoutMode.GRID
                                LibraryLayoutMode.GRID -> LibraryLayoutMode.COMPACT
                                LibraryLayoutMode.COMPACT -> LibraryLayoutMode.LIST
                            }
                            scope.launch { container.preferencesStore.updateLibraryLayout(next) }
                        },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = when (prefs.libraryLayout) {
                                LibraryLayoutMode.LIST -> Icons.Rounded.ViewAgenda
                                LibraryLayoutMode.BENTO -> Icons.AutoMirrored.Rounded.ViewQuilt
                                LibraryLayoutMode.GRID -> Icons.Rounded.GridView
                                LibraryLayoutMode.COMPACT -> Icons.Rounded.ViewComfy
                            },
                            contentDescription = "Switch layout (${prefs.libraryLayout.displayName})",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        // Live Bulk Import / QuickNovel Migration Progress Banner
        AnimatedVisibility(visible = importState.isActive || importState.summaryMessage != null) {
            Surface(
                color = if (importState.failedCount > 0 && !importState.isActive) MaterialTheme.colorScheme.errorContainer
                else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (importState.isActive) {
                                "${importState.currentFileName} (${importState.processedFiles}/${importState.totalFiles.coerceAtLeast(1)})"
                            } else importState.summaryMessage.orEmpty(),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (importState.isActive) {
                            TextButton(onClick = { container.bulkImportCoordinator.cancelImport() }) { Text("Cancel") }
                        } else {
                            IconButton(onClick = { container.bulkImportCoordinator.dismissBanner() }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Rounded.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                    if (importState.isActive) {
                        Spacer(Modifier.height(6.dp))
                        val frac = if (importState.totalFiles > 0) importState.processedFiles.toFloat() / importState.totalFiles else 0f
                        if (frac > 0f) LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth().clip(CircleShape))
                        else LinearProgressIndicator(modifier = Modifier.fillMaxWidth().clip(CircleShape))
                    }
                }
            }
        }

        // Active / Failed Download Queue Banner
        val activeOrErrorDl = downloads.values.firstOrNull { it.isActive || it.error != null }
        AnimatedVisibility(visible = activeOrErrorDl != null) {
            activeOrErrorDl?.let { dl ->
                Surface(
                    color = if (dl.error != null) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val activeCount = downloads.values.count { it.isActive }
                            Text(
                                text = when {
                                    dl.error != null -> dl.error
                                    activeCount > 1 -> "${dl.label} (+${activeCount - 1} more)"
                                    else -> dl.label
                                },
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (dl.isActive) {
                                TextButton(onClick = { container.libraryRepository.cancelDownload(dl.novelId) }) { Text("Cancel") }
                            } else {
                                if (dl.browserCheckUrl != null) {
                                    TextButton(onClick = {
                                        browserTarget = dl.browserCheckUrl to (dl.browserCheckSource ?: "Web")
                                    }) { Text("Verify") }
                                } else {
                                    TextButton(onClick = {
                                        container.libraryRepository.startDownload(container.appScope, dl.novelId, prefs.autoFixConfig)
                                    }) { Text("Retry") }
                                }
                                IconButton(onClick = { container.libraryRepository.dismissDownloadBanner(dl.novelId) }, modifier = Modifier.size(26.dp)) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                        if (dl.isActive && dl.total > 0) {
                            LinearProgressIndicator(
                                progress = { (dl.completed.toFloat() / dl.total).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().clip(CircleShape)
                            )
                        }
                    }
                }
            }
        }

        // QuickNovel-aligned Shelf Chips: All, Downloads, Reading, Plan to Read, On Hold, Completed, Dropped, Needs EPUB, + Custom
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                FilterChip(
                    selected = selectedShelfKey == "ALL",
                    onClick = { selectedShelfKey = "ALL"; container.sessionState.selectedShelfKey = "ALL" },
                    label = { Text("All (${libraryNovels.size})", maxLines = 1) },
                    shape = CircleShape
                )
            }
            item {
                FilterChip(
                    selected = selectedShelfKey == "DOWNLOADS",
                    onClick = { selectedShelfKey = "DOWNLOADS"; container.sessionState.selectedShelfKey = "DOWNLOADS" },
                    label = { Text("Downloads ($downloadedCount)", maxLines = 1) },
                    shape = CircleShape
                )
            }
            if (trackedNeedsEpubCount > 0) {
                item {
                    FilterChip(
                        selected = selectedShelfKey == "NEEDS_EPUB",
                        onClick = { selectedShelfKey = "NEEDS_EPUB"; container.sessionState.selectedShelfKey = "NEEDS_EPUB" },
                        label = { Text("Needs EPUB ($trackedNeedsEpubCount)", maxLines = 1) },
                        shape = CircleShape
                    )
                }
            }
            items(categories, key = { it.id }) { cat ->
                val count = categoryCounts[cat.id] ?: 0
                val key = "CAT:${cat.id}"
                Box(
                    modifier = Modifier.combinedClickable(
                        onClick = { selectedShelfKey = key; container.sessionState.selectedShelfKey = key },
                        onLongClick = { if (!cat.isSystem) editingCategory = cat }
                    )
                ) {
                    FilterChip(
                        selected = selectedShelfKey == key,
                        onClick = { selectedShelfKey = key; container.sessionState.selectedShelfKey = key },
                        label = { Text("${cat.name} ($count)", maxLines = 1) },
                        shape = CircleShape
                    )
                }
            }
            item {
                FilterChip(
                    selected = false,
                    onClick = { showNewCategoryDialog = true },
                    label = { Text("Shelf", maxLines = 1) },
                    leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    shape = CircleShape
                )
            }
        }

        if (filteredNovels.isEmpty()) {
            val isFiltering = searchQuery.isNotBlank() || selectedShelfKey != "ALL"
            EmptyStatePanel(
                icon = Icons.AutoMirrored.Rounded.MenuBook,
                title = if (isFiltering) "No matching books" else "Your shelf is waiting",
                subtitle = if (isFiltering) {
                    "Try clearing your search or switching back to All."
                } else {
                    "Auto-scan Download/Epub/ (250+ EPUBs), migrate QuickNovel backups, or explore Scribble Hub & Royal Road."
                },
                action = {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (isFiltering) {
                            Button(onClick = {
                                searchQuery = ""
                                selectedShelfKey = "ALL"
                                container.sessionState.librarySearchQuery = ""
                                container.sessionState.selectedShelfKey = "ALL"
                            }) { Text("Clear Filters") }
                        } else {
                            Button(onClick = onOpenImportHub) { Text("Auto-Scan / Import") }
                            TextButton(onClick = onGoDiscover) { Text("Discover") }
                        }
                    }
                },
                modifier = Modifier.navigationBarsPadding().padding(bottom = 84.dp)
            )
        } else if (prefs.libraryLayout == LibraryLayoutMode.LIST) {
            // QuickNovel-upgraded crisp List view (user's preferred layout from screenshot!)
            LazyColumn(
                contentPadding = PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = 6.dp,
                    bottom = listBottomPadding + 28.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f).navigationBarsPadding()
            ) {
                if (lastReadNovel != null && selectedShelfKey == "ALL" && searchQuery.isBlank()) {
                    item(key = "hero") {
                        ContinueReadingHero(
                            novel = lastReadNovel!!,
                            coverAura = prefs.coverAuraEnabled,
                            onResume = { onResumeReading(lastReadNovel!!.id, lastReadNovel!!.lastReadChapterIndex) },
                            onOpenDetail = { onOpenNovel(lastReadNovel!!.id) }
                        )
                    }
                }
                items(filteredNovels, key = { it.id }, contentType = { "list_row" }) { novel ->
                    QuickNovelListRow(
                        novel = novel,
                        selected = novel.id in selectedIds,
                        onClick = {
                            if (multiSelectActive) {
                                selectedIds = if (novel.id in selectedIds) selectedIds - novel.id else selectedIds + novel.id
                            } else {
                                onOpenNovel(novel.id)
                            }
                        },
                        onLongClick = { selectedIds = selectedIds + novel.id },
                        onQuickAction = {
                            if (novel.sourceId == "local" || novel.downloadedChapters > 0) {
                                onResumeReading(novel.id, novel.lastReadChapterIndex)
                            } else if (novel.isTrackedOnly) {
                                onOpenNovel(novel.id)
                            } else {
                                container.libraryRepository.startDownload(container.appScope, novel.id, prefs.autoFixConfig)
                                onMessage("Queued ${novel.title}…")
                            }
                        }
                    )
                }
            }
        } else {
            val cols = when (prefs.libraryLayout) {
                LibraryLayoutMode.BENTO -> 2
                LibraryLayoutMode.GRID -> 3
                LibraryLayoutMode.COMPACT -> 4
                else -> 3
            }
            val spacing = when (cols) {
                2 -> 10.dp
                3 -> 8.dp
                else -> 5.dp
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(cols),
                contentPadding = PaddingValues(
                    start = if (cols == 4) 8.dp else 12.dp,
                    end = if (cols == 4) 8.dp else 12.dp,
                    top = 6.dp,
                    bottom = listBottomPadding + 28.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(spacing),
                verticalArrangement = Arrangement.spacedBy(spacing + 4.dp),
                modifier = Modifier.weight(1f).navigationBarsPadding()
            ) {
                if (lastReadNovel != null && selectedShelfKey == "ALL" && searchQuery.isBlank()) {
                    item(span = { GridItemSpan(cols) }, key = "hero") {
                        ContinueReadingHero(
                            novel = lastReadNovel!!,
                            coverAura = prefs.coverAuraEnabled,
                            onResume = { onResumeReading(lastReadNovel!!.id, lastReadNovel!!.lastReadChapterIndex) },
                            onOpenDetail = { onOpenNovel(lastReadNovel!!.id) }
                        )
                    }
                }
                items(filteredNovels, key = { it.id }, contentType = { "grid_card" }) { novel ->
                    LibraryGridCard(
                        novel = novel,
                        cols = cols,
                        selected = novel.id in selectedIds,
                        onClick = {
                            if (multiSelectActive) {
                                selectedIds = if (novel.id in selectedIds) selectedIds - novel.id else selectedIds + novel.id
                            } else {
                                onOpenNovel(novel.id)
                            }
                        },
                        onLongClick = { selectedIds = selectedIds + novel.id }
                    )
                }
            }
        }
    }

    if (browserTarget != null) {
        val (url, name) = browserTarget!!
        val retryNovelId = downloads.values.firstOrNull { it.browserCheckUrl == url }?.novelId
        SourceBrowserDialog(
            url = url,
            sourceName = name,
            onRetry = {
                browserTarget = null
                if (retryNovelId != null) {
                    container.libraryRepository.startDownload(container.appScope, retryNovelId, prefs.autoFixConfig)
                }
            },
            onDismiss = { browserTarget = null }
        )
    }

    if (showNewCategoryDialog) {
        var newName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewCategoryDialog = false },
            title = { Text("New Shelf") },
            text = { OutlinedTextField(value = newName, onValueChange = { newName = it }, label = { Text("Shelf name") }, singleLine = true) },
            confirmButton = {
                Button(onClick = {
                    val t = newName.trim()
                    if (t.isNotEmpty()) {
                        scope.launch { container.database.categoryDao().insert(CategoryEntity(name = t, sortOrder = categories.size + 1)) }
                        showNewCategoryDialog = false
                    }
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showNewCategoryDialog = false }) { Text("Cancel") } }
        )
    }

    editingCategory?.let { cat ->
        var editedName by remember(cat.id) { mutableStateOf(cat.name) }
        AlertDialog(
            onDismissRequest = { editingCategory = null },
            title = { Text("Manage Shelf") },
            text = { OutlinedTextField(value = editedName, onValueChange = { editedName = it }, label = { Text("Shelf name") }, singleLine = true) },
            confirmButton = {
                Button(onClick = {
                    val t = editedName.trim()
                    if (t.isNotEmpty()) {
                        scope.launch { container.database.categoryDao().update(cat.copy(name = t)) }
                        editingCategory = null
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = {
                    scope.launch {
                        container.database.novelDao().reassignCategory(cat.id, 1L)
                        container.database.categoryDao().delete(cat)
                        if (selectedShelfKey == "CAT:${cat.id}") selectedShelfKey = "ALL"
                    }
                    editingCategory = null
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            }
        )
    }

    if (showMoveCategoryDialog) {
        AlertDialog(
            onDismissRequest = { showMoveCategoryDialog = false },
            title = { Text("Move ${selectedIds.size} ${if (selectedIds.size == 1) "book" else "books"} to…") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    categories.forEach { cat ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                                val ids = selectedIds.toList()
                                selectedIds = emptySet()
                                showMoveCategoryDialog = false
                                scope.launch {
                                    container.database.novelDao().moveNovelsToCategory(ids, cat.id)
                                    onMessage("Moved ${ids.size} to ${cat.name}")
                                }
                            }
                        ) {
                            Text(cat.name, modifier = Modifier.padding(14.dp), style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showMoveCategoryDialog = false }) { Text("Close") } }
        )
    }

    if (showDeleteConfirmDialog) {
        val count = selectedIds.size
        AlertDialog(
            onDismissRequest = { showDeleteConfirmDialog = false },
            title = { Text("Remove $count ${if (count == 1) "book" else "books"}?") },
            text = { Text("These books will be removed from your library shelf.") },
            confirmButton = {
                Button(onClick = {
                    val ids = selectedIds.toList()
                    selectedIds = emptySet()
                    showDeleteConfirmDialog = false
                    scope.launch {
                        container.database.novelDao().removeFromLibrary(ids)
                        onMessage("Removed $count from library")
                    }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirmDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun ContinueReadingHero(
    novel: NovelEntity,
    coverAura: Boolean,
    onResume: () -> Unit,
    onOpenDetail: () -> Unit
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val coverModel = remember(novel.localCoverPath, novel.coverUrl) {
        when {
            !novel.localCoverPath.isNullOrBlank() -> File(novel.localCoverPath)
            !novel.coverUrl.isNullOrBlank() -> novel.coverUrl
            else -> null
        }
    }
    val auraColor = rememberCoverAuraColor(
        coverModel = coverModel,
        isDark = isDark,
        enabled = coverAura,
        fallback = MaterialTheme.colorScheme.primary
    )
    val interaction = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(interaction, 0.98f)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .drawBehind {
                if (coverAura) {
                    drawRect(
                        Brush.radialGradient(
                            colors = listOf(auraColor.copy(alpha = if (isDark) 0.34f else 0.18f), Color.Transparent),
                            center = androidx.compose.ui.geometry.Offset(size.width * 0.16f, size.height * 0.5f),
                            radius = size.width * 0.72f
                        )
                    )
                }
            }
            .border(1.dp, auraColor.copy(alpha = 0.28f), RoundedCornerShape(20.dp))
            .clickable(interactionSource = interaction, indication = null) { onOpenDetail() }
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            NovelCover(novel = novel, modifier = Modifier.width(66.dp).height(98.dp), cornerRadius = 11.dp, compactThumbnail = true)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "CONTINUE READING",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    novel.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    novel.author,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { novel.progressFraction },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (novel.totalChapters > 0) "Ch. ${novel.lastReadChapterIndex + 1}/${novel.totalChapters} · ${(novel.progressFraction * 100).toInt()}%" else "Ready",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = CircleShape,
                        modifier = Modifier.height(38.dp).clip(CircleShape).clickable { onResume() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(2.dp))
                            Text("Read", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimary)
                        }
                    }
                }
            }
        }
    }
}

/** QuickNovel-inspired crisp list row calibrated for 360dp HD+ displays and 400-2,400+ chapter novels. */
@Composable
private fun QuickNovelListRow(
    novel: NovelEntity,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onQuickAction: () -> Unit
) {
    val bg = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f) else MaterialTheme.colorScheme.surfaceContainer
    Surface(
        color = bg,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 0.5.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Row(
            modifier = Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NovelCover(
                novel = novel,
                modifier = Modifier.width(58.dp).height(84.dp),
                cornerRadius = 10.dp,
                compactThumbnail = true
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = novel.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(3.dp))
                val chapterText = when {
                    novel.isTrackedOnly -> "Needs EPUB · Ch. ${novel.lastReadChapterIndex + 1}/${novel.totalChapters.coerceAtLeast(1)}"
                    novel.downloadedChapters > 0 && novel.downloadedChapters < novel.totalChapters ->
                        "${novel.downloadedChapters}/${novel.totalChapters} Chapters"
                    novel.totalChapters > 0 -> "${novel.totalChapters} Chapters"
                    else -> novel.author
                }
                Text(
                    text = chapterText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (novel.isTrackedOnly) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                SourceBadge(novel.sourceId)
            }
            Spacer(Modifier.width(6.dp))
            // Unread pill badge like QuickNovel (+1452)
            if (novel.unreadChapters > 0 && novel.totalChapters > 0) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = CircleShape
                ) {
                    Text(
                        text = if (novel.unreadChapters > 9999) "+9999" else "+${novel.unreadChapters}",
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Spacer(Modifier.width(2.dp))
            }
            IconButton(onClick = onQuickAction, modifier = Modifier.size(44.dp)) {
                Icon(
                    imageVector = when {
                        novel.downloadedChapters > 0 || novel.sourceId == "local" -> Icons.Rounded.DownloadDone
                        novel.isTrackedOnly -> Icons.Rounded.FolderOpen
                        else -> Icons.Rounded.Download
                    },
                    contentDescription = if (novel.downloadedChapters > 0) "Open" else "Download",
                    tint = if (novel.downloadedChapters > 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun LibraryGridCard(
    novel: NovelEntity,
    cols: Int,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val bgTint = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else Color.Transparent
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bgTint)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(3.dp) // Constant padding prevents layout jump on selection!
    ) {
        Box {
            NovelCover(
                novel = novel,
                modifier = Modifier.fillMaxWidth().aspectRatio(0.67f),
                cornerRadius = if (cols == 4) 8.dp else 12.dp,
                showBadges = cols <= 3,
                compactThumbnail = cols >= 4
            )
            if (selected) {
                Surface(
                    color = if (isDark) Color.Black.copy(alpha = 0.72f) else Color.White.copy(alpha = 0.90f),
                    shape = CircleShape,
                    modifier = Modifier.align(Alignment.TopStart).padding(5.dp)
                ) {
                    Icon(
                        Icons.Rounded.CheckCircle,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = novel.title,
            style = when (cols) {
                2 -> MaterialTheme.typography.titleSmall
                3 -> MaterialTheme.typography.labelLarge
                else -> MaterialTheme.typography.labelSmall
            },
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onBackground
        )
        if (cols <= 2) {
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SourceBadge(novel.sourceId)
                if (novel.lastReadAt > 0L && novel.totalChapters > 0) {
                    Text(
                        "${(novel.progressFraction * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
