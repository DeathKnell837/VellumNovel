package com.deathknell.vellumnovel.data.migration

import com.deathknell.vellumnovel.data.local.NovelEntity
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
import kotlinx.coroutines.sync.Semaphore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** How it went for one novel. */
data class MoveResult(
    val novelId: String,
    val title: String,
    val end: End,
    /** The site it went to, or the one that came closest. */
    val siteName: String = "",
    val chapters: Int = 0
) {
    enum class End { MOVED, FEWER_CHAPTERS, NOT_SURE, NOT_FOUND, NO_ANSWER, FAILED, STAYS, BUSY }
}

data class BulkMoveState(
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val title: String = "",
    val results: List<MoveResult> = emptyList(),
    /** Sites that were left out, because they want their human check or stopped answering. */
    val wantCheck: List<String> = emptyList(),
    val noAnswer: List<String> = emptyList(),
    /** Why it ended before the last novel, ready to show, or empty. */
    val problem: String = ""
) {
    val moved: Int get() = results.count { it.end == MoveResult.End.MOVED }
    val stay: Int get() = results.count { it.end == MoveResult.End.STAYS }
}

/** Which novels are looked at. */
data class MoveScope(
    val which: Which = Which.NO_SOURCE,
    /** Only for [Which.SELECTED]. */
    val ids: Set<String> = emptySet(),
    /** Those that were looked at and are fine where they are. */
    val settled: Set<String> = emptySet()
) {
    enum class Which { NO_SOURCE, ALL, SELECTED }

    fun holds(n: NovelEntity, isKnown: (String) -> Boolean): Boolean = n.id !in settled && when (which) {
        Which.NO_SOURCE -> BulkMover.hasNoSource(n, isKnown)
        Which.ALL -> n.inLibrary
        Which.SELECTED -> n.id in ids && n.inLibrary
    }
}

/**
 * Finds a source for every novel that has none, such as those from a restored list, and moves it there.
 * It also changes the source of novels that have one: to a source the reader picked, or else only to one with more chapters.
 * Nobody looks at each match, so only a sure one is taken. The others are listed for the reader.
 * It can be stopped at any time: what was moved is moved, and the next run goes on with the rest.
 */
class BulkMover(
    private val scope: CoroutineScope,
    private val library: suspend () -> List<NovelEntity>,
    /** The sources to look in, the best ones first. */
    private val sources: suspend () -> List<NovelSource>,
    private val isKnown: (sourceId: String) -> Boolean,
    /** The novel behind the link a list came with, and the id of its source. */
    private val byLink: suspend (url: String) -> NovelEntity?,
    private val move: suspend (NovelEntity, SourceMigrationCandidate) -> Boolean,
    private val isOffline: () -> Boolean = { false },
    /** Being read, read aloud or saved right now. Moving it would pull it away. */
    private val isBusy: (novelId: String) -> Boolean = { false }
) {
    private val _scope = MutableStateFlow(MoveScope())
    val chosen: StateFlow<MoveScope> = _scope.asStateFlow()

    /** Does nothing while it runs. */
    fun choose(which: MoveScope.Which, ids: Set<String> = emptySet()) {
        if (job?.isActive == true) return
        _scope.value = MoveScope(which, ids)
        _state.value = BulkMoveState()
    }

    /** With other sources to look in, everything is open again. */
    fun lookAgain() {
        if (job?.isActive != true) _scope.update { it.copy(settled = emptySet()) }
    }

    private val _state = MutableStateFlow(BulkMoveState())
    val state: StateFlow<BulkMoveState> = _state.asStateFlow()
    private var job: Job? = null

    /** With [only] no other sources are asked. */
    fun start(only: Set<String> = emptySet()) {
        if (job?.isActive == true) return
        _state.value = BulkMoveState(running = true)
        job = scope.launch(Dispatchers.IO) {
            var problem = ""
            try {
                problem = run(only)
            } catch (e: CancellationException) {
                problem = "You stopped it. Start again to go on with the rest."
                throw e
            } catch (_: Exception) {
                problem = "Something went wrong. Start again to go on with the rest."
            } finally {
                _state.update { it.copy(running = false, title = "", problem = problem) }
            }
        }
    }

    fun stop() {
        job?.cancel()
    }

    private suspend fun run(only: Set<String>): String {
        val targets = sources().filter { only.isEmpty() || it.meta.id in only }
        val books = library().filter { _scope.value.holds(it, isKnown) }.sortedByDescending { it.lastReadAt }
        _state.update { it.copy(total = books.size) }
        if (targets.isEmpty()) return "No source is switched on."
        val sites = Sites(targets)
        val next = AtomicInteger()
        val end = java.util.concurrent.atomic.AtomicReference("")
        coroutineScope {
            repeat(BOOKS_AT_ONCE) {
                launch {
                    while (end.get().isEmpty()) {
                        val book = books.getOrNull(next.getAndIncrement()) ?: break
                        _state.update { it.copy(title = book.title) }
                        val result = try {
                            one(book, sites, only)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            MoveResult(book.id, book.title, MoveResult.End.FAILED)
                        }
                        if (result?.end == MoveResult.End.STAYS) _scope.update { it.copy(settled = it.settled + book.id) }
                        // Without internet nothing is found, which says nothing about the novel.
                        if (result?.end != MoveResult.End.MOVED && isOffline()) end.set("The internet is gone. Start again later to go on with the rest.")
                        else if (result == null) end.set("No site is left to look in. Start again later to go on with the rest.")
                        else _state.update {
                            it.copy(done = it.done + 1, results = it.results + result, wantCheck = sites.wantCheck(), noAnswer = sites.noAnswer())
                        }
                    }
                }
            }
        }
        _state.update { it.copy(wantCheck = sites.wantCheck(), noAnswer = sites.noAnswer()) }
        return end.get()
    }

    /** Null when there is no site left to ask. */
    private suspend fun one(book: NovelEntity, sites: Sites, only: Set<String>): MoveResult? {
        val stays = MoveResult(book.id, book.title, MoveResult.End.STAYS)
        val busy = MoveResult(book.id, book.title, MoveResult.End.BUSY)
        if (isBusy(book.id)) return busy
        if (book.sourceId in only) return stays
        val left = sites.left()
        val targets = left.filter { it.meta.id != book.sourceId }
        // It can be read where it is, so without a wish of the reader only a source with more chapters is worth a move.
        val works = !SourceNames.isOnPhone(book.sourceId) && isKnown(book.sourceId) && book.totalChapters > 0
        val wantsMore = works && only.isEmpty()
        if (targets.isEmpty()) return if (wantsMore && left.isNotEmpty()) stays else null
        val least = if (wantsMore) maxOf(needed(book), book.totalChapters + 1) else needed(book)
        val wave = if (only.isEmpty()) WAVE else WAVE_CHOSEN
        val seen = ArrayList<SourceMigrationCandidate>()
        var answered = false

        // The list may say where the novel came from. That is quicker and surer than a search.
        val linked = book.sourceUrl.takeIf { !works && it.startsWith("http") }?.let { url ->
            try { byLink(url) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        }
        val home = linked?.let { l -> targets.firstOrNull { it.meta.id == l.sourceId } }
        if (linked != null && home != null) {
            val score = SourceMigrationEngine.likeness(book, linked)
            if (score >= 0.72f) SourceMigrationEngine.lookAt(book, home, linked, score)?.let(seen::add)
        }
        for (group in listOf(emptyList<NovelSource>()) + targets.chunked(wave)) {
            if (group.isNotEmpty()) {
                val answer = SourceMigrationEngine.searchIn(book, group, gate = sites.gate)
                if (sites.note(group, answer)) answered = true
                seen += answer.candidates
            }
            val best = sureOnes(book, seen).firstOrNull { it.verifiedChapterCount >= least } ?: continue
            if (isBusy(book.id)) return busy
            val fits = move(book, best)
            return MoveResult(book.id, book.title, if (fits) MoveResult.End.MOVED else MoveResult.End.FAILED, best.sourceName, best.verifiedChapterCount)
        }
        if (wantsMore && answered) return stays
        val short = sureOnes(book, seen).maxByOrNull { it.verifiedChapterCount }
        val maybe = short ?: seen.maxByOrNull { it.titleSimilarity }
        // "Not found" would be wrong when no site really looked.
        if (maybe == null && !answered) return if (sites.left().isEmpty()) null else MoveResult(book.id, book.title, MoveResult.End.NO_ANSWER)
        return MoveResult(
            book.id, book.title,
            when {
                short != null -> MoveResult.End.FEWER_CHAPTERS
                maybe != null -> MoveResult.End.NOT_SURE
                else -> MoveResult.End.NOT_FOUND
            },
            maybe?.sourceName.orEmpty(), maybe?.verifiedChapterCount ?: 0
        )
    }

    /** Which sites still take part in this run. */
    private class Sites(private val all: List<NovelSource>) {
        /** Plugins run in engines of their own, and only a few fit in the phone's memory together. */
        val gate = Semaphore(5)
        private val silent = ConcurrentHashMap<String, Int>()
        private val shut: MutableSet<String> = ConcurrentHashMap.newKeySet()

        fun left() = all.filter { it.meta.id !in shut && (silent[it.meta.id] ?: 0) < GIVE_UP_AFTER }
        fun wantCheck() = all.filter { it.meta.id in shut }.map { it.meta.displayName }
        fun noAnswer() = all.filter { (silent[it.meta.id] ?: 0) >= GIVE_UP_AFTER }.map { it.meta.displayName }

        /** True when at least one of them really looked. */
        fun note(asked: List<NovelSource>, answer: MoveSearch): Boolean {
            var looked = false
            asked.forEach { site ->
                val name = site.meta.displayName
                when {
                    answer.checks.any { it.sourceName == name } -> shut += site.meta.id
                    name in answer.unreachable -> silent.merge(site.meta.id, 1, Int::plus)
                    else -> { silent.remove(site.meta.id); looked = true }
                }
            }
            return looked
        }
    }

    companion object {
        private const val BOOKS_AT_ONCE = 3
        private const val WAVE = 5
        private const val WAVE_CHOSEN = 10
        private const val GIVE_UP_AFTER = 3

        /** A novel nobody can go on reading: it has no chapters yet, or its source isn't in the app anymore. */
        fun needsSource(n: NovelEntity, isKnown: (String) -> Boolean): Boolean = n.inLibrary && when (n.sourceId) {
            "local" -> false
            "tracked" -> n.isTrackedOnly
            else -> !isKnown(n.sourceId) && (n.totalChapters <= 0 || n.downloadedChapters < n.totalChapters)
        }

        /** Also the novels added as files: they can be read, but no site brings new chapters. */
        fun hasNoSource(n: NovelEntity, isKnown: (String) -> Boolean): Boolean =
            needsSource(n, isKnown) || (n.inLibrary && n.sourceId == "local")

        /** The new place has to have at least the chapters that are known, and the one the reader is at. */
        internal fun needed(n: NovelEntity): Int = maxOf(n.totalChapters, if (n.lastReadAt > 0L || n.lastReadChapterIndex > 0) n.lastReadChapterIndex + 1 else 1)

        /** Without an author to compare, a title of one word fits too many novels. */
        internal fun sureOnes(book: NovelEntity, found: List<SourceMigrationCandidate>): List<SourceMigrationCandidate> = found
            .filter { it.titleSimilarity >= 0.88f && (it.sameAuthor ?: (MigrationReconciler.normalizeTitle(book.title).split(' ').size > 1)) }
            .sortedWith(
                compareByDescending<SourceMigrationCandidate> { it.sameAuthor == true }
                    .thenByDescending { it.titleSimilarity }
                    .thenByDescending { it.verifiedChapterCount }
            )
    }
}
