package com.deathknell.vellumnovel.ui.screens.more

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.SecondButton
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Something that takes a while: what it is, how far it is, and a way to stop it. */
@Composable
internal fun ProgressCard(title: String, text: String, fraction: Float?, modifier: Modifier = Modifier, onStop: (() -> Unit)? = null) {
    GroupCard(modifier) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            val bar = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape)
            val track = MaterialTheme.colorScheme.surfaceContainerHighest
            if (fraction == null) LinearProgressIndicator(modifier = bar, trackColor = track)
            else LinearProgressIndicator(progress = { fraction }, modifier = bar, trackColor = track, gapSize = 0.dp, drawStopIndicator = {})
            if (text.isNotEmpty()) HelpText(text)
            if (onStop != null) SecondButton("Stop", onClick = onStop, modifier = Modifier.fillMaxWidth())
        }
    }
}

internal fun sizeText(bytes: Long): String {
    val mb = bytes / 1_000_000.0
    return when {
        bytes <= 0L -> "0 MB"
        mb < 1.0 -> "Under 1 MB"
        mb < 10.0 -> String.format(Locale.getDefault(), "%.1f MB", mb)
        mb < 1000.0 -> "${mb.toLong()} MB"
        else -> String.format(Locale.getDefault(), "%.1f GB", mb / 1000.0)
    }
}

internal fun countText(n: Int, one: String, many: String): String =
    if (n == 1) "1 $one" else String.format(Locale.getDefault(), "%,d %s", n, many)

/** "Today, 3:05 PM", "Yesterday, 3:05 PM" or a date. */
internal fun whenText(at: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
    val moment = Instant.ofEpochMilli(at).atZone(zone)
    val today: LocalDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val time = moment.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
    return when (moment.toLocalDate()) {
        today -> "Today, $time"
        today.minusDays(1) -> "Yesterday, $time"
        else -> moment.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))
    }
}
