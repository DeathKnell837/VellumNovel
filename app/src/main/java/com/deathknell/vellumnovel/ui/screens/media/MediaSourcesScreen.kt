package com.deathknell.vellumnovel.ui.screens.media

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.data.media.MediaCenter
import com.deathknell.vellumnovel.data.media.MediaKind
import com.deathknell.vellumnovel.data.media.MediaSourceInfo
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.components.SwitchRow
import kotlinx.coroutines.launch

private fun MediaSourceInfo.line(repo: String?): String = listOfNotNull(
    note.takeIf { it.isNotBlank() },
    licence.takeIf { it.isNotBlank() },
    when (type) {
        MediaSourceInfo.TYPE_SITE -> "Opens its own site"
        MediaSourceInfo.TYPE_YOUTUBE -> "YouTube's own player"
        else -> "Reads in the app"
    },
    repo?.let { "From $it" }
).joinToString(" · ")

/** Every media source with its switch, the repos, and the optional YouTube key. */
@Composable
fun MediaSourcesScreen(center: MediaCenter, onBack: () -> Unit, onMessage: (String) -> Unit) {
    val rows by center.sources.collectAsStateWithLifecycle()
    val state by center.store.state.collectAsStateWithLifecycle()
    var link by rememberSaveable { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var key by rememberSaveable { mutableStateOf(state.settings.youtubeKey) }
    val scope = rememberCoroutineScope()

    BackPage("Media sources", onBack) {
        item { HelpText("Switch a source off and it leaves the Media tab and its search. Every source here is free and comes from the people who own or license it.") }
        MediaKind.entries.forEach { kind ->
            val list = rows.filter { it.info.mediaKind == kind }
            if (list.isEmpty()) return@forEach
            item { SectionTitle("${kind.label} · ${list.count { it.on }} of ${list.size} on") }
            item {
                GroupCard {
                    list.forEachIndexed { i, row ->
                        if (i > 0) RowDivider()
                        SwitchRow(title = row.info.name, subtitle = row.info.line(row.fromRepo), checked = row.on, onCheckedChange = { center.setOn(row.info.id, it) })
                    }
                }
            }
        }

        item { SectionTitle("Repos") }
        item {
            GroupCard {
                ListRow(title = center.builtInName, subtitle = "Comes with the app", icon = Icons.Rounded.Inventory2)
                state.settings.repos.forEach { repo ->
                    RowDivider()
                    ListRow(
                        title = repo.name,
                        subtitle = "${repo.sources.size} sources · ${repo.url}",
                        icon = Icons.Rounded.Inventory2,
                        trailing = {
                            IconButton(onClick = { center.removeRepo(repo.url); onMessage("Took out ${repo.name}") }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Take out ${repo.name}")
                            }
                        }
                    )
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = link, onValueChange = { link = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Repo link") }, placeholder = { Text("https://…/media.json") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                )
                MainButton(if (adding) "Adding…" else "Add repo", enabled = link.isNotBlank() && !adding, icon = Icons.Rounded.Add, onClick = {
                    adding = true
                    scope.launch {
                        when (val r = center.addRepo(link)) {
                            is MediaCenter.RepoAnswer.Added -> { onMessage("Added ${r.name}, ${r.count} sources"); link = "" }
                            is MediaCenter.RepoAnswer.Failed -> onMessage(r.reason)
                        }
                        adding = false
                    }
                }, modifier = Modifier.fillMaxWidth())
                HelpText("A repo is a list of sources in the same form as this app's own list, which is in the app's code under repos/media.json. It only lists sources; it can't add code to the app.")
            }
        }

        item { SectionTitle("YouTube key") }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                HelpText("Without a key, YouTube channels show their newest videos. With your own free key from Google Cloud (YouTube Data API v3), they show every series and you can search them.")
                OutlinedTextField(
                    value = key, onValueChange = { key = it.trim() }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Your YouTube key") }, visualTransformation = PasswordVisualTransformation()
                )
                SecondButton(if (state.settings.youtubeKey.isBlank()) "Save key" else "Save new key", onClick = {
                    center.store.settings { it.copy(youtubeKey = key) }
                    onMessage(if (key.isBlank()) "Key taken out" else "Key saved")
                })
            }
        }
    }
}
