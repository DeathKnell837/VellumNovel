package com.deathknell.vellumnovel.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.deathknell.vellumnovel.data.engine.AutoFixEngine
import com.deathknell.vellumnovel.data.engine.EpubParser
import com.deathknell.vellumnovel.data.local.AutoFixConfig
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.ChapterRow
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.sources.NovelSource
import com.deathknell.vellumnovel.data.sources.SourceNames
import com.deathknell.vellumnovel.data.sources.SourceRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

/** How saving one novel is going. [error] is ready to show, and null when all went well. */
data class DownloadProgress(
    val novelId: String,
    val label: String,
    val completed: Int,
    val total: Int,
    /** True while it works or waits for its turn. */
    val isActive: Boolean,
    val error: String? = null,
    val browserCheckUrl: String? = null,
    val browserCheckSource: String? = null,
    val adultQuestion: Boolean = false,
    /** Another novel is being saved first. */
    val isWaiting: Boolean = false,
    /** Chapters that didn't come in. They are tried again the next time. */
    val failed: Int = 0
)

/** Saves chapters on the phone, one novel and one chapter at a time so no site is asked too fast. */
internal class DownloadQueue(
    private val context: Context,
    private val db: VellumDatabase,
    private val sources: SourceRegistry,
    private val loadChapterList: suspend (String) -> Result<NovelEntity>,
    /** Pause between two chapters, in milliseconds. */
    private val pause: LongRange = 600L..1_000L
) {
    private class Request(val novelId: String, val config: AutoFixConfig, first: DownloadRange) {
        val ranges = ArrayDeque(listOf(first))
        var job: Job? = null
        var cancelled = false
        /** It has told the reader how it ended and is only tidying up, so a new tap needs a new request. */
        var ended = false
    }

    /** Told once about every novel it is done with, unless the reader stopped it. */
    var onEnded: ((DownloadProgress) -> Unit)? = null

    private val lock = Any()
    private val waiting = ArrayList<Request>()
    private var worker: Job? = null

    private val _progress = MutableStateFlow<Map<String, DownloadProgress>>(emptyMap())
    val progress: StateFlow<Map<String, DownloadProgress>> = _progress.asStateFlow()

    fun add(scope: CoroutineScope, novelId: String, config: AutoFixConfig, range: DownloadRange) {
        synchronized(lock) {
            val known = waiting.firstOrNull { it.novelId == novelId && !it.cancelled && !it.ended }
            if (known != null) {
                if (range !in known.ranges) known.ranges.addLast(range)
                return
            }
            waiting.add(Request(novelId, config, range))
            show(DownloadProgress(novelId, "Waiting", 0, 1, isActive = true, isWaiting = true))
            if (worker?.isActive != true) worker = scope.launch(Dispatchers.IO) { work() }
        }
    }

    /** Chapters that are already saved stay. */
    fun cancel(novelId: String) {
        synchronized(lock) {
            waiting.filter { it.novelId == novelId }.forEach {
                it.cancelled = true
                it.job?.cancel()
            }
            waiting.removeAll { it.novelId == novelId && it.job == null }
        }
        dismiss(novelId)
    }

    fun cancelAll() {
        val ids = synchronized(lock) { waiting.map { it.novelId } }
        ids.forEach(::cancel)
    }

    fun dismiss(novelId: String) = _progress.update { it - novelId }

    private fun show(p: DownloadProgress) = _progress.update { it + (p.novelId to p) }

    private suspend fun work() = coroutineScope {
        while (true) {
            val (request, job) = synchronized(lock) {
                val next = waiting.firstOrNull { !it.cancelled }
                if (next == null) {
                    waiting.clear()
                    worker = null
                    return@coroutineScope
                }
                val job = launch { run(next) }
                next.job = job
                next to job
            }
            job.join()
            synchronized(lock) {
                // A range added in the last moment is done in another round.
                if (request.cancelled || request.ranges.isEmpty()) waiting.remove(request)
                if (request.cancelled && waiting.none { it.novelId == request.novelId }) dismiss(request.novelId)
            }
        }
    }

    private suspend fun run(request: Request) {
        while (true) {
            val range = synchronized(lock) { request.ranges.firstOrNull() } ?: return
            val end = save(request.novelId, request.config, range) {
                synchronized(lock) {
                    request.ended = !it.isActive
                    if (!request.cancelled) {
                        // First, so whoever sees that nothing runs anymore also knows how it went.
                        if (!it.isActive) onEnded?.invoke(it)
                        show(it)
                    }
                }
            }
            synchronized(lock) { if (end.isFailure) request.ranges.clear() else request.ranges.removeFirst() }
        }
    }

    /** Returns how many chapters were saved. */
    suspend fun save(
        novelId: String,
        config: AutoFixConfig,
        range: DownloadRange,
        tell: (DownloadProgress) -> Unit = ::show
    ): Result<Int> = withContext(Dispatchers.IO) {
        var done = 0
        var total = 1
        try {
            tell(DownloadProgress(novelId, "Getting ready", 0, 1, isActive = true))
            val novel = db.novelDao().getById(novelId) ?: throw PlainException("This book isn't in the app anymore.")
            val source = sources.awaitOnline(novel.sourceId)
            val count = if (source.meta.id in SourceNames.CATALOGS) {
                saveWholeBook(novel, source, config, tell)
            } else {
                saveChapters(novel, source, config, range) { d, t, p ->
                    done = d
                    total = t
                    tell(p)
                }
            }
            Result.success(count)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val check = PlainError.siteCheck(e)
            val saved = when (done) {
                0 -> ""
                1 -> " 1 chapter was saved before it stopped."
                else -> " $done chapters were saved before it stopped."
            }
            tell(
                DownloadProgress(
                    novelId = novelId,
                    label = if (check != null) "Site check needed" else "Stopped",
                    completed = done,
                    total = total,
                    isActive = false,
                    error = PlainError.of(e) + saved,
                    browserCheckUrl = check?.targetUrl,
                    browserCheckSource = check?.sourceName,
                    adultQuestion = check?.adultQuestion == true
                )
            )
            Result.failure(e)
        } finally {
            withContext(NonCancellable) { db.novelDao().refreshChapterCounts(novelId) }
        }
    }

    private suspend fun saveChapters(
        novel: NovelEntity,
        source: NovelSource,
        config: AutoFixConfig,
        range: DownloadRange,
        tell: (Int, Int, DownloadProgress) -> Unit
    ): Int {
        var rows = db.chapterDao().getChapterRowsOnce(novel.id)
        if (rows.isEmpty()) {
            loadChapterList(novel.id).getOrThrow()
            rows = db.chapterDao().getChapterRowsOnce(novel.id)
        }
        if (rows.isEmpty()) throw PlainException("${source.meta.displayName} shows no free chapters for this novel.")
        val todo = range.pick(rows, novel.lastReadChapterIndex)
        if (todo.isEmpty()) {
            tell(0, 0, DownloadProgress(novel.id, "Already saved", 0, 0, isActive = false))
            return 0
        }
        val rules = db.replaceRuleDao().getActiveForNovel(novel.id)
        var done = 0
        val tryAgain = ArrayList<ChapterRow>()
        var lastError: Exception? = null
        var failedInARow = 0

        suspend fun one(row: ChapterRow): Boolean {
            tell(done, todo.size, DownloadProgress(novel.id, "Saving ${row.title}", done, todo.size, isActive = true, failed = tryAgain.size))
            try {
                saveOne(novel, source, row, config, rules)
                done++
                failedInARow = 0
                return true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Nothing further can work until the reader does something about these.
                if (PlainError.kind(e) in STOPPERS) throw e
                lastError = e
                if (++failedInARow >= GIVE_UP_AFTER) throw e
                return false
            }
        }

        for ((i, row) in todo.withIndex()) {
            if (i > 0) delay(pause.first + Random.nextLong(pause.last - pause.first + 1))
            if (!one(row)) tryAgain.add(row)
        }
        failedInARow = 0
        val again = tryAgain.toList()
        for (row in again) {
            delay(pause.last * 2)
            if (one(row)) tryAgain.remove(row)
        }

        if (!novel.inLibrary && done > 0) {
            db.novelDao().getById(novel.id)?.let {
                db.novelDao().setLibraryState(novel.id, true, it.categoryId, System.currentTimeMillis())
            }
        }
        val missing = tryAgain.size
        tell(
            done, todo.size,
            DownloadProgress(
                novelId = novel.id,
                label = if (done == 1) "1 chapter saved" else "$done chapters saved",
                completed = done,
                total = todo.size,
                isActive = false,
                failed = missing,
                error = when (missing) {
                    0 -> null
                    1 -> "1 chapter didn't come in. ${PlainError.of(lastError)}"
                    else -> "$missing chapters didn't come in. ${PlainError.of(lastError)}"
                }
            )
        )
        return done
    }

    private suspend fun saveOne(
        novel: NovelEntity,
        source: NovelSource,
        row: ChapterRow,
        config: AutoFixConfig,
        rules: List<ReplaceRuleEntity>
    ) {
        val chapter = ChapterEntity(row.id, row.novelId, row.chapterIndex, row.title, row.sourceUrl)
        val raw = source.fetchChapterRaw(novel, chapter)
        val clean = AutoFixEngine.cleanChapter(raw, row.title, config, rules)
        if (clean.cleanedText.isBlank()) throw PlainException("The site sent an empty chapter.")
        db.chapterDao().saveText(row.id, raw, clean.cleanedText, clean.wordCount, clean.report.totalFixes, System.currentTimeMillis())
    }

    /** A book catalog hands out whole books, so its one placeholder chapter is replaced by the real ones. */
    private suspend fun saveWholeBook(novel: NovelEntity, source: NovelSource, config: AutoFixConfig, show: (DownloadProgress) -> Unit): Int {
        val old = db.chapterDao().getChapterRowsOnce(novel.id)
        if (old.any { it.isDownloaded }) {
            show(DownloadProgress(novel.id, "Already saved", old.size, old.size, isActive = false))
            return 0
        }
        show(DownloadProgress(novel.id, "Getting the book", 0, 2, isActive = true))
        val bytes = source.downloadFullEpub(novel) ?: throw PlainException("This catalog has no book file the app can open.")
        show(DownloadProgress(novel.id, "Opening the book", 1, 2, isActive = true))
        val book = EpubParser.parseBytes(bytes, novel.title, config, db.replaceRuleDao().getActiveForNovel(novel.id))
        if (book.chapters.isEmpty()) throw PlainException("The book from this catalog is empty.")
        val cover = EpubParser.saveCoverIfPresent(book.coverBytes, context.filesDir, novel.id)
        val now = System.currentTimeMillis()
        val chapters = book.chapters.mapIndexed { i, ch ->
            ChapterEntity(
                id = "${novel.id}_ch_$i",
                novelId = novel.id,
                chapterIndex = i,
                title = ch.title,
                rawContent = ch.rawHtml,
                cleanedContent = ch.cleanedText,
                isDownloaded = true,
                wordCount = ch.wordCount,
                autoFixCount = ch.autoFixCount,
                updatedAt = now
            )
        }
        db.withTransaction {
            val fresh = db.novelDao().getById(novel.id) ?: novel
            db.chapterDao().deleteByNovelId(novel.id)
            chapters.chunked(40).forEach { db.chapterDao().upsertAll(it) }
            db.novelDao().upsert(
                fresh.copy(
                    title = book.title.ifBlank { fresh.title },
                    author = book.author.ifBlank { fresh.author },
                    synopsis = book.synopsis.ifBlank { fresh.synopsis },
                    localCoverPath = cover ?: fresh.localCoverPath,
                    inLibrary = true,
                    addedAt = if (fresh.inLibrary) fresh.addedAt else now,
                    autoFixApplied = true,
                    updatedAt = now
                )
            )
        }
        show(DownloadProgress(novel.id, "Book saved", chapters.size, chapters.size, isActive = false))
        return chapters.size
    }

    private companion object {
        const val GIVE_UP_AFTER = 5
        val STOPPERS = setOf(PlainError.Kind.SITE_CHECK, PlainError.Kind.OFFLINE, PlainError.Kind.BUSY, PlainError.Kind.PHONE_FULL, PlainError.Kind.SITE_GONE)
    }
}
