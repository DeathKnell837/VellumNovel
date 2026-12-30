package com.deathknell.vellumnovel.ui.screens.more

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.sources.NovelSource
import com.deathknell.vellumnovel.ui.components.BackHeader
import com.deathknell.vellumnovel.ui.components.ConfirmDialog
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.Pill
import com.deathknell.vellumnovel.ui.components.PinButton
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.SourceBrowserDialog
import kotlinx.coroutines.launch

/** One added plugin, as its page shows it. */
internal data class MyPlugin(val id: String, val source: NovelSource, val on: Boolean, val pinned: Boolean, val status: SourceStatus, val busy: Boolean)

internal enum class PluginGroup(val label: String, val has: (MyPlugin) -> Boolean) {
    ALL("All", { true }),
    PINNED("Pinned", { it.pinned }),
    WORKS("Works", { it.on && it.status.mood == SourceStatus.Mood.GOOD }),
    LOOK("Needs a look", { it.on && it.status.mood in setOf(SourceStatus.Mood.BAD, SourceStatus.Mood.WANTS_CHECK, SourceStatus.Mood.LIMITED) }),
    OFF("Off", { !it.on })
}

/** All plugins the reader added. With a hundred of them, they need a page of their own. */
@Composable
fun MyPluginsScreen(container: AppContainer, onBack: () -> Unit, onMessage: (String) -> Unit, onOpenSource: (String) -> Unit) {
    val registry = container.sourceRegistry
    val prefs by container.preferencesStore.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferences())
    val health by container.database.sourceHealthDao().observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val plugins by container.plugins.installed.collectAsStateWithLifecycle()
    val active by registry.sourcesFlow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val checker = rememberSourceChecker(registry)
    var openId by remember { mutableStateOf<String?>(null) }
    var askRemove by remember { mutableStateOf(emptySet<String>()) }
    var browser by remember { mutableStateOf<Pair<NovelSource, String>?>(null) }

    val healthOf = remember(health) { health.associateBy { it.sourceId } }
    val mine = remember(plugins, active, healthOf, prefs.sourcesPinned, checker.checking, checker.clock) {
        plugins.mapNotNull { p ->
            registry.byId(p.sourceId)?.let {
                MyPlugin(p.id, it, p.enabled, p.sourceId in prefs.sourcesPinned, SourceStatus.of(healthOf[p.sourceId], p.enabled, checker.clock), p.sourceId in checker.checking)
            }
        }
    }
    fun sourceIds(ids: Set<String>) = mine.filter { it.id in ids }.mapTo(HashSet()) { it.source.meta.id }

    MyPluginsPage(
        plugins = mine,
        onBack = onBack,
        onOpen = { openId = it },
        onPin = { ids, on -> scope.launch { container.preferencesStore.setSourcesPinned(sourceIds(ids), on) } },
        onSwitch = { ids, on -> scope.launch { container.plugins.setEnabled(ids, on) } },
        onCheck = { ids -> checker.check(mine.filter { it.id in ids && it.on }.map { it.source }) },
        onRemove = { askRemove = it }
    )

    mine.firstOrNull { it.id == openId }?.let { p ->
        val close = { openId = null }
        SourceSheet(
            source = p.source, status = p.status, busy = p.busy, on = p.on,
            onCheck = { checker.check(listOf(p.source)) },
            onOpenSite = { close(); browser = p.source to (if (p.status.mood == SourceStatus.Mood.WANTS_CHECK) registry.checkPage(p.source) else p.source.meta.webUrl) },
            onBrowse = { close(); onOpenSource(p.source.meta.id) },
            onRemove = { close(); askRemove = setOf(p.id) },
            onDismiss = close
        )
    }
    if (askRemove.isNotEmpty()) {
        val ids = askRemove
        val name = if (ids.size == 1) mine.firstOrNull { it.id in ids }?.source?.meta?.displayName.orEmpty() else "${ids.size} plugins"
        ConfirmDialog(
            title = "Remove $name?",
            text = "Novels you saved from ${if (ids.size == 1) "it" else "them"} stay with all their saved chapters, but they get no new ones.",
            confirmLabel = "Remove", danger = true,
            onConfirm = {
                askRemove = emptySet()
                val sources = sourceIds(ids)
                scope.launch {
                    container.plugins.removeAll(ids)
                    container.preferencesStore.setSourcesPinned(sources, false)
                    onMessage(if (ids.size == 1) "$name was removed" else "$name were removed")
                }
            },
            onDismiss = { askRemove = emptySet() }
        )
    }
    browser?.let { (source, url) ->
        val done = { browser = null; checker.check(listOf(source)) }
        SourceBrowserDialog(url = url, sourceName = source.meta.displayName, onRetry = done, onDismiss = done)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MyPluginsPage(
    plugins: List<MyPlugin>,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onPin: (Set<String>, Boolean) -> Unit,
    onSwitch: (Set<String>, Boolean) -> Unit,
    onCheck: (Set<String>) -> Unit,
    onRemove: (Set<String>) -> Unit
) {
    var words by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf(PluginGroup.ALL) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var ticked by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val shown = remember(plugins, words, group) {
        plugins.filter { p -> group.has(p) && "${p.source.meta.displayName} ${PluginLists.host(p.source.meta.webUrl)}".contains(words.trim(), ignoreCase = true) }
            .sortedWith(compareBy({ !it.pinned }, { it.source.meta.displayName.lowercase() }))
    }
    // Only what is still there counts, also after some were removed.
    val chosen = remember(plugins, ticked) { ticked.filterTo(LinkedHashSet()) { id -> plugins.any { it.id == id } } }
    fun leave() { selecting = false; ticked = emptyList() }
    BackHandler(enabled = selecting) { leave() }

    Column(Modifier.fillMaxSize().imePadding()) {
        BackHeader(if (selecting) "${chosen.size} selected" else "Your plugins", { if (selecting) leave() else onBack() }) {
            if (selecting) {
                val all = shown.isNotEmpty() && shown.all { it.id in chosen }
                TextButton(onClick = { ticked = if (all) emptyList() else shown.map { it.id } }) { Text(if (all) "Clear" else "Select all") }
            } else if (plugins.size > 1) {
                TextButton(onClick = { selecting = true }) { Text("Select") }
            }
        }
        OutlinedTextField(
            value = words, onValueChange = { words = it },
            placeholder = { Text("Name or site") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = { if (words.isNotEmpty()) IconButton(onClick = { words = "" }) { Icon(Icons.Rounded.Close, contentDescription = "Clear the search") } },
            singleLine = true, shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.Page)
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Dimens.Page, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PluginGroup.entries.forEach { g -> Pill(g.label, g == group, { group = g }, count = plugins.count(g.has)) }
        }
        LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 28.dp)) {
            if (shown.isEmpty()) item(key = "none") { HelpText("None here.", Modifier.padding(horizontal = Dimens.Page)) }
            items(shown, key = { it.id }, contentType = { "plugin" }) { p ->
                val tick = { ticked = if (p.id in chosen) ticked - p.id else ticked + p.id }
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .combinedClickable(
                            onClickLabel = if (selecting) "Tick" else "Details", onClick = { if (selecting) tick() else onOpen(p.id) },
                            onLongClickLabel = "Select", onLongClick = { selecting = true; if (p.id !in chosen) tick() }
                        )
                        .defaultMinSize(minHeight = 76.dp).padding(start = Dimens.Page, end = 12.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SourceIcon(p.source)
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(p.source.meta.displayName, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        StatusLine(p.status, p.busy)
                    }
                    if (selecting) Checkbox(checked = p.id in chosen, onCheckedChange = null, modifier = Modifier.padding(horizontal = 12.dp))
                    else PinButton(p.source.meta.displayName, p.pinned) { onPin(setOf(p.id), it) }
                }
                RowDivider()
            }
        }
        if (selecting && chosen.isNotEmpty()) BottomPanel {
            val picked = plugins.filter { it.id in chosen }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val pin = picked.any { !it.pinned }
                    SecondButton(if (pin) "Pin" else "Unpin", { onPin(chosen, pin); leave() }, Modifier.weight(1f))
                    val on = picked.any { !it.on }
                    SecondButton(if (on) "Turn on" else "Turn off", { onSwitch(chosen, on); leave() }, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SecondButton("Check now", { onCheck(chosen); leave() }, Modifier.weight(1f))
                    SecondButton("Remove", { onRemove(chosen); leave() }, Modifier.weight(1f), danger = true)
                }
            }
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}
