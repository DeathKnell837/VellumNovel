package com.deathknell.vellumnovel.ui.screens

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.view.KeyEvent
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.NavigateBefore
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Highlight
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.engine.AutoFixReport
import com.deathknell.vellumnovel.data.engine.DictionaryResult
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.AppThemeMode
import com.deathknell.vellumnovel.data.local.ReaderFontOption
import com.deathknell.vellumnovel.data.local.ReaderTextAlign
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import com.deathknell.vellumnovel.data.network.BrowserCheckRequiredException
import com.deathknell.vellumnovel.ui.components.SourceBrowserDialog
import com.deathknell.vellumnovel.ui.theme.colorSchemeFor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private data class PagedSlice(val globalParagraphIndex: Int, val text: String)

@OptIn(kotlinx.coroutines.FlowPreview::class)
@Composable
fun ReaderScreen(
    container: AppContainer,
    novelId: String,
    initialChapterIndex: Int,
    onBack: () -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val textMeasurer = rememberTextMeasurer()

    val prefs by container.preferencesStore.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferences())
    val chapters by container.database.chapterDao().observeChapters(novelId).collectAsStateWithLifecycle(initialValue = emptyList())
    val bookmarks by container.database.bookmarkDao().observeByNovel(novelId).collectAsStateWithLifecycle(initialValue = emptyList())
    val highlights by container.database.highlightDao().observeByNovel(novelId).collectAsStateWithLifecycle(initialValue = emptyList())
    val ttsState by container.ttsController.state.collectAsStateWithLifecycle()

    var currentChapterIndex by remember(novelId, initialChapterIndex) { mutableIntStateOf(initialChapterIndex) }
    var loadedChapterIndex by remember(novelId) { mutableIntStateOf(-1) }
    var pendingRestoreParagraph by remember(novelId) { mutableStateOf<Int?>(null) }
    var chapterTitle by remember { mutableStateOf("Loading…") }
    var chapterId by remember { mutableStateOf("") }
    var displayText by remember { mutableStateOf("") }
    var autoFixReport by remember { mutableStateOf(AutoFixReport()) }
    var wordCount by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var browserCheckTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showBrowserDialog by remember { mutableStateOf(false) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var autoAdvanceTts by remember { mutableStateOf(false) }

    var showHud by remember { mutableStateOf(false) }
    var showAppearancePanel by remember { mutableStateOf(false) }
    var showAutoFixSheet by remember { mutableStateOf(false) }
    var showContentsSheet by remember { mutableStateOf(false) }
    var showTtsSheet by remember { mutableStateOf(false) }
    var selectParagraphMode by remember { mutableStateOf(false) }
    var activeSleepMinutes by remember { mutableIntStateOf(0) }

    // Live-preview typography state (updates text INSTANTLY every drag frame!)
    var liveFontSize by remember { mutableFloatStateOf(prefs.fontSizeSp) }
    var liveLineHeight by remember { mutableFloatStateOf(prefs.lineHeightMultiplier) }
    var liveParagraphGap by remember { mutableFloatStateOf(prefs.paragraphSpacingDp) }
    var liveMargin by remember { mutableFloatStateOf(prefs.horizontalMarginDp) }
    var liveScrollSpeed by remember { mutableFloatStateOf(prefs.autoScrollSpeed) }

    LaunchedEffect(prefs.isLoaded, prefs.fontSizeSp) {
        if (!showAppearancePanel) liveFontSize = prefs.fontSizeSp
    }
    LaunchedEffect(prefs.isLoaded, prefs.lineHeightMultiplier) {
        if (!showAppearancePanel) liveLineHeight = prefs.lineHeightMultiplier
    }
    LaunchedEffect(prefs.isLoaded, prefs.paragraphSpacingDp) {
        if (!showAppearancePanel) liveParagraphGap = prefs.paragraphSpacingDp
    }
    LaunchedEffect(prefs.isLoaded, prefs.horizontalMarginDp) {
        if (!showAppearancePanel) liveMargin = prefs.horizontalMarginDp
    }
    LaunchedEffect(prefs.isLoaded, prefs.autoScrollSpeed) {
        if (!showAppearancePanel) liveScrollSpeed = prefs.autoScrollSpeed
    }

    // Hold-to-scroll & Teleprompter auto-scroll state (90Hz-safe withFrameNanos)
    var isHoldScrolling by remember { mutableStateOf(false) }
    var autoScrolling by remember { mutableStateOf(false) }
    var autoScrollPausedByTouch by remember { mutableStateOf(false) }
    var speedPillExpanded by remember { mutableStateOf(true) }
    var lastSpeedTouchMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // Left-edge brightness & Extra-Dim overlay (-0.72f..1.0f where <0 = black scrim alpha!)
    var brightnessLevel by remember { mutableFloatStateOf(Float.NaN) }
    var showBrightnessHud by remember { mutableStateOf(false) }
    var brightnessLastTouchMs by remember { mutableLongStateOf(0L) }

    // Checkpoint undo when scrubbing chapter progress
    var checkpointParagraph by remember { mutableStateOf<Int?>(null) }
    var scrubberValue by remember { mutableFloatStateOf(0f) }
    var userScrubbing by remember { mutableStateOf(false) }
    var ttsAutoFollow by remember { mutableStateOf(true) }

    // Clock & Battery BroadcastReceiver (zero polling!)
    var clockText by remember { mutableStateOf(SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())) }
    var batteryPct by remember { mutableIntStateOf(100) }

    var sessionStartMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var totalSessionWords by remember { mutableIntStateOf(0) }

    var activeParagraph by remember { mutableStateOf<Pair<Int, String>?>(null) }
    var dictResult by remember { mutableStateOf<DictionaryResult?>(null) }
    var dictLoading by remember { mutableStateOf(false) }
    var dictError by remember { mutableStateOf<String?>(null) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }

    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }
    val isUserDraggingList by listState.interactionSource.collectIsDraggedAsState()

    val readerScheme = remember(prefs.readerThemeOverride, prefs.themeMode, prefs.dynamicColor) {
        when (prefs.readerThemeOverride) {
            "OBSIDIAN_INK" -> colorSchemeFor(AppThemeMode.OBSIDIAN_INK)
            "AMOLED_MIDNIGHT" -> colorSchemeFor(AppThemeMode.AMOLED_MIDNIGHT)
            "NORDIC_SLATE" -> colorSchemeFor(AppThemeMode.NORDIC_SLATE)
            "VELLUM_PAPER" -> colorSchemeFor(AppThemeMode.VELLUM_PAPER)
            "SEPIA_TEA" -> colorSchemeFor(AppThemeMode.SEPIA_TEA)
            "EINK_DAYLIGHT" -> colorSchemeFor(AppThemeMode.EINK_DAYLIGHT)
            else -> colorSchemeFor(prefs.themeMode)
        }
    }
    val isReaderDark = readerScheme.background.luminance() < 0.5f

    val fontFamily = remember(prefs.readerFont) {
        when (prefs.readerFont) {
            ReaderFontOption.SERIF -> FontFamily.Serif
            ReaderFontOption.SANS -> FontFamily.SansSerif
            ReaderFontOption.CURSIVE -> FontFamily.Serif
            ReaderFontOption.MONO -> FontFamily.Monospace
            ReaderFontOption.OPEN_SPACED -> FontFamily.SansSerif
        }
    }
    val fontStyle = if (prefs.readerFont == ReaderFontOption.CURSIVE) FontStyle.Italic else FontStyle.Normal
    val letterSpacing = if (prefs.readerFont == ReaderFontOption.OPEN_SPACED) 0.55.sp else 0.08.sp

    val bodyTextStyle = remember(
        fontFamily, fontStyle, liveFontSize, liveLineHeight, letterSpacing, prefs.textAlign, readerScheme.onBackground
    ) {
        TextStyle(
            fontFamily = fontFamily,
            fontStyle = fontStyle,
            fontSize = liveFontSize.sp,
            lineHeight = (liveFontSize * liveLineHeight).sp,
            letterSpacing = letterSpacing,
            color = readerScheme.onBackground,
            textAlign = if (prefs.textAlign == ReaderTextAlign.JUSTIFY) TextAlign.Justify else TextAlign.Start,
            hyphens = if (prefs.textAlign == ReaderTextAlign.JUSTIFY) Hyphens.Auto else Hyphens.None,
            lineBreak = LineBreak.Paragraph
        )
    }

    // Immersive system bars synced with HUD & Reader dark/light contrast
    DisposableEffect(showHud, showAppearancePanel, isReaderDark) {
        val window = (context as? Activity)?.window
        if (window != null) {
            val ctrl = WindowCompat.getInsetsController(window, view)
            ctrl.isAppearanceLightStatusBars = !isReaderDark
            ctrl.isAppearanceLightNavigationBars = !isReaderDark
            ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (showHud || showAppearancePanel) ctrl.show(WindowInsetsCompat.Type.systemBars())
            else ctrl.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { }
    }

    DisposableEffect(prefs.keepScreenOn) {
        val window = (context as? Activity)?.window
        if (prefs.keepScreenOn) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    DisposableEffect(Unit) {
        val timeFilter = IntentFilter(Intent.ACTION_TIME_TICK)
        val batteryFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val timeReceiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                clockText = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
            }
        }
        val batteryReceiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                val lvl = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
                if (lvl >= 0 && scale > 0) batteryPct = (lvl * 100) / scale
            }
        }
        runCatching { context.registerReceiver(timeReceiver, timeFilter) }
        runCatching { context.registerReceiver(batteryReceiver, batteryFilter) }
        onDispose {
            runCatching { context.unregisterReceiver(timeReceiver) }
            runCatching { context.unregisterReceiver(batteryReceiver) }
            (context as? Activity)?.window?.let { w ->
                val lp = w.attributes
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                w.attributes = lp
                WindowCompat.getInsetsController(w, view).show(WindowInsetsCompat.Type.systemBars())
            }
            val elapsedSec = ((System.currentTimeMillis() - sessionStartMs) / 1000L).coerceAtLeast(0L)
            val estWords = ((elapsedSec / 60f) * 220f).toInt().coerceAtMost(totalSessionWords.coerceAtLeast(50))
            container.appScope.launch {
                container.readerRepository.logReadingSession(novelId, elapsedSec, estWords, if (elapsedSec > 90L) 1 else 0)
            }
            container.ttsController.stop()
        }
    }

    LaunchedEffect(brightnessLevel) {
        if (!brightnessLevel.isNaN()) {
            (context as? Activity)?.window?.let { w ->
                val lp = w.attributes
                lp.screenBrightness = brightnessLevel.coerceIn(0.01f, 1.0f)
                w.attributes = lp
            }
        }
    }

    LaunchedEffect(brightnessLastTouchMs, showBrightnessHud) {
        if (showBrightnessHud) {
            delay(900L)
            showBrightnessHud = false
        }
    }

    LaunchedEffect(lastSpeedTouchMs, autoScrolling) {
        if (autoScrolling) {
            speedPillExpanded = true
            delay(3000L)
            speedPillExpanded = false
        }
    }

    // Load chapter content (spinner when switching chapters, seamless live refresh on Auto-Fix toggle)
    LaunchedEffect(novelId, currentChapterIndex, prefs.autoFixConfig, reloadNonce) {
        val switchingChapter = loadedChapterIndex != currentChapterIndex
        if (switchingChapter || displayText.isEmpty()) loading = true
        loadError = null
        browserCheckTarget = null

        val res = container.readerRepository.loadChapter(novelId, currentChapterIndex, prefs.autoFixConfig)
        res.onSuccess { loaded ->
            val savedNovel = container.database.novelDao().getById(novelId)
            chapterId = loaded.chapter.id
            chapterTitle = loaded.chapter.title
            displayText = loaded.displayText
            autoFixReport = loaded.report
            wordCount = loaded.wordCount
            totalSessionWords += loaded.wordCount
            val isFirstChapterLoad = loadedChapterIndex == -1
            loadedChapterIndex = loaded.chapter.chapterIndex

            val restoreIdx = pendingRestoreParagraph
                ?: if (isFirstChapterLoad && savedNovel?.lastReadChapterIndex == loaded.chapter.chapterIndex) {
                    savedNovel.lastReadParagraphIndex
                } else 0
            pendingRestoreParagraph = null
            loading = false

            container.readerRepository.saveProgress(novelId, loaded.chapter.id, loaded.chapter.chapterIndex, restoreIdx, markRead = true)

            if (autoAdvanceTts && loaded.displayText.isNotBlank()) {
                autoAdvanceTts = false
                applyTtsPrefs(container, prefs)
                container.ttsController.startReading(loaded.displayText, 0) {
                    if (currentChapterIndex < chapters.lastIndex) {
                        autoAdvanceTts = true
                        currentChapterIndex++
                    }
                }
            }

            val paraCount = loaded.displayText.split(Regex("\\n\\s*\\n+")).count { it.isNotBlank() }
            if (!prefs.pagedMode) {
                // +1 accounts for the chapter header item at index 0
                val targetItem = if (restoreIdx > 0) (restoreIdx + 1).coerceIn(0, paraCount) else 0
                if (switchingChapter || restoreIdx > 0) {
                    listState.requestScrollToItem(targetItem)
                }
            }
        }.onFailure { e ->
            loadError = e.message ?: "Failed to load chapter"
            if (e is BrowserCheckRequiredException) {
                browserCheckTarget = e.targetUrl to e.sourceName
            }
            loading = false
        }
    }

    val paragraphs = remember(displayText) {
        displayText.split(Regex("\\n\\s*\\n+")).map { it.trim() }.filter { it.isNotEmpty() }
    }

    // Debounced scroll position persistence (resumes right where you stopped!)
    LaunchedEffect(chapterId, prefs.pagedMode, loadedChapterIndex) {
        if (chapterId.isEmpty() || prefs.pagedMode || loadedChapterIndex != currentChapterIndex) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .debounce(650L)
            .collect { idx ->
                val pIdx = (idx - 1).coerceAtLeast(0)
                container.readerRepository.saveProgress(novelId, chapterId, currentChapterIndex, pIdx, markRead = false)
            }
    }

    LaunchedEffect(isUserDraggingList) {
        if (isUserDraggingList && ttsState.isPlaying) ttsAutoFollow = false
        if (isUserDraggingList && autoScrolling) autoScrollPausedByTouch = true
        else if (!isUserDraggingList && autoScrollPausedByTouch) {
            delay(350L)
            autoScrollPausedByTouch = false
        }
    }

    // 90 Hz / 120 Hz smooth Hold-to-Scroll & Teleprompter Auto-Scroll via withFrameNanos!
    val scrollingActive = !prefs.pagedMode && (isHoldScrolling || (autoScrolling && !autoScrollPausedByTouch))
    LaunchedEffect(scrollingActive, liveScrollSpeed) {
        if (scrollingActive) {
            var lastNanos = withFrameNanos { it }
            while (scrollingActive) {
                val now = withFrameNanos { it }
                val dtSec = ((now - lastNanos) / 1_000_000_000f).coerceAtMost(0.05f)
                lastNanos = now
                val deltaPx = with(density) { liveScrollSpeed.dp.toPx() } * dtSec
                val consumed = listState.scrollBy(deltaPx)
                if (consumed < deltaPx * 0.1f && !listState.canScrollForward) {
                    autoScrolling = false
                    isHoldScrolling = false
                    break
                }
            }
        }
    }

    val chapterHighlights = remember(highlights, currentChapterIndex) {
        highlights.filter { it.chapterIndex == currentChapterIndex }.associateBy { it.paragraphIndex }
    }

    val renderedParagraphs = remember(paragraphs, prefs.bionicReading, readerScheme.onBackground) {
        if (prefs.bionicReading) paragraphs.map { formatBionic(it, readerScheme.onBackground) }
        else paragraphs.map { AnnotatedString(it) }
    }

    val activeTtsParagraphIndex = remember(ttsState.isPlaying, ttsState.currentSentenceText, paragraphs) {
        if (!ttsState.isPlaying || ttsState.currentSentenceText.length < 4) -1
        else paragraphs.indexOfFirst { it.contains(ttsState.currentSentenceText.take(40)) }
    }

    // Skip expensive TextMeasurer pagination completely when in Scroll Mode!
    val effectiveMarginDp = liveMargin.coerceIn(6f, 42f)
    val pages: List<List<PagedSlice>> = remember(
        prefs.pagedMode, paragraphs, viewportSize, bodyTextStyle, liveParagraphGap, effectiveMarginDp
    ) {
        if (!prefs.pagedMode || viewportSize.width <= 0 || viewportSize.height <= 0 || paragraphs.isEmpty()) {
            listOf(emptyList())
        } else {
            val horizPx = with(density) { (effectiveMarginDp * 2f).dp.toPx().toInt() }
            val maxW = (viewportSize.width - horizPx).coerceAtLeast(200).coerceAtMost(with(density) { 680.dp.toPx().toInt() })
            val vertChromePx = with(density) { 92.dp.toPx().toInt() }
            val maxH = (viewportSize.height - vertChromePx).coerceAtLeast(220)
            val gapPx = with(density) { liveParagraphGap.dp.toPx().toInt() }

            val out = mutableListOf<List<PagedSlice>>()
            var curPage = mutableListOf<PagedSlice>()
            var usedH = 0

            for (pIdx in paragraphs.indices) {
                var remaining = paragraphs[pIdx]
                while (remaining.isNotEmpty()) {
                    val avail = maxH - usedH
                    val layout = runCatching {
                        textMeasurer.measure(
                            text = remaining,
                            style = bodyTextStyle,
                            constraints = Constraints(maxWidth = maxW)
                        )
                    }.getOrNull() ?: break

                    if (layout.size.height <= avail) {
                        curPage.add(PagedSlice(pIdx, remaining))
                        usedH += layout.size.height + gapPx
                        remaining = ""
                    } else {
                        var fittingLines = 0
                        for (l in 0 until layout.lineCount) {
                            if (layout.getLineBottom(l) <= avail) fittingLines++ else break
                        }
                        if (fittingLines == 0) {
                            if (curPage.isNotEmpty()) {
                                out.add(curPage)
                                curPage = mutableListOf()
                                usedH = 0
                                continue
                            } else {
                                fittingLines = 1
                            }
                        }
                        val rawCut = layout.getLineEnd(fittingLines - 1, visibleEnd = true).coerceIn(1, remaining.length)
                        val cleanCut = if (rawCut < remaining.length) {
                            val minCut = (rawCut * 0.72f).toInt()
                            val breakIdx = remaining.lastIndexOf(' ', rawCut)
                            if (breakIdx > minCut) breakIdx else rawCut
                        } else rawCut
                        curPage.add(PagedSlice(pIdx, remaining.substring(0, cleanCut).trim()))
                        remaining = remaining.substring(cleanCut).trim()
                        out.add(curPage)
                        curPage = mutableListOf()
                        usedH = 0
                    }
                }
            }
            if (curPage.isNotEmpty()) out.add(curPage)
            if (out.isEmpty()) listOf(emptyList()) else out
        }
    }

    val totalPagerPages = pages.size + 1
    val pagerState = rememberPagerState(pageCount = { totalPagerPages })

    LaunchedEffect(currentChapterIndex, prefs.pagedMode) {
        if (prefs.pagedMode) pagerState.scrollToPage(0)
    }

    LaunchedEffect(activeTtsParagraphIndex, ttsAutoFollow) {
        if (activeTtsParagraphIndex >= 0 && ttsAutoFollow && ttsState.isPlaying) {
            if (prefs.pagedMode) {
                val targetPage = pages.indexOfFirst { page -> page.any { it.globalParagraphIndex == activeTtsParagraphIndex } }
                if (targetPage >= 0 && targetPage != pagerState.currentPage) {
                    pagerState.animateScrollToPage(targetPage)
                }
            } else {
                listState.animateScrollToItem((activeTtsParagraphIndex + 1).coerceAtLeast(0), scrollOffset = -180)
            }
        }
    }

    val totalChapters = chapters.size.coerceAtLeast(1)
    val chProgress = remember(prefs.pagedMode, pagerState.currentPage, pages.size, listState.firstVisibleItemIndex, paragraphs.size) {
        if (prefs.pagedMode) {
            ((pagerState.currentPage + 1).toFloat() / pages.size.coerceAtLeast(1)).coerceIn(0f, 1f)
        } else {
            val total = paragraphs.size.coerceAtLeast(1)
            ((listState.firstVisibleItemIndex - 1).coerceAtLeast(0).toFloat() / total).coerceIn(0f, 1f)
        }
    }
    LaunchedEffect(chProgress) {
        if (!userScrubbing) scrubberValue = chProgress
    }

    val bookPct = remember(currentChapterIndex, chProgress, totalChapters) {
        (((currentChapterIndex + chProgress) / totalChapters) * 100f).coerceIn(0f, 100f)
    }

    val jumpToChapter: (Int, Int) -> Unit = { idx, pIdx ->
        container.ttsController.stop()
        autoScrolling = false
        isHoldScrolling = false
        pendingRestoreParagraph = pIdx
        currentChapterIndex = idx.coerceIn(0, (totalChapters - 1).coerceAtLeast(0))
        if (!prefs.pagedMode && idx == loadedChapterIndex) {
            scope.launch { listState.scrollToItem((pIdx + 1).coerceIn(0, paragraphs.size)) }
        }
    }

    val extraDimAlpha = if (!brightnessLevel.isNaN() && brightnessLevel < 0f) (-brightnessLevel).coerceIn(0f, 0.72f) else 0f

    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(readerScheme.background)
            .onSizeChanged { viewportSize = it }
            .focusRequester(focusRequester)
            .focusable()
            .onKeyEvent { keyEvent ->
                if (!prefs.volumeKeyPaging || ttsState.isPlaying || keyEvent.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onKeyEvent false
                val scrollPx = viewportSize.height * 0.80f
                when (keyEvent.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_VOLUME_DOWN -> {
                        scope.launch {
                            if (prefs.pagedMode) pagerState.animateScrollToPage((pagerState.currentPage + 1).coerceAtMost(totalPagerPages - 1))
                            else listState.scrollBy(scrollPx)
                        }
                        true
                    }
                    KeyEvent.KEYCODE_VOLUME_UP -> {
                        scope.launch {
                            if (prefs.pagedMode) pagerState.animateScrollToPage((pagerState.currentPage - 1).coerceAtLeast(0))
                            else listState.scrollBy(-scrollPx)
                        }
                        true
                    }
                    else -> false
                }
            }
            // Left-edge vertical brightness swipe
            .pointerInput(Unit) {
                val edgeWidthPx = 42.dp.toPx()
                val touchSlop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    if (down.position.x > edgeWidthPx || down.position.y < h * 0.14f || down.position.y > h * 0.86f) {
                        return@awaitEachGesture
                    }
                    var draggingBrightness = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        if (!change.pressed) break
                        val delta = change.position - down.position
                        if (!draggingBrightness) {
                            if (abs(delta.y) > touchSlop && abs(delta.y) > abs(delta.x) * 1.5f) {
                                draggingBrightness = true
                                if (brightnessLevel.isNaN()) brightnessLevel = 0.5f
                            } else if (abs(delta.x) > touchSlop) {
                                break
                            }
                        }
                        if (draggingBrightness) {
                            val step = -change.positionChange().y / (h * 0.62f)
                            brightnessLevel = (brightnessLevel + step).coerceIn(-0.72f, 1.0f)
                            showBrightnessHud = true
                            brightnessLastTouchMs = System.currentTimeMillis()
                            change.consume()
                        }
                    }
                }
            }
    ) {
        when {
            loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = readerScheme.primary)
            }
            loadError != null -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { showHud = !showHud }
                    .padding(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(loadError!!, color = readerScheme.onBackground, textAlign = TextAlign.Center)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { reloadNonce++ }) { Text("Retry") }
                        if (browserCheckTarget != null) {
                            Button(onClick = { showBrowserDialog = true }) {
                                Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Verify in Browser")
                            }
                        }
                        TextButton(onClick = onBack) { Text("Back") }
                    }
                }
            }
            prefs.pagedMode -> {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize()
                ) { pageIdx ->
                    if (pageIdx >= pages.size) {
                        EndOfChapterCard(
                            chapterTitle = chapterTitle,
                            hasNext = currentChapterIndex < totalChapters - 1,
                            nextTitle = chapters.getOrNull(currentChapterIndex + 1)?.title,
                            readerScheme = readerScheme,
                            onNext = { if (currentChapterIndex < totalChapters - 1) jumpToChapter(currentChapterIndex + 1, 0) },
                            onBackToStart = { scope.launch { pagerState.animateScrollToPage(0) } },
                            onBackToDetail = onBack
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .displayCutoutPadding()
                                .padding(horizontal = effectiveMarginDp.dp, vertical = 32.dp),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            Column(
                                modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(liveParagraphGap.dp)
                            ) {
                                pages[pageIdx].forEach { slice ->
                                    val hl = chapterHighlights[slice.globalParagraphIndex]
                                    val bg = when {
                                        slice.globalParagraphIndex == activeTtsParagraphIndex -> readerScheme.primary.copy(alpha = 0.20f)
                                        hl != null -> runCatching { Color(android.graphics.Color.parseColor(hl.colorHex)).copy(alpha = 0.22f) }.getOrNull() ?: Color.Transparent
                                        else -> Color.Transparent
                                    }
                                    val styled = if (prefs.bionicReading) remember(slice.text, readerScheme.onBackground) {
                                        formatBionic(slice.text, readerScheme.onBackground)
                                    } else AnnotatedString(slice.text)
                                    Text(
                                        text = styled,
                                        style = bodyTextStyle,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(bg)
                                            .combinedClickable(
                                                onClick = {
                                                    if (showAppearancePanel) showAppearancePanel = false
                                                    else showHud = !showHud
                                                },
                                                onLongClick = {
                                                    dictResult = null; dictError = null
                                                    activeParagraph = slice.globalParagraphIndex to paragraphs.getOrElse(slice.globalParagraphIndex) { slice.text }
                                                }
                                            )
                                    )
                                }
                            }
                        }
                    }
                }
            }
            else -> {
                // SCROLL MODE (DEFAULT): Tap toggles HUD menus; Tap-and-Hold smoothly scrolls at 90Hz!
                val curHoldToScroll by rememberUpdatedState(prefs.holdToScroll)
                val curShowHud by rememberUpdatedState(showHud)
                val curShowAppearance by rememberUpdatedState(showAppearancePanel)
                val curAutoScrolling by rememberUpdatedState(autoScrolling)
                val curSelectParagraph by rememberUpdatedState(selectParagraphMode)

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            val edgeWidthPx = 42.dp.toPx()
                            val touchSlop = viewConfiguration.touchSlop
                            val holdThresholdMs = 220L
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                if (curSelectParagraph) return@awaitEachGesture
                                val downTime = System.currentTimeMillis()
                                var moved = false
                                var holdTriggered = false

                                val holdJob = if (
                                    curHoldToScroll &&
                                    !curShowHud &&
                                    !curShowAppearance &&
                                    !curAutoScrolling &&
                                    down.position.x > edgeWidthPx
                                ) {
                                    scope.launch {
                                        delay(holdThresholdMs)
                                        if (!moved) {
                                            holdTriggered = true
                                            isHoldScrolling = true
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        }
                                    }
                                } else null

                                var lastUpConsumed = false
                                try {
                                    while (true) {
                                        val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        val dist = (change.position - down.position).getDistance()
                                        if (!moved && dist > touchSlop) {
                                            moved = true
                                            holdJob?.cancel()
                                        }
                                        if (holdTriggered && change.pressed) {
                                            change.consume()
                                        }
                                        if (!change.pressed) {
                                            if (holdTriggered) {
                                                change.consume()
                                                lastUpConsumed = true
                                            } else {
                                                val finalEvent = awaitPointerEvent(pass = PointerEventPass.Final)
                                                lastUpConsumed = finalEvent.changes.firstOrNull { it.id == down.id }?.isConsumed == true
                                            }
                                            break
                                        }
                                    }
                                } finally {
                                    holdJob?.cancel()
                                    if (holdTriggered) isHoldScrolling = false
                                }

                                val elapsed = System.currentTimeMillis() - downTime
                                if (!holdTriggered && !moved && !lastUpConsumed && elapsed < 320L) {
                                    when {
                                        curShowAppearance -> showAppearancePanel = false
                                        curAutoScrolling -> {
                                            lastSpeedTouchMs = System.currentTimeMillis()
                                            speedPillExpanded = !speedPillExpanded
                                        }
                                        else -> showHud = !showHud
                                    }
                                }
                            }
                        },
                    contentAlignment = Alignment.TopCenter
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .widthIn(max = 680.dp)
                            .fillMaxSize()
                            .displayCutoutPadding(),
                        contentPadding = PaddingValues(
                            start = effectiveMarginDp.dp,
                            end = effectiveMarginDp.dp,
                            top = if (selectParagraphMode) 82.dp else 44.dp,
                            bottom = if (showAppearancePanel) 330.dp else 96.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(liveParagraphGap.dp)
                    ) {
                        item(key = "header") {
                            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                                Text(
                                    text = chapterTitle,
                                    fontFamily = fontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = (liveFontSize + 5f).sp,
                                    lineHeight = (liveFontSize + 11f).sp,
                                    color = readerScheme.onBackground
                                )
                                Spacer(Modifier.height(4.dp))
                                val mins = (wordCount / 225f).toInt().coerceAtLeast(1)
                                Text(
                                    text = "$wordCount words · ~$mins min" +
                                        if (autoFixReport.totalFixes > 0) " · ${autoFixReport.totalFixes} auto-fixed" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = readerScheme.onSurfaceVariant
                                )
                            }
                        }
                        itemsIndexed(renderedParagraphs, key = { idx, _ -> "p_$idx" }) { idx, styled ->
                            val hl = chapterHighlights[idx]
                            val bg = when {
                                idx == activeTtsParagraphIndex -> readerScheme.primary.copy(alpha = 0.20f)
                                hl != null -> runCatching { Color(android.graphics.Color.parseColor(hl.colorHex)).copy(alpha = 0.22f) }.getOrNull() ?: Color.Transparent
                                selectParagraphMode -> readerScheme.surfaceContainerHighest.copy(alpha = 0.35f)
                                else -> Color.Transparent
                            }
                            val pMod = when {
                                selectParagraphMode -> Modifier.clickable {
                                    dictResult = null; dictError = null
                                    activeParagraph = idx to paragraphs[idx]
                                    selectParagraphMode = false
                                }
                                !prefs.holdToScroll -> Modifier.combinedClickable(
                                    onClick = {
                                        if (showAppearancePanel) showAppearancePanel = false
                                        else showHud = !showHud
                                    },
                                    onLongClick = {
                                        dictResult = null; dictError = null
                                        activeParagraph = idx to paragraphs[idx]
                                    }
                                )
                                else -> Modifier
                            }
                            Text(
                                text = styled,
                                style = bodyTextStyle,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(bg)
                                    .then(pMod)
                                    .padding(horizontal = if (bg != Color.Transparent) 6.dp else 0.dp, vertical = if (bg != Color.Transparent) 3.dp else 0.dp)
                            )
                        }
                        item(key = "footer_nav") {
                            EndOfChapterCard(
                                chapterTitle = chapterTitle,
                                hasNext = currentChapterIndex < totalChapters - 1,
                                nextTitle = chapters.getOrNull(currentChapterIndex + 1)?.title,
                                readerScheme = readerScheme,
                                compact = true,
                                onNext = { if (currentChapterIndex < totalChapters - 1) jumpToChapter(currentChapterIndex + 1, 0) },
                                onBackToStart = { scope.launch { listState.scrollToItem(0) } },
                                onBackToDetail = onBack
                            )
                        }
                    }
                }
            }
        }

        // 3-Zone Tap Overlay ONLY in Paged Mode! (Never blocks Scroll Mode drag, hold-scroll, or EndOfChapter buttons)
        if (prefs.pagedMode && !showHud && !showAppearancePanel && !loading && loadError == null) {
            Row(modifier = Modifier.fillMaxSize().padding(top = 48.dp, bottom = 52.dp)) {
                Box(modifier = Modifier.weight(0.26f).fillMaxHeight().clickable(
                    interactionSource = null, indication = null
                ) {
                    scope.launch { pagerState.animateScrollToPage((pagerState.currentPage - 1).coerceAtLeast(0)) }
                })
                Box(modifier = Modifier.weight(0.48f).fillMaxHeight().clickable(
                    interactionSource = null, indication = null
                ) { showHud = true })
                Box(modifier = Modifier.weight(0.26f).fillMaxHeight().clickable(
                    interactionSource = null, indication = null
                ) {
                    scope.launch { pagerState.animateScrollToPage((pagerState.currentPage + 1).coerceAtMost(totalPagerPages - 1)) }
                })
            }
        }

        // Extra-Dim bedtime software scrim
        if (extraDimAlpha > 0f) {
            Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = extraDimAlpha)))
        }

        // Passage Pick Mode banner
        AnimatedVisibility(
            visible = selectParagraphMode,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 8.dp, start = 14.dp, end = 14.dp)
        ) {
            Surface(
                color = readerScheme.primaryContainer,
                contentColor = readerScheme.onPrimaryContainer,
                shape = CircleShape,
                shadowElevation = 6.dp
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Highlight, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Tap a paragraph for Highlight / Define", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(4.dp))
                    TextButton(onClick = { selectParagraphMode = false }) {
                        Text("Done", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Subtle Always-On Reading Footer
        AnimatedVisibility(
            visible = !showHud && !showAppearancePanel && !loading && loadError == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = effectiveMarginDp.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (prefs.pagedMode) "p. ${(pagerState.currentPage + 1).coerceAtMost(pages.size)}/${pages.size}" else "Ch. ${currentChapterIndex + 1} · ${(chProgress * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = readerScheme.onBackground.copy(alpha = 0.50f)
                )
                Text(
                    text = "Book ${"%.0f".format(bookPct)}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = readerScheme.onBackground.copy(alpha = 0.50f)
                )
                Text(
                    text = "$clockText · $batteryPct%",
                    style = MaterialTheme.typography.labelSmall,
                    color = readerScheme.onBackground.copy(alpha = 0.50f)
                )
            }
        }

        // Hold-to-Scroll active indicator pill
        AnimatedVisibility(
            visible = isHoldScrolling,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 30.dp)
        ) {
            Surface(color = readerScheme.surfaceContainerHighest.copy(alpha = 0.88f), shape = CircleShape) {
                Text(
                    text = "Scrolling · ${liveScrollSpeed.toInt()} dp/s",
                    style = MaterialTheme.typography.labelSmall,
                    color = readerScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }

        // Floating Brightness HUD Pill
        AnimatedVisibility(
            visible = showBrightnessHud,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 18.dp)
        ) {
            Surface(
                color = readerScheme.surfaceContainerHighest.copy(alpha = 0.94f),
                shape = CircleShape,
                shadowElevation = 6.dp
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Rounded.BrightnessMedium, contentDescription = null, tint = readerScheme.primary, modifier = Modifier.size(18.dp))
                    val label = if (brightnessLevel < 0f) "Dim\n${(-brightnessLevel * 100).toInt()}%" else "${(brightnessLevel * 100).toInt()}%"
                    Text(label, style = MaterialTheme.typography.labelSmall, color = readerScheme.onSurface, textAlign = TextAlign.Center)
                }
            }
        }

        // Floating Teleprompter Auto-Scroll Speed Pill
        AnimatedVisibility(
            visible = autoScrolling,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 26.dp, start = 16.dp, end = 16.dp)
        ) {
            Surface(
                color = readerScheme.surfaceContainerHighest.copy(alpha = if (speedPillExpanded) 0.95f else 0.55f),
                shape = CircleShape,
                shadowElevation = 8.dp,
                modifier = Modifier.clickable {
                    speedPillExpanded = true
                    lastSpeedTouchMs = System.currentTimeMillis()
                }
            ) {
                if (!speedPillExpanded) {
                    Text(
                        text = "▶ ${liveScrollSpeed.toInt()} dp/s",
                        style = MaterialTheme.typography.labelSmall,
                        color = readerScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                } else {
                    Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            liveScrollSpeed = (liveScrollSpeed - 8f).coerceAtLeast(15f)
                            lastSpeedTouchMs = System.currentTimeMillis()
                            scope.launch { container.preferencesStore.updateAutoScrollSpeed(liveScrollSpeed) }
                        }) { Icon(Icons.Rounded.Remove, contentDescription = "Slower", tint = readerScheme.onSurface) }
                        Text("${liveScrollSpeed.toInt()} dp/s", style = MaterialTheme.typography.labelLarge, color = readerScheme.onSurface)
                        IconButton(onClick = {
                            liveScrollSpeed = (liveScrollSpeed + 8f).coerceAtMost(220f)
                            lastSpeedTouchMs = System.currentTimeMillis()
                            scope.launch { container.preferencesStore.updateAutoScrollSpeed(liveScrollSpeed) }
                        }) { Icon(Icons.Rounded.Add, contentDescription = "Faster", tint = readerScheme.onSurface) }
                        IconButton(onClick = { autoScrolling = false }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Stop auto-scroll", tint = readerScheme.error)
                        }
                    }
                }
            }
        }

        // "Back to Audio" anti-fight pill
        AnimatedVisibility(
            visible = ttsState.isPlaying && !ttsAutoFollow,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 16.dp, bottom = if (showHud) 196.dp else 94.dp)
        ) {
            Surface(
                color = readerScheme.secondaryContainer,
                shape = CircleShape,
                shadowElevation = 6.dp,
                modifier = Modifier.clip(CircleShape).clickable { ttsAutoFollow = true }
            ) {
                Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.MyLocation, contentDescription = null, tint = readerScheme.onSecondaryContainer, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Back to Audio", style = MaterialTheme.typography.labelSmall, color = readerScheme.onSecondaryContainer)
                }
            }
        }

        // Top Translucent HUD
        AnimatedVisibility(
            visible = showHud && !showAppearancePanel,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Surface(
                color = readerScheme.surfaceContainerHigh.copy(alpha = 0.96f),
                shadowElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = readerScheme.onSurface)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(chapterTitle, style = MaterialTheme.typography.titleSmall, color = readerScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Ch. ${currentChapterIndex + 1}/$totalChapters · Book ${"%.0f".format(bookPct)}%", style = MaterialTheme.typography.labelSmall, color = readerScheme.onSurfaceVariant)
                    }
                    if (!prefs.pagedMode) {
                        IconButton(onClick = { showHud = false; selectParagraphMode = true }) {
                            Icon(Icons.Rounded.Highlight, contentDescription = "Highlight / Define passage", tint = readerScheme.onSurface)
                        }
                    }
                    IconButton(onClick = { showAutoFixSheet = true }) {
                        Icon(
                            Icons.Rounded.AutoFixHigh,
                            contentDescription = "Auto-Fix",
                            tint = if (prefs.autoFixConfig.autoFixEnabled) readerScheme.primary else readerScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = {
                        val pIdx = if (prefs.pagedMode) {
                            pages.getOrNull(pagerState.currentPage)?.firstOrNull()?.globalParagraphIndex ?: 0
                        } else {
                            (listState.firstVisibleItemIndex - 1).coerceAtLeast(0)
                        }
                        val excerpt = paragraphs.getOrNull(pIdx) ?: chapterTitle
                        scope.launch {
                            container.readerRepository.addBookmark(novelId, currentChapterIndex, pIdx, chapterTitle, excerpt)
                            onMessage("Bookmark saved")
                        }
                    }) {
                        Icon(Icons.Rounded.BookmarkAdd, contentDescription = "Bookmark", tint = readerScheme.onSurface)
                    }
                }
            }
        }

        // Bottom TTS Mini-Bar
        AnimatedVisibility(
            visible = (ttsState.isPlaying || ttsState.isPaused) && !showAppearancePanel,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = if (showHud) 138.dp else 32.dp, start = 14.dp, end = 14.dp)
        ) {
            Surface(
                color = readerScheme.surfaceContainerHighest.copy(alpha = 0.96f),
                shape = CircleShape,
                shadowElevation = 8.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { container.ttsController.previousSentence() }) {
                        Icon(Icons.Rounded.SkipPrevious, contentDescription = "Prev", tint = readerScheme.onSurface)
                    }
                    IconButton(onClick = {
                        if (ttsState.isPlaying) container.ttsController.pause() else container.ttsController.resume()
                    }) {
                        Icon(if (ttsState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = "Play/Pause", tint = readerScheme.primary)
                    }
                    IconButton(onClick = { container.ttsController.nextSentence() }) {
                        Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = readerScheme.onSurface)
                    }
                    Text(
                        "${ttsState.currentSentenceIndex + 1}/${ttsState.totalSentences.coerceAtLeast(1)} · ${"%.1fx".format(ttsState.speed)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = readerScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                        maxLines = 1
                    )
                    IconButton(onClick = { showTtsSheet = true }) {
                        Icon(Icons.Rounded.Tune, contentDescription = "TTS settings", tint = readerScheme.onSurface)
                    }
                    IconButton(onClick = { container.ttsController.stop() }) {
                        Icon(Icons.Rounded.Stop, contentDescription = "Stop", tint = readerScheme.error)
                    }
                }
            }
        }

        // Bottom Reader HUD
        AnimatedVisibility(
            visible = showHud && !showAppearancePanel,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Surface(
                color = readerScheme.surfaceContainerHigh.copy(alpha = 0.97f),
                shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                shadowElevation = 8.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(top = 6.dp, bottom = 6.dp)) {
                    checkpointParagraph?.let { cp ->
                        TextButton(
                            onClick = {
                                scope.launch {
                                    if (prefs.pagedMode) {
                                        val tp = pages.indexOfFirst { pg -> pg.any { it.globalParagraphIndex >= cp } }.coerceAtLeast(0)
                                        pagerState.animateScrollToPage(tp)
                                    } else {
                                        listState.animateScrollToItem((cp + 1).coerceAtLeast(0))
                                    }
                                    checkpointParagraph = null
                                }
                            },
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text("Undo Jump — Back to previous spot", style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { if (currentChapterIndex > 0) jumpToChapter(currentChapterIndex - 1, 0) },
                            enabled = currentChapterIndex > 0
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.NavigateBefore,
                                contentDescription = "Previous chapter",
                                tint = readerScheme.onSurface.copy(alpha = if (currentChapterIndex > 0) 1f else 0.35f)
                            )
                        }
                        Slider(
                            value = scrubberValue.coerceIn(0f, 1f),
                            onValueChange = {
                                if (!userScrubbing) {
                                    checkpointParagraph = if (prefs.pagedMode) {
                                        pages.getOrNull(pagerState.currentPage)?.firstOrNull()?.globalParagraphIndex ?: 0
                                    } else (listState.firstVisibleItemIndex - 1).coerceAtLeast(0)
                                }
                                userScrubbing = true
                                scrubberValue = it
                            },
                            onValueChangeFinished = {
                                userScrubbing = false
                                scope.launch {
                                    if (prefs.pagedMode) {
                                        val p = (scrubberValue * (pages.size - 1).coerceAtLeast(0)).toInt()
                                        pagerState.scrollToPage(p)
                                    } else {
                                        val item = (scrubberValue * paragraphs.size.coerceAtLeast(1)).toInt()
                                        listState.scrollToItem(item.coerceIn(0, paragraphs.size))
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { if (currentChapterIndex < totalChapters - 1) jumpToChapter(currentChapterIndex + 1, 0) },
                            enabled = currentChapterIndex < totalChapters - 1
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.NavigateNext,
                                contentDescription = "Next chapter",
                                tint = readerScheme.onSurface.copy(alpha = if (currentChapterIndex < totalChapters - 1) 1f else 0.35f)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { showContentsSheet = true }) {
                            Icon(Icons.AutoMirrored.Rounded.FormatListBulleted, contentDescription = "TOC", tint = readerScheme.onSurface)
                        }
                        IconButton(onClick = {
                            if (ttsState.isPlaying || ttsState.isPaused) {
                                showTtsSheet = true
                            } else if (paragraphs.isNotEmpty()) {
                                applyTtsPrefs(container, prefs)
                                ttsAutoFollow = true
                                val startIdx = if (prefs.pagedMode) {
                                    pages.getOrNull(pagerState.currentPage)?.firstOrNull()?.globalParagraphIndex ?: 0
                                } else (listState.firstVisibleItemIndex - 1).coerceAtLeast(0)
                                container.ttsController.startFromParagraph(paragraphs, startIdx) {
                                    if (currentChapterIndex < totalChapters - 1) {
                                        autoAdvanceTts = true
                                        currentChapterIndex++
                                    }
                                }
                            }
                        }) {
                            Icon(Icons.Rounded.RecordVoiceOver, contentDescription = "Read aloud", tint = if (ttsState.isPlaying) readerScheme.primary else readerScheme.onSurface)
                        }
                        IconButton(
                            onClick = {
                                if (prefs.pagedMode) {
                                    onMessage("Auto-Scroll works in Scroll Mode")
                                } else {
                                    autoScrolling = !autoScrolling
                                    if (autoScrolling) showHud = false
                                }
                            },
                            modifier = Modifier.alpha(if (prefs.pagedMode) 0.4f else 1f)
                        ) {
                            Icon(if (autoScrolling) Icons.Rounded.Pause else Icons.Rounded.FastForward, contentDescription = "Auto-scroll", tint = if (autoScrolling) readerScheme.primary else readerScheme.onSurface)
                        }
                        IconButton(onClick = {
                            showHud = false
                            showAppearancePanel = true
                        }) {
                            Icon(Icons.Rounded.TextFields, contentDescription = "Live appearance settings", tint = readerScheme.primary)
                        }
                        IconButton(
                            onClick = {
                                if (currentChapterIndex < totalChapters - 1) jumpToChapter(currentChapterIndex + 1, 0)
                            },
                            enabled = currentChapterIndex < totalChapters - 1
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.NavigateNext,
                                contentDescription = "Next chapter",
                                tint = readerScheme.onSurface.copy(alpha = if (currentChapterIndex < totalChapters - 1) 1f else 0.35f)
                            )
                        }
                    }
                }
            }
        }

        // Docked REAL-TIME Live Preview Appearance Panel (NO dark blocking scrim!)
        AnimatedVisibility(
            visible = showAppearancePanel,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            ReaderAppearancePanel(
                prefs = prefs,
                liveFontSize = liveFontSize,
                liveLineHeight = liveLineHeight,
                liveParagraphGap = liveParagraphGap,
                liveMargin = liveMargin,
                liveScrollSpeed = liveScrollSpeed,
                readerScheme = readerScheme,
                onDismiss = { showAppearancePanel = false },
                onUpdateTheme = { scope.launch { container.preferencesStore.updateReaderThemeOverride(it) } },
                onUpdateFont = { scope.launch { container.preferencesStore.updateReaderFont(it) } },
                onLiveFontSize = { liveFontSize = it },
                onCommitFontSize = { v -> scope.launch { container.preferencesStore.updateFontSize(v) } },
                onLiveLineHeight = { liveLineHeight = it },
                onCommitLineHeight = { v -> scope.launch { container.preferencesStore.updateLineHeight(v) } },
                onLiveParagraphGap = { liveParagraphGap = it },
                onCommitParagraphGap = { v -> scope.launch { container.preferencesStore.updateParagraphSpacing(v) } },
                onLiveMargin = { liveMargin = it },
                onCommitMargin = { v -> scope.launch { container.preferencesStore.updateHorizontalMargin(v) } },
                onLiveScrollSpeed = { liveScrollSpeed = it },
                onCommitScrollSpeed = { v -> scope.launch { container.preferencesStore.updateAutoScrollSpeed(v) } },
                onUpdateAlign = { scope.launch { container.preferencesStore.updateTextAlign(it) } },
                onUpdatePaged = { scope.launch { container.preferencesStore.updatePagedMode(it) } },
                onUpdateHoldToScroll = { scope.launch { container.preferencesStore.updateHoldToScroll(it) } },
                onUpdateBionic = { scope.launch { container.preferencesStore.updateBionicReading(it) } },
                onUpdateVolumeKeys = { scope.launch { container.preferencesStore.updateVolumeKeyPaging(it) } },
                onUpdateKeepScreenOn = { scope.launch { container.preferencesStore.updateKeepScreenOn(it) } },
                onResetDefault = {
                    liveFontSize = 14f
                    liveLineHeight = 1.42f
                    liveParagraphGap = 10f
                    liveMargin = 18f
                    liveScrollSpeed = 64f
                    scope.launch {
                        container.preferencesStore.updateReaderFont(ReaderFontOption.SANS)
                        container.preferencesStore.updateFontSize(14f)
                        container.preferencesStore.updateLineHeight(1.42f)
                        container.preferencesStore.updateParagraphSpacing(10f)
                        container.preferencesStore.updateHorizontalMargin(18f)
                        container.preferencesStore.updateTextAlign(ReaderTextAlign.LEFT)
                        container.preferencesStore.updatePagedMode(false)
                        container.preferencesStore.updateHoldToScroll(true)
                        container.preferencesStore.updateAutoScrollSpeed(64f)
                    }
                    onMessage("Reset to QuickNovel default (14sp Sans)")
                }
            )
        }
    }

    if (showBrowserDialog && browserCheckTarget != null) {
        val (url, srcName) = browserCheckTarget!!
        SourceBrowserDialog(
            url = url,
            sourceName = srcName,
            onRetry = {
                showBrowserDialog = false
                reloadNonce++
            },
            onDismiss = { showBrowserDialog = false }
        )
    }

    if (showAutoFixSheet) {
        ReaderAutoFixSheet(
            config = prefs.autoFixConfig,
            report = autoFixReport,
            readerScheme = readerScheme,
            onDismiss = { showAutoFixSheet = false },
            onUpdateConfig = { transform -> scope.launch { container.preferencesStore.updateAutoFixConfig(transform) } }
        )
    }

    if (showContentsSheet) {
        ReaderContentsSheet(
            chapters = chapters,
            bookmarks = bookmarks,
            highlights = highlights,
            currentChapterIndex = currentChapterIndex,
            readerScheme = readerScheme,
            onJump = jumpToChapter,
            onDeleteBookmark = { bm -> scope.launch { container.database.bookmarkDao().delete(bm) } },
            onDeleteHighlight = { hl -> scope.launch { container.database.highlightDao().delete(hl) } },
            onSearch = { q -> container.readerRepository.searchInBook(novelId, q) },
            onDismiss = { showContentsSheet = false }
        )
    }

    if (showTtsSheet) {
        ReaderTtsSheet(
            ttsState = ttsState,
            readerScheme = readerScheme,
            activeSleepMinutes = activeSleepMinutes,
            onSpeedChange = { s -> container.ttsController.setSpeed(s); scope.launch { container.preferencesStore.updateTtsSpeed(s) } },
            onPitchChange = { p -> container.ttsController.setPitch(p); scope.launch { container.preferencesStore.updateTtsPitch(p) } },
            onVoiceChange = { v -> container.ttsController.setVoice(v); scope.launch { container.preferencesStore.updateTtsVoice(v) } },
            onSleepTimer = { mins -> activeSleepMinutes = mins; container.ttsController.startSleepTimer(mins) },
            onDismiss = { showTtsSheet = false }
        )
    }

    activeParagraph?.let { (pIdx, pText) ->
        ParagraphActionSheet(
            paragraph = pText,
            readerScheme = readerScheme,
            dictionaryResult = dictResult,
            dictionaryLoading = dictLoading,
            dictionaryError = dictError,
            onLookupWord = { w ->
                scope.launch {
                    dictLoading = true; dictError = null
                    val res = container.dictionaryService.lookup(w)
                    dictLoading = false
                    res.onSuccess { dictResult = it }.onFailure { dictError = it.message ?: "Not found" }
                }
            },
            onHighlight = { hex, note ->
                scope.launch {
                    container.readerRepository.addHighlight(novelId, currentChapterIndex, pIdx, pText, note, hex)
                    onMessage("Highlight saved")
                }
            },
            onBookmark = {
                scope.launch {
                    container.readerRepository.addBookmark(novelId, currentChapterIndex, pIdx, chapterTitle, pText)
                    onMessage("Bookmark added")
                }
            },
            onCopy = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("VellumNovel Quote", pText))
                onMessage("Copied to clipboard")
            },
            onShareQuote = {
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "“$pText”\n— $chapterTitle")
                }
                context.startActivity(Intent.createChooser(share, "Share quote"))
            },
            onReadFromHere = {
                applyTtsPrefs(container, prefs)
                ttsAutoFollow = true
                container.ttsController.startFromParagraph(paragraphs, pIdx) {
                    if (currentChapterIndex < totalChapters - 1) {
                        autoAdvanceTts = true
                        currentChapterIndex++
                    }
                }
            },
            onAddQuickReplaceRule = { find, replace ->
                scope.launch {
                    container.database.replaceRuleDao().insert(
                        ReplaceRuleEntity(novelId = novelId, pattern = find, replacement = replace, label = "Alias: $find", enabled = true)
                    )
                    reloadNonce++
                    onMessage("Saved alias rule for \"$find\"")
                }
            },
            onDismiss = { activeParagraph = null }
        )
    }
}

@Composable
private fun EndOfChapterCard(
    chapterTitle: String,
    hasNext: Boolean,
    nextTitle: String?,
    readerScheme: androidx.compose.material3.ColorScheme,
    compact: Boolean = false,
    onNext: () -> Unit,
    onBackToStart: () -> Unit,
    onBackToDetail: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (compact) Modifier.padding(vertical = 28.dp) else Modifier.fillMaxHeight().padding(28.dp)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(color = readerScheme.primaryContainer.copy(alpha = 0.55f), shape = CircleShape, modifier = Modifier.size(52.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = readerScheme.primary, modifier = Modifier.size(26.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("CHAPTER COMPLETE", style = MaterialTheme.typography.labelSmall, color = readerScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(chapterTitle, style = MaterialTheme.typography.titleMedium, color = readerScheme.onBackground, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(16.dp))
        if (hasNext) {
            Button(onClick = onNext, shape = CircleShape, modifier = Modifier.height(48.dp)) {
                Text("Next: ${nextTitle?.take(26) ?: "Next Chapter"}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(4.dp))
                Icon(Icons.AutoMirrored.Rounded.NavigateNext, contentDescription = null)
            }
        } else {
            Button(onClick = onBackToDetail, shape = CircleShape, modifier = Modifier.height(48.dp)) {
                Text("Finished — Back to Book")
            }
        }
        Spacer(Modifier.height(6.dp))
        TextButton(onClick = onBackToStart) { Text("Re-read Chapter", color = readerScheme.onSurfaceVariant) }
    }
}

private fun applyTtsPrefs(container: AppContainer, prefs: AppPreferences) {
    container.ttsController.setSpeed(prefs.ttsSpeed)
    container.ttsController.setPitch(prefs.ttsPitch)
    if (prefs.ttsVoiceName.isNotBlank()) container.ttsController.setVoice(prefs.ttsVoiceName)
}

private fun formatBionic(text: String, baseColor: Color): AnnotatedString = buildAnnotatedString {
    val tokens = Regex("(\\S+|\\s+)").findAll(text)
    for (token in tokens) {
        val part = token.value
        if (part.isBlank()) append(part)
        else {
            val anchor = when {
                part.length <= 2 -> 1
                part.length <= 5 -> 2
                part.length <= 8 -> 3
                else -> (part.length * 0.42f).toInt()
            }.coerceAtMost(part.length)
            withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = baseColor)) {
                append(part.substring(0, anchor))
            }
            if (anchor < part.length) {
                withStyle(SpanStyle(fontWeight = FontWeight.Normal, color = baseColor.copy(alpha = 0.86f))) {
                    append(part.substring(anchor))
                }
            }
        }
    }
}
