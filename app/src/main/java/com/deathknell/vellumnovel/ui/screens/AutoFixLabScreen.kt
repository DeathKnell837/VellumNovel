package com.deathknell.vellumnovel.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.engine.AutoFixEngine
import com.deathknell.vellumnovel.data.engine.AutoFixReport
import com.deathknell.vellumnovel.data.engine.AutoFixResult
import com.deathknell.vellumnovel.data.engine.FullCleanupReport
import com.deathknell.vellumnovel.data.engine.LibraryCleanupEngine
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import com.deathknell.vellumnovel.data.migration.BatchMigrationReport
import com.deathknell.vellumnovel.data.migration.SourceMigrationEngine
import com.deathknell.vellumnovel.data.sources.NovelSource
import com.deathknell.vellumnovel.ui.components.HealthDot
import com.deathknell.vellumnovel.ui.components.SourceBrowserDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutoFixLabScreen(
    container: AppContainer,
    hasAllFilesAccess: Boolean,
    onRequestAllFilesAccess: () -> Unit,
    onMessage: (String) -> Unit,
    initialTab: Int = 0
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs by container.preferencesStore.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferences())
    val rules by container.database.replaceRuleDao().observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val healthList by container.database.sourceHealthDao().observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val allSources by container.sourceRegistry.sourcesFlow.collectAsStateWithLifecycle()
    val dailyTotals by container.database.readingSessionDao().observeDailyTotals().collectAsStateWithLifecycle(initialValue = emptyList())
    val allActiveDates by container.database.readingSessionDao().observeAllActiveDates().collectAsStateWithLifecycle(initialValue = emptyList())
    val totalSec by container.database.readingSessionDao().observeTotalSeconds().collectAsStateWithLifecycle(initialValue = 0L)
    val totalWords by container.database.readingSessionDao().observeTotalWords().collectAsStateWithLifecycle(initialValue = 0L)
    val totalChapters by container.database.readingSessionDao().observeTotalChapters().collectAsStateWithLifecycle(initialValue = 0L)

    var activeTab by remember { mutableIntStateOf(initialTab) } // 0=Cleanup, 1=Text Fix, 2=Sources
    var sampleInput by remember { mutableStateOf(AutoFixEngine.DEMO_BROKEN_SAMPLE) }
    var showAfter by remember { mutableStateOf(true) }
    var previewResult by remember { mutableStateOf(AutoFixResult("", AutoFixReport(), 0)) }
    var runningBatchFix by remember { mutableStateOf(false) }
    var checkingHealth by remember { mutableStateOf(false) }
    var verifyTarget by remember { mutableStateOf<NovelSource?>(null) }
    var showAddRuleDialog by remember { mutableStateOf(false) }

    // Auto-Fix Everything Cleanup state
    var scanningCleanup by remember { mutableStateOf(false) }
    var cleanupReport by remember { mutableStateOf<FullCleanupReport?>(null) }
    var selectedReadFilePaths by remember { mutableStateOf(setOf<String>()) }
    var alsoRemoveFromLibrary by remember { mutableStateOf(false) }
    var showConfirmDeleteRead by remember { mutableStateOf(false) }
    var showConfirmDeleteDupFiles by remember { mutableStateOf(false) }
    var cleaningBusy by remember { mutableStateOf(false) }

    // Smart Source Migration (>= chapter count only) state
    val libraryNovels by container.database.novelDao().observeLibrary().collectAsStateWithLifecycle(initialValue = emptyList())
    val trackedCount = remember(libraryNovels) { libraryNovels.count { it.isTrackedOnly } }
    var migratingSources by remember { mutableStateOf(false) }
    var migrationProgressText by remember { mutableStateOf("") }
    var migrationReport by remember { mutableStateOf<BatchMigrationReport?>(null) }

    fun runCleanupScan() {
        if (scanningCleanup) return
        scanningCleanup = true
        scope.launch {
            val report = LibraryCleanupEngine.scanAll(
                context = context,
                db = container.database,
                hasStorageAccessOverride = if (hasAllFilesAccess) true else null
            )
            cleanupReport = report
            selectedReadFilePaths = report.readDownloadFiles.map { it.file.absolutePath }.toSet()
            scanningCleanup = false
        }
    }

    LaunchedEffect(sampleInput, prefs.autoFixConfig, rules) {
        previewResult = withContext(Dispatchers.Default) {
            AutoFixEngine.cleanChapter(sampleInput, "Chapter 1: The Lantern in the Rain", prefs.autoFixConfig, rules)
        }
    }

    // Unlimited streak from observeAllActiveDates()
    val streakDays = remember(allActiveDates) {
        val activeSet = allActiveDates.toSet()
        val today = LocalDate.now()
        var d = if (today.toString() in activeSet) today else today.minusDays(1)
        var streak = 0
        while (d.toString() in activeSet) {
            streak++
            d = d.minusDays(1)
        }
        streak
    }

    val healthMap = remember(healthList) { healthList.associateBy { it.sourceId } }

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
            Text("Auto-Fix Hub", style = MaterialTheme.typography.displaySmall, maxLines = 1)
            Text(
                "Cleanup, text repair & source health diagnostics",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("Cleanup", "Text Fix", "Sources").forEachIndexed { idx, label ->
                    val selected = activeTab == idx
                    Surface(
                        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = CircleShape,
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .clip(CircleShape)
                            .clickable { activeTab = idx }
                    ) {
                        androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }

        // AUTO-FIX EVERYTHING CARD: Duplicates + Read Downloads Cleaner
        if (activeTab == 0) {
        item {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.36f),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.CleaningServices, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Duplicates & Downloads Cleanup", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    }
                    Text(
                        "Find & merge duplicate novels inside your library (preserving progress, bookmarks & highlights), delete duplicate EPUB files, and clear already-read novels from Download/.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = { runCleanupScan() },
                        enabled = !scanningCleanup && !cleaningBusy,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (scanningCleanup) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(if (scanningCleanup) "Scanning Library & Download Folder…" else "Scan Library & Download Folder", maxLines = 1, softWrap = false)
                    }

                    cleanupReport?.let { report ->
                        // Summary row
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            StatTile("Lib Dupes", "${report.totalDuplicateLibraryCount}")
                            StatTile("File Dupes", "${report.duplicateDownloadFiles.sumOf { it.duplicateFiles.size }}")
                            StatTile("Read Files", "${report.readDownloadFiles.size}")
                            StatTile("Reclaimable", formatMb(report.totalReclaimableBytes))
                        }

                        // 1. Library duplicate merger
                        if (report.duplicateGroups.isNotEmpty()) {
                            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(Icons.Rounded.Merge, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                        Text("${report.totalDuplicateLibraryCount} Duplicate Library Entries", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    }
                                    report.duplicateGroups.take(4).forEach { grp ->
                                        Text(
                                            "• Keep \"${grp.keep.title}\" (remove ${grp.duplicates.size} — ${grp.reason})",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            cleaningBusy = true
                                            scope.launch {
                                                val removed = LibraryCleanupEngine.mergeAndRemoveLibraryDuplicates(container.database, report.duplicateGroups)
                                                cleaningBusy = false
                                                onMessage("Merged & removed $removed duplicate novels!")
                                                runCleanupScan()
                                            }
                                        },
                                        enabled = !cleaningBusy,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Merge & Remove Duplicates", maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                        }

                        // 2. Duplicate EPUB files in Download/
                        if (report.duplicateDownloadFiles.isNotEmpty()) {
                            val dupFileCount = report.duplicateDownloadFiles.sumOf { it.duplicateFiles.size }
                            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        "$dupFileCount Duplicate Files in Download/ (${formatMb(report.totalDuplicateFileBytes)})",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    report.duplicateDownloadFiles.take(4).forEach { grp ->
                                        Text(
                                            "• Keep ${grp.keepFile.name} · delete ${grp.duplicateFiles.size} copy",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = { showConfirmDeleteDupFiles = true },
                                        enabled = !cleaningBusy,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Delete Duplicate Files (${formatMb(report.totalDuplicateFileBytes)})", maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                        }

                        // 3. Already-read novels in Download folder
                        if (!report.hasStorageAccess) {
                            OutlinedButton(onClick = onRequestAllFilesAccess, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Grant Storage Access to Scan Download Folder", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        } else if (report.readDownloadFiles.isNotEmpty()) {
                            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(
                                            "Already-Read in Downloads (${report.readDownloadFiles.size})",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(onClick = {
                                            selectedReadFilePaths = if (selectedReadFilePaths.size == report.readDownloadFiles.size) emptySet()
                                            else report.readDownloadFiles.map { it.file.absolutePath }.toSet()
                                        }) {
                                            Text(if (selectedReadFilePaths.size == report.readDownloadFiles.size) "None" else "Select All")
                                        }
                                    }
                                    report.readDownloadFiles.forEach { item ->
                                        val path = item.file.absolutePath
                                        val checked = path in selectedReadFilePaths
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    selectedReadFilePaths = if (checked) selectedReadFilePaths - path else selectedReadFilePaths + path
                                                }
                                                .padding(vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Checkbox(
                                                checked = checked,
                                                onCheckedChange = { c ->
                                                    selectedReadFilePaths = if (c) selectedReadFilePaths + path else selectedReadFilePaths - path
                                                }
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(item.matchedTitle, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text("${item.displayPath} · ${formatMb(item.sizeBytes)} · ${item.reason}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                    ToggleRow(
                                        title = "Also remove from VellumNovel library",
                                        subtitle = "Leave off to keep reading history & notes",
                                        checked = alsoRemoveFromLibrary,
                                        onCheckedChange = { alsoRemoveFromLibrary = it }
                                    )
                                    val chosenBytes = report.readDownloadFiles.filter { it.file.absolutePath in selectedReadFilePaths }.sumOf { it.sizeBytes }
                                    Button(
                                        onClick = { showConfirmDeleteRead = true },
                                        enabled = selectedReadFilePaths.isNotEmpty() && !cleaningBusy,
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Delete ${selectedReadFilePaths.size} Read Files (${formatMb(chosenBytes)})", maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                        } else if (report.duplicateGroups.isEmpty() && report.duplicateDownloadFiles.isEmpty()) {
                            Text(
                                "Everything looks clean! No duplicates or finished EPUBs found in Downloads.",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }

        // SMART SOURCE MIGRATION CARD (>= Chapter Count Rule)
        item {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.34f),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.SwapHoriz, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Text("Smart Source Migration", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    }
                    Text(
                        if (trackedCount > 0) {
                            "$trackedCount migrated QuickNovel entries are waiting for a live web-novel source. Only sources with equal or MORE chapters will ever be auto-linked."
                        } else {
                            "Auto-match QuickNovel entries to Scribble Hub, Royal Road, WebNovel Free, Tapas Free, AO3 or SpaceBattles — strictly keeping equal or higher chapter counts."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = {
                            if (!migratingSources) {
                                migratingSources = true
                                migrationProgressText = "Searching web-novel sources…"
                                scope.launch {
                                    val report = SourceMigrationEngine.batchAutoMigrateTracked(
                                        db = container.database,
                                        sources = container.sourceRegistry
                                    ) { done, total, title ->
                                        migrationProgressText = "Checking $done/$total: $title"
                                    }
                                    migrationReport = report
                                    migratingSources = false
                                    onMessage("Migrated ${report.autoMigrated} · Skipped ${report.skippedLowerChapters} with fewer chapters")
                                }
                            }
                        },
                        enabled = !migratingSources && trackedCount > 0,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (migratingSources) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            when {
                                migratingSources -> migrationProgressText.ifBlank { "Migrating…" }
                                trackedCount > 0 -> "Auto-Migrate $trackedCount Sources (≥ Chapters)"
                                else -> "All Library Sources Linked"
                            },
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    migrationReport?.let { rep ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            StatTile("Checked", "${rep.totalChecked}")
                            StatTile("Migrated", "${rep.autoMigrated}")
                            StatTile("Skipped <Ch", "${rep.skippedLowerChapters}")
                            StatTile("Unmatched", "${rep.noMatchFound}")
                        }
                        rep.details.take(4).forEach { line ->
                            Text(
                                line,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Reading Analytics Card
        item {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Reading Analytics", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1)
                        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(10.dp)) {
                            Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.LocalFireDepartment, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    "$streakDays ${if (streakDays == 1) "day" else "days"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        StatTile("Minutes", "${totalSec / 60L}")
                        StatTile("Words", if (totalWords >= 1000) "%.1fk".format(totalWords / 1000f) else "$totalWords")
                        StatTile("Chapters", "$totalChapters")
                        val wpm = if (totalSec > 30L) ((totalWords * 60L) / totalSec).toInt() else 0
                        StatTile("Avg WPM", if (wpm > 0) "$wpm" else "—")
                    }
                    val primaryColor = MaterialTheme.colorScheme.primary
                    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                    val last7 = remember(dailyTotals) {
                        val map = dailyTotals.associate { it.dateIso to it.totalSeconds }
                        (6 downTo 0).map { offset ->
                            val d = LocalDate.now().minusDays(offset.toLong())
                            d.dayOfWeek.name.take(2) to (map[d.toString()] ?: 0L)
                        }
                    }
                    val maxSec = last7.maxOfOrNull { it.second }?.coerceAtLeast(60L) ?: 60L
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(70.dp)
                            .semantics { contentDescription = "7-day reading activity bar chart" }
                    ) {
                        val barW = size.width / (last7.size * 2f)
                        last7.forEachIndexed { idx, (_, secs) ->
                            val x = idx * (size.width / last7.size) + barW * 0.5f
                            drawRoundRect(
                                color = trackColor,
                                topLeft = Offset(x, 0f),
                                size = Size(barW, size.height),
                                cornerRadius = CornerRadius(10f, 10f)
                            )
                            val h = ((secs.toFloat() / maxSec) * size.height).coerceAtLeast(if (secs > 0) 8f else 0f)
                            if (h > 0f) {
                                drawRoundRect(
                                    color = primaryColor,
                                    topLeft = Offset(x, size.height - h),
                                    size = Size(barW, h),
                                    cornerRadius = CornerRadius(10f, 10f)
                                )
                            }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                        last7.forEach { (day, _) ->
                            Text(day, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        } // end activeTab == 0

        if (activeTab == 1) {
        // Interactive Auto-Fix Playground
        item {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Live Auto-Fix Playground", style = MaterialTheme.typography.titleLarge)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !showAfter, onClick = { showAfter = false }, label = { Text("Before (Raw)") })
                        FilterChip(selected = showAfter, onClick = { showAfter = true }, label = { Text("After (${previewResult.report.totalFixes} fixes)") })
                    }
                    Surface(color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(previewResult.report.summaryLine(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.padding(10.dp))
                    }
                    if (!showAfter) {
                        OutlinedTextField(value = sampleInput, onValueChange = { sampleInput = it }, minLines = 6, maxLines = 10, modifier = Modifier.fillMaxWidth())
                    } else {
                        Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Text(previewResult.cleanedText, fontFamily = FontFamily.SansSerif, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(14.dp))
                        }
                    }
                    Button(
                        onClick = {
                            if (!runningBatchFix) {
                                runningBatchFix = true
                                container.appScope.launch {
                                    val (chs, fixes) = container.libraryRepository.autoFixEntireLibrary(prefs.autoFixConfig)
                                    runningBatchFix = false
                                    onMessage("Auto-Fixed $chs chapters ($fixes fixes) + enriched metadata!")
                                }
                            }
                        },
                        enabled = !runningBatchFix,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (runningBatchFix) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(if (runningBatchFix) "Repairing Library…" else "Run Text Auto-Fix Across Library")
                    }
                }
            }
        }

        // Complete Pipeline Toggles
        item {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Pipeline Stages", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(6.dp))
                    val cfg = prefs.autoFixConfig
                    ToggleRow("Enable Auto-Fix Engine", "Master toggle across reader & imports", cfg.autoFixEnabled) { v ->
                        scope.launch { container.preferencesStore.updateAutoFixConfig { it.copy(autoFixEnabled = v) } }
                    }
                    ToggleRow("Fix Mojibake & Zero-Width Chars", "UTF-8 quote/dash recovery", cfg.fixMojibake, cfg.autoFixEnabled) { v ->
                        scope.launch { container.preferencesStore.updateAutoFixConfig { it.copy(fixMojibake = v) } }
                    }
                    ToggleRow("Strip Boilerplate", "Web headers, footers & nav links", cfg.stripBoilerplate, cfg.autoFixEnabled) { v ->
                        scope.launch { container.preferencesStore.updateAutoFixConfig { it.copy(stripBoilerplate = v) } }
                    }
                    ToggleRow("Unwrap Hard Line Breaks", "Reflow wrapped text into paragraphs (keeps LitRPG tables)", cfg.unwrapHardLines, cfg.autoFixEnabled) { v ->
                        scope.launch { container.preferencesStore.updateAutoFixConfig { it.copy(unwrapHardLines = v) } }
                    }
                    ToggleRow("Smart Typography", "Em-dashes, ellipses & punctuation spacing", cfg.polishTypography, cfg.autoFixEnabled) { v ->
                        scope.launch { container.preferencesStore.updateAutoFixConfig { it.copy(polishTypography = v) } }
                    }
                    ToggleRow("Remove Duplicate Chapter Titles", "Deduplicate title headings", cfg.removeDuplicateTitle, cfg.autoFixEnabled) { v ->
                        scope.launch { container.preferencesStore.updateAutoFixConfig { it.copy(removeDuplicateTitle = v) } }
                    }
                    ToggleRow("Apply Replace & Alias Rules", "Run custom rules below while reading", cfg.applyReplaceRules, cfg.autoFixEnabled) { v ->
                        scope.launch { container.preferencesStore.updateAutoFixConfig { it.copy(applyReplaceRules = v) } }
                    }
                    ToggleRow("Auto-Split Flat Books", "Detect chapters in TXT/HTML imports", cfg.autoSplitFlatBooks, cfg.autoFixEnabled) { v ->
                        scope.launch { container.preferencesStore.updateAutoFixConfig { it.copy(autoSplitFlatBooks = v) } }
                    }
                }
            }
        }

        // Custom Replace / Alias Rules
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Replace & Alias Rules (${rules.size})", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { showAddRuleDialog = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Rule")
                }
            }
        }

        items(rules, key = { it.id }) { rule ->
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(rule.label.ifBlank { rule.pattern }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${if (rule.isRegex) "REGEX" else "TEXT"} · \"${rule.pattern}\" -> \"${rule.replacement}\"",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Switch(checked = rule.enabled, onCheckedChange = { enabled ->
                        scope.launch { container.database.replaceRuleDao().update(rule.copy(enabled = enabled)) }
                    })
                    IconButton(onClick = { scope.launch { container.database.replaceRuleDao().delete(rule) } }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Delete rule", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        } // end activeTab == 1

        if (activeTab == 2) {
        // Live Source Health Diagnostics
        item {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.NetworkCheck, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Source Health", style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        TextButton(
                            onClick = {
                                scope.launch {
                                    checkingHealth = true
                                    val res = container.sourceRegistry.runHealthDiagnostics()
                                    val okCount = res.values.count { it.first }
                                    checkingHealth = false
                                    onMessage("$okCount / ${res.size} sources online")
                                }
                            },
                            enabled = !checkingHealth
                        ) { Text(if (checkingHealth) "Testing…" else "Test All") }
                    }
                    allSources.forEach { src ->
                        val h = healthMap[src.meta.id]
                        val needsVerify = h?.status == "DEGRADED" && h.lastError?.let { err ->
                            err.contains("Browser check", ignoreCase = true) ||
                                err.contains("Verification", ignoreCase = true) ||
                                err.contains("403")
                        } == true
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                                HealthDot(h?.status ?: "UNKNOWN")
                                Text(src.meta.displayName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (needsVerify) {
                                Text(
                                    text = h?.lastError?.take(14) ?: "403",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                FilledTonalButton(
                                    onClick = { verifyTarget = src },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.height(28.dp)
                                ) {
                                    Text("Verify", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
                                }
                            } else {
                                Text(
                                    text = when {
                                        h == null -> "Untested"
                                        h.lastError != null && h.status == "DEGRADED" -> h.lastError.take(20)
                                        else -> "${h.lastLatencyMs} ms"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }
        }
        } // end activeTab == 2
    }

    verifyTarget?.let { target ->
        SourceBrowserDialog(
            url = target.meta.healthCheckUrl,
            sourceName = target.meta.displayName,
            onRetry = {
                verifyTarget = null
                scope.launch {
                    val (ok, latency) = container.sourceRegistry.checkSourceHealth(target)
                    if (ok) onMessage("${target.meta.displayName} is online ($latency ms)!")
                    else onMessage("${target.meta.displayName} still needs verification")
                }
            },
            onDismiss = { verifyTarget = null }
        )
    }

    if (showConfirmDeleteDupFiles && cleanupReport != null) {
        val dupFiles = cleanupReport!!.duplicateDownloadFiles.flatMap { it.duplicateFiles }
        AlertDialog(
            onDismissRequest = { showConfirmDeleteDupFiles = false },
            title = { Text("Delete ${dupFiles.size} Duplicate Files?") },
            text = { Text("This permanently deletes ${dupFiles.size} exact duplicate EPUB/book copies from storage (${formatMb(cleanupReport!!.totalDuplicateFileBytes)} freed). One original copy of each file is kept.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                    onClick = {
                        showConfirmDeleteDupFiles = false
                        cleaningBusy = true
                        scope.launch {
                            val (deleted, bytes) = LibraryCleanupEngine.deleteDownloadFiles(dupFiles)
                            cleaningBusy = false
                            onMessage("Deleted $deleted duplicate files (${formatMb(bytes)} freed)")
                            runCleanupScan()
                        }
                    }
                ) { Text("Delete Copies") }
            },
            dismissButton = { TextButton(onClick = { showConfirmDeleteDupFiles = false }) { Text("Cancel") } }
        )
    }

    if (showConfirmDeleteRead && cleanupReport != null) {
        val chosen = cleanupReport!!.readDownloadFiles.filter { it.file.absolutePath in selectedReadFilePaths }
        val chosenFiles = chosen.map { it.file }
        val chosenIds = if (alsoRemoveFromLibrary) chosen.map { it.matchedNovelId }.toSet() else emptySet()
        val chosenBytes = chosen.sumOf { it.sizeBytes }
        AlertDialog(
            onDismissRequest = { showConfirmDeleteRead = false },
            title = { Text("Delete ${chosen.size} Read Downloads?") },
            text = {
                Text(
                    "This deletes ${chosen.size} already-read EPUB files from your Download folder (${formatMb(chosenBytes)} freed)." +
                        if (alsoRemoveFromLibrary) " They will also be removed from your VellumNovel library." else " Your VellumNovel library entries & history stay safe."
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                    onClick = {
                        showConfirmDeleteRead = false
                        cleaningBusy = true
                        scope.launch {
                            val (deleted, bytes) = LibraryCleanupEngine.deleteDownloadFiles(chosenFiles, container.database, chosenIds)
                            cleaningBusy = false
                            onMessage("Deleted $deleted read files (${formatMb(bytes)} freed)")
                            runCleanupScan()
                        }
                    }
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { showConfirmDeleteRead = false }) { Text("Cancel") } }
        )
    }

    if (showAddRuleDialog) {
        var label by remember { mutableStateOf("") }
        var pattern by remember { mutableStateOf("") }
        var replacement by remember { mutableStateOf("") }
        var isRegex by remember { mutableStateOf(false) }
        var regexError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showAddRuleDialog = false },
            title = { Text("New Replace / Alias Rule") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("Label") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        value = pattern,
                        onValueChange = { pattern = it; regexError = null },
                        label = { Text("Find pattern") },
                        isError = regexError != null,
                        supportingText = regexError?.let { msg -> { Text(msg) } },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(value = replacement, onValueChange = { replacement = it }, label = { Text("Replace with") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !isRegex, onClick = { isRegex = false; regexError = null }, label = { Text("Plain Text") })
                        FilterChip(selected = isRegex, onClick = { isRegex = true }, label = { Text("Regex") })
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (isRegex) {
                            val valid = runCatching { Regex(pattern) }.isSuccess
                            if (!valid) {
                                regexError = "Invalid regex syntax"
                                return@Button
                            }
                        }
                        if (pattern.isNotEmpty()) {
                            scope.launch {
                                container.database.replaceRuleDao().insert(
                                    ReplaceRuleEntity(
                                        label = label.trim().ifBlank { pattern },
                                        pattern = pattern,
                                        replacement = replacement,
                                        isRegex = isRegex,
                                        enabled = true
                                    )
                                )
                                showAddRuleDialog = false
                                onMessage("Rule added")
                            }
                        }
                    },
                    enabled = pattern.isNotEmpty()
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAddRuleDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun StatTile(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, maxLines = 1, softWrap = false)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
    }
}

private fun formatMb(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> "%.1f MB".format(bytes / (1024f * 1024f))
    bytes >= 1024L -> "%.0f KB".format(bytes / 1024f)
    else -> "$bytes B"
}
