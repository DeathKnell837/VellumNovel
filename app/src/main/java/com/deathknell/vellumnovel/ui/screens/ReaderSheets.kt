package com.deathknell.vellumnovel.ui.screens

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FindReplace
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.audio.TtsState
import com.deathknell.vellumnovel.data.engine.AutoFixReport
import com.deathknell.vellumnovel.data.engine.DictionaryResult
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.AutoFixConfig
import com.deathknell.vellumnovel.data.local.BookmarkEntity
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.HighlightNoteEntity
import com.deathknell.vellumnovel.data.local.ReaderFontOption
import com.deathknell.vellumnovel.data.local.ReaderTextAlign
import com.deathknell.vellumnovel.data.repository.ChapterSearchHit
import kotlinx.coroutines.launch

/**
 * Docked, NON-SCRIMMED real-time live preview settings panel so the user sees the actual
 * chapter text above updating at 90 Hz while adjusting font, size, spacing, theme, or scroll!
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReaderAppearancePanel(
    prefs: AppPreferences,
    liveFontSize: Float,
    liveLineHeight: Float,
    liveParagraphGap: Float,
    liveMargin: Float,
    liveScrollSpeed: Float,
    readerScheme: ColorScheme,
    onDismiss: () -> Unit,
    onUpdateTheme: (String) -> Unit,
    onUpdateFont: (ReaderFontOption) -> Unit,
    onLiveFontSize: (Float) -> Unit,
    onCommitFontSize: (Float) -> Unit,
    onLiveLineHeight: (Float) -> Unit,
    onCommitLineHeight: (Float) -> Unit,
    onLiveParagraphGap: (Float) -> Unit,
    onCommitParagraphGap: (Float) -> Unit,
    onLiveMargin: (Float) -> Unit,
    onCommitMargin: (Float) -> Unit,
    onLiveScrollSpeed: (Float) -> Unit,
    onCommitScrollSpeed: (Float) -> Unit,
    onUpdateAlign: (ReaderTextAlign) -> Unit,
    onUpdatePaged: (Boolean) -> Unit,
    onUpdateHoldToScroll: (Boolean) -> Unit,
    onUpdateBionic: (Boolean) -> Unit,
    onUpdateVolumeKeys: (Boolean) -> Unit,
    onUpdateKeepScreenOn: (Boolean) -> Unit,
    onResetDefault: () -> Unit,
    modifier: Modifier = Modifier
) {
    var activeTab by remember { mutableIntStateOf(0) }
    val themeChoices = listOf(
        "FOLLOW_APP" to ("App" to Color(0xFF393E4A)),
        "OBSIDIAN_INK" to ("Ink" to Color(0xFF0F1117)),
        "AMOLED_MIDNIGHT" to ("AMOLED" to Color(0xFF000000)),
        "NORDIC_SLATE" to ("Slate" to Color(0xFF1C2128)),
        "VELLUM_PAPER" to ("Paper" to Color(0xFFF8F3EA)),
        "SEPIA_TEA" to ("Sepia" to Color(0xFFF1E5D0)),
        "EINK_DAYLIGHT" to ("E-Ink" to Color(0xFFFFFFFF))
    )

    MaterialTheme(colorScheme = readerScheme) {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(max = 315.dp),
            color = readerScheme.surfaceContainerHigh.copy(alpha = 0.98f),
            contentColor = readerScheme.onSurface,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            shadowElevation = 12.dp,
            border = BorderStroke(0.75.dp, readerScheme.outlineVariant.copy(alpha = 0.7f))
        ) {
            Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TabRow(
                        selectedTabIndex = activeTab,
                        containerColor = Color.Transparent,
                        modifier = Modifier.weight(1f),
                        divider = {}
                    ) {
                        listOf("Text", "Space", "Theme", "Mode").forEachIndexed { idx, label ->
                            Tab(
                                selected = activeTab == idx,
                                onClick = { activeTab = idx },
                                modifier = Modifier.height(40.dp),
                                text = {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (activeTab == idx) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            )
                        }
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close appearance panel", modifier = Modifier.size(20.dp))
                    }
                }
                HorizontalDivider(color = readerScheme.outlineVariant.copy(alpha = 0.5f))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    when (activeTab) {
                        0 -> {
                            LiveSlider(
                                label = "Font Size",
                                formatted = "${liveFontSize.toInt()} sp",
                                value = liveFontSize,
                                range = 11f..30f,
                                onChange = onLiveFontSize,
                                onCommit = onCommitFontSize
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                ReaderFontOption.entries.forEach { f ->
                                    FilterChip(
                                        selected = prefs.readerFont == f,
                                        onClick = { onUpdateFont(f) },
                                        label = {
                                            Text(
                                                text = when (f) {
                                                    ReaderFontOption.SANS -> "Sans"
                                                    ReaderFontOption.SERIF -> "Serif"
                                                    ReaderFontOption.CURSIVE -> "Italic"
                                                    ReaderFontOption.MONO -> "Mono"
                                                    ReaderFontOption.OPEN_SPACED -> "Easy"
                                                },
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        },
                                        modifier = Modifier.height(34.dp)
                                    )
                                }
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilterChip(
                                    selected = prefs.textAlign == ReaderTextAlign.LEFT,
                                    onClick = { onUpdateAlign(ReaderTextAlign.LEFT) },
                                    label = { Text("Left", maxLines = 1, softWrap = false) },
                                    modifier = Modifier.height(34.dp)
                                )
                                FilterChip(
                                    selected = prefs.textAlign == ReaderTextAlign.JUSTIFY,
                                    onClick = { onUpdateAlign(ReaderTextAlign.JUSTIFY) },
                                    label = { Text("Justify", maxLines = 1, softWrap = false) },
                                    modifier = Modifier.height(34.dp)
                                )
                                Spacer(Modifier.weight(1f))
                                FilterChip(
                                    selected = prefs.bionicReading,
                                    onClick = { onUpdateBionic(!prefs.bionicReading) },
                                    label = { Text("Bionic", maxLines = 1, softWrap = false) },
                                    modifier = Modifier.height(34.dp)
                                )
                            }
                        }
                        1 -> {
                            LiveSlider(
                                label = "Line Spacing",
                                formatted = "%.2fx".format(liveLineHeight),
                                value = liveLineHeight,
                                range = 1.15f..2.2f,
                                onChange = onLiveLineHeight,
                                onCommit = onCommitLineHeight
                            )
                            LiveSlider(
                                label = "Paragraph Gap",
                                formatted = "${liveParagraphGap.toInt()} dp",
                                value = liveParagraphGap,
                                range = 2f..32f,
                                onChange = onLiveParagraphGap,
                                onCommit = onCommitParagraphGap
                            )
                            LiveSlider(
                                label = "Side Margins",
                                formatted = "${liveMargin.toInt()} dp",
                                value = liveMargin,
                                range = 6f..42f,
                                onChange = onLiveMargin,
                                onCommit = onCommitMargin
                            )
                            OutlinedButton(
                                onClick = onResetDefault,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth().height(38.dp)
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Reset to QuickNovel Default (14sp · Sans)", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        2 -> {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                themeChoices.forEach { (key, info) ->
                                    val selected = prefs.readerThemeOverride == key
                                    val lightBg = info.second.luminance() > 0.5f
                                    Surface(
                                        color = info.second,
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(
                                            if (selected) 2.5.dp else 1.dp,
                                            if (selected) readerScheme.primary else readerScheme.outline
                                        ),
                                        modifier = Modifier
                                            .height(42.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable { onUpdateTheme(key) }
                                    ) {
                                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 14.dp)) {
                                            Text(
                                                info.first,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (lightBg) Color(0xFF1F1C18) else Color(0xFFF5EFE6),
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                "Tip: Tap anywhere on the chapter text above to close this panel.",
                                style = MaterialTheme.typography.labelSmall,
                                color = readerScheme.onSurfaceVariant
                            )
                        }
                        else -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = !prefs.pagedMode,
                                    onClick = { onUpdatePaged(false) },
                                    label = { Text("Scroll Mode", maxLines = 1, softWrap = false) },
                                    modifier = Modifier.height(34.dp)
                                )
                                FilterChip(
                                    selected = prefs.pagedMode,
                                    onClick = { onUpdatePaged(true) },
                                    label = { Text("Paged Mode", maxLines = 1, softWrap = false) },
                                    modifier = Modifier.height(34.dp)
                                )
                            }
                            ToggleRow("Tap & Hold to Scroll", "Hold on text to smoothly scroll; release to stop", prefs.holdToScroll, onCheckedChange = onUpdateHoldToScroll)
                            LiveSlider(
                                label = "Hold / Auto-Scroll Speed",
                                formatted = "${liveScrollSpeed.toInt()} dp/s",
                                value = liveScrollSpeed,
                                range = 15f..220f,
                                onChange = onLiveScrollSpeed,
                                onCommit = onCommitScrollSpeed
                            )
                            ToggleRow("Volume Key Paging", "Scroll or turn pages with hardware volume keys", prefs.volumeKeyPaging, onCheckedChange = onUpdateVolumeKeys)
                            ToggleRow("Keep Screen On", "Prevent screen timeout while reading", prefs.keepScreenOn, onCheckedChange = onUpdateKeepScreenOn)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveSlider(
    label: String,
    formatted: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onCommit: (Float) -> Unit
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(formatted, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            onValueChangeFinished = { onCommit(value.coerceIn(range.start, range.endInclusive)) },
            valueRange = range,
            modifier = Modifier.height(30.dp)
        )
    }
}

@Composable
fun ReaderAutoFixSheet(
    config: AutoFixConfig,
    report: AutoFixReport,
    readerScheme: ColorScheme,
    onDismiss: () -> Unit,
    onUpdateConfig: ((AutoFixConfig) -> AutoFixConfig) -> Unit
) {
    MaterialTheme(colorScheme = readerScheme) {
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            containerColor = readerScheme.surfaceContainerHigh,
            contentColor = readerScheme.onSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, tint = readerScheme.primary)
                    Text("Live Auto-Fix Inspector", style = MaterialTheme.typography.headlineSmall)
                }
                Surface(color = readerScheme.primaryContainer.copy(alpha = 0.6f), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        report.summaryLine(),
                        style = MaterialTheme.typography.labelLarge,
                        color = readerScheme.onPrimaryContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
                ToggleRow("Enable Auto-Fix", "Master switch for live cleaning pipeline", config.autoFixEnabled) { v -> onUpdateConfig { it.copy(autoFixEnabled = v) } }
                val subEnabled = config.autoFixEnabled
                Column(modifier = Modifier.alpha(if (subEnabled) 1f else 0.45f)) {
                    ToggleRow("Repair Mojibake & Stealth Chars", "Fix broken UTF-8 quotes, dashes & invisible spaces", config.fixMojibake, enabled = subEnabled) { v -> onUpdateConfig { it.copy(fixMojibake = v) } }
                    ToggleRow("Strip Boilerplate", "Remove site headers/footers & nav links", config.stripBoilerplate, enabled = subEnabled) { v -> onUpdateConfig { it.copy(stripBoilerplate = v) } }
                    ToggleRow("Unwrap Hard Line Breaks", "Join 72-column wrapped text into flowing paragraphs", config.unwrapHardLines, enabled = subEnabled) { v -> onUpdateConfig { it.copy(unwrapHardLines = v) } }
                    ToggleRow("Smart Typography Polish", "Em-dashes, ellipses & punctuation spacing", config.polishTypography, enabled = subEnabled) { v -> onUpdateConfig { it.copy(polishTypography = v) } }
                    ToggleRow("Remove Duplicate Title", "Strip repeated chapter heading at top", config.removeDuplicateTitle, enabled = subEnabled) { v -> onUpdateConfig { it.copy(removeDuplicateTitle = v) } }
                    ToggleRow("Apply Replace Rules", "Run your custom character aliases & regex rules", config.applyReplaceRules, enabled = subEnabled) { v -> onUpdateConfig { it.copy(applyReplaceRules = v) } }
                }
            }
        }
    }
}

@Composable
fun ReaderContentsSheet(
    chapters: List<ChapterEntity>,
    bookmarks: List<BookmarkEntity>,
    highlights: List<HighlightNoteEntity>,
    currentChapterIndex: Int,
    readerScheme: ColorScheme,
    onJump: (chapterIndex: Int, paragraphIndex: Int) -> Unit,
    onDeleteBookmark: (BookmarkEntity) -> Unit,
    onDeleteHighlight: (HighlightNoteEntity) -> Unit,
    onSearch: suspend (String) -> List<ChapterSearchHit>,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    var searchQ by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<ChapterSearchHit>>(emptyList()) }
    var searchedOnce by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }

    val tocState = rememberLazyListState()
    LaunchedEffect(tab, currentChapterIndex, chapters.size) {
        if (tab == 0 && chapters.isNotEmpty()) {
            val pos = chapters.indexOfFirst { it.chapterIndex == currentChapterIndex }.coerceAtLeast(0)
            tocState.scrollToItem((pos - 3).coerceAtLeast(0))
        }
    }

    MaterialTheme(colorScheme = readerScheme) {
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            containerColor = readerScheme.surfaceContainerHigh,
            contentColor = readerScheme.onSurface
        ) {
            Column(modifier = Modifier.fillMaxWidth().heightIn(min = 320.dp, max = 520.dp).navigationBarsPadding().imePadding()) {
                TabRow(selectedTabIndex = tab, containerColor = readerScheme.surfaceContainerHigh) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("TOC (${chapters.size})", maxLines = 1, softWrap = false) })
                    Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Marks (${bookmarks.size + highlights.size})", maxLines = 1, softWrap = false) })
                    Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Search", maxLines = 1, softWrap = false) })
                }
                when (tab) {
                    0 -> LazyColumn(state = tocState, contentPadding = PaddingValues(16.dp)) {
                        items(chapters, key = { it.id }) { ch ->
                            val active = ch.chapterIndex == currentChapterIndex
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (active) readerScheme.primaryContainer.copy(alpha = 0.55f) else Color.Transparent)
                                    .clickable { onJump(ch.chapterIndex, 0); onDismiss() }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.MenuBook, contentDescription = null, modifier = Modifier.size(16.dp), tint = readerScheme.primary)
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    ch.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                    1 -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(bookmarks, key = { "bm_${it.id}" }) { bm ->
                            Surface(
                                color = readerScheme.surfaceContainer,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().clickable { onJump(bm.chapterIndex, bm.paragraphIndex); onDismiss() }
                            ) {
                                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Bookmark, contentDescription = null, tint = readerScheme.primary)
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(bm.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(bm.excerpt, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, color = readerScheme.onSurfaceVariant)
                                    }
                                    IconButton(onClick = { onDeleteBookmark(bm) }) { Icon(Icons.Rounded.Delete, contentDescription = "Delete") }
                                }
                            }
                        }
                        items(highlights, key = { "hl_${it.id}" }) { hl ->
                            val accent = runCatching { Color(android.graphics.Color.parseColor(hl.colorHex)) }.getOrDefault(readerScheme.primary)
                            Surface(
                                color = accent.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().clickable { onJump(hl.chapterIndex, hl.paragraphIndex); onDismiss() }
                            ) {
                                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                                    Box(modifier = Modifier.width(4.dp).height(42.dp).clip(CircleShape).background(accent))
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("“${hl.quoteText}”", style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        if (hl.noteText.isNotBlank()) Text("Note: ${hl.noteText}", style = MaterialTheme.typography.labelSmall, color = readerScheme.primary)
                                    }
                                    IconButton(onClick = { onDeleteHighlight(hl) }) { Icon(Icons.Rounded.Delete, contentDescription = "Delete") }
                                }
                            }
                        }
                        if (bookmarks.isEmpty() && highlights.isEmpty()) {
                            item {
                                Text(
                                    "Use Passage Tools (or long-press when Hold-to-Scroll is off) to highlight or add a note.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = readerScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        }
                    }
                    else -> Column(modifier = Modifier.padding(16.dp)) {
                        val runSearch: () -> Unit = {
                            if (searchQ.trim().length >= 2) {
                                scope.launch {
                                    searching = true
                                    searchedOnce = true
                                    hits = onSearch(searchQ)
                                    searching = false
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = searchQ,
                                onValueChange = { searchQ = it },
                                placeholder = { Text("Search entire book…") },
                                singleLine = true,
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                trailingIcon = {
                                    if (searchQ.isNotEmpty()) IconButton(onClick = { searchQ = ""; hits = emptyList(); searchedOnce = false }) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Clear")
                                    }
                                },
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                                modifier = Modifier.weight(1f)
                            )
                            Button(onClick = runSearch) { Text("Find") }
                        }
                        Spacer(Modifier.height(10.dp))
                        if (searching) CircularProgressIndicator(modifier = Modifier.size(22.dp))
                        else if (searchedOnce && hits.isEmpty()) {
                            Text("No matches found for \"$searchQ\".", style = MaterialTheme.typography.bodyMedium, color = readerScheme.onSurfaceVariant)
                        }
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(hits, key = { "${it.chapterIndex}_${it.paragraphIndex}_${it.snippet.hashCode()}" }) { hit ->
                                Surface(
                                    color = readerScheme.surfaceContainer,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth().clickable { onJump(hit.chapterIndex, hit.paragraphIndex); onDismiss() }
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(hit.chapterTitle, style = MaterialTheme.typography.labelLarge, color = readerScheme.primary)
                                        Text(hit.snippet, style = MaterialTheme.typography.bodySmall, maxLines = 3)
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReaderTtsSheet(
    ttsState: TtsState,
    readerScheme: ColorScheme,
    activeSleepMinutes: Int,
    onSpeedChange: (Float) -> Unit,
    onPitchChange: (Float) -> Unit,
    onVoiceChange: (String) -> Unit,
    onSleepTimer: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    MaterialTheme(colorScheme = readerScheme) {
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            containerColor = readerScheme.surfaceContainerHigh,
            contentColor = readerScheme.onSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Read-Aloud (TTS) Settings", style = MaterialTheme.typography.headlineSmall)
                DeferredSlider("Speech Speed", { "%.2fx".format(it) }, ttsState.speed, 0.5f..2.5f, onSpeedChange)
                DeferredSlider("Voice Pitch", { "%.2f".format(it) }, ttsState.pitch, 0.5f..1.8f, onPitchChange)
                Text("Sleep Timer", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "Off", 10 to "10m", 20 to "20m", 30 to "30m", 60 to "60m").forEach { (mins, lbl) ->
                        FilterChip(
                            selected = activeSleepMinutes == mins,
                            onClick = { onSleepTimer(mins) },
                            label = { Text(lbl) }
                        )
                    }
                }
                if (ttsState.sleepTimerRemainingSec > 0) {
                    Text(
                        "Timer active: ${ttsState.sleepTimerRemainingSec / 60}:${(ttsState.sleepTimerRemainingSec % 60).toString().padStart(2, '0')} remaining",
                        style = MaterialTheme.typography.labelMedium,
                        color = readerScheme.primary
                    )
                }
                if (ttsState.availableVoices.isNotEmpty()) {
                    Text("Voice (${ttsState.availableVoices.size})", style = MaterialTheme.typography.labelLarge)
                    LazyColumn(modifier = Modifier.fillMaxWidth().height(150.dp)) {
                        items(ttsState.availableVoices, key = { it }) { v ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onVoiceChange(v) }
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(v, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                if (v == ttsState.selectedVoiceName) {
                                    Spacer(Modifier.width(8.dp))
                                    Text("Active", style = MaterialTheme.typography.labelSmall, color = readerScheme.primary, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ParagraphActionSheet(
    paragraph: String,
    readerScheme: ColorScheme,
    dictionaryResult: DictionaryResult?,
    dictionaryLoading: Boolean,
    dictionaryError: String?,
    onLookupWord: (String) -> Unit,
    onHighlight: (colorHex: String, note: String) -> Unit,
    onBookmark: () -> Unit,
    onCopy: () -> Unit,
    onShareQuote: () -> Unit,
    onReadFromHere: () -> Unit,
    onAddQuickReplaceRule: (find: String, replace: String) -> Unit,
    onDismiss: () -> Unit
) {
    var note by remember { mutableStateOf("") }
    var selectedColor by remember { mutableStateOf("#E8B86D") }
    var lookupWord by remember { mutableStateOf("") }
    var aliasFind by remember { mutableStateOf("") }
    var showQuickRule by remember { mutableStateOf(false) }
    var replaceTo by remember { mutableStateOf("") }
    val colors = listOf("#E8B86D", "#7EC8A7", "#9CB6D9", "#EA8A9E")

    MaterialTheme(colorScheme = readerScheme) {
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            containerColor = readerScheme.surfaceContainerHigh,
            contentColor = readerScheme.onSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Passage Tools", style = MaterialTheme.typography.headlineSmall)
                    IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, contentDescription = "Close") }
                }
                Text("“${paragraph.take(160)}${if (paragraph.length > 160) "…" else ""}”", style = MaterialTheme.typography.bodySmall, color = readerScheme.onSurfaceVariant)

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    colors.forEachIndexed { idx, hex ->
                        val c = Color(android.graphics.Color.parseColor(hex))
                        val isSel = selectedColor == hex
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .clickable { selectedColor = hex }
                                .semantics { contentDescription = "Highlight color ${idx + 1}" },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(c),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isSel) {
                                    Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(Color(0xFF1A1610)))
                                }
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Attach note (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(onClick = { onHighlight(selectedColor, note.trim()); onDismiss() }) { Text("Highlight") }
                    TextButton(onClick = { onBookmark(); onDismiss() }) { Text("Bookmark") }
                    TextButton(onClick = { onCopy(); onDismiss() }) { Text("Copy") }
                    TextButton(onClick = { onShareQuote(); onDismiss() }) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Share")
                    }
                    TextButton(onClick = { onReadFromHere(); onDismiss() }) {
                        Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Read Here")
                    }
                    TextButton(onClick = { showQuickRule = !showQuickRule }) {
                        Icon(Icons.Rounded.FindReplace, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Alias Rule")
                    }
                }

                if (showQuickRule) {
                    Surface(color = readerScheme.surfaceContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Quick Fix / Rename Word in Book", style = MaterialTheme.typography.titleSmall)
                            OutlinedTextField(value = aliasFind, onValueChange = { aliasFind = it }, label = { Text("Find word / name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = replaceTo, onValueChange = { replaceTo = it }, label = { Text("Replace with") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Button(
                                onClick = {
                                    if (aliasFind.isNotBlank()) {
                                        onAddQuickReplaceRule(aliasFind.trim(), replaceTo)
                                        onDismiss()
                                    }
                                },
                                enabled = aliasFind.isNotBlank()
                            ) { Text("Save Auto-Fix Rule") }
                        }
                    }
                }

                HorizontalDivider()
                Text("Instant Dictionary", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = lookupWord,
                        onValueChange = { lookupWord = it },
                        placeholder = { Text("Enter word…") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = { onLookupWord(lookupWord) }, enabled = lookupWord.trim().length >= 2) { Text("Define") }
                }
                val sampleWords = remember(paragraph) {
                    Regex("[\\p{L}'’-]{5,}").findAll(paragraph).map { it.value }.distinct().take(6).toList()
                }
                if (sampleWords.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        sampleWords.forEach { w ->
                            FilterChip(selected = false, onClick = { lookupWord = w; onLookupWord(w) }, label = { Text(w) })
                        }
                    }
                }
                if (dictionaryLoading) CircularProgressIndicator(modifier = Modifier.size(20.dp))
                dictionaryError?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = readerScheme.error) }
                dictionaryResult?.let { res ->
                    Surface(color = readerScheme.surfaceContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("${res.word} ${res.phonetic}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            if (res.partOfSpeech.isNotBlank()) Text(res.partOfSpeech, style = MaterialTheme.typography.labelSmall, color = readerScheme.primary)
                            Spacer(Modifier.height(4.dp))
                            Text(res.definition, style = MaterialTheme.typography.bodySmall)
                            if (res.example.isNotBlank()) Text("Example: “${res.example}”", style = MaterialTheme.typography.labelSmall, color = readerScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeferredSlider(
    label: String,
    format: (Float) -> String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onCommit: (Float) -> Unit
) {
    var local by remember(value) { mutableFloatStateOf(value) }
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text(format(local), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = local,
            onValueChange = { local = it },
            onValueChangeFinished = { onCommit(local) },
            valueRange = range
        )
    }
}

@Composable
fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}
