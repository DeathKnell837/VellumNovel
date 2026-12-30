package com.deathknell.vellumnovel.ui.screens.more

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.plugins.PluginEntry
import com.deathknell.vellumnovel.data.plugins.PluginList
import com.deathknell.vellumnovel.data.plugins.PluginManager
import com.deathknell.vellumnovel.data.plugins.PluginTest
import com.deathknell.vellumnovel.data.plugins.TestRun
import com.deathknell.vellumnovel.ui.components.BackHeader
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.Pill
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.SectionTitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** What the page for adding many plugins shows. */
internal data class AddPluginsUi(
    val languages: List<Pair<String, Int>>,
    val language: String?,
    /** The ones of that language the reader doesn't have yet, by name. */
    val open: List<PluginEntry>,
    val tests: Map<String, PluginTest>,
    val run: TestRun? = null,
    val adding: PluginManager.Adding? = null,
    val ticked: Set<String> = emptySet(),
    /** Set after adding, when some could not be added. */
    val problem: String? = null
) {
    val untested: List<PluginEntry> = open.filter { it.id !in tests }
    fun with(vararg results: PluginTest.Result): List<PluginEntry> = open.filter { tests[it.id]?.result in results }

    companion object {
        private const val STAYS_TRUE_MS = 14 * 24 * 60 * 60_000L

        /** Sites change, so an old answer counts as none. */
        fun fresh(entries: List<PluginEntry>, found: Map<String, PluginTest>, now: Long): Map<String, PluginTest> = buildMap {
            for (e in entries) found[e.id]?.takeIf { it.version == e.version && now - it.at < STAYS_TRUE_MS }?.let { put(e.id, it) }
        }
    }
}

internal class AddPluginsActions(
    val onBack: () -> Unit = {},
    val onLanguage: (String) -> Unit = {},
    val onTest: (List<PluginEntry>) -> Unit = {},
    val onPause: () -> Unit = {},
    val onGoOn: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onTick: (Collection<String>, Boolean) -> Unit = { _, _ -> },
    val onAdd: () -> Unit = {}
)

/** Pick a language, let the app try its plugins, then choose which ones to add. */
@Composable
fun AddPluginsScreen(container: AppContainer, listId: String, onBack: () -> Unit, onMessage: (String) -> Unit) {
    val plugins = container.plugins
    val tests = container.pluginTests
    val lists by plugins.lists.collectAsStateWithLifecycle()
    val mine by plugins.installed.collectAsStateWithLifecycle()
    val found by tests.found.collectAsStateWithLifecycle()
    val run by tests.run.collectAsStateWithLifecycle()
    val adding by plugins.adding.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    // Only what the reader changed. Everything that works starts with a tick.
    var added by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var left by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var problem by rememberSaveable { mutableStateOf<String?>(null) }
    val list: PluginList = lists.firstOrNull { it.id == listId } ?: return BackHeader("Add many", onBack)

    val fresh = remember(list, mine) {
        val have = mine.mapTo(HashSet()) { it.id }
        list.entries.filter { it.id !in have }.distinctBy { it.id }.sortedBy { it.name.lowercase() }
    }
    val languages = remember(fresh) {
        fresh.groupingBy(PluginLists::language).eachCount().entries.sortedWith(compareBy({ it.key != ENGLISH }, { -it.value }, { it.key })).map { it.key to it.value }
    }
    val language = picked?.takeIf { p -> languages.any { it.first == p } } ?: languages.firstOrNull()?.first
    val ui = remember(fresh, language, languages, found, run, adding, added, left, problem) {
        val open = fresh.filter { PluginLists.language(it) == language }
        val known = AddPluginsUi.fresh(open, found[listId].orEmpty(), System.currentTimeMillis())
        AddPluginsUi(
            languages, language, open, known, run?.takeIf { it.listId == listId }, adding,
            ticked = known.values.filter { (it.works && it.id !in left) || it.id in added }.mapTo(HashSet()) { it.id },
            problem = problem
        )
    }
    val actions = AddPluginsActions(
        onBack = onBack,
        onLanguage = { picked = it; problem = null },
        onTest = { some ->
            problem = null
            tests.forget(listId, some.mapTo(HashSet()) { it.id })
            tests.start(listId, some)
        },
        onPause = tests::pause,
        onGoOn = tests::goOn,
        onStop = tests::stop,
        onTick = { ids, on ->
            if (on) { added = added + ids; left = left - ids.toSet() } else { added = added - ids.toSet(); left = left + ids }
        },
        onAdd = {
            val chosen = ui.open.filter { it.id in ui.ticked }
            problem = null
            // The app's own scope: leaving the page doesn't leave half of them out.
            val job = container.appScope.launch {
                val failed = ArrayList<Pair<PluginEntry, Exception>>()
                val count = plugins.installAll(chosen, list) { entry, e -> if (e != null) synchronized(failed) { failed += entry to e } }
                plugins.installed.value.filter { p -> chosen.any { it.id == p.id } }
                    .forEach { p -> ui.tests[p.id]?.let { container.sourceRegistry.keepTest(p.sourceId, p.name, it) } }
                scope.launch {
                    onMessage(countOf(count, "plugin") + if (count == 1) " was added" else " were added")
                    problem = failed.takeIf { it.isNotEmpty() }?.let { f ->
                        "${f.size} could not be added: ${f.take(3).joinToString(", ") { it.first.name }}${if (f.size > 3) " and more" else ""}. ${PlainError.of(f.first().second)}"
                    }
                }
            }
            scope.launch {
                try {
                    job.join()
                } catch (e: CancellationException) {
                    throw e
                }
            }
        }
    )
    LaunchedEffect(listId) { if (list.entries.isEmpty()) onBack() }
    AddPluginsPage(ui, actions)
}

private const val ENGLISH = "English"

@Composable
internal fun AddPluginsPage(ui: AddPluginsUi, actions: AddPluginsActions) {
    val busy = ui.run != null || ui.adding != null
    Column(Modifier.fillMaxSize()) {
        BackHeader("Add many", actions.onBack)
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp)
        ) {
            item(key = "top") {
                Column(Modifier.padding(horizontal = Dimens.Page), verticalArrangement = Arrangement.spacedBy(Dimens.Gap)) {
                    HelpText("The app tries each one down to a chapter, then you choose. Nothing is added before that.")
                    ui.problem?.let { Notice(text = it, isError = true) }
                }
            }
            if (!busy && ui.languages.isNotEmpty()) item(key = "languages") {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Dimens.Page, vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ui.languages.forEach { (name, count) -> Pill(name, name == ui.language, { actions.onLanguage(name) }, count = count) }
                }
            }
            item(key = "state") {
                Column(Modifier.padding(horizontal = Dimens.Page).padding(top = if (busy) 16.dp else 0.dp)) { State(ui, actions) }
            }
            val works = ui.with(PluginTest.Result.WORKS, PluginTest.Result.SLOW)
            val once = ui.with(PluginTest.Result.WANTS_CHECK)
            val fails = ui.with(PluginTest.Result.FAILS)
            group("works", "Works", works, ui, actions, canTick = !busy, all = true)
            group("once", "Open it once", once, ui, actions, canTick = !busy, note = "These sites want to check you're human. Add one, then open it from the Sources page and pass its check.")
            group("fails", "Doesn't work now", fails, ui, actions, canTick = !busy)
            if (!busy && fails.isNotEmpty()) item(key = "again") {
                SecondButton("Test these ${fails.size} again", { actions.onTest(fails) }, Modifier.fillMaxWidth().padding(horizontal = Dimens.Page, vertical = 16.dp))
            }
        }
        if (!busy && ui.tests.isNotEmpty()) BottomPanel {
            HelpText("Other people made these. Only add sites that share novels with their writers' okay.", Modifier.padding(bottom = 10.dp))
            MainButton(
                text = if (ui.ticked.isEmpty()) "Tick the ones you want" else "Add ${countOf(ui.ticked.size, "plugin")}",
                enabled = ui.ticked.isNotEmpty(), onClick = actions.onAdd, modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}

@Composable
private fun State(ui: AddPluginsUi, actions: AddPluginsActions) {
    val run = ui.run
    val adding = ui.adding
    when {
        adding != null -> ProgressCard("Adding them", "${adding.done} of ${adding.total}", adding.done.toFloat() / adding.total.coerceAtLeast(1))
        run != null -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val title = when (run.phase) {
                TestRun.Phase.RUNNING -> "Testing ${run.done} of ${run.total}"
                TestRun.Phase.PAUSED -> "Paused at ${run.done} of ${run.total}"
                TestRun.Phase.OFFLINE -> "Waiting for the internet"
                TestRun.Phase.NO_ANSWER -> "No site answers"
            }
            val text = when (run.phase) {
                TestRun.Phase.RUNNING -> run.now.joinToString(", ").ifEmpty { "Starting" } + "\nKeep the app open. You can read meanwhile."
                TestRun.Phase.PAUSED -> "What was found so far is kept."
                TestRun.Phase.OFFLINE -> "It goes on by itself when you are online again."
                TestRun.Phase.NO_ANSWER -> "Many sites in a row stayed silent, so it is probably your connection. Look at it, then go on."
            }
            ProgressCard(title, text, run.done.coerceAtLeast(0).toFloat() / run.total.coerceAtLeast(1))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (run.phase == TestRun.Phase.RUNNING || run.phase == TestRun.Phase.OFFLINE) SecondButton("Pause", actions.onPause, Modifier.weight(1f))
                else MainButton("Go on", actions.onGoOn, Modifier.weight(1f))
                SecondButton("Stop", actions.onStop, Modifier.weight(1f))
            }
        }
        ui.open.isEmpty() -> HelpText("You have every plugin of this list.")
        ui.untested.isNotEmpty() -> {
            val n = ui.untested.size
            MainButton(
                if (ui.tests.isEmpty()) "Test ${countOf(n, "plugin")}" else "Test the other $n",
                { actions.onTest(ui.untested) }, Modifier.fillMaxWidth()
            )
        }
    }
}

private fun LazyListScope.group(
    key: String, title: String, entries: List<PluginEntry>, ui: AddPluginsUi, actions: AddPluginsActions,
    canTick: Boolean, all: Boolean = false, note: String? = null
) {
    if (entries.isEmpty()) return
    item(key = "$key-title") {
        Column(Modifier.padding(horizontal = Dimens.Page).padding(top = 20.dp, bottom = 8.dp)) {
            val ids = entries.map { it.id }
            val every = ui.ticked.containsAll(ids)
            SectionTitle(
                "$title (${entries.size})", actionLabel = (if (every) "Untick all" else "Tick all").takeIf { all && canTick },
                onAction = { actions.onTick(ids, !every) }
            )
            note?.let { HelpText(it) }
        }
    }
    itemsIndexed(entries, key = { _, e -> e.id }, contentType = { _, _ -> "test" }) { i, entry ->
        val r = 20.dp
        val shape = RoundedCornerShape(if (i == 0) r else 0.dp, if (i == 0) r else 0.dp, if (i == entries.lastIndex) r else 0.dp, if (i == entries.lastIndex) r else 0.dp)
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = shape, modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.Page)) {
            Column {
                if (i > 0) RowDivider()
                TestRow(entry, ui.tests[entry.id], entry.id in ui.ticked, canTick) { actions.onTick(listOf(entry.id), it) }
            }
        }
    }
}

@Composable
private fun TestRow(entry: PluginEntry, test: PluginTest?, ticked: Boolean, canTick: Boolean, onTick: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .then(if (canTick) Modifier.toggleable(value = ticked, role = Role.Checkbox, onValueChange = onTick) else Modifier)
            .defaultMinSize(minHeight = 72.dp).padding(start = 18.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(entry.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                PluginLists.host(entry.site) + if (test?.result == PluginTest.Result.SLOW) ", slow" else "",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            if (test?.result == PluginTest.Result.FAILS && test.words.isNotEmpty()) {
                Text(test.words, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            }
        }
        if (canTick) Checkbox(checked = ticked, onCheckedChange = null, modifier = Modifier.padding(start = 12.dp))
    }
}
