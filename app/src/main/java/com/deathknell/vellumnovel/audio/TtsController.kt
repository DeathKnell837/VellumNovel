package com.deathknell.vellumnovel.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Reads books aloud with the phone's own voices. It looks after the sound: it stops for calls and
 * other players, pauses when headphones are pulled, and keeps going with the screen off through
 * [ReadAloudService]. What is said and when is up to [ReadAloudPlayer].
 */
class TtsController(context: Context) {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val engine = PhoneEngine()
    private val player = ReadAloudPlayer(engine, scope)

    val state: StateFlow<TtsState> = player.state

    private var resumeAfterCall = false
    private var hasFocus = false
    private var noisyRegistered = false
    private var pendingStart: (() -> Unit)? = null

    private val wakeLock: PowerManager.WakeLock by lazy {
        (app.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "VellumNovel:ReadAloud")
            .apply { setReferenceCounted(false) }
    }

    private val speech = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val focusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(speech)
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener { change -> scope.launch { onFocusChange(change) } }
            .build()
    }

    private val headphonesPulled = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) pause()
        }
    }

    init {
        scope.launch {
            state.map { it.status }.distinctUntilChanged().collect(::onStatus)
        }
        // A lock with a time limit, renewed by every sentence, can't be left behind.
        scope.launch {
            state.map { it.sentence }.distinctUntilChanged().collect { if (state.value.isPlaying) holdAwake() }
        }
    }

    fun start(book: ReadAloudBook, chapter: Int, paragraph: Int, char: Int = 0) {
        resumeAfterCall = false
        val go = { if (takeFocus()) player.start(book, chapter, paragraph, char) }
        when (engine.condition) {
            EngineCondition.READY -> go()
            else -> {
                player.waitForEngine(book, chapter)
                pendingStart = go
                engine.wake()
            }
        }
    }

    fun pause() {
        resumeAfterCall = false
        player.pause()
    }

    fun resume() {
        resumeAfterCall = false
        if (state.value.status == ListenStatus.PAUSED && takeFocus()) player.resume()
    }

    fun toggle() = if (state.value.isPlaying) pause() else resume()

    fun nextParagraph() = player.next()
    fun previousParagraph() = player.previous()

    fun stop() {
        pendingStart = null
        resumeAfterCall = false
        player.stop()
    }

    fun setSpeed(speed: Float) = player.setSpeed(speed)
    fun setPitch(pitch: Float) = player.setPitch(pitch)
    fun setVoice(id: String) = player.setVoice(id)
    fun sleepAfter(minutes: Int) = player.sleepAfter(minutes)
    fun sleepAtChapterEnd() = player.sleepAtChapterEnd()

    /** Gets the list of voices ready without saying anything. */
    fun wakeEngine() {
        if (engine.condition == EngineCondition.ASLEEP) engine.wake()
    }

    private fun takeFocus(): Boolean {
        if (hasFocus) return true
        hasFocus = audio.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (!hasFocus) player.fail(ListenProblem.SOUND_BUSY)
        return hasFocus
    }

    private fun onFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasFocus = true
                if (resumeAfterCall) resume()
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                hasFocus = false
                pause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                val wasPlaying = state.value.isPlaying
                pause()
                resumeAfterCall = wasPlaying
            }
        }
    }

    private fun onStatus(status: ListenStatus) {
        when (status) {
            ListenStatus.PLAYING, ListenStatus.STARTING -> {
                if (!noisyRegistered) {
                    ContextCompat.registerReceiver(
                        app, headphonesPulled, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED
                    )
                    noisyRegistered = true
                }
                if (status == ListenStatus.PLAYING) ReadAloudService.start(app)
            }
            ListenStatus.PAUSED -> letSleep()
            ListenStatus.OFF, ListenStatus.FAILED -> {
                letSleep()
                if (noisyRegistered) runCatching { app.unregisterReceiver(headphonesPulled) }
                noisyRegistered = false
                if (hasFocus) audio.abandonAudioFocusRequest(focusRequest)
                hasFocus = false
            }
        }
    }

    private fun holdAwake() {
        runCatching { wakeLock.acquire(5 * 60_000L) }
    }

    private fun letSleep() {
        runCatching { if (wakeLock.isHeld) wakeLock.release() }
    }

    private enum class EngineCondition { ASLEEP, WAKING, READY, MISSING }

    private inner class PhoneEngine : SpeechEngine {
        private var tts: TextToSpeech? = null
        private var voices: Map<String, Voice> = emptyMap()
        var condition = EngineCondition.ASLEEP
            private set

        fun wake() {
            if (condition == EngineCondition.WAKING || condition == EngineCondition.READY) return
            condition = EngineCondition.WAKING
            tts?.shutdown()
            tts = TextToSpeech(app) { status -> scope.launch { onReady(status == TextToSpeech.SUCCESS) } }
        }

        private fun onReady(ok: Boolean) {
            val t = tts
            if (!ok || t == null) {
                condition = EngineCondition.MISSING
                if (pendingStart != null) player.fail(ListenProblem.NO_VOICE)
                pendingStart = null
                return
            }
            condition = EngineCondition.READY
            t.setAudioAttributes(speech)
            val found = runCatching { t.voices.orEmpty() }.getOrDefault(emptySet())
                .filter { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
            voices = found.associateBy { it.name }
            player.setVoices(VoiceNames.choices(found.map { VoiceNames.Raw(it.name, it.locale, it.isNetworkConnectionRequired) }))
            useVoice()
            t.setSpeechRate(state.value.speed)
            t.setPitch(state.value.pitch)
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String) {
                    scope.launch { player.onStart(id) }
                }

                override fun onDone(id: String) {
                    scope.launch { player.onDone(id) }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(id: String) {
                    scope.launch { player.onError(id) }
                }

                override fun onError(id: String, errorCode: Int) {
                    scope.launch { player.onError(id) }
                }
            })
            pendingStart?.invoke()
            pendingStart = null
        }

        private fun useVoice() {
            val t = tts ?: return
            val picked = voices[state.value.voiceId]
            if (picked != null) {
                t.voice = picked
                return
            }
            // Nearly every novel here is in English, whatever language the phone is set to.
            val own = Locale.getDefault()
            val tries = if (own.language == "en") listOf(own, Locale.US) else listOf(Locale.US, own)
            tries.firstOrNull { t.setLanguage(it) >= TextToSpeech.LANG_AVAILABLE }
        }

        override fun speak(text: String, id: String, dropQueue: Boolean): Boolean {
            val mode = if (dropQueue) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val ok = tts?.speak(text, mode, null, id) == TextToSpeech.SUCCESS
            // The engine app was updated or closed. The next start binds to it again.
            if (!ok) condition = EngineCondition.MISSING
            return ok
        }

        override fun silence() {
            tts?.stop()
        }

        override fun setSpeed(speed: Float) {
            tts?.setSpeechRate(speed)
        }

        override fun setPitch(pitch: Float) {
            tts?.setPitch(pitch)
        }

        override fun setVoice(id: String) = useVoice()
    }
}

/** Turns names like "en-gb-x-rjs-local" into something a person can pick from. */
object VoiceNames {
    data class Raw(val id: String, val locale: Locale, val needsInternet: Boolean)

    fun choices(raw: List<Raw>, own: Locale = Locale.getDefault()): List<VoiceChoice> {
        val wanted = raw.filter { it.locale.language == "en" || it.locale.language == own.language }.ifEmpty { raw }
        return wanted
            .groupBy { it.locale }
            .toList()
            .sortedWith(compareBy({ it.first != own }, { it.first.language != "en" }, { it.first.getDisplayName(Locale.ENGLISH) }))
            .flatMap { (locale, list) ->
                val place = locale.getDisplayCountry(Locale.ENGLISH).ifBlank { locale.getDisplayLanguage(Locale.ENGLISH) }
                val name = if (locale.language == "en") place else locale.getDisplayName(Locale.ENGLISH)
                list.sortedWith(compareBy({ it.needsInternet }, { it.id })).mapIndexed { i, v ->
                    VoiceChoice(v.id, if (list.size == 1) name else "$name, voice ${i + 1}", v.needsInternet)
                }
            }
    }
}
