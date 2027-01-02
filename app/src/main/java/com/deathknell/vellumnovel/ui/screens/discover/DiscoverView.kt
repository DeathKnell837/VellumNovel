package com.deathknell.vellumnovel.ui.screens.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import com.deathknell.vellumnovel.ui.components.SectionSwitch
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.data.taste.DiscoverPicker
import com.deathknell.vellumnovel.data.taste.DiscoverRepository.Touch
import com.deathknell.vellumnovel.data.taste.JudgedNovel
import com.deathknell.vellumnovel.data.taste.ShownList
import com.deathknell.vellumnovel.data.taste.SiteProblem
import com.deathknell.vellumnovel.data.taste.TagWords
import com.deathknell.vellumnovel.data.taste.Way
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.IconPill
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.Pill
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SecondButton

/** What happens with a link the reader pasted or shared. */
internal sealed interface LinkNote {
    data object Working : LinkNote
    data object UnknownSite : LinkNote
    data class NotFound(val site: String) : LinkNote
    data class Failed(val problem: SiteProblem, val url: String) : LinkNote
}

/** Everything the page shows. Null [way] is For you. */
internal data class DiscoverUi(
    val way: Way? = null,
    /** The searched words, the tag or the site's name. */
    val text: String = "",
    val list: ShownList = ShownList(),
    /** Sites the list asks, in order: id to name. */
    val sites: List<Pair<String, String>> = emptyList(),
    val names: Map<String, String> = emptyMap(),
    /** Sites that have not answered yet. */
    val loading: Set<String> = emptySet(),
    /** The same, but true from the first moment: [loading] also stands for the app itself being busy. */
    val stillOut: Set<String> = emptySet(),
    /** Those being asked right now, and all of this round. See ResultsState. */
    val asking: Set<String> = emptySet(),
    val round: Set<String> = emptySet(),
    val nextPage: Boolean = false,
    val problems: List<SiteProblem> = emptyList(),
    val onlySites: Set<String> = emptySet(),
    val pinned: Set<String> = emptySet(),
    /** Results come from the pinned sites only. */
    val pinnedOnly: Boolean = false,
    val hasMore: Boolean = false,
    val showAll: Boolean = false,
    val savedAt: Long = 0L,
    val touched: Map<String, Touch> = emptyMap(),
    val tasteIsSet: Boolean = true,
    /** Title of the saved novel that is getting a source, or null. */
    val linkingTitle: String? = null,
    val link: LinkNote? = null,
    /** Changes with every new list, so its paging starts over. */
    val ticket: Int = 0,
    val now: Long = System.currentTimeMillis()
)

internal class DiscoverActions(
    val onSubmit: (String) -> Unit = {},
    val onBack: () -> Unit = {},
    val onTaste: () -> Unit = {},
    val onForYou: () -> Unit = {},
    val onWay: (Way) -> Unit = {},
    val onTags: () -> Unit = {},
    val onOnlySites: (Set<String>) -> Unit = {},
    val onPinnedOnly: () -> Unit = {},
    val onSources: () -> Unit = {},
    val onOpen: (JudgedNovel) -> Unit = {},
    val onAdd: (JudgedNovel) -> Unit = {},
    val onMore: (JudgedNovel) -> Unit = {},
    val onUndo: (JudgedNovel) -> Unit = {},
    val onRefresh: () -> Unit = {},
    /** Asks only the sites again that gave no answer. */
    val onRetry: () -> Unit = {},
    val onNextPage: () -> Unit = {},
    /** Shows what each site is doing. */
    val onSites: () -> Unit = {},
    /** Puts the closest titles on top, also when that moves rows. */
    val onClosest: () -> Unit = {},
    val onOpenSite: (SiteProblem) -> Unit = {},
    val onShowAll: () -> Unit = {},
    val onStopLinking: () -> Unit = {},
    val onDismissLink: () -> Unit = {},
    /** Back to the novels you keep, the other half of the Novels tab. */
    val onLibrary: (() -> Unit)? = null
)

@Composable
internal fun DiscoverView(ui: DiscoverUi, actions: DiscoverActions, listState: LazyListState = rememberLazyListState()) {
    val novels = ui.list.novels
    val nearEnd by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            info.totalItemsCount > 0 && (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 4
        }
    }
    // One page by itself for each time the list grew. If a page adds nothing to see, the reader decides.
    var grownTo by rememberSaveable(ui.ticket) { mutableIntStateOf(0) }
    LaunchedEffect(nearEnd, novels.size, ui.loading.isEmpty(), ui.ticket) {
        if (nearEnd && ui.hasMore && ui.loading.isEmpty() && novels.size >= 6 && novels.size > grownTo) {
            grownTo = novels.size
            actions.onNextPage()
        }
    }

    Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
        val searching = ui.way == Way.SEARCH
        DiscoverSearchBar(
            if (searching) ui.text else "", ui.tasteIsSet, actions.onSubmit, actions.onTaste, actions.onBack.takeIf { searching },
            switch = actions.onLibrary?.let { toLibrary -> { SectionSwitch(browsing = true, onMine = toLibrary, onBrowse = {}) } }
        )
        if (searching) SitePills(ui, actions) else WayPills(ui, actions)
        if (ui.way != null && (ui.sites.size > 1 || (searching && ui.sites.isNotEmpty()))) ProgressStrip(ui, actions.onSites)
        PullToRefreshBox(isRefreshing = false, onRefresh = actions.onRefresh, modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = Side, end = Side, top = 10.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                linkNotices(ui, actions)
                val offline = isOffline(ui.problems, ui.sites.size)
                // While sites still answer the strip on top counts the failures. A message here would push the list around.
                // Of a hundred sites some are always down. The strip counts them too, and its page says which ones and why.
                val manySites = ui.sites.size > 12 && novels.isNotEmpty() && !offline
                val troubles = if ((offline && novels.isEmpty()) || ui.stillOut.isNotEmpty() || manySites) emptyList() else problemTexts(ui.problems, ui.sites.size)
                items(troubles, key = { "trouble_" + it.title }, contentType = { "notice" }) { ProblemNotice(it, actions.onOpenSite, actions.onRetry) }
                if (ui.way == null && !ui.tasteIsSet && novels.isNotEmpty()) item(key = "start", contentType = "start") {
                    StartCard("What do you like to read?", "Tap a few tags and this page fills with novels that fit. It takes less than a minute.", "Set my taste", actions.onTaste)
                }
                itemsIndexed(novels, key = { _, j -> j.novel.id }, contentType = { _, _ -> "novel" }) { i, j ->
                    NovelCard(
                        j = j,
                        site = ui.names[j.novel.sourceId] ?: j.novel.sourceId,
                        touch = ui.touched[j.novel.id],
                        onOpen = { actions.onOpen(j) },
                        onAdd = { actions.onAdd(j) },
                        onMore = { actions.onMore(j) },
                        onUndo = { actions.onUndo(j) },
                        label = if (i == 0 && ui.way == null && ui.tasteIsSet) "Best fit" else null
                    )
                }
                foot(ui, offline, troubles.isNotEmpty(), actions)
            }
            if (searching && ui.list.closer > 0) MainButton(
                if (ui.list.closer == 1) "Show 1 closer title" else "Show ${ui.list.closer} closer titles", actions.onClosest,
                Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp), icon = Icons.Rounded.ArrowUpward
            )
        }
    }
}

private fun LazyListScope.foot(ui: DiscoverUi, offline: Boolean, hasTroubles: Boolean, actions: DiscoverActions) {
    val empty = ui.list.novels.isEmpty()
    val leftOut = ui.list.leftOutByTaste
    when {
        ui.sites.isEmpty() -> item(key = "off", contentType = "state") {
            if (ui.way == Way.SITE) PlainState("${ui.text} is switched off", "Switch it on under Sources to see its novels.", "Open Sources", actions.onSources)
            else PlainState("No sites are switched on", "Discover shows novels from the sites you switch on under Sources.", "Open Sources", actions.onSources)
        }
        ui.loading.isNotEmpty() && empty -> items(4, key = { "wait_$it" }, contentType = { "wait" }) { WaitingCard() }
        ui.loading.isNotEmpty() && ui.way != null -> item(key = "looking", contentType = "foot") {
            HelpText("More may come while sites are still answering.", Modifier.padding(horizontal = 6.dp, vertical = 14.dp))
        }
        ui.loading.isNotEmpty() -> item(key = "looking", contentType = "foot") {
            Row(modifier = Modifier.padding(horizontal = 6.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                HelpText("Still looking on " + joinNames(ui.loading.map { ui.names[it] ?: it }.sorted()))
            }
        }
        empty && offline -> item(key = "offline", contentType = "state") {
            PlainState("No connection", "New novels come from the internet. Your library still opens without it.", "Try again", actions.onRetry)
        }
        empty && ui.way == Way.SEARCH && leftOut > 0 -> item(key = "none", contentType = "state") {
            PlainState("Hidden by Never show", if (leftOut == 1) "The one novel found has a tag you never want to see." else "All $leftOut novels found have a tag you never want to see.", "Show them anyway", actions.onShowAll)
        }
        empty && ui.way == Way.SEARCH && ui.onlySites.isEmpty() -> if (!hasTroubles) item(key = "none", contentType = "state") {
            PlainState("No novel found", "Check the spelling, or try just one or two words of the title.", null, {})
        }
        empty && leftOut > 0 && ui.way == null -> item(key = "none", contentType = "state") {
            PlainState("Nothing fits right now", "The sites sent novels, but My taste leaves all $leftOut out. Fewer wishes bring more.", "Change my taste", actions.onTaste)
        }
        empty && leftOut > 0 -> item(key = "none", contentType = "state") {
            PlainState("Nothing that fits so far", "My taste leaves out all $leftOut novels found here.", "Show them anyway", actions.onShowAll)
        }
        empty && ui.hasMore -> item(key = "none", contentType = "state") { PlainState("Nothing on the first page", "There may be more further on.", "Look further", actions.onNextPage) }
        empty -> if (!hasTroubles) item(key = "none", contentType = "state") {
            PlainState("Nothing here right now", "The sites sent no novels for this.", "Try again", actions.onRefresh)
        }
        ui.hasMore -> item(key = "more", contentType = "foot") { SecondButton("Show more", actions.onNextPage, Modifier.fillMaxWidth().padding(top = 6.dp)) }
        ui.way == null -> item(key = "end", contentType = "foot") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 6.dp)) {
                HelpText(
                    listOfNotNull(
                        "Found ${DiscoverPicker.ageText(ui.savedAt, ui.now)}.".takeIf { ui.savedAt > 0L },
                        "My taste left out $leftOut.".takeIf { leftOut > 0 }
                    ).joinToString(" "),
                    Modifier.padding(horizontal = 6.dp)
                )
                SecondButton("Look for others", actions.onRefresh, Modifier.fillMaxWidth())
            }
        }
        leftOut > 0 && !ui.showAll -> item(key = "end", contentType = "foot") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 6.dp)) {
                HelpText(if (ui.way == Way.SEARCH) "Never show hides $leftOut." else "My taste left out $leftOut.", Modifier.padding(horizontal = 6.dp))
                SecondButton("Show them too", actions.onShowAll, Modifier.fillMaxWidth())
            }
        }
        ui.list.novels.size > 5 -> item(key = "end", contentType = "foot") { HelpText("That is everything.", Modifier.padding(horizontal = 6.dp, vertical = 10.dp)) }
    }
}

/** The one row of choices: ways into the sites' novels. */
@Composable
private fun WayPills(ui: DiscoverUi, actions: DiscoverActions) {
    LazyRow(contentPadding = PaddingValues(horizontal = Side), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        if (ui.way == Way.POPULAR || ui.way == Way.NEW) item(key = "pins") { PinPill(ui, actions) }
        if (ui.way == Way.SITE) item(key = "site") { Pill(ui.text, selected = true, onClick = {}) }
        item(key = "you") { Pill("For you", selected = ui.way == null, onClick = actions.onForYou) }
        if (ui.way == Way.TAG) item(key = "tag") { Pill(TagWords.display(ui.text), selected = true, onClick = actions.onTags) }
        items(listOf(Way.POPULAR, Way.NEW, Way.FINISHED), key = { it.name }) { w -> Pill(w.label, selected = ui.way == w, onClick = { actions.onWay(w) }) }
        item(key = "tags") { Pill(if (ui.way == Way.TAG) "Other tag" else Way.TAG.label, selected = false, onClick = actions.onTags) }
    }
}

/** Turns "only from my pinned sites" on and off. */
@Composable
private fun PinPill(ui: DiscoverUi, actions: DiscoverActions) =
    IconPill(Icons.Rounded.PushPin, "Pinned sites only", selected = ui.pinnedOnly, onClick = actions.onPinnedOnly)

/** The one row of choices in a search: whose results to see. */
@Composable
private fun SitePills(ui: DiscoverUi, actions: DiscoverActions) {
    val withHits = ui.sites.filter { (id, _) -> (ui.list.perSite[id] ?: 0) > 0 }
    LazyRow(contentPadding = PaddingValues(horizontal = Side), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        item(key = "pins") { PinPill(ui, actions) }
        item(key = "all") { Pill("ALL", selected = ui.onlySites.isEmpty(), onClick = { actions.onOnlySites(emptySet()) }, count = ui.list.perSite.values.sum().takeIf { it > 0 }) }
        items(withHits, key = { it.first }) { (id, name) ->
            Pill(name, selected = id in ui.onlySites, onClick = { actions.onOnlySites(if (id in ui.onlySites) emptySet() else setOf(id)) }, count = ui.list.perSite[id])
        }
    }
}

private fun LazyListScope.linkNotices(ui: DiscoverUi, actions: DiscoverActions) {
    if (ui.linkingTitle != null) item(key = "linking", contentType = "notice") {
        Notice(
            title = "Find \"${ui.linkingTitle}\"",
            text = "Tap the same novel below to read it from there. Your place and notes come along.",
            icon = Icons.Rounded.Link, actionLabel = "Stop", onAction = actions.onStopLinking
        )
    }
    val link = ui.link ?: return
    item(key = "link", contentType = "notice") {
        when (link) {
            LinkNote.Working -> Notice(text = "Opening the link", icon = Icons.Rounded.Link)
            LinkNote.UnknownSite -> Notice(
                title = "This site isn't supported",
                text = "Links open from the sites on your Sources page.",
                icon = Icons.Rounded.Link, onDismiss = actions.onDismissLink
            )
            is LinkNote.NotFound -> Notice(
                title = "No novel behind this link",
                text = "Open the novel's own page on ${link.site} and share that link.",
                icon = Icons.Rounded.Link, onDismiss = actions.onDismissLink
            )
            is LinkNote.Failed -> {
                val p = if (isOffline(listOf(link.problem), 1)) ProblemText("No connection", "The link opens once you are online.", "Try again")
                else problemTexts(listOf(link.problem), 1).first()
                ProblemNotice(p, actions.onOpenSite) { actions.onSubmit(link.url) }
            }
        }
    }
}

/** The menu of one novel. */
@Composable
internal fun ColumnScope.NovelMenuBody(j: JudgedNovel, onAdd: () -> Unit, onRead: () -> Unit, onHide: () -> Unit) {
    GroupCard {
        if (!j.inLibrary) {
            ListRow("Add to Want to read", icon = Icons.Rounded.BookmarkAdd, onClick = onAdd)
            RowDivider()
        }
        if (!j.alreadyRead) {
            ListRow("I already read this", subtitle = "Goes on your already-read list", icon = Icons.Rounded.DoneAll, onClick = onRead)
            RowDivider()
        }
        ListRow("Don't show it again", icon = Icons.Rounded.VisibilityOff, onClick = onHide)
    }
}
