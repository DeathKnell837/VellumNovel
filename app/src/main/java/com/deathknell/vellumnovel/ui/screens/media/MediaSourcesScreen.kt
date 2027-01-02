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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.data.media.MediaCenter
import com.deathknell.vellumnovel.data.media.MediaPluginManager
import com.deathknell.vellumnovel.data.media.MediaPluginTrial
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

/** A starter JSON repo for writing your own custom source list if desired. */
const val STARTER_REPO = "https://raw.githubusercontent.com/DeathKnell837/VellumNovel/main/repos/starter.json"

/**
 * Comics & Watch plugin repos and installed plugins — same flow as Novels' LNReader plugins:
 * built-in community plugin repos on top, add any Sora/Miru/VellumNovel repo by link,
 * and test, switch on/off, or remove installed plugins.
 */
@Composable
fun MediaSourcesScreen(
    center: MediaCenter,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    onOpenPluginList: (String) -> Unit = {}
) {
    val state by center.store.state.collectAsStateWithLifecycle()
    val pluginsManager = center.mediaPlugins
    val pluginLists by (pluginsManager?.lists ?: flowOf(emptyList())).collectAsStateWithLifecycle(initialValue = emptyList())
    val installedPlugins by (pluginsManager?.installed ?: flowOf(emptyList())).collectAsStateWithLifecycle(initialValue = emptyList())

    var pluginLink by rememberSaveable { mutableStateOf("") }
    var addingPlugin by remember { mutableStateOf(false) }
    var pluginProblem by remember { mutableStateOf<String?>(null) }
    var refreshingId by remember { mutableStateOf<String?>(null) }
    var testingPluginId by remember { mutableStateOf<String?>(null) }
    var pluginTrials by remember { mutableStateOf<Map<String, MediaPluginTrial>>(emptyMap()) }
    var askingAge by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val mature = state.settings.showMature

    if (askingAge) {
        AlertDialog(
            onDismissRequest = { askingAge = false },
            title = { Text("Are you 18 or older?") },
            text = { Text("Show 18+ titles in Comics and Watch. You can switch this off again at any time.") },
            confirmButton = { TextButton(onClick = { askingAge = false; center.setShowMature(true); onMessage("18+ is on") }) { Text("Yes, I am 18 or older") } },
            dismissButton = { TextButton(onClick = { askingAge = false }) { Text("No") } }
        )
    }

    BackPage("Comics and Watch sources", onBack) {
        item {
            HelpText("Install Comics and Watch sources from the plugin repos below — just like LNReader in Novels. Tap a repo to browse, test, and add the sources you want.")
        }

        if (pluginsManager != null) {
            item { SectionTitle("Plugin repos (Comics & Watch)") }
            if (pluginLists.isNotEmpty()) {
                item {
                    GroupCard {
                        pluginLists.forEachIndexed { i, repo ->
                            if (i > 0) RowDivider()
                            val builtIn = MediaPluginManager.isBuiltInList(repo.id)
                            val updateCount = pluginsManager.updates(repo).size
                            val sub = when {
                                repo.entries.isEmpty() && builtIn -> "Anime, Movies & Manga · Tap to load"
                                repo.entries.isEmpty() -> "Tap to load plugins"
                                updateCount > 0 -> "${repo.entries.size} plugins · $updateCount update${if (updateCount == 1) "" else "s"}"
                                else -> "${repo.entries.size} plugins"
                            }
                            ListRow(
                                title = repo.title,
                                subtitle = sub,
                                icon = Icons.Rounded.Extension,
                                onClick = { onOpenPluginList(repo.id) },
                                trailing = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (refreshingId == repo.id) {
                                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.padding(horizontal = 10.dp))
                                        } else {
                                            IconButton(onClick = {
                                                refreshingId = repo.id
                                                scope.launch {
                                                    runCatching { pluginsManager.refreshList(repo.id) }
                                                        .onSuccess { onMessage("Loaded ${it.title} (${it.entries.size} plugins)") }
                                                        .onFailure { onMessage(it.message ?: "Could not refresh ${repo.title}") }
                                                    refreshingId = null
                                                }
                                            }) { Icon(Icons.Rounded.Refresh, contentDescription = "Refresh ${repo.title}") }
                                        }
                                        if (!builtIn) {
                                            IconButton(onClick = {
                                                scope.launch {
                                                    pluginsManager.removeList(repo.id)
                                                    onMessage("Removed ${repo.title}")
                                                }
                                            }) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove ${repo.title}") }
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }

            item { SectionTitle("Add another plugin repo") }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = pluginLink,
                        onValueChange = { pluginLink = it; pluginProblem = null },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Sora, Miru, or VellumNovel repo link") },
                        placeholder = { Text("https://…/modules.json or index.json") },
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
                    HelpText("Plugins run closed-in inside QuickJS, away from your novel library, files, and other logins. Want to write your own on GitHub? Try the starter repo below:")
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

        if (state.settings.repos.isNotEmpty()) {
            item { SectionTitle("Older source repos") }
            item {
                GroupCard {
                    state.settings.repos.forEachIndexed { i, repo ->
                        if (i > 0) RowDivider()
                        ListRow(
                            title = repo.name,
                            subtitle = "${repo.sources.size} sources · ${repo.url}",
                            icon = Icons.Rounded.Inventory2,
                            trailing = {
                                IconButton(onClick = { center.removeRepo(repo.url); onMessage("Removed ${repo.name}") }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove ${repo.name}")
                                }
                            }
                        )
                    }
                }
            }
        }

        item { SectionTitle("18+") }
        item {
            GroupCard {
                SwitchRow(
                    title = "Show 18+ titles",
                    subtitle = if (mature) "On. 18+ sources show in Comics and Watch." else "Off. 18+ sources stay hidden.",
                    checked = mature,
                    onCheckedChange = { on -> if (on) askingAge = true else { center.setShowMature(false); onMessage("18+ is off") } }
                )
            }
        }
    }
}
