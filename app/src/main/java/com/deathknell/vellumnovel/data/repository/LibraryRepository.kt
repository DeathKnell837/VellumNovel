package com.deathknell.vellumnovel.data.repository

import android.content.Context
import com.deathknell.vellumnovel.data.engine.AutoFixEngine
import com.deathknell.vellumnovel.data.engine.ChapterAutoSplitter
import com.deathknell.vellumnovel.data.engine.EpubExporter
import com.deathknell.vellumnovel.data.engine.EpubParser
import com.deathknell.vellumnovel.data.engine.MetadataAutoFixer
import com.deathknell.vellumnovel.data.local.AutoFixConfig
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.sources.SourceRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File

data class DownloadProgress(
    val novelId: String,
    val label: String,
    val completed: Int,
    val total: Int,
    val isActive: Boolean,
    val error: String? = null
)

class LibraryRepository(
    private val context: Context,
    private val db: VellumDatabase,
    private val sources: SourceRegistry,
    private val metadataAutoFixer: MetadataAutoFixer
) {
    private val _downloads = MutableStateFlow<Map<String, DownloadProgress>>(emptyMap())
    val downloads: StateFlow<Map<String, DownloadProgress>> = _downloads.asStateFlow()

    suspend fun cacheSearchResult(novel: NovelEntity): NovelEntity {
        val existing = db.novelDao().getById(novel.id)
        if (existing != null) return existing
        db.novelDao().upsert(novel)
        return novel
    }

    suspend fun syncNovelDetails(novelId: String): Result<NovelEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val current = db.novelDao().getById(novelId) ?: error("Novel not found")
            val source = sources.byId(current.sourceId) ?: return@runCatching current
            val details = source.loadDetails(current)
            val existingChapters = db.chapterDao().getChaptersOnce(novelId).associateBy { it.chapterIndex }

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
                updatedAt = System.currentTimeMillis()
            )
            db.novelDao().upsert(mergedNovel)

            // Only overwrite chapter placeholders if we don't already have unpacked offline chapters
            val hasUnpackedMulti = existingChapters.size > 1 && existingChapters.values.any { it.isDownloaded }
            if (!hasUnpackedMulti || source.meta.id == "rss_serial" || source.meta.id == "wikisource" || source.meta.id == "librivox") {
                val now = System.currentTimeMillis()
                val chapterEntities = details.chapters.map { ref ->
                    val prev = existingChapters[ref.index]
                    if (prev != null && prev.isDownloaded) {
                        prev.copy(
                            title = ref.title.ifBlank { prev.title },
                            audioUrl = ref.audioUrl ?: prev.audioUrl,
                            audioDurationSec = if (ref.audioDurationSec > 0) ref.audioDurationSec else prev.audioDurationSec
                        )
                    } else {
                        ChapterEntity(
                            id = "${novelId}_ch_${ref.index}",
                            novelId = novelId,
                            chapterIndex = ref.index,
                            title = ref.title,
                            sourceUrl = ref.sourceUrl,
                            audioUrl = ref.audioUrl,
                            audioDurationSec = ref.audioDurationSec,
                            isDownloaded = false,
                            isRead = prev?.isRead ?: false,
                            updatedAt = now
                        )
                    }
                }
                if (chapterEntities.isNotEmpty()) {
                    db.chapterDao().upsertAll(chapterEntities)
                }
            }
            db.novelDao().refreshChapterCounts(novelId)
            db.novelDao().getById(novelId) ?: mergedNovel
        }
    }

    suspend fun downloadNovelOffline(novelId: String, config: AutoFixConfig): Result<Int> = withContext(Dispatchers.IO) {
        val novel = db.novelDao().getById(novelId) ?: return@withContext Result.failure(IllegalStateException("Novel not found"))
        val source = sources.byId(novel.sourceId) ?: return@withContext Result.failure(IllegalStateException("Local novel already offline"))
        val rules = db.replaceRuleDao().getActiveForNovel(novelId)
        val now = System.currentTimeMillis()

        try {
            updateDownload(novelId, DownloadProgress(novelId, "Connecting to ${source.meta.shortName}…", 0, 1, true))

            // Prefer full EPUB download & unpacking for book-based sources
            if (source.meta.id in setOf("gutenberg", "standard_ebooks", "internet_archive", "opds")) {
                updateDownload(novelId, DownloadProgress(novelId, "Downloading EPUB…", 0, 1, true))
                val epubBytes = source.downloadFullEpub(novel)
                if (epubBytes != null) {
                    updateDownload(novelId, DownloadProgress(novelId, "Unpacking & Auto-Fixing chapters…", 1, 2, true))
                    val parsed = EpubParser.parseBytes(epubBytes, novel.title, config, rules)
                    val coverPath = EpubParser.saveCoverIfPresent(parsed.coverBytes, context.filesDir, novelId)
                    val entities = parsed.chapters.mapIndexed { idx, ch ->
                        ChapterEntity(
                            id = "${novelId}_ch_$idx",
                            novelId = novelId,
                            chapterIndex = idx,
                            title = ch.title,
                            rawContent = ch.rawHtml,
                            cleanedContent = ch.cleanedText,
                            isDownloaded = true,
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
                    updateDownload(novelId, DownloadProgress(novelId, "Downloaded ${entities.size} chapters", entities.size, entities.size, false))
                    return@withContext Result.success(entities.size)
                } else {
                    // Failover to HTML/TXT single-file download + ChapterAutoSplitter!
                    updateDownload(novelId, DownloadProgress(novelId, "EPUB unavailable — trying text failover…", 0, 1, true))
                    val placeholder = db.chapterDao().getChaptersOnce(novelId).firstOrNull()
                        ?: ChapterEntity(id = "${novelId}_ch_0", novelId = novelId, chapterIndex = 0, title = novel.title)
                    val raw = source.fetchChapterRaw(novel, placeholder)
                    val plain = AutoFixEngine.extractHtmlToText(raw)
                    val split = ChapterAutoSplitter.splitAndClean(plain, novel.title, config, rules)
                    val entities = split.mapIndexed { idx, (t, r, cleaned) ->
                        ChapterEntity(
                            id = "${novelId}_ch_$idx",
                            novelId = novelId,
                            chapterIndex = idx,
                            title = t,
                            rawContent = r,
                            cleanedContent = cleaned.cleanedText,
                            isDownloaded = true,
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
                    updateDownload(novelId, DownloadProgress(novelId, "Downloaded ${entities.size} chapters (failover)", entities.size, entities.size, false))
                    return@withContext Result.success(entities.size)
                }
            }

            // Chapter-by-chapter download (Wikisource, RSS Serial, etc.)
            var chapters = db.chapterDao().getChaptersOnce(novelId)
            if (chapters.isEmpty()) {
                syncNovelDetails(novelId)
                chapters = db.chapterDao().getChaptersOnce(novelId)
            }
            val pending = chapters.filter { !it.isDownloaded }
            if (pending.isEmpty()) {
                updateDownload(novelId, DownloadProgress(novelId, "Already downloaded", chapters.size, chapters.size, false))
                return@withContext Result.success(0)
            }
            var done = 0
            for (ch in pending) {
                updateDownload(novelId, DownloadProgress(novelId, "Downloading ${ch.title}", done, pending.size, true))
                val raw = runCatching { source.fetchChapterRaw(novel, ch) }.getOrNull() ?: continue
                val cleaned = AutoFixEngine.cleanChapter(raw, ch.title, config, rules)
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
        val novels = db.novelDao().getLibraryOnce()
            .filter { it.sourceId == "rss_serial" || it.sourceId == "wikisource" || it.sourceId == "opds" }
        var newChaptersCount = 0
        for (novel in novels) {
            val before = db.chapterDao().getChaptersOnce(novel.id).size
            syncNovelDetails(novel.id)
            val after = db.chapterDao().getChaptersOnce(novel.id).size
            if (after > before) newChaptersCount += (after - before)
        }
        newChaptersCount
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
}
