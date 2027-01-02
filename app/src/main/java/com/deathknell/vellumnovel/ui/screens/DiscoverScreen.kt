package com.deathknell.vellumnovel.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.Shelves
import com.deathknell.vellumnovel.data.local.TastePrefs
import com.deathknell.vellumnovel.data.sources.SourceNames
import com.deathknell.vellumnovel.data.taste.DiscoverAsk
import com.deathknell.vellumnovel.data.taste.DiscoverPicker
import com.deathknell.vellumnovel.data.taste.DiscoverRepository.LinkAnswer
import com.deathknell.vellumnovel.data.taste.DiscoverRepository.Touch
import com.deathknell.vellumnovel.data.taste.DrawnList
import com.deathknell.vellumnovel.data.taste.FoundNovel
import com.deathknell.vellumnovel.data.taste.JudgedNovel
import com.deathknell.vellumnovel.data.taste.KnownNovels
import com.deathknell.vellumnovel.data.taste.ListedTitle
import com.deathknell.vellumnovel.data.taste.NovelLinker
import com.deathknell.vellumnovel.data.taste.ReadTitleRepository
import com.deathknell.vellumnovel.data.taste.ResultsRequest
import com.deathknell.vellumnovel.data.taste.SeenTags
import com.deathknell.vellumnovel.data.taste.SharedLinks
import com.deathknell.vellumnovel.data.taste.ShownList
import com.deathknell.vellumnovel.data.taste.SiteProblem
import com.deathknell.vellumnovel.data.taste.TitleIndex
import com.deathknell.vellumnovel.data.taste.Way
import com.deathknell.vellumnovel.ui.components.LocalContentLook
import com.deathknell.vellumnovel.ui.components.SourceBrowserDialog
import com.deathknell.vellumnovel.ui.components.VellumSheet
import com.deathknell.vellumnovel.ui.screens.discover.DiscoverActions
import com.deathknell.vellumnovel.ui.screens.discover.DiscoverUi
import com.deathknell.vellumnovel.ui.screens.discover.DiscoverView
import com.deathknell.vellumnovel.ui.screens.discover.LinkNote
import com.deathknell.vellumnovel.ui.screens.discover.NovelMenuBody
import com.deathknell.vellumnovel.ui.screens.discover.PinPicker
import com.deathknell.vellumnovel.ui.screens.discover.SitesBody
import com.deathknell.vellumnovel.ui.screens.discover.TagPicker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class LibraryNames(val ids: Set<String> = emptySet(), val titles: TitleIndex = TitleIndex())

/** [from] tells whether the newest answers are in it yet. */
private class Arranged(val from: List<FoundNovel>?, val drawn: DrawnList) {
    val list: ShownList get() = drawn.list
}

private val LazyListState.isAtTop get() = firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0

/** The ids of the rows from the top down to the last one on the screen. Just after coming back nothing is laid out yet, so then it guesses. */
private fun LazyListState.rowsSeen(list: ShownList): List<String> =
    list.novels.take(firstVisibleItemIndex + layoutInfo.visibleItemsInfo.size.coerceAtLeast(6)).map { it.novel.id }

/** Stands in for a site's name while the app itself is still busy. */
private val STARTING = setOf("")

@Composable
fun DiscoverScreen(
    container: AppContainer,
    onOpenNovel: (String) -> Unit,
    onOpenTaste: () -> Unit,
    onOpenSources: () -> Unit,
    onMessage: (String) -> Unit,
    onOpenLibrary: (() -> Unit)? = null
) {
    val repo = container.discover
    val session = container.sessionState
    val scope = rememberCoroutineScope()

    // Null until the reader's own choices are read: asking the sites with the wrong ones would waste a round.
    val prefs by container.preferencesStore.preferencesFlow.collectAsStateWithLifecycle<AppPreferences?>(initialValue = null)
    val taste = prefs?.taste
    val hideNsfw = prefs?.content?.hideNsfwInDiscover ?: true
    val sources by container.sourceRegistry.sourcesFlow.collectAsStateWithLifecycle()
    val allPicks by repo.picks.collectAsStateWithLifecycle()
    val pins by container.sourceRegistry.pins.collectAsStateWithLifecycle()
    // For you comes from built-in sites. With one of them pinned, only the pinned ones show.
    val picks = remember(allPicks, pins) { allPicks.of(pins) }
    val results by repo.results.collectAsStateWithLifecycle()
    val touched by repo.touched.collectAsStateWithLifecycle()
    val linkTarget by repo.linkTarget.collectAsStateWithLifecycle()
    val readIndex by container.readTitles.index.collectAsStateWithLifecycle()
    val ratings by container.contentRatings.ratings.collectAsStateWithLifecycle()
    val library by remember {
        container.database.novelDao().observeLibrary()
            .map { list -> list.map { it.id to it.title } }.distinctUntilChanged()
            .map { list -> LibraryNames(list.mapTo(HashSet()) { it.first }, TitleIndex(list.map { it.second })) }
            .flowOn(Dispatchers.Default)
    }.collectAsStateWithLifecycle(initialValue = null)
    val seenTags by remember {
        container.database.novelDao().observeTags().distinctUntilChanged().map(::SeenTags).flowOn(Dispatchers.Default)
    }.collectAsStateWithLifecycle<SeenTags?>(initialValue = null)

    val names = remember(sources) {
        sources.associate { s -> s.meta.id to if (SourceNames.isBuiltIn(s.meta.id)) SourceNames.of(s.meta.id) else s.meta.displayName }
    }
    val known = remember(readIndex, library, hideNsfw, ratings, seenTags) {
        val lib = library
        val tags = seenTags
        if (lib == null || tags == null) null else KnownNovels(
            readIndex, lib.ids, lib.titles, hideNsfw,
            ratings.values.filter { it.effective != ContentRating.UNCHECKED }.associate { it.novelId to (it.effective == ContentRating.NSFW) },
            tags
        )
    }
    val open = results
    val homeList = rememberLazyListState()
    val resultsList = key(open?.ticket ?: 0) { rememberSaveable(saver = LazyListState.Saver) { LazyListState() } }
    var sortAgain by remember { mutableIntStateOf(0) }

    // Both are worked out beside the screen. While sites still answer, the rows on the screen stay where they are and
    // new ones go below them. When all have answered and the reader is still at the top, everything gets its true place.
    val forYou by produceState(Arranged(null, repo.shownPicks), picks.found, picks.loading.isEmpty(), taste, known, touched, pins.ids) {
        if (taste == null || known == null) return@produceState
        val before = repo.shownPicks.takeIf { it.isFor(0, null, taste) }
        val seen = if (before == null || (picks.loading.isEmpty() && homeList.isAtTop)) emptyList() else homeList.rowsSeen(before.list)
        val list = withContext(Dispatchers.Default) { DiscoverPicker.forYou(picks.found, taste, known, touched.keys, pins.ids, seen) }
        // Without this the list would hold on to the row that was first, and hide a better one above it.
        if (before == null || homeList.isAtTop) homeList.requestScrollToItem(0)
        repo.shownPicks = DrawnList(list, taste = taste)
        value = Arranged(picks.found, repo.shownPicks)
    }
    val shown by produceState(repo.shownResults?.let { Arranged(null, it) }, open?.found, open?.request, open?.ticket, open?.isLoading, taste, known, touched, pins.ids, sortAgain) {
        if (open == null || taste == null || known == null) return@produceState
        val before = repo.shownResults?.takeIf { it.isFor(open.ticket, open.request, taste) }
        // With many sites the answers come in bursts. Sorting the list anew for each one is work a slow phone feels.
        if (before != null && open.isLoading && open.sites.size > 12) delay(250)
        val seen = if (before == null || (!open.isLoading && resultsList.isAtTop)) emptyList() else resultsList.rowsSeen(before.list)
        val list = withContext(Dispatchers.Default) { DiscoverPicker.arrange(open.found, open.request, taste, known, touched.keys, pins.ids, seen) }
        if (before == null || resultsList.isAtTop) resultsList.requestScrollToItem(0)
        val drawn = DrawnList(list, open.ticket, open.request, taste)
        repo.shownResults = drawn
        value = Arranged(open.found, drawn)
    }

    var link by remember { mutableStateOf<LinkNote?>(null) }
    var linkJob by remember { mutableStateOf<Job?>(null) }
    var siteToCheck by remember { mutableStateOf<SiteProblem?>(null) }
    var menuFor by remember { mutableStateOf<JudgedNovel?>(null) }
    var pickingTag by rememberSaveable { mutableStateOf(false) }
    var choosingPins by rememberSaveable { mutableStateOf(false) }
    var showingSites by rememberSaveable { mutableStateOf(false) }
    val pinned = prefs?.sourcesPinned.orEmpty()
    val pinnedOnly = prefs?.pinnedOnly == true && sources.any { it.meta.id in pinned }

    LaunchedEffect(taste, sources) { if (taste != null) repo.openPicks(taste) }

    fun openFound(found: FoundNovel) {
        scope.launch {
            val target = repo.linkTarget.value
            if (target != null) {
                repo.setLinkTarget(null)
                onMessage("Moving your place and notes")
                val linked = NovelLinker.link(container.database, container.libraryRepository, container.contentRatings, target, found.toSave())
                if (linked != null) {
                    onOpenNovel(linked.id)
                    return@launch
                }
            }
            onOpenNovel(container.libraryRepository.cacheSearchResult(found.toSave()).id)
        }
    }

    /** Words are searched, an address opens its novel. */
    fun submit(text: String) {
        val wishes = taste ?: return
        linkJob?.cancel()
        link = null
        val links = SharedLinks.all(text)
        if (links.isEmpty()) {
            val words = SharedLinks.words(text)
            val before = repo.results.value?.request
            // Searching for the same words once more means asking the sites once more, not showing what they said before.
            if (before?.way == Way.SEARCH && before.text == words) repo.refreshResults(wishes)
            else if (words.isNotEmpty()) repo.open(ResultsRequest(Way.SEARCH, words, showAll = repo.linkTarget.value != null), wishes)
            return
        }
        val found = links.firstNotNullOfOrNull { l -> container.sourceRegistry.routeUrl(l)?.takeIf { it != "rss_serial" }?.let { it to l } }
        if (found == null) {
            link = LinkNote.UnknownSite
            return
        }
        val (site, url) = found
        link = LinkNote.Working
        linkJob = scope.launch {
            when (val answer = repo.openLink(site, url)) {
                is LinkAnswer.Novel -> {
                    link = null
                    openFound(answer.found)
                }
                is LinkAnswer.Failed -> link = LinkNote.Failed(answer.problem, url)
                LinkAnswer.Nothing -> link = LinkNote.NotFound(SourceNames.of(site))
            }
        }
    }

    // What happens with a link is told at the top, which can be out of sight.
    LaunchedEffect(link) { if (link != null) (if (open == null) homeList else resultsList).requestScrollToItem(0) }

    // Both are watched, not read once, so a link shared while this page is open is noticed too.
    val shared = session.pendingSharedText
    LaunchedEffect(shared, taste != null) {
        if (shared != null && taste != null) {
            session.pendingSharedText = null
            submit(shared)
        }
    }
    val ask = session.discoverAsk
    LaunchedEffect(ask, taste != null) {
        if (ask == null || taste == null) return@LaunchedEffect
        session.discoverAsk = null
        link = null
        when (ask) {
            is DiscoverAsk.Search -> {
                repo.setLinkTarget(ask.linkFor)
                // A novel the reader already has is looked for by its title, whatever its tags are.
                repo.open(ResultsRequest(Way.SEARCH, ask.words, showAll = ask.linkFor != null), taste)
            }
            is DiscoverAsk.Tag -> repo.open(ResultsRequest(Way.TAG, ask.tag), taste)
            is DiscoverAsk.Site -> repo.open(ResultsRequest(Way.SITE, ask.sourceId), taste)
        }
    }

    BackHandler(enabled = open != null) { repo.close() }

    val linkingTitle by produceState<String?>(null, linkTarget) {
        value = linkTarget?.let { id -> withContext(Dispatchers.IO) { container.database.novelDao().getById(id)?.title } }
    }

    fun mark(j: JudgedNovel, touch: Touch) {
        menuFor = null
        repo.touch(j.novel.id, touch)
        container.appScope.launch {
            container.readTitles.add(
                listOf(ListedTitle(j.novel.title, j.novel.author.takeUnless { it == "Unknown Author" }.orEmpty())),
                if (touch == Touch.HIDDEN) ReadTitleRepository.HIDDEN else ReadTitleRepository.MANUAL
            )
        }
    }

    fun addOrTakeOut(j: JudgedNovel) {
        menuFor = null
        val takeOut = repo.touched.value[j.novel.id] == Touch.SAVED
        repo.touch(j.novel.id, if (takeOut) null else Touch.SAVED)
        onMessage(if (takeOut) "Taken out of your library" else "Added to Want to read")
        container.appScope.launch {
            val saved = container.libraryRepository.cacheSearchResult(j.found.toSave())
            container.database.novelDao().setLibraryState(saved.id, !takeOut, Shelves.PLAN_TO_READ, System.currentTimeMillis())
            if (!takeOut) container.libraryRepository.syncNovelDetails(saved.id)
        }
    }

    fun setPinnedOnly(on: Boolean) {
        scope.launch {
            container.preferencesStore.setPinnedOnly(on)
        }
    }
    // An open list is asked for again when other sites belong in it now. What they said a moment ago is still there.
    val sourceIds = remember(sources) { sources.map { it.meta.id } }
    LaunchedEffect(pins, sourceIds, taste != null) { if (taste != null) repo.pinsChanged(taste) }

    val actions = DiscoverActions(
        onLibrary = onOpenLibrary,
        onSubmit = ::submit,
        onBack = { repo.close() },
        onTaste = onOpenTaste,
        onForYou = { repo.close() },
        onWay = { w -> taste?.let { repo.open(ResultsRequest(w), it) } },
        onTags = { pickingTag = true },
        onOnlySites = { repo.showOnly(it) },
        onPinnedOnly = {
            val on = !pinnedOnly
            if (on && sources.none { it.meta.id in pinned }) choosingPins = true else setPinnedOnly(on)
        },
        onSources = onOpenSources,
        onOpen = { openFound(it.found) },
        onAdd = ::addOrTakeOut,
        onMore = { menuFor = it },
        onUndo = { j ->
            repo.touch(j.novel.id, null)
            container.appScope.launch { container.readTitles.removeTitle(j.novel.title) }
        },
        onRefresh = {
            taste?.let {
                if (open != null) repo.refreshResults(it) else {
                    repo.refreshPicks(it)
                    scope.launch { homeList.scrollToItem(0) }
                }
            }
        },
        onRetry = {
            taste?.let {
                val failed = (open?.problems ?: picks.problems).mapTo(HashSet()) { p -> p.sourceId }
                if (open != null) repo.refreshResults(it, failed) else repo.refreshPicks(it, failed)
            }
        },
        onNextPage = { taste?.let(repo::loadMore) },
        onSites = { showingSites = true },
        onClosest = {
            repo.shownResults = null
            sortAgain++
        },
        onOpenSite = { siteToCheck = it },
        onShowAll = {
            if (open?.request?.way == Way.SEARCH) repo.showHidden()
            else taste?.let { t -> open?.let { repo.open(it.request.copy(showAll = true), t) } }
        },
        onStopLinking = { repo.setLinkTarget(null) },
        onDismissLink = { link = null }
    )

    val current = shown?.takeIf { open != null && it.drawn.ticket == open.ticket }
    val ui = if (open == null) DiscoverUi(
        list = forYou.list,
        sites = sources.map { it.meta.id }.filter(SourceNames::isBuiltIn).map { it to names.getValue(it) },
        names = names,
        loading = if (forYou.list.novels.isEmpty() && (!picks.ready || forYou.from !== picks.found)) STARTING else picks.loading,
        problems = picks.problems,
        savedAt = picks.savedAt,
        touched = touched,
        tasteIsSet = taste == null || taste != TastePrefs(),
        linkingTitle = linkingTitle,
        link = link
    ) else DiscoverUi(
        way = open.request.way,
        text = if (open.request.way == Way.SITE) names[open.request.text] ?: SourceNames.of(open.request.text) else open.request.text,
        list = current?.list ?: ShownList(),
        sites = open.sites.map { it to (names[it] ?: SourceNames.of(it)) },
        names = names,
        loading = if (current?.list?.novels.isNullOrEmpty() && current?.from !== open.found) STARTING else open.loading,
        stillOut = open.loading,
        asking = open.asking,
        round = open.round,
        nextPage = open.nextPage,
        problems = open.problems,
        savedAt = open.savedAt,
        onlySites = open.request.onlySites,
        pinned = pinned,
        pinnedOnly = pinnedOnly,
        hasMore = open.hasMore,
        showAll = open.request.showAll,
        touched = touched,
        linkingTitle = linkingTitle,
        link = link,
        ticket = open.ticket
    )

    // Novels from a list are not saved yet, so the app-wide list of NSFW ones does not know them.
    val look = LocalContentLook.current
    val lookHere = remember(look, ui.list) { look.copy(nsfwIds = look.nsfwIds + ui.list.novels.filter { it.nsfw }.map { it.novel.id }) }
    CompositionLocalProvider(LocalContentLook provides lookHere) {
        DiscoverView(ui, actions, if (open == null) homeList else resultsList)

        menuFor?.let { j ->
            VellumSheet(j.novel.title, onDismiss = { menuFor = null }) {
                NovelMenuBody(j, onAdd = { addOrTakeOut(j) }, onRead = { mark(j, Touch.READ) }, onHide = { mark(j, Touch.HIDDEN) })
            }
        }
        if (pickingTag && taste != null) VellumSheet("Pick a tag", onDismiss = { pickingTag = false }) {
            TagPicker(first = taste.likedTags, selected = setOfNotNull(open?.request?.text?.takeIf { open.request.way == Way.TAG })) { tag ->
                pickingTag = false
                repo.open(ResultsRequest(Way.TAG, tag), taste)
            }
        }
        if (showingSites && open != null) VellumSheet("Sites", onDismiss = { showingSites = false }) {
            fun closing(then: () -> Unit): () -> Unit = { showingSites = false; then() }
            SitesBody(
                ui,
                onOnlySite = { id ->
                    closing { if (open.request.way == Way.SEARCH) actions.onOnlySites(setOf(id)) else taste?.let { repo.open(ResultsRequest(Way.SITE, id), it) } }()
                },
                onOpenSite = { closing { siteToCheck = it }() },
                onRetry = actions.onRetry,
                onAgain = actions.onRefresh,
                onShowHidden = closing(actions.onShowAll)
            )
        }
        if (choosingPins) VellumSheet("Pin your favourite sites", onDismiss = { choosingPins = false }) {
            PinPicker(
                sites = sources.map { it.meta.id to names.getValue(it.meta.id) },
                pinned = pinned,
                onPin = { id, on -> scope.launch { container.preferencesStore.setSourcesPinned(setOf(id), on) } },
                onDone = { choosingPins = false; setPinnedOnly(true) }
            )
        }
        siteToCheck?.let { p ->
            SourceBrowserDialog(
                url = p.url,
                sourceName = p.siteName,
                onRetry = {
                    siteToCheck = null
                    val failedLink = link as? LinkNote.Failed
                    when {
                        failedLink?.problem == p -> submit(failedLink.url)
                        taste == null -> Unit
                        open != null -> repo.refreshResults(taste, only = setOf(p.sourceId))
                        else -> repo.refreshPicks(taste, only = setOf(p.sourceId))
                    }
                },
                onDismiss = { siteToCheck = null }
            )
        }
    }
}
