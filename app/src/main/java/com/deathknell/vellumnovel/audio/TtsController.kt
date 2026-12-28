package com.deathknell.vellumnovel.audio

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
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
import java.util.Locale

data class TtsState(
    val isReady: Boolean = false,
    val isPlaying: Boolean = false,
    val isPaused: Boolean = false,
    val currentSentenceIndex: Int = -1,
    val totalSentences: Int = 0,
    val currentSentenceText: String = "",
    val speed: Float = 1.0f,
    val pitch: Float = 1.0f,
    val sleepTimerRemainingSec: Int = 0,
    val availableVoices: List<String> = emptyList(),
    val selectedVoiceName: String = ""
)

class TtsController(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tts: TextToSpeech? = null
    private var sentences: List<String> = emptyList()
    private var voiceMap: Map<String, Voice> = emptyMap()
    private var sleepJob: Job? = null
    private var onChapterFinished: (() -> Unit)? = null

    private val _state = MutableStateFlow(TtsState())
    val state: StateFlow<TtsState> = _state.asStateFlow()

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.getDefault()
                val voices = runCatching {
                    tts?.voices?.filter { it.locale.language == Locale.getDefault().language || it.locale.language == "en" }
                        ?.sortedBy { it.name }.orEmpty()
                }.getOrDefault(emptyList())
                voiceMap = voices.associateBy { it.name }
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        val idx = utteranceId?.removePrefix("s_")?.toIntOrNull() ?: return
                        scope.launch {
                            _state.update {
                                it.copy(
                                    isPlaying = true,
                                    isPaused = false,
                                    currentSentenceIndex = idx,
                                    currentSentenceText = sentences.getOrNull(idx).orEmpty()
                                )
                            }
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        val idx = utteranceId?.removePrefix("s_")?.toIntOrNull() ?: return
                        scope.launch {
                            if (!_state.value.isPlaying) return@launch
                            if (idx + 1 < sentences.size) {
                                speakSentence(idx + 1)
                            } else {
                                _state.update { it.copy(isPlaying = false, isPaused = false, currentSentenceIndex = -1) }
                                onChapterFinished?.invoke()
                            }
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        scope.launch { _state.update { it.copy(isPlaying = false) } }
                    }
                })
                _state.update { it.copy(isReady = true, availableVoices = voices.map { v -> v.name }) }
            }
        }
    }

    fun startReading(text: String, startIndex: Int = 0, onFinished: () -> Unit) {
        onChapterFinished = onFinished
        sentences = splitIntoSentences(text)
        if (sentences.isEmpty()) return
        val safeIdx = startIndex.coerceIn(0, sentences.lastIndex)
        _state.update {
            it.copy(
                totalSentences = sentences.size,
                isPlaying = true,
                isPaused = false,
                currentSentenceIndex = safeIdx,
                currentSentenceText = sentences[safeIdx]
            )
        }
        applyParams()
        speakSentence(safeIdx)
    }

    fun pause() {
        tts?.stop()
        _state.update { it.copy(isPlaying = false, isPaused = true) }
    }

    fun resume() {
        if (sentences.isEmpty()) return
        val idx = _state.value.currentSentenceIndex.coerceIn(0, sentences.lastIndex)
        _state.update { it.copy(isPlaying = true, isPaused = false) }
        applyParams()
        speakSentence(idx)
    }

    fun nextSentence() {
        if (sentences.isEmpty()) return
        val idx = (_state.value.currentSentenceIndex + 1).coerceAtMost(sentences.lastIndex)
        speakSentence(idx)
    }

    fun previousSentence() {
        if (sentences.isEmpty()) return
        val idx = (_state.value.currentSentenceIndex - 1).coerceAtLeast(0)
        speakSentence(idx)
    }

    fun stop() {
        tts?.stop()
        sleepJob?.cancel()
        _state.update { it.copy(isPlaying = false, isPaused = false, currentSentenceIndex = -1, currentSentenceText = "", sleepTimerRemainingSec = 0) }
    }

    fun setSpeed(speed: Float) {
        val s = speed.coerceIn(0.5f, 2.5f)
        _state.update { it.copy(speed = s) }
        tts?.setSpeechRate(s)
    }

    fun setPitch(pitch: Float) {
        val p = pitch.coerceIn(0.5f, 1.8f)
        _state.update { it.copy(pitch = p) }
        tts?.setPitch(p)
    }

    fun setVoice(name: String) {
        voiceMap[name]?.let { tts?.voice = it }
        _state.update { it.copy(selectedVoiceName = name) }
    }

    fun startSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) {
            _state.update { it.copy(sleepTimerRemainingSec = 0) }
            return
        }
        sleepJob = scope.launch {
            var remaining = minutes * 60
            while (remaining > 0) {
                _state.update { it.copy(sleepTimerRemainingSec = remaining) }
                delay(1000L)
                remaining--
            }
            stop()
        }
    }

    private fun applyParams() {
        tts?.setSpeechRate(_state.value.speed)
        tts?.setPitch(_state.value.pitch)
        voiceMap[_state.value.selectedVoiceName]?.let { tts?.voice = it }
    }

    private fun speakSentence(index: Int) {
        val text = sentences.getOrNull(index) ?: return
        _state.update { it.copy(currentSentenceIndex = index, currentSentenceText = text, isPlaying = true, isPaused = false) }
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "s_$index")
    }

    fun release() {
        stop()
        tts?.shutdown()
        tts = null
    }

    companion object {
        fun splitIntoSentences(text: String): List<String> {
            return text.split(Regex("\\n+"))
                .flatMap { para ->
                    para.split(Regex("(?<=[.!?…])\\s+(?=[A-Z“\"‘'])"))
                }
                .map { it.trim() }
                .filter { it.length >= 2 }
        }
    }
}
