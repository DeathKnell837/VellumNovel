package com.deathknell.vellumnovel.data.content

import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.ContentRatingEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import java.util.concurrent.Executors
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ContentScanState(
    val running: Boolean = false,
    /** False in the quick first round, true when the books are read in full. */
    val closer: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val currentTitle: String = ""
)

/**
 * The one place that knows whether a book is NSFW. Screens read [ratings].
 *
 * Sorting goes in two rounds. The first reads some chapters of every book, so there is an answer
 * within minutes. The second reads the clean looking ones in full, because a few scenes in a long
 * book are easily missed in a sample. Each answer is saved at once, so closing the app loses nothing.
 */
class ContentRatingRepository(
    private val db: VellumDatabase,
    private val appScope: CoroutineScope
) {
    val ratings: StateFlow<Map<String, ContentRatingEntity>> = db.contentRatingDao().observeAll()
        .map { list -> list.associateBy { it.novelId } }
        .stateIn(appScope, SharingStarted.Eagerly, emptyMap())

    private val _scan = MutableStateFlow(ContentScanState())
    val scan: StateFlow<ContentScanState> = _scan.asStateFlow()

    /** How many library books still wait for a look, the second round included. */
    val waiting: Flow<Int> = db.contentRatingDao().observeWaiting(DONE, NO_TEXT).distinctUntilChanged()

    /** Which group the review page opens with. */
    var reviewStart: ContentRating = ContentRating.UNSURE

    private var job: Job? = null

    @Volatile
    private var stopped = false

    fun effective(novelId: String): ContentRating = ratings.value[novelId]?.effective ?: ContentRating.UNCHECKED

    /** Straight from the database, for when [ratings] may be a moment behind. */
    suspend fun effectiveNow(novelId: String): ContentRating = db.contentRatingDao().getById(novelId)?.effective ?: ContentRating.UNCHECKED

    /**
     * The reader's own answer. [choice] null goes back to what the app worked out.
     * Returns the answers from before, for [undoChoices].
     */
    suspend fun setUserChoice(novelIds: Collection<String>, choice: ContentRating?): Map<String, String?> {
        val stored = when (choice) {
            ContentRating.SAFE, ContentRating.NSFW -> choice.name
            else -> null
        }
        val before = novelIds.associateWith { db.contentRatingDao().getById(it)?.userChoice }
        db.contentRatingDao().saveUserChoice(novelIds.toList(), stored)
        return before
    }

    suspend fun undoChoices(before: Map<String, String?>) {
        before.entries.groupBy({ it.value }, { it.key }).forEach { (choice, ids) -> db.contentRatingDao().saveUserChoice(ids, choice) }
    }

    /** The reader's answers, for a backup. */
    suspend fun choicesForBackup(): Map<String, String> =
        db.contentRatingDao().getAllOnce().mapNotNull { r -> r.userChoice?.let { r.novelId to it } }.toMap()

    /** Puts answers from a backup back. An answer given on this phone stays. */
    suspend fun restoreChoices(choices: Map<String, String>) {
        for ((id, choice) in choices) {
            if (choice != ContentRating.SAFE.name && choice != ContentRating.NSFW.name) continue
            if (db.contentRatingDao().getById(id)?.userChoice == null) db.contentRatingDao().saveUserChoice(listOf(id), choice)
        }
    }

    /** Looks at library books in the background. With [onlyMissing] it skips books already checked. */
    @Synchronized
    fun startScan(onlyMissing: Boolean = true) {
        stopped = false
        if (job?.isActive == true) {
            if (onlyMissing) return
            job?.cancel()
        }
        val before = job
        job = appScope.launch(quietThread) {
            before?.join()
            if (!onlyMissing) db.contentRatingDao().forgetChecks()
            try {
                round(closer = false)
                round(closer = true)
            } finally {
                _scan.value = ContentScanState()
            }
        }
    }

    /** Stops, and keeps still until the reader starts it again or the app is opened again. */
    @Synchronized
    fun cancelScan() {
        stopped = true
        job?.cancel()
    }

    /**
     * Call once when the app starts. While [enabled] says so, books that still wait are looked at:
     * new imports, books left over when the app was closed, and all of them after the rules changed.
     */
    fun keepSorted(enabled: Flow<Boolean>) {
        appScope.launch {
            combine(enabled, waiting) { on, count -> if (on) count else 0 }
                .distinctUntilChanged()
                .collectLatest { count ->
                    if (count == 0) return@collectLatest
                    delay(SETTLE_MS) // an import adds many books in a row
                    job?.join()
                    if (!stopped) startScan()
                }
        }
    }

    private suspend fun round(closer: Boolean) {
        val dao = db.contentRatingDao()
        val seen = HashSet<String>()
        while (true) {
            val ids = dao.getWaiting(DONE, NO_TEXT, FIRST_LOOK)
                .filter { it !in seen && (dao.getById(it)?.rulesVersion == FIRST_LOOK) == closer }
            if (ids.isEmpty()) return
            for ((i, id) in ids.withIndex()) {
                coroutineContext.ensureActive()
                seen += id
                val title = db.novelDao().getById(id)?.title ?: continue
                _scan.value = ContentScanState(true, closer, i, ids.size, title)
                try {
                    check(id, closer)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // One damaged book must not stop the others. It stays on the waiting list.
                }
            }
        }
    }

    private suspend fun check(id: String, closer: Boolean) {
        val novel = db.novelDao().getById(id) ?: return
        val old = db.contentRatingDao().getById(id)
        val rows = db.chapterDao().getChapterRowsOnce(id)
        val breath = Breath(if (closer) 70L else 25L)
        val readable = rows.indices.filter { rows[it].isDownloaded || rows[it].wordCount > 0 }
        val titles = rows.map { it.title }
        val tally = BookLook.read(
            total = rows.size,
            readable = readable,
            marked = titles.indices.filterTo(HashSet()) { ContentClassifier.isMarked(titles[it]) },
            firstOnly = !closer
        ) { chapter, from ->
            breath.take()
            db.chapterDao().getTextPiece(rows[chapter].id, from + 1, BookLook.PIECE)
        }
        val siteSays = old?.reasons?.lines().orEmpty().let {
            when {
                ContentClassifier.SITE_MATURE in it -> true
                ContentClassifier.SITE_NOT_MATURE in it -> false
                else -> null
            }
        }
        val verdict = ContentClassifier.classify(
            ContentInput(novel.title, novel.synopsis, novel.tags, titles, sourceSaysMature = siteSays), tally
        )
        val everythingRead = tally.read >= readable.size || tally.settled || closer
        save(
            id, verdict,
            when {
                tally.read == 0 && siteSays != true -> NO_TEXT
                everythingRead || verdict.rating == ContentRating.NSFW -> DONE
                else -> FIRST_LOOK
            }
        )
    }

    private suspend fun save(id: String, v: ContentVerdict, version: Int) = db.contentRatingDao().saveDetected(
        novelId = id,
        detected = v.rating.name,
        confidence = v.confidence,
        reasons = v.reasons.joinToString("\n"),
        rulesVersion = version,
        checkedAt = System.currentTimeMillis()
    )

    /** For online novels: the source's own mature flag. */
    suspend fun saveSourceRating(novelId: String, mature: Boolean) {
        if (mature) return save(novelId, ContentVerdict(ContentRating.NSFW, 95, listOf(ContentClassifier.SITE_MATURE)), DONE)
        // Sites miss books, so what the app read in the text itself counts for more than "not marked".
        val old = db.contentRatingDao().getById(novelId)
        val readBefore = old != null && old.rulesVersion != 0 && old.rulesVersion != NO_TEXT && ContentClassifier.SITE_MATURE !in old.reasons
        if (!readBefore) save(novelId, ContentVerdict(ContentRating.SAFE, 80, listOf(ContentClassifier.SITE_NOT_MATURE)), NO_TEXT)
    }

    /** Keeps the reader's choice when a book moves to another source. */
    suspend fun moveRating(fromId: String, toId: String) {
        if (fromId == toId) return
        db.nsfwKindDao().moveMarks(fromId, toId)
        val old = db.contentRatingDao().getById(fromId) ?: return
        if (old.userChoice != null && db.contentRatingDao().getById(toId)?.userChoice == null) {
            db.contentRatingDao().saveUserChoice(listOf(toId), old.userChoice)
        }
        db.contentRatingDao().deleteById(fromId)
    }

    /** Leaves room for scrolling and page turns: works a little, rests a little. */
    private class Breath(private val restMs: Long) {
        private var since = System.nanoTime()
        suspend fun take() {
            coroutineContext.ensureActive()
            if (System.nanoTime() - since > WORK_NS) {
                delay(restMs)
                since = System.nanoTime()
            }
        }
    }

    companion object {
        // Kept in the rulesVersion column, which says how far the app got with a book.
        const val DONE = ContentClassifier.RULES_VERSION
        const val FIRST_LOOK = -ContentClassifier.RULES_VERSION
        const val NO_TEXT = -1000 - ContentClassifier.RULES_VERSION

        private const val SETTLE_MS = 2_500L
        private const val WORK_NS = 100_000_000L

        internal val quietThread = Executors.newSingleThreadExecutor { task ->
            Thread(task, "content-sorting").apply { priority = Thread.MIN_PRIORITY; isDaemon = true }
        }.asCoroutineDispatcher()
    }
}
