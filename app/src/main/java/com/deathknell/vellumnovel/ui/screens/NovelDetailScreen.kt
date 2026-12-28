package com.deathknell.vellumnovel.ui.screens

import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.engine.PosterShareGenerator
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.CustomFeedEntity
import com.deathknell.vellumnovel.data.sources.RssSerialSource
import com.deathknell.vellumnovel.ui.components.NovelCover
import com.deathknell.vellumnovel.ui.components.SourceBadge
import com.deathknell.vellumnovel.ui.theme.rememberCoverAuraColor
import kotlinx.coroutines.launch
import java.io.File

private enum class ChapterFilter(val label: String) { ALL("All"), UNREAD("Unread"), OFFLINE("Offline") }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NovelDetailScreen(
    container: AppContainer,
    novelId: String,
    onBack: () -> Unit,
    onReadChapter: (Int) -> Unit,
    onLinkLocalEpub: () -> Unit,
    onSearchOpenSources: (String) -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val novel by container.database.novelDao().observeById(novelId).collectAsStateWithLifecycle(initialValue = null)
    val chapters by container.database.chapterDao().observeChapters(novelId).collectAsStateWithLifecycle(initialValue = emptyList())
    val categories by container.database.categoryDao().observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val downloads by container.libraryRepository.downloads.collectAsStateWithLifecycle()
    val prefs by container.preferencesStore.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferences())
    val audioState by container.audioStreamController.state.collectAsStateWithLifecycle()

    var syncing by remember { mutableStateOf(false) }
    var expandSynopsis by remember { mutableStateOf(false) }
    var reverseChapters by remember { mutableStateOf(false) }
    var chapterFilter by remember { mutableStateOf(ChapterFilter.ALL) }
    var chapterSearch by remember { mutableStateOf("") }
    var showJumpDialog by remember { mutableStateOf(false) }
    var showNotesDialog by remember { mutableStateOf(false) }
    var showCategoryDialog by remember { mutableStateOf(false) }
    var showAttachRssDialog by remember { mutableStateOf(false) }
    var autoFixing by remember { mutableStateOf(false) }

    val downloadProgress = downloads[novelId]

    // Fixed: key on novel?.sourceId so sync runs once novel arrives from Room (skip local & tracked!)
    LaunchedEffect(novelId, novel?.sourceId) {
        val src = novel?.sourceId ?: return@LaunchedEffect
        if (src !in setOf("local", "tracked") && chapters.isEmpty()) {
            syncing = true
            container.libraryRepository.syncNovelDetails(novelId)
            syncing = false
        }
    }

    val currentNovel = novel
    if (currentNovel == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .statusBarsPadding()
                .padding(16.dp)
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        return
    }

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val coverModel = remember(currentNovel.localCoverPath, currentNovel.coverUrl) {
        when {
            !currentNovel.localCoverPath.isNullOrBlank() -> File(currentNovel.localCoverPath)
            !currentNovel.coverUrl.isNullOrBlank() -> currentNovel.coverUrl
            else -> null
        }
    }
    val auraColor = rememberCoverAuraColor(coverModel, isDark, prefs.coverAuraEnabled, MaterialTheme.colorScheme.primary)

    val displayChapters = remember(chapters, reverseChapters, chapterFilter, chapterSearch) {
        val q = chapterSearch.trim().lowercase()
        val filtered = chapters.filter { ch ->
            val fOk = when (chapterFilter) {
                ChapterFilter.ALL -> true
                ChapterFilter.UNREAD -> !ch.isRead
                ChapterFilter.OFFLINE -> ch.isDownloaded
            }
            val qOk = q.isEmpty() || ch.title.lowercase().contains(q) || "${ch.chapterIndex + 1}" == q
            fOk && qOk
        }
        if (reverseChapters) filtered.reversed() else filtered
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .imePadding(),
        contentPadding = PaddingValues(bottom = 84.dp)
    ) {
        // Real Palette-extracted Cover Aura Hero Header (zero-blur Mali-G57 friendly!)
        item {
            val bgBase = MaterialTheme.colorScheme.background
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        if (prefs.coverAuraEnabled) {
                            drawRect(
                                Brush.verticalGradient(
                                    colors = listOf(auraColor.copy(alpha = if (isDark) 0.42f else 0.24f), bgBase)
                                )
                            )
                        }
                    }
                    .statusBarsPadding()
                    .padding(bottom = 16.dp)
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }
                        Row {
                            if (currentNovel.sourceId !in setOf("local", "tracked")) {
                                IconButton(onClick = {
                                    scope.launch {
                                        syncing = true
                                        val res = container.libraryRepository.syncNovelDetails(novelId)
                                        syncing = false
                                        onMessage(if (res.isSuccess) "Synced latest chapters" else "Sync failed: ${res.exceptionOrNull()?.message}")
                                    }
                                }) { Icon(Icons.Rounded.Refresh, contentDescription = "Sync chapters") }
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    runCatching {
                                        val uri = PosterShareGenerator.generatePosterUri(context, currentNovel)
                                        context.startActivity(Intent.createChooser(PosterShareGenerator.buildShareIntent(uri, currentNovel.title), "Share Novel Poster"))
                                    }.onFailure { onMessage("Poster share failed: ${it.message}") }
                                }
                            }) { Icon(Icons.Rounded.Share, contentDescription = "Share poster card") }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        NovelCover(novel = currentNovel, modifier = Modifier.width(112.dp).height(166.dp), cornerRadius = 14.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                SourceBadge(currentNovel.sourceId)
                                Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = RoundedCornerShape(6.dp)) {
                                    Text(
                                        currentNovel.status,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(currentNovel.title, style = MaterialTheme.typography.headlineSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(4.dp))
                            Text(currentNovel.author, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "${chapters.size.coerceAtLeast(currentNovel.totalChapters)} chapters · ${chapters.count { it.isDownloaded }} offline" +
                                    if (currentNovel.rating > 0f) " · ★${"%.1f".format(currentNovel.rating)}" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (currentNovel.autoFixApplied) {
                                Spacer(Modifier.height(4.dp))
                                Text("Auto-Fix Ready", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                            }
                        }
                    }
                }
            }
        }

        // Tracked QuickNovel Migration Action Card (1-tap Link EPUB / Open Sources / Attach RSS!)
        if (currentNovel.isTrackedOnly) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "Migrated from QuickNovel",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            "Progress preserved (Ch. ${currentNovel.lastReadChapterIndex + 1}/${currentNovel.totalChapters.coerceAtLeast(1)}). Link your EPUB or attach a legitimate source to keep reading:",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onLinkLocalEpub, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Link Local EPUB / TXT File")
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(onClick = { onSearchOpenSources(currentNovel.title) }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Open Sources", maxLines = 1)
                                }
                                OutlinedButton(onClick = { showAttachRssDialog = true }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Rounded.RssFeed, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Attach RSS", maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Primary Read & Library Buttons
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        when {
                            currentNovel.isTrackedOnly -> onLinkLocalEpub()
                            currentNovel.sourceId == "librivox" && chapters.firstOrNull()?.audioUrl != null -> {
                                val ch = chapters.getOrNull(currentNovel.lastReadChapterIndex) ?: chapters.first()
                                ch.audioUrl?.let { url -> container.audioStreamController.play(url, ch.title, ch.chapterIndex) }
                            }
                            else -> onReadChapter(currentNovel.lastReadChapterIndex.coerceAtLeast(0))
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(
                        when {
                            currentNovel.isTrackedOnly -> Icons.Rounded.FolderOpen
                            currentNovel.sourceId == "librivox" -> Icons.Rounded.Headphones
                            else -> Icons.Rounded.PlayArrow
                        },
                        contentDescription = null
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when {
                            currentNovel.isTrackedOnly -> "Link EPUB"
                            currentNovel.sourceId == "librivox" -> "Listen"
                            currentNovel.lastReadAt > 0 -> "Continue Ch.${currentNovel.lastReadChapterIndex + 1}"
                            else -> "Start Reading"
                        },
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = {
                        if (currentNovel.inLibrary) showCategoryDialog = true
                        else scope.launch {
                            container.database.novelDao().setLibraryState(novelId, true, 1L, System.currentTimeMillis())
                            onMessage("Added to your Library")
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(
                        if (currentNovel.inLibrary) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd,
                        contentDescription = null,
                        tint = if (currentNovel.inLibrary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (currentNovel.inLibrary) "Saved" else "Save")
                }
            }
        }

        // Secondary Action Bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                DetailActionChip(Icons.Rounded.Download, "Offline") {
                    if (currentNovel.isTrackedOnly) onLinkLocalEpub()
                    else container.appScope.launch {
                        val res = container.libraryRepository.downloadNovelOffline(novelId, prefs.autoFixConfig)
                        res.onSuccess { count -> onMessage("Saved $count chapters offline!") }
                            .onFailure { onMessage("Download error: ${it.message}") }
                    }
                }
                DetailActionChip(Icons.Rounded.FileDownload, "EPUB 3") {
                    scope.launch {
                        val res = container.libraryRepository.exportNovelToEpubFile(novelId)
                        res.onSuccess { file ->
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "application/epub+zip"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(share, "Export ${currentNovel.title}.epub"))
                        }.onFailure { onMessage(it.message ?: "Export failed") }
                    }
                }
                DetailActionChip(Icons.Rounded.AutoFixHigh, if (autoFixing) "Fixing…" else "Auto-Fix") {
                    if (!autoFixing) {
                        autoFixing = true
                        container.appScope.launch {
                            val (chs, fixes) = container.libraryRepository.autoFixNovel(novelId, prefs.autoFixConfig)
                            autoFixing = false
                            onMessage("Repaired $chs chapters ($fixes fixes)")
                        }
                    }
                }
                DetailActionChip(Icons.Rounded.EditNote, "Notes") { showNotesDialog = true }
            }
        }

        // Dismissible Download Progress Banner
        if (downloadProgress != null && (downloadProgress.isActive || downloadProgress.error != null)) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                downloadProgress.error ?: downloadProgress.label,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.weight(1f),
                                maxLines = 2
                            )
                            if (!downloadProgress.isActive) {
                                IconButton(
                                    onClick = { container.libraryRepository.dismissDownloadBanner(novelId) },
                                    modifier = Modifier.size(28.dp)
                                ) { Icon(Icons.Rounded.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp)) }
                            }
                        }
                        if (downloadProgress.isActive) {
                            Spacer(Modifier.height(6.dp))
                            val frac = if (downloadProgress.total > 0) downloadProgress.completed.toFloat() / downloadProgress.total else 0f
                            if (frac > 0f) LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth().clip(CircleShape))
                            else LinearProgressIndicator(modifier = Modifier.fillMaxWidth().clip(CircleShape))
                        }
                    }
                }
            }
        }

        // Interactive LibriVox Audio Stream Player Bar
        val belongsToThisNovel = audioState.currentUrl.isNotBlank() && chapters.any { it.audioUrl == audioState.currentUrl }
        if (currentNovel.sourceId == "librivox" && belongsToThisNovel) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Headphones, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                audioState.currentTitle.ifBlank { "Audiobook Player" },
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            AssistChip(
                                onClick = {
                                    val next = when {
                                        audioState.playbackSpeed < 1.2f -> 1.25f
                                        audioState.playbackSpeed < 1.45f -> 1.5f
                                        audioState.playbackSpeed < 1.9f -> 2.0f
                                        else -> 1.0f
                                    }
                                    container.audioStreamController.setSpeed(next)
                                },
                                label = { Text("${"%.2g".format(audioState.playbackSpeed)}x") }
                            )
                            IconButton(onClick = { container.audioStreamController.togglePlayPause() }) {
                                Icon(if (audioState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = "Play/Pause")
                            }
                            IconButton(onClick = { container.audioStreamController.stop() }) {
                                Icon(Icons.Rounded.Stop, contentDescription = "Stop")
                            }
                        }
                        audioState.error?.let {
                            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                        }
                        if (audioState.isBuffering) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        } else if (audioState.durationMs > 0) {
                            Slider(
                                value = audioState.positionMs.toFloat().coerceIn(0f, audioState.durationMs.toFloat()),
                                onValueChange = { container.audioStreamController.seekTo(it.toInt()) },
                                valueRange = 0f..audioState.durationMs.toFloat()
                            )
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(formatMs(audioState.positionMs), style = MaterialTheme.typography.labelSmall)
                                Text(formatMs(audioState.durationMs), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }

        // Synopsis & Tags
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .animateContentSize()
                    .clickable { expandSynopsis = !expandSynopsis }
            ) {
                Text("Synopsis", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = currentNovel.synopsis.ifBlank { "Tap sync or Auto-Fix to fetch description and metadata." },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (expandSynopsis) Int.MAX_VALUE else 4,
                    overflow = TextOverflow.Ellipsis
                )
                if (currentNovel.synopsis.length > 180) {
                    Text(
                        if (expandSynopsis) "Show less" else "Read more",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                if (currentNovel.tags.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        currentNovel.tags.forEach { tag ->
                            Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = RoundedCornerShape(8.dp)) {
                                Text(tag, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                            }
                        }
                    }
                }
            }
        }

        // Personal Notes card
        if (currentNovel.userNotes.isNotBlank()) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clickable { showNotesDialog = true }
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Your Notes", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(4.dp))
                        Text(currentNovel.userNotes, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        // Chapters Header + Search / Filter / Jump-to-# for 400-2,400+ chapter books!
        item {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Chapters (${displayChapters.size})", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    if (syncing) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    if (chapters.size >= 20) {
                        TextButton(onClick = { showJumpDialog = true }) { Text("Jump #") }
                    }
                    IconButton(onClick = { reverseChapters = !reverseChapters }) {
                        Icon(Icons.Rounded.SwapVert, contentDescription = "Reverse order")
                    }
                }
                if (chapters.size >= 12) {
                    OutlinedTextField(
                        value = chapterSearch,
                        onValueChange = { chapterSearch = it },
                        placeholder = { Text("Filter chapter title or number…") },
                        singleLine = true,
                        shape = CircleShape,
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        trailingIcon = {
                            if (chapterSearch.isNotEmpty()) IconButton(onClick = { chapterSearch = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear", modifier = Modifier.size(18.dp))
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChapterFilter.entries.forEach { f ->
                            FilterChip(selected = chapterFilter == f, onClick = { chapterFilter = f }, label = { Text(f.label) }, shape = CircleShape)
                        }
                    }
                }
            }
        }

        items(displayChapters, key = { it.id }) { chapter ->
            ChapterListRow(
                chapter = chapter,
                isAudio = currentNovel.sourceId == "librivox" && !chapter.audioUrl.isNullOrBlank(),
                isPlayingNow = audioState.currentUrl == chapter.audioUrl && audioState.isPlaying,
                onClick = {
                    if (currentNovel.sourceId == "librivox" && !chapter.audioUrl.isNullOrBlank()) {
                        container.audioStreamController.play(chapter.audioUrl, chapter.title, chapter.chapterIndex) {
                            val next = chapters.getOrNull(chapter.chapterIndex + 1)
                            next?.audioUrl?.let { nextUrl -> container.audioStreamController.play(nextUrl, next.title, next.chapterIndex) }
                        }
                    } else {
                        onReadChapter(chapter.chapterIndex)
                    }
                },
                onLongClick = {
                    scope.launch {
                        container.database.chapterDao().markReadUpTo(novelId, chapter.chapterIndex)
                        onMessage("Marked Ch. 1–${chapter.chapterIndex + 1} as read")
                    }
                }
            )
        }
    }

    if (showJumpDialog) {
        var num by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            title = { Text("Jump to Chapter (1–${chapters.size})") },
            text = {
                OutlinedTextField(
                    value = num,
                    onValueChange = { num = it.filter(Char::isDigit) },
                    label = { Text("Chapter number") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    val idx = (num.toIntOrNull() ?: 1).coerceIn(1, chapters.size.coerceAtLeast(1)) - 1
                    showJumpDialog = false
                    onReadChapter(idx)
                }) { Text("Open") }
            },
            dismissButton = { TextButton(onClick = { showJumpDialog = false }) { Text("Cancel") } }
        )
    }

    if (showAttachRssDialog) {
        val suggested = remember(currentNovel.sourceUrl) {
            if (currentNovel.sourceUrl.contains("royalroad.com/fiction/")) RssSerialSource.normalizeFeedUrl(currentNovel.sourceUrl) else ""
        }
        AddCustomFeedDialog(
            initialUrl = suggested,
            initialType = "RSS",
            onDismiss = { showAttachRssDialog = false },
            onSave = { name, url, type, user, pass ->
                val normalized = if (type == "RSS") RssSerialSource.normalizeFeedUrl(url) else url.trim()
                scope.launch {
                    container.database.customFeedDao().insert(
                        CustomFeedEntity(name = name.ifBlank { currentNovel.title }, url = normalized, feedType = type, username = user, password = pass)
                    )
                    container.database.novelDao().upsert(
                        currentNovel.copy(sourceId = if (type == "RSS") "rss_serial" else "opds", sourceUrl = normalized)
                    )
                    showAttachRssDialog = false
                    syncing = true
                    container.libraryRepository.syncNovelDetails(novelId)
                    syncing = false
                    onMessage("Attached $type feed and synced!")
                }
            }
        )
    }

    if (showNotesDialog) {
        var noteText by remember(currentNovel.userNotes) { mutableStateOf(currentNovel.userNotes) }
        AlertDialog(
            onDismissRequest = { showNotesDialog = false },
            title = { Text("Novel Notes") },
            text = {
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    placeholder = { Text("Arc summaries, characters, reminders…") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        container.database.novelDao().updateNotes(novelId, noteText.trim())
                        showNotesDialog = false
                        onMessage("Notes saved")
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showNotesDialog = false }) { Text("Cancel") } }
        )
    }

    if (showCategoryDialog) {
        AlertDialog(
            onDismissRequest = { showCategoryDialog = false },
            title = { Text("Shelf & Library") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    categories.forEach { cat ->
                        Surface(
                            color = if (cat.id == currentNovel.categoryId) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                                scope.launch {
                                    container.database.novelDao().setLibraryState(novelId, true, cat.id, currentNovel.addedAt)
                                    showCategoryDialog = false
                                    onMessage("Moved to ${cat.name}")
                                }
                            }
                        ) { Text(cat.name, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.titleSmall) }
                    }
                    TextButton(onClick = {
                        scope.launch {
                            container.database.novelDao().removeFromLibrary(listOf(novelId))
                            showCategoryDialog = false
                            onMessage("Removed from Library")
                        }
                    }) { Text("Remove from Library", color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { TextButton(onClick = { showCategoryDialog = false }) { Text("Done") } }
        )
    }
}

@Composable
private fun DetailActionChip(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = CircleShape, modifier = Modifier.size(46.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun ChapterListRow(
    chapter: ChapterEntity,
    isAudio: Boolean,
    isPlayingNow: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = chapter.title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (chapter.isRead) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onBackground,
                fontWeight = if (isPlayingNow) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val metaParts = buildList {
                if (isAudio && chapter.audioDurationSec > 0) add(formatMs(chapter.audioDurationSec * 1000))
                if (chapter.wordCount > 0) add("${chapter.wordCount} words")
                if (chapter.autoFixCount > 0) add("${chapter.autoFixCount} auto-fixed")
            }
            if (metaParts.isNotEmpty()) {
                Text(metaParts.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (isAudio) {
            Icon(
                if (isPlayingNow) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = "Stream",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (chapter.isRead) Icon(Icons.Rounded.CheckCircle, contentDescription = "Read", tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(16.dp))
                if (chapter.isDownloaded) Icon(Icons.Rounded.DownloadDone, contentDescription = "Offline", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            }
        }
    }
}

private fun formatMs(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}
