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
import androidx.compose.material.icons.rounded.MyLocation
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
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import com.deathknell.vellumnovel.ui.theme.colorSchemeFor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    val scope = rememberCoroutineScope()
    val textMeasurer = rememberTextMeasurer()

    val prefs by container.preferencesStore.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferences())
    val novel by container.database.novelDao().observeById(novelId).collectAsStateWithLifecycle(initialValue = null)
    val chapters by container.database.chapterDao().observeChapters(novelId).collectAsStateWithLifecycle(initialValue = emptyList())
    val bookmarks by container.database.bookmarkDao().observeByNovel(novelId).collectAsStateWithLifecycle(initialValue = emptyList())
    val highlights by container.database.highlightDao().observeByNovel(novelId).collectAsStateWithLifecycle(initialValue = emptyList())
    val ttsState by container.ttsController.state.collectAsStateWithLifecycle()

    var currentChapterIndex by remember(novelId, initialChapterIndex) { mutableIntStateOf(initialChapterIndex) }
    var pendingRestoreParagraph by remember(novelId) { mutableStateOf<Int?>(null) }
    var chapterTitle by remember { mutableStateOf("Loading…") }
    var chapterId by remember { mutableStateOf("") }
    var displayText by remember { mutableStateOf("") }
    var autoFixReport by remember { mutableStateOf(AutoFixReport()) }
    var wordCount by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var autoAdvanceTts by remember { mutableStateOf(false) }

    var showHud by remember { mutableStateOf(false) }
    var showAppearanceSheet by remember { mutableStateOf(false) }
    var showAutoFixSheet by remember { mutableStateOf(false) }
    var showContentsSheet by remember { mutableStateOf(false) }
    var showTtsSheet by remember { mutableStateOf(false) }
    var activeSleepMinutes by remember { mutableIntStateOf(0) }

    // Teleprompter auto-scroll state (90Hz-safe withFrameNanos)
    var autoScrolling by remember { mutableStateOf(false) }
    var autoScrollPausedByTouch by remember { mutableStateOf(false) }
    var autoScrollSpeed by remember { mutableFloatStateOf(prefs.autoScrollSpeed) }
    var speedPillExpanded by remember { mutableStateOf(true) }
    var lastSpeedTouchMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // Left-edge brightness & Extra-Dim overlay (-0.72f..1.0f where <0 = black scrim alpha!)
    var brightnessLevel by remember { mutableFloatStateOf(Float.NaN) } // NaN = system auto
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

    LaunchedEffect(prefs.autoScrollSpeed) {
        if (!autoScrolling) autoScrollSpeed = prefs.autoScrollSpeed
    }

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
    val letterSpacing = if (prefs.readerFont == ReaderFontOption.OPEN_SPACED) 0.55.sp else 0.1.sp

    val bodyTextStyle = remember(fontFamily, fontStyle, prefs.fontSizeSp, prefs.lineHeightMultiplier, letterSpacing, prefs.textAlign, readerScheme.onBackground) {
        TextStyle(
            fontFamily = fontFamily,
            fontStyle = fontStyle,
            fontSize = prefs.fontSizeSp.sp,
            lineHeight = (prefs.fontSizeSp * prefs.lineHeightMultiplier).sp,
            letterSpacing = letterSpacing,
            color = readerScheme.onBackground,
            textAlign = if (prefs.textAlign == ReaderTextAlign.JUSTIFY) TextAlign.Justify else TextAlign.Start,
            hyphens = if (prefs.textAlign == ReaderTextAlign.JUSTIFY) Hyphens.Auto else Hyphens.None,
            lineBreak = LineBreak.Paragraph
        )
    }

    // Immersive system bars synced with HUD & Reader dark/light contrast
    DisposableEffect(showHud, isReaderDark) {
        val window = (context as? Activity)?.window
        if (window != null) {
            val ctrl = WindowCompat.getInsetsController(window, view)
            ctrl.isAppearanceLightStatusBars = !isReaderDark
            ctrl.isAppearanceLightNavigationBars = !isReaderDark
            ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (showHud) ctrl.show(WindowInsetsCompat.Type.systemBars())
            else ctrl.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { }
    }

    // Restore system bars & brightness on exit + keep screen on + BroadcastReceivers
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
            // Restore hardware brightness + log reading session on container.appScope (never cancelled!)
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

    // Apply brightness hardware value when changed
    LaunchedEffect(brightnessLevel) {
        if (!brightnessLevel.isNaN()) {
            (context as? Activity)?.window?.let { w ->
                val lp = w.attributes
                lp.screenBrightness = brightnessLevel.coerceIn(0.01f, 1.0f)
                w.attributes = lp
            }
        }
    }

    // Auto-hide brightness pill after 900ms
    LaunchedEffect(brightnessLastTouchMs, showBrightnessHud) {
        if (showBrightnessHud) {
            delay(900L)
            showBrightnessHud = false
        }
    }

    // Auto-minimize auto-scroll pill after 3s
    LaunchedEffect(lastSpeedTouchMs, autoScrolling) {
        if (autoScrolling) {
            speedPillExpanded = true
            delay(3000L)
            speedPillExpanded = false
        }
    }

    // Load chapter content (keep visible text during live Auto-Fix tweak to prevent spinner flicker!)
    LaunchedEffect(novelId, currentChapterIndex, prefs.autoFixConfig, reloadNonce) {
        val isFirstLoad = displayText.isEmpty()
        if (isFirstLoad) loading = true
        loadError = null
        val res = container.readerRepository.loadChapter(novelId, currentChapterIndex, prefs.autoFixConfig)
        res.onSuccess { loaded ->
            chapterId = loaded.chapter.id
            chapterTitle = loaded.chapter.title
            displayText = loaded.displayText
            autoFixReport = loaded.report
            wordCount = loaded.wordCount
            totalSessionWords += loaded.wordCount
            // Restore saved paragraph index when opening the novel's last read chapter
            val restoreIdx = pendingRestoreParagraph
                ?: if (novel?.lastReadChapterIndex == currentChapterIndex && isFirstLoad) novel?.lastReadParagraphIndex ?: 0 else null
            pendingRestoreParagraph = null
            if (restoreIdx != null && restoreIdx > 0 && !prefs.pagedMode) {
                listState.scrollToItem(restoreIdx.coerceAtLeast(0))
            }
            container.readerRepository.saveProgress(novelId, loaded.chapter.id, loaded.chapter.chapterIndex, restoreIdx ?: 0, markRead = true)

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
        }.onFailure { e ->
            loadError = e.message ?: "Failed to load chapter"
        }
        loading = false
    }

    val paragraphs = remember(displayText) {
        displayText.split(Regex("\\n\\s*\\n+")).map { it.trim() }.filter { it.isNotEmpty() }
    }

    // Debounced scroll position persistence (so resuming lands right where you stopped!)
    LaunchedEffect(chapterId, prefs.pagedMode) {
        if (chapterId.isEmpty() || prefs.pagedMode) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .debounce(650L)
            .collect { idx ->
                val pIdx = (idx - 1).coerceAtLeast(0)
                container.readerRepository.saveProgress(novelId, chapterId, currentChapterIndex, pIdx, markRead = false)
            }
    }

    // Pause TTS auto-follow immediately when user drags manually
    LaunchedEffect(isUserDraggingList) {
        if (isUserDraggingList && ttsState.isPlaying) ttsAutoFollow = false
        if (isUserDraggingList && autoScrolling) autoScrollPausedByTouch = true
        else if (!isUserDraggingList && autoScrollPausedByTouch) {
            delay(350L)
            autoScrollPausedByTouch = false
        }
    }

    // 90 Hz / 120 Hz frame-rate-independent teleprompter Auto-Scroll via withFrameNanos!
    LaunchedEffect(autoScrolling, autoScrollPausedByTouch, autoScrollSpeed, prefs.pagedMode) {
        if (autoScrolling && !autoScrollPausedByTouch && !prefs.pagedMode) {
            var lastNanos = withFrameNanos { it }
            while (autoScrolling && !autoScrollPausedByTouch) {
                val now = withFrameNanos { it }
                val dtSec = ((now - lastNanos) / 1_000_000_000f).coerceAtMost(0.05f)
                lastNanos = now
                val deltaPx = with(density) { autoScrollSpeed.dp.toPx() } * dtSec
                val consumed = listState.scrollBy(deltaPx)
                if (consumed < deltaPx * 0.1f && !listState.canScrollForward) {
                    autoScrolling = false
                    break
                }
            }
        }
    }

    val chapterHighlights = remember(highlights, currentChapterIndex) {
        highlights.filter { it.chapterIndex == currentChapterIndex }.associateBy { it.paragraphIndex }
    }

    // Precompute Bionic strings once per chapter/toggle instead of every scroll frame!
    val renderedParagraphs = remember(paragraphs, prefs.bionicReading, readerScheme.onBackground) {
        if (prefs.bionicReading) paragraphs.map { formatBionic(it, readerScheme.onBackground) }
        else paragraphs.map { AnnotatedString(it) }
    }

    // Compute exact TTS-spoken paragraph index
    val activeTtsParagraphIndex = remember(ttsState.isPlaying, ttsState.currentSentenceText, paragraphs) {
        if (!ttsState.isPlaying || ttsState.currentSentenceText.length < 4) -1
        else paragraphs.indexOfFirst { it.contains(ttsState.currentSentenceText.take(40)) }
    }

    // Overflow-safe TextMeasurer Paged Mode pagination (zero text clipping!)
    val effectiveMarginDp = prefs.horizontalMarginDp.coerceIn(10f, 40f)
    val pages: List<List<PagedSlice>> = remember(paragraphs, viewportSize, bodyTextStyle, prefs.paragraphSpacingDp, effectiveMarginDp) {
        if (viewportSize.width <= 0 || viewportSize.height <= 0 || paragraphs.isEmpty()) {
            listOf(emptyList())
        } else {
            val horizPx = with(density) { (effectiveMarginDp * 2f).dp.toPx().toInt() }
            val maxW = (viewportSize.width - horizPx).coerceAtLeast(200).coerceAtMost(with(density) { 680.dp.toPx().toInt() })
            val vertChromePx = with(density) { 92.dp.toPx().toInt() }
            val maxH = (viewportSize.height - vertChromePx).coerceAtLeast(220)
            val gapPx = with(density) { prefs.paragraphSpacingDp.dp.toPx().toInt() }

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

    val totalPagerPages = pages.size + 1 // +1 virtual End-of-Chapter card!
    val pagerState = rememberPagerState(pageCount = { totalPagerPages })

    // Reset pager when switching chapter
    LaunchedEffect(currentChapterIndex, prefs.pagedMode) {
        if (prefs.pagedMode) pagerState.scrollToPage(0)
    }

    // TTS auto-scroll tracking in Scroll Mode & Paged Mode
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
            (listState.firstVisibleItemIndex.toFloat() / total).coerceIn(0f, 1f)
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
        pendingRestoreParagraph = pIdx
        currentChapterIndex = idx.coerceIn(0, (totalChapters - 1).coerceAtLeast(0))
        scope.launch {
            if (!prefs.pagedMode) listState.scrollToItem(pIdx.coerceAtLeast(0))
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
            // Left-edge vertical brightness swipe (with strict slope guard so HorizontalPager & Back never conflict!)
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
                                break // Let Android back or HorizontalPager own horizontal drag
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
        // Main reading canvas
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
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(loadError!!, color = readerScheme.onBackground, textAlign = TextAlign.Center)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { reloadNonce++ }) { Text("Retry") }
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
                        // Virtual End-of-Chapter Transition Card!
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
                                verticalArrangement = Arrangement.spacedBy(prefs.paragraphSpacingDp.dp)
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
                                                onClick = { showHud = !showHud },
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
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .widthIn(max = 680.dp)
                            .fillMaxSize()
                            .displayCutoutPadding(),
                        contentPadding = PaddingValues(
                            start = effectiveMarginDp.dp,
                            end = effectiveMarginDp.dp,
                            top = 48.dp,
                            bottom = 96.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(prefs.paragraphSpacingDp.dp)
                    ) {
                        item(key = "header") {
                            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                                Text(
                                    text = chapterTitle,
                                    fontFamily = FontFamily.Serif,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = (prefs.fontSizeSp + 6f).sp,
                                    lineHeight = (prefs.fontSizeSp + 12f).sp,
                                    color = readerScheme.onBackground
                                )
                                Spacer(Modifier.height(6.dp))
                                val mins = (wordCount / 225f).toInt().coerceAtLeast(1)
                                Text(
                                    text = "$wordCount words · ~$mins min read" +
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
                                else -> Color.Transparent
                            }
                            Text(
                                text = styled,
                                style = bodyTextStyle,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(bg)
                                    .combinedClickable(
                                        onClick = {
                                            if (autoScrolling) {
                                                lastSpeedTouchMs = System.currentTimeMillis()
                                                speedPillExpanded = !speedPillExpanded
                                            } else {
                                                showHud = !showHud
                                            }
                                        },
                                        onLongClick = {
                                            dictResult = null; dictError = null
                                            activeParagraph = idx to paragraphs[idx]
                                        }
                                    )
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

        // Invisible 3-Zone Tap Overlay ONLY when HUD hidden & not auto-scrolling (zero double-tap lag!)
        if (!showHud && !loading && loadError == null && !autoScrolling) {
            Row(modifier = Modifier.fillMaxSize().padding(top = 48.dp, bottom = 44.dp)) {
                Box(modifier = Modifier.weight(0.26f).fillMaxHeight().clickable(
                    interactionSource = null, indication = null
                ) {
                    scope.launch {
                        if (prefs.pagedMode) pagerState.animateScrollToPage((pagerState.currentPage - 1).coerceAtLeast(0))
                        else listState.scrollBy(-viewportSize.height * 0.80f)
                    }
                })
                Box(modifier = Modifier.weight(0.48f).fillMaxHeight().clickable(
                    interactionSource = null, indication = null
                ) { showHud = true })
                Box(modifier = Modifier.weight(0.26f).fillMaxHeight().clickable(
                    interactionSource = null, indication = null
                ) {
                    scope.launch {
                        if (prefs.pagedMode) pagerState.animateScrollToPage((pagerState.currentPage + 1).coerceAtMost(totalPagerPages - 1))
                        else listState.scrollBy(viewportSize.height * 0.80f)
                    }
                })
            }
        }

        // Extra-Dim bedtime software scrim (capped at 0.72f so screen is always recoverable!)
        if (extraDimAlpha > 0f) {
            Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = extraDimAlpha)))
        }

        // Subtle Always-On Reading Footer (fades out when HUD is open)
        AnimatedVisibility(
            visible = !showHud && !loading && loadError == null,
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

        // Floating Auto-Scroll Teleprompter Speed Pill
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
                        text = "▶ ${autoScrollSpeed.toInt()} dp/s",
                        style = MaterialTheme.typography.labelSmall,
                        color = readerScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                } else {
                    Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            autoScrollSpeed = (autoScrollSpeed - 8f).coerceAtLeast(12f)
                            lastSpeedTouchMs = System.currentTimeMillis()
                            scope.launch { container.preferencesStore.updateAutoScrollSpeed(autoScrollSpeed) }
                        }) { Icon(Icons.Rounded.Remove, contentDescription = "Slower", tint = readerScheme.onSurface) }
                        Text("${autoScrollSpeed.toInt()} dp/s", style = MaterialTheme.typography.labelLarge, color = readerScheme.onSurface)
                        IconButton(onClick = {
                            autoScrollSpeed = (autoScrollSpeed + 8f).coerceAtMost(200f)
                            lastSpeedTouchMs = System.currentTimeMillis()
                            scope.launch { container.preferencesStore.updateAutoScrollSpeed(autoScrollSpeed) }
                        }) { Icon(Icons.Rounded.Add, contentDescription = "Faster", tint = readerScheme.onSurface) }
                        IconButton(onClick = { autoScrolling = false }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Stop auto-scroll", tint = readerScheme.error)
                        }
                    }
                }
            }
        }

        // "Back to Audio" anti-fight pill when user manually scrolls away during TTS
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

        // Top Translucent HUD (with statusBarsPadding!)
        AnimatedVisibility(
            visible = showHud,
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
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = readerScheme.onSurface)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(chapterTitle, style = MaterialTheme.typography.titleSmall, color = readerScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Ch. ${currentChapterIndex + 1}/$totalChapters · Book ${"%.0f".format(bookPct)}%", style = MaterialTheme.typography.labelSmall, color = readerScheme.onSurfaceVariant)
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
            visible = ttsState.isPlaying || ttsState.isPaused,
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

        // Bottom Reader HUD with Draggable Progress Scrubber + Checkpoint Undo!
        AnimatedVisibility(
            visible = showHud,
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
                    // Checkpoint Undo Chip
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

                    // Chapter Scrubber Row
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

                    // 5 Core Quick Actions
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
                            } else if (displayText.isNotBlank()) {
                                applyTtsPrefs(container, prefs)
                                ttsAutoFollow = true
                                val startIdx = if (prefs.pagedMode) {
                                    pages.getOrNull(pagerState.currentPage)?.firstOrNull()?.globalParagraphIndex ?: 0
                                } else (listState.firstVisibleItemIndex - 1).coerceAtLeast(0)
                                val fromText = paragraphs.drop(startIdx).joinToString("\n\n").ifBlank { displayText }
                                container.ttsController.startReading(fromText, 0) {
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
                        IconButton(onClick = { showAppearanceSheet = true }) {
                            Icon(Icons.Rounded.TextFields, contentDescription = "Appearance", tint = readerScheme.onSurface)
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
    }

    if (showAppearanceSheet) {
        ReaderAppearanceSheet(
            prefs = prefs,
            readerScheme = readerScheme,
            onDismiss = { showAppearanceSheet = false },
            onUpdateTheme = { scope.launch { container.preferencesStore.updateReaderThemeOverride(it) } },
            onUpdateFont = { scope.launch { container.preferencesStore.updateReaderFont(it) } },
            onUpdateFontSize = { scope.launch { container.preferencesStore.updateFontSize(it) } },
            onUpdateLineHeight = { scope.launch { container.preferencesStore.updateLineHeight(it) } },
            onUpdateParagraphSpacing = { scope.launch { container.preferencesStore.updateParagraphSpacing(it) } },
            onUpdateMargin = { scope.launch { container.preferencesStore.updateHorizontalMargin(it) } },
            onUpdateAlign = { scope.launch { container.preferencesStore.updateTextAlign(it) } },
            onUpdatePaged = { scope.launch { container.preferencesStore.updatePagedMode(it) } },
            onUpdateBionic = { scope.launch { container.preferencesStore.updateBionicReading(it) } },
            onUpdateVolumeKeys = { scope.launch { container.preferencesStore.updateVolumeKeyPaging(it) } },
            onUpdateKeepScreenOn = { scope.launch { container.preferencesStore.updateKeepScreenOn(it) } }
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
