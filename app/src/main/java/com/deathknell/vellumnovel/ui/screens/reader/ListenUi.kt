package com.deathknell.vellumnovel.ui.screens.reader

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.audio.ListenProblem
import com.deathknell.vellumnovel.audio.ListenStatus
import com.deathknell.vellumnovel.audio.TtsState
import com.deathknell.vellumnovel.ui.components.ChoiceRow
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.Pill
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SectionTitle
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

/** Under the text while a book is read aloud. */
@Composable
internal fun ListenBar(state: ReaderState, container: AppContainer, padForNavigation: Boolean) {
    val listening = state.listening
    val voice = container.ttsController
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Column(if (padForNavigation) Modifier.navigationBarsPadding() else Modifier) {
            if (listening.status == ListenStatus.FAILED) {
                ListenProblemNotice(listening.problem, state, voice::stop)
                return@Column
            }
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton({ voice.stop() }) { Icon(Icons.Rounded.Close, contentDescription = "Stop listening") }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ state.followVoice = true; voice.previousParagraph() }) {
                        Icon(Icons.Rounded.SkipPrevious, contentDescription = "Paragraph before", modifier = Modifier.size(28.dp))
                    }
                    FilledIconButton({ voice.toggle() }, modifier = Modifier.size(60.dp)) {
                        when {
                            listening.status == ListenStatus.STARTING ->
                                CircularProgressIndicator(Modifier.size(24.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.5.dp)
                            listening.isPlaying -> Icon(Icons.Rounded.Pause, contentDescription = "Pause", modifier = Modifier.size(30.dp))
                            else -> Icon(Icons.Rounded.PlayArrow, contentDescription = "Go on reading aloud", modifier = Modifier.size(30.dp))
                        }
                    }
                    IconButton({ state.followVoice = true; voice.nextParagraph() }) {
                        Icon(Icons.Rounded.SkipNext, contentDescription = "Next paragraph", modifier = Modifier.size(28.dp))
                    }
                }
                IconButton({ state.sheet = Sheet.VOICES }) { Icon(Icons.Rounded.Tune, contentDescription = "Speed, voice and sleep timer") }
            }
            val sleep = sleepLine(listening)
            if (sleep != null) {
                Text(
                    sleep,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                )
            }
        }
    }
}

private fun sleepLine(s: TtsState): String? = when {
    s.stopAtChapterEnd -> "Stops at the end of this chapter"
    s.sleepMinutesLeft == 1 -> "Stops in 1 minute"
    s.sleepMinutesLeft > 1 -> "Stops in ${s.sleepMinutesLeft} minutes"
    else -> null
}

@Composable
private fun ListenProblemNotice(problem: ListenProblem?, state: ReaderState, onClose: () -> Unit) {
    val context = LocalContext.current
    val (title, text) = when (problem) {
        ListenProblem.NO_CHAPTER -> "The voice stopped here" to "The next chapter is not on your phone and could not be loaded. Check your internet, then try again."
        ListenProblem.SOUND_BUSY -> "Another app is using the sound" to "End the call or stop the other app, then try again."
        else -> "Your phone has no voice ready" to "Turn on or add a voice in the phone's speech settings, then try again. It is free and works without internet."
    }
    val settings = problem != ListenProblem.NO_CHAPTER && problem != ListenProblem.SOUND_BUSY
    Notice(
        text = text,
        title = title,
        modifier = Modifier.padding(12.dp),
        actionLabel = if (settings) "Speech settings" else "Try again",
        onAction = {
            onClose()
            if (settings) openSpeechSettings(context) else state.listenFrom()
        },
        onDismiss = onClose
    )
}

private fun openSpeechSettings(context: Context) {
    val tries = listOf("com.android.settings.TTS_SETTINGS", android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS, android.provider.Settings.ACTION_SETTINGS)
    for (action in tries) {
        if (runCatching { context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
    }
}

private val SLEEP_MINUTES = listOf(10, 20, 30, 45, 60)

/** Speed, sleep timer and voice, in the sheet behind the button on the bar. */
@Composable
internal fun ColumnScope.VoicesBody(state: ReaderState, container: AppContainer) {
    val voice = container.ttsController
    val listening = state.listening
    val store = container.preferencesStore
    LaunchedEffect(Unit) { voice.wakeEngine() }
    LazyColumn(
        modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = Dimens.Page, end = Dimens.Page, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "speed") {
            GroupCard {
                StepRow("Speed", "%.1fx".format(Locale.US, listening.speed), listening.speed, 0.5f, 2.5f, 0.1f) {
                    val speed = (it * 10).roundToInt() / 10f
                    voice.setSpeed(speed)
                    container.appScope.launch { store.updateTtsSpeed(speed) }
                }
                RowDivider()
                StepRow("How high it sounds", "%.1f".format(Locale.US, listening.pitch), listening.pitch, 0.5f, 1.8f, 0.1f) {
                    val pitch = (it * 10).roundToInt() / 10f
                    voice.setPitch(pitch)
                    container.appScope.launch { store.updateTtsPitch(pitch) }
                }
            }
        }
        item(key = "sleep") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("Stop by itself")
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val left = listening.sleepMinutesLeft
                    Pill("Never", left == 0 && !listening.stopAtChapterEnd, { voice.sleepAfter(0) })
                    Pill("End of chapter", listening.stopAtChapterEnd, { voice.sleepAtChapterEnd() })
                    SLEEP_MINUTES.forEach { m -> Pill("$m min", left == m && !listening.stopAtChapterEnd, { voice.sleepAfter(m) }) }
                }
                HelpText(sleepLine(listening) ?: "Good for falling asleep to a book.")
            }
        }
        item(key = "voice") { SectionTitle("Voice") }
        if (listening.voices.isEmpty()) {
            item(key = "none") { HelpText("The voices of your phone show here once it starts to speak.") }
        } else {
            item(key = "own") {
                ChoiceRow("The phone's own choice", listening.voices.none { it.id == listening.voiceId }, {
                    voice.setVoice("")
                    container.appScope.launch { store.updateTtsVoice("") }
                })
            }
            items(listening.voices, key = { "v:" + it.id }, contentType = { "voice" }) { v ->
                ChoiceRow(v.label, v.id == listening.voiceId, {
                    voice.setVoice(v.id)
                    container.appScope.launch { store.updateTtsVoice(v.id) }
                }, subtitle = if (v.needsInternet) "Needs internet" else null)
            }
        }
    }
}

/** A setting with less and more buttons, easier to hit exactly than a slider. */
@Composable
internal fun StepRow(title: String, shown: String, value: Float, min: Float, max: Float, step: Float, onChange: (Float) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 18.dp, end = 10.dp, top = 4.dp, bottom = 4.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        FilledTonalIconButton({ onChange((value - step).coerceAtLeast(min)) }, enabled = value > min + 0.001f, modifier = Modifier.size(Dimens.Touch)) {
            Icon(Icons.Rounded.Remove, contentDescription = "$title, less")
        }
        Text(shown, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, maxLines = 1, softWrap = false, modifier = Modifier.width(58.dp))
        FilledTonalIconButton({ onChange((value + step).coerceAtMost(max)) }, enabled = value < max - 0.001f, modifier = Modifier.size(Dimens.Touch)) {
            Icon(Icons.Rounded.Add, contentDescription = "$title, more")
        }
    }
}
