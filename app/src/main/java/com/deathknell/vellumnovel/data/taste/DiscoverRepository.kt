package com.deathknell.vellumnovel.data.taste

import com.deathknell.vellumnovel.data.local.LeadWish
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.TastePrefs
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.sources.DiscoverPage
import com.deathknell.vellumnovel.data.sources.DiscoverQuery
import com.deathknell.vellumnovel.data.sources.DiscoverSort
import com.deathknell.vellumnovel.data.sources.NovelSource
import com.deathknell.vellumnovel.data.sources.Pins
import com.deathknell.vellumnovel.data.sources.SourceNames
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.net.SocketTimeoutException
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
    /** Finds a source also when it is switched off, for links the reader opens on purpose. */
    private val byId: (String) -> NovelSource? = { id -> allSources().firstOrNull { it.meta.id == id } },
    private val siteTimeout: Long = 40_000L,
    private val pins: () -> Pins = { Pins() },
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
    @Volatile var shownPicks: DrawnList = DrawnList()
    @Volatile var shownResults: DrawnList? = null

    private var picksJob: Job? = null
    private var resultsJob: Job? = null
    private var lastTry = 0L
    private var lastWishes = ""
    private val tickets = AtomicInteger()
    private var savedPicks = SavedList()

    fun touch(novelId: String, what: Touch?) = _touched.update { if (what == null) it - novelId else it + (novelId to what) }

    // ---- For you ----

    /** Shows the last picks at once and asks the sites only when these are a day old or the wishes changed. */
    fun openPicks(taste: TastePrefs) {
        val before = picksJob?.takeIf { it.isActive }
        // A look that is under way goes on, unless the reader changed My taste meanwhile.
        if (before != null && (lastWishes.isEmpty() || lastWishes == wishesOf(taste))) return
        picksJob = scope.launch(Dispatchers.IO) {
            before?.cancelAndJoin()
            if (!_picks.value.ready) {
                read(PICKS_FILE)?.let { savedPicks = it }
                _picks.value = PicksState(found = savedPicks.found, savedAt = savedPicks.savedAt, ready = true)
            }
            val wishes = wishesOf(taste)
            val old = now() - savedPicks.savedAt > DAY && now() - lastTry > RETRY_AFTER
            val otherWishes = savedPicks.key != wishes && lastWishes != wishes
            val newSite = picksSites().any { it.meta.id !in savedPicks.pages } && now() - lastTry > RETRY_AFTER
            if (old || otherWishes || newSite) fetchPicks(taste, only = null)
        }
    }

    /** By hand. With [only] it asks just those sites again, after a check was done or a site gave no answer. */
    fun refreshPicks(taste: TastePrefs, only: Set<String>? = null) {
        if (picksJob?.isActive == true && _picks.value.loading.isNotEmpty()) return
        _touched.value = emptyMap()
        picksJob = scope.launch(Dispatchers.IO) { fetchPicks(taste, only) }
    }

    /** The built-in sites that are switched on. The reader's own sources know no wishes. */
    private fun picksSites() = allSources().filter { it.meta.id in SourceNames.PICKS }

    private suspend fun fetchPicks(taste: TastePrefs, only: Set<String>?) {
        lastTry = now()
        lastWishes = wishesOf(taste)
        val turn = savedPicks.turn + 1
        val on = picksSites()
        val sites = on.filter { only == null || it.meta.id in only }
        val onIds = on.map { it.meta.id }
        _picks.update { p ->
            p.copy(
                found = p.found.filter { it.novel.sourceId in onIds }, ready = true, loading = sites.mapTo(HashSet()) { it.meta.id }, sites = onIds,
                problems = if (only == null) emptyList() else p.problems.filter { it.sourceId !in only }
            )
        }
        val fresh = ConcurrentHashMap<String, List<FoundNovel>>()
        try {
            coroutineScope {
                for (site in sites) launch {
                    val got = LinkedHashMap<String, FoundNovel>()
                    try {
                        for (q in picksQueries(taste, turn)) {
                            // The second question looks deeper. When only that one fails, the first answer still counts.
                            val page = try {
                                inTime { site.discover(q) }
                            } catch (e: Exception) {
                                if (e is CancellationException || got.isEmpty()) throw e
                                break
                            }
                            wrap(site, page, q.page).forEach { got.putIfAbsent(it.novel.id, it) }
                        }
                        fresh[site.meta.id] = got.values.toList()
                        _picks.update { p ->
                            p.copy(found = p.found.filter { it.novel.sourceId != site.meta.id } + got.values, loading = p.loading - site.meta.id)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        _picks.update { it.copy(problems = it.problems + problemOf(site, e), loading = it.loading - site.meta.id) }
                    }
                }
            }
            if (fresh.isNotEmpty()) {
                val at = if (only == null || savedPicks.savedAt == 0L) now() else savedPicks.savedAt
                savedPicks = SavedList(key = wishesOf(taste), savedAt = at, turn = turn, found = _picks.value.found, pages = onIds.associateWith { 1 })
                write(PICKS_FILE, savedPicks)
                _picks.update { it.copy(savedAt = at) }
            }
        } finally {
            _picks.update { it.copy(loading = emptySet()) }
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
        when (taste.lead) {
            LeadWish.ANY -> Unit
            LeadWish.MALE -> add("female lead")
            LeadWish.FEMALE -> add("male lead")
        }
        if (taste.hideMachineTranslated) add("mtl")
    }

    private fun wishesOf(t: TastePrefs) =
        listOf(t.completedOnly, t.lead, t.hideMachineTranslated, t.minChapters, t.likedTags.sorted(), t.avoidedTags.sorted()).joinToString("|")

    // ---- Search and lists ----

    /**
     * The sources a request asks: every switched-on one that can answer it, the reader's own included. However many
     * those are, [load] asks only a few at a time and shows each answer as it comes.
     */
    private fun sitesFor(request: ResultsRequest): List<NovelSource> {
        val pins = pins()
        fun isOwn(s: NovelSource) = s.meta.id.startsWith("ext_")
        return when (request.way) {
            Way.SITE -> allSources().filter { it.meta.id == request.text }
            Way.SEARCH -> lateLast(pins.choose(allSources().filter { SourceNames.isBuiltIn(it.meta.id) || isOwn(it) }))
            // An added source can only tell for the tags its site lists. Without one it would send just anything.
            Way.TAG -> lateLast(pins.choose(allSources().filter { s ->
                s.meta.id in SourceNames.BUILT_IN || (isOwn(s) && s.meta.genreTags.any { it.label.equals(request.text, ignoreCase = true) })
            }))
            Way.POPULAR, Way.NEW -> lateLast(pins.choose(allSources().filter { it.meta.id in SourceNames.PICKS || isOwn(it) }))
            // Only the built-in ones know which novels are finished.
            else -> pins.choose(picksSites())
        }
    }

    /** What went wrong last, by kind of list and site. Kept while the app runs. */
    private val troubles = ConcurrentHashMap<String, Pair<Long, SiteProblem>>()

    /** Sites that gave no answer a moment ago wait behind the others, so they hold nobody up. */
    private fun lateLast(sites: List<NovelSource>): List<NovelSource> {
        val late = troubles.values.mapTo(HashSet()) { it.second.sourceId }
        return if (late.isEmpty()) sites else sites.partition { it.meta.id !in late }.let { (quick, slow) -> quick + slow }
    }

    fun open(request: ResultsRequest, taste: TastePrefs) {
        resultsJob?.cancel()
        _touched.value = emptyMap()
        val sites = sitesFor(request)
        val ticket = tickets.incrementAndGet()
        val ids = sites.mapTo(HashSet()) { it.meta.id }
        _results.value = ResultsState(request, loading = ids, round = ids, sites = sites.map { it.meta.id }, ticket = ticket)
        if (sites.isEmpty()) return
        resultsJob = scope.launch(Dispatchers.IO) {
            val key = keyOf(request, taste)
            // The list may be from a time when other sources were asked too.
            val asked = sites.mapTo(HashSet()) { it.meta.id }
            val saved = (memory[key] ?: read(fileOf(key))?.takeIf { it.key == key })
                ?.let { s -> s.copy(found = s.found.filter { it.novel.sourceId in asked }, pages = s.pages.filterKeys { it in asked }, finished = s.finished.filter { it in asked }) }
            if (saved != null) {
                _results.update { s ->
                    s?.takeIf { it.ticket == ticket }?.copy(
                        found = saved.found, pages = saved.pages, finished = saved.finished.toSet(), savedAt = saved.savedAt, loading = emptySet()
                    ) ?: s
                }
                if (now() - saved.savedAt < LIST_FRESH) {
                    // A site that failed minutes ago is not asked again by itself. The page says so and has a button for it.
                    val failed = sites.mapNotNull { s -> troubles["${request.way}|${s.meta.id}"]?.takeIf { s.meta.id !in saved.pages && now() - it.first < RETRY_AFTER }?.second }
                    val known = failed.mapTo(HashSet()) { it.sourceId }
                    _results.update { s -> s?.takeIf { it.ticket == ticket }?.copy(problems = failed) ?: s }
                    val missing = sites.filter { it.meta.id !in saved.pages && it.meta.id !in known }
                    if (missing.isNotEmpty()) load(ticket, request, taste, missing, firstPage = true)
                    return@launch
                }
            }
            load(ticket, request, taste, sites, firstPage = true)
        }
    }

    /** Opens the shown list again when the pins say that other sites belong in it. */
    fun pinsChanged(taste: TastePrefs) {
        val shown = _results.value ?: return
        if (sitesFor(shown.request).mapTo(HashSet()) { it.meta.id } != shown.sites.toSet()) open(shown.request.copy(onlySites = emptySet()), taste)
    }

    /** Asks every site of the open list again from the first page. With [only], just those. */
    fun refreshResults(taste: TastePrefs, only: Set<String>? = null) {
        val s = _results.value ?: return
        if (s.isLoading) return
        if (only == null) _touched.value = emptyMap()
        val sites = sitesFor(s.request).filter { only == null || it.meta.id in only }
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

    /** Search only: shows one site's hits, or everyone's. Nothing is asked again. */
    fun showOnly(sites: Set<String>) = _results.update { it?.copy(request = it.request.copy(onlySites = sites)) }

    /** Search only: shows also what "Never show" hides. The sites gave those novels already, so nothing is asked again. */
    fun showHidden() = _results.update { it?.copy(request = it.request.copy(showAll = true)) }

    fun close() {
        _linkTarget.value = null
        resultsJob?.cancel()
        _touched.value = emptyMap()
        _results.value = null
    }

    private suspend fun load(ticket: Int, request: ResultsRequest, taste: TastePrefs, sites: List<NovelSource>, firstPage: Boolean) {
        // What this list came to, also after the reader went on to another one.
        val last = java.util.concurrent.atomic.AtomicReference<ResultsState?>(null)
        fun change(block: (ResultsState) -> ResultsState) =
            _results.update { s -> if (s != null && s.ticket == ticket) block(s).also(last::set) else s }
        val crowd = request.way != Way.SEARCH && request.way != Way.SITE && sites.size > CROWD

        val ids = sites.mapTo(HashSet()) { it.meta.id }
        change { s -> s.copy(loading = ids, asking = emptySet(), round = ids, nextPage = !firstPage, problems = s.problems.filter { it.sourceId !in ids }) }
        val answered = AtomicBoolean(false)
        // A plugin has an engine of its own, and a phone can't run a hundred of them together.
        val gate = Semaphore(PLUGINS_AT_ONCE)
        try {
            coroutineScope {
                for (site in sites) launch {
                    val id = site.meta.id
                    val page = if (firstPage) 1 else (_results.value?.pages?.get(id) ?: 0) + 1
                    suspend fun answer(): DiscoverPage {
                        change { it.copy(asking = it.asking + id) }
                        return inTime(if (crowd) minOf(siteTimeout, CROWD_TIMEOUT) else siteTimeout) { ask(site, request, taste, page) }
                    }
                    try {
                        val got = if (id.startsWith("ext_")) gate.withPermit { answer() } else answer()
                        answered.set(true)
                        troubles.remove("${request.way}|$id")
                        change { s ->
                            val others = if (firstPage) s.found.filter { it.novel.sourceId != id } else s.found
                            val known = others.mapTo(HashSet()) { it.novel.id }
                            // Some sites send a whole catalog at once. Among a hundred others the top of it is enough.
                            val new = wrap(site, got, page).filter { it.novel.id !in known }.let { if (crowd) it.take(CROWD_EACH) else it }
                            // A list that repeats itself has no next page, whatever it says.
                            val ends = !got.hasMore || (got.novels.isNotEmpty() && new.isEmpty())
                            s.copy(
                                found = others + new,
                                pages = s.pages + (id to page),
                                finished = if (ends) s.finished + id else s.finished - id,
                                loading = s.loading - id,
                                asking = s.asking - id
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val p = problemOf(site, e)
                        // Without a connection no site is to blame.
                        if (p.kind != ProblemKind.OFFLINE) troubles["${request.way}|$id"] = now() to p
                        change { it.copy(problems = it.problems + p, loading = it.loading - id, asking = it.asking - id) }
                    }
                }
            }
        } finally {
            change { it.copy(loading = emptySet(), asking = emptySet()) }
            if (answered.get()) {
                if (firstPage) change { it.copy(savedAt = now()) }
                // Also when the reader left halfway: the next look goes on with the sites that were not asked yet.
                last.get()?.let { s ->
                    val key = keyOf(request, taste)
                    val list = SavedList(key = key, savedAt = if (firstPage || s.savedAt == 0L) now() else s.savedAt, found = s.found, pages = s.pages, finished = s.finished.toList())
                    memory[key] = list
                    write(fileOf(key), list)
                    tidy()
                }
            }
        }
    }

    private suspend fun ask(site: NovelSource, request: ResultsRequest, taste: TastePrefs, page: Int): DiscoverPage {
        if (request.way == Way.SEARCH) {
            val list = site.search(request.text, page)
            return DiscoverPage(list, hasMore = list.size >= 8)
        }
        val wishes = DiscoverPicker.wishesFor(request, taste)
        return site.discover(
            DiscoverQuery(
                page = page,
                sort = request.way.sort,
                completedOnly = wishes.completedOnly,
                anyTags = if (request.way == Way.TAG) listOf(request.text) else emptyList(),
                withoutTags = if (request.followsTaste) unwanted(taste) else emptyList(),
                minChapters = wishes.minChapters
            )
        )
    }

    /** One slow site may not keep the page waiting for ever. */
    private suspend fun <T : Any> inTime(longest: Long = siteTimeout, block: suspend () -> T): T =
        withTimeoutOrNull(longest) { block() } ?: throw SocketTimeoutException()

    // ---- Links ----

    sealed interface LinkAnswer {
        data class Novel(val found: FoundNovel) : LinkAnswer
        data class Failed(val problem: SiteProblem) : LinkAnswer
        data object Nothing : LinkAnswer
    }

    /** Finds the novel behind a pasted or shared link on the source with [sourceId]. */
    suspend fun openLink(sourceId: String, url: String): LinkAnswer = withContext(Dispatchers.IO) {
        val site = byId(sourceId) ?: return@withContext LinkAnswer.Nothing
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
                rank = (number - 1) * PAGE + i + 1,
                page = number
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
    private fun keyOf(r: ResultsRequest, taste: TastePrefs): String =
        listOf(r.way, r.text.trim().lowercase(), if (r.followsTaste) wishesOf(taste) else "all").joinToString("|")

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
        private const val PLUGINS_AT_ONCE = 5
        /** More sites than this in one list, and each gets less time and fewer places. */
        private const val CROWD = 12
        private const val CROWD_TIMEOUT = 25_000L
        private const val CROWD_EACH = 30
        private const val SYNOPSIS = 700
        private val scribbleLink = Regex("scribblehub\\.com/(?:series|read)/(\\d+)", RegexOption.IGNORE_CASE)

        private fun problemOf(site: NovelSource, e: Exception): SiteProblem {
            val id = site.meta.id
            val name = if (SourceNames.isBuiltIn(id)) SourceNames.of(id) else site.meta.displayName
            val check = PlainError.siteCheck(e)
            val kind = when {
                check != null -> ProblemKind.CHECK
                PlainError.kind(e) == PlainError.Kind.OFFLINE -> ProblemKind.OFFLINE
                else -> ProblemKind.OTHER
            }
            return SiteProblem(id, name, kind, check?.targetUrl.orEmpty().ifBlank { site.meta.webUrl }, why = PlainError.of(e))
        }
    }
}
