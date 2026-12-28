package com.deathknell.vellumnovel.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.engine.AutoFixEngine
import com.deathknell.vellumnovel.data.engine.AutoFixResult
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import com.deathknell.vellumnovel.ui.components.HealthDot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutoFixLabScreen(
    container: AppContainer,
    onMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val prefs by container.preferencesStore.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferences())
    val rules by container.database.replaceRuleDao().observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val healthList by container.database.sourceHealthDao().observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val dailyTotals by container.database.readingSessionDao().observeDailyTotals().collectAsStateWithLifecycle(initialValue = emptyList())
    val totalSec by container.database.readingSessionDao().observeTotalSeconds().collectAsStateWithLifecycle(initialValue = 0L)
    val totalWords by container.database.readingSessionDao().observeTotalWords().collectAsStateWithLifecycle(initialValue = 0L)
    val totalChapters by container.database.readingSessionDao().observeTotalChapters().collectAsStateWithLifecycle(initialValue = 0L)

    var sampleInput by remember { mutableStateOf(AutoFixEngine.DEMO_BROKEN_SAMPLE) }
    var showAfter by remember { mutableStateOf(true) }
    var previewResult by remember { mutableStateOf(AutoFixResult("", com.deathknell.vellumnovel.data.engine.AutoFixReport(), 0)) }
    var runningBatchFix by remember { mutableStateOf(false) }
    var checkingHealth by remember { mutableStateOf(false) }
    var showAddRuleDialog by remember { mutableStateOf(false) }

    // Off-main-thread live playground cleaning
    LaunchedEffect(sampleInput, prefs.autoFixConfig, rules) {
        previewResult = withContext(Dispatchers.Default) {
            AutoFixEngine.cleanChapter(sampleInput, "Chapter 1: The Lantern in the Rain", prefs.autoFixConfig, rules)
        }
    }

    // Streak stays alive if user read today OR yesterday!
    val streakDays = remember(dailyTotals) {
        val activeDates = dailyTotals.map { it.dateIso }.toSet()
        val today = LocalDate.now()
        var d = if (today.toString() in activeDates) today else today.minusDays(1)
        var streak = 0
        while (d.toString() in activeDates) {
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
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Auto-Fix Lab", style = MaterialTheme.typography.displaySmall, maxLines = 1)
            Text(
                "Repair broken text, aliases, source health & reading stats",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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
                            Text(previewResult.cleanedText, fontFamily = FontFamily.Serif, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(14.dp))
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
                        Text(if (runningBatchFix) "Repairing Library…" else "Run Auto-Fix Across Entire Library")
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
                    ToggleRow("Strip Boilerplate", "Gutenberg headers, footers & nav links", cfg.stripBoilerplate, cfg.autoFixEnabled) { v ->
                        scope.launch { container.preferencesStore.updateAutoFixConfig { it.copy(stripBoilerplate = v) } }
                    }
                    ToggleRow("Unwrap Hard Line Breaks", "Reflow 72-column text into paragraphs", cfg.unwrapHardLines, cfg.autoFixEnabled) { v ->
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

        // Custom Replace / Alias Rules Header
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
                            "${if (rule.isRegex) "REGEX" else "TEXT"} · \"${rule.pattern}\" → \"${rule.replacement}\"",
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
                    container.sourceRegistry.allSources.forEach { src ->
                        val h = healthMap[src.meta.id]
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                                HealthDot(h?.status ?: "UNKNOWN")
                                Text(src.meta.displayName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(
                                text = when {
                                    h == null -> "Untested"
                                    h.lastError != null && h.status == "DEGRADED" -> h.lastError.take(20)
                                    else -> "${h.lastLatencyMs} ms"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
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
        Text(value, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
