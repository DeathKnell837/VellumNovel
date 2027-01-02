package com.deathknell.vellumnovel.ui.screens.more

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.plugins.PluginEntry
import com.deathknell.vellumnovel.data.plugins.PluginManager
import com.deathknell.vellumnovel.data.sources.NovelPick
import com.deathknell.vellumnovel.data.sources.NovelPicks
import com.deathknell.vellumnovel.data.sources.PickTest
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.ExtensionIconAvatar
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.components.VellumSheet
import kotlinx.coroutines.CancellationException

/** Whether a recommended source is already in use. */
internal enum class PickState { ADD, OFF, IN_USE }

/** One row of a Recommended group, the same for novels, comics and shows. */
@Composable
internal fun RecommendedRow(
    name: String,
    line: String,
    reason: String,
    reasonIsBad: Boolean,
    numbers: String?,
    testing: Boolean,
    state: PickState,
    onOpen: () -> Unit,
    onAct: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClickLabel = "Details", onClick = onOpen)
            .defaultMinSize(minHeight = 88.dp).padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ExtensionIconAvatar(label = name.split(' ').filter { it.isNotEmpty() && it[0].isLetterOrDigit() }.take(2).joinToString("") { it.take(1) }, accentColor = colors.primary, iconGlyph = "", size = 44.dp)
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (testing) Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Testing it now", style = MaterialTheme.typography.bodyMedium)
            } else Text(reason, style = MaterialTheme.typography.bodyMedium, color = if (reasonIsBad) colors.error else colors.primary)
            Text(line, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            if (numbers != null) Text(numbers, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
        Spacer(Modifier.width(4.dp))
        when (state) {
            PickState.ADD -> TextButton(onClick = onAct) { Text("Add") }
            PickState.OFF -> TextButton(onClick = onAct) { Text("Turn on") }
            PickState.IN_USE -> Text("In use", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp))
        }
    }
}

@Composable
internal fun RecommendedNovels(
    picks: List<NovelPick>,
    tests: Map<String, PickTest>,
    running: Set<String>,
    now: Long,
    stateOf: (NovelPick) -> PickState,
    onOpen: (NovelPick) -> Unit,
    onAct: (NovelPick) -> Unit,
    onTest: () -> Unit
) = Column {
    val last = tests.values.maxOfOrNull { it.at } ?: 0L
    SectionTitle(
        "Recommended",
        actionLabel = when { running.isNotEmpty() -> null; last > 0L -> "Test again"; else -> "Test" },
        onAction = onTest
    )
    HelpText(
        "Free sites where writers put up their own stories. The best one is on top: newest chapters, most stories and fastest on your phone." +
            if (last > 0L) " Tested ${SourceStatus.ago(last, maxOf(now, last))}." else "",
        Modifier.padding(bottom = 12.dp)
    )
    GroupCard {
        NovelPicks.inOrder(picks, tests, now).forEachIndexed { i, pick ->
            val test = tests[pick.id]
            if (i > 0) RowDivider()
            RecommendedRow(
                name = pick.name, line = pick.line, reason = NovelPicks.reason(test, now), reasonIsBad = test != null && !test.works && !test.wantsCheck,
                numbers = NovelPicks.numbers(pick), testing = pick.id in running, state = stateOf(pick),
                onOpen = { onOpen(pick) }, onAct = { onAct(pick) }
            )
        }
    }
}

/** A recommended plugin that isn't added yet, as its page in the repo shows it. */
@Composable
internal fun PickSheet(container: AppContainer, pick: NovelPick, onMessage: (String) -> Unit, onClose: () -> Unit) {
    var entry by remember(pick.id) { mutableStateOf<PluginEntry?>(null) }
    var problem by remember(pick.id) { mutableStateOf<String?>(null) }
    var tries by remember(pick.id) { mutableIntStateOf(0) }
    LaunchedEffect(pick.id, tries) {
        problem = null
        try {
            entry = container.novelPicks.entry(pick) ?: throw PlainException("The plugin list doesn't have ${pick.name} right now.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = PlainError.of(e)
        }
    }
    VellumSheet(title = pick.name, onDismiss = onClose) {
        val found = entry
        val plugins = container.plugins
        val list = plugins.lists.value.firstOrNull { it.id == PluginManager.OWN_LIST.id }
        if (found != null && list != null) PluginBody(
            entry = found, state = PluginState.NEW, mine = null,
            onAdd = { yes -> plugins.install(found, list, yes) },
            onTry = { p -> plugins.source(p.sourceId)?.let { container.sourceRegistry.check(it) } },
            onDone = { onClose(); onMessage(it) },
            onRemove = { plugins.remove(found.id) }
        )
        else Column(Modifier.fillMaxWidth().padding(start = Dimens.Page, end = Dimens.Page, bottom = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            problem?.let { Notice(text = it, isError = true, actionLabel = "Try again", onAction = { tries++ }) } ?: CircularProgressIndicator()
        }
    }
}
