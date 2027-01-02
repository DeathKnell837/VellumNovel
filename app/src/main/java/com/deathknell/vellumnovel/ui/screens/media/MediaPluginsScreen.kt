package com.deathknell.vellumnovel.ui.screens.media

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.data.media.InstalledMediaPlugin
import com.deathknell.vellumnovel.data.media.MediaInstallResult
import com.deathknell.vellumnovel.data.media.MediaKind
import com.deathknell.vellumnovel.data.media.MediaPluginEntry
import com.deathknell.vellumnovel.data.media.MediaPluginManager
import com.deathknell.vellumnovel.data.media.MediaPluginTrial
import com.deathknell.vellumnovel.data.plugins.PluginQuestion
import com.deathknell.vellumnovel.data.plugins.PluginVersion
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.ConfirmDialog
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.Pill
import com.deathknell.vellumnovel.ui.components.RowDivider
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Browse, search, test, install, and update Comics & Watch plugins from a repo link. */
@Composable
fun MediaPluginListScreen(
    manager: MediaPluginManager,
    listId: String,
    onBack: () -> Unit,
    onMessage: (String) -> Unit
) {
    val lists by manager.lists.collectAsStateWithLifecycle()
    val installed by manager.installed.collectAsStateWithLifecycle()
    val list = lists.firstOrNull { it.id == listId }
    val scope = rememberCoroutineScope()

    var words by rememberSaveable { mutableStateOf("") }
    var selectedKind by rememberSaveable { mutableStateOf("") }
    var refreshing by remember { mutableStateOf(false) }
    var busyId by remember { mutableStateOf<String?>(null) }
    var trials by remember { mutableStateOf<Map<String, MediaPluginTrial>>(emptyMap()) }
    var pendingAsk by remember { mutableStateOf<MediaInstallResult.Ask?>(null) }

    if (list == null) {
        BackPage("Plugin repo", onBack) {
            item { Notice(text = "This plugin repo is no longer saved.") }
        }
        return
    }

    val installedById = remember(installed) { installed.associateBy { it.id } }
    val shown = remember(list.entries, words, selectedKind) {
        val q = words.trim().lowercase()
        list.entries.filter { e ->
            (selectedKind.isEmpty() || e.kind == selectedKind) &&
                (q.isEmpty() || e.name.lowercase().contains(q) || e.site.lowercase().contains(q) || e.kind.contains(q))
        }.sortedBy { it.name.lowercase() }
    }

    fun installEntry(entry: MediaPluginEntry, yesTo: Set<PluginQuestion> = emptySet()) {
        busyId = entry.id
        scope.launch {
            runCatching { manager.install(entry, list, yesTo) }
                .onSuccess { res ->
                    when (res) {
                        is MediaInstallResult.Done -> onMessage("Installed ${res.plugin.name} v${res.plugin.version}")
                        is MediaInstallResult.Ask -> pendingAsk = res
                    }
                }
                .onFailure { onMessage(it.message ?: "Could not install ${entry.name}") }
            busyId = null
        }
    }

    fun testEntry(entry: MediaPluginEntry) {
        busyId = entry.id
        scope.launch {
            val result = manager.tryOut(entry)
            trials = trials + (entry.id to result)
            onMessage(result.detail)
            busyId = null
        }
    }

    BackPage(list.title, onBack, actions = {
        IconButton(enabled = !refreshing, onClick = {
            refreshing = true
            scope.launch {
                runCatching { manager.refreshList(list.id) }
                    .onSuccess { onMessage("Updated ${it.title} (${it.entries.size} plugins)") }
                    .onFailure { onMessage(it.message ?: "Could not refresh repo") }
                refreshing = false
            }
        }) {
            if (refreshing) CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.padding(8.dp))
            else Icon(Icons.Rounded.Refresh, contentDescription = "Refresh plugin repo")
        }
    }) {
        item {
            OutlinedTextField(
                value = words,
                onValueChange = { words = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Search plugins") }
            )
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Pill("All", selected = selectedKind.isEmpty(), onClick = { selectedKind = "" }) }
                MediaKind.entries.forEach { k ->
                    item { Pill(k.label, selected = selectedKind == k.key, onClick = { selectedKind = k.key }) }
                }
            }
        }
        if (list.leftOut > 0) {
            item { HelpText("${list.leftOut} plugin entries could not be read and were left out.") }
        }
        if (shown.isEmpty()) {
            item { HelpText("No plugins match your filter.") }
        } else {
            item {
                GroupCard {
                    shown.forEachIndexed { i, entry ->
                        if (i > 0) RowDivider()
                        val mine: InstalledMediaPlugin? = installedById[entry.id]
                        val hasUpdate = mine != null && mine.listId == list.id && PluginVersion.isNewer(entry.version, mine.version)
                        val trial = trials[entry.id]
                        val busy = busyId == entry.id
                        val host = entry.site.toHttpUrlOrNull()?.host?.removePrefix("www.") ?: entry.site
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(entry.name, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "${entry.mediaKind?.label ?: entry.kind} · $host · v${entry.version}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (busy) {
                                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.padding(horizontal = 12.dp))
                                } else {
                                    TextButton(onClick = { testEntry(entry) }) { Text("Test") }
                                    val actionLabel = when {
                                        mine == null -> "Add"
                                        mine.listId != list.id -> "Replace"
                                        hasUpdate -> "Update"
                                        else -> "Added"
                                    }
                                    TextButton(
                                        enabled = mine == null || hasUpdate || mine.listId != list.id,
                                        onClick = { installEntry(entry) }
                                    ) { Text(actionLabel) }
                                }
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

    pendingAsk?.let { ask ->
        val reasons = buildList {
            if (PluginQuestion.OTHER_SITE in ask.questions) add("Its site changed from ${ask.installed.site} to ${ask.entry.site}.")
            if (PluginQuestion.OTHER_LIST in ask.questions) add("It comes from a different repo than the one installed.")
        }.joinToString(" ")
        ConfirmDialog(
            title = "Replace ${ask.entry.name}?",
            text = "$reasons Replacing it clears what the old plugin stored.",
            confirmLabel = "Replace",
            onConfirm = {
                pendingAsk = null
                installEntry(ask.entry, ask.questions)
            },
            onDismiss = { pendingAsk = null }
        )
    }
}
