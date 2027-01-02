package com.deathknell.vellumnovel.ui.screens.media

import android.annotation.SuppressLint
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Rational
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ClosedCaptionDisabled
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem as ExoItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.deathknell.vellumnovel.VellumApplication
import com.deathknell.vellumnovel.data.media.MediaCenter
import com.deathknell.vellumnovel.data.media.MediaItem
import com.deathknell.vellumnovel.data.media.MediaPart
import com.deathknell.vellumnovel.data.media.Playable
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.ui.theme.Section
import com.deathknell.vellumnovel.ui.theme.SectionTheme
import com.deathknell.vellumnovel.ui.theme.VellumNovelTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * Plays anime and films on a screen of its own: full screen, turned sideways, and small in a corner when
 * you leave it (files only; YouTube's player stays its own size).
 */
class PlayerActivity : ComponentActivity() {
    private var canShrink = false
    private var playing = false
    var inPicture by mutableStateOf(false)
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val center = (application as VellumApplication).container.media
        val key = intent.getStringExtra(EXTRA_ITEM).orEmpty()
        val part = intent.getIntExtra(EXTRA_PART, 0)
        setContent {
            VellumNovelTheme {
                SectionTheme(Section.WATCH) {
                    PlayerScreen(center, key, part, this, onClose = ::finish, onCanShrink = { shrink, isPlaying -> canShrink = shrink; playing = isPlaying })
                }
            }
        }
    }

    fun shrink() {
        if (!canShrink || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching { enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()) }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (playing) shrink()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPicture = isInPictureInPictureMode
    }

    companion object {
        private const val EXTRA_ITEM = "item"
        private const val EXTRA_PART = "part"
        fun open(context: Context, item: MediaItem, part: Int) {
            context.startActivity(Intent(context, PlayerActivity::class.java).putExtra(EXTRA_ITEM, item.key).putExtra(EXTRA_PART, part))
        }
    }
}

@Composable
private fun PlayerScreen(
    center: MediaCenter,
    itemKey: String,
    startPart: Int,
    activity: PlayerActivity,
    onClose: () -> Unit,
    onCanShrink: (Boolean, Boolean) -> Unit
) {
    val item = remember(itemKey) { center.item(itemKey) }
    if (item == null) { LaunchedEffect(Unit) { onClose() }; return }
    var parts by remember { mutableStateOf<List<MediaPart>>(emptyList()) }
    var index by remember { mutableIntStateOf(startPart) }
    var playable by remember { mutableStateOf<Playable?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }

    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(index, tries) {
        playable = null; failed = null
        try {
            if (parts.isEmpty()) parts = center.parts(item)
            playable = center.open(item, parts.getOrNull(index) ?: throw PlainException("This episode isn't there anymore."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = PlainError.of(e)
        }
    }
    val part = parts.getOrNull(index)
    val next = {
        // YouTube's player doesn't tell where it is. Going on to the next one is the sign that this one is watched.
        if (playable is Playable.YouTube) part?.let { center.store.finish(item.key, setOf(it.id), true) }
        if (index < parts.size - 1) index++
    }
    val previous = { if (index > 0) index-- }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (val p = playable) {
            null -> if (failed != null) Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(failed.orEmpty(), color = Color.White)
                Row {
                    TextButton(onClick = onClose) { Text("Close") }
                    TextButton(onClick = { tries++ }) { Text("Try again") }
                }
            } else CircularProgressIndicator(Modifier.align(Alignment.Center))
            is Playable.Video -> {
                LaunchedEffect(p) { onCanShrink(true, true) }
                FilePlayer(center, item, part!!, p, activity, hasNext = index < parts.size - 1, hasPrevious = index > 0,
                    onNext = next, onPrevious = previous, onClose = onClose, onPlaying = { onCanShrink(true, it) })
            }
            is Playable.YouTube -> {
                LaunchedEffect(p) { onCanShrink(false, false); center.store.record(item, part!!, 0, 0) }
                YouTubePlayer(p.videoId, item.title, part?.title.orEmpty(), hasNext = index < parts.size - 1, hasPrevious = index > 0,
                    onNext = next, onPrevious = previous, onClose = onClose)
            }
            is Playable.Web, is Playable.Pages -> LaunchedEffect(p) { onClose() }
        }
    }
}

private fun timeText(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@Composable
private fun FilePlayer(
    center: MediaCenter,
    item: MediaItem,
    part: MediaPart,
    video: Playable.Video,
    activity: PlayerActivity,
    hasNext: Boolean,
    hasPrevious: Boolean,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onClose: () -> Unit,
    onPlaying: (Boolean) -> Unit
) {
    val context = activity
    val player = remember(video.url, video.headers) {
        val ua = video.headers.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
            ?: com.deathknell.vellumnovel.data.media.MEDIA_USER_AGENT
        val extraHeaders = video.headers.filterKeys { !it.equals("User-Agent", ignoreCase = true) }
        val web = androidx.media3.datasource.DefaultHttpDataSource.Factory()
            .setUserAgent(ua)
            .setAllowCrossProtocolRedirects(true)
            .apply { if (extraHeaders.isNotEmpty()) setDefaultRequestProperties(extraHeaders) }
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(context, web)))
            .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000).build().apply {
            val subs = video.subtitles.map { s ->
                ExoItem.SubtitleConfiguration.Builder(Uri.parse(s.url))
                    .setMimeType(if (s.url.endsWith(".vtt", true)) MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP)
                    .setLabel(s.label).setLanguage(s.lang.ifBlank { null }).build()
            }
            val itemBuilder = ExoItem.Builder().setUri(video.url).setSubtitleConfigurations(subs)
            if (video.url.contains(".m3u8", ignoreCase = true)) itemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
            setMediaItem(itemBuilder.build())
            center.store.progressOf(item.key)?.takeIf { it.partId == part.id && it.position < it.length - 15_000 }?.let { seekTo(it.position) }
            prepare(); playWhenReady = true
        }
    }
    var isPlaying by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(0L) }
    var length by remember { mutableLongStateOf(0L) }
    var buffering by remember { mutableStateOf(true) }
    // Without this a video that can't be played leaves a black screen and no word about it.
    var broken by remember(player) { mutableStateOf(false) }
    var controls by remember { mutableStateOf(true) }
    // Locked, a touch does nothing but show the way to unlock.
    var locked by remember { mutableStateOf(false) }
    var showUnlock by remember { mutableStateOf(false) }
    var captions by remember { mutableStateOf(video.subtitles.isNotEmpty()) }
    var speedIndex by remember { mutableIntStateOf(1) }
    val speeds = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
    var hint by remember { mutableStateOf<String?>(null) }
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var brightness by remember {
        mutableFloatStateOf(runCatching { Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f }.getOrDefault(0.5f))
    }
    var volume by remember { mutableFloatStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)) }

    fun save() { if (player.duration > 0) center.store.record(item, part, player.currentPosition, player.duration) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) { broken = true; buffering = false; save() }
            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing; onPlaying(playing); if (!playing) save() }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_ENDED) { save(); if (hasNext) onNext() }
            }
        }
        player.addListener(listener)
        onDispose { save(); player.removeListener(listener); player.release() }
    }
    LaunchedEffect(player) {
        var n = 0
        while (true) {
            position = player.currentPosition; length = player.duration.coerceAtLeast(0)
            if (++n % 10 == 0 && isPlaying) save()
            delay(500)
        }
    }
    LaunchedEffect(captions) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !captions).setPreferredTextLanguage(null).setSelectUndeterminedTextLanguage(true).build()
    }
    LaunchedEffect(controls, isPlaying) { if (controls && isPlaying) { delay(3500); controls = false } }
    LaunchedEffect(showUnlock) { if (showUnlock) { delay(3000); showUnlock = false } }
    BackHandler(enabled = locked) { showUnlock = true }
    LaunchedEffect(hint) { if (hint != null) { delay(900); hint = null } }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    this.player = player
                }
            },
            modifier = Modifier.fillMaxSize()
        )
        if (activity.inPicture) return@Box

        // Left side: brightness. Right side: volume. Double tap a side to skip 10 seconds.
        Box(
            Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { controls = !controls },
                        onDoubleTap = { o ->
                            if (o.x < size.width / 2f) { player.seekBack(); hint = "-10 s" } else { player.seekForward(); hint = "+10 s" }
                        }
                    )
                }
                .pointerInput(Unit) {
                    var left = true
                    detectVerticalDragGestures(onDragStart = { left = it.x < size.width / 2f }) { _, dy ->
                        val step = -dy / (size.height * 0.8f)
                        if (left) {
                            brightness = (brightness + step).coerceIn(0.02f, 1f)
                            activity.window.attributes = activity.window.attributes.apply { screenBrightness = brightness }
                            hint = "Brightness ${(brightness * 100).toInt()}%"
                        } else {
                            volume = (volume + step).coerceIn(0f, 1f)
                            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                            audio.setStreamVolume(AudioManager.STREAM_MUSIC, (volume * max).toInt(), 0)
                            hint = "Volume ${(volume * 100).toInt()}%"
                        }
                    }
                }
        )
        if (locked) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { showUnlock = true } }) {
            if (showUnlock) Row(
                Modifier.align(Alignment.CenterStart).safeDrawingPadding().padding(24.dp).background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(24.dp))
                    .clickable { locked = false; showUnlock = false; controls = true }.padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Rounded.LockOpen, null, tint = Color.White)
                Text("Unlock", color = Color.White, style = MaterialTheme.typography.titleMedium)
            }
        }
        if (buffering) CircularProgressIndicator(Modifier.align(Alignment.Center))
        if (broken) Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("This video stopped loading. Check your connection, then try again.", color = Color.White)
            TextButton(onClick = { broken = false; buffering = true; player.prepare(); player.play() }) { Text("Try again") }
        }
        hint?.let { h ->
            Row(
                Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(16.dp)).padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (h.startsWith("Brightness")) Icon(Icons.Rounded.BrightnessMedium, null, tint = Color.White)
                if (h.startsWith("Volume")) Icon(Icons.Rounded.VolumeUp, null, tint = Color.White)
                Text(h, color = Color.White, style = MaterialTheme.typography.titleMedium)
            }
        }
        if (controls && !locked) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.38f)))
            Row(Modifier.align(Alignment.TopStart).fillMaxWidth().safeDrawingPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text(item.title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (part.title != "Play") Text(part.title, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                }
                IconButton(onClick = { locked = true; controls = false; showUnlock = true }) { Icon(Icons.Rounded.Lock, "Lock the screen", tint = Color.White) }
                TextButton(onClick = { speedIndex = (speedIndex + 1) % speeds.size; player.setPlaybackSpeed(speeds[speedIndex]) }) {
                    Text("${speeds[speedIndex]}x", color = Color.White)
                }
                if (video.subtitles.isNotEmpty()) IconButton(onClick = { captions = !captions }) {
                    Icon(if (captions) Icons.Rounded.ClosedCaption else Icons.Rounded.ClosedCaptionDisabled, if (captions) "Subtitles on" else "Subtitles off", tint = Color.White)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) IconButton(onClick = { activity.shrink() }) {
                    Icon(Icons.Rounded.PictureInPictureAlt, "Small window", tint = Color.White)
                }
            }
            Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onPrevious, enabled = hasPrevious) { Icon(Icons.Rounded.SkipPrevious, "Previous episode", tint = if (hasPrevious) Color.White else Color.Gray) }
                IconButton(onClick = { player.seekBack() }) { Icon(Icons.Rounded.Replay10, "Back 10 seconds", tint = Color.White, modifier = Modifier.size(34.dp)) }
                IconButton(onClick = { if (player.isPlaying) player.pause() else player.play() }, modifier = Modifier.size(72.dp)) {
                    Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (isPlaying) "Pause" else "Play", tint = Color.White, modifier = Modifier.size(56.dp))
                }
                IconButton(onClick = { player.seekForward() }) { Icon(Icons.Rounded.Forward10, "Forward 10 seconds", tint = Color.White, modifier = Modifier.size(34.dp)) }
                IconButton(onClick = onNext, enabled = hasNext) { Icon(Icons.Rounded.SkipNext, "Next episode", tint = if (hasNext) Color.White else Color.Gray) }
            }
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(timeText(position), color = Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(64.dp))
                Slider(
                    value = if (length > 0) position.toFloat() / length else 0f,
                    onValueChange = { f -> if (length > 0) { position = (f * length).toLong(); player.seekTo(position) } },
                    modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = MaterialTheme.colorScheme.primary)
                )
                Text(timeText(length), color = Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** YouTube's own embedded player, as YouTube lets apps show it. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YouTubePlayer(
    videoId: String,
    title: String,
    partTitle: String,
    hasNext: Boolean,
    hasPrevious: Boolean,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onClose: () -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().safeDrawingPadding().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Color.White) }
            Text(if (partTitle == "Watch") title else partTitle, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            IconButton(onClick = onPrevious, enabled = hasPrevious) { Icon(Icons.Rounded.SkipPrevious, "Previous episode", tint = if (hasPrevious) Color.White else Color.Gray) }
            IconButton(onClick = onNext, enabled = hasNext) { Icon(Icons.Rounded.SkipNext, "Next episode", tint = if (hasNext) Color.White else Color.Gray) }
            // Some channels don't let their videos play outside YouTube. Then the YouTube app plays it.
            val context = androidx.compose.ui.platform.LocalContext.current
            TextButton(onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$videoId"))) }
            }) { Text("Open in YouTube", color = Color.White) }
        }
        AndroidView(
            factory = { ctx ->
                val holder = FrameLayout(ctx)
                val web = WebView(ctx).apply {
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    setBackgroundColor(android.graphics.Color.BLACK)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    webViewClient = object : WebViewClient() {
                        // Links out of the player open in the phone's browser, not here.
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            if (request.url.path?.startsWith("/embed/") == true) return false
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
                            return true
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        private var full: View? = null
                        override fun onShowCustomView(view: View, callback: CustomViewCallback) { full = view; holder.addView(view) }
                        override fun onHideCustomView() { full?.let(holder::removeView); full = null }
                    }
                }
                holder.addView(web)
                holder.tag = web
                holder
            },
            update = { holder ->
                val web = holder.tag as WebView
                if (web.tag != videoId) {
                    web.tag = videoId
                    web.loadUrl(
                        "https://www.youtube.com/embed/$videoId?playsinline=1&autoplay=1&rel=0",
                        mapOf("Referer" to "https://com.deathknell.vellumnovel")
                    )
                }
            },
            onRelease = { holder -> (holder.tag as? WebView)?.destroy() },
            modifier = Modifier.fillMaxSize()
        )
    }
}
