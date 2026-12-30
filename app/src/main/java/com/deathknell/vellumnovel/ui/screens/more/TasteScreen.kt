package com.deathknell.vellumnovel.ui.screens.more

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.LeadWish
import com.deathknell.vellumnovel.data.local.TastePrefs
import com.deathknell.vellumnovel.data.taste.TagWords
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.ConfirmDialog
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.Pill
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.components.Segments
import com.deathknell.vellumnovel.ui.components.SwitchRow
import com.deathknell.vellumnovel.ui.components.VellumSheet
import com.deathknell.vellumnovel.ui.screens.discover.TagPicker
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private val lengths = listOf(0, 50, 100, 300, 500, 1000)

/** Shown before the reader has any tags of their own: broad ones, so most people find two or three. */
private val firstTags = TagWords.suggestions.take(8)

private enum class TagList { LIKED, NEVER }

/** What Discover looks for. Every change counts at once, so there is nothing to save. */
@Composable
fun TasteScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    onOpenAlreadyRead: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val store = container.preferencesStore
    val prefs by store.preferencesFlow.collectAsStateWithLifecycle<AppPreferences?>(initialValue = null)
    val readCount by remember { container.readTitles.items.map { it.size } }.collectAsStateWithLifecycle(initialValue = 0)
    var picking by rememberSaveable { mutableStateOf<TagList?>(null) }
    var startOver by rememberSaveable { mutableStateOf(false) }
    // The short welcome stays while the first choices are made, and is gone the next time.
    var isNew by rememberSaveable { mutableStateOf<Boolean?>(null) }

    val p = prefs
    if (p != null && isNew == null) isNew = p.taste == TastePrefs()
    fun change(f: (TastePrefs) -> TastePrefs) { scope.launch { store.updateTaste(f) } }
    fun toggle(list: TagList, tag: String) = change { t ->
        if (list == TagList.LIKED) t.copy(likedTags = t.likedTags.toggled(tag), avoidedTags = t.avoidedTags - tag)
        else t.copy(avoidedTags = t.avoidedTags.toggled(tag), likedTags = t.likedTags - tag)
    }

    // A tag that was tapped off stays in its place, so a slip is easy to put right.
    var seenLiked by remember { mutableStateOf(emptyList<String>()) }
    var seenNever by remember { mutableStateOf(emptyList<String>()) }
    if (p != null) {
        val offered = if (isNew == true) firstTags else emptyList()
        LaunchedEffect(p.taste) {
            seenLiked = (seenLiked.ifEmpty { offered } + p.taste.likedTags).distinct()
            seenNever = (seenNever + p.taste.avoidedTags).distinct()
        }
    }

    BackPage(title = "My taste", onBack = onBack) {
        if (p == null) return@BackPage
        val taste = p.taste
        item(key = "intro") {
            HelpText(
                if (isNew == true) "Tap what fits you and skip the rest. Each choice counts at once, for every list in Discover. A search follows only Never show."
                else "Counts for every list in Discover. A search follows only Never show."
            )
        }

        part("liked", "Tags you like") {
            Tags(seenLiked, taste.likedTags, { toggle(TagList.LIKED, it) }) { picking = TagList.LIKED }
        }
        part("never", "Never show") {
            HelpText("In searches too. Many sites show no tags in their lists, so a novel can still turn up until you open its page once.", Modifier.padding(bottom = 10.dp))
            Tags(seenNever, taste.avoidedTags, { toggle(TagList.NEVER, it) }) { picking = TagList.NEVER }
        }
        part("lead", "Main character") {
            Segments(listOf("Any", "Male", "Female"), taste.lead.ordinal, { i -> change { it.copy(lead = LeadWish.entries[i]) } })
        }
        part("length", "At least this many chapters") {
            Flow { lengths.forEach { n -> Pill(if (n == 0) "Any" else "%,d".format(java.util.Locale.ENGLISH, n), selected = taste.minChapters == n, onClick = { change { it.copy(minChapters = n) } }) } }
        }

        part("rules", "Show only") {
            GroupCard {
                SwitchRow("Finished novels", taste.completedOnly, { on -> change { it.copy(completedOnly = on) } })
            }
        }
        part("out", "Leave out") {
            GroupCard {
                SwitchRow("Novels I already read", taste.hideAlreadyRead, { on -> change { it.copy(hideAlreadyRead = on) } })
                RowDivider()
                ListRow(
                    "Already-read list",
                    subtitle = when (readCount) { 0 -> "Empty. Paste a list or add titles"; 1 -> "1 title"; else -> "$readCount titles" },
                    onClick = onOpenAlreadyRead
                )
                RowDivider()
                SwitchRow("Novels in my library", taste.hideInLibrary, { on -> change { it.copy(hideInLibrary = on) } })
                RowDivider()
                SwitchRow("Machine translations", taste.hideMachineTranslated, { on -> change { it.copy(hideMachineTranslated = on) } })
                RowDivider()
                SwitchRow(
                    "NSFW novels", p.content.hideNsfwInDiscover,
                    { on -> scope.launch { store.updateContent { it.copy(hideNsfwInDiscover = on) } } },
                    subtitle = "In searches too"
                )
            }
        }
        part("open", "When a site doesn't say") {
            GroupCard {
                SwitchRow(
                    "Show the novel anyway", taste.showNotStated, { on -> change { it.copy(showNotStated = on) } },
                    subtitle = "Sites often don't say who the lead is, how a novel was translated or how long it is. Shown ones say \"Not stated\"."
                )
            }
        }

        item(key = "done") {
            Column(modifier = Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MainButton("Done", onBack, Modifier.fillMaxWidth())
                if (taste != TastePrefs()) SecondButton("Start over", { startOver = true }, Modifier.fillMaxWidth())
            }
        }
    }

    val taste = p?.taste ?: return
    picking?.let { list ->
        val mine = if (list == TagList.LIKED) taste.likedTags else taste.avoidedTags
        VellumSheet(if (list == TagList.LIKED) "Tags you like" else "Never show", onDismiss = { picking = null }) {
            TagPicker(first = remember(list) { mine }, selected = mine.toSet(), onPick = { toggle(list, it) })
        }
    }
    if (startOver) ConfirmDialog(
        title = "Start over?",
        text = "Your tags and choices on this page go back to how they were on the first day. Your already-read list stays.",
        confirmLabel = "Start over",
        onConfirm = {
            startOver = false
            change { TastePrefs() }
            onMessage("My taste is empty again")
        },
        onDismiss = { startOver = false }
    )
}

private fun LazyListScope.part(key: String, title: String, content: @Composable () -> Unit) = item(key = key) {
    Column(modifier = Modifier.padding(top = 10.dp)) {
        SectionTitle(title)
        content()
    }
}

private fun List<String>.toggled(tag: String) = if (tag in this) this - tag else this + tag

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Flow(content: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }

@Composable
private fun Tags(shown: List<String>, chosen: List<String>, onToggle: (String) -> Unit, onMore: () -> Unit) = Flow {
    shown.forEach { tag -> Pill(TagWords.display(tag), selected = tag in chosen, onClick = { onToggle(tag) }) }
    Pill(if (shown.isEmpty()) "Pick tags" else "More tags", selected = false, onClick = onMore, leadingIcon = Icons.Rounded.Add)
}
