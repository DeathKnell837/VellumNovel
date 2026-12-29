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
import java.util.concurrent.atomic.AtomicLong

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
    private val generation = AtomicLong(0L)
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
                val savedVoice = _state.value.selectedVoiceName
                if (savedVoice.isNotBlank()) voiceMap[savedVoice]?.let { tts?.voice = it }
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        val (gen, idx) = parseUtteranceId(utteranceId) ?: return
                        if (gen != generation.get()) return
                        scope.launch {
                            if (gen != generation.get()) return@launch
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
                        val (gen, idx) = parseUtteranceId(utteranceId) ?: return
                        if (gen != generation.get()) return
                        scope.launch {
                            if (gen != generation.get() || !_state.value.isPlaying) return@launch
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
                        val (gen, _) = parseUtteranceId(utteranceId) ?: return
                        if (gen != generation.get()) return
                        scope.launch {
                            if (gen == generation.get()) {
                                _state.update { it.copy(isPlaying = false) }
                            }
                        }
                    }
                })
                _state.update { it.copy(isReady = true, availableVoices = voices.map { v -> v.name }) }
            }
        }
    }

    fun startFromParagraph(paragraphs: List<String>, startParagraphIndex: Int, onFinished: () -> Unit) {
        val text = paragraphs.drop(startParagraphIndex.coerceAtLeast(0)).joinToString("\n\n")
        if (text.isBlank()) return
        startReading(text, 0, onFinished)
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
        generation.incrementAndGet()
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
        generation.incrementAndGet()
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
        val gen = generation.incrementAndGet()
        _state.update { it.copy(currentSentenceIndex = index, currentSentenceText = text, isPlaying = true, isPaused = false) }
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "g${gen}_s$index")
    }

    private fun parseUtteranceId(id: String?): Pair<Long, Int>? {
        if (id.isNullOrBlank() || !id.startsWith("g")) return null
        val parts = id.removePrefix("g").split("_s")
        if (parts.size != 2) return null
        val gen = parts[0].toLongOrNull() ?: return null
        val idx = parts[1].toIntOrNull() ?: return null
        return gen to idx
    }

    fun release() {
        stop()
        tts?.shutdown()
        tts = null
    }

    companion object {
        private const val MAX_UTTERANCE_CHARS = 3500

        fun splitIntoSentences(text: String): List<String> {
            return text.split(Regex("\\n+"))
                .flatMap { para ->
                    para.split(Regex("(?<=[.!?…])\\s+(?=[A-Z“\"‘'])"))
                }
                .flatMap { chunkLongSentence(it.trim()) }
                .filter { it.length >= 2 }
        }

        private fun chunkLongSentence(sentence: String): List<String> {
            if (sentence.length <= MAX_UTTERANCE_CHARS) return listOf(sentence)
            val result = mutableListOf<String>()
            var start = 0
            while (start < sentence.length) {
                var end = (start + MAX_UTTERANCE_CHARS).coerceAtMost(sentence.length)
                if (end < sentence.length) {
                    val ws = sentence.lastIndexOf(' ', end)
                    if (ws > start + MAX_UTTERANCE_CHARS / 2) end = ws
                }
                val part = sentence.substring(start, end).trim()
                if (part.isNotEmpty()) result.add(part)
                start = end
            }
            return result
        }
    }
}
