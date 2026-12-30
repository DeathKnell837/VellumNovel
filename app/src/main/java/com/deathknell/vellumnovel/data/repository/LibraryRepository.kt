package com.deathknell.vellumnovel.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.deathknell.vellumnovel.data.engine.AutoFixEngine
import com.deathknell.vellumnovel.data.engine.EpubExporter
import com.deathknell.vellumnovel.data.engine.MetadataAutoFixer
import com.deathknell.vellumnovel.data.local.AutoFixConfig
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.ChapterUpdateEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.network.BrowserCheckRequiredException
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.sources.NovelRichStats
import com.deathknell.vellumnovel.data.sources.RemoteChapterRef
import com.deathknell.vellumnovel.data.sources.SourceNames
import com.deathknell.vellumnovel.data.sources.SourceRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** A novel that got new chapters. */
data class NovelUpdate(val novelId: String, val title: String, val newChapters: Int)

/** How the last look for new chapters went. [problem] is ready to show. */
data class UpdateCheck(
    val done: Int = 0,
    val total: Int = 0,
    val found: List<NovelUpdate> = emptyList(),
    val couldNotCheck: Int = 0,
    val problem: String? = null,
    val siteCheck: BrowserCheckRequiredException? = null
)

class LibraryRepository(
    private val context: Context,
    private val db: VellumDatabase,
    private val sources: SourceRegistry,
    private val metadataAutoFixer: MetadataAutoFixer
) {
    private val queue = DownloadQueue(context, db, sources, ::syncNovelDetails)
    val downloads: StateFlow<Map<String, DownloadProgress>> = queue.progress

    var onDownloadEnded: ((DownloadProgress) -> Unit)? by queue::onEnded

    /** Told when a site says whether a novel is for adults. */
    var onSourceMature: (suspend (novelId: String, mature: Boolean) -> Unit)? = null

    /** Told after a site's details were written over a book, so the reader's own title and cover can go back on it. */
    var onDetailsWritten: (suspend (novelId: String) -> Unit)? = null

    private val _richStats = MutableStateFlow<Map<String, NovelRichStats>>(emptyMap())
    val richStats: StateFlow<Map<String, NovelRichStats>> = _richStats.asStateFlow()

    internal fun seedRichStatsForPreview(novelId: String, stats: NovelRichStats) {
        _richStats.update { it + (novelId to stats) }
    }

    private val _updateCheckRunning = MutableStateFlow(false)
    val updateCheckRunning: StateFlow<Boolean> = _updateCheckRunning.asStateFlow()
    private val updateCheckGuard = AtomicBoolean(false)

    private val _updateCheck = MutableStateFlow(UpdateCheck())
    val updateCheck: StateFlow<UpdateCheck> = _updateCheck.asStateFlow()

    /** Saves chapters on the phone. Novels wait for each other, and a second ask for the same novel is added to the first. */
    fun startDownload(scope: CoroutineScope, novelId: String, config: AutoFixConfig, range: DownloadRange = DownloadRange.All) =
        queue.add(scope, novelId, config, range)

    fun cancelDownload(novelId: String) = queue.cancel(novelId)

    fun cancelAllDownloads() = queue.cancelAll()

    suspend fun downloadNovelOffline(novelId: String, config: AutoFixConfig): Result<Int> = queue.save(novelId, config, DownloadRange.All)

    suspend fun cacheSearchResult(novel: NovelEntity): NovelEntity {
        val existing = db.novelDao().getById(novel.id)
            ?: db.novelDao().getBySourceAndExternalId(novel.sourceId, novel.externalId)
        val saved = existing ?: novel.also { db.novelDao().upsert(it) }
        sources.byId(novel.sourceId)?.isMature(novel)?.let { onSourceMature?.invoke(saved.id, it) }
        return saved
    }

    /** Asks the site for a novel's details and chapter list. Fails with a message that is ready to show. */
    suspend fun syncNovelDetails(novelId: String): Result<NovelEntity> = withContext(Dispatchers.IO) {
        try {
            val current = db.novelDao().getById(novelId) ?: throw PlainException("This book isn't in the app anymore.")
            if (SourceNames.isOnPhone(current.sourceId)) return@withContext Result.success(current)
            sync(current)
            Result.success(db.novelDao().getById(novelId) ?: current)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Returns how many chapters are new since the novel was first saved. */
    private suspend fun sync(current: NovelEntity): Int {
        val novelId = current.id
        val source = sources.awaitOnline(current.sourceId)
        val details = source.loadDetails(current)
        details.richStats?.let { stats -> _richStats.update { it + (novelId to stats) } }

        val found = db.withTransaction {
            // Read again: the reader may have turned pages while the site was answering.
            val fresh = db.novelDao().getById(novelId) ?: return@withTransaction 0
            val merged = fresh.copy(
                title = details.novel.title.ifBlank { fresh.title },
                author = details.novel.author.takeUnless { it.isBlank() || it == "Unknown Author" } ?: fresh.author,
                synopsis = details.novel.synopsis.ifBlank { fresh.synopsis },
                coverUrl = details.novel.coverUrl ?: fresh.coverUrl,
                tagsCsv = details.novel.tagsCsv.ifBlank { fresh.tagsCsv },
                epubUrl = details.novel.epubUrl ?: fresh.epubUrl,
                audioFeedUrl = details.novel.audioFeedUrl ?: fresh.audioFeedUrl,
                sourceUrl = details.novel.sourceUrl.ifBlank { fresh.sourceUrl },
                status = details.novel.status.ifBlank { fresh.status },
                rating = if (details.novel.rating > 0f) details.novel.rating else fresh.rating
            )
            mergeChapters(merged, source.meta.id, details.chapters)
        }
        db.novelDao().refreshChapterCounts(novelId)
        onDetailsWritten?.invoke(novelId)
        details.mature?.let { onSourceMature?.invoke(novelId, it) }
        return found
    }

    private suspend fun mergeChapters(novel: NovelEntity, sourceId: String, fromSite: List<RemoteChapterRef>): Int {
        val dao = db.chapterDao()
        val saved = dao.getChapterRowsOnce(novel.id)
        // A catalog lists one placeholder. Once the book is saved its real chapters must stay.
        val savedWholeBook = sourceId in SourceNames.CATALOGS && saved.any { it.isDownloaded }
        if (fromSite.isEmpty() || savedWholeBook) {
            db.novelDao().upsert(novel)
            return 0
        }
        val bookmarks = db.bookmarkDao().observeByNovel(novel.id).first()
        val highlights = db.highlightDao().observeByNovel(novel.id).first()
        val started = novel.lastReadAt > 0L || novel.lastReadChapterIndex > 0
        val keep = HashSet<Int>()
        bookmarks.mapTo(keep) { it.chapterIndex }
        highlights.mapTo(keep) { it.chapterIndex }
        if (started) keep.add(novel.lastReadChapterIndex)

        val plan = ChapterMerge.plan(sourceId, saved, fromSite, keep)
        val now = System.currentTimeMillis()
        plan.removed.chunked(500).forEach { dao.deleteByIds(it) }
        if (plan.placesMoved) dao.setPlacesAside(novel.id)
        for (slot in plan.slots) {
            val row = slot.existing ?: continue
            if (plan.placesMoved || row.title != slot.title || row.sourceUrl != slot.sourceUrl) {
                dao.updatePlace(row.id, slot.index, slot.title, slot.sourceUrl)
            }
        }
        val takenIds = saved.mapTo(HashSet()) { it.id }
        val added = plan.added.map { slot ->
            var id = "${novel.id}_ch_${slot.index}_${slot.sourceUrl.hashCode().toUInt()}"
            while (!takenIds.add(id)) id += "_"
            ChapterEntity(
                id = id,
                novelId = novel.id,
                chapterIndex = slot.index,
                title = slot.title,
                sourceUrl = slot.sourceUrl,
                audioUrl = slot.ref?.audioUrl,
                audioDurationSec = slot.ref?.audioDurationSec ?: 0,
                updatedAt = now
            )
        }
        added.chunked(200).forEach { dao.upsertAll(it) }

        if (plan.placesMoved) {
            fun moved(from: Int) = plan.newIndexOf[from] ?: from
            bookmarks.filter { moved(it.chapterIndex) != it.chapterIndex }
                .let { if (it.isNotEmpty()) db.bookmarkDao().insertAll(it.map { b -> b.copy(chapterIndex = moved(b.chapterIndex)) }) }
            highlights.filter { moved(it.chapterIndex) != it.chapterIndex }
                .let { if (it.isNotEmpty()) db.highlightDao().insertAll(it.map { h -> h.copy(chapterIndex = moved(h.chapterIndex)) }) }
        }
        db.novelDao().upsert(
            novel.copy(
                lastReadChapterIndex = if (started) plan.newIndexOf[novel.lastReadChapterIndex] ?: novel.lastReadChapterIndex else 0,
                updatedAt = if (added.isNotEmpty()) now else novel.updatedAt
            )
        )
        // Only chapters that came after the novel was first saved are news. When not one saved chapter
        // was recognised the site changed all its addresses, and nothing is really new.
        val recognised = plan.slots.any { it.existing != null && it.ref != null }
        if (added.isEmpty() || !recognised) return 0
        if (novel.inLibrary) {
            added.map { ChapterUpdateEntity(chapterId = it.id, novelId = novel.id, foundAt = now) }
                .chunked(200).forEach { db.chapterUpdateDao().insertAll(it) }
        }
        return added.size
    }

    /** Cleans the saved text of one book again. Returns chapters and fixes. */
    suspend fun autoFixNovel(novelId: String, config: AutoFixConfig): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val novel = db.novelDao().getById(novelId) ?: return@withContext 0 to 0
        val rules = db.replaceRuleDao().getActiveForNovel(novelId)
        var chapters = 0
        var fixes = 0
        // One chapter's text in memory at a time. A long book holds many megabytes.
        for (row in db.chapterDao().getChapterRowsOnce(novelId)) {
            if (!row.isDownloaded) continue
            val chapter = db.chapterDao().getById(row.id) ?: continue
            val result = AutoFixEngine.cleanChapter(chapter.rawContent.ifBlank { chapter.cleanedContent }, chapter.title, config, rules)
            if (result.cleanedText.isBlank()) continue
            db.chapterDao().saveCleanedText(row.id, result.cleanedText, result.wordCount, result.report.totalFixes)
            chapters++
            fixes += result.report.totalFixes
        }
        val better = metadataAutoFixer.enrich(novel)
        db.novelDao().getById(novelId)?.let {
            db.novelDao().upsert(it.copy(coverUrl = better.coverUrl, author = better.author, autoFixApplied = true))
        }
        chapters to fixes
    }

    suspend fun autoFixEntireLibrary(config: AutoFixConfig): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val novels = db.novelDao().getLibraryOnce()
        var chaptersTouched = 0
        var totalFixes = 0
        for (novel in novels) {
            val (c, f) = autoFixNovel(novel.id, config)
            chaptersTouched += c
            totalFixes += f
        }
        chaptersTouched to totalFixes
    }

    /**
     * Looks for new chapters of every novel that can still get some, and returns the ones that did.
     * [updateCheck] tells how far it is and what went wrong. Finished novels are left alone.
     */
    suspend fun checkAllLibraryUpdates(): List<NovelUpdate> = withContext(Dispatchers.IO) {
        if (!updateCheckGuard.compareAndSet(false, true)) return@withContext emptyList()
        _updateCheckRunning.value = true
        try {
            val novels = db.novelDao().getLibraryOnce()
                .filter { isWebSerialSource(it.sourceId) && !(it.totalChapters > 0 && it.status in SETTLED) }
                .sortedByDescending { it.lastReadAt }
            var state = UpdateCheck(total = novels.size)
            _updateCheck.value = state
            val failsInARow = HashMap<String, Int>()
            for ((i, novel) in novels.withIndex()) {
                if ((failsInARow[novel.sourceId] ?: 0) >= SKIP_SITE_AFTER) {
                    state = state.copy(done = i + 1, couldNotCheck = state.couldNotCheck + 1)
                    continue
                }
                if (i > 0) delay(350L)
                try {
                    val count = sync(novel)
                    failsInARow.remove(novel.sourceId)
                    if (count > 0) state = state.copy(found = state.found + NovelUpdate(novel.id, novel.title, count))
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    val kind = PlainError.kind(e)
                    val check = PlainError.siteCheck(e)
                    state = state.copy(
                        couldNotCheck = state.couldNotCheck + 1,
                        problem = state.problem ?: PlainError.of(e),
                        siteCheck = state.siteCheck ?: check
                    )
                    if (kind == PlainError.Kind.OFFLINE) {
                        state = state.copy(done = i, couldNotCheck = novels.size - i, problem = PlainError.of(e))
                        break
                    }
                    failsInARow[novel.sourceId] = if (check != null || kind == PlainError.Kind.BUSY) SKIP_SITE_AFTER
                    else (failsInARow[novel.sourceId] ?: 0) + 1
                }
                state = state.copy(done = i + 1)
                _updateCheck.value = state
            }
            _updateCheck.value = state
            state.found
        } finally {
            _updateCheckRunning.value = false
            updateCheckGuard.set(false)
        }
    }

    suspend fun exportNovelToEpubFile(novelId: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val novel = db.novelDao().getById(novelId) ?: throw PlainException("This book isn't in the app anymore.")
            val chapters = db.chapterDao().getChaptersOnce(novelId).filter { it.displayContent.isNotBlank() }
            if (chapters.isEmpty()) throw PlainException("No chapter of this book is saved yet. Save some first, then make the file.")
            val coverBytes = novel.localCoverPath?.let { File(it) }?.takeIf { it.exists() }?.readBytes()
            val safeName = novel.title.replace(Regex("[^a-zA-Z0-9._-]+"), "_").take(50).trim('_').ifBlank { "book" }
            val outFile = File(File(context.cacheDir, "exports"), "$safeName.epub")
            EpubExporter.exportToFile(novel, chapters, outFile, coverBytes)
        }
    }

    suspend fun estimateCacheBytes(): Long = withContext(Dispatchers.IO) {
        val dbBytes = db.chapterDao().estimateClearableTextCacheBytes()
        val coilBytes = File(context.cacheDir, "coil_cover_cache").walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val exportBytes = File(context.cacheDir, "exports").walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val posterBytes = File(context.cacheDir, "posters").walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val tmpBytes = File(context.cacheDir, "import_tmp").walkTopDown().filter { it.isFile }.sumOf { it.length() }
        dbBytes + coilBytes + exportBytes + posterBytes + tmpBytes
    }

    suspend fun clearCaches() = withContext(Dispatchers.IO) {
        db.chapterDao().clearNonLibraryChapterCache()
        db.dictionaryCacheDao().clearAll()
        File(context.cacheDir, "exports").deleteRecursively()
        File(context.cacheDir, "posters").deleteRecursively()
        File(context.cacheDir, "import_tmp").deleteRecursively()
        File(context.cacheDir, "coil_cover_cache").deleteRecursively()
    }

    fun dismissDownloadBanner(novelId: String) = queue.dismiss(novelId)

    companion object {
        /** A site that failed this often in a row is left alone until the next check. */
        private const val SKIP_SITE_AFTER = 3
        private val SETTLED = setOf("Completed", "Dropped")

        private val WEB_SERIAL_SOURCE_IDS = SourceNames.BUILT_IN + "rss_serial"

        fun isWebSerialSource(sourceId: String): Boolean =
            sourceId in WEB_SERIAL_SOURCE_IDS || sourceId.startsWith("ext_")

        fun isOnlineSource(sourceId: String): Boolean = isWebSerialSource(sourceId) || sourceId in SourceNames.CATALOGS
    }
}
