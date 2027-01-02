package com.deathknell.vellumnovel.ui.screens.more

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.extensions.AddedSource
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.plugins.InstallResult
import com.deathknell.vellumnovel.data.plugins.InstalledPlugin
import com.deathknell.vellumnovel.data.plugins.PluginEntry
import com.deathknell.vellumnovel.data.plugins.PluginList
import com.deathknell.vellumnovel.data.plugins.PluginManager
import com.deathknell.vellumnovel.data.plugins.PluginPictures
import com.deathknell.vellumnovel.data.plugins.PluginQuestion
import com.deathknell.vellumnovel.data.plugins.PluginTest
import com.deathknell.vellumnovel.data.plugins.PluginVersion
import com.deathknell.vellumnovel.data.sources.SourceTrial
import com.deathknell.vellumnovel.ui.components.BackHeader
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Where a plugin of a list stands on this phone. */
internal enum class PluginState { NEW, ADDED, UPDATE, FROM_ELSEWHERE }

internal object PluginLists {
    fun state(entry: PluginEntry, list: PluginList, mine: InstalledPlugin?): PluginState = when {
        mine == null -> PluginState.NEW
        mine.listId != list.id -> PluginState.FROM_ELSEWHERE
        PluginVersion.isUpdate(entry.version, mine.listedVersion, mine.version) -> PluginState.UPDATE
        else -> PluginState.ADDED
    }

    /** A GitHub project is called "owner/project", which is too long for the top of a page. */
    fun title(list: PluginList): String = if (list.id == PluginManager.OWN_LIST.id) "LNReader plugins" else list.title.trimEnd('/').substringAfterLast('/').ifEmpty { list.title }

    fun host(site: String): String = site.trim().toHttpUrlOrNull()?.host?.removePrefix("www.") ?: site

    /** Lists write some languages with invisible direction marks. */
    fun language(entry: PluginEntry): String = entry.lang.filterNot { it.category == CharCategory.FORMAT }.trim().ifEmpty { "Other" }

    /** Every word has to be somewhere in the name, the site or the language. New versions come first. */
    fun find(list: PluginList, installed: Map<String, InstalledPlugin>, words: String, language: String?, failed: Set<String> = emptySet()): List<PluginEntry> {
        val wanted = words.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return list.entries
            .filter { e ->
                (language == null || language(e) == language) &&
                    "${e.name} ${host(e.site)} ${language(e)}".lowercase().let { text -> wanted.all { it in text } }
            }
            .sortedWith(compareBy({ it.id in failed }, { order(state(it, list, installed[it.id])) }, { it.name.lowercase() }))
    }

    private fun order(state: PluginState) = when (state) {
        PluginState.UPDATE -> 0
        PluginState.ADDED, PluginState.FROM_ELSEWHERE -> 1
        PluginState.NEW -> 2
    }

    /** The most common ones first. */
    fun languages(list: PluginList): List<String> =
        list.entries.groupingBy(::language).eachCount().entries.sortedWith(compareBy({ -it.value }, { it.key })).map { it.key }
}

@Composable
internal fun AddRepositorySheet(onOpen: suspend (String) -> Result<String>, onOpened: (String) -> Unit, onDismiss: () -> Unit, madeFor: String = "LNReader") =
    VellumSheet(title = "Add another repo", onDismiss = onDismiss) { AddRepositoryBody(onOpen, onOpened, madeFor) }

/** [onOpen] keeps the list behind a link and gives back its id. */
@Composable
internal fun AddRepositoryBody(onOpen: suspend (String) -> Result<String>, onOpened: (String) -> Unit, madeFor: String = "LNReader") {
    val scope = rememberCoroutineScope()
    var link by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding()
            .padding(start = Dimens.Page, end = Dimens.Page, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        HelpText("Each plugin of a repo reads one site. Paste the link of a repo made for $madeFor: its GitHub page, its list file, or a single plugin.")
        OutlinedTextField(
            value = link,
            onValueChange = { link = it; problem = null },
            label = { Text("Link") },
            placeholder = { Text("https://") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth()
        )
        problem?.let { Notice(text = it, isError = true) }
        MainButton(
            text = if (busy) "Looking at it" else "Show its plugins",
            enabled = !busy && link.isNotBlank(),
            onClick = {
                busy = true
                problem = null
                scope.launch {
                    onOpen(link.trim()).onSuccess(onOpened).onFailure { problem = PlainError.of(it) }
                    busy = false
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        HelpText("Nothing is added until you pick a plugin.")
    }
}

/** All plugins of one repository. */
@Composable
fun PluginListScreen(container: AppContainer, listId: String, onBack: () -> Unit, onMessage: (String) -> Unit, onAddMany: (String) -> Unit = {}) {
    val plugins = container.plugins
    val lists by plugins.lists.collectAsStateWithLifecycle()
    val mine by plugins.installed.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var looking by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var askRemove by remember { mutableStateOf(false) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    val list = lists.firstOrNull { it.id == listId } ?: return BackHeader("Plugins", onBack)
    val installed = remember(mine) { mine.associateBy { it.id } }

    suspend fun look(quiet: Boolean) {
        looking = true
        try {
            plugins.refreshList(listId)
            problem = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!quiet) problem = PlainError.of(e)
        } finally {
            looking = false
        }
    }
    LaunchedEffect(listId) { if (System.currentTimeMillis() - list.loadedAt > DAY_MS) look(quiet = list.entries.isNotEmpty()) }

    val adding by plugins.adding.collectAsStateWithLifecycle()
    val tested by container.pluginTests.found.collectAsStateWithLifecycle()
    PluginListPage(
        list, installed, looking, problem, onBack, { scope.launch { look(quiet = false) } },
        // The app's own list stays.
        onRemove = { askRemove = true }.takeIf { listId != PluginManager.OWN_LIST.id },
        onOpen = { openId = it.id },
        onAddMany = { onAddMany(listId) },
        adding = adding?.takeIf { it.listId == listId },
        tests = tested[listId].orEmpty(),
        onUpdateAll = {
            container.appScope.launch {
                val failed = java.util.concurrent.atomic.AtomicInteger()
                val done = plugins.installAll(plugins.updates(list), list) { _, e -> if (e != null) failed.incrementAndGet() }
                scope.launch {
                    onMessage(countOf(done, "plugin") + " updated" + if (failed.get() > 0) ". ${failed.get()} could not be, open them to see why." else "")
                }
            }
        }
    )

    list.entries.firstOrNull { it.id == openId }?.let { entry ->
        VellumSheet(title = entry.name, onDismiss = { openId = null }) {
            PluginBody(
                entry = entry,
                state = PluginLists.state(entry, list, installed[entry.id]),
                mine = installed[entry.id],
                onAdd = { yes -> plugins.install(entry, list, yes) },
                onTry = { plugin -> plugins.source(plugin.sourceId)?.let { container.sourceRegistry.check(it) } },
                onDone = { openId = null; onMessage(it) },
                onRemove = { plugins.remove(entry.id) }
            )
        }
    }
    if (askRemove) {
        ConfirmDialog(
            title = "Remove this repo?",
            text = "Only the repo goes away. Plugins you added from it, and your novels, stay. Those plugins get no new versions until you add the repo again.",
            confirmLabel = "Remove",
            danger = true,
            onConfirm = {
                askRemove = false
                scope.launch {
                    plugins.removeList(listId)
                    onMessage("${PluginLists.title(list)} was removed")
                    onBack()
                }
            },
            onDismiss = { askRemove = false }
        )
    }
}

@Composable
internal fun PluginListPage(
    list: PluginList,
    installed: Map<String, InstalledPlugin>,
    looking: Boolean,
    problem: String?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onRemove: (() -> Unit)?,
    onOpen: (PluginEntry) -> Unit,
    onAddMany: () -> Unit = {},
    adding: PluginManager.Adding? = null,
    tests: Map<String, PluginTest> = emptyMap(),
    onUpdateAll: () -> Unit = {}
) {
    var words by rememberSaveable { mutableStateOf("") }
    var language by rememberSaveable { mutableStateOf<String?>(null) }
    val languages = remember(list) { PluginLists.languages(list) }
    // A test counts for the version it was made with.
    val known = remember(list, tests) { list.entries.mapNotNull { e -> tests[e.id]?.takeIf { it.version == e.version }?.let { e.id to it } }.toMap() }
    val found = remember(list, installed, words, language, known) {
        val failed = known.values.filter { it.result == PluginTest.Result.FAILS }.mapTo(HashSet()) { it.id }
        PluginLists.find(list, installed, words, language?.takeIf { it in languages }, failed)
    }
    val scroll = rememberLazyListState()
    LaunchedEffect(words, language) { scroll.scrollToItem(0) }
    Column(modifier = Modifier.fillMaxSize().imePadding()) {
        BackHeader(PluginLists.title(list), onBack) {
            if (looking) {
                CircularProgressIndicator(modifier = Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
            } else {
                IconButton(onClick = onRefresh) { Icon(Icons.Rounded.Refresh, contentDescription = "Look for new versions") }
            }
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
            val newer = list.entries.count { PluginLists.state(it, list, installed[it.id]) == PluginState.UPDATE }
            when {
                adding != null -> ProgressCard("Working on it", "${adding.done} of ${adding.total}", adding.done.toFloat() / adding.total.coerceAtLeast(1))
                newer > 1 -> MainButton("Update all $newer", onUpdateAll, Modifier.fillMaxWidth())
            }
            SecondButton("Add many at once", onAddMany, Modifier.fillMaxWidth(), icon = Icons.Rounded.DoneAll)
            OutlinedTextField(
                value = words,
                onValueChange = { words = it },
                placeholder = { Text("Name or site") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (words.isNotEmpty()) IconButton(onClick = { words = "" }) { Icon(Icons.Rounded.Close, contentDescription = "Clear the search") }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
            problem?.let { Notice(text = it, isError = true) }
        }
        if (languages.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Dimens.Page, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Pill("All", language == null, { language = null }, count = list.entries.size)
                languages.forEach { l -> Pill(l, language == l, { language = if (language == l) null else l }) }
            }
        } else {
            Spacer(Modifier.size(12.dp))
        }
        if (found.isEmpty()) {
            HelpText("No plugin here fits that. Try a shorter word or another language.", Modifier.padding(horizontal = Dimens.Page))
        } else {
            GroupCard(modifier = Modifier.weight(1f, fill = false).padding(horizontal = Dimens.Page)) {
                LazyColumn(state = scroll, contentPadding = PaddingValues(bottom = 4.dp)) {
                    items(found, key = { it.id }, contentType = { "plugin" }) { entry ->
                        PluginRow(entry, PluginLists.state(entry, list, installed[entry.id]), known[entry.id]) { onOpen(entry) }
                        RowDivider()
                    }
                }
            }
        }
        Spacer(Modifier.navigationBarsPadding().height(12.dp))
    }
}

@Composable
private fun PluginRow(entry: PluginEntry, state: PluginState, test: PluginTest?, onOpen: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClickLabel = "Details", onClick = onOpen)
            .defaultMinSize(minHeight = 72.dp).padding(start = 18.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ExtensionIconAvatar(
            label = entry.name.filter { it.isLetterOrDigit() }.take(2).ifEmpty { "?" },
            accentColor = MaterialTheme.colorScheme.primary,
            iconUrl = PluginPictures.marked(entry.iconUrl, entry.id),
            iconGlyph = "",
            size = 40.dp
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(entry.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                PluginLists.host(entry.site),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(PluginLists.language(entry), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (test != null) Text(
                when (test.result) {
                    PluginTest.Result.WORKS -> "Works"
                    PluginTest.Result.SLOW -> "Works, but slow"
                    PluginTest.Result.WANTS_CHECK -> "Wants to check you're human"
                    PluginTest.Result.FAILS -> "Didn't work in the test"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (test.works) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
            )
        }
        Spacer(Modifier.width(8.dp))
        when (state) {
            PluginState.NEW -> TextButton(onClick = onOpen) { Text("Add") }
            PluginState.UPDATE -> TextButton(onClick = onOpen) { Text("Update") }
            PluginState.ADDED, PluginState.FROM_ELSEWHERE -> Text(
                "Added", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
        }
    }
}

/** One plugin: what it is, what it may do, and adding, updating or removing it. After adding, it is tried down to a chapter. */
@Composable
internal fun PluginBody(
    entry: PluginEntry,
    state: PluginState,
    mine: InstalledPlugin?,
    onAdd: suspend (Set<PluginQuestion>) -> InstallResult,
    onTry: suspend (InstalledPlugin) -> SourceTrial?,
    onDone: (String) -> Unit,
    onRemove: suspend () -> Unit
) {
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var ask by remember { mutableStateOf<InstallResult.Ask?>(null) }
    var trial by remember { mutableStateOf<SourceTrial?>(null) }
    var askRemove by remember { mutableStateOf(false) }
    val host = PluginLists.host(entry.site)

    fun add(yes: Set<PluginQuestion>) {
        step = "Adding it"
        problem = null
        scope.launch {
            try {
                when (val result = onAdd(yes)) {
                    is InstallResult.Ask -> ask = result
                    is InstallResult.Done -> {
                        step = "Trying a novel and a chapter"
                        val found = onTry(result.plugin)
                        if (found == null || found.works) onDone(if (found == null) "${entry.name} was added" else "${entry.name} was added and works") else trial = found
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = PlainError.of(e)
            } finally {
                step = null
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = Dimens.Page, end = Dimens.Page, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(host, style = MaterialTheme.typography.titleMedium)
            HelpText(
                PluginLists.language(entry) + if (state == PluginState.UPDATE) ". You have version ${mine?.listedVersion.orEmpty().ifEmpty { mine?.version.orEmpty() }}, and ${entry.version} is out." else ". Version ${mine?.version ?: entry.version}."
            )
        }
        val shown = trial
        if (shown != null) {
            val check = PlainError.siteCheck(shown.error) != null
            if (check) {
                Notice(title = "Added, but the site wants to check you're human", text = "Open $host once from the Sources page and pass its check. The plugin can read it after that.")
            } else {
                TrialResult(AddedSource.Doubtful(entry.name, shown))
                if (!shown.trackingOnly) HelpText(PlainError.blame(shown.error?.let(PlainError::kind) ?: PlainError.Kind.SITE_CHANGED))
            }
            SecondButton("Keep it", { onDone("${entry.name} was added") }, Modifier.fillMaxWidth())
        } else {
            Notice(
                title = "What it can do",
                text = "It can open web pages, and on $host also as you, if you are logged in there. It can't see your library, your files, other plugins or your other logins.",
                icon = Icons.Rounded.Lock
            )
            problem?.let { Notice(text = it, isError = true) }
            // It counts as added while the app still tries it, and the reader has to see that.
            if (state != PluginState.ADDED || step != null) {
                HelpText("Other people made this plugin, and nobody checked it for this app. Only add sites that share novels with their writers' okay.")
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
        }
        if (mine != null && step == null) SecondButton("Remove", { askRemove = true }, Modifier.fillMaxWidth(), danger = true)
    }

    ask?.let { a ->
        val text = listOfNotNull(
            "It is now for $host. The one you have is for ${PluginLists.host(a.installed.site)}.".takeIf { PluginQuestion.OTHER_SITE in a.questions },
            "The one you have came from another list. This one takes its place and starts without what the old one had stored.".takeIf { PluginQuestion.OTHER_LIST in a.questions }
        ).joinToString(" ")
        ConfirmDialog(
            title = "Replace ${a.installed.name}?", text = text, confirmLabel = "Replace",
            onConfirm = { ask = null; add(a.questions) }, onDismiss = { ask = null }
        )
    }
    if (askRemove) {
        ConfirmDialog(
            title = "Remove ${entry.name}?", text = REMOVE_PLUGIN, confirmLabel = "Remove", danger = true,
            onConfirm = {
                askRemove = false
                scope.launch {
                    onRemove()
                    onDone("${entry.name} was removed")
                }
            },
            onDismiss = { askRemove = false }
        )
    }
}

private const val REMOVE_PLUGIN = "The plugin and what it stored go away. Novels you saved from it stay with all their saved chapters, but they get no new ones."
private const val DAY_MS = 24 * 60 * 60_000L
