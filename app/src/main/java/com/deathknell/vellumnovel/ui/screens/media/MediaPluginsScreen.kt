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
import com.deathknell.vellumnovel.data.media.MediaSection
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
    PluginVersion.isUpdate(entry.version, mine.listedVersion, mine.version) -> PluginState.UPDATE
    else -> PluginState.ADDED
}

/** All plugins of one Comics and Watch repo. Works like the page for novel plugins. */
@Composable
fun MediaPluginListScreen(
    manager: MediaPluginManager,
    listId: String,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    section: MediaSection? = null
) {
    val lists by manager.lists.collectAsStateWithLifecycle()
    val mine by manager.installed.collectAsStateWithLifecycle()
    val adding by manager.adding.collectAsStateWithLifecycle()
    val trials by manager.trials.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var looking by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var askRemove by remember { mutableStateOf(false) }
    var askAll by remember { mutableStateOf(false) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }

    val whole = lists.firstOrNull { it.id == listId }
    if (whole == null) {
        BackPage("Plugin repo", onBack) { item { Notice(text = "This repo isn't in the app anymore.") } }
        return
    }
    val installed = remember(mine) { mine.associateBy { it.id } }
    val list = remember(whole, section) { whole.copy(entries = entriesFor(whole, section)) }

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
    LaunchedEffect(listId) { if (System.currentTimeMillis() - whole.loadedAt > DAY_MS) look(quiet = whole.entries.isNotEmpty()) }

    fun many(entries: List<MediaPluginEntry>, what: String) = manager.addMany(entries, whole) { done, failed ->
        scope.launch { onMessage(countOf(done, "plugin") + " $what" + if (failed.isEmpty()) "" else ". Not done: ${someOf(failed)}. Open one to see why.") }
    }

    MediaPluginListPage(
        list, installed, looking, problem, adding?.takeIf { it.listId == listId }, onBack,
        onRefresh = { scope.launch { look(quiet = false) } },
        // The app's own repos stay, and their plugins are picked one by one.
        onRemove = { askRemove = true }.takeIf { !MediaPluginManager.isBuiltInList(listId) },
        onOpen = { openId = it.id },
        onAddAll = { askAll = true }.takeIf { !MediaPluginManager.isBuiltInList(listId) },
        onUpdateAll = { many(manager.updates(list), "updated") },
        trials = trials
    )

    list.entries.firstOrNull { it.id == openId }?.let { entry ->
        VellumSheet(title = entry.name, onDismiss = { openId = null }) {
            MediaPluginBody(
                entry, pluginState(entry, list, installed[entry.id]), installed[entry.id],
                onAdd = { yes -> manager.install(entry, whole, yes) },
                onTry = { manager.tryOut(entry) },
                onDone = { openId = null; onMessage(it) },
                onRemove = { manager.remove(entry.id) },
                lastTrial = trials[entry.id]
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
    onRemove: (() -> Unit)?,
    onOpen: (MediaPluginEntry) -> Unit,
    onAddAll: (() -> Unit)?,
    onUpdateAll: () -> Unit,
    trials: Map<String, MediaPluginTrial> = emptyMap()
) {
    var words by rememberSaveable { mutableStateOf("") }
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    var language by rememberSaveable { mutableStateOf<String?>(null) }
    val languages = remember(list) { mediaLanguages(list.entries) }
    val kinds = remember(list) { MediaKind.entries.filter { k -> list.entries.any { it.mediaKind == k } }.map { it.group }.distinct() }
    val found = remember(list, installed, words, picked, language, trials) {
        val wanted = words.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        list.entries
            .filter { e -> (picked == null || e.mediaKind?.group == picked) && (language == null || e.lang == language || e.lang == "all") &&
                "${e.name} ${siteName(e)} ${languageName(e.lang)}".lowercase().let { t -> wanted.all { it in t } } }
            .sortedWith(
                compareBy(
                    // What was tried and didn't work goes to the end, so the rest is easier to look through.
                    { trials[it.id]?.works == false },
                    { when (pluginState(it, list, installed[it.id])) { PluginState.UPDATE -> 0; PluginState.NEW -> 2; else -> 1 } },
                    { it.name.lowercase() }
                )
            )
    }
    Column(modifier = Modifier.fillMaxSize().imePadding()) {
        BackHeader(repoTitle(list.title), onBack) {
            if (looking) CircularProgressIndicator(modifier = Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
            else IconButton(onClick = onRefresh) { Icon(Icons.Rounded.Refresh, contentDescription = "Look for new versions") }
            if (onRemove != null) IconButton(onClick = onRemove) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove this repo") }
        }
        if (list.entries.isEmpty()) {
            Column(modifier = Modifier.padding(horizontal = Dimens.Page), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                HelpText(if (looking) "Getting the list. This takes a moment the first time." else "The list isn't on your phone yet.")
                if (!looking) {
                    problem?.let { Notice(text = it, isError = true) }
                    MainButton("Get the list", onRefresh, Modifier.fillMaxWidth())
                }
            }
            return@Column
        }
        Column(modifier = Modifier.padding(horizontal = Dimens.Page), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val newer = list.entries.count { pluginState(it, list, installed[it.id]) == PluginState.UPDATE }
            val new = list.entries.count { it.id !in installed }
            if (adding != null) ProgressCard("Working on it", "${adding.done} of ${adding.total}", adding.done.toFloat() / adding.total.coerceAtLeast(1))
            else {
                if (newer > 1) MainButton("Update all $newer", onUpdateAll, Modifier.fillMaxWidth())
                if (new > 1 && onAddAll != null) SecondButton("Add all $new", onAddAll, Modifier.fillMaxWidth(), icon = Icons.Rounded.DoneAll)
            }
            if (list.entries.size > SEARCH_FROM) SearchField(words, { words = it })
            problem?.let { Notice(text = it, isError = true) }
        }
        Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (kinds.size > 1) PillRow {
                Pill("All", picked == null, { picked = null }, count = list.entries.size)
                kinds.forEach { k -> Pill(k, picked == k, { picked = if (picked == k) null else k }, count = list.entries.count { it.mediaKind?.group == k }) }
            }
            if (languages.size > 1) PillRow {
                Pill("Any language", language == null, { language = null })
                languages.forEach { l -> Pill(languageName(l), language == l, { language = if (language == l) null else l }) }
            }
        }
        if (found.isEmpty()) {
            HelpText("No plugin here fits that. Try a shorter word or another kind.", Modifier.padding(horizontal = Dimens.Page))
        } else {
            GroupCard(modifier = Modifier.weight(1f, fill = false).padding(horizontal = Dimens.Page)) {
                LazyColumn(contentPadding = PaddingValues(bottom = 4.dp)) {
                    items(found, key = { it.id }, contentType = { "plugin" }) { entry ->
                        EntryRow(entry, pluginState(entry, list, installed[entry.id]), trials[entry.id]) { onOpen(entry) }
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
private fun PillRow(pills: @Composable () -> Unit) = Row(
    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Dimens.Page),
    horizontalArrangement = Arrangement.spacedBy(8.dp)
) { pills() }

/** English first, then the ones with the most plugins. Plugins for every language show under each of them. */
internal fun mediaLanguages(entries: List<MediaPluginEntry>): List<String> =
    entries.filter { it.lang != "all" }.groupingBy { it.lang }.eachCount().entries
        .sortedWith(compareBy({ it.key != "en" }, { -it.value }, { it.key })).map { it.key }

/** Repos write a language as "en", "pt-br" or "chinese". */
internal fun languageName(lang: String): String = when {
    lang == "all" -> "All languages"
    lang.length in 2..3 || '-' in lang -> java.util.Locale.forLanguageTag(lang).getDisplayLanguage(java.util.Locale.ENGLISH).ifEmpty { lang }
    else -> lang
}.replaceFirstChar { it.uppercase() }

/** The site a plugin reads. Empty when the repo only gave the address of its icon or its code. */
internal fun siteName(entry: MediaPluginEntry): String =
    PluginLists.host(entry.site).takeUnless { host -> NO_SITE.any { host.endsWith(it) } }.orEmpty()

private val NO_SITE = listOf("githubusercontent.com", "icons8.com", "ibb.co", "shortpixel.ai", "imgur.com")

/** All added plugins of one tab, when they are too many for the sources page. */
@Composable
fun MyMediaPluginsScreen(manager: MediaPluginManager, section: MediaSection, onBack: () -> Unit, onMessage: (String) -> Unit) {
    val installed by manager.installed.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var words by rememberSaveable { mutableStateOf("") }
    var on by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    val trials by manager.trials.collectAsStateWithLifecycle()
    val mine = remember(installed, section) { installed.filter { it.mediaKind in section.kinds } }
    val shown = remember(mine, words, on) {
        mine.filter { (on == null || it.enabled == on) && "${it.name} ${PluginLists.host(it.site)}".contains(words.trim(), ignoreCase = true) }.sortedBy { it.name.lowercase() }
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        BackHeader("Your plugins", onBack)
        SearchField(words, { words = it }, Modifier.padding(horizontal = Dimens.Page))
        Column(Modifier.padding(vertical = 12.dp)) {
            PillRow {
                Pill("All", on == null, { on = null }, count = mine.size)
                Pill("On", on == true, { on = true }, count = mine.count { it.enabled })
                Pill("Off", on == false, { on = false }, count = mine.count { !it.enabled })
            }
        }
        LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 28.dp)) {
            if (shown.isEmpty()) item(key = "none") { HelpText("None here.", Modifier.padding(horizontal = Dimens.Page)) }
            items(shown, key = { it.id }, contentType = { "plugin" }) { p ->
                InstalledRow(p, trials[p.id], onOpen = { openId = p.id }, onSwitch = { scope.launch { manager.setEnabled(p.id, it) } })
                RowDivider()
            }
        }
    }
    openId?.let { id -> MediaPluginSheet(manager, id, trials[id], onMessage) { openId = null } }
}

@Composable
private fun SearchField(words: String, onWords: (String) -> Unit, modifier: Modifier = Modifier) = OutlinedTextField(
    value = words,
    onValueChange = onWords,
    placeholder = { Text("Name or site") },
    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
    trailingIcon = { if (words.isNotEmpty()) IconButton(onClick = { onWords("") }) { Icon(Icons.Rounded.Close, contentDescription = "Clear the search") } },
    singleLine = true,
    shape = RoundedCornerShape(14.dp),
    modifier = modifier.fillMaxWidth()
)

@Composable
private fun EntryRow(entry: MediaPluginEntry, state: PluginState, trial: MediaPluginTrial?, onOpen: () -> Unit) {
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
            val site = siteName(entry)
            if (site.isNotEmpty()) Text(site, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${entry.mediaKind?.group ?: entry.kind}, ${languageName(entry.lang)}", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            if (trial != null) TrialLine(trial)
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

/** How trying a plugin went, in a few words. */
@Composable
internal fun TrialLine(trial: MediaPluginTrial) = Text(
    if (trial.works) "Works" else "Didn't work: " + PlainError.blameShort(trial.problem ?: PlainError.Kind.OTHER).replaceFirstChar { it.lowercase() },
    style = MaterialTheme.typography.bodyMedium,
    color = if (trial.works) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
    maxLines = 2, overflow = TextOverflow.Ellipsis
)

/** One plugin: what it is, what it may do, trying it before or after adding, and adding, updating or removing it. */
@Composable
internal fun MediaPluginBody(
    entry: MediaPluginEntry,
    state: PluginState,
    mine: InstalledMediaPlugin?,
    onAdd: suspend (Set<PluginQuestion>) -> MediaInstallResult,
    onTry: suspend () -> MediaPluginTrial,
    onDone: (String) -> Unit,
    onRemove: suspend () -> Unit,
    lastTrial: MediaPluginTrial? = null
) {
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var ask by remember { mutableStateOf<MediaInstallResult.Ask?>(null) }
    var trial by remember { mutableStateOf(lastTrial) }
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
            if (siteName(entry).isNotEmpty()) Text(host, style = MaterialTheme.typography.titleMedium)
            HelpText(
                (entry.mediaKind?.group ?: entry.kind) +
                    if (state == PluginState.UPDATE) ". You have version ${mine?.listedVersion.orEmpty().ifEmpty { mine?.version.orEmpty() }}, and ${entry.version} is out." else ". Version ${mine?.version ?: entry.version}."
            )
        }
        Notice(
            title = "What it can do",
            text = (if (siteName(entry).isEmpty()) "It can open web pages." else "It can open web pages, and on $host also as you, if you are logged in there.") +
                " It can't see your library, your files, other plugins or your other logins.",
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
