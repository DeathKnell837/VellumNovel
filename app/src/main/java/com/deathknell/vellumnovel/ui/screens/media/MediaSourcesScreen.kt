package com.deathknell.vellumnovel.ui.screens.media

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.data.media.MediaCenter
import com.deathknell.vellumnovel.data.media.MediaKind
import com.deathknell.vellumnovel.data.media.MediaPluginManager
import com.deathknell.vellumnovel.data.media.MediaPluginTrial
import com.deathknell.vellumnovel.data.media.MediaSourceInfo
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.components.SwitchRow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

private fun MediaSourceInfo.line(repo: String?): String = listOfNotNull(
    note.takeIf { it.isNotBlank() },
    licence.takeIf { it.isNotBlank() },
    when (type) {
        MediaSourceInfo.TYPE_SITE -> "Opens its own site"
        MediaSourceInfo.TYPE_YOUTUBE -> "YouTube's own player"
        MediaSourceInfo.TYPE_PLUGIN -> "Plugin"
        else -> "Reads in the app"
    },
    repo?.let { "From $it" }
).joinToString(" · ")

/** A repo to copy and change. It shows one source of each type the app reads. */
const val STARTER_REPO = "https://raw.githubusercontent.com/DeathKnell837/VellumNovel/main/repos/starter.json"

/** The user's public website-only Vellum Sources repo. */
const val MY_SOURCES_REPO = "https://raw.githubusercontent.com/DeathKnell837/vellum-sources/main/my-repo.json"

/** Every media source with its switch, source repos, plugin repos, installed plugins, and the optional YouTube key. */
@Composable
fun MediaSourcesScreen(
    center: MediaCenter,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    onOpenPluginList: (String) -> Unit = {}
) {
    val rows by center.sources.collectAsStateWithLifecycle()
    val state by center.store.state.collectAsStateWithLifecycle()
    val pluginsManager = center.mediaPlugins
    val pluginLists by (pluginsManager?.lists ?: flowOf(emptyList())).collectAsStateWithLifecycle(initialValue = emptyList())
    val installedPlugins by (pluginsManager?.installed ?: flowOf(emptyList())).collectAsStateWithLifecycle(initialValue = emptyList())

    var link by rememberSaveable { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var pluginLink by rememberSaveable { mutableStateOf("") }
    var addingPlugin by remember { mutableStateOf(false) }
    var pluginProblem by remember { mutableStateOf<String?>(null) }
    var testingPluginId by remember { mutableStateOf<String?>(null) }
    var pluginTrials by remember { mutableStateOf<Map<String, MediaPluginTrial>>(emptyMap()) }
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
        item { HelpText("Switch a source off and it leaves Comics or Watch and their search. Add source repos for lists of sites, or plugin repos to read and watch inside the app.") }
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

        if (pluginsManager != null) {
            item { SectionTitle("Plugin repos (Comics & Watch)") }
            if (pluginLists.isNotEmpty()) {
                item {
                    GroupCard {
                        pluginLists.forEachIndexed { i, repo ->
                            if (i > 0) RowDivider()
                            val updateCount = pluginsManager.updates(repo).size
                            val sub = buildString {
                                append("${repo.entries.size} plugins")
                                if (updateCount > 0) append(" · $updateCount update${if (updateCount == 1) "" else "s"}")
                            }
                            ListRow(
                                title = repo.title,
                                subtitle = sub,
                                icon = Icons.Rounded.Extension,
                                onClick = { onOpenPluginList(repo.id) },
                                trailing = {
                                    Row {
                                        IconButton(onClick = {
                                            scope.launch {
                                                runCatching { pluginsManager.refreshList(repo.id) }
                                                    .onSuccess { onMessage("Refreshed ${it.title}") }
                                                    .onFailure { onMessage(it.message ?: "Could not refresh ${repo.title}") }
                                            }
                                        }) { Icon(Icons.Rounded.Refresh, contentDescription = "Refresh ${repo.title}") }
                                        IconButton(onClick = {
                                            scope.launch {
                                                pluginsManager.removeList(repo.id)
                                                onMessage("Removed ${repo.title}")
                                            }
                                        }) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove ${repo.title}") }
                                    }
                                }
                            )
                        }
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = pluginLink,
                        onValueChange = { pluginLink = it; pluginProblem = null },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Plugin repo or .js link") },
                        placeholder = { Text("https://…/plugins.json") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                    )
                    MainButton(
                        if (addingPlugin) "Opening…" else "Add plugin repo",
                        enabled = pluginLink.isNotBlank() && !addingPlugin,
                        icon = Icons.Rounded.Add,
                        onClick = {
                            addingPlugin = true
                            pluginProblem = null
                            scope.launch {
                                runCatching { pluginsManager.openLink(pluginLink) }
                                    .onSuccess { opened ->
                                        pluginsManager.keepList(opened)
                                        pluginLink = ""
                                        onMessage("Added ${opened.title}, ${opened.entries.size} plugins")
                                        onOpenPluginList(opened.id)
                                    }
                                    .onFailure { pluginProblem = it.message ?: "Could not open plugin repo" }
                                addingPlugin = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    pluginProblem?.let { Notice(title = "Could not add plugin repo", text = it, isError = true) }
                    HelpText("Plugins run closed-in, away from your novel library, files and other logins. Copy the starter plugin repo below to test or build your own on GitHub.")
                    SelectionContainer { Text(MediaPluginManager.STARTER_PLUGIN_REPO, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                    SecondButton("Fill starter plugin repo", onClick = { pluginLink = MediaPluginManager.STARTER_PLUGIN_REPO }, modifier = Modifier.fillMaxWidth())
                }
            }
            if (installedPlugins.isNotEmpty()) {
                item { SectionTitle("Installed plugins (${installedPlugins.size})") }
                item {
                    GroupCard {
                        installedPlugins.forEachIndexed { i, p ->
                            if (i > 0) RowDivider()
                            val trial = pluginTrials[p.id]
                            val testing = testingPluginId == p.id
                            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(p.name, style = MaterialTheme.typography.titleMedium)
                                        Text("${p.mediaKind?.label ?: p.kind} · v${p.version}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (testing) CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.padding(horizontal = 8.dp))
                                    else TextButton(onClick = {
                                        testingPluginId = p.id
                                        scope.launch {
                                            val r = pluginsManager.tryInstalled(p)
                                            pluginTrials = pluginTrials + (p.id to r)
                                            onMessage(r.detail)
                                            testingPluginId = null
                                        }
                                    }) { Text("Test") }
                                    Switch(
                                        checked = p.enabled,
                                        onCheckedChange = { on -> scope.launch { pluginsManager.setEnabled(p.id, on) } }
                                    )
                                    IconButton(onClick = {
                                        scope.launch { pluginsManager.remove(p.id); onMessage("Removed ${p.name}") }
                                    }) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove ${p.name}") }
                                }
                                if (trial != null) {
                                    Text(
                                        trial.detail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (trial.works) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item { SectionTitle("Source repos: add sources by link") }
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
                SecondButton(if (adding) "Adding…" else "Add repo", enabled = link.isNotBlank() && !adding, onClick = {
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
                SelectionContainer { Text(MY_SOURCES_REPO, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                SecondButton("Use my Vellum Sources repo", onClick = { link = MY_SOURCES_REPO }, modifier = Modifier.fillMaxWidth())
                SelectionContainer { Text(STARTER_REPO, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                SecondButton("Add the starter repo", onClick = { link = STARTER_REPO }, modifier = Modifier.fillMaxWidth())
            }
        }

        MediaKind.entries.forEach { kind ->
            val list = rows.filter { it.info.mediaKind == kind && it.info.type != MediaSourceInfo.TYPE_PLUGIN }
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
