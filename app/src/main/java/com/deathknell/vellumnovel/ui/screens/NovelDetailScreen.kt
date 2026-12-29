package com.deathknell.vellumnovel.ui.screens

import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.engine.PosterShareGenerator
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.network.BrowserCheckRequiredException
import com.deathknell.vellumnovel.data.sources.NovelReview
import com.deathknell.vellumnovel.ui.components.MigrateSourceSheet
import com.deathknell.vellumnovel.ui.components.NovelCover
import com.deathknell.vellumnovel.ui.components.SourceBadge
import com.deathknell.vellumnovel.ui.components.SourceBrowserDialog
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
    onSearchTag: (sourceId: String, tag: String) -> Unit,
    onOpenSimilarNovel: (String) -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val novel by container.database.novelDao().observeById(novelId).collectAsStateWithLifecycle(initialValue = null)
    val chapters by container.database.chapterDao().observeChapters(novelId).collectAsStateWithLifecycle(initialValue = emptyList())
    val categories by container.database.categoryDao().observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val downloads by container.libraryRepository.downloads.collectAsStateWithLifecycle()
    val richStatsMap by container.libraryRepository.richStats.collectAsStateWithLifecycle()
    val prefs by container.preferencesStore.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferences())

    var syncing by remember { mutableStateOf(false) }
    var expandSynopsis by remember { mutableStateOf(false) }
    var activeTab by remember { mutableIntStateOf(0) } // 0=Chapters, 1=Reviews, 2=Similar
    var reverseChapters by remember { mutableStateOf(false) }
    var chapterFilter by remember { mutableStateOf(ChapterFilter.ALL) }
    var chapterSearch by remember { mutableStateOf("") }
    var showJumpDialog by remember { mutableStateOf(false) }
    var showNotesDialog by remember { mutableStateOf(false) }
    var showCategoryDialog by remember { mutableStateOf(false) }
    var showMigrateSheet by remember { mutableStateOf(false) }
    var autoFixing by remember { mutableStateOf(false) }

    // Reviews state
    var reviews by remember { mutableStateOf<List<NovelReview>>(emptyList()) }
    var reviewsPage by remember { mutableIntStateOf(1) }
    var loadingReviews by remember { mutableStateOf(false) }
    var reviewsError by remember { mutableStateOf<String?>(null) }
    var reviewsLoadedOnce by remember { mutableStateOf(false) }
    var revealedSpoilers by remember { mutableStateOf(setOf<String>()) }

    // Browser verification dialog
    var browserTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showBrowserDialog by remember { mutableStateOf(false) }

    val downloadProgress = downloads[novelId]
    val richStats = richStatsMap[novelId]

    // Auto-sync remote metadata, stats, tags & chapters once novel arrives
    LaunchedEffect(novelId, novel?.sourceId) {
        val src = novel?.sourceId ?: return@LaunchedEffect
        if (src !in setOf("local", "tracked") && (chapters.isEmpty() || richStats == null)) {
            syncing = true
            container.libraryRepository.syncNovelDetails(novelId)
            syncing = false
        }
    }

    fun loadMoreReviews(reset: Boolean = false) {
        val current = novel ?: return
        val source = container.sourceRegistry.byId(current.sourceId) ?: return
        if (!source.meta.supportsReviews || loadingReviews) return
        val targetPage = if (reset) 1 else reviewsPage
        loadingReviews = true
        reviewsError = null
        scope.launch {
            try {
                val items = source.loadReviews(current, targetPage)
                reviews = (if (reset) items else reviews + items).distinctBy { it.id }
                reviewsPage = targetPage + 1
                reviewsLoadedOnce = true
            } catch (bce: BrowserCheckRequiredException) {
                browserTarget = bce.targetUrl to bce.sourceName
                reviewsError = bce.message
            } catch (e: Exception) {
                reviewsError = e.message ?: "Could not load reviews"
            } finally {
                loadingReviews = false
            }
        }
    }

    LaunchedEffect(activeTab, novel?.sourceId) {
        if (activeTab == 1 && !reviewsLoadedOnce && novel != null) {
            loadMoreReviews(reset = true)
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

    val sourceObj = remember(currentNovel.sourceId) { container.sourceRegistry.byId(currentNovel.sourceId) }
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
            .imePadding()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(bottom = 84.dp)
    ) {
        // Cover Aura Hero Header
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
                    .padding(bottom = 12.dp)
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
                                        val err = res.exceptionOrNull()
                                        if (err is BrowserCheckRequiredException) {
                                            browserTarget = err.targetUrl to err.sourceName
                                            showBrowserDialog = true
                                        } else {
                                            onMessage(if (res.isSuccess) "Synced details & chapters" else "Sync failed: ${err?.message}")
                                        }
                                    }
                                }) { Icon(Icons.Rounded.Refresh, contentDescription = "Sync chapters") }
                            }
                            if (currentNovel.sourceUrl.startsWith("http")) {
                                IconButton(onClick = {
                                    browserTarget = currentNovel.sourceUrl to (sourceObj?.meta?.displayName ?: "Web")
                                    showBrowserDialog = true
                                }) { Icon(Icons.Rounded.OpenInBrowser, contentDescription = "Open web page") }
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
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        NovelCover(novel = currentNovel, modifier = Modifier.width(104.dp).height(156.dp), cornerRadius = 14.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                SourceBadge(currentNovel.sourceId)
                                Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = RoundedCornerShape(6.dp)) {
                                    Text(
                                        currentNovel.status,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                text = currentNovel.title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = currentNovel.author,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (currentNovel.rating > 0f) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Icon(Icons.Rounded.Star, contentDescription = null, tint = Color(0xFFFFC107), modifier = Modifier.size(16.dp))
                                    Text(
                                        text = "%.2f / 5".format(currentNovel.rating),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if ((richStats?.ratingCount ?: 0) > 0) {
                                        Text(
                                            text = "(${formatCompact(richStats!!.ratingCount.toLong())})",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Primary Actions Row
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                if (currentNovel.isTrackedOnly) onLinkLocalEpub()
                                else onReadChapter(currentNovel.lastReadChapterIndex.coerceIn(0, (chapters.size - 1).coerceAtLeast(0)))
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) {
                            Icon(if (currentNovel.isTrackedOnly) Icons.Rounded.FolderOpen else Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                when {
                                    currentNovel.isTrackedOnly -> "Link EPUB"
                                    currentNovel.lastReadAt > 0L -> "Resume Ch. ${currentNovel.lastReadChapterIndex + 1}"
                                    else -> "Start Reading"
                                },
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                if (currentNovel.inLibrary) showCategoryDialog = true
                                else scope.launch {
                                    container.database.novelDao().setLibraryState(novelId, true, 1L, System.currentTimeMillis())
                                    onMessage("Added to Library")
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.height(46.dp)
                        ) {
                            Icon(
                                if (currentNovel.inLibrary) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (currentNovel.inLibrary) "Saved" else "Library", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }

        // Compact Stats Strip (non-zero cells only, up to 5)
        item {
            val statsCells = buildList {
                if ((richStats?.views ?: 0L) > 0L) add("Views" to formatCompact(richStats!!.views))
                if ((richStats?.followers ?: 0L) > 0L) add("Follows" to formatCompact(richStats!!.followers))
                if ((richStats?.favorites ?: 0L) > 0L) add("Favs" to formatCompact(richStats!!.favorites))
                if ((richStats?.wordCount ?: 0L) > 0L) add("Words" to formatCompact(richStats!!.wordCount))
                val chTotal = maxOf(currentNovel.totalChapters, chapters.size)
                if (chTotal > 0) add("Chapters" to "$chTotal")
            }.take(5)
            if (statsCells.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        statsCells.forEach { (label, valText) ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                                Text(valText, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, maxLines = 1, softWrap = false)
                                Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }

        // 2×2 4-Axis Score Card (Royal Road Story / Style / Grammar / Character)
        if (!richStats?.advancedScores.isNullOrEmpty()) {
            item {
                val scores = richStats!!.advancedScores
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Detailed Scores", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        scores.chunked(2).forEach { pair ->
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                pair.forEach { (axis, score) ->
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(axis, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text("%.1f".format(score), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                        }
                                        LinearProgressIndicator(
                                            progress = { (score / 5f).coerceIn(0f, 1f) },
                                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp))
                                        )
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        // Content Warnings Banner
        if (!richStats?.contentWarnings.isNullOrEmpty()) {
            item {
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    richStats!!.contentWarnings.forEach { w ->
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(12.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(w, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onErrorContainer, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }

        // Tracked-Only QuickNovel Link Banner
        if (currentNovel.isTrackedOnly) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Migrated QuickNovel Entry", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            "Reading progress saved. Migrate to a source with ≥ chapters, or link your local EPUB.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { showMigrateSheet = true }, modifier = Modifier.weight(1f)) {
                                Text("Migrate Source", maxLines = 1, softWrap = false)
                            }
                            OutlinedButton(onClick = onLinkLocalEpub, modifier = Modifier.weight(1f)) {
                                Text("Link EPUB", maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }

        // 5-Action Utility Rail
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                if (currentNovel.sourceId !in setOf("local", "tracked")) {
                    val activeDl = downloadProgress?.isActive == true
                    UtilityTile(
                        icon = if (activeDl) Icons.Rounded.Close else if (currentNovel.downloadedChapters >= currentNovel.totalChapters && currentNovel.totalChapters > 0) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                        label = if (activeDl) "Cancel" else "Offline",
                        onClick = {
                            if (activeDl) {
                                container.libraryRepository.cancelDownload(novelId)
                            } else {
                                container.libraryRepository.startDownload(container.appScope, novelId, prefs.autoFixConfig)
                                onMessage("Queued offline download…")
                            }
                        }
                    )
                }
                UtilityTile(Icons.Rounded.SwapHoriz, "Migrate") { showMigrateSheet = true }
                UtilityTile(Icons.Rounded.FileDownload, "EPUB 3") {
                    scope.launch {
                        val res = container.libraryRepository.exportNovelToEpubFile(novelId)
                        res.onSuccess { file ->
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "application/epub+zip"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(share, "Export EPUB 3"))
                        }.onFailure { onMessage("Export failed: ${it.message}") }
                    }
                }
                UtilityTile(Icons.Rounded.AutoFixHigh, if (autoFixing) "Fixing…" else "Auto-Fix") {
                    if (!autoFixing) {
                        autoFixing = true
                        scope.launch {
                            val (chs, fixes) = container.libraryRepository.autoFixNovel(novelId, prefs.autoFixConfig)
                            autoFixing = false
                            onMessage("Auto-Fixed $chs chapters ($fixes fixes)")
                        }
                    }
                }
                UtilityTile(Icons.Rounded.EditNote, "Notes") { showNotesDialog = true }
                if (currentNovel.sourceUrl.startsWith("http") && currentNovel.sourceId in setOf("local", "tracked")) {
                    UtilityTile(Icons.Rounded.OpenInBrowser, "Web") {
                        browserTarget = currentNovel.sourceUrl to (sourceObj?.meta?.displayName ?: "Web")
                        showBrowserDialog = true
                    }
                }
            }
        }

        // Download progress banner
        if (downloadProgress != null) {
            item {
                Surface(
                    color = if (downloadProgress.error != null) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                downloadProgress.error ?: downloadProgress.label,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.weight(1f),
                                maxLines = 2
                            )
                            if (downloadProgress.isActive) {
                                TextButton(onClick = { container.libraryRepository.cancelDownload(novelId) }) { Text("Cancel") }
                            } else {
                                IconButton(onClick = { container.libraryRepository.dismissDownloadBanner(novelId) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                        if (downloadProgress.isActive && downloadProgress.total > 0) {
                            LinearProgressIndicator(
                                progress = { (downloadProgress.completed.toFloat() / downloadProgress.total).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (downloadProgress.browserCheckUrl != null) {
                            Button(
                                onClick = {
                                    browserTarget = downloadProgress.browserCheckUrl to (downloadProgress.browserCheckSource ?: "Web")
                                    showBrowserDialog = true
                                },
                                modifier = Modifier.height(34.dp)
                            ) { Text("Verify in Browser", style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                }
            }
        }

        // Expandable Synopsis & Clickable Tags
        item {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).animateContentSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (currentNovel.synopsis.isNotBlank()) {
                    Text(
                        text = currentNovel.synopsis,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = if (expandSynopsis) Int.MAX_VALUE else 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable { expandSynopsis = !expandSynopsis }
                    )
                    Text(
                        text = if (expandSynopsis) "Show less" else "Read more",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable { expandSynopsis = !expandSynopsis }
                    )
                }
                if (currentNovel.tags.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        currentNovel.tags.forEach { tag ->
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onSearchTag(currentNovel.sourceId, tag) }
                            ) {
                                Text(
                                    tag,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Sticky Tabs: Chapters | Reviews | Similar
        stickyHeader {
            Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
                TabRow(selectedTabIndex = activeTab) {
                    Tab(selected = activeTab == 0, onClick = { activeTab = 0 }, text = { Text("Chapters (${chapters.size})", maxLines = 1, softWrap = false) })
                    Tab(selected = activeTab == 1, onClick = { activeTab = 1 }, text = { Text("Reviews", maxLines = 1, softWrap = false) })
                    Tab(selected = activeTab == 2, onClick = { activeTab = 2 }, text = { Text("Similar (${richStats?.similarNovels?.size ?: 0})", maxLines = 1, softWrap = false) })
                }
            }
        }

        when (activeTab) {
            0 -> {
                item {
                    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ChapterFilter.entries.forEach { f ->
                                FilterChip(
                                    selected = chapterFilter == f,
                                    onClick = { chapterFilter = f },
                                    label = { Text(f.label, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.height(32.dp)
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = { reverseChapters = !reverseChapters }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Rounded.SwapVert, contentDescription = "Reverse order", modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { showJumpDialog = true }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Rounded.Search, contentDescription = "Jump to chapter", modifier = Modifier.size(18.dp))
                            }
                        }
                        if (syncing) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
                items(displayChapters, key = { it.id }) { ch ->
                    ChapterRow(
                        chapter = ch,
                        onClick = { onReadChapter(ch.chapterIndex) }
                    )
                }
                if (displayChapters.isEmpty() && !syncing) {
                    item {
                        Text(
                            if (currentNovel.isTrackedOnly) "Link a local EPUB or search online to populate chapters."
                            else "No matching chapters.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(18.dp)
                        )
                    }
                }
            }
            1 -> {
                if (sourceObj?.meta?.supportsReviews != true) {
                    item {
                        Text(
                            "Reader reviews are available for Scribble Hub, Royal Road, Inkitt, and Wattpad novels.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(18.dp)
                        )
                    }
                } else {
                    if (loadingReviews && reviews.isEmpty()) {
                        item {
                            Box(modifier = Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                    }
                    if (reviewsError != null && reviews.isEmpty()) {
                        item {
                            Column(modifier = Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(reviewsError!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { loadMoreReviews(reset = true) }) { Text("Retry") }
                                    if (browserTarget != null) {
                                        OutlinedButton(onClick = { showBrowserDialog = true }) { Text("Verify in Browser") }
                                    }
                                }
                            }
                        }
                    }
                    items(reviews, key = { it.id }) { rev ->
                        val isRevealed = rev.id in revealedSpoilers
                        ReviewCard(
                            review = rev,
                            revealed = isRevealed,
                            onReveal = { revealedSpoilers = revealedSpoilers + rev.id }
                        )
                    }
                    if (reviews.isNotEmpty()) {
                        item {
                            OutlinedButton(
                                onClick = { loadMoreReviews(reset = false) },
                                enabled = !loadingReviews,
                                modifier = Modifier.fillMaxWidth().padding(14.dp)
                            ) {
                                if (loadingReviews) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                else Text("Load More Reviews")
                            }
                        }
                    } else if (reviewsLoadedOnce && reviewsError == null) {
                        item {
                            Text(
                                "No reviews posted yet for this novel.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(18.dp)
                            )
                        }
                    }
                }
            }
            else -> {
                val similars = richStats?.similarNovels.orEmpty()
                if (similars.isEmpty()) {
                    item {
                        Text(
                            "No similar recommendations available from this source yet. Try refreshing details.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(18.dp)
                        )
                    }
                } else {
                    item {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(similars, key = { it.id }) { sim ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .width(126.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable {
                                            scope.launch {
                                                val saved = container.libraryRepository.cacheSearchResult(sim)
                                                onOpenSimilarNovel(saved.id)
                                            }
                                        }
                                ) {
                                    Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        NovelCover(sim, modifier = Modifier.fillMaxWidth().height(160.dp), cornerRadius = 8.dp, compactThumbnail = true)
                                        Text(sim.title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        if (sim.rating > 0f) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Rounded.Star, contentDescription = null, tint = Color(0xFFFFC107), modifier = Modifier.size(11.dp))
                                                Text(" %.1f".format(sim.rating), style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showBrowserDialog && browserTarget != null) {
        val (url, name) = browserTarget!!
        SourceBrowserDialog(
            url = url,
            sourceName = name,
            onRetry = {
                showBrowserDialog = false
                scope.launch {
                    syncing = true
                    container.libraryRepository.syncNovelDetails(novelId)
                    syncing = false
                }
                if (activeTab == 1) loadMoreReviews(reset = true)
            },
            onDismiss = { showBrowserDialog = false }
        )
    }

    if (showMigrateSheet) {
        MigrateSourceSheet(
            container = container,
            currentNovel = currentNovel,
            onMigrated = { migrated ->
                showMigrateSheet = false
                if (migrated.id != currentNovel.id) {
                    onOpenSimilarNovel(migrated.id)
                }
            },
            onDismiss = { showMigrateSheet = false },
            onMessage = onMessage
        )
    }

    if (showJumpDialog) {
        var num by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            title = { Text("Jump to Chapter") },
            text = {
                OutlinedTextField(
                    value = num,
                    onValueChange = { num = it.filter { c -> c.isDigit() } },
                    label = { Text("Chapter number (1–${chapters.size.coerceAtLeast(1)})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val idx = (num.toIntOrNull() ?: 1) - 1
                    showJumpDialog = false
                    onReadChapter(idx.coerceIn(0, (chapters.size - 1).coerceAtLeast(0)))
                }) { Text("Go") }
            },
            dismissButton = { TextButton(onClick = { showJumpDialog = false }) { Text("Cancel") } }
        )
    }

    if (showNotesDialog) {
        var noteText by remember { mutableStateOf(currentNovel.userNotes) }
        AlertDialog(
            onDismissRequest = { showNotesDialog = false },
            title = { Text("Personal Notes") },
            text = {
                OutlinedTextField(value = noteText, onValueChange = { noteText = it }, minLines = 4, maxLines = 8, modifier = Modifier.fillMaxWidth())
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
            title = { Text("Move to Shelf") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    categories.forEach { cat ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (cat.id == currentNovel.categoryId) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                .clickable {
                                    scope.launch {
                                        container.database.novelDao().moveNovelsToCategory(listOf(novelId), cat.id)
                                        showCategoryDialog = false
                                        onMessage("Moved to ${cat.name}")
                                    }
                                }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(cat.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            if (cat.id == currentNovel.categoryId) Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        }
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
            confirmButton = { TextButton(onClick = { showCategoryDialog = false }) { Text("Close") } }
        )
    }
}

@Composable
private fun UtilityTile(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(21.dp))
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), maxLines = 1, softWrap = false)
    }
}

@Composable
private fun ChapterRow(chapter: ChapterEntity, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = chapter.title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (chapter.isRead) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onBackground,
                fontWeight = if (chapter.isRead) FontWeight.Normal else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (chapter.wordCount > 0) {
                Text("${chapter.wordCount} words", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (chapter.isDownloaded) {
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Rounded.DownloadDone, contentDescription = "Downloaded", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun ReviewCard(
    review: NovelReview,
    revealed: Boolean,
    onReveal: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 5.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(review.author, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (review.dateText.isNotBlank()) Text(review.dateText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (review.rating5 > 0f) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Star, contentDescription = null, tint = Color(0xFFFFC107), modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(2.dp))
                        Text("%.1f".format(review.rating5), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                }
            }
            if (review.title.isNotBlank()) {
                Text(review.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            if (review.subScores.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    review.subScores.forEach { (k, v) ->
                        Text("$k ${"%.1f".format(v)}", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            // Mali-G57-safe Spoiler Veil (NO Modifier.blur() in LazyColumn!)
            if (review.containsSpoilers && !revealed) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.94f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onReveal)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Visibility, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(6.dp))
                        Text("Contains Spoilers — Tap to Reveal", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    }
                }
            } else {
                Text(review.body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

private fun formatCompact(n: Long): String = when {
    n >= 1_000_000L -> "%.1fM".format(n / 1_000_000f)
    n >= 1_000L -> "%.1fK".format(n / 1_000f)
    else -> "$n"
}
