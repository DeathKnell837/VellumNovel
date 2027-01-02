package com.deathknell.vellumnovel.ui.screens.media

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.SubcomposeAsyncImage
import com.deathknell.vellumnovel.data.media.MediaCenter
import com.deathknell.vellumnovel.data.media.MediaPart
import com.deathknell.vellumnovel.data.media.Playable
import com.deathknell.vellumnovel.data.media.StripMode
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.ui.components.MainButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Reads picture chapters: one long strip for webtoons, or page by page, left to right or right to left. */
@OptIn(ExperimentalFoundationApi::class, FlowPreview::class)
@Composable
fun PictureReaderScreen(center: MediaCenter, itemKey: String, startPart: Int, onBack: () -> Unit, onOpenPage: (String) -> Unit) {
    val item = remember(itemKey) { center.item(itemKey) } ?: run { onBack(); return }
    val settings by center.store.state.collectAsStateWithLifecycle()
    val mode = runCatching { StripMode.valueOf(settings.settings.stripMode) }.getOrDefault(StripMode.STRIP)
    val rtl = settings.settings.rightToLeft
    val savedBrightness = settings.settings.comicBrightness
    var sliderBrightness by remember(savedBrightness) { mutableStateOf(savedBrightness) }
    var parts by remember { mutableStateOf<List<MediaPart>>(emptyList()) }
    var partIndex by remember { mutableIntStateOf(startPart) }
    var pages by remember { mutableStateOf<List<String>?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    var bars by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val window = (context as? Activity)?.window

    DisposableEffect(settings.settings.keepScreenOn, window) {
        if (settings.settings.keepScreenOn) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            window?.attributes = window?.attributes?.apply {
                screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
        }
    }
    LaunchedEffect(window, sliderBrightness) {
        window?.attributes = window?.attributes?.apply {
            screenBrightness = sliderBrightness?.coerceIn(0.01f, 1f) ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
    }
    BackHandler(onBack = onBack)

    var tries by remember { mutableIntStateOf(0) }
    var onPage by remember { mutableIntStateOf(0) }
    // Where the slider is held. The page only changes when it is let go, so a long chapter isn't loaded on the way.
    var sliding by remember { mutableStateOf<Int?>(null) }
    var goTo by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(partIndex, tries) {
        pages = null; failed = null; sliding = null; goTo = null
        try {
            center.markOpened(item)
            if (parts.isEmpty()) parts = center.parts(item)
            if (parts.isNotEmpty()) center.markSeen(item, parts)
            val part = parts.getOrNull(partIndex) ?: throw PlainException("This chapter isn't there anymore.")
            pages = when (val p = center.open(item, part)) {
                is Playable.Pages -> p.urls.ifEmpty { throw PlainException("This chapter has no pages.") }
                is Playable.Web -> { onOpenPage(p.url); emptyList() }
                else -> throw PlainException("This is not a picture chapter.")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = PlainError.of(e)
        }
    }
    val part = parts.getOrNull(partIndex)
    val startPage = remember(partIndex) {
        center.store.progressOf(item.key)?.takeIf { it.partIndex == partIndex }?.position?.toInt() ?: 0
    }
    fun keep(page: Int, count: Int) { part?.let { center.store.record(item, it, page.toLong(), count.toLong()) } }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val list = pages
        when {
            failed != null -> Column(
                Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(failed.orEmpty(), color = Color.White, textAlign = TextAlign.Center)
                MainButton("Try again", { tries++ })
            }
            list == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            mode == StripMode.STRIP -> {
                val state = rememberLazyListState(initialFirstVisibleItemIndex = startPage.coerceIn(0, (list.size - 1).coerceAtLeast(0)))
                LaunchedEffect(list) { snapshotFlow { state.firstVisibleItemIndex }.collect { onPage = it.coerceAtMost(list.size - 1) } }
                LaunchedEffect(list, goTo) { goTo?.let { state.scrollToItem(it); goTo = null } }
                // The end of a strip is its last row, which is often seen without the last picture ever being the first on the screen.
                LaunchedEffect(list) {
                    snapshotFlow { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= list.size && list.isNotEmpty() }
                        .collect { end -> if (end) part?.let { center.store.finish(item.key, setOf(it.id), true) } }
                }
                LaunchedEffect(list) { snapshotFlow { state.firstVisibleItemIndex }.debounce(600).collect { keep(it, list.size) } }
                LazyColumn(state = state, modifier = Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { bars = !bars }) }) {
                    itemsIndexed(list, key = { i, u -> "$i$u" }) { _, url -> Picture(url, fit = ContentScale.FillWidth) }
                    item { ChapterEnd(partIndex, parts.size, onNext = { partIndex++ }) }
                }
            }
            else -> {
                val pager = rememberPagerState(initialPage = startPage.coerceIn(0, (list.size - 1).coerceAtLeast(0)), pageCount = { list.size })
                LaunchedEffect(list) { snapshotFlow { pager.currentPage }.collect { onPage = it } }
                LaunchedEffect(list, goTo) { goTo?.let { pager.scrollToPage(it); goTo = null } }
                LaunchedEffect(list) { snapshotFlow { pager.currentPage }.debounce(400).collect { keep(it, list.size) } }
                HorizontalPager(state = pager, reverseLayout = rtl, beyondViewportPageCount = 1, modifier = Modifier.fillMaxSize()) { i ->
                    ZoomPicture(list[i], onTap = { bars = !bars })
                }
            }
        }

        // Software dim layer for values below 0, matching the novel reader.
        val dim = sliderBrightness ?: 0f
        if (dim < 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = -dim)))

        AnimatedVisibility(bars, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
            Row(
                Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.78f)).statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text(item.title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(pages?.takeIf { it.isNotEmpty() }?.let { "Page ${onPage + 1} of ${it.size}" }, part?.title).joinToString(" · "),
                        color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        AnimatedVisibility(bars, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
            Column(
                Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.88f)).navigationBarsPadding().padding(horizontal = 10.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                val count = pages?.size ?: 0
                if (count > 1) Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val at = (sliding ?: onPage).coerceIn(0, count - 1)
                    Text("${at + 1}", color = Color.White, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 28.dp))
                    Slider(
                        value = at.toFloat(),
                        onValueChange = { sliding = it.roundToInt() },
                        onValueChangeFinished = { goTo = sliding; sliding = null },
                        valueRange = 0f..(count - 1).toFloat(),
                        modifier = Modifier.weight(1f).semantics { contentDescription = "Page" }
                    )
                    Text("$count", color = Color.White, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 28.dp))
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.LightMode, contentDescription = null, tint = Color.White)
                    Slider(
                        value = sliderBrightness ?: 0.5f,
                        onValueChange = { sliderBrightness = it },
                        onValueChangeFinished = { center.store.settings { it.copy(comicBrightness = sliderBrightness) } },
                        valueRange = -0.7f..1f,
                        modifier = Modifier.weight(1f).semantics { contentDescription = "Brightness" }
                    )
                    FilterChip(
                        selected = sliderBrightness == null,
                        onClick = {
                            val next = if (sliderBrightness == null) 0.5f else null
                            sliderBrightness = next
                            center.store.settings { it.copy(comicBrightness = next) }
                        },
                        label = { Text("Auto", maxLines = 1) }
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(onClick = { if (partIndex > 0) partIndex-- }, enabled = partIndex > 0) { Icon(Icons.Rounded.SkipPrevious, "Previous chapter", tint = Color.White.copy(alpha = if (partIndex > 0) 1f else 0.35f)) }
                    FilterChip(selected = mode == StripMode.STRIP, onClick = { center.store.settings { it.copy(stripMode = StripMode.STRIP.name) } }, label = { Text("Strip", maxLines = 1) })
                    FilterChip(selected = mode == StripMode.PAGES, onClick = { center.store.settings { it.copy(stripMode = StripMode.PAGES.name) } }, label = { Text("Pages", maxLines = 1) })
                    if (mode == StripMode.PAGES) FilterChip(selected = rtl, onClick = { center.store.settings { it.copy(rightToLeft = !rtl) } }, label = { Text("From right", maxLines = 1) })
                    Box(Modifier.weight(1f))
                    IconButton(onClick = { if (partIndex < parts.size - 1) partIndex++ }, enabled = partIndex < parts.size - 1) { Icon(Icons.Rounded.SkipNext, "Next chapter", tint = Color.White.copy(alpha = if (partIndex < parts.size - 1) 1f else 0.35f)) }
                }
            }
        }
    }
}

@Composable
private fun Picture(url: String, fit: ContentScale) {
    // A page that didn't come is asked for again on a tap, without loading the whole chapter anew.
    var tries by remember(url) { mutableIntStateOf(0) }
    key(tries) { SubcomposeAsyncImage(
        model = url,
        contentDescription = null,
        contentScale = fit,
        modifier = Modifier.fillMaxWidth(),
        loading = { Box(Modifier.fillMaxWidth().heightIn(min = 420.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } },
        error = { Box(Modifier.fillMaxWidth().heightIn(min = 220.dp).clickable { tries++ }, contentAlignment = Alignment.Center) { Text("This page did not load. Tap to try again", color = Color.White) } }
    ) }
}

@Composable
private fun ZoomPicture(url: String, onTap: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var x by remember { mutableFloatStateOf(0f) }
    var y by remember { mutableFloatStateOf(0f) }
    val zoom = rememberTransformableState { z, pan, _ ->
        scale = (scale * z).coerceIn(1f, 4f)
        if (scale > 1f) { x += pan.x; y += pan.y } else { x = 0f; y = 0f }
    }
    Box(
        Modifier.fillMaxSize()
            .pointerInput(Unit) { detectTapGestures(onTap = { onTap() }, onDoubleTap = { if (scale > 1f) { scale = 1f; x = 0f; y = 0f } else scale = 2.2f }) }
            .transformable(zoom, canPan = { scale > 1f }),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.graphicsLayer(scaleX = scale, scaleY = scale, translationX = x, translationY = y)) { Picture(url, ContentScale.Fit) }
    }
}

@Composable
private fun ChapterEnd(index: Int, count: Int, onNext: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("End of the chapter", color = Color.White, style = MaterialTheme.typography.titleMedium)
        if (index < count - 1) MainButton("Next chapter", onNext)
    }
}
