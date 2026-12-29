package com.deathknell.vellumnovel.ui.screens

import android.os.Build
import android.webkit.CookieManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.HistoryEdu
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.annotation.ExperimentalCoilApi
import coil.imageLoader
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.BuildConfig
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.AppThemeMode
import com.deathknell.vellumnovel.data.local.CustomFeedEntity
import com.deathknell.vellumnovel.data.local.ReaderFontOption
import com.deathknell.vellumnovel.data.sources.RssSerialSource
import com.deathknell.vellumnovel.ui.components.QuickGuideSheet
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class, ExperimentalCoilApi::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    onOpenImportHub: () -> Unit,
    onImportQuickNovelBackup: () -> Unit,
    onOpenExtensions: () -> Unit,
    onExportBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs by container.preferencesStore.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferences())
    val feeds by container.database.customFeedDao().observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val extRepos by container.extensionManager.observeRepos().collectAsStateWithLifecycle(initialValue = emptyList())
    val installedExts by container.extensionManager.observeInstalled().collectAsStateWithLifecycle(initialValue = emptyList())
    var cacheBytes by remember { mutableLongStateOf(0L) }
    var showAddFeedDialog by remember { mutableStateOf(false) }
    var showQuickGuide by remember { mutableStateOf(false) }
    var feedToDelete by remember { mutableStateOf<CustomFeedEntity?>(null) }

    LaunchedEffect(Unit) {
        cacheBytes = container.libraryRepository.estimateCacheBytes()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .imePadding()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 124.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Settings", style = MaterialTheme.typography.displaySmall, maxLines = 1)
            Text(
                "Migration, guides, themes, extensions & storage",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Quick Start & Help Guide
        item {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.42f), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showQuickGuide = true }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.HelpOutline, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Quick Start & Help Guide", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "How to add custom sources, fix 403 checks & migrate books",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text("Open", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        // Migration Hub
        item {
            Surface(color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.HistoryEdu, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Migrate from QuickNovel / NeoQN", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    Text(
                        "One-tap scan of Download/Epub/ (250+ EPUBs) and QuickNovel/NeoQN backup reconciliation — shelves, ratings, progress & replace rules.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Button(onClick = onOpenImportHub, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Auto-Scan Phone & Import All", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(onClick = onImportQuickNovelBackup, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.HistoryEdu, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Import QN / NeoQN Backup Only", maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        // Theme & Aura Studio
        item {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Appearance & Themes", style = MaterialTheme.typography.titleLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AppThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = prefs.themeMode == mode && !prefs.dynamicColor,
                                onClick = {
                                    scope.launch {
                                        container.preferencesStore.updateDynamicColor(false)
                                        container.preferencesStore.updateThemeMode(mode)
                                    }
                                },
                                label = { Text(mode.displayName) }
                            )
                        }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        ToggleRow("Material You Dynamic Color", "Use wallpaper accent colors (overrides preset palette)", prefs.dynamicColor) {
                            scope.launch { container.preferencesStore.updateDynamicColor(it) }
                        }
                    }
                    ToggleRow("Cover Aura Glow", "Palette-matched ambient glow behind hero covers", prefs.coverAuraEnabled) {
                        scope.launch { container.preferencesStore.updateCoverAura(it) }
                    }
                }
            }
        }

        // Global Reader Defaults
        item {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Reader Defaults", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Default: Clean Sans · 14sp · 1.42x spacing · Scroll Mode",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ReaderFontOption.entries.forEach { f ->
                            FilterChip(
                                selected = prefs.readerFont == f,
                                onClick = { scope.launch { container.preferencesStore.updateReaderFont(f) } },
                                label = { Text(f.displayName) }
                            )
                        }
                    }
                    ToggleRow("Tap & Hold to Scroll", "Hold on chapter text in Scroll Mode to auto-scroll smoothly", prefs.holdToScroll) {
                        scope.launch { container.preferencesStore.updateHoldToScroll(it) }
                    }
                    ToggleRow("Bionic Reading", "Bold leading word anchors for faster scanning", prefs.bionicReading) {
                        scope.launch { container.preferencesStore.updateBionicReading(it) }
                    }
                    ToggleRow("Volume Key Paging", "Turn pages using hardware volume buttons", prefs.volumeKeyPaging) {
                        scope.launch { container.preferencesStore.updateVolumeKeyPaging(it) }
                    }
                    ToggleRow("Paged Horizontal Mode", "Swipe left/right instead of vertical scroll", prefs.pagedMode) {
                        scope.launch { container.preferencesStore.updatePagedMode(it) }
                    }
                }
            }
        }

        // Extension Repos & Custom Sources
        item {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Extension, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Extension Repos & Sources", style = MaterialTheme.typography.titleLarge)
                    }
                    Text(
                        "${installedExts.size} custom source(s) installed · ${extRepos.size} repo(s) synced. Add Tachiyomi-style JSON repos or build custom sources with Auto-Detect.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onClick = onOpenExtensions, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.Extension, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Manage Extensions", maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        // Custom OPDS & RSS Feeds
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.RssFeed, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("OPDS & RSS Feeds (${feeds.size})", style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(onClick = { showAddFeedDialog = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add")
                }
            }
        }

        if (feeds.isEmpty()) {
            item {
                Text("No custom feeds yet. Add any RSS web-serial or OPDS catalog.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
            }
        }

        items(feeds, key = { it.id }) { feed ->
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${feed.feedType} · ${feed.name}", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(feed.url, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Switch(checked = feed.enabled, onCheckedChange = { enabled ->
                        scope.launch { container.database.customFeedDao().update(feed.copy(enabled = enabled)) }
                    })
                    IconButton(onClick = { feedToDelete = feed }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Remove feed", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        // Backup & Storage
        item {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Backup & Storage", style = MaterialTheme.typography.titleLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(onClick = onExportBackup, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Backup, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Backup", maxLines = 1)
                        }
                        OutlinedButton(onClick = onRestoreBackup, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Restore", maxLines = 1)
                        }
                    }
                    val mb = "%.2f MB".format(cacheBytes / (1024f * 1024f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                scope.launch {
                                    container.libraryRepository.clearCaches()
                                    context.imageLoader.memoryCache?.clear()
                                    context.imageLoader.diskCache?.clear()
                                    cacheBytes = container.libraryRepository.estimateCacheBytes()
                                    onMessage("Temp & cover caches cleared")
                                }
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.CleaningServices, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column {
                                Text("Clear Temp & Cover Cache", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("$mb clearable (library books stay safe)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Text("Clear", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                runCatching {
                                    CookieManager.getInstance().removeAllCookies(null)
                                    CookieManager.getInstance().flush()
                                }
                                onMessage("Browser verification cookies cleared")
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Cookie, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column {
                                Text("Clear Browser Cookies", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("Reset saved site verification sessions", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Text("Reset", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                scope.launch {
                                    container.database.novelDao().clearAllHistory()
                                    onMessage("Reading history cleared")
                                }
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column {
                                Text("Clear Reading History", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("Clear last-read timestamps only", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Text("Clear", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }

        // About card
        item {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("VellumNovel v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Ad-free Material 3 novel & EPUB reader with 10 built-in free platforms (Scribble Hub, Royal Road, WebNovel Free, Tapas Free, AO3 Originals, SpaceBattles/SV, Inkitt, Wattpad Free, RSS Serial & OPDS), Tachiyomi-style JSON extension repos, an Auto-Detect custom source builder, and QuickNovel/NeoQN bulk migration.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (showQuickGuide) {
        QuickGuideSheet(onDismiss = { showQuickGuide = false })
    }

    if (showAddFeedDialog) {
        AddCustomFeedDialog(
            onDismiss = { showAddFeedDialog = false },
            onSave = { name, url, type, user, pass ->
                val normalized = if (type == "RSS") RssSerialSource.normalizeFeedUrl(url) else url.trim()
                scope.launch {
                    container.database.customFeedDao().insert(
                        CustomFeedEntity(name = name.ifBlank { type }, url = normalized, feedType = type, username = user, password = pass)
                    )
                    showAddFeedDialog = false
                    onMessage("Added $type feed")
                }
            }
        )
    }

    feedToDelete?.let { feed ->
        AlertDialog(
            onDismissRequest = { feedToDelete = null },
            title = { Text("Remove Feed?") },
            text = { Text("Stop syncing \"${feed.name}\"? Books already saved offline remain in your library.") },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        container.database.customFeedDao().delete(feed)
                        feedToDelete = null
                        onMessage("Feed removed")
                    }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { feedToDelete = null }) { Text("Cancel") } }
        )
    }
}
