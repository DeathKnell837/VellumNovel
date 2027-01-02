package com.deathknell.vellumnovel.ui.screens.media

import android.graphics.drawable.BitmapDrawable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import com.deathknell.vellumnovel.data.media.MediaCenter
import com.deathknell.vellumnovel.data.media.MediaCoverStore
import com.deathknell.vellumnovel.data.media.MediaDownload
import com.deathknell.vellumnovel.data.media.MediaItem
import com.deathknell.vellumnovel.data.media.MediaKind
import com.deathknell.vellumnovel.data.media.MediaProgress
import com.deathknell.vellumnovel.data.media.MediaSearchHit
import com.deathknell.vellumnovel.data.media.MediaSection
import com.deathknell.vellumnovel.data.media.MediaSourceInfo
import com.deathknell.vellumnovel.data.media.MediaUpdateMark
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.IconPill
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.Pill
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.screens.more.sizeText
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.SectionSearch
import com.deathknell.vellumnovel.ui.components.SectionSwitch
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.components.VellumSheet
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Comics or Watch (anime and films). Search on top, then Browse, which opens first: where you stopped, what is
 * new, and a mix of all sources. Library beside it has what you keep.
 */
@Composable
fun MediaScreen(
    center: MediaCenter,
    section: MediaSection,
    onOpenItem: (MediaItem) -> Unit,
    onResume: (MediaProgress) -> Unit,
    onOpenSite: (MediaSourceInfo, String) -> Unit,
    onOpenSources: () -> Unit,
    startBrowsing: Boolean = true,
    /** Tries the recommended sources when there is nothing to browse yet. */
    testPicks: Boolean = false,
    onOpenDownloads: () -> Unit = {}
) {
    val rows by center.sources.collectAsStateWithLifecycle()
    val state by center.store.state.collectAsStateWithLifecycle()
    val video = section.isVideo
    val inSection: (String) -> Boolean = { k -> MediaKind.of(k)?.section == section }

    var browsing by rememberSaveable(section) { mutableStateOf(startBrowsing) }
    // 0 is All, then the section's kinds in order. Comics are one list, whatever country a comic comes from.
    var kindIndex by rememberSaveable(section) { mutableIntStateOf(0) }
    val kind = if (video) section.kinds.getOrNull(kindIndex - 1) else null
    val on = rows.filter { it.on && it.info.mediaKind?.section == section && (kind == null || it.info.mediaKind == kind) }.map { it.info }
    val nativeOn = on.filter { !it.opensSiteOnly }
    val siteOn = on.filter { it.opensSiteOnly }
    // "" means All sources (mixed feed).
    var picked by rememberSaveable(section, kindIndex) { mutableStateOf("") }
    val source = if (picked.isNotEmpty()) on.firstOrNull { it.id == picked } else null
    var showFilterSheet by remember { mutableStateOf(false) }

    var words by rememberSaveable(section) { mutableStateOf("") }
    var hits by remember(section) { mutableStateOf<List<MediaSearchHit>?>(null) }
    var searching by remember(section) { mutableStateOf(false) }
    // What was searched, which is not always what the field says now.
    var searched by remember(section) { mutableStateOf("") }
    var asked by remember(section) { mutableIntStateOf(0) }
    var searchJob by remember(section) { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()

    fun stopSearch() {
        searchJob?.cancel()
        searching = false
        hits = null
    }
    fun search() {
        val wanted = words.trim()
        if (wanted.isEmpty()) return
        // Only the newest words count. Answers to earlier ones would come in under the wrong search.
        stopSearch()
        searching = true
        searched = wanted
        hits = emptyList()
        searchJob = scope.launch {
            val among = center.searched(section)
            asked = among.size
            val order = among.withIndex().associate { it.value.id to it.index }
            center.search(wanted, among).collect { hit -> hits = (hits.orEmpty() + hit).sortedBy { order[it.source.id] } }
            searching = false
        }
    }
    // Back first leaves the search, then the library, and only then the tab.
    BackHandler(enabled = !browsing || words.isNotEmpty()) {
        if (words.isNotEmpty()) { words = ""; stopSearch() } else browsing = true
    }

    val mixKey = "${section.name}:$kindIndex:${nativeOn.joinToString(",") { it.id }}"
    val loadKey = source?.id ?: "MIX:$mixKey"

    var items by remember(loadKey) { mutableStateOf(if (source != null) center.cached(source.id) else center.cachedMix(mixKey)) }
    var loading by remember(loadKey) { mutableStateOf(false) }
    var failed by remember(loadKey) { mutableStateOf<String?>(null) }
    // Sources of a mix that gave nothing while others did.
    var silent by remember(loadKey) { mutableStateOf(emptyList<String>()) }
    var page by remember(loadKey) { mutableIntStateOf(1) }
    var more by remember(loadKey) { mutableStateOf(true) }

    fun load(next: Int) {
        if (loading) return
        if (source != null && source.opensSiteOnly) return
        if (source == null && nativeOn.isEmpty()) {
            items = emptyList()
            more = false
            return
        }
        loading = true; failed = null
        scope.launch {
            if (source != null) {
                runCatching { center.browse(source, next) }
                    .onSuccess { got -> more = if (next == 1) got.isNotEmpty() else got.size > (items?.size ?: 0); items = got; page = next }
                    .onFailure { if (it is CancellationException) throw it else failed = PlainError.of(it) }
            } else {
                val (got, failedNames) = center.browseMix(mixKey, nativeOn, next)
                more = if (next == 1) got.isNotEmpty() else got.size > (items?.size ?: 0)
                items = got
                page = next
                silent = failedNames
                if (got.isEmpty() && failedNames.isNotEmpty()) failed = "No answer from ${someOf(failedNames)}."
            }
            loading = false
        }
    }
    LaunchedEffect(loadKey, browsing) { if (browsing && items == null) load(1) }

    val ratio = if (video) 16f / 9f else 2f / 3f
    val cont = state.progress.filter { inSection(it.item.kind) && center.mayShow(it.item) }.take(12)
    val saved = state.saved.filter { inSection(it.kind) && center.mayShow(it) }
    val downloads by center.downloads.list.collectAsStateWithLifecycle()
    val kept = downloads.filter { inSection(it.item.kind) && center.mayShow(it.item) }
    var shelf by rememberSaveable(section) { mutableStateOf(Shelf.ALL) }
    var menuOf by remember(section) { mutableStateOf<MediaProgress?>(null) }
    val noun = if (video) "shows and films" else "comics"

    // Quietly refresh new chapter/episode counts for saved items (rate-limited).
    LaunchedEffect(section, saved.size) {
        if (saved.isNotEmpty()) {
            runCatching { center.checkSavedUpdates(section, force = false) }
        }
    }

    val libraryGrid = rememberLazyGridState()
    val browseGrid = rememberSaveable(loadKey, saver = LazyGridState.Saver) { LazyGridState() }
    val searchGrid = rememberLazyGridState()
    val isSearch = searching || hits != null
    Column(modifier = Modifier.fillMaxSize().imePadding().statusBarsPadding()) {
        SectionSearch(
            text = words,
            onText = { words = it; if (it.isBlank()) stopSearch() },
            hint = "Search",
            label = "Search $noun",
            onSearch = ::search,
            onTune = onOpenSources,
            tuneLabel = "${section.label} sources, plugins and 18+",
            switch = {
                SectionSwitch(
                    browsing, onMine = { browsing = false }, onBrowse = { browsing = true },
                    mineIcon = if (video) Icons.Rounded.VideoLibrary else Icons.Rounded.CollectionsBookmark, browseFirst = true
                )
            }
        )
        LazyVerticalGrid(
            columns = GridCells.Fixed(if (video) 2 else 3),
            state = if (isSearch) searchGrid else if (browsing) browseGrid else libraryGrid,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = Dimens.Page, end = Dimens.Page, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(if (video) 12.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            val shownHits = hits
            if (searching || shownHits != null) {
                searchResults(center, section, searched, searching, asked, shownHits.orEmpty(), rows.filter { it.on && it.info.opensSiteOnly }.map { it.info }, onOpenItem, onOpenSite)
                return@LazyVerticalGrid
            }
            if (!browsing) {
                libraryPage(
                    video, ratio, cont, saved, state.progress, state.updates, center.covers, onResume, onOpenItem, onBrowse = { browsing = true },
                    kept = kept, onOpenDownloads = onOpenDownloads, shelf = shelf, onShelf = { shelf = it }, onMenu = { menuOf = it }
                )
                return@LazyVerticalGrid
            }

            wide {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (video) {
                        item { Pill("All", selected = kindIndex == 0, onClick = { kindIndex = 0 }) }
                        section.kinds.forEachIndexed { i, k -> item { Pill(k.label, selected = kindIndex == i + 1, onClick = { kindIndex = i + 1 }) } }
                    }
                    if (video || on.size > 1) item(key = "source-filter") {
                        if (!video && source == null) Pill("All sources", selected = false, onClick = { showFilterSheet = true }, leadingIcon = Icons.Rounded.FilterList)
                        else if (source == null) IconPill(Icons.Rounded.FilterList, "Filter by source", selected = false, onClick = { showFilterSheet = true })
                        else Pill(source.name, selected = true, onClick = { showFilterSheet = true }, leadingIcon = Icons.Rounded.FilterList)
                    }
                }
            }
            if (on.isEmpty()) {
                whereYouWere(video, ratio, cont, saved, state.updates, center.covers, onResume, onOpenItem, onMenu = { menuOf = it })
                wide { NoSources(center, section, kind, rows.map { it.info to it.on }, testPicks, onOpenSources) }
                return@LazyVerticalGrid
            }
            if (source != null && source.opensSiteOnly) {
                val last = state.settings.siteLast[source.id]
                wide { SiteCard(source, video, last != null, onOpen = { onOpenSite(source, source.url) }, onGoOn = { onOpenSite(source, last ?: source.url) }) }
                return@LazyVerticalGrid
            }
            if (source != null && source.note.isNotBlank()) {
                val licence = source.licence.takeIf { it.isNotBlank() && !source.note.contains(it) }
                wide { HelpText(source.note + (licence?.let { " $it." } ?: "")) }
            }

            val loaded = items.orEmpty()
            val front = source == null && kind == null
            if (front) whereYouWere(video, ratio, cont, saved, state.updates, center.covers, onResume, onOpenItem, onMenu = { menuOf = it })
            // With nothing started yet the first title of the mix is the big poster.
            val poster = if (front && video && cont.isEmpty()) loaded.firstOrNull { it.cover.isNotBlank() } ?: loaded.firstOrNull() else null
            if (poster != null) wide {
                PosterHero(poster, center.source(poster.sourceId)?.name ?: "Watch", "Watch", 0f, center.covers, onClick = { onOpenItem(poster) })
            }
            // A row for anime and one for films, then the rest below.
            val inRows = if (!front || !video) emptyList() else section.kinds.map { k -> k to loaded.filter { it.kind == k.key && it.key != poster?.key }.take(ROW) }
                .filter { it.second.size >= 3 }.takeIf { it.size > 1 }.orEmpty()
            inRows.forEach { (k, some) ->
                wide { SectionTitle(k.label, actionLabel = "See all", onAction = { kindIndex = section.kinds.indexOf(k) + 1 }) }
                wide {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(some, key = { it.key }) { item -> MediaTile(item, ratio, onClick = { onOpenItem(item) }, width = 200.dp, coverStore = center.covers, newBadgeCount = state.updates[item.key]?.newCount ?: 0) }
                    }
                }
            }
            val above = inRows.flatMapTo(HashSet()) { r -> r.second.map { it.key } } + listOfNotNull(poster?.key)
            val list = loaded.filter { it.key !in above }
            if (front && list.isNotEmpty() && (above.isNotEmpty() || cont.isNotEmpty())) wide { SectionTitle(if (inRows.isNotEmpty()) "More to watch" else if (video) "To watch" else "To read") }
            items(list, key = { it.key }) { item ->
                val p = state.progress.firstOrNull { it.item.key == item.key }
                MediaTile(
                    item, ratio,
                    onClick = { onOpenItem(item) },
                    progress = p?.fraction?.takeIf { video },
                    coverStore = center.covers,
                    newBadgeCount = state.updates[item.key]?.newCount ?: 0
                )
            }
            when {
                loading -> wide { Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() } }
                failed != null -> wide {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Notice(title = if (source != null) "Could not load ${source.name}" else "Could not load sources", text = failed.orEmpty())
                        SecondButton("Try again", onClick = { load(page) })
                    }
                }
                loaded.isEmpty() && source == null && siteOn.isNotEmpty() -> {
                    siteOn.forEach { s ->
                        val last = state.settings.siteLast[s.id]
                        wide { SiteCard(s, video, last != null, onOpen = { onOpenSite(s, s.url) }, onGoOn = { onOpenSite(s, last ?: s.url) }) }
                    }
                }
                loaded.isEmpty() -> wide { HelpText("Nothing here yet. Try Filter to pick another source.") }
                more -> wide { SecondButton("Show more", onClick = { load(page + 1) }) }
            }
            if (source == null && loaded.isNotEmpty() && silent.isNotEmpty() && !loading) wide {
                Notice(text = "No answer from ${someOf(silent)}.", actionLabel = "Ask again", onAction = { load(1) })
            }
            if (source == null && loaded.isNotEmpty() && siteOn.isNotEmpty()) {
                wide { SectionTitle("More on the web") }
                wide {
                    GroupCard {
                        siteOn.forEachIndexed { i, s ->
                            if (i > 0) RowDivider()
                            ListRow(
                                title = s.name,
                                subtitle = s.note.ifBlank { "Opens its own site inside the app" },
                                icon = Icons.Rounded.OpenInBrowser,
                                onClick = { onOpenSite(s, state.settings.siteLast[s.id] ?: s.url) }
                            )
                        }
                    }
                }
            }
        }
    }

    menuOf?.let { p ->
        VellumSheet(p.item.title, { menuOf = null }) {
            ListRow(title = "Open its page", icon = if (video) Icons.Rounded.VideoLibrary else Icons.Rounded.AutoStories, onClick = { menuOf = null; onOpenItem(p.item) }, trailing = {})
            RowDivider()
            ListRow(
                title = if (video) "Take out of Keep watching" else "Take out of Keep reading", subtitle = "Forgets the place where you stopped",
                icon = Icons.Rounded.RemoveCircleOutline, onClick = { menuOf = null; center.store.forget(p.item.key) }, trailing = {}
            )
        }
    }
    if (showFilterSheet) {
        VellumSheet("Filter by source", { showFilterSheet = false }) {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = Dimens.Page, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    GroupCard {
                        ListRow(
                            title = "All sources (mix)",
                            subtitle = "A mix of titles from every source that is on",
                            trailing = if (source == null) { { Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary) } } else null,
                            onClick = { picked = ""; showFilterSheet = false }
                        )
                    }
                }
                if (nativeOn.isNotEmpty()) {
                    item { SectionTitle("In-app sources") }
                    item {
                        GroupCard {
                            nativeOn.forEachIndexed { i, s ->
                                if (i > 0) RowDivider()
                                ListRow(
                                    title = if (s.mature) "${s.name} · 18+" else s.name,
                                    subtitle = s.note.takeIf { it.isNotBlank() },
                                    trailing = if (source?.id == s.id) { { Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary) } } else null,
                                    onClick = { picked = s.id; showFilterSheet = false }
                                )
                            }
                        }
                    }
                }
                if (siteOn.isNotEmpty()) {
                    item { SectionTitle("Websites") }
                    item {
                        GroupCard {
                            siteOn.forEachIndexed { i, s ->
                                if (i > 0) RowDivider()
                                ListRow(
                                    title = if (s.mature) "${s.name} · 18+" else s.name,
                                    subtitle = s.note.ifBlank { "Opens its own site" },
                                    icon = Icons.Rounded.OpenInBrowser,
                                    trailing = if (source?.id == s.id) { { Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary) } } else null,
                                    onClick = { picked = s.id; showFilterSheet = false }
                                )
                            }
                        }
                    }
                }
                item {
                    MainButton("Open the sources", { showFilterSheet = false; onOpenSources() }, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

private fun LazyGridScope.wide(content: @Composable () -> Unit) = item(span = { GridItemSpan(maxLineSpan) }) { content() }

/** Where you stopped and what is new in what you saved, on top of Browse. */
private fun LazyGridScope.whereYouWere(
    video: Boolean,
    ratio: Float,
    cont: List<MediaProgress>,
    saved: List<MediaItem>,
    updates: Map<String, MediaUpdateMark>,
    coverStore: MediaCoverStore,
    onResume: (MediaProgress) -> Unit,
    onOpenItem: (MediaItem) -> Unit,
    onMenu: (MediaProgress) -> Unit
) {
    keepGoing(video, ratio, cont, updates, coverStore, onResume, onMenu)
    val fresh = saved.filter { (updates[it.key]?.newCount ?: 0) > 0 }
    if (fresh.isEmpty()) return
    wide { SectionTitle(if (video) "New episodes" else "New chapters") }
    wide {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(fresh, key = { it.key }) { item ->
                MediaTile(item, ratio, onClick = { onOpenItem(item) }, width = if (video) 200.dp else 112.dp, coverStore = coverStore, newBadgeCount = updates[item.key]?.newCount ?: 0)
            }
        }
    }
}

/** The show you were last on as a big poster, and the others in a row. */
private fun LazyGridScope.keepGoing(
    video: Boolean,
    ratio: Float,
    cont: List<MediaProgress>,
    updates: Map<String, MediaUpdateMark>,
    coverStore: MediaCoverStore,
    onResume: (MediaProgress) -> Unit,
    onMenu: (MediaProgress) -> Unit
) {
    val first = cont.firstOrNull()
    if (video && first != null) wide {
        PosterHero(
            first.item, "Keep watching", first.partTitle.takeIf { it != "Play" && it != "Watch" } ?: "Play", first.fraction, coverStore,
            newBadgeCount = updates[first.item.key]?.newCount ?: 0, onClick = { onResume(first) }, onLongClick = { onMenu(first) }
        )
    }
    val rest = if (video) cont.drop(1) else cont
    if (rest.isEmpty()) return
    wide { SectionTitle(if (video) "Keep watching" else "Keep reading") }
    wide {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(rest, key = { it.item.key }) { p ->
                MediaTile(
                    p.item, ratio, onClick = { onResume(p) }, onLongClick = { onMenu(p) }, width = if (video) 200.dp else 112.dp,
                    line = p.partTitle.takeIf { it != "Play" && it != "Watch" && it != "Read" } ?: "Go on",
                    progress = p.fraction.takeIf { video },
                    coverStore = coverStore,
                    newBadgeCount = updates[p.item.key]?.newCount ?: 0
                )
            }
        }
    }
}

/** Browse before any source is on: what the app recommends, ready to add. */
@Composable
private fun NoSources(
    center: MediaCenter,
    section: MediaSection,
    kind: MediaKind?,
    /** All sources there are, and whether each is on. */
    rows: List<Pair<MediaSourceInfo, Boolean>>,
    testPicks: Boolean,
    onOpenSources: () -> Unit
) {
    val tests by center.picks.tests.collectAsStateWithLifecycle()
    val runs by center.picks.running.collectAsStateWithLifecycle()
    LaunchedEffect(section) { if (testPicks) center.picks.testIfOld(section) }
    val now = remember { System.currentTimeMillis() }
    val picks = MediaPicks.inOrder(MediaPicks.of(section).filter { kind == null || it.mediaKind == kind }, tests, now)
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (section.isVideo) PosterCard(
            title = "Choose what Watch shows", text = "Add a source below, or a repo of your own. Its anime and films show here.",
            button = "Open the sources", onClick = onOpenSources
        ) else Notice(title = "No comics source is on", text = "Add one below, or open the sources to add a repo or plugin by link.")
        if (picks.isNotEmpty()) {
            SectionTitle("Recommended")
            GroupCard {
                picks.forEachIndexed { i, pick ->
                    val row = rows.firstOrNull { MediaPicks.same(it.first, pick) }
                    val add = { if (row == null) center.addPick(pick) else center.setOn(row.first.id, true) }
                    if (i > 0) RowDivider()
                    RecommendedRow(
                        name = pick.name, line = pick.note, reason = NovelPicks.reason(tests[pick.id], now), reasonIsBad = tests[pick.id]?.works == false, numbers = null,
                        testing = pick.id in runs, state = if (row == null) PickState.ADD else if (row.second) PickState.IN_USE else PickState.OFF, onOpen = add, onAct = add
                    )
                }
            }
        }
        if (!section.isVideo) MainButton("Open the sources", onOpenSources, Modifier.fillMaxWidth())
    }
}

/** The poster look for a page that has nothing to show yet. */
@Composable
private fun PosterCard(title: String, text: String, button: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxWidth().heightIn(min = 220.dp).clip(RoundedCornerShape(18.dp))
            .background(Brush.linearGradient(listOf(colors.primary.copy(alpha = 0.75f), colors.surfaceContainerHigh, colors.surfaceContainer)))
    ) {
        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White.copy(alpha = 0.16f), modifier = Modifier.align(Alignment.TopEnd).size(170.dp))
        Column(Modifier.align(Alignment.BottomStart).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, color = Color.White, fontWeight = FontWeight.ExtraBold)
            Text(text, style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.85f))
            Spacer(Modifier.height(2.dp))
            PlayButton(button, onClick)
        }
    }
}

@Composable
private fun PlayButton(text: String, onClick: () -> Unit) =
    Surface(onClick = onClick, color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary, shape = RoundedCornerShape(12.dp)) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

/** How many titles a row on the front page has. */
private const val ROW = 10

private fun LazyGridScope.libraryPage(
    video: Boolean,
    ratio: Float,
    cont: List<MediaProgress>,
    saved: List<MediaItem>,
    progress: List<MediaProgress>,
    updates: Map<String, MediaUpdateMark>,
    coverStore: MediaCoverStore,
    onResume: (MediaProgress) -> Unit,
    onOpenItem: (MediaItem) -> Unit,
    onBrowse: () -> Unit,
    kept: List<MediaDownload>,
    onOpenDownloads: () -> Unit,
    shelf: Shelf,
    onShelf: (Shelf) -> Unit,
    onMenu: (MediaProgress) -> Unit
) {
    if (cont.isEmpty() && saved.isEmpty() && kept.isEmpty()) {
        if (video) wide { PosterCard("Nothing watched yet", "Shows and films you start or save wait here, with where you stopped.", "Find something to watch", onBrowse) }
        else wide {
            Column(Modifier.fillMaxWidth().padding(top = 40.dp, start = 12.dp, end = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.AutoStories, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(52.dp))
                Text("Nothing read yet", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    "Comics you start or save wait here, with the chapter you are on.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(4.dp))
                MainButton("Find something to read", onBrowse)
            }
        }
        return
    }
    keepGoing(video, ratio, cont, updates, coverStore, onResume, onMenu)
    // Saved but not started: the newest one still gets the big poster, so the page never looks bare.
    val next = if (video && cont.isEmpty()) saved.firstOrNull() else null
    if (next != null) wide { PosterHero(next, "Saved", "Watch", 0f, coverStore, newBadgeCount = updates[next.key]?.newCount ?: 0, onClick = { onOpenItem(next) }) }
    if (kept.isNotEmpty()) wide {
        val open = kept.count { it.isOpen }
        val failed = kept.count { it.state == MediaDownload.State.FAILED }
        GroupCard {
            ListRow(
                title = "Downloads",
                subtitle = when {
                    open > 0 -> "Saving, $open to go"
                    failed > 0 -> if (failed == 1) "1 was not saved" else "$failed were not saved"
                    else -> "${kept.size} ${if (video) "episode" else "chapter"}${if (kept.size == 1) "" else "s"}, ${sizeText(kept.sumOf { it.bytes })}"
                },
                icon = Icons.Rounded.DownloadDone, onClick = onOpenDownloads
            )
        }
    }
    if (saved.size > (if (next != null) 1 else 0)) {
        wide { SectionTitle("Saved") }
        val keys = kept.mapTo(HashSet()) { it.item.key }
        val started = progress.mapTo(HashSet()) { it.item.key }
        fun on(s: Shelf, item: MediaItem) = when (s) {
            Shelf.ALL -> true
            Shelf.NEW -> (updates[item.key]?.newCount ?: 0) > 0
            Shelf.UNREAD -> item.key !in started
            Shelf.HERE -> item.key in keys
        }
        if (saved.size > FILTER_FROM) wide {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Shelf.entries.toList(), key = { it.name }) { s ->
                    val n = saved.count { on(s, it) }
                    if (s == Shelf.ALL || n > 0 || s == shelf) Pill(s.label(video), selected = s == shelf, onClick = { onShelf(s) }, count = n)
                }
            }
        }
        val shown = if (saved.size > FILTER_FROM) saved.filter { on(shelf, it) } else saved.filter { it != next }
        if (shown.isEmpty()) wide { HelpText("Nothing here right now.") }
        items(shown, key = { "saved " + it.key }) { item ->
            val p = progress.firstOrNull { it.item.key == item.key }
            MediaTile(
                item, ratio, onClick = { onOpenItem(item) },
                progress = p?.fraction?.takeIf { video },
                coverStore = coverStore,
                newBadgeCount = updates[item.key]?.newCount ?: 0
            )
        }
    }
}

/** Ways to look at what is saved. */
private enum class Shelf {
    ALL, NEW, UNREAD, HERE;

    fun label(video: Boolean): String = when (this) {
        ALL -> "All"
        NEW -> if (video) "New episodes" else "New chapters"
        UNREAD -> "Not started"
        HERE -> "On this phone"
    }
}

/** A handful needs no filter. */
private const val FILTER_FROM = 6

/** One title as a big poster with its play button. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PosterHero(
    item: MediaItem,
    label: String,
    button: String,
    fraction: Float,
    coverStore: MediaCoverStore,
    newBadgeCount: Int = 0,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val savedFile = coverStore.localFile(item.key)
    val model: Any? = remember(savedFile, item.cover) {
        when {
            savedFile != null -> savedFile
            item.cover.startsWith("/") -> File(item.cover)
            item.cover.isNotBlank() -> item.cover
            else -> null
        }
    }
    val req = remember(model, item.key) {
        if (model == null) null
        else {
            val builder = ImageRequest.Builder(context)
                .data(model)
                .size(640, 400)
                .precision(Precision.INEXACT)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .diskCachePolicy(CachePolicy.ENABLED)
            if (model is String) {
                val stableKey = MediaCoverStore.stableCacheKey(model)
                builder.diskCacheKey(stableKey).memoryCacheKey("h:$stableKey")
            }
            builder.build()
        }
    }
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 10f).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).combinedClickable(onLongClick = onLongClick, onClick = onClick)) {
        if (req != null) {
            AsyncImage(
                model = req,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onSuccess = { state ->
                    if (model is String && savedFile == null) {
                        (state.result.drawable as? BitmapDrawable)?.bitmap?.let { bmp ->
                            coverStore.saveFromBitmap(item.key, bmp)
                        }
                    }
                }
            )
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF0000000)), startY = 120f)))
        if (newBadgeCount > 0) {
            Surface(
                color = MaterialTheme.colorScheme.primary,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)
            ) {
                Text(
                    if (newBadgeCount > 99) "99+ new" else "$newBadgeCount new",
                    color = MaterialTheme.colorScheme.onPrimary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            Text(item.title, style = MaterialTheme.typography.headlineSmall, color = Color.White, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PlayButton(button, onClick)
                if (fraction > 0f) {
                    Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x55FFFFFF))) {
                        Box(Modifier.fillMaxWidth(fraction).height(4.dp).background(MaterialTheme.colorScheme.primary))
                    }
                }
            }
        }
    }
}

/**
 * A service that runs its own reader or player. It gets a card of its own instead of made up covers:
 * its first letter in the section's colour, what it is and how it opens.
 */
@Composable
private fun SiteCard(source: MediaSourceInfo, video: Boolean, wasThere: Boolean, onOpen: () -> Unit, onGoOn: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(colors.surfaceContainerHigh)) {
        Box(Modifier.fillMaxWidth().height(120.dp).background(Brush.linearGradient(listOf(colors.primary.copy(alpha = 0.55f), colors.surfaceContainerHighest)))) {
            Text(
                source.name.take(1).uppercase(),
                style = MaterialTheme.typography.displayLarge,
                fontWeight = FontWeight.Black,
                color = Color.White.copy(alpha = 0.9f),
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 18.dp, bottom = 6.dp)
            )
            Surface(color = Color(0x99000000), contentColor = Color.White, shape = RoundedCornerShape(8.dp), modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)) {
                Text("Opens its own site", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
            }
        }
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(source.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (source.note.isNotBlank()) Text(source.note, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            Text(
                if (video) "Its shows play in its own player inside this app, with its own free episodes and ads. Your place is kept there."
                else "Its chapters open in its own reader inside this app, with its own free chapters and ads. Your place is kept there.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant
            )
            Spacer(Modifier.height(2.dp))
            if (wasThere) {
                MainButton("Go on where you were", onGoOn, icon = Icons.Rounded.OpenInBrowser, modifier = Modifier.fillMaxWidth())
                SecondButton("Open its home page", onOpen, modifier = Modifier.fillMaxWidth())
            } else MainButton("Open ${source.name}", onOpen, icon = Icons.Rounded.OpenInBrowser, modifier = Modifier.fillMaxWidth())
        }
    }
}

private fun LazyGridScope.searchResults(
    center: MediaCenter,
    section: MediaSection,
    words: String,
    searching: Boolean,
    asked: Int,
    hits: List<MediaSearchHit>,
    sites: List<MediaSourceInfo>,
    onOpenItem: (MediaItem) -> Unit,
    onOpenSite: (MediaSourceInfo, String) -> Unit
) {
    if (searching) wide {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            HelpText("${hits.size} of $asked sources answered")
        }
    }
    section.kinds.groupBy { it.group }.forEach { (name, kinds) ->
        val kind = kinds[0]
        val found = hits.filter { it.source.mediaKind in kinds && it.items.isNotEmpty() }
        val siteRows = sites.filter { it.mediaKind in kinds && center.siteSearch(it, words) != null }
        if (found.isEmpty() && siteRows.isEmpty()) return@forEach
        if (section.isVideo) wide { SectionTitle(name) }
        found.forEach { hit ->
            wide { Text(hit.source.name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            wide {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(hit.items, key = { it.key }) { item ->
                        MediaTile(item, kind.coverRatio(), onClick = { onOpenItem(item) }, width = if (kind.isVideo) 200.dp else 112.dp, coverStore = center.covers)
                    }
                }
            }
        }
        if (siteRows.isNotEmpty()) wide {
            GroupCard {
                siteRows.forEach { s ->
                    ListRow(title = "Search on ${s.name}", subtitle = "Opens ${s.name}'s own search", icon = Icons.Rounded.OpenInBrowser,
                        onClick = { onOpenSite(s, center.siteSearch(s, words) ?: s.url) })
                }
            }
        }
    }
    val inSection = sites.filter { it.mediaKind?.section == section }
    if (!searching && hits.none { it.items.isNotEmpty() } && inSection.none { center.siteSearch(it, words) != null }) {
        wide { HelpText("Nothing found for \"$words\" on the sources that are on.") }
    }
    val failed = hits.filter { it.failed }.map { it.source.name }
    if (!searching && failed.isNotEmpty()) wide { HelpText("No answer from ${someOf(failed)}.") }
}

/** The first few names, so a long list of them doesn't fill the page. */
internal fun someOf(names: List<String>): String = when {
    names.size <= 3 -> names.joinToString(", ")
    else -> names.take(3).joinToString(", ") + " and ${names.size - 3} more"
}
