package com.deathknell.vellumnovel.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.data.work.AppUpdateState
import com.deathknell.vellumnovel.data.work.AppUpdateState.Step

/** True when there is something to ask or show. [later] is the version the reader does not want to be asked about. */
internal fun asksAboutUpdate(s: AppUpdateState, later: String): Boolean =
    s.release != null && s.step != Step.CHECKING && (s.wanted || (s.release.version != later && (s.step == Step.FOUND || s.step == Step.READY)))

@Composable
internal fun AppUpdateDialog(s: AppUpdateState, onUpdate: () -> Unit, onLater: () -> Unit, onStop: () -> Unit) {
    val release = s.release ?: return
    val busy = s.step == Step.LOADING || s.step == Step.INSTALLING
    AlertDialog(
        onDismissRequest = { if (!busy) onLater() },
        title = { Text("VellumNovel ${release.version}", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                Text(
                    when {
                        s.problem.isNotEmpty() -> s.problem
                        s.step == Step.LOADING -> "Getting the new version, ${(s.part * 100).toInt()}%"
                        s.step == Step.INSTALLING -> "Installing. The app closes by itself. Open it again after that."
                        s.step == Step.READY -> "A new version is ready. Your library and settings stay as they are."
                        else -> "There is a new version" + (if (release.bytes > 0L) ", ${(release.bytes / 1_000_000).coerceAtLeast(1)} MB to download" else "") + ". Your library and settings stay as they are."
                    },
                    style = MaterialTheme.typography.bodyLarge
                )
                if (s.step == Step.LOADING) LinearProgressIndicator(progress = { s.part }, modifier = Modifier.fillMaxWidth())
                else if (s.step == Step.INSTALLING) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if (release.notes.isNotEmpty() && s.problem.isEmpty()) Text(release.notes, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { if (!busy) TextButton(onClick = onUpdate) { Text(if (s.problem.isEmpty()) "Update" else "Try again") } },
        dismissButton = {
            if (s.step == Step.LOADING) TextButton(onClick = onStop) { Text("Stop") }
            else if (!busy) TextButton(onClick = onLater) { Text("Later") }
        }
    )
}
