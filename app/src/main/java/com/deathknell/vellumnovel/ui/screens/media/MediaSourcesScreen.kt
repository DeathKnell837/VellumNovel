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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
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
import com.deathknell.vellumnovel.ui.components.Notice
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

/** A repo to copy and change. It shows one source of each type the app reads. */
const val STARTER_REPO = "https://raw.githubusercontent.com/DeathKnell837/VellumNovel/main/repos/starter.json"

/** Every media source with its switch, the repos, and the optional YouTube key. */
@Composable
fun MediaSourcesScreen(center: MediaCenter, onBack: () -> Unit, onMessage: (String) -> Unit) {
    val rows by center.sources.collectAsStateWithLifecycle()
    val state by center.store.state.collectAsStateWithLifecycle()
    var link by rememberSaveable { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var key by rememberSaveable { mutableStateOf(state.settings.youtubeKey) }
    val scope = rememberCoroutineScope()
    var askingAge by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val mature = state.settings.showMature

    if (askingAge) {
        AlertDialog(
            onDismissRequest = { askingAge = false },
            title = { Text("Are you 18 or older?") },
            text = { Text("18+ shows films rated for grown-ups, with violence and frightening scenes. They come from public domain archives, never from adult sites. You can switch this off again at any time.") },
            confirmButton = { TextButton(onClick = { askingAge = false; center.setShowMature(true); onMessage("18+ is on") }) { Text("Yes, I am 18 or older") } },
            dismissButton = { TextButton(onClick = { askingAge = false }) { Text("No") } }
        )
    }

    BackPage("Comics and Watch sources", onBack) {
        item { HelpText("Switch a source off and it leaves Comics or Watch and their search. Every source here is free and comes from the people who own or license it.") }
        item { SectionTitle("18+") }
        item {
            GroupCard {
                SwitchRow(
                    title = "Show 18+ titles",
                    subtitle = if (mature) "On. 18+ sources show in Watch, its search and Keep watching." else "Off. 18+ sources stay hidden everywhere, with their history.",
                    checked = mature,
                    onCheckedChange = { on -> if (on) askingAge = true else { center.setShowMature(false); onMessage("18+ is off") } }
                )
            }
        }
        item { SectionTitle("Repos: add sources by link") }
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
                    value = link, onValueChange = { link = it; problem = null }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Repo link") }, placeholder = { Text("https://…/media.json") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                )
                MainButton(if (adding) "Adding…" else "Add repo", enabled = link.isNotBlank() && !adding, icon = Icons.Rounded.Add, onClick = {
                    adding = true
                    scope.launch {
                        when (val r = center.addRepo(link)) {
                            is MediaCenter.RepoAnswer.Added -> {
                                onMessage("Added ${r.name}, ${r.count} sources" + if (r.leftOut.isEmpty()) "" else ". Left out: " + r.leftOut.take(2).joinToString("; "))
                                link = ""
                            }
                            is MediaCenter.RepoAnswer.Failed -> problem = r.reason
                        }
                        adding = false
                    }
                }, modifier = Modifier.fillMaxWidth())
                problem?.let { Notice(title = "That link can't be added", text = it, isError = true) }
                HelpText("A repo is one file that lists sources, in the same form as the app's own list. To make your own, copy the starter repo below, change it on your GitHub, and paste its Raw link here.")
                SelectionContainer { Text(STARTER_REPO, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                SecondButton("Add the starter repo", onClick = { link = STARTER_REPO }, modifier = Modifier.fillMaxWidth())
            }
        }

        MediaKind.entries.forEach { kind ->
            val list = rows.filter { it.info.mediaKind == kind }
            if (list.isEmpty()) return@forEach
            item { SectionTitle("${kind.section.label} · ${kind.label} · ${list.count { it.on }} of ${list.size} on") }
            item {
                GroupCard {
                    list.forEachIndexed { i, row ->
                        if (i > 0) RowDivider()
                        val locked = row.info.mature && !mature
                        SwitchRow(
                            title = if (row.info.mature) "${row.info.name} · 18+" else row.info.name,
                            subtitle = if (locked) "Switch on 18+ above to use it" else row.info.line(row.fromRepo),
                            checked = row.on,
                            enabled = !locked,
                            onCheckedChange = { center.setOn(row.info.id, it) }
                        )
                    }
                }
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
