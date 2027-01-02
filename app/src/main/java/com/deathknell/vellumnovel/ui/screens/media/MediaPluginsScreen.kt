package com.deathknell.vellumnovel.ui.screens.media

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.deathknell.vellumnovel.data.media.InstalledMediaPlugin
import com.deathknell.vellumnovel.data.media.MediaInstallResult
import com.deathknell.vellumnovel.data.media.MediaKind
import com.deathknell.vellumnovel.data.media.MediaPluginEntry
import com.deathknell.vellumnovel.data.media.MediaPluginList
import com.deathknell.vellumnovel.data.media.MediaPluginManager
import com.deathknell.vellumnovel.data.media.MediaPluginTrial
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.plugins.PluginQuestion
import com.deathknell.vellumnovel.data.plugins.PluginVersion
import com.deathknell.vellumnovel.ui.components.BackHeader
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.ConfirmDialog
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.ExtensionIconAvatar
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.Pill
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.VellumSheet
import com.deathknell.vellumnovel.ui.screens.more.PluginLists
import com.deathknell.vellumnovel.ui.screens.more.PluginState
import com.deathknell.vellumnovel.ui.screens.more.ProgressCard
import com.deathknell.vellumnovel.ui.screens.more.SheetColumn
import com.deathknell.vellumnovel.ui.screens.more.countOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Where a plugin of a repo stands on this phone, in the same four states as plugins for novels. */
internal fun pluginState(entry: MediaPluginEntry, list: MediaPluginList, mine: InstalledMediaPlugin?): PluginState = when {
    mine == null -> PluginState.NEW
    mine.listId != list.id -> PluginState.FROM_ELSEWHERE
    PluginVersion.isNewer(entry.version, mine.version) -> PluginState.UPDATE
    else -> PluginState.ADDED
}

/** All plugins of one Comics and Watch repo. Works like the page for novel plugins. */
@Composable
fun MediaPluginListScreen(
    manager: MediaPluginManager,
    listId: String,
    onBack: () -> Unit,
    onMessage: (String) -> Unit
) {
    val lists by manager.lists.collectAsStateWithLifecycle()
    val mine by manager.installed.collectAsStateWithLifecycle()
    val adding by manager.adding.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var looking by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var askRemove by remember { mutableStateOf(false) }
    var askAll by remember { mutableStateOf(false) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }

    val list = lists.firstOrNull { it.id == listId }
    if (list == null) {
        BackPage("Plugin repo", onBack) { item { Notice(text = "This repo isn't in the app anymore.") } }
        return
    }
    val installed = remember(mine) { mine.associateBy { it.id } }

    suspend fun look(quiet: Boolean) {
        looking = true
        try {
            manager.refreshList(listId)
            problem = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!quiet) problem = PlainError.of(e)
        } finally {
            looking = false
        }
    }
    LaunchedEffect(listId) { if (System.currentTimeMillis() - list.loadedAt > DAY_MS) look(quiet = true) }

    fun many(entries: List<MediaPluginEntry>, what: String) = manager.addMany(entries, list) { done, failed ->
        scope.launch { onMessage(countOf(done, "plugin") + " $what" + if (failed.isEmpty()) "" else ". Not done: ${someOf(failed)}. Open one to see why.") }
    }

    MediaPluginListPage(
        list, installed, looking, problem, adding?.takeIf { it.listId == listId }, onBack,
        onRefresh = { scope.launch { look(quiet = false) } },
        onRemove = { askRemove = true },
        onOpen = { openId = it.id },
        onAddAll = { askAll = true },
        onUpdateAll = { many(manager.updates(list), "updated") }
    )

    list.entries.firstOrNull { it.id == openId }?.let { entry ->
        VellumSheet(title = entry.name, onDismiss = { openId = null }) {
            MediaPluginBody(
                entry, pluginState(entry, list, installed[entry.id]), installed[entry.id],
                onAdd = { yes -> manager.install(entry, list, yes) },
                onTry = { manager.tryOut(entry) },
                onDone = { openId = null; onMessage(it) },
                onRemove = { manager.remove(entry.id) }
            )
        }
    }
    val new = list.entries.filter { it.id !in installed }
    if (askAll) ConfirmDialog(
        title = "Add all ${new.size}?",
        text = "Other people made these plugins, and nobody checked them for this app. Only add sites that share their work with its makers' okay. Each one can be switched off or removed again.",
        confirmLabel = "Add all",
        onConfirm = { askAll = false; many(new, "added") },
        onDismiss = { askAll = false }
    )
    if (askRemove) ConfirmDialog(
        title = "Remove this repo?",
        text = "Only the repo goes away. Plugins you added from it stay, but get no new versions until you add the repo again.",
        confirmLabel = "Remove",
        danger = true,
        onConfirm = {
            askRemove = false
            scope.launch {
                manager.removeList(listId)
                onMessage("${repoTitle(list.title)} was removed")
                onBack()
            }
        },
        onDismiss = { askRemove = false }
    )
}

@Composable
internal fun MediaPluginListPage(
    list: MediaPluginList,
    installed: Map<String, InstalledMediaPlugin>,
    looking: Boolean,
    problem: String?,
    adding: MediaPluginManager.Adding?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onRemove: () -> Unit,
    onOpen: (MediaPluginEntry) -> Unit,
    onAddAll: () -> Unit,
    onUpdateAll: () -> Unit
) {
    var words by rememberSaveable { mutableStateOf("") }
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    val kinds = remember(list) { MediaKind.entries.filter { k -> list.entries.any { it.mediaKind == k } } }
    val found = remember(list, installed, words, picked) {
        val wanted = words.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        list.entries
            .filter { e -> (picked == null || e.kind == picked) && "${e.name} ${PluginLists.host(e.site)}".lowercase().let { t -> wanted.all { it in t } } }
            .sortedWith(
                compareBy(
                    { when (pluginState(it, list, installed[it.id])) { PluginState.UPDATE -> 0; PluginState.NEW -> 2; else -> 1 } },
                    { it.name.lowercase() }
                )
            )
    }
    Column(modifier = Modifier.fillMaxSize().imePadding()) {
        BackHeader(repoTitle(list.title), onBack) {
            if (looking) CircularProgressIndicator(modifier = Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
            else IconButton(onClick = onRefresh) { Icon(Icons.Rounded.Refresh, contentDescription = "Look for new versions") }
            IconButton(onClick = onRemove) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove this repo") }
        }
        Column(modifier = Modifier.padding(horizontal = Dimens.Page), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val newer = list.entries.count { pluginState(it, list, installed[it.id]) == PluginState.UPDATE }
            val new = list.entries.count { it.id !in installed }
            if (adding != null) ProgressCard("Working on it", "${adding.done} of ${adding.total}", adding.done.toFloat() / adding.total.coerceAtLeast(1))
            else {
                if (newer > 1) MainButton("Update all $newer", onUpdateAll, Modifier.fillMaxWidth())
                if (new > 1) SecondButton("Add all $new", onAddAll, Modifier.fillMaxWidth(), icon = Icons.Rounded.DoneAll)
            }
            if (list.entries.size > SEARCH_FROM) OutlinedTextField(
                value = words,
                onValueChange = { words = it },
                placeholder = { Text("Name or site") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = { if (words.isNotEmpty()) IconButton(onClick = { words = "" }) { Icon(Icons.Rounded.Close, contentDescription = "Clear the search") } },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
            problem?.let { Notice(text = it, isError = true) }
        }
        if (kinds.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Dimens.Page, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Pill("All", picked == null, { picked = null }, count = list.entries.size)
                kinds.forEach { k -> Pill(k.label, picked == k.key, { picked = if (picked == k.key) null else k.key }) }
            }
        } else Spacer(Modifier.size(12.dp))
        if (found.isEmpty()) {
            HelpText("No plugin here fits that. Try a shorter word or another kind.", Modifier.padding(horizontal = Dimens.Page))
        } else {
            GroupCard(modifier = Modifier.weight(1f, fill = false).padding(horizontal = Dimens.Page)) {
                LazyColumn(contentPadding = PaddingValues(bottom = 4.dp)) {
                    items(found, key = { it.id }, contentType = { "plugin" }) { entry ->
                        EntryRow(entry, pluginState(entry, list, installed[entry.id])) { onOpen(entry) }
                        RowDivider()
                    }
                }
            }
        }
        if (list.leftOut > 0) HelpText("${countOf(list.leftOut, "plugin")} of this repo can't be read by the app.", Modifier.padding(horizontal = Dimens.Page, vertical = 12.dp))
        Spacer(Modifier.navigationBarsPadding().height(12.dp))
    }
}

@Composable
private fun EntryRow(entry: MediaPluginEntry, state: PluginState, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClickLabel = "Details", onClick = onOpen)
            .defaultMinSize(minHeight = 72.dp).padding(start = 18.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ExtensionIconAvatar(label = letters(entry.name), accentColor = colors.primary, iconGlyph = "", size = 40.dp)
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(entry.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(PluginLists.host(entry.site), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(entry.mediaKind?.label ?: entry.kind, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        when (state) {
            PluginState.NEW -> TextButton(onClick = onOpen) { Text("Add") }
            PluginState.UPDATE -> TextButton(onClick = onOpen) { Text("Update") }
            PluginState.ADDED, PluginState.FROM_ELSEWHERE ->
                Text("Added", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp))
        }
    }
}

/** One plugin: what it is, what it may do, trying it before or after adding, and adding, updating or removing it. */
@Composable
internal fun MediaPluginBody(
    entry: MediaPluginEntry,
    state: PluginState,
    mine: InstalledMediaPlugin?,
    onAdd: suspend (Set<PluginQuestion>) -> MediaInstallResult,
    onTry: suspend () -> MediaPluginTrial,
    onDone: (String) -> Unit,
    onRemove: suspend () -> Unit
) {
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var ask by remember { mutableStateOf<MediaInstallResult.Ask?>(null) }
    var trial by remember { mutableStateOf<MediaPluginTrial?>(null) }
    var askRemove by remember { mutableStateOf(false) }
    val host = PluginLists.host(entry.site)

    fun run(name: String, what: suspend () -> Unit) {
        step = name
        problem = null
        scope.launch {
            try {
                what()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = PlainError.of(e)
            } finally {
                step = null
            }
        }
    }
    fun add(yes: Set<PluginQuestion>) = run(if (state == PluginState.UPDATE) "Updating it" else "Adding it") {
        when (val result = onAdd(yes)) {
            is MediaInstallResult.Ask -> ask = result
            is MediaInstallResult.Done -> onDone(if (state == PluginState.UPDATE) "${entry.name} was updated" else "${entry.name} was added")
        }
    }

    SheetColumn {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(host, style = MaterialTheme.typography.titleMedium)
            HelpText(
                (entry.mediaKind?.label ?: entry.kind) +
                    if (state == PluginState.UPDATE) ". You have version ${mine?.version}, and ${entry.version} is out." else ". Version ${mine?.version ?: entry.version}."
            )
        }
        Notice(
            title = "What it can do",
            text = "It can open web pages, and on $host also as you, if you are logged in there. It can't see your library, your files, other plugins or your other logins.",
            icon = Icons.Rounded.Lock
        )
        trial?.let { TrialNotice(it, entry.mediaKind) }
        problem?.let { Notice(text = it, isError = true) }
        if (state != PluginState.ADDED) {
            HelpText("Other people made this plugin, and nobody checked it for this app. Only add sites that share their work with its makers' okay.")
            MainButton(
                text = step ?: when (state) {
                    PluginState.UPDATE -> "Update"
                    PluginState.FROM_ELSEWHERE -> "Use this one instead"
                    else -> "Add"
                },
                enabled = step == null,
                onClick = { add(emptySet()) },
                modifier = Modifier.fillMaxWidth()
            )
        }
        SecondButton(
            if (step != null && state == PluginState.ADDED) step.orEmpty() else if (trial == null) "Try it" else "Try it again",
            { run("Trying a title") { trial = onTry() } },
            Modifier.fillMaxWidth(), enabled = step == null
        )
        if (mine != null && step == null) SecondButton("Remove", { askRemove = true }, Modifier.fillMaxWidth(), danger = true)
    }

    ask?.let { a ->
        val text = listOfNotNull(
            "It is now for $host. The one you have is for ${PluginLists.host(a.installed.site)}.".takeIf { PluginQuestion.OTHER_SITE in a.questions },
            "The one you have came from another repo. This one takes its place and starts without what the old one had stored.".takeIf { PluginQuestion.OTHER_LIST in a.questions }
        ).joinToString(" ")
        ConfirmDialog(
            title = "Replace ${a.installed.name}?", text = text, confirmLabel = "Replace",
            onConfirm = { ask = null; add(a.questions) }, onDismiss = { ask = null }
        )
    }
    if (askRemove) ConfirmDialog(
        title = "Remove ${entry.name}?", text = REMOVE_MEDIA_PLUGIN, confirmLabel = "Remove", danger = true,
        onConfirm = { askRemove = false; scope.launch { onRemove(); onDone("${entry.name} was removed") } },
        onDismiss = { askRemove = false }
    )
}

/** A repo of a handful needs no search field. */
private const val SEARCH_FROM = 8
