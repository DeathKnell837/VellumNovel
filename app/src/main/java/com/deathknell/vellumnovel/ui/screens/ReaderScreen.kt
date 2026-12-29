package com.deathknell.vellumnovel.ui.screens

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.audio.ListenStatus
import com.deathknell.vellumnovel.data.local.AppThemeMode
import com.deathknell.vellumnovel.data.reader.ReaderMemory
import com.deathknell.vellumnovel.data.reader.ReaderProblem
import com.deathknell.vellumnovel.data.sources.SourceNames
import com.deathknell.vellumnovel.ui.components.SourceBrowserDialog
import com.deathknell.vellumnovel.ui.components.VellumSheet
import com.deathknell.vellumnovel.ui.screens.reader.AutoScrollBar
import com.deathknell.vellumnovel.ui.screens.reader.ContentsBody
import com.deathknell.vellumnovel.ui.screens.reader.FixTextBody
import com.deathknell.vellumnovel.ui.screens.reader.FloatingChip
import com.deathknell.vellumnovel.ui.screens.reader.GesturesCard
import com.deathknell.vellumnovel.ui.screens.reader.ListenBar
import com.deathknell.vellumnovel.ui.screens.reader.MoreBody
import com.deathknell.vellumnovel.ui.screens.reader.PAGE_TOP
import com.deathknell.vellumnovel.ui.screens.reader.PagedText
import com.deathknell.vellumnovel.ui.screens.reader.Panel
import com.deathknell.vellumnovel.ui.screens.reader.ParagraphBody
import com.deathknell.vellumnovel.ui.screens.reader.ProblemPage
import com.deathknell.vellumnovel.ui.screens.reader.ReaderBottomBar
import com.deathknell.vellumnovel.ui.screens.reader.ReaderState
import com.deathknell.vellumnovel.ui.screens.reader.ReaderTopBar
import com.deathknell.vellumnovel.ui.screens.reader.ScrollingText
import com.deathknell.vellumnovel.ui.screens.reader.SearchBody
import com.deathknell.vellumnovel.ui.screens.reader.Sheet
import com.deathknell.vellumnovel.ui.screens.reader.TextGestures
import com.deathknell.vellumnovel.ui.screens.reader.TextLook
import com.deathknell.vellumnovel.ui.screens.reader.TextPanel
import com.deathknell.vellumnovel.ui.screens.reader.VoicesBody
import com.deathknell.vellumnovel.ui.screens.reader.VolumeKeys
import com.deathknell.vellumnovel.ui.screens.reader.WayBackIcon
import com.deathknell.vellumnovel.ui.screens.reader.detectTextGestures
import com.deathknell.vellumnovel.ui.theme.colorSchemeFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import java.util.Date
import androidx.compose.ui.graphics.luminance

private const val CHAPTER_KEY = "reader_chapter"

/** Lines longer than this are hard to follow on a tablet or a phone held sideways. */
private val WIDEST_TEXT = 680.dp
private val PAGE_BOTTOM = 18.dp

@Composable
fun ReaderScreen(
    container: AppContainer,
    novelId: String,
    initialChapterIndex: Int,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    /** Opens the page of the book. Without it the buttons that lead there go back instead. */
    onOpenBook: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val say by rememberUpdatedState(onMessage)
    val state = remember(novelId) { ReaderState(novelId, container, ReaderMemory(context), scope) { say(it) } }
    ReaderScreen(state, container, initialChapterIndex, onBack, onMessage, onOpenBook ?: onBack)
}

@Composable
internal fun ReaderScreen(
    state: ReaderState,
    container: AppContainer,
    initialChapterIndex: Int,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    onOpenBook: () -> Unit
) {
    val chosen = remember(state.prefs.readerThemeOverride) { AppThemeMode.entries.firstOrNull { it.name == state.prefs.readerThemeOverride } }
    val scheme = chosen?.let(::colorSchemeFor) ?: MaterialTheme.colorScheme
    KeepWorking(state, container, initialChapterIndex)
    MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography) {
        WindowLook(state)
        Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground, modifier = Modifier.fillMaxSize()) {
            Page(state, container, onBack, onOpenBook)
        }
        Sheets(state, container, onMessage)
    }
}

/** The jobs behind the page: loading, saving the place, following the voice, counting time. */
@Composable
private fun KeepWorking(state: ReaderState, container: AppContainer, initialChapterIndex: Int) {
    // The address of this screen names the chapter it was opened with. After Android closed the app
    // in the background, the chapter that was on screen counts.
    val registry = LocalSaveableStateRegistry.current
    DisposableEffect(state, registry) {
        val kept = registry?.consumeRestored(CHAPTER_KEY) as? Int
        val entry = registry?.registerProvider(CHAPTER_KEY) { state.chapterToKeep.takeIf { it >= 0 } ?: kept }
        state.begin(kept ?: initialChapterIndex)
        onDispose { entry?.unregister() }
    }
    LaunchedEffect(state) { container.preferencesStore.preferencesFlow.collect(state::usePreferences) }
    LaunchedEffect(state) { state.watchMarks() }
    LaunchedEffect(state) { state.watchVoice() }
    LaunchedEffect(state) { state.keepPagesReady() }
    LaunchedEffect(state) { state.followPosition() }
    LaunchedEffect(state) { state.keepPlaceSaved() }

    val owner = LocalLifecycleOwner.current
    DisposableEffect(state, owner) {
        val watcher = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> state.inFront()
                // Paused comes first, and a phone short of memory may not wait for stopped.
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> state.leftFront()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(watcher)
        onDispose {
            owner.lifecycle.removeObserver(watcher)
            state.leftFront()
        }
    }

    DisposableEffect(state) {
        val stop = VolumeKeys.listen { up, repeated ->
            val reading = state.prefs.volumeKeyPaging && state.hasBook && state.problem == null &&
                state.sheet == Sheet.NONE && state.picked == null && !state.siteDialog && !state.listening.isPlaying
            if (reading) state.turn(forward = !up, repeated = repeated)
            reading
        }
        onDispose(stop)
    }

    val density = LocalDensity.current.density
    LaunchedEffect(state, state.holdScrolling) {
        if (state.holdScrolling) state.runText { state.scrollSpeed * density }
    }
    LaunchedEffect(state, state.autoScrolling) {
        while (state.autoScrolling) {
            try {
                state.runText { state.scrollSpeed * density }
            } catch (e: CancellationException) {
                // A finger moved the text. Go on when it lets go.
                ensureActive()
                snapshotFlow { state.fingerDown || state.list.isScrollInProgress }.first { !it }
                delay(400)
            }
        }
    }
    LaunchedEffect(state) {
        state.list.interactionSource.interactions.collect { if (it is DragInteraction.Start) state.movedByHand() }
    }
    LaunchedEffect(state) {
        state.pager.interactionSource.interactions.collect { if (it is DragInteraction.Start) state.movedByHand() }
    }
    LaunchedEffect(state.returnSpot) {
        if (state.returnSpot != null) {
            delay(12_000)
            state.returnSpot = null
        }
    }
    LaunchedEffect(state.hasBook) {
        if (state.hasBook && !state.memory.gesturesShown) {
            state.memory.gesturesShown = true
            state.showGestures = true
        }
    }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** Phone bars, brightness and the screen staying on, put back when the reader closes. */
@Composable
private fun WindowLook(state: ReaderState) {
    val view = LocalView.current
    val window = LocalContext.current.activity()?.window ?: return
    val lightPage = MaterialTheme.colorScheme.background.luminance() > 0.5f
    val listening = state.listening.isActive || state.listening.status == ListenStatus.FAILED
    val barsShown = state.menus || state.panel != Panel.NONE || state.problem != null

    DisposableEffect(window) {
        val bars = WindowCompat.getInsetsController(window, view)
        val lightStatus = bars.isAppearanceLightStatusBars
        val lightNavigation = bars.isAppearanceLightNavigationBars
        onDispose {
            bars.isAppearanceLightStatusBars = lightStatus
            bars.isAppearanceLightNavigationBars = lightNavigation
            bars.show(WindowInsetsCompat.Type.systemBars())
            view.keepScreenOn = false
            window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        }
    }
    LaunchedEffect(window, lightPage) {
        val bars = WindowCompat.getInsetsController(window, view)
        bars.isAppearanceLightStatusBars = lightPage
        bars.isAppearanceLightNavigationBars = lightPage
    }
    LaunchedEffect(window, barsShown, listening) {
        val bars = WindowCompat.getInsetsController(window, view)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        when {
            barsShown -> bars.show(WindowInsetsCompat.Type.systemBars())
            // The bar of the voice sits on the phone's buttons. Hiding them would move the text.
            listening -> {
                bars.show(WindowInsetsCompat.Type.navigationBars())
                bars.hide(WindowInsetsCompat.Type.statusBars())
            }
            else -> bars.hide(WindowInsetsCompat.Type.systemBars())
        }
    }
    val brightness = state.brightness
    LaunchedEffect(window, brightness) {
        window.attributes = window.attributes.apply {
            screenBrightness = brightness?.coerceIn(0.01f, 1f) ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
    }
    val awake = state.prefs.keepScreenOn || state.autoScrolling || state.holdScrolling
    SideEffect { view.keepScreenOn = awake }
}

@Composable
private fun Page(state: ReaderState, container: AppContainer, onBack: () -> Unit, onOpenBook: () -> Unit) {
    val listening = state.listening.isActive || state.listening.status == ListenStatus.FAILED
    val problem = state.problem
    val bars = state.menus || problem != null

    BackHandler(state.panel != Panel.NONE || state.pickMode || state.autoScrolling || state.showGestures) {
        state.panel = Panel.NONE
        state.pickMode = false
        state.autoScrolling = false
        state.showGestures = false
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tall = maxHeight
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                TextArea(state, onOpenBook)
                if (state.loading) Loading()
                if (problem != null) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        ProblemPage(state, problem) { if (problem.kind == ReaderProblem.Kind.BOOK_GONE) onBack() else onOpenBook() }
                    }
                }
                val dim = state.brightness ?: 0f
                if (dim < 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = -dim)))

                SlidingBar(bars, fromTop = true, Modifier.align(Alignment.TopCenter)) { ReaderTopBar(state, onBack) }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    val chip = Modifier.padding(bottom = 16.dp)
                    when {
                        state.panel != Panel.NONE || problem != null -> Unit
                        state.returnSpot != null -> FloatingChip("Back to where you were", WayBackIcon, state::goBackToSpot, chip)
                        listening && !state.followVoice -> FloatingChip("Go to the voice", null, state::followAgain, chip)
                    }
                    if (state.pickMode) {
                        FloatingChip("Tap a paragraph, or cancel", null, { state.pickMode = false }, chip.navigationBarsPadding())
                    }
                    if (state.autoScrolling && !bars) AutoScrollBar(state)
                    SlidingBar(bars, fromTop = false) { ReaderBottomBar(state, padForNavigation = !listening) }
                }
                if (state.showGestures && !bars) {
                    GesturesCard(state, { state.showGestures = false }, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp))
                }
            }
            if (listening) ListenBar(state, container, padForNavigation = true)
            else if (state.statusLine && problem == null) StatusLine(state)
        }
        if (state.panel == Panel.TEXT) {
            TextPanel(state, container, maxHeight = (tall * 0.56f).coerceAtMost(520.dp), Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun SlidingBar(shown: Boolean, fromTop: Boolean, modifier: Modifier = Modifier, bar: @Composable () -> Unit) {
    val sign = if (fromTop) -1 else 1
    AnimatedVisibility(
        visible = shown,
        enter = fadeIn(tween(140)) + slideInVertically(tween(160)) { sign * it / 3 },
        exit = fadeOut(tween(120)) + slideOutVertically(tween(140)) { sign * it / 3 },
        modifier = modifier
    ) { bar() }
}

@Composable
private fun TextArea(state: ReaderState, onOpenBook: () -> Unit) {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val fonts = LocalFontFamilyResolver.current
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val haptics = LocalHapticFeedback.current
    // Room for the camera and the phone's status line stays free also while that line is hidden, so
    // the text doesn't jump when the menus come and go.
    val top = with(density) { WindowInsets.statusBarsIgnoringVisibility.getTop(density).toDp() }

    BoxWithConstraints(Modifier.fillMaxSize().padding(top = top)) {
        val settings = state.text
        val margin: Dp = maxOf(settings.margin.dp, (maxWidth - WIDEST_TEXT) / 2)
        val widthPx = constraints.maxWidth - with(density) { margin.roundToPx() } * 2
        val pagePx = if (state.paged) with(density) { constraints.maxHeight - (PAGE_TOP + PAGE_BOTTOM).roundToPx() } else 0
        val loaded = state.prefs.isLoaded
        val look = remember(settings, widthPx, pagePx, density, fonts, direction, measurer) {
            TextLook(settings, widthPx, pagePx.coerceAtLeast(1), measurer, { TextMeasurer(fonts, density, direction, 0) }, density)
        }
        if (!loaded) return@BoxWithConstraints
        remember(state, look) { state.useLook(look) }

        val wide = constraints.maxWidth.toFloat()
        val on = remember(state, wide, density) { Touches(state, wide, with(density) { PAGE_TOP.toPx() }) { haptics.performHapticFeedback(HapticFeedbackType.LongPress) } }
        Box(
            Modifier
                .fillMaxSize()
                .semantics {
                    // Reading with a screen reader needs a way to the menu that isn't a spot on the page.
                    onClick("Show or hide the menu") {
                        state.menus = !state.menus
                        true
                    }
                }
                .pointerInput(on) { detectTextGestures(on) }
        ) {
            if (state.paged) PagedText(state, margin, onOpenBook) else ScrollingText(state, look, margin, onOpenBook)
        }
    }
}

private class Touches(private val state: ReaderState, private val width: Float, private val pageTop: Float, private val buzz: () -> Unit) : TextGestures {
    private val covered get() = state.menus || state.panel != Panel.NONE || state.pickMode || state.showGestures

    override val holdRuns get() = state.prefs.holdToScroll && !state.paged && !covered && !state.autoScrolling

    override fun waitsForSecondTap(at: Offset) = !covered && !state.autoScrolling && side(at) == 0

    override fun onFinger(down: Boolean) {
        state.fingerDown = down
        if (down) state.touched()
    }

    override fun onTap(at: Offset) {
        when {
            state.pickMode -> pick(at)
            state.showGestures -> state.showGestures = false
            state.panel != Panel.NONE -> state.panel = Panel.NONE
            state.menus -> state.menus = false
            state.autoScrolling -> state.autoScrolling = false
            side(at) != 0 -> state.turn(forward = side(at) > 0)
            else -> state.menus = true
        }
    }

    override fun onDoubleTap(at: Offset) {
        buzz()
        pick(at)
    }

    override fun onHoldRun(running: Boolean) {
        if (running) buzz()
        state.holdScrolling = running
    }

    override fun onLongPress(at: Offset) {
        if (covered) return
        buzz()
        pick(at)
    }

    private fun pick(at: Offset) = state.pick(if (state.paged) at.y - pageTop else at.y)

    override fun wasMoving() = !state.autoScrolling && (state.list.isScrollInProgress || state.pager.isScrollInProgress)

    /** -1 on the left side of a page, 1 on the right, 0 in the middle and anywhere in scrolling text. */
    private fun side(at: Offset): Int = when {
        !state.paged || covered -> 0
        at.x < width * 0.28f -> -1
        at.x > width * 0.72f -> 1
        else -> 0
    }
}

@Composable
private fun Loading() {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(strokeWidth = 3.dp)
            Text("Getting the chapter", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Clock, battery and progress in one quiet line, for those who switch it on. */
@Composable
private fun StatusLine(state: ReaderState) {
    val context = LocalContext.current
    var battery by remember { mutableIntStateOf(-1) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                now = System.currentTimeMillis()
                if (intent?.action != Intent.ACTION_BATTERY_CHANGED) return
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                if (level >= 0 && scale > 0) battery = level * 100 / scale
            }
        }
        val both = IntentFilter(Intent.ACTION_BATTERY_CHANGED).apply { addAction(Intent.ACTION_TIME_TICK) }
        ContextCompat.registerReceiver(context, receiver, both, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    Row(Modifier.fillMaxWidth().height(30.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        val style = MaterialTheme.typography.bodySmall
        val clock = DateFormat.getTimeFormat(context).format(Date(now))
        Text(if (battery >= 0) "$clock · Battery $battery%" else clock, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(
            if (state.paged && state.pageCount > 0) "Page ${state.pageNumber} of ${state.pageCount}" else "${state.percent}% of chapter",
            style = style, color = color, maxLines = 1
        )
    }
}

@Composable
private fun Sheets(state: ReaderState, container: AppContainer, onMessage: (String) -> Unit) {
    val close = { state.sheet = Sheet.NONE }
    val closeAll = {
        state.sheet = Sheet.NONE
        state.menus = false
    }
    when (state.sheet) {
        Sheet.NONE -> Unit
        Sheet.CONTENTS -> VellumSheet(state.novel?.title ?: "Chapters", close) { ContentsBody(state, container, closeAll) }
        Sheet.MORE -> VellumSheet("More", close) { MoreBody(state, container) }
        Sheet.SEARCH -> VellumSheet("Find words", close) { SearchBody(state, container) }
        Sheet.FIX_TEXT -> VellumSheet("Clean up the text", close) { FixTextBody(state, container, onMessage) }
        Sheet.VOICES -> VellumSheet("Reading aloud", close) { VoicesBody(state, container) }
    }
    state.picked?.let { p ->
        VellumSheet("This paragraph", { state.picked = null }) {
            ParagraphBody(state, container, p, onMessage) { state.picked = null }
        }
    }
    if (state.siteDialog) {
        val problem = state.problem
        val url = problem?.url?.ifBlank { null } ?: state.here?.sourceUrl.orEmpty()
        val done = {
            state.siteDialog = false
            if (problem != null) state.retry()
        }
        if (url.startsWith("http")) {
            SourceBrowserDialog(url, problem?.site?.ifBlank { null } ?: SourceNames.of(state.novel?.sourceId.orEmpty()), onRetry = done, onDismiss = done)
        } else {
            SideEffect { state.siteDialog = false }
        }
    }
}
