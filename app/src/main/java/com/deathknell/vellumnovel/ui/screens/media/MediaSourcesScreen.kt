package com.deathknell.vellumnovel.ui.screens.media

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.data.media.AddedMediaRepo
import com.deathknell.vellumnovel.data.media.InstalledMediaPlugin
import com.deathknell.vellumnovel.data.media.MediaCenter
import com.deathknell.vellumnovel.data.media.MediaKind
import com.deathknell.vellumnovel.data.media.MediaPluginManager
import com.deathknell.vellumnovel.data.media.MediaPluginTrial
import com.deathknell.vellumnovel.data.media.MediaSourceInfo
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.ConfirmDialog
import com.deathknell.vellumnovel.ui.components.ExtensionIconAvatar
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.components.SwitchRow
import com.deathknell.vellumnovel.ui.components.VellumSheet
import com.deathknell.vellumnovel.ui.screens.more.Field
import com.deathknell.vellumnovel.ui.screens.more.PluginLists
import com.deathknell.vellumnovel.ui.screens.more.SheetColumn
import com.deathknell.vellumnovel.ui.screens.more.countOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/** What a source is, in one short line. Where it comes from counts only for added lists. */
private fun MediaSourceInfo.line(list: String?): String = listOfNotNull(
    note.takeIf { it.isNotBlank() } ?: licence.takeIf { it.isNotBlank() },
    when (type) {
        MediaSourceInfo.TYPE_SITE -> "Opens its own site"
        MediaSourceInfo.TYPE_YOUTUBE -> "Plays in YouTube's player"
        else -> null
    },
    list?.let { "From $it" }
).joinToString(". ") { it.trimEnd('.') }

/** A list to copy and change. It shows one source of each type the app reads. */
const val STARTER_REPO = "https://raw.githubusercontent.com/DeathKnell837/VellumNovel/main/repos/starter.json"

/** The user's public website-only Vellum Sources repo. */
const val MY_SOURCES_REPO = "https://raw.githubusercontent.com/DeathKnell837/vellum-sources/main/my-repo.json"

private sealed interface Sheet {
    data class Plugin(val id: String) : Sheet
    data class SourceList(val url: String) : Sheet
    data object AddPlugins : Sheet
    data object AddSourceList : Sheet
    data object YouTube : Sheet
}

/** Sources of Comics and Watch, in the same order as the page for novels: plugins and their repos, what comes with the app, added lists. */
@Composable
fun MediaSourcesScreen(
    center: MediaCenter,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    onOpenPluginList: (String) -> Unit = {}
) {
    val rows by center.sources.collectAsStateWithLifecycle()
    val state by center.store.state.collectAsStateWithLifecycle()
    val manager = center.mediaPlugins
    val repos by (manager?.lists ?: flowOf(emptyList())).collectAsStateWithLifecycle(initialValue = emptyList())
    val plugins by (manager?.installed ?: flowOf(emptyList())).collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf<Sheet?>(null) }
    var askingAge by remember { mutableStateOf(false) }
    var allPlugins by rememberSaveable { mutableStateOf(false) }
    var trials by remember { mutableStateOf<Map<String, MediaPluginTrial>>(emptyMap()) }
    val mature = state.settings.showMature
    val close: () -> Unit = { open = null }

    // Lists added by link change now and then. Once a day is enough, and a failure can wait for the next time.
    LaunchedEffect(Unit) {
        val old = System.currentTimeMillis() - DAY_MS
        center.store.state.value.settings.repos.filter { it.checkedAt < old }.forEach { center.refreshRepo(it.url) }
    }

    BackPage("Comics and Watch sources", onBack) {
        item(key = "intro") { HelpText("Switch one off and it leaves Comics or Watch. What you saved stays.") }

        if (manager != null) item(key = "plugins") {
            Column {
                SectionTitle("Plugins")
                GroupCard {
                    val sorted = plugins.sortedBy { it.name.lowercase() }
                    val shown = if (allPlugins || sorted.size <= FEW + 1) sorted else sorted.take(FEW)
                    shown.forEach { p ->
                        PluginRow(
                            p, trials[p.id],
                            onOpen = { open = Sheet.Plugin(p.id) },
                            onSwitch = { on -> scope.launch { manager.setEnabled(p.id, on) } }
                        )
                        RowDivider()
                    }
                    if (shown.size < sorted.size) {
                        ListRow("Show all ${sorted.size} plugins", subtitle = "${sorted.count { it.enabled }} are on", onClick = { allPlugins = true })
                        RowDivider()
                    }
                    repos.forEach { repo ->
                        val newer = remember(repo, plugins) { manager.updates(repo).size }
                        ListRow(
                            title = repoTitle(repo.title),
                            subtitle = if (newer > 0) countOf(newer, "new version") else countOf(repo.entries.size, "plugin") + " to pick from",
                            icon = Icons.Rounded.FormatListBulleted,
                            onClick = { onOpenPluginList(repo.id) }
                        )
                        RowDivider()
                    }
                    ListRow(
                        title = if (repos.isEmpty()) "Add a plugin repo" else "Add another repo",
                        subtitle = "Paste its link, pick what you want",
                        icon = Icons.Rounded.Add,
                        onClick = { open = Sheet.AddPlugins }
                    )
                }
            }
        }

        MediaKind.entries.forEach { kind ->
            val list = rows.filter { it.info.mediaKind == kind && it.info.type != MediaSourceInfo.TYPE_PLUGIN }
            if (list.isEmpty()) return@forEach
            item(key = "kind ${kind.key}") {
                Column {
                    SectionTitle(kind.label)
                    GroupCard {
                        list.forEachIndexed { i, row ->
                            if (i > 0) RowDivider()
                            val locked = row.info.mature && !mature
                            SwitchRow(
                                title = if (row.info.mature) "${row.info.name} (18+)" else row.info.name,
                                subtitle = if (locked) "Needs 18+, further down this page" else row.info.line(row.fromRepo),
                                checked = row.on,
                                enabled = !locked,
                                onCheckedChange = { center.setOn(row.info.id, it) }
                            )
                        }
                    }
                }
            }
        }

        item(key = "lists") {
            Column {
                SectionTitle("Source lists")
                GroupCard {
                    ListRow(title = center.builtInName, subtitle = "Comes with the app", icon = Icons.Rounded.Inventory2)
                    state.settings.repos.forEach { repo ->
                        RowDivider()
                        ListRow(title = repo.name, subtitle = countOf(repo.sources.size, "source"), icon = Icons.Rounded.Inventory2, onClick = { open = Sheet.SourceList(repo.url) })
                    }
                    RowDivider()
                    ListRow(title = "Add a source list", subtitle = "A file of sites, by link", icon = Icons.Rounded.Add, onClick = { open = Sheet.AddSourceList })
                }
            }
        }

        item(key = "more") {
            Column {
                SectionTitle("More")
                GroupCard {
                    SwitchRow(
                        title = "Show 18+ titles",
                        subtitle = if (mature) "They show in Watch and its search" else "They and their history stay hidden",
                        checked = mature,
                        onCheckedChange = { on -> if (on) askingAge = true else { center.setShowMature(false); onMessage("18+ is off") } }
                    )
                    RowDivider()
                    ListRow(
                        title = "YouTube key",
                        subtitle = if (state.settings.youtubeKey.isBlank()) "Optional. Shows whole channels and lets you search them" else "Saved",
                        icon = Icons.Rounded.Key,
                        onClick = { open = Sheet.YouTube }
                    )
                }
            }
        }
    }

    if (askingAge) {
        AlertDialog(
            onDismissRequest = { askingAge = false },
            title = { Text("Are you 18 or older?") },
            text = { Text("18+ shows films rated for grown-ups, with violence and frightening scenes. They come from public domain archives, never from adult sites. You can switch this off again at any time.") },
            confirmButton = { TextButton(onClick = { askingAge = false; center.setShowMature(true); onMessage("18+ is on") }) { Text("Yes, I am 18 or older") } },
            dismissButton = { TextButton(onClick = { askingAge = false }) { Text("No") } }
        )
    }

    when (val now = open) {
        null -> Unit
        is Sheet.Plugin -> {
            val plugin = plugins.firstOrNull { it.id == now.id }
            if (manager == null || plugin == null) LaunchedEffect(now) { close() }
            else VellumSheet(title = plugin.name, onDismiss = close) {
                InstalledPluginBody(
                    plugin, trials[plugin.id],
                    onTest = { manager.tryInstalled(plugin).also { trials = trials + (plugin.id to it) } },
                    onRemove = { manager.remove(plugin.id); close(); onMessage("${plugin.name} was removed") }
                )
            }
        }
        is Sheet.SourceList -> {
            val repo = state.settings.repos.firstOrNull { it.url == now.url }
            if (repo == null) LaunchedEffect(now) { close() }
            else VellumSheet(title = repo.name, onDismiss = close) {
                SourceListBody(
                    repo,
                    onRefresh = {
                        when (val r = center.refreshRepo(repo.url)) {
                            is MediaCenter.RepoAnswer.Added -> "Up to date, ${countOf(r.count, "source")}" to false
                            is MediaCenter.RepoAnswer.Failed -> r.reason to true
                        }
                    },
                    onRemove = { close(); center.removeRepo(repo.url); onMessage("${repo.name} was removed") }
                )
            }
        }
        Sheet.AddPlugins -> if (manager != null) VellumSheet(title = "Add a plugin repo", onDismiss = close) {
            AddByLinkBody(
                help = "Each plugin reads one site inside the app. Paste the link of a repo made for VellumNovel: its GitHub page, its list file, or a single plugin.",
                label = "Show its plugins",
                ready = listOf("Use the starter repo" to MediaPluginManager.STARTER_PLUGIN_REPO),
                after = "Nothing is added until you pick a plugin.",
                onAdd = { link ->
                    try {
                        val repo = manager.openLink(link)
                        manager.keepList(repo)
                        close()
                        onOpenPluginList(repo.id)
                        null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        PlainError.of(e)
                    }
                }
            )
        }
        Sheet.AddSourceList -> VellumSheet(title = "Add a source list", onDismiss = close) {
            AddByLinkBody(
                help = "A source list is one file that names sites and channels. To make your own, copy the starter list on GitHub, change it, and paste its Raw link here.",
                label = "Add",
                ready = listOf("Use my Vellum Sources" to MY_SOURCES_REPO, "Use the starter list" to STARTER_REPO)
                    .filter { (_, url) -> state.settings.repos.none { it.url == url } },
                after = null,
                onAdd = { link ->
                    when (val r = center.addRepo(link)) {
                        is MediaCenter.RepoAnswer.Added -> {
                            close()
                            onMessage("${r.name} was added with ${countOf(r.count, "source")}" + if (r.leftOut.isEmpty()) "" else ". Left out: " + r.leftOut.take(2).joinToString("; "))
                            null
                        }
                        is MediaCenter.RepoAnswer.Failed -> r.reason
                    }
                }
            )
        }
        Sheet.YouTube -> VellumSheet(title = "YouTube key", onDismiss = close) {
            YouTubeKeyBody(state.settings.youtubeKey) { key ->
                center.store.settings { it.copy(youtubeKey = key) }
                close()
                onMessage(if (key.isBlank()) "The key was taken out" else "The key is saved")
            }
        }
    }
}

/** A GitHub project is called "owner/project", which is too long for a row. */
internal fun repoTitle(title: String): String = title.trimEnd('/').substringAfterLast('/').ifEmpty { title }

@Composable
private fun PluginRow(plugin: InstalledMediaPlugin, trial: MediaPluginTrial?, onOpen: () -> Unit, onSwitch: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClickLabel = "Details", onClick = onOpen)
            .defaultMinSize(minHeight = 76.dp).padding(start = 16.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ExtensionIconAvatar(label = letters(plugin.name), accentColor = colors.primary, iconGlyph = "", size = 40.dp)
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(plugin.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                when {
                    !plugin.enabled -> "Off"
                    trial?.works == true -> "Works, checked just now"
                    trial != null -> "Didn't work just now"
                    else -> "${plugin.mediaKind?.label ?: plugin.kind}, ${PluginLists.host(plugin.site)}"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (plugin.enabled && trial?.works == false) colors.error else colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = plugin.enabled, onCheckedChange = onSwitch, modifier = Modifier.semantics { contentDescription = "Use ${plugin.name}" })
    }
}

internal fun letters(name: String): String = name.filter { it.isLetterOrDigit() }.take(2).ifEmpty { "?" }

/** An added plugin: trying it down to a chapter or a video, and removing it. */
@Composable
internal fun InstalledPluginBody(
    plugin: InstalledMediaPlugin,
    trial: MediaPluginTrial?,
    onTest: suspend () -> MediaPluginTrial,
    onRemove: suspend () -> Unit
) {
    val scope = rememberCoroutineScope()
    var testing by remember { mutableStateOf(false) }
    var askRemove by remember { mutableStateOf(false) }
    SheetColumn {
        HelpText("${plugin.mediaKind?.label ?: plugin.kind} from ${PluginLists.host(plugin.site)}. Version ${plugin.version}.")
        if (!testing) trial?.let { TrialNotice(it, plugin.mediaKind) }
        MainButton(
            if (testing) "Trying a title" else if (trial == null) "Check now" else "Check again",
            enabled = !testing,
            onClick = { testing = true; scope.launch { try { onTest() } finally { testing = false } } },
            modifier = Modifier.fillMaxWidth()
        )
        SecondButton("Remove", { askRemove = true }, Modifier.fillMaxWidth(), danger = true)
    }
    if (askRemove) ConfirmDialog(
        title = "Remove ${plugin.name}?", text = REMOVE_MEDIA_PLUGIN, confirmLabel = "Remove", danger = true,
        onConfirm = { askRemove = false; scope.launch { onRemove() } }, onDismiss = { askRemove = false }
    )
}

internal const val REMOVE_MEDIA_PLUGIN = "The plugin and what it stored go away. What you saved from it stays in your library, but opens again only when you add the plugin back."

@Composable
internal fun TrialNotice(trial: MediaPluginTrial, kind: MediaKind?) {
    val parts = if (kind?.isVideo == true) "episode" else "chapter"
    Notice(
        title = when {
            trial.works -> "It works"
            trial.step == "list" -> "It gave no titles"
            trial.step == "parts" -> "Titles show, but no ${parts}s"
            trial.step == "open" -> "Titles show, but no $parts opens"
            else -> "It could not be tried"
        },
        text = if (trial.works) "${countOf(trial.itemCount, "title")} on the first page, and the first $parts opens." else trial.detail,
        isError = !trial.works
    )
}

@Composable
internal fun SourceListBody(repo: AddedMediaRepo, onRefresh: suspend () -> Pair<String, Boolean>, onRemove: () -> Unit) {
    val scope = rememberCoroutineScope()
    var looking by remember { mutableStateOf(false) }
    var answer by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var askRemove by remember { mutableStateOf(false) }
    SheetColumn {
        HelpText(repo.sources.take(8).joinToString(", ") { it.name } + if (repo.sources.size > 8) " and ${repo.sources.size - 8} more." else ".")
        HelpText(repo.url)
        answer?.let { (text, bad) -> Notice(text = text, isError = bad) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SecondButton(
                if (looking) "Looking" else "Update", enabled = !looking, modifier = Modifier.weight(1f),
                onClick = { looking = true; scope.launch { try { answer = onRefresh() } finally { looking = false } } }
            )
            SecondButton("Remove list", { askRemove = true }, Modifier.weight(1f), danger = true)
        }
    }
    if (askRemove) ConfirmDialog(
        title = "Remove this list?", text = "Its sources leave Comics and Watch. What you saved from them stays in your library.", confirmLabel = "Remove", danger = true,
        onConfirm = { askRemove = false; onRemove() }, onDismiss = { askRemove = false }
    )
}

/** Paste a link, or use a ready one. [onAdd] gives back what went wrong, or null. */
@Composable
internal fun AddByLinkBody(help: String, label: String, ready: List<Pair<String, String>>, after: String?, onAdd: suspend (String) -> String?) {
    val scope = rememberCoroutineScope()
    var link by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun add(what: String) {
        busy = true
        problem = null
        scope.launch { try { problem = onAdd(what.trim()) } finally { busy = false } }
    }
    SheetColumn {
        HelpText(help)
        Field("Link", link, { link = it; problem = null }, KeyboardType.Uri, placeholder = "https://")
        problem?.let { Notice(text = it, isError = true) }
        MainButton(if (busy) "Looking at it" else label, enabled = !busy && link.isNotBlank(), onClick = { add(link) }, modifier = Modifier.fillMaxWidth())
        ready.forEach { (name, url) ->
            SecondButton(name, enabled = !busy, onClick = { link = url; add(url) }, modifier = Modifier.fillMaxWidth())
        }
        after?.let { HelpText(it) }
    }
}

@Composable
internal fun YouTubeKeyBody(saved: String, onSave: (String) -> Unit) {
    var key by rememberSaveable { mutableStateOf(saved) }
    SheetColumn {
        HelpText("Without a key, YouTube channels show their newest videos. With your own free key from Google Cloud (YouTube Data API v3), they show every series and you can search them.")
        Field("Your YouTube key", key, { key = it.trim() }, hidden = true)
        MainButton(if (saved.isNotBlank() && key.isBlank()) "Take the key out" else "Save", enabled = key != saved, onClick = { onSave(key) }, modifier = Modifier.fillMaxWidth())
    }
}

private const val FEW = 6
internal const val DAY_MS = 24 * 60 * 60_000L
