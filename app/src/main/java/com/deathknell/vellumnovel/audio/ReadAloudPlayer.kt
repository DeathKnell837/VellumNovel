package com.deathknell.vellumnovel.audio

import com.deathknell.vellumnovel.data.reader.Sentence
import com.deathknell.vellumnovel.data.reader.SpeechText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ListenStatus { OFF, STARTING, PLAYING, PAUSED, FAILED }

enum class ListenProblem {
    /** The phone has no speech engine, or it does not answer. */
    NO_VOICE,

    /** The next chapter has no text to read. */
    NO_CHAPTER,

    /** A call or another app has the sound. */
    SOUND_BUSY
}

data class VoiceChoice(val id: String, val label: String, val needsInternet: Boolean = false)

data class TtsState(
    val status: ListenStatus = ListenStatus.OFF,
    val problem: ListenProblem? = null,
    val novelId: String = "",
    val bookTitle: String = "",
    val chapterIndex: Int = -1,
    val chapterTitle: String = "",
    val sentence: Sentence? = null,
    val speed: Float = 1.0f,
    val pitch: Float = 1.0f,
    /** Minutes until the sleep timer stops the voice, 0 when it is off. */
    val sleepMinutesLeft: Int = 0,
    val stopAtChapterEnd: Boolean = false,
    val voices: List<VoiceChoice> = emptyList(),
    val voiceId: String = ""
) {
    val isPlaying: Boolean get() = status == ListenStatus.PLAYING || status == ListenStatus.STARTING
    val isActive: Boolean get() = isPlaying || status == ListenStatus.PAUSED
}

data class SpokenChapter(val index: Int, val title: String, val paragraphs: List<String>)

/** Where the voice gets its text. It works without a screen, so a book goes on while the phone sleeps. */
interface ReadAloudBook {
    val novelId: String
    val title: String

    /** The text of a chapter, or null when it can't be had. */
    suspend fun chapter(index: Int): SpokenChapter?
    suspend fun chapterAfter(index: Int): Int?
    fun onSentence(chapter: Int, sentence: Sentence)
    fun onChapterDone(chapter: Int)
}

/** The phone's speech engine, as far as [ReadAloudPlayer] needs it. */
interface SpeechEngine {
    fun speak(text: String, id: String, dropQueue: Boolean): Boolean
    fun silence()
    fun setSpeed(speed: Float)
    fun setPitch(pitch: Float)
    fun setVoice(id: String)
}

/**
 * Reads a book sentence by sentence and goes on to the next chapter. All calls come from one
 * thread. The engine reports back with [onStart], [onDone] and [onError].
 */
class ReadAloudPlayer(private val engine: SpeechEngine, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(TtsState())
    val state: StateFlow<TtsState> = _state.asStateFlow()

    private var book: ReadAloudBook? = null
    private var sentences: List<Sentence> = emptyList()
    private var index = 0

    /** Reports from before the last stop or skip carry an old number and are ignored. */
    private var round = 0
    private var failures = 0
    private var loadJob: Job? = null
    private var sleepJob: Job? = null

    /** Shown while the speech engine wakes up, which takes a second or two the first time. */
    fun waitForEngine(book: ReadAloudBook, chapter: Int) {
        round++
        this.book = book
        _state.update {
            it.copy(
                status = ListenStatus.STARTING, problem = null, novelId = book.novelId, bookTitle = book.title,
                chapterIndex = chapter, sentence = null
            )
        }
    }

    fun start(book: ReadAloudBook, chapter: Int, paragraph: Int, char: Int) {
        this.book = book
        failures = 0
        load(chapter) { SpeechText.indexAt(it, paragraph, char) }
    }

    private fun load(chapter: Int, startAt: (List<Sentence>) -> Int) {
        val from = book ?: return
        round++
        engine.silence()
        loadJob?.cancel()
        _state.update {
            it.copy(
                status = ListenStatus.STARTING, problem = null, novelId = from.novelId, bookTitle = from.title,
                chapterIndex = chapter, sentence = null
            )
        }
        loadJob = scope.launch {
            var at = chapter
            repeat(MAX_EMPTY_CHAPTERS) {
                val text = try {
                    from.chapter(at)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (text == null) {
                    fail(ListenProblem.NO_CHAPTER)
                    return@launch
                }
                val found = SpeechText.sentences(text.paragraphs)
                if (found.isNotEmpty()) {
                    sentences = found
                    _state.update { it.copy(chapterIndex = at, chapterTitle = text.title) }
                    playFrom(startAt(found).coerceIn(0, found.lastIndex))
                    return@launch
                }
                from.onChapterDone(at)
                at = from.chapterAfter(at) ?: run {
                    stop()
                    return@launch
                }
            }
            fail(ListenProblem.NO_CHAPTER)
        }
    }

    private fun playFrom(i: Int) {
        val s = sentences.getOrNull(i) ?: return
        round++
        index = i
        show(s)
        if (!engine.speak(s.text, id(i), dropQueue = true)) {
            fail(ListenProblem.NO_VOICE)
            return
        }
        // One sentence waits in line, so there is no gap between them.
        queue(i + 1)
    }

    private fun queue(i: Int) {
        sentences.getOrNull(i)?.let { engine.speak(it.text, id(i), dropQueue = false) }
    }

    private fun show(s: Sentence) {
        _state.update { it.copy(status = ListenStatus.PLAYING, problem = null, sentence = s) }
        book?.onSentence(_state.value.chapterIndex, s)
    }

    fun onStart(id: String) {
        val i = current(id) ?: return
        failures = 0
        if (i == index && _state.value.sentence == sentences.getOrNull(i)) return
        index = i
        sentences.getOrNull(i)?.let(::show)
        if (i == sentences.size - PRELOAD_AT) preloadNext()
    }

    fun onDone(id: String) {
        val i = current(id) ?: return
        if (i >= sentences.lastIndex) chapterDone() else queue(i + 2)
    }

    fun onError(id: String) {
        val i = current(id) ?: return
        failures++
        when {
            failures >= MAX_FAILURES -> fail(ListenProblem.NO_VOICE)
            i >= sentences.lastIndex -> chapterDone()
            else -> playFrom(i + 1)
        }
    }

    private fun preloadNext() {
        val from = book ?: return
        val now = _state.value.chapterIndex
        scope.launch {
            try {
                from.chapterAfter(now)?.let { from.chapter(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // It is tried again, and reported, when the voice gets there.
            }
        }
    }

    private fun chapterDone() {
        val from = book ?: return
        val done = _state.value.chapterIndex
        round++
        from.onChapterDone(done)
        if (_state.value.stopAtChapterEnd) {
            stop()
            return
        }
        loadJob?.cancel()
        loadJob = scope.launch {
            val next = from.chapterAfter(done)
            if (next == null) stop() else load(next) { 0 }
        }
    }

    fun pause() {
        if (!_state.value.isPlaying) return
        round++
        loadJob?.cancel()
        engine.silence()
        _state.update { it.copy(status = ListenStatus.PAUSED) }
    }

    fun resume() {
        if (_state.value.status != ListenStatus.PAUSED) return
        if (_state.value.sentence == null || sentences.isEmpty()) load(_state.value.chapterIndex) { 0 } else playFrom(index)
    }

    /** On to the next paragraph, or the next chapter after the last one. */
    fun next() {
        if (!_state.value.isActive || sentences.isEmpty()) return
        val here = sentences[index].paragraph
        val to = (index..sentences.lastIndex).firstOrNull { sentences[it].paragraph != here }
        if (to == null) {
            engine.silence()
            chapterDone()
        } else playFrom(to)
    }

    /** To the start of this paragraph, or of the one before when it is there already. */
    fun previous() {
        if (!_state.value.isActive || sentences.isEmpty()) return
        val start = startOfParagraph(index)
        playFrom(if (start < index || start == 0) start else startOfParagraph(start - 1))
    }

    private fun startOfParagraph(i: Int): Int {
        var at = i
        while (at > 0 && sentences[at - 1].paragraph == sentences[i].paragraph) at--
        return at
    }

    fun stop() {
        round++
        loadJob?.cancel()
        sleepJob?.cancel()
        engine.silence()
        _state.update {
            it.copy(status = ListenStatus.OFF, problem = null, sentence = null, chapterIndex = -1, sleepMinutesLeft = 0, stopAtChapterEnd = false)
        }
    }

    fun fail(problem: ListenProblem) {
        round++
        sleepJob?.cancel()
        engine.silence()
        _state.update { it.copy(status = ListenStatus.FAILED, problem = problem, sleepMinutesLeft = 0, stopAtChapterEnd = false) }
    }

    fun setSpeed(speed: Float) {
        val s = speed.coerceIn(0.5f, 2.5f)
        if (s == _state.value.speed) return
        _state.update { it.copy(speed = s) }
        engine.setSpeed(s)
        repeatSentence()
    }

    fun setPitch(pitch: Float) {
        val p = pitch.coerceIn(0.5f, 1.8f)
        if (p == _state.value.pitch) return
        _state.update { it.copy(pitch = p) }
        engine.setPitch(p)
        repeatSentence()
    }

    fun setVoice(id: String) {
        if (id == _state.value.voiceId) return
        _state.update { it.copy(voiceId = id) }
        if (id.isNotBlank()) engine.setVoice(id)
        repeatSentence()
    }

    fun setVoices(voices: List<VoiceChoice>) = _state.update { it.copy(voices = voices) }

    /** The sentence in the air keeps its old speed or voice, so it is said again. */
    private fun repeatSentence() {
        if (_state.value.status == ListenStatus.PLAYING && sentences.isNotEmpty()) playFrom(index)
    }

    fun sleepAfter(minutes: Int) {
        sleepJob?.cancel()
        _state.update { it.copy(sleepMinutesLeft = minutes.coerceAtLeast(0), stopAtChapterEnd = false) }
        if (minutes <= 0) return
        sleepJob = scope.launch {
            for (left in minutes - 1 downTo 0) {
                delay(60_000L)
                if (left > 0) _state.update { it.copy(sleepMinutesLeft = left) }
            }
            stop()
        }
    }

    fun sleepAtChapterEnd() {
        sleepJob?.cancel()
        _state.update { it.copy(sleepMinutesLeft = 0, stopAtChapterEnd = true) }
    }

    private fun id(i: Int) = "$round:$i"

    private fun current(id: String): Int? {
        val (r, i) = id.split(':').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 } ?: return null
        return i.takeIf { r == round && _state.value.isPlaying }
    }

    private companion object {
        const val MAX_EMPTY_CHAPTERS = 5
        const val MAX_FAILURES = 3
        const val PRELOAD_AT = 6
    }
}
