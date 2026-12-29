package com.deathknell.vellumnovel.data.taste

import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.TastePrefs
import com.deathknell.vellumnovel.data.sources.DiscoverSort
import kotlinx.serialization.Serializable

/** A novel from a site's list, with what is known about how it got there. */
@Serializable
data class FoundNovel(
    val novel: NovelEntity,
    /** The site's own mature mark, null when the list does not show it. */
    val mature: Boolean? = null,
    /** The wishes the site itself took care of, see DiscoverPage. */
    val applied: Set<String> = emptySet(),
    /** Place in the site's list, 1 is the top. */
    val rank: Int = 0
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
        get() = NovelFacts(novel.title, novel.synopsis, novel.tags, completed, novel.totalChapters, novel.rating)

    /** The novel as it is saved, with "Completed" when the site said so by listing it there. */
    fun toSave(): NovelEntity = if (completed == true && novel.status != "Completed") novel.copy(status = "Completed") else novel

    val looksNsfw: Boolean
        get() = mature ?: (TagWords.ADULT in TagWords.meaningsOf(novel.tags))
}

enum class ProblemKind { CHECK, OFFLINE, BUSY, OTHER }

/** A site that gave no answer. The other sites' novels are still shown. */
data class SiteProblem(val sourceId: String, val siteName: String, val kind: ProblemKind, val url: String = "")

data class PicksState(
    val found: List<FoundNovel> = emptyList(),
    val savedAt: Long = 0L,
    /** False until the last picks were read from the phone. */
    val ready: Boolean = false,
    val loading: Boolean = false,
    val problems: List<SiteProblem> = emptyList()
)

enum class RequestKind { SEARCH, BROWSE, PICKS, GEMS }

enum class ResultSort(val label: String, val asked: DiscoverSort) {
    MATCH("Best match", DiscoverSort.TOP_RATED),
    POPULAR("Most popular", DiscoverSort.POPULAR),
    TOP_RATED("Best rated", DiscoverSort.TOP_RATED),
    NEWEST("Newest", DiscoverSort.NEWEST),
    LONGEST("Most chapters", DiscoverSort.TOP_RATED)
}

data class ResultFilters(
    /** Empty means every site. */
    val sites: Set<String> = emptySet(),
    val completedOnly: Boolean = false,
    val minChapters: Int = 0,
    val sort: ResultSort = ResultSort.MATCH,
    val withTags: List<String> = emptyList(),
    val withoutTags: List<String> = emptyList(),
    /** Also leaves out what My taste leaves out. */
    val useTaste: Boolean = false
)

data class ResultsRequest(
    val kind: RequestKind,
    val title: String,
    /** The words to look for. */
    val text: String = "",
    val filters: ResultFilters = ResultFilters(),
    /** What the filters were at the start, to count and undo changes. */
    val startFilters: ResultFilters = filters
)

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
    val readKeys: Set<String> = emptySet(),
    val libraryIds: Set<String> = emptySet(),
    val libraryKeys: Set<String> = emptySet(),
    val hideNsfw: Boolean = false,
    /** The reader's own NSFW answers: id to true or false. */
    val nsfwChoices: Map<String, Boolean> = emptyMap()
) {
    fun isRead(title: String) = readKeys.isNotEmpty() && ReadTitleMatcher.keysOf(title).any { it in readKeys }
    fun isInLibrary(n: NovelEntity) = n.id in libraryIds || (libraryKeys.isNotEmpty() && ReadTitleMatcher.keysOf(n.title).any { it in libraryKeys })
    fun isNsfw(f: FoundNovel) = nsfwChoices[f.novel.id] ?: f.looksNsfw
}

data class JudgedNovel(
    val found: FoundNovel,
    val verdict: TasteVerdict,
    val alreadyRead: Boolean = false,
    val inLibrary: Boolean = false
) {
    val novel: NovelEntity get() = found.novel
    val why: String get() = TasteEngine.why(found.facts, verdict)
}

data class Picks(
    val forYou: List<JudgedNovel> = emptyList(),
    val gems: List<JudgedNovel> = emptyList(),
    val leftOut: Map<DropReason, Int> = emptyMap(),
    val looked: Int = 0
) {
    val fitting: Int get() = looked - leftOut.values.sum()
}

data class ArrangedResults(val novels: List<JudgedNovel> = emptyList(), val leftOut: Map<DropReason, Int> = emptyMap()) {
    /** Left out because of My taste, so one tap can bring them back. */
    val leftOutByTaste: Int
        get() = leftOut.entries.sumOf { (r, n) -> if (r in tasteOnly) n else 0 }

    private companion object {
        val tasteOnly = setOf(DropReason.FEMALE_LEAD, DropReason.MACHINE_TRANSLATED, DropReason.HISTORICAL, DropReason.AVOIDED_TAG, DropReason.ALREADY_READ, DropReason.IN_LIBRARY)
    }
}

/** Turns what the sites gave into what the page shows. No network and no Android, so it can be tested. */
object DiscoverPicker {
    const val FOR_YOU_SIZE = 40
    private const val GEM_RATING = 4.0f
    private const val GEM_RANK = 15

    /** [keep] are novels the reader just did something with. They stay in place until the next refresh. */
    private fun judge(f: FoundNovel, prefs: TastePrefs, known: KnownNovels, keep: Set<String>, checkKnown: Boolean): JudgedNovel {
        val read = known.isRead(f.novel.title)
        val inLibrary = known.isInLibrary(f.novel)
        fun drop(r: DropReason) = JudgedNovel(f, TasteVerdict(Fit.DROP, r), read, inLibrary)
        if (f.novel.id !in keep) {
            if (checkKnown && prefs.hideAlreadyRead && read) return drop(DropReason.ALREADY_READ)
            if (checkKnown && prefs.hideInLibrary && inLibrary) return drop(DropReason.IN_LIBRARY)
        }
        if (known.hideNsfw && known.isNsfw(f)) return drop(DropReason.NSFW)
        return JudgedNovel(f, TasteEngine.judge(f.facts, prefs), read, inLibrary)
    }

    fun picks(found: List<FoundNovel>, prefs: TastePrefs, known: KnownNovels, keep: Set<String> = emptySet()): Picks {
        val all = found.map { judge(it, prefs, known, keep, checkKnown = true) }
        val leftOut = all.mapNotNull { it.verdict.reason }.groupingBy { it }.eachCount()
        val good = onePerTitle(
            all.filter { j ->
                j.verdict.fit != Fit.DROP && (prefs.likedTags.isEmpty() || j.verdict.matched.isNotEmpty() ||
                    j.verdict.mentioned.isNotEmpty() || "tags" in j.found.applied)
            }.sortedWith(compareByDescending<JudgedNovel> { it.verdict.score }.thenBy { it.found.rank }.thenBy { it.novel.id })
        )
        val gems = good.filter { j ->
            j.verdict.matched.size >= 2 && j.novel.rating >= GEM_RATING && j.found.rank > GEM_RANK
        }.take(FOR_YOU_SIZE)
        // A gem that shows under For you is no gem any more, so the first rows leave them to their own part.
        val gemIds = gems.take(6).mapTo(HashSet()) { it.novel.id }
        return Picks(
            forYou = mixSites(good.filter { it.novel.id !in gemIds }).take(FOR_YOU_SIZE),
            gems = gems,
            leftOut = leftOut,
            looked = found.size
        )
    }

    /** Best first, but one site cannot fill the top when another has something nearly as good. */
    private fun mixSites(sorted: List<JudgedNovel>): List<JudgedNovel> {
        val seen = HashMap<String, Int>()
        return sorted.map { j ->
            val n = seen.merge(j.novel.sourceId, 1, Int::plus)!!
            j to j.verdict.score - (n - 1) * 3
        }.sortedByDescending { it.second }.map { it.first }
    }

    /** The same novel on two sites is shown once, where it fits best. */
    private fun onePerTitle(sorted: List<JudgedNovel>): List<JudgedNovel> {
        val seen = HashSet<String>()
        return sorted.filter { seen.add(ReadTitleMatcher.keyOf(it.novel.title)) }
    }

    fun arrange(
        found: List<FoundNovel>,
        request: ResultsRequest,
        taste: TastePrefs,
        known: KnownNovels,
        keep: Set<String> = emptySet()
    ): ArrangedResults {
        val f = request.filters
        val prefs = if (f.useTaste) {
            taste.copy(completedOnly = f.completedOnly, minChapters = f.minChapters, avoidedTags = taste.avoidedTags + f.withoutTags)
        } else {
            TastePrefs(
                completedOnly = f.completedOnly, maleLeadOnly = false, hideMachineTranslated = false, hideHistorical = false,
                hideAlreadyRead = false, hideInLibrary = false, likedTags = taste.likedTags, avoidedTags = f.withoutTags, minChapters = f.minChapters
            )
        }
        val leftOut = HashMap<DropReason, Int>()
        val rows = ArrayList<JudgedNovel>()
        for (n in found) {
            if (f.sites.isNotEmpty() && n.novel.sourceId !in f.sites) continue
            var j = judge(n, prefs, known, keep, checkKnown = f.useTaste)
            if (j.verdict.fit != Fit.DROP && f.withTags.isNotEmpty()) j = checkTags(j, f.withTags)
            val reason = j.verdict.reason
            if (reason != null) leftOut.merge(reason, 1, Int::plus) else rows += j
        }
        val sorted = when {
            request.kind == RequestKind.PICKS || request.kind == RequestKind.GEMS -> rows
            f.sort == ResultSort.TOP_RATED -> rows.sortedWith(compareByDescending<JudgedNovel> { it.novel.rating }.thenBy { it.found.rank })
            f.sort == ResultSort.LONGEST -> rows.sortedWith(compareByDescending<JudgedNovel> { it.novel.totalChapters }.thenBy { it.found.rank })
            f.sort == ResultSort.MATCH && request.kind == RequestKind.SEARCH ->
                rows.sortedWith(compareByDescending<JudgedNovel> { likeness(it.novel.title, request.text) }.thenBy { it.found.rank })
            f.sort == ResultSort.MATCH ->
                rows.sortedWith(compareBy<JudgedNovel> { unsureTags(it) }.thenByDescending { it.verdict.score }.thenBy { it.found.rank })
            else -> rows.sortedWith(compareBy<JudgedNovel> { it.found.rank }.thenBy { it.novel.sourceId })
        }
        // In a search the same title on two sites is a choice the reader makes. In a list it is only clutter.
        val shown = if (request.kind == RequestKind.SEARCH) sorted.distinctBy { it.novel.id } else onePerTitle(sorted)
        return ArrangedResults(shown, leftOut)
    }

    const val NOTE_TAGS = "The site shows few tags"

    /** Every tag asked for has to be there. When a list hardly shows tags, it may still fit, and that is said. */
    private fun checkTags(j: JudgedNovel, wanted: List<String>): JudgedNovel {
        val means = TagWords.meaningsOf(j.novel.tags)
        val missing = wanted.filterNot { TagWords.has(means, it) }
        if (missing.isEmpty() || (wanted.size == 1 && "tags" in j.found.applied)) return j
        if (j.novel.tags.size > 2) return j.copy(verdict = TasteVerdict(Fit.DROP, DropReason.MISSING_TAG))
        return j.copy(verdict = j.verdict.copy(fit = Fit.UNKNOWN, notes = j.verdict.notes + NOTE_TAGS))
    }

    private fun unsureTags(j: JudgedNovel) = if (NOTE_TAGS in j.verdict.notes) 1 else 0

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
            minutes < 5 -> "Just now"
            minutes < 60 -> "$minutes minutes ago"
            hours == 1L -> "1 hour ago"
            hours < 24 -> "$hours hours ago"
            days == 1L -> "Yesterday"
            else -> "$days days ago"
        }
    }
}
