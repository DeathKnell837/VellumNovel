package com.deathknell.vellumnovel.ui.screens.discover

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.Castle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Loop
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.data.taste.DiscoverPicker
import com.deathknell.vellumnovel.data.taste.DiscoverRepository.Touch
import com.deathknell.vellumnovel.data.taste.JudgedNovel
import com.deathknell.vellumnovel.data.taste.Picks
import com.deathknell.vellumnovel.data.taste.PicksState
import com.deathknell.vellumnovel.data.taste.RequestKind
import com.deathknell.vellumnovel.data.taste.SiteProblem
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.components.TabHeader

/** A kind of novel to browse. Two tags mean a novel has to have both. */
internal data class Mood(val label: String, val tags: List<String>, val icon: ImageVector)

internal val moods = listOf(
    Mood("Psychological", listOf("psychological"), Icons.Rounded.Psychology),
    Mood("Horror + system", listOf("horror", "litrpg"), Icons.Rounded.Visibility),
    Mood("Infinite flow", listOf("infinite flow"), Icons.Rounded.AllInclusive),
    Mood("Time loop", listOf("time loop"), Icons.Rounded.Loop),
    Mood("Apocalypse + system", listOf("apocalypse", "litrpg"), Icons.Rounded.Warning),
    Mood("Dark fantasy", listOf("dark fantasy"), Icons.Rounded.DarkMode),
    Mood("Cosmic horror", listOf("cosmic horror"), Icons.Rounded.Visibility),
    Mood("Horror + mystery", listOf("horror", "mystery"), Icons.Rounded.Search),
    Mood("World hopping", listOf("world hopping"), Icons.Rounded.Explore),
    Mood("Dark cultivation", listOf("cultivation", "dark fantasy"), Icons.Rounded.SelfImprovement),
    Mood("Sci-fi + system", listOf("sci-fi", "litrpg"), Icons.Rounded.RocketLaunch),
    Mood("Inside a game", listOf("game world"), Icons.Rounded.SportsEsports),
    Mood("Dungeons + system", listOf("dungeons", "litrpg"), Icons.Rounded.Castle),
    Mood("Weak to strong", listOf("progression"), Icons.AutoMirrored.Rounded.TrendingUp),
    Mood("Survival", listOf("survival"), Icons.Rounded.Terrain),
    Mood("Regression", listOf("regression"), Icons.Rounded.LocalFireDepartment)
)

internal data class SiteRow(val id: String, val name: String, val text: String)

internal val builtInSites = listOf(
    SiteRow("royalroad", "Royal Road", "LitRPG and progression, written in English"),
    SiteRow("scribblehub", "Scribble Hub", "Original web novels of every kind"),
    SiteRow("webnovel", "WebNovel", "A big catalog, free chapters only")
)

/** What happens with a link the reader pasted or shared. */
internal sealed interface LinkNote {
    data object Working : LinkNote
    data object UnknownSite : LinkNote
    data class NotFound(val site: String) : LinkNote
    data class Failed(val problem: SiteProblem, val url: String) : LinkNote
}

internal data class HomeState(
    val picks: Picks = Picks(),
    val site: PicksState = PicksState(),
    val wishes: String = "",
    val ownSources: List<SiteRow> = emptyList(),
    val names: Map<String, String> = emptyMap(),
    val touched: Map<String, Touch> = emptyMap(),
    /** Title of the saved entry that is being linked, or null. */
    val linkingTitle: String? = null,
    val link: LinkNote? = null,
    val now: Long = System.currentTimeMillis()
)

internal class DiscoverActions(
    val onSubmit: (String) -> Unit = {},
    val onOpen: (JudgedNovel) -> Unit = {},
    val onMore: (JudgedNovel) -> Unit = {},
    val onUndo: (JudgedNovel) -> Unit = {},
    val onTaste: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onCheckSite: (SiteProblem) -> Unit = {},
    val onMood: (Mood) -> Unit = {},
    val onSite: (SiteRow) -> Unit = {},
    val onSeeAll: (RequestKind) -> Unit = {},
    val onStopLinking: () -> Unit = {},
    val onDismissLink: () -> Unit = {},
    val onBack: () -> Unit = {},
    val onFilters: () -> Unit = {},
    val onShowLeftOut: () -> Unit = {},
    val onMoreNovels: () -> Unit = {},
    val onResetFilters: () -> Unit = {}
)

private const val FOR_YOU_ROWS = 4
private const val GEM_ROWS = 3

@Composable
internal fun DiscoverHome(state: HomeState, actions: DiscoverActions, listState: LazyListState = rememberLazyListState()) {
    val picks = state.picks
    val hasPicks = picks.forYou.isNotEmpty() || picks.gems.isNotEmpty()
    Column(modifier = Modifier.fillMaxSize()) {
        TabHeader("Discover")
        PullToRefreshBox(
            isRefreshing = state.site.loading && hasPicks,
            onRefresh = actions.onRefresh,
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp)) {
                item(key = "search", contentType = "search") {
                    DiscoverSearchField("", actions.onSubmit, Modifier.padding(horizontal = Dimens.Page, vertical = 4.dp))
                }
                linkNotices(state.linkingTitle, state.link, actions)

                item(key = "for_you", contentType = "title") {
                    SectionTitle(
                        "For you",
                        Modifier.padding(start = Dimens.Page, end = 8.dp, top = 18.dp),
                        actionLabel = if (state.site.loading) null else "Refresh",
                        onAction = actions.onRefresh
                    )
                }
                item(key = "wishes", contentType = "wishes") {
                    WishesLine(state.wishes, actions.onTaste, Modifier.padding(horizontal = Dimens.Page))
                }
                item(key = "age", contentType = "age") {
                    val text = when {
                        state.site.loading -> "Looking on three sites"
                        state.site.savedAt > 0L -> "Found " + DiscoverPicker.ageText(state.site.savedAt, state.now).replaceFirstChar { it.lowercase() }
                        else -> null
                    }
                    if (text != null) HelpText(text, Modifier.padding(start = Dimens.Page, end = Dimens.Page, top = 10.dp, bottom = 2.dp))
                }
                val troubles = problemTexts(state.site.problems, builtInSites.size, hasPicks)
                items(troubles, key = { "trouble_" + it.title }, contentType = { "notice" }) { p ->
                    ProblemNotice(p, actions.onCheckSite, actions.onRefresh, Modifier.padding(horizontal = Dimens.Page, vertical = 8.dp))
                }

                if (hasPicks) {
                    novelRows("you", picks.forYou.take(FOR_YOU_ROWS), true, state.names, state.touched, actions)
                    seeAll("you_all", picks.forYou.size, FOR_YOU_ROWS) { actions.onSeeAll(RequestKind.PICKS) }

                    item(key = "gems", contentType = "title") {
                        Column(Modifier.padding(start = Dimens.Page, end = Dimens.Page, top = Dimens.Section)) {
                            SectionTitle("Hidden gems")
                            HelpText(
                                if (picks.gems.isEmpty()) "None right now. Refresh looks deeper, with another pair of your tags each time."
                                else "Well rated, further down the lists, with two or more tags you like"
                            )
                            Spacer(Modifier.height(4.dp))
                        }
                    }
                    novelRows("gem", picks.gems.take(GEM_ROWS), true, state.names, state.touched, actions)
                    seeAll("gem_all", picks.gems.size, GEM_ROWS) { actions.onSeeAll(RequestKind.GEMS) }
                } else if (state.site.loading || !state.site.ready) {
                    items(3, key = { "wait_$it" }, contentType = { "wait" }) { WaitingRow() }
                } else if (state.site.found.isNotEmpty()) {
                    item(key = "nothing", contentType = "state") {
                        PlainState(
                            "Nothing fits right now",
                            "The sites sent ${state.site.found.size} novels, but My taste leaves them all out. A wider taste brings more.",
                            "Open My taste", actions.onTaste
                        )
                    }
                } else if (troubles.isEmpty()) {
                    item(key = "nothing", contentType = "state") {
                        PlainState("Nothing here yet", "Discover looks for novels on three sites.", "Look now", actions.onRefresh)
                    }
                }

                item(key = "moods", contentType = "title") {
                    SectionTitle("Browse by mood", Modifier.padding(start = Dimens.Page, end = Dimens.Page, top = Dimens.Section, bottom = 6.dp))
                }
                items(moods.chunked(2), key = { "mood_" + it.first().label }, contentType = { "mood" }) { pair ->
                    Row(
                        modifier = Modifier.padding(horizontal = Dimens.Page, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        pair.forEach { MoodTile(it, { actions.onMood(it) }, Modifier.weight(1f)) }
                    }
                }

                item(key = "sites", contentType = "sites") { SiteCard("By site", builtInSites, actions.onSite) }
                if (state.ownSources.isNotEmpty()) {
                    item(key = "own", contentType = "sites") { SiteCard("Your own sources", state.ownSources, actions.onSite) }
                }
            }
        }
    }
}

internal fun LazyListScope.novelRows(
    prefix: String,
    novels: List<JudgedNovel>,
    showWhy: Boolean,
    names: Map<String, String>,
    touched: Map<String, Touch>,
    actions: DiscoverActions
) = items(novels, key = { prefix + "_" + it.novel.id }, contentType = { "novel" }) { j ->
    NovelResultRow(
        j = j,
        site = siteName(j, names),
        showWhy = showWhy,
        touch = touched[j.novel.id],
        onOpen = { actions.onOpen(j) },
        onMore = { actions.onMore(j) },
        onUndo = { actions.onUndo(j) }
    )
}

private fun LazyListScope.seeAll(key: String, count: Int, shown: Int, onClick: () -> Unit) {
    if (count > shown) item(key = key, contentType = "all") {
        SecondButton("See all $count", onClick, Modifier.fillMaxWidth().padding(horizontal = Dimens.Page, vertical = 8.dp))
    }
}

internal fun LazyListScope.linkNotices(linkingTitle: String?, link: LinkNote?, actions: DiscoverActions) {
    val pad = Modifier.padding(horizontal = Dimens.Page, vertical = 8.dp)
    if (linkingTitle != null) item(key = "linking", contentType = "notice") {
        Notice(
            title = "Finding a source",
            text = "Tap the same novel to read \"$linkingTitle\" from there. Your place and notes come along.",
            icon = Icons.Rounded.Link,
            actionLabel = "Stop",
            onAction = actions.onStopLinking,
            modifier = pad
        )
    }
    if (link != null) item(key = "link", contentType = "notice") {
        when (link) {
            LinkNote.Working -> Notice(text = "Opening the link", icon = Icons.Rounded.Link, modifier = pad)
            LinkNote.UnknownSite -> Notice(
                title = "This link can't be opened here",
                text = "Links work from Royal Road, Scribble Hub, WebNovel and the sources you added.",
                icon = Icons.Rounded.Link, onDismiss = actions.onDismissLink, modifier = pad
            )
            is LinkNote.NotFound -> Notice(
                title = "No novel found behind this link",
                text = "Open the novel's own page on ${link.site} and copy the link from there.",
                icon = Icons.Rounded.Link, onDismiss = actions.onDismissLink, modifier = pad
            )
            is LinkNote.Failed -> {
                val p = problemTexts(listOf(link.problem), 1, hasNovels = false).first()
                ProblemNotice(p, actions.onCheckSite, { actions.onSubmit(link.url) }, pad)
            }
        }
    }
}

/** Says what is being looked for, and opens the place to change it. */
@Composable
private fun WishesLine(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(Dimens.CardRadius),
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(Dimens.CardRadius)).clickable(onClickLabel = "Open My taste", onClick = onClick)
    ) {
        Row(modifier = Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(14.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MoodTile(mood: Mood, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(Dimens.CardRadius),
        modifier = modifier.clip(RoundedCornerShape(Dimens.CardRadius)).clickable(onClick = onClick)
    ) {
        Row(modifier = Modifier.heightIn(min = 68.dp).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(mood.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(12.dp))
            Text(mood.label, style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun SiteCard(title: String, sites: List<SiteRow>, onSite: (SiteRow) -> Unit) {
    Column(modifier = Modifier.padding(start = Dimens.Page, end = Dimens.Page, top = Dimens.Section)) {
        SectionTitle(title)
        GroupCard {
            sites.forEachIndexed { i, s ->
                if (i > 0) RowDivider()
                ListRow(title = s.name, subtitle = s.text, onClick = { onSite(s) })
            }
        }
    }
}
