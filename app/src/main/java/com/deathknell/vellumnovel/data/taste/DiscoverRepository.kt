package com.deathknell.vellumnovel.data.taste

import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.TastePrefs
import com.deathknell.vellumnovel.data.network.BrowserCheckRequiredException
import com.deathknell.vellumnovel.data.sources.DiscoverPage
import com.deathknell.vellumnovel.data.sources.DiscoverQuery
import com.deathknell.vellumnovel.data.sources.DiscoverSort
import com.deathknell.vellumnovel.data.sources.NovelSource
import com.deathknell.vellumnovel.data.sources.SourceNames
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Fetches what Discover shows and remembers it, also between starts of the app.
 * It asks a site one thing at a time, and nothing again while the last answer is still fresh.
 */
class DiscoverRepository(
    private val allSources: () -> List<NovelSource>,
    private val folder: File,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis
) {
    private val _picks = MutableStateFlow(PicksState())
    val picks: StateFlow<PicksState> = _picks.asStateFlow()

    private val _results = MutableStateFlow<ResultsState?>(null)
    /** The open list, or null on the front page. It lives here so it is still there after reading a novel. */
    val results: StateFlow<ResultsState?> = _results.asStateFlow()

    /** Novels the reader just marked or saved, so they stay in place with an undo until the next refresh. */
    private val _touched = MutableStateFlow<Map<String, Touch>>(emptyMap())
    val touched: StateFlow<Map<String, Touch>> = _touched.asStateFlow()

    enum class Touch { READ, HIDDEN, SAVED }

    /** The saved entry the reader is finding a source for, or null. */
    private val _linkTarget = MutableStateFlow<String?>(null)
    val linkTarget: StateFlow<String?> = _linkTarget.asStateFlow()

    fun setLinkTarget(novelId: String?) { _linkTarget.value = novelId }

    /** What the page showed last. It draws this first when the reader comes back, so the place in the list is kept. */
    @Volatile var shownPicks: Picks = Picks()
    @Volatile var shownResults: Pair<Int, ArrangedResults>? = null

    private var picksJob: Job? = null
    private var resultsJob: Job? = null
    private var lastTry = 0L
    private var lastWishes = ""
    private val tickets = AtomicInteger()
    private var savedPicks = SavedList()

    fun touch(novelId: String, what: Touch?) = _touched.update { if (what == null) it - novelId else it + (novelId to what) }

    // ---- For you and Hidden gems ----

    /** Shows the last picks at once and asks the sites only when these are a day old or the wishes changed. */
    fun openPicks(taste: TastePrefs) {
        if (picksJob?.isActive == true) return
        picksJob = scope.launch(Dispatchers.IO) {
            if (!_picks.value.ready) {
                read(PICKS_FILE)?.let { savedPicks = it }
                _picks.value = PicksState(found = savedPicks.found, savedAt = savedPicks.savedAt, ready = true)
            }
            val wishes = wishesOf(taste)
            val old = now() - savedPicks.savedAt > DAY && now() - lastTry > RETRY_AFTER
            val otherWishes = savedPicks.key != wishes && lastWishes != wishes
            if (old || otherWishes) fetchPicks(taste, only = null)
        }
    }

    /** By hand. With [only] it asks just that site again, after its check was done. */
    fun refreshPicks(taste: TastePrefs, only: String? = null) {
        if (picksJob?.isActive == true && _picks.value.loading) return
        _touched.value = emptyMap()
        picksJob = scope.launch(Dispatchers.IO) { fetchPicks(taste, only) }
    }

    private suspend fun fetchPicks(taste: TastePrefs, only: String?) {
        lastTry = now()
        lastWishes = wishesOf(taste)
        val turn = savedPicks.turn + 1
        val sites = allSources().filter { it.meta.id in SourceNames.BUILT_IN && (only == null || it.meta.id == only) }
        _picks.update { p -> p.copy(ready = true, loading = true, problems = if (only == null) emptyList() else p.problems.filter { it.sourceId != only }) }
        val fresh = ConcurrentHashMap<String, List<FoundNovel>>()
        try {
            coroutineScope {
                for (site in sites) launch {
                    val got = LinkedHashMap<String, FoundNovel>()
                    try {
                        for (q in picksQueries(taste, turn)) {
                            // The second question looks for gems. When only that one fails, the first answer still counts.
                            val page = try {
                                site.discover(q)
                            } catch (e: Exception) {
                                if (e is CancellationException || got.isEmpty()) throw e
                                break
                            }
                            wrap(site, page, q.page).forEach { got.putIfAbsent(it.novel.id, it) }
                        }
                        fresh[site.meta.id] = got.values.toList()
                        _picks.update { p ->
                            p.copy(found = p.found.filter { it.novel.sourceId != site.meta.id } + got.values)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        _picks.update { it.copy(problems = it.problems + problemOf(site, e)) }
                    }
                }
            }
            if (fresh.isNotEmpty()) {
                val at = if (only == null || savedPicks.savedAt == 0L) now() else savedPicks.savedAt
                savedPicks = SavedList(key = wishesOf(taste), savedAt = at, turn = turn, found = _picks.value.found)
                _picks.update { it.copy(savedAt = at) }
                write(PICKS_FILE, savedPicks)
            }
        } finally {
            _picks.update { it.copy(loading = false) }
        }
    }

    /** Two questions a site: the best with any liked tag, then deeper in the list for a pair of tags that changes every time. */
    internal fun picksQueries(taste: TastePrefs, turn: Int): List<DiscoverQuery> {
        val base = DiscoverQuery(
            sort = DiscoverSort.TOP_RATED,
            completedOnly = taste.completedOnly,
            anyTags = taste.likedTags,
            withoutTags = unwanted(taste),
            minChapters = taste.minChapters
        )
        val liked = taste.likedTags
        val pair = if (liked.size < 3) liked else {
            val a = turn % liked.size
            val b = (a + 1 + (turn / liked.size) % (liked.size - 1)) % liked.size
            listOf(liked[a], liked[b])
        }
        return listOf(base, base.copy(page = 2 + turn % 2, anyTags = pair))
    }

    private fun unwanted(taste: TastePrefs): List<String> = buildList {
        addAll(taste.avoidedTags)
        if (taste.maleLeadOnly) add("female lead")
        if (taste.hideHistorical) add("historical")
        if (taste.hideMachineTranslated) add("mtl")
    }

    private fun wishesOf(t: TastePrefs) =
        listOf(t.completedOnly, t.maleLeadOnly, t.hideHistorical, t.hideMachineTranslated, t.minChapters, t.likedTags.sorted(), t.avoidedTags.sorted()).joinToString("|")

    // ---- Search and lists ----

    /** The sites a request asks: every built-in one, and in a search also the reader's own. */
    fun sitesFor(request: ResultsRequest): List<NovelSource> {
        val chosen = request.filters.sites
        val all = allSources()
        return when {
            request.kind == RequestKind.PICKS || request.kind == RequestKind.GEMS -> emptyList()
            // A search asks everyone once. Choosing a site afterwards only sorts what is already here.
            request.kind == RequestKind.SEARCH -> all.filter { it.meta.id in SourceNames.BUILT_IN || it.meta.id.startsWith("ext_") }
            chosen.isNotEmpty() -> all.filter { it.meta.id in chosen }
            else -> all.filter { it.meta.id in SourceNames.BUILT_IN }
        }
    }

    fun open(request: ResultsRequest, taste: TastePrefs) {
        resultsJob?.cancel()
        _touched.value = emptyMap()
        val sites = sitesFor(request)
        val ticket = tickets.incrementAndGet()
        _results.value = ResultsState(request, loading = sites.mapTo(HashSet()) { it.meta.id }, sites = sites.map { it.meta.id }, ticket = ticket)
        if (sites.isEmpty()) return
        resultsJob = scope.launch(Dispatchers.IO) {
            val key = keyOf(request, taste)
            val saved = memory[key] ?: read(fileOf(key))?.takeIf { it.key == key }?.also { memory[key] = it }
            if (saved != null) {
                _results.update { s ->
                    s?.takeIf { it.ticket == ticket }?.copy(
                        found = saved.found, pages = saved.pages, finished = saved.finished.toSet(), savedAt = saved.savedAt, loading = emptySet()
                    ) ?: s
                }
                if (now() - saved.savedAt < LIST_FRESH) {
                    val missing = sites.filter { it.meta.id !in saved.pages }
                    if (missing.isNotEmpty()) load(ticket, request, taste, missing, firstPage = true)
                    return@launch
                }
            }
            load(ticket, request, taste, sites, firstPage = true)
        }
    }

    /** Asks every site of the open list again from the first page. With [only], just that one. */
    fun refreshResults(taste: TastePrefs, only: String? = null) {
        val s = _results.value ?: return
        if (s.isLoading) return
        if (only == null) _touched.value = emptyMap()
        val sites = sitesFor(s.request).filter { only == null || it.meta.id == only }
        if (sites.isEmpty()) return
        resultsJob = scope.launch(Dispatchers.IO) { load(s.ticket, s.request, taste, sites, firstPage = true) }
    }

    fun loadMore(taste: TastePrefs) {
        val s = _results.value ?: return
        if (s.isLoading || !s.hasMore) return
        val stopped = s.problems.mapTo(HashSet()) { it.sourceId }
        val sites = sitesFor(s.request).filter { it.meta.id !in s.finished && it.meta.id !in stopped }
        resultsJob = scope.launch(Dispatchers.IO) { load(s.ticket, s.request, taste, sites, firstPage = false) }
    }

    fun setFilters(filters: ResultFilters, taste: TastePrefs) {
        val s = _results.value ?: return
        val next = s.request.copy(filters = filters)
        val askAgain = s.request.kind == RequestKind.BROWSE && keyOf(next, taste) != keyOf(s.request, taste)
        if (askAgain) open(next, taste) else _results.update { if (it?.ticket == s.ticket) it.copy(request = next) else it }
    }

    fun close() {
        resultsJob?.cancel()
        _touched.value = emptyMap()
        _results.value = null
    }

    private suspend fun load(ticket: Int, request: ResultsRequest, taste: TastePrefs, sites: List<NovelSource>, firstPage: Boolean) {
        fun change(block: (ResultsState) -> ResultsState) =
            _results.update { s -> if (s != null && s.ticket == ticket) block(s) else s }

        val ids = sites.mapTo(HashSet()) { it.meta.id }
        change { s -> s.copy(loading = ids, problems = s.problems.filter { it.sourceId !in ids }) }
        val answered = AtomicBoolean(false)
        try {
            coroutineScope {
                for (site in sites) launch {
                    val id = site.meta.id
                    val page = if (firstPage) 1 else (_results.value?.pages?.get(id) ?: 0) + 1
                    try {
                        val got = ask(site, request, taste, page)
                        answered.set(true)
                        change { s ->
                            val others = if (firstPage) s.found.filter { it.novel.sourceId != id } else s.found
                            val known = others.mapTo(HashSet()) { it.novel.id }
                            val new = wrap(site, got, page).filter { it.novel.id !in known }
                            // A list that repeats itself has no next page, whatever it says.
                            val ends = !got.hasMore || new.isEmpty()
                            s.copy(
                                found = others + new,
                                pages = s.pages + (id to page),
                                finished = if (ends) s.finished + id else s.finished - id,
                                loading = s.loading - id
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        change { it.copy(problems = it.problems + problemOf(site, e), loading = it.loading - id) }
                    }
                }
            }
        } finally {
            change { it.copy(loading = emptySet()) }
        }
        if (answered.get()) {
            if (firstPage) change { it.copy(savedAt = now()) }
            _results.value?.takeIf { it.ticket == ticket }?.let { s ->
                val key = keyOf(request, taste)
                val list = SavedList(key = key, savedAt = s.savedAt, found = s.found, pages = s.pages, finished = s.finished.toList())
                memory[key] = list
                write(fileOf(key), list)
                tidy()
            }
        }
    }

    private suspend fun ask(site: NovelSource, request: ResultsRequest, taste: TastePrefs, page: Int): DiscoverPage {
        val f = request.filters
        if (request.kind == RequestKind.SEARCH) {
            val list = site.search(request.text, page)
            return DiscoverPage(list, hasMore = list.size >= 8)
        }
        if (site.meta.id !in SourceNames.BUILT_IN && f.withTags.isNotEmpty()) {
            // The reader's own sources know no wishes. They may have a genre of that name, and else the word is searched.
            val tag = f.withTags.first()
            val genre = site.meta.genreTags.firstOrNull { TagWords.same(it.label, tag) }
            return if (genre != null) DiscoverPage(site.browseFiltered(page, null, genre.value), setOf("tags"))
            else DiscoverPage(site.search(tag, page))
        }
        return site.discover(
            DiscoverQuery(
                page = page,
                sort = f.sort.asked,
                completedOnly = f.completedOnly,
                anyTags = f.withTags,
                withoutTags = (f.withoutTags + if (f.useTaste) unwanted(taste) else emptyList()).distinct(),
                minChapters = f.minChapters
            )
        )
    }

    // ---- Links ----

    sealed interface LinkAnswer {
        data class Novel(val found: FoundNovel) : LinkAnswer
        data class Failed(val problem: SiteProblem) : LinkAnswer
        data object Nothing : LinkAnswer
    }

    /** Finds the novel behind a pasted or shared link on the source with [sourceId]. */
    suspend fun openLink(sourceId: String, url: String): LinkAnswer = withContext(Dispatchers.IO) {
        val site = allSources().firstOrNull { it.meta.id == sourceId } ?: return@withContext LinkAnswer.Nothing
        try {
            val scribble = scribbleLink.find(url)?.groupValues?.get(1)
            val novel = if (sourceId == "scribblehub" && scribble != null) {
                val stub = NovelEntity(
                    id = "sh_$scribble", sourceId = sourceId, externalId = scribble, title = "",
                    status = "", sourceUrl = "https://www.scribblehub.com/series/$scribble/-/"
                )
                site.loadDetails(stub).novel.takeIf { it.title.isNotBlank() }
            } else {
                site.search(url.trim(), 1).firstOrNull()
            }
            if (novel == null) LinkAnswer.Nothing else LinkAnswer.Novel(FoundNovel(novel, site.isMature(novel)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LinkAnswer.Failed(problemOf(site, e))
        }
    }

    private fun wrap(site: NovelSource, page: DiscoverPage, number: Int): List<FoundNovel> =
        page.novels.mapIndexed { i, n ->
            FoundNovel(
                novel = if (n.synopsis.length > SYNOPSIS) n.copy(synopsis = n.synopsis.take(SYNOPSIS)) else n,
                mature = site.isMature(n),
                applied = page.applied,
                rank = (number - 1) * PAGE + i + 1
            )
        }

    // ---- What is remembered ----

    @Serializable
    private data class SavedList(
        val key: String = "",
        val savedAt: Long = 0L,
        val turn: Int = 0,
        val found: List<FoundNovel> = emptyList(),
        val pages: Map<String, Int> = emptyMap(),
        val finished: List<String> = emptyList()
    )

    private val json = Json { ignoreUnknownKeys = true }

    private val memory: MutableMap<String, SavedList> = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, SavedList>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SavedList>) = size > KEEP_LISTS
        }
    )

    /** Everything that changes what a site would answer. */
    private fun keyOf(r: ResultsRequest, taste: TastePrefs): String {
        val f = r.filters
        return if (r.kind == RequestKind.SEARCH) "search|" + r.text.trim().lowercase()
        else listOf(
            r.kind, f.sites.sorted(), f.completedOnly, f.minChapters, f.sort.asked, f.withTags, f.withoutTags,
            if (f.useTaste) unwanted(taste) else ""
        ).joinToString("|")
    }

    private fun fileOf(key: String) = "list_" + Integer.toHexString(key.hashCode()) + ".json"

    private fun read(name: String): SavedList? =
        runCatching { json.decodeFromString<SavedList>(File(folder, name).readText()) }.getOrNull()

    private fun write(name: String, list: SavedList) {
        runCatching {
            folder.mkdirs()
            // Written beside the old file first, so a phone that dies halfway keeps the old picks.
            val half = File(folder, "$name.part")
            half.writeText(json.encodeToString(list))
            half.renameTo(File(folder, name))
        }
    }

    private fun tidy() {
        runCatching {
            folder.listFiles { f -> f.name.startsWith("list_") }.orEmpty()
                .sortedByDescending { it.lastModified() }.drop(KEEP_LISTS).forEach { it.delete() }
        }
    }

    companion object {
        private const val PICKS_FILE = "picks.json"
        private const val DAY = 24 * 3_600_000L
        private const val LIST_FRESH = 6 * 3_600_000L
        private const val RETRY_AFTER = 10 * 60_000L
        private const val KEEP_LISTS = 12
        private const val PAGE = 20
        private const val SYNOPSIS = 700
        private val scribbleLink = Regex("scribblehub\\.com/(?:series|read)/(\\d+)", RegexOption.IGNORE_CASE)

        private fun problemOf(site: NovelSource, e: Exception): SiteProblem {
            val id = site.meta.id
            val name = if (id in SourceNames.BUILT_IN) SourceNames.of(id) else site.meta.displayName
            val causes = generateSequence<Throwable>(e) { it.cause }.take(5).toList()
            val message = e.message.orEmpty()
            val kind = when {
                causes.any { it is BrowserCheckRequiredException } -> ProblemKind.CHECK
                causes.any { it is UnknownHostException || it is ConnectException || it is NoRouteToHostException || it is SocketTimeoutException || it is SocketException } -> ProblemKind.OFFLINE
                message.startsWith("HTTP 429") || message.startsWith("HTTP 5") -> ProblemKind.BUSY
                else -> ProblemKind.OTHER
            }
            val url = causes.filterIsInstance<BrowserCheckRequiredException>().firstOrNull()?.targetUrl.orEmpty()
            return SiteProblem(id, name, kind, url.ifBlank { site.meta.webUrl })
        }
    }
}
