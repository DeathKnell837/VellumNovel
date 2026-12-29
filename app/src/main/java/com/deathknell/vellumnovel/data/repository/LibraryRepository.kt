package com.deathknell.vellumnovel.data.repository

import android.content.Context
import com.deathknell.vellumnovel.data.engine.AutoFixEngine
import com.deathknell.vellumnovel.data.engine.ChapterAutoSplitter
import com.deathknell.vellumnovel.data.engine.EpubExporter
import com.deathknell.vellumnovel.data.engine.EpubParser
import com.deathknell.vellumnovel.data.engine.MetadataAutoFixer
import com.deathknell.vellumnovel.data.local.AutoFixConfig
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.ChapterUpdateEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.network.BrowserCheckRequiredException
import com.deathknell.vellumnovel.data.sources.NovelRichStats
import com.deathknell.vellumnovel.data.sources.SourceNames
import com.deathknell.vellumnovel.data.sources.SourceRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

data class DownloadProgress(
    val novelId: String,
    val label: String,
    val completed: Int,
    val total: Int,
    val isActive: Boolean,
    val error: String? = null,
    val browserCheckUrl: String? = null,
    val browserCheckSource: String? = null
)

class LibraryRepository(
    private val context: Context,
    private val db: VellumDatabase,
    private val sources: SourceRegistry,
    private val metadataAutoFixer: MetadataAutoFixer
) {
    private val _downloads = MutableStateFlow<Map<String, DownloadProgress>>(emptyMap())
    val downloads: StateFlow<Map<String, DownloadProgress>> = _downloads.asStateFlow()

    private val _richStats = MutableStateFlow<Map<String, NovelRichStats>>(emptyMap())
    val richStats: StateFlow<Map<String, NovelRichStats>> = _richStats.asStateFlow()

    internal fun seedRichStatsForPreview(novelId: String, stats: NovelRichStats) {
        _richStats.update { it + (novelId to stats) }
    }

    private val _updateCheckRunning = MutableStateFlow(false)
    val updateCheckRunning: StateFlow<Boolean> = _updateCheckRunning.asStateFlow()
    private val updateCheckGuard = AtomicBoolean(false)

    private val downloadJobs = ConcurrentHashMap<String, Job>()

    fun startDownload(scope: CoroutineScope, novelId: String, config: AutoFixConfig) {
        if (downloadJobs[novelId]?.isActive == true) return
        val job = scope.launch(Dispatchers.IO) {
            try {
                downloadNovelOffline(novelId, config)
            } finally {
                downloadJobs.remove(novelId)
            }
        }
        downloadJobs[novelId] = job
    }

    fun cancelDownload(novelId: String) {
        downloadJobs.remove(novelId)?.cancel()
        _downloads.update { current ->
            val prev = current[novelId] ?: return@update current
            current + (novelId to prev.copy(label = "Cancelled", isActive = false, error = "Download cancelled"))
        }
    }

    suspend fun cacheSearchResult(novel: NovelEntity): NovelEntity {
        val existing = db.novelDao().getById(novel.id)
        if (existing != null) return existing
        db.novelDao().upsert(novel)
        return novel
    }

    suspend fun syncNovelDetails(novelId: String): Result<NovelEntity> = withContext(Dispatchers.IO) {
        try {
            val current = db.novelDao().getById(novelId) ?: error("Novel not found")
            val source = sources.byId(current.sourceId) ?: return@withContext Result.success(current)
            val details = source.loadDetails(current)
            details.richStats?.let { stats ->
                _richStats.update { it + (novelId to stats) }
            }

            val existingList = db.chapterDao().getChaptersOnce(novelId)
            val existingByUrl = existingList
                .filter { it.sourceUrl.isNotBlank() }
                .associateBy { it.sourceUrl }
            val existingByIndex = existingList.associateBy { it.chapterIndex }

            val mergedNovel = current.copy(
                title = details.novel.title.ifBlank { current.title },
                author = details.novel.author.ifBlank { current.author },
                synopsis = details.novel.synopsis.ifBlank { current.synopsis },
                coverUrl = details.novel.coverUrl ?: current.coverUrl,
                tagsCsv = details.novel.tagsCsv.ifBlank { current.tagsCsv },
                epubUrl = details.novel.epubUrl ?: current.epubUrl,
                audioFeedUrl = details.novel.audioFeedUrl ?: current.audioFeedUrl,
                sourceUrl = details.novel.sourceUrl.ifBlank { current.sourceUrl },
                status = details.novel.status.ifBlank { current.status },
                rating = if (details.novel.rating > 0f) details.novel.rating else current.rating,
                updatedAt = System.currentTimeMillis()
            )
            db.novelDao().upsert(mergedNovel)

            val hasUnpackedMulti = existingList.size > 1 && existingList.any { it.isDownloaded }
            val isWebSerial = isWebSerialSource(source.meta.id)
            if (isWebSerial || (source.meta.id == "opds" && !hasUnpackedMulti) || !hasUnpackedMulti) {
                val now = System.currentTimeMillis()
                val chapterEntities = details.chapters.map { ref ->
                    val prev = (if (ref.sourceUrl.isNotBlank()) existingByUrl[ref.sourceUrl] else null)
                        ?: existingByIndex[ref.index]
                    if (prev != null) {
                        prev.copy(
                            chapterIndex = ref.index,
                            title = ref.title.ifBlank { prev.title },
                            sourceUrl = ref.sourceUrl.ifBlank { prev.sourceUrl },
                            audioUrl = ref.audioUrl ?: prev.audioUrl,
                            audioDurationSec = if (ref.audioDurationSec > 0) ref.audioDurationSec else prev.audioDurationSec
                        )
                    } else {
                        ChapterEntity(
                            id = "${novelId}_ch_${ref.index}_${ref.sourceUrl.hashCode().toUInt()}",
                            novelId = novelId,
                            chapterIndex = ref.index,
                            title = ref.title,
                            sourceUrl = ref.sourceUrl,
                            audioUrl = ref.audioUrl,
                            audioDurationSec = ref.audioDurationSec,
                            isDownloaded = false,
                            isRead = false,
                            updatedAt = now
                        )
                    }
                }
                if (chapterEntities.isNotEmpty()) {
                    db.chapterDao().upsertAll(chapterEntities)
                }
                // Only chapters that appeared after the novel was first saved count as new.
                if (existingList.isNotEmpty() && current.inLibrary) {
                    val known = existingList.mapTo(HashSet()) { it.id }
                    val found = chapterEntities.filter { it.id !in known }
                        .map { ChapterUpdateEntity(chapterId = it.id, novelId = novelId, foundAt = now) }
                    if (found.isNotEmpty()) db.chapterUpdateDao().insertAll(found)
                }
            }
            db.novelDao().refreshChapterCounts(novelId)
            Result.success(db.novelDao().getById(novelId) ?: mergedNovel)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadNovelOffline(novelId: String, config: AutoFixConfig): Result<Int> = withContext(Dispatchers.IO) {
        val novel = db.novelDao().getById(novelId) ?: return@withContext Result.failure(IllegalStateException("Novel not found"))
        val source = sources.byId(novel.sourceId) ?: return@withContext Result.failure(IllegalStateException("Local novel already offline"))
        val rules = db.replaceRuleDao().getActiveForNovel(novelId)
        val now = System.currentTimeMillis()

        try {
            updateDownload(novelId, DownloadProgress(novelId, "Connecting to ${source.meta.shortName}…", 0, 1, true))

            // Full EPUB download & unpacking for OPDS catalogs only
            if (source.meta.id == "opds") {
                val previousChapters = db.chapterDao().getChaptersOnce(novelId)
                val readByIndex = previousChapters.filter { it.isRead }.map { it.chapterIndex }.toSet()
                val readByTitle = previousChapters.filter { it.isRead }.map { it.title.trim().lowercase() }.toSet()

                updateDownload(novelId, DownloadProgress(novelId, "Downloading EPUB…", 0, 1, true))
                val epubBytes = source.downloadFullEpub(novel)
                if (epubBytes != null) {
                    updateDownload(novelId, DownloadProgress(novelId, "Unpacking & Auto-Fixing chapters…", 1, 2, true))
                    val parsed = EpubParser.parseBytes(epubBytes, novel.title, config, rules)
                    val coverPath = EpubParser.saveCoverIfPresent(parsed.coverBytes, context.filesDir, novelId)
                    val entities = parsed.chapters.mapIndexed { idx, ch ->
                        val wasRead = idx in readByIndex || ch.title.trim().lowercase() in readByTitle
                        ChapterEntity(
                            id = "${novelId}_ch_$idx",
                            novelId = novelId,
                            chapterIndex = idx,
                            title = ch.title,
                            rawContent = ch.rawHtml,
                            cleanedContent = ch.cleanedText,
                            isDownloaded = true,
                            isRead = wasRead,
                            wordCount = ch.wordCount,
                            autoFixCount = ch.autoFixCount,
                            updatedAt = now
                        )
                    }
                    db.chapterDao().deleteByNovelId(novelId)
                    db.chapterDao().upsertAll(entities)
                    db.novelDao().upsert(
                        novel.copy(
                            title = parsed.title.ifBlank { novel.title },
                            author = parsed.author.ifBlank { novel.author },
                            synopsis = parsed.synopsis.ifBlank { novel.synopsis },
                            localCoverPath = coverPath ?: novel.localCoverPath,
                            totalChapters = entities.size,
                            downloadedChapters = entities.size,
                            inLibrary = true,
                            autoFixApplied = true,
                            updatedAt = now
                        )
                    )
                    db.novelDao().refreshChapterCounts(novelId)
                    updateDownload(novelId, DownloadProgress(novelId, "Downloaded ${entities.size} chapters", entities.size, entities.size, false))
                    return@withContext Result.success(entities.size)
                } else {
                    updateDownload(novelId, DownloadProgress(novelId, "EPUB unavailable — trying text failover…", 0, 1, true))
                    val placeholder = previousChapters.firstOrNull()
                        ?: ChapterEntity(id = "${novelId}_ch_0", novelId = novelId, chapterIndex = 0, title = novel.title)
                    val raw = source.fetchChapterRaw(novel, placeholder)
                    val plain = AutoFixEngine.extractHtmlToText(raw)
                    val split = ChapterAutoSplitter.splitAndClean(plain, novel.title, config, rules)
                    val entities = split.mapIndexed { idx, (t, r, cleaned) ->
                        val wasRead = idx in readByIndex || t.trim().lowercase() in readByTitle
                        ChapterEntity(
                            id = "${novelId}_ch_$idx",
                            novelId = novelId,
                            chapterIndex = idx,
                            title = t,
                            rawContent = r,
                            cleanedContent = cleaned.cleanedText,
                            isDownloaded = true,
                            isRead = wasRead,
                            wordCount = cleaned.wordCount,
                            autoFixCount = cleaned.report.totalFixes,
                            updatedAt = now
                        )
                    }
                    db.chapterDao().deleteByNovelId(novelId)
                    db.chapterDao().upsertAll(entities)
                    db.novelDao().upsert(
                        novel.copy(
                            totalChapters = entities.size,
                            downloadedChapters = entities.size,
                            inLibrary = true,
                            autoFixApplied = true,
                            updatedAt = now
                        )
                    )
                    db.novelDao().refreshChapterCounts(novelId)
                    updateDownload(novelId, DownloadProgress(novelId, "Downloaded ${entities.size} chapters (failover)", entities.size, entities.size, false))
                    return@withContext Result.success(entities.size)
                }
            }

            // Chapter-by-chapter download for modern web-novel sources
            var chapters = db.chapterDao().getChaptersOnce(novelId)
            if (chapters.isEmpty()) {
                val syncRes = syncNovelDetails(novelId)
                if (syncRes.isFailure) {
                    val err = syncRes.exceptionOrNull()!!
                    throw err
                }
                chapters = db.chapterDao().getChaptersOnce(novelId)
            }
            val pending = chapters.filter { !it.isDownloaded }
            if (pending.isEmpty()) {
                updateDownload(novelId, DownloadProgress(novelId, "Already downloaded", chapters.size, chapters.size, false))
                return@withContext Result.success(0)
            }

            var done = 0
            var consecutiveFailures = 0
            var lastFailureMessage: String? = null
            for ((idx, ch) in pending.withIndex()) {
                if (idx > 0) delay(400L)
                updateDownload(novelId, DownloadProgress(novelId, "Downloading ${ch.title}", done, pending.size, true))
                val raw = try {
                    source.fetchChapterRaw(novel, ch)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (bce: BrowserCheckRequiredException) {
                    db.novelDao().refreshChapterCounts(novelId)
                    updateDownload(
                        novelId,
                        DownloadProgress(
                            novelId = novelId,
                            label = "Browser check needed",
                            completed = done,
                            total = pending.size,
                            isActive = false,
                            error = bce.message,
                            browserCheckUrl = bce.targetUrl,
                            browserCheckSource = bce.sourceName
                        )
                    )
                    return@withContext Result.failure(bce)
                } catch (e: Exception) {
                    consecutiveFailures++
                    lastFailureMessage = e.message
                    if (consecutiveFailures >= 3) {
                        db.novelDao().refreshChapterCounts(novelId)
                        val msg = "Stopped after 3 failed chapters ($done saved): ${lastFailureMessage ?: "network error"}"
                        updateDownload(novelId, DownloadProgress(novelId, "Paused", done, pending.size, false, error = msg))
                        return@withContext Result.failure(IllegalStateException(msg))
                    }
                    continue
                }

                if (raw.isBlank()) {
                    consecutiveFailures++
                    lastFailureMessage = "Blank chapter content"
                    if (consecutiveFailures >= 3) {
                        db.novelDao().refreshChapterCounts(novelId)
                        val msg = "Stopped after 3 empty chapters ($done saved)"
                        updateDownload(novelId, DownloadProgress(novelId, "Paused", done, pending.size, false, error = msg))
                        return@withContext Result.failure(IllegalStateException(msg))
                    }
                    continue
                }

                val cleaned = AutoFixEngine.cleanChapter(raw, ch.title, config, rules)
                if (cleaned.cleanedText.isBlank()) {
                    consecutiveFailures++
                    continue
                }

                consecutiveFailures = 0
                db.chapterDao().upsert(
                    ch.copy(
                        rawContent = raw,
                        cleanedContent = cleaned.cleanedText,
                        isDownloaded = true,
                        wordCount = cleaned.wordCount,
                        autoFixCount = cleaned.report.totalFixes,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                done++
            }
            db.novelDao().refreshChapterCounts(novelId)
            db.novelDao().setLibraryState(novelId, true, novel.categoryId, novel.addedAt.takeIf { it > 0 } ?: now)
            updateDownload(novelId, DownloadProgress(novelId, "Saved $done chapters offline", done, pending.size, false))
            Result.success(done)
        } catch (ce: CancellationException) {
            throw ce
        } catch (bce: BrowserCheckRequiredException) {
            updateDownload(
                novelId,
                DownloadProgress(
                    novelId = novelId,
                    label = "Browser check needed",
                    completed = 0,
                    total = 1,
                    isActive = false,
                    error = bce.message,
                    browserCheckUrl = bce.targetUrl,
                    browserCheckSource = bce.sourceName
                )
            )
            Result.failure(bce)
        } catch (e: Exception) {
            updateDownload(novelId, DownloadProgress(novelId, "Failed", 0, 1, false, error = e.message))
            Result.failure(e)
        }
    }

    suspend fun autoFixNovel(novelId: String, config: AutoFixConfig): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val novel = db.novelDao().getById(novelId) ?: return@withContext 0 to 0
        val enriched = metadataAutoFixer.enrich(novel)
        val rules = db.replaceRuleDao().getActiveForNovel(novelId)
        val chapters = db.chapterDao().getChaptersOnce(novelId).filter { it.isDownloaded }
        var totalFixes = 0
        val updated = chapters.map { ch ->
            val src = ch.rawContent.ifBlank { ch.cleanedContent }
            val result = AutoFixEngine.cleanChapter(src, ch.title, config, rules)
            totalFixes += result.report.totalFixes
            ch.copy(
                cleanedContent = result.cleanedText,
                wordCount = result.wordCount,
                autoFixCount = result.report.totalFixes,
                updatedAt = System.currentTimeMillis()
            )
        }
        if (updated.isNotEmpty()) db.chapterDao().upsertAll(updated)
        db.novelDao().upsert(enriched.copy(autoFixApplied = true))
        updated.size to totalFixes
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

    suspend fun checkAllLibraryUpdates(): Int = withContext(Dispatchers.IO) {
        if (!updateCheckGuard.compareAndSet(false, true)) return@withContext 0
        _updateCheckRunning.value = true
        try {
            val novels = db.novelDao().getLibraryOnce()
                .filter { isOnlineSource(it.sourceId) }
            var newChaptersCount = 0
            for (novel in novels) {
                val before = db.chapterDao().countForNovel(novel.id)
                val res = syncNovelDetails(novel.id)
                if (res.isSuccess) {
                    val after = db.chapterDao().countForNovel(novel.id)
                    if (after > before) newChaptersCount += (after - before)
                }
                delay(200L)
            }
            newChaptersCount
        } finally {
            _updateCheckRunning.value = false
            updateCheckGuard.set(false)
        }
    }

    suspend fun exportNovelToEpubFile(novelId: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val novel = db.novelDao().getById(novelId) ?: error("Novel not found")
            val chapters = db.chapterDao().getChaptersOnce(novelId).filter { it.displayContent.isNotBlank() }
            if (chapters.isEmpty()) error("Download chapters before exporting to EPUB.")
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

    fun dismissDownloadBanner(novelId: String) {
        _downloads.update { it - novelId }
    }

    private fun updateDownload(novelId: String, progress: DownloadProgress) {
        _downloads.update { it + (novelId to progress) }
    }

    companion object {
        private val WEB_SERIAL_SOURCE_IDS = SourceNames.BUILT_IN + "rss_serial"
        private val ALL_ONLINE_SOURCE_IDS = WEB_SERIAL_SOURCE_IDS + "opds"

        fun isWebSerialSource(sourceId: String): Boolean =
            sourceId in WEB_SERIAL_SOURCE_IDS || sourceId.startsWith("ext_")

        fun isOnlineSource(sourceId: String): Boolean =
            sourceId in ALL_ONLINE_SOURCE_IDS || sourceId.startsWith("ext_")
    }
}
