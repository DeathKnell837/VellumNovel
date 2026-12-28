package com.deathknell.vellumnovel.audio

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.PlaybackParams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AudioStreamState(
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val currentTitle: String = "",
    val currentUrl: String = "",
    val currentChapterIndex: Int = -1,
    val positionMs: Int = 0,
    val durationMs: Int = 0,
    val playbackSpeed: Float = 1.0f,
    val error: String? = null
)

class AudioStreamController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var player: MediaPlayer? = null
    private var progressJob: Job? = null

    private val _state = MutableStateFlow(AudioStreamState())
    val state: StateFlow<AudioStreamState> = _state.asStateFlow()

    fun play(url: String, title: String, chapterIndex: Int, onCompleted: (() -> Unit)? = null) {
        if (url == _state.value.currentUrl && player != null) {
            togglePlayPause()
            return
        }
        releasePlayer()
        _state.update {
            it.copy(
                isBuffering = true,
                isPlaying = false,
                currentTitle = title,
                currentUrl = url,
                currentChapterIndex = chapterIndex,
                positionMs = 0,
                durationMs = 0,
                error = null
            )
        }
        runCatching {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                setDataSource(url)
                setOnPreparedListener {
                    it.playbackParams = PlaybackParams().setSpeed(_state.value.playbackSpeed)
                    it.start()
                    _state.update { s ->
                        s.copy(isBuffering = false, isPlaying = true, durationMs = it.duration.coerceAtLeast(0))
                    }
                    startTicker()
                }
                setOnCompletionListener {
                    _state.update { s -> s.copy(isPlaying = false, positionMs = s.durationMs) }
                    onCompleted?.invoke()
                }
                setOnErrorListener { _, _, extra ->
                    _state.update { s -> s.copy(isBuffering = false, isPlaying = false, error = "Stream error ($extra)") }
                    true
                }
                prepareAsync()
            }
            player = mp
        }.onFailure { e ->
            _state.update { it.copy(isBuffering = false, isPlaying = false, error = e.message ?: "Unable to stream audio") }
        }
    }

    fun togglePlayPause() {
        val mp = player ?: return
        if (mp.isPlaying) {
            mp.pause()
            _state.update { it.copy(isPlaying = false) }
        } else {
            mp.start()
            _state.update { it.copy(isPlaying = true) }
            startTicker()
        }
    }

    fun seekTo(ms: Int) {
        runCatching {
            player?.seekTo(ms.coerceIn(0, _state.value.durationMs))
            _state.update { it.copy(positionMs = ms.coerceIn(0, it.durationMs)) }
        }
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.75f, 2.0f)
        _state.update { it.copy(playbackSpeed = clamped) }
        runCatching {
            player?.let { mp ->
                if (mp.isPlaying) mp.playbackParams = mp.playbackParams.setSpeed(clamped)
            }
        }
    }

    fun stop() {
        releasePlayer()
        _state.value = AudioStreamState()
    }

    private fun startTicker() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (_state.value.isPlaying) {
                runCatching {
                    player?.let { mp ->
                        if (mp.isPlaying) {
                            _state.update { it.copy(positionMs = mp.currentPosition, durationMs = mp.duration.coerceAtLeast(0)) }
                        }
                    }
                }
                delay(500L)
            }
        }
    }

    private fun releasePlayer() {
        progressJob?.cancel()
        runCatching {
            player?.stop()
            player?.release()
        }
        player = null
    }

    fun release() = releasePlayer()
}
