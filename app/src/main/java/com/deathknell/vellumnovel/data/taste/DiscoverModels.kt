package com.deathknell.vellumnovel.data.taste

import com.deathknell.vellumnovel.data.local.LeadWish
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.TastePrefs
import com.deathknell.vellumnovel.data.sources.DiscoverSort
import com.deathknell.vellumnovel.data.sources.Pins
import com.deathknell.vellumnovel.data.sources.SourceNames
import kotlinx.serialization.Serializable

/** What another page asks Discover to show. */
sealed interface DiscoverAsk {
    /** With [linkFor] the reader is finding a source for that saved novel. */
    data class Search(val words: String, val linkFor: String? = null) : DiscoverAsk
    data class Tag(val tag: String) : DiscoverAsk
    data class Site(val sourceId: String) : DiscoverAsk
}

/** A novel from a site's list, with what is known about how it got there. */
@Serializable
data class FoundNovel(
    val novel: NovelEntity,
    /** The site's own mature mark, null when the list does not show it. */
    val mature: Boolean? = null,
    /** The wishes the site itself took care of, see DiscoverPage. */
    val applied: Set<String> = emptySet(),
    /** Place in the site's list, 1 is the top. */
    val rank: Int = 0,
    /** The page it came with. A later page always goes below the earlier ones, so nothing jumps. */
    val page: Int = 1
) {
    /** Only what the site says. Some lists do not show it and fill in a stand-in, which is no answer. */
    val completed: Boolean?
        get() {
            if ("completed" in applied) return true
            val status = novel.status.trim().lowercase()
            val saysDone = status.startsWith("complete") || status == "finished"
            return when (novel.sourceId) {
                "royalroad", "scribblehub" -> if (status.isEmpty()) null else saysDone
                "rss_serial", "opds" -> null
                else -> if (saysDone) true else if (status.isEmpty() || status == "ongoing") null else false
            }
        }

    val facts: NovelFacts
        get() = NovelFacts(
            novel.title, novel.synopsis, novel.tags, completed, novel.totalChapters, novel.rating,
            siteOfOriginals = novel.sourceId == "royalroad"
        )

    /** The novel as it is saved, with "Completed" when the site said so by listing it there. */
    fun toSave(): NovelEntity = if (completed == true && novel.status != "Completed") novel.copy(status = "Completed") else novel

    val looksNsfw: Boolean
        get() = mature ?: (TagWords.ADULT in TagWords.meaningsOf(novel.tags))
}

enum class ProblemKind { CHECK, OFFLINE, OTHER }

/** A site that gave no answer. The other sites' novels are still shown. */
data class SiteProblem(val sourceId: String, val siteName: String, val kind: ProblemKind, val url: String = "")

data class PicksState(
    val found: List<FoundNovel> = emptyList(),
    val savedAt: Long = 0L,
    /** False until the last picks were read from the phone. */
    val ready: Boolean = false,
    /** Sites that have not answered yet. */
    val loading: Set<String> = emptySet(),
    val problems: List<SiteProblem> = emptyList(),
    val sites: List<String> = emptyList()
) {
    /** What the pinned sites found. Everything, when the reader wants all sites or pinned none that For you asks. */
    fun of(pins: Pins): PicksState {
        if (!pins.only || SourceNames.PICKS.none { it in pins.ids }) return this
        return copy(
            found = found.filter { it.novel.sourceId in pins.ids }, loading = loading.filterTo(HashSet()) { it in pins.ids },
            problems = problems.filter { it.sourceId in pins.ids }, sites = sites.filter { it in pins.ids }
        )
    }
}

/** The ways into the sites' novels. "For you" is not one of them: it is the page itself. */
enum class Way(val label: String, val sort: DiscoverSort) {
    POPULAR("Popular", DiscoverSort.POPULAR),
    NEW("New", DiscoverSort.NEWEST),
    FINISHED("Finished", DiscoverSort.POPULAR),
    TAG("By tag", DiscoverSort.TOP_RATED),
    SITE("One site", DiscoverSort.POPULAR),
    SEARCH("Search", DiscoverSort.POPULAR)
}

data class ResultsRequest(
    val way: Way,
    /** The words to look for, the tag or the site's id. */
    val text: String = "",
    /** Search only: show just these sites. Empty means every one. */
    val onlySites: Set<String> = emptySet(),
    /** Show also what My taste leaves out. */
    val showAll: Boolean = false
) {
    val followsTaste: Boolean get() = way != Way.SEARCH && !showAll
}

data class ResultsState(
    val request: ResultsRequest,
    val found: List<FoundNovel> = emptyList(),
    /** Last page asked for, by site. */
    val pages: Map<String, Int> = emptyMap(),
    /** Sites with nothing more to give. */
    val finished: Set<String> = emptySet(),
    val loading: Set<String> = emptySet(),
    val problems: List<SiteProblem> = emptyList(),
    val savedAt: Long = 0L,
    val sites: List<String> = emptyList(),
    /** Tells this list from an earlier one, whose late answers no longer count. */
    val ticket: Int = 0
) {
    val isLoading: Boolean get() = loading.isNotEmpty()
    val hasMore: Boolean get() = sites.any { it !in finished && problems.none { p -> p.sourceId == it } }
}

/** What the reader already knows, by title and by id. */
data class KnownNovels(
    val read: TitleIndex = TitleIndex(),
    val libraryIds: Set<String> = emptySet(),
    val library: TitleIndex = TitleIndex(),
    val hideNsfw: Boolean = false,
    /** What the app already knows about saved novels: id to NSFW or not. */
    val nsfwById: Map<String, Boolean> = emptyMap()
) {
    fun isInLibrary(n: NovelEntity) = n.id in libraryIds || n.title in library
    fun isNsfw(f: FoundNovel) = nsfwById[f.novel.id] ?: f.looksNsfw
}

data class JudgedNovel(
    val found: FoundNovel,
    val verdict: TasteVerdict,
    val alreadyRead: Boolean = false,
    val inLibrary: Boolean = false,
    val nsfw: Boolean = false
) {
    val novel: NovelEntity get() = found.novel
}

/** A list as the page shows it. */
data class ShownList(
    val novels: List<JudgedNovel> = emptyList(),
    val leftOut: Map<DropReason, Int> = emptyMap(),
    /** How many each site found, before the reader picks one of them. */
    val perSite: Map<String, Int> = emptyMap()
) {
    /** Left out because of My taste, so one tap can bring them back. NSFW novels are their own choice. */
    val leftOutByTaste: Int get() = leftOut.entries.sumOf { (r, n) -> if (r == DropReason.NSFW || r == DropReason.MISSING_TAG) 0 else n }
}

/** Turns what the sites gave into what the page shows. No network and no Android, so it can be tested. */
object DiscoverPicker {
    const val FOR_YOU_SIZE = 60

    /** [keep] are novels the reader just did something with. They stay in place until the next refresh. */
    private fun judge(f: FoundNovel, prefs: TastePrefs, known: KnownNovels, keep: Set<String>): JudgedNovel {
        val read = f.novel.title in known.read
        val inLibrary = known.isInLibrary(f.novel)
        val nsfw = known.isNsfw(f)
        fun drop(r: DropReason) = JudgedNovel(f, TasteVerdict(Fit.DROP, r), read, inLibrary, nsfw)
        if (known.hideNsfw && nsfw) return drop(DropReason.NSFW)
        if (f.novel.id !in keep) {
            if (prefs.hideAlreadyRead && read) return drop(DropReason.ALREADY_READ)
            if (prefs.hideInLibrary && inLibrary) return drop(DropReason.IN_LIBRARY)
        }
        return JudgedNovel(f, TasteEngine.judge(f.facts, prefs), read, inLibrary, nsfw)
    }

    fun forYou(found: List<FoundNovel>, prefs: TastePrefs, known: KnownNovels, keep: Set<String> = emptySet()): ShownList {
        val all = found.map { judge(it, prefs, known, keep) }
        val good = all.filter { j ->
            j.verdict.fit != Fit.DROP && (prefs.likedTags.isEmpty() || j.verdict.matched.isNotEmpty() ||
                j.verdict.mentioned.isNotEmpty() || "tags" in j.found.applied)
        }.sortedWith(compareByDescending<JudgedNovel> { it.verdict.score }.thenBy { it.found.rank }.thenBy { it.novel.id })
        return ShownList(mixSites(onePerTitle(good)).take(FOR_YOU_SIZE), all.mapNotNull { it.verdict.reason }.groupingBy { it }.eachCount())
    }

    /** Best first, but one site cannot fill the top when another has something nearly as good. */
    private fun mixSites(sorted: List<JudgedNovel>): List<JudgedNovel> {
        val seen = HashMap<String, Int>()
        return sorted.map { j ->
            val n = seen.merge(j.novel.sourceId, 1, Int::plus)!!
            j to j.verdict.score - (n - 1) * 3
        }.sortedByDescending { it.second }.map { it.first }
    }

    /** The same novel on two sites is shown once, where it comes first. */
    private fun onePerTitle(sorted: List<JudgedNovel>): List<JudgedNovel> {
        val seen = HashSet<String>()
        return sorted.filter { seen.add(ReadTitleMatcher.keyOf(it.novel.title)) }
    }

    /** The reader's wishes for this list. A search finds everything, so there they only explain a hit. */
    fun wishesFor(request: ResultsRequest, taste: TastePrefs): TastePrefs =
        if (request.followsTaste) taste.copy(completedOnly = taste.completedOnly || request.way == Way.FINISHED)
        else TastePrefs(completedOnly = request.way == Way.FINISHED, lead = LeadWish.ANY, hideAlreadyRead = false, likedTags = taste.likedTags)

    fun arrange(found: List<FoundNovel>, request: ResultsRequest, taste: TastePrefs, known: KnownNovels, keep: Set<String> = emptySet()): ShownList {
        val prefs = wishesFor(request, taste)
        val leftOut = HashMap<DropReason, Int>()
        val rows = ArrayList<JudgedNovel>()
        for (f in found) {
            var j = judge(f, prefs, known, keep)
            if (request.way == Way.TAG && j.verdict.fit != Fit.DROP) j = checkTag(j, request.text)
            val reason = j.verdict.reason
            if (reason != null) leftOut.merge(reason, 1, Int::plus) else rows += j
        }
        val inPage = when (request.way) {
            Way.SEARCH -> compareByDescending<JudgedNovel> { likeness(it.novel.title, request.text) }
            Way.TAG -> compareBy<JudgedNovel> { NOTE_TAGS in it.verdict.notes }.thenByDescending { it.verdict.score }
            else -> compareBy { 0 }
        }
        val sorted = rows.sortedWith(compareBy<JudgedNovel> { it.found.page }.then(inPage).thenBy { it.found.rank }.thenBy { it.novel.sourceId })
        // In a search the same title on two sites is a choice the reader makes. In a list it is only clutter.
        if (request.way != Way.SEARCH) return ShownList(onePerTitle(sorted), leftOut)
        val hits = sorted.distinctBy { it.novel.id }
        return ShownList(
            novels = if (request.onlySites.isEmpty()) hits else hits.filter { it.novel.sourceId in request.onlySites },
            leftOut = leftOut,
            perSite = hits.groupingBy { it.novel.sourceId }.eachCount()
        )
    }

    const val NOTE_TAGS = "The site shows few tags"

    /** The tag has to be there. When a list hardly shows tags the novel may still fit, and that is said. */
    private fun checkTag(j: JudgedNovel, wanted: String): JudgedNovel = when {
        TagWords.has(TagWords.meaningsOf(j.novel.tags), wanted) || "tags" in j.found.applied -> j
        j.novel.tags.size > 2 -> j.copy(verdict = TasteVerdict(Fit.DROP, DropReason.MISSING_TAG))
        else -> j.copy(verdict = j.verdict.copy(fit = Fit.UNKNOWN, notes = j.verdict.notes + NOTE_TAGS))
    }

    /** 4 for the very title, 0 when no word is in it. */
    fun likeness(title: String, wanted: String): Int {
        val w = ReadTitleMatcher.keyOf(wanted)
        val keys = ReadTitleMatcher.keysOf(title)
        return when {
            w.isEmpty() -> 0
            w in keys -> 4
            keys.any { it.startsWith("$w ") } -> 3
            keys.any { " $it ".contains(" $w ") } -> 2
            w.split(' ').all { word -> keys.any { it.contains(word) } } -> 1
            else -> 0
        }
    }

    fun ageText(savedAt: Long, now: Long): String {
        val minutes = ((now - savedAt) / 60_000L).coerceAtLeast(0L)
        val hours = minutes / 60
        val days = hours / 24
        return when {
            minutes < 5 -> "just now"
            minutes < 60 -> "$minutes minutes ago"
            hours == 1L -> "1 hour ago"
            hours < 24 -> "$hours hours ago"
            days == 1L -> "yesterday"
            else -> "$days days ago"
        }
    }
}
