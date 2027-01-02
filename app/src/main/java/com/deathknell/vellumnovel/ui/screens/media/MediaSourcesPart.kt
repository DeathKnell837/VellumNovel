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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FormatListBulleted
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
import com.deathknell.vellumnovel.data.media.MediaPluginEntry
import com.deathknell.vellumnovel.data.media.MediaPluginList
import com.deathknell.vellumnovel.data.media.MediaPluginManager
import com.deathknell.vellumnovel.data.media.MediaPluginTrial
import com.deathknell.vellumnovel.data.media.MediaPicks
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.sources.NovelPicks
import com.deathknell.vellumnovel.data.media.MediaSection
import com.deathknell.vellumnovel.data.media.MediaSourceInfo
import com.deathknell.vellumnovel.data.media.MediaSourceRow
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
import com.deathknell.vellumnovel.ui.screens.more.AddRepositorySheet
import com.deathknell.vellumnovel.ui.screens.more.Field
import com.deathknell.vellumnovel.ui.screens.more.PickState
import com.deathknell.vellumnovel.ui.screens.more.PluginLists
import com.deathknell.vellumnovel.ui.screens.more.RecommendedRow
import com.deathknell.vellumnovel.ui.screens.more.SourceStatus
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

private sealed interface Sheet {
    data class Plugin(val id: String) : Sheet
    data class SourceList(val url: String) : Sheet
    data object AddRepo : Sheet
    data class Pick(val id: String) : Sheet
    data object AddSource : Sheet
    data object YouTube : Sheet
}

/**
 * The Comics and the Watch tab of the sources page, in the same order as its Novels tab: plugins and their repos, what
 * comes with the app, what the reader added, more. Gives back the rows, and shows its own sheets.
 */
@Composable
internal fun mediaSourceRows(
    center: MediaCenter,
    section: MediaSection,
    onMessage: (String) -> Unit,
    onOpenPluginList: (String) -> Unit,
    onOpenMyPlugins: () -> Unit,
    /** Tries the recommended ones when that was long ago. */
    testPicks: Boolean = false
): LazyListScope.() -> Unit {
    val rows by center.sources.collectAsStateWithLifecycle()
    val state by center.store.state.collectAsStateWithLifecycle()
    val manager = center.mediaPlugins
    val repos by (manager?.lists ?: flowOf(emptyList())).collectAsStateWithLifecycle(initialValue = emptyList())
    val installed by (manager?.installed ?: flowOf(emptyList())).collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf<Sheet?>(null) }
    var askingAge by remember { mutableStateOf(false) }
    val trials by (manager?.trials ?: flowOf(emptyMap())).collectAsStateWithLifecycle(initialValue = emptyMap())
    val mature = state.settings.showMature
    val picks = remember(section) { MediaPicks.of(section) }
    val pickTests by center.picks.tests.collectAsStateWithLifecycle()
    val pickRuns by center.picks.running.collectAsStateWithLifecycle()
    LaunchedEffect(section) { if (testPicks) center.picks.testIfOld(section) }
    fun rowOf(pick: MediaSourceInfo) = rows.firstOrNull { MediaPicks.same(it.info, pick) }
    fun use(pick: MediaSourceInfo) {
        val row = rowOf(pick)
        if (row == null) { center.addPick(pick); onMessage("${pick.name} was added") } else center.setOn(row.info.id, true)
    }
    val close: () -> Unit = { open = null }
    val plugins = remember(installed, section) { installed.filter { it.mediaKind in section.kinds }.sortedBy { it.name.lowercase() } }
    val sites = remember(rows, section) { rows.filter { it.info.mediaKind in section.kinds && it.info.type != MediaSourceInfo.TYPE_PLUGIN } }
    val builtIn = sites.filter { it.fromRepo == null }
    val added = sites.filter { it.fromRepo != null }
    // A list that only has sources for the other tab is shown there.
    val lists = state.settings.repos.filter { repo -> repo.sources.isEmpty() || repo.sources.any { it.mediaKind in section.kinds } }

    // Lists added by link change now and then. Once a day is enough, and a failure can wait for the next time.
    LaunchedEffect(Unit) {
        val old = System.currentTimeMillis() - DAY_MS
        center.store.state.value.settings.repos.filter { it.checkedAt < old && it.url != MediaCenter.PICKS_LIST }.forEach { center.refreshRepo(it.url) }
    }

    if (askingAge) {
        AlertDialog(
            onDismissRequest = { askingAge = false },
            title = { Text("Are you 18 or older?") },
            text = { Text("18+ titles then show in Comics and Watch. You can switch this off again at any time.") },
            confirmButton = { TextButton(onClick = { askingAge = false; center.setShowMature(true); onMessage("18+ is on") }) { Text("Yes, I am 18 or older") } },
            dismissButton = { TextButton(onClick = { askingAge = false }) { Text("No") } }
        )
    }

    when (val now = open) {
        null -> Unit
        is Sheet.Plugin -> MediaPluginSheet(manager, now.id, trials[now.id], onMessage, close)
        is Sheet.Pick -> picks.firstOrNull { it.id == now.id }?.let { pick ->
            val row = rowOf(pick)
            VellumSheet(title = pick.name, onDismiss = close) {
                SheetColumn {
                    HelpText("${pick.mediaKind?.label ?: pick.kind} from ${PluginLists.host(pick.url)}. ${pick.note}.")
                    HelpText(if (pick.opensSiteOnly) "It opens its own site inside the app." else if (pick.type == MediaSourceInfo.TYPE_YOUTUBE) "It plays in YouTube's own player, so it can't be downloaded." else "It opens right in the app, and its licence (${pick.licence}) lets you keep a copy.")
                    if (row == null) MainButton("Add", { use(pick); close() }, Modifier.fillMaxWidth())
                    else if (!row.on) MainButton("Turn on", { use(pick); close() }, Modifier.fillMaxWidth())
                    if (row != null && row.fromRepo != null && state.settings.repos.any { r -> r.url == MediaCenter.PICKS_LIST && r.sources.any { it.id == pick.id } }) {
                        SecondButton("Remove", { center.removePick(pick.id); close(); onMessage("${pick.name} was removed") }, Modifier.fillMaxWidth(), danger = true)
                    }
                }
            }
        }
        is Sheet.SourceList -> {
            val repo = state.settings.repos.firstOrNull { it.url == now.url }
            if (repo == null) LaunchedEffect(now) { close() }
            else VellumSheet(title = repo.name, onDismiss = close) {
                SourceListBody(
                    repo,
                    onRefresh = if (repo.url == MediaCenter.PICKS_LIST) null else suspend {
                        when (val r = center.refreshRepo(repo.url)) {
                            is MediaCenter.RepoAnswer.Added -> "Up to date, ${countOf(r.count, "source")}" to false
                            is MediaCenter.RepoAnswer.Failed -> r.reason to true
                        }
                    },
                    onRemove = { close(); center.removeRepo(repo.url); onMessage("${repo.name} was removed") }
                )
            }
        }
        Sheet.AddRepo -> if (manager != null) AddRepositorySheet(
            onOpen = { link ->
                try {
                    Result.success(manager.openLink(link).also { manager.keepList(it) }.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }
            },
            onOpened = { close(); onOpenPluginList(it) },
            onDismiss = close,
            madeFor = "Comics and Watch"
        )
        Sheet.AddSource -> VellumSheet(title = "Add a source", onDismiss = close) {
            AddByLinkBody(
                help = "Paste the link of a source list. That is one file that names sites and channels, and the app reads them by itself.",
                label = "Add",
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

    return {
        if (picks.isNotEmpty()) item(key = "recommended") {
            val clock = remember { System.currentTimeMillis() }
            val last = picks.maxOf { pickTests[it.id]?.at ?: 0L }
            Column {
                SectionTitle(
                    "Recommended",
                    actionLabel = when { pickRuns.isNotEmpty() -> null; last > 0L -> "Test again"; else -> "Test" },
                    onAction = { if (ResilientHttpClient.looksOnline() != false) center.picks.test(section) else onMessage("You are offline. Try again when you have a connection.") }
                )
                HelpText(
                    "Free and from the makers themselves, or free to share. What has something new and answers fast on your phone is on top." +
                        if (last > 0L) " Tested ${SourceStatus.ago(last, maxOf(clock, last))}." else "",
                    Modifier.padding(bottom = 12.dp)
                )
                GroupCard {
                    MediaPicks.inOrder(picks, pickTests, clock).forEachIndexed { i, pick ->
                        val test = pickTests[pick.id]
                        val row = rowOf(pick)
                        if (i > 0) RowDivider()
                        RecommendedRow(
                            name = pick.name, line = pick.note, reason = NovelPicks.reason(test, clock), reasonIsBad = test?.works == false, numbers = null,
                            testing = pick.id in pickRuns, state = if (row == null) PickState.ADD else if (row.on) PickState.IN_USE else PickState.OFF,
                            onOpen = { open = Sheet.Pick(pick.id) }, onAct = { use(pick) }
                        )
                    }
                }
            }
        }

        if (manager != null) item(key = "plugins") {
            Column {
                SectionTitle("Plugins")
                GroupCard {
                    if (plugins.size > FEW) {
                        ListRow(
                            title = "Your plugins",
                            subtitle = "${plugins.size} added, ${plugins.count { it.enabled }} on",
                            icon = Icons.Rounded.Extension,
                            onClick = onOpenMyPlugins
                        )
                        RowDivider()
                    } else plugins.forEach { p ->
                        InstalledRow(p, trials[p.id], onOpen = { open = Sheet.Plugin(p.id) }, onSwitch = { on -> scope.launch { manager.setEnabled(p.id, on) } })
                        RowDivider()
                    }
                    repos.forEach { repo ->
                        val here = remember(repo, section) { entriesFor(repo, section) }
                        val newer = remember(here, installed) { manager.updates(repo).count { it in here } }
                        ListRow(
                            title = repoTitle(repo.title),
                            subtitle = when {
                                newer > 0 -> countOf(newer, "new version")
                                repo.entries.isEmpty() -> "Tap to see its plugins"
                                else -> countOf(here.size, "plugin") + " to pick from"
                            },
                            icon = Icons.Rounded.FormatListBulleted,
                            onClick = { onOpenPluginList(repo.id) }
                        )
                        RowDivider()
                    }
                    ListRow(title = "Add another repo", subtitle = "By its link", icon = Icons.Rounded.Add, onClick = { open = Sheet.AddRepo })
                }
            }
        }

        if (builtIn.isNotEmpty()) item(key = "built-in") {
            Column {
                SectionTitle("Built in")
                GroupCard {
                    builtIn.forEachIndexed { i, row ->
                        if (i > 0) RowDivider()
                        SiteRow(row, mature) { center.setOn(row.info.id, it) }
                    }
                }
            }
        }

        item(key = "added") {
            Column {
                SectionTitle("Added by you")
                GroupCard {
                    added.forEach { row ->
                        SiteRow(row, mature) { center.setOn(row.info.id, it) }
                        RowDivider()
                    }
                    lists.forEach { list ->
                        ListRow(title = list.name, subtitle = "A list with " + countOf(list.sources.size, "source"), icon = Icons.Rounded.FormatListBulleted, onClick = { open = Sheet.SourceList(list.url) })
                        RowDivider()
                    }
                    ListRow(title = "Add a source", subtitle = "From a web address", icon = Icons.Rounded.Add, onClick = { open = Sheet.AddSource })
                }
            }
        }

        item(key = "more") {
            Column {
                SectionTitle("More")
                GroupCard {
                    SwitchRow(
                        title = "Show 18+ titles",
                        subtitle = if (mature) "18+ sources show in Comics and Watch" else "18+ sources stay hidden, and their history too",
                        checked = mature,
                        onCheckedChange = { on -> if (on) askingAge = true else { center.setShowMature(false); onMessage("18+ is off") } }
                    )
                    // Only worth a row for somebody who has a YouTube channel among the sources.
                    if (state.settings.youtubeKey.isNotBlank() || sites.any { it.info.type == MediaSourceInfo.TYPE_YOUTUBE }) {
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
    }
}

@Composable
private fun SiteRow(row: MediaSourceRow, mature: Boolean, onSwitch: (Boolean) -> Unit) {
    val locked = row.info.mature && !mature
    SwitchRow(
        title = if (row.info.mature) "${row.info.name} (18+)" else row.info.name,
        subtitle = if (locked) "Needs 18+, further down this page" else row.info.line(row.fromRepo),
        checked = row.on,
        enabled = !locked,
        onCheckedChange = onSwitch
    )
}

/** What a repo has for one tab. Everything when it has nothing of that kind, so that a repo never looks empty. */
internal fun entriesFor(repo: MediaPluginList, section: MediaSection?): List<MediaPluginEntry> =
    if (section == null) repo.entries else repo.entries.filter { it.mediaKind in section.kinds }.ifEmpty { repo.entries }

/** An added plugin in its sheet. Closes by itself when the plugin is gone. */
@Composable
internal fun MediaPluginSheet(manager: MediaPluginManager?, id: String, trial: MediaPluginTrial?, onMessage: (String) -> Unit, onClose: () -> Unit) {
    val plugins by (manager?.installed ?: flowOf(emptyList())).collectAsStateWithLifecycle(initialValue = emptyList())
    val plugin = plugins.firstOrNull { it.id == id }
    if (manager == null || plugin == null) return
    VellumSheet(title = plugin.name, onDismiss = onClose) {
        InstalledPluginBody(
            plugin, trial,
            onTest = { manager.tryInstalled(plugin) },
            onRemove = { manager.remove(plugin.id); onClose(); onMessage("${plugin.name} was removed") }
        )
    }
}

/** A GitHub project is called "owner/project", which is too long for a row. */
internal fun repoTitle(title: String): String = title.trimEnd('/').substringAfterLast('/').ifEmpty { title }

@Composable
internal fun InstalledRow(plugin: InstalledMediaPlugin, trial: MediaPluginTrial?, onOpen: () -> Unit, onSwitch: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClickLabel = "Details", onClick = onOpen)
            .defaultMinSize(minHeight = 76.dp).padding(start = 16.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ExtensionIconAvatar(label = letters(plugin.name), accentColor = colors.primary, iconGlyph = "", size = 44.dp)
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(plugin.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                when {
                    !plugin.enabled -> "Off"
                    trial?.works == true -> "Works, checked just now"
                    trial != null -> "Didn't work: " + PlainError.blameShort(trial.problem ?: PlainError.Kind.OTHER).replaceFirstChar { it.lowercase() }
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
        text = if (trial.works) "${countOf(trial.itemCount, "title")} on the first page, and the first $parts opens." else trialWords(trial),
        isError = !trial.works
    )
}

/** Whose fault it was, then what happened. Nothing is said twice. */
internal fun trialWords(trial: MediaPluginTrial): String {
    val kind = trial.problem ?: return trial.detail
    return if (PlainError.fault(kind) == PlainError.Fault.PLUGIN && trial.step != "download") PlainError.blame(kind) else "${PlainError.blame(kind)} ${trial.detail}"
}

@Composable
internal fun SourceListBody(repo: AddedMediaRepo, onRefresh: (suspend () -> Pair<String, Boolean>)?, onRemove: () -> Unit) {
    val scope = rememberCoroutineScope()
    var looking by remember { mutableStateOf(false) }
    var answer by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var askRemove by remember { mutableStateOf(false) }
    SheetColumn {
        HelpText(repo.sources.take(8).joinToString(", ") { it.name } + if (repo.sources.size > 8) " and ${repo.sources.size - 8} more." else ".")
        if (onRefresh != null) HelpText(repo.url)
        answer?.let { (text, bad) -> Notice(text = text, isError = bad) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (onRefresh != null) SecondButton(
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

/** Paste a link. [onAdd] gives back what went wrong, or null. */
@Composable
internal fun AddByLinkBody(help: String, label: String, onAdd: suspend (String) -> String?) {
    val scope = rememberCoroutineScope()
    var link by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    SheetColumn {
        HelpText(help)
        Field("Link", link, { link = it; problem = null }, KeyboardType.Uri, placeholder = "https://")
        problem?.let { Notice(text = it, isError = true) }
        MainButton(
            if (busy) "Looking at it" else label, enabled = !busy && link.isNotBlank(), modifier = Modifier.fillMaxWidth(),
            onClick = { busy = true; problem = null; scope.launch { try { problem = onAdd(link.trim()) } finally { busy = false } } }
        )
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

/** More plugins than this get a page of their own, as with novels. */
private const val FEW = 6
internal const val DAY_MS = MediaCenter.DAY_MS
