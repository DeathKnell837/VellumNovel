package com.deathknell.vellumnovel.ui.screens.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.data.taste.ArrangedResults
import com.deathknell.vellumnovel.data.taste.DiscoverPicker
import com.deathknell.vellumnovel.data.taste.DiscoverRepository.Touch
import com.deathknell.vellumnovel.data.taste.RequestKind
import com.deathknell.vellumnovel.data.taste.ResultFilters
import com.deathknell.vellumnovel.data.taste.ResultsState
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.Pill
import com.deathknell.vellumnovel.ui.components.SecondButton

internal data class ResultsView(
    val state: ResultsState,
    val arranged: ArrangedResults,
    val names: Map<String, String> = emptyMap(),
    val touched: Map<String, Touch> = emptyMap(),
    val linkingTitle: String? = null,
    val link: LinkNote? = null,
    val now: Long = System.currentTimeMillis()
)

/** How many filters differ from how the list started. */
internal fun changedFilters(now: ResultFilters, start: ResultFilters): Int = listOf(
    now.sites != start.sites, now.completedOnly != start.completedOnly, now.minChapters != start.minChapters, now.sort != start.sort,
    now.withTags != start.withTags, now.withoutTags != start.withoutTags, now.useTaste != start.useTaste
).count { it }

@Composable
internal fun DiscoverResults(view: ResultsView, actions: DiscoverActions, listState: LazyListState = rememberLazyListState()) {
    val state = view.state
    val request = state.request
    val novels = view.arranged.novels
    val isSearch = request.kind == RequestKind.SEARCH
    val hasMore = state.hasMore

    val nearEnd by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            info.totalItemsCount > 0 && (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 4
        }
    }
    // One page by itself for each time the list grew. If a page adds nothing to see, the reader decides.
    var grownTo by rememberSaveable(state.ticket) { mutableIntStateOf(0) }
    LaunchedEffect(nearEnd, novels.size, state.isLoading, state.ticket) {
        if (nearEnd && hasMore && !state.isLoading && novels.size >= 6 && novels.size > grownTo) {
            grownTo = novels.size
            actions.onMoreNovels()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(start = 6.dp, end = Dimens.Page, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = actions.onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to Discover") }
            DiscoverSearchField(request.text, actions.onSubmit, Modifier.weight(1f))
        }
        PullToRefreshBox(
            isRefreshing = state.isLoading && novels.isNotEmpty() && state.pages.values.all { it <= 1 } && state.savedAt > 0L,
            onRefresh = actions.onRefresh,
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp)) {
                linkNotices(view.linkingTitle, view.link, actions)
                item(key = "head", contentType = "head") {
                    Column(modifier = Modifier.padding(horizontal = Dimens.Page, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!isSearch) {
                            Text(request.title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            val changed = changedFilters(request.filters, request.startFilters)
                            Pill(
                                text = "Filters",
                                selected = changed > 0,
                                onClick = actions.onFilters,
                                count = changed.takeIf { it > 0 },
                                leadingIcon = Icons.Rounded.Tune
                            )
                            HelpText(countText(novels.size, hasMore, state), Modifier.weight(1f))
                        }
                        val hidden = view.arranged.leftOutByTaste
                        if (hidden > 0 && request.filters.useTaste) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = Dimens.Touch)) {
                                HelpText("My taste leaves out $hidden more", Modifier.weight(1f))
                                TextButton(onClick = actions.onShowLeftOut) { Text("Show them") }
                            }
                        }
                    }
                }
                val troubles = problemTexts(state.problems, state.sites.size, novels.isNotEmpty())
                items(troubles, key = { "trouble_" + it.title }, contentType = { "notice" }) { p ->
                    ProblemNotice(p, actions.onCheckSite, actions.onRefresh, Modifier.padding(horizontal = Dimens.Page, vertical = 8.dp))
                }
                novelRows("r", novels, request.kind == RequestKind.PICKS || request.kind == RequestKind.GEMS, view.names, view.touched, actions)
                when {
                    state.isLoading && novels.isEmpty() -> items(4, key = { "wait_$it" }, contentType = { "wait" }) { WaitingRow() }
                    state.isLoading -> item(key = "loading", contentType = "foot") { LookingLine(state, view.names) }
                    novels.isEmpty() && troubles.isEmpty() -> item(key = "empty", contentType = "state") { NoNovels(view, hasMore, actions) }
                    hasMore -> item(key = "more", contentType = "foot") {
                        SecondButton("Show more", actions.onMoreNovels, Modifier.fillMaxWidth().padding(horizontal = Dimens.Page, vertical = 10.dp))
                    }
                    novels.size > 5 -> item(key = "end", contentType = "foot") {
                        HelpText("That is everything", Modifier.padding(horizontal = Dimens.Page, vertical = 16.dp))
                    }
                }
            }
        }
    }
}

private fun countText(count: Int, hasMore: Boolean, state: ResultsState): String = when {
    count == 0 -> if (state.isLoading) "Looking" else ""
    hasMore || state.isLoading -> "$count novels so far"
    count == 1 -> "1 novel"
    else -> "$count novels"
}

@Composable
private fun LookingLine(state: ResultsState, names: Map<String, String>) {
    Row(
        modifier = Modifier.padding(horizontal = Dimens.Page, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
        HelpText("Looking on " + joinNames(state.loading.sorted().map { names[it] ?: it }))
    }
}

@Composable
private fun NoNovels(view: ResultsView, hasMore: Boolean, actions: DiscoverActions) {
    val request = view.state.request
    val leftOut = view.arranged.leftOut.values.sum()
    when {
        view.state.sites.isEmpty() && request.kind == RequestKind.BROWSE ->
            PlainState("This source is off", "Turn it on in More, under Sources.", null, {})
        hasMore && leftOut > 0 ->
            PlainState("Nothing on the first pages", "The filters leave out all $leftOut novels found so far.", "Look further", actions.onMoreNovels)
        leftOut > 0 ->
            PlainState("Nothing fits these filters", "The sites found $leftOut, but the filters leave them out.", "Change filters", actions.onFilters)
        request.kind == RequestKind.SEARCH ->
            PlainState("No novel found", "Check the spelling, or try fewer words from the title.", null, {})
        else -> PlainState("Nothing here", "The sites have no novels like this right now.", "Try again", actions.onRefresh)
    }
}
