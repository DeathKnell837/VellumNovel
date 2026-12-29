package com.deathknell.vellumnovel.data.repository

import com.deathknell.vellumnovel.data.engine.AutoFixEngine
import com.deathknell.vellumnovel.data.engine.AutoFixReport
import com.deathknell.vellumnovel.data.local.AutoFixConfig
import com.deathknell.vellumnovel.data.local.BookmarkEntity
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.HighlightNoteEntity
import com.deathknell.vellumnovel.data.local.ReadingSessionEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.sources.SourceRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

data class LoadedChapter(
    val chapter: ChapterEntity,
    val displayText: String,
    val report: AutoFixReport,
    val wordCount: Int
)

data class ChapterSearchHit(
    val chapterIndex: Int,
    val chapterTitle: String,
    val snippet: String,
    val paragraphIndex: Int = 0
)

class ReaderRepository(
    private val db: VellumDatabase,
    private val sources: SourceRegistry
) {
    suspend fun loadChapter(
        novelId: String,
        chapterIndex: Int,
        config: AutoFixConfig
    ): Result<LoadedChapter> = withContext(Dispatchers.IO) {
        try {
            val novel = db.novelDao().getById(novelId) ?: error("Novel not found")
            var chapter = db.chapterDao().getChapter(novelId, chapterIndex)
                ?: db.chapterDao().getChaptersOnce(novelId).firstOrNull()

            if (chapter == null && novel.sourceId !in setOf("local", "tracked")) {
                val source = sources.byId(novel.sourceId)
                if (source != null) {
                    val details = source.loadDetails(novel)
                    val now = System.currentTimeMillis()
                    val entities = details.chapters.map { ref ->
                        ChapterEntity(
                            id = "${novelId}_ch_${ref.index}_${ref.sourceUrl.hashCode().toUInt()}",
                            novelId = novelId,
                            chapterIndex = ref.index,
                            title = ref.title,
                            sourceUrl = ref.sourceUrl,
                            audioUrl = ref.audioUrl,
                            audioDurationSec = ref.audioDurationSec,
                            isDownloaded = false,
                            updatedAt = now
                        )
                    }
                    if (entities.isNotEmpty()) {
                        db.chapterDao().upsertAll(entities)
                        db.novelDao().refreshChapterCounts(novelId)
                    }
                    chapter = db.chapterDao().getChapter(novelId, chapterIndex)
                        ?: db.chapterDao().getChaptersOnce(novelId).firstOrNull()
                }
            }

            chapter ?: error("No chapters available yet. Try downloading this book first.")

            val rules = db.replaceRuleDao().getActiveForNovel(novelId)
            var raw = chapter.rawContent.ifBlank { chapter.cleanedContent }

            if (raw.isBlank()) {
                val source = sources.byId(novel.sourceId) ?: error("Chapter content is empty.")
                raw = source.fetchChapterRaw(novel, chapter)
                val cleaned = AutoFixEngine.cleanChapter(raw, chapter.title, config, rules)
                if (raw.isBlank() || cleaned.cleanedText.isBlank()) {
                    error("Chapter text was empty — tap Retry or Open in Browser.")
                }
                chapter = chapter.copy(
                    rawContent = raw,
                    cleanedContent = cleaned.cleanedText,
                    isDownloaded = true,
                    wordCount = cleaned.wordCount,
                    autoFixCount = cleaned.report.totalFixes,
                    updatedAt = System.currentTimeMillis()
                )
                db.chapterDao().upsert(chapter)
                db.novelDao().refreshChapterCounts(novelId)
                return@withContext Result.success(LoadedChapter(chapter, cleaned.cleanedText, cleaned.report, cleaned.wordCount))
            }

            // Re-run AutoFix live with user's active settings so toggles reflect immediately!
            val result = AutoFixEngine.cleanChapter(raw, chapter.title, config, rules)
            Result.success(
                LoadedChapter(
                    chapter = chapter.copy(cleanedContent = result.cleanedText, wordCount = result.wordCount, autoFixCount = result.report.totalFixes),
                    displayText = result.cleanedText,
                    report = result.report,
                    wordCount = result.wordCount
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveProgress(novelId: String, chapterId: String, chapterIndex: Int, paragraphIndex: Int, markRead: Boolean = false) {
        db.novelDao().updateReadProgress(novelId, chapterIndex, paragraphIndex, System.currentTimeMillis())
        if (markRead) db.chapterDao().markRead(chapterId, true)
    }

    suspend fun addBookmark(novelId: String, chapterIndex: Int, paragraphIndex: Int, label: String, excerpt: String) {
        db.bookmarkDao().insert(
            BookmarkEntity(
                novelId = novelId,
                chapterIndex = chapterIndex,
                paragraphIndex = paragraphIndex,
                label = label,
                excerpt = excerpt.take(180)
            )
        )
    }

    suspend fun addHighlight(novelId: String, chapterIndex: Int, paragraphIndex: Int, quote: String, note: String, colorHex: String) {
        db.highlightDao().insert(
            HighlightNoteEntity(
                novelId = novelId,
                chapterIndex = chapterIndex,
                paragraphIndex = paragraphIndex,
                quoteText = quote,
                noteText = note,
                colorHex = colorHex
            )
        )
    }

    suspend fun logReadingSession(novelId: String, durationSeconds: Long, wordsRead: Int, chaptersCompleted: Int) {
        if (durationSeconds < 5L && wordsRead <= 0) return
        db.readingSessionDao().insert(
            ReadingSessionEntity(
                novelId = novelId,
                dateIso = LocalDate.now().toString(),
                durationSeconds = durationSeconds,
                wordsRead = wordsRead.coerceAtLeast(0),
                chaptersCompleted = chaptersCompleted.coerceAtLeast(0)
            )
        )
    }

    suspend fun searchInBook(novelId: String, query: String): List<ChapterSearchHit> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.length < 2) return@withContext emptyList()
        val matches = db.chapterDao().searchInNovel(novelId, q)
        matches.map { ch ->
            val body = ch.displayContent
            val paragraphs = body.split(Regex("\\n\\s*\\n+")).map { it.trim() }.filter { it.isNotEmpty() }
            val pIdx = paragraphs.indexOfFirst { it.contains(q, ignoreCase = true) }.coerceAtLeast(0)
            val idx = body.indexOf(q, ignoreCase = true)
            val snippet = if (idx >= 0) {
                val start = (idx - 45).coerceAtLeast(0)
                val end = (idx + q.length + 75).coerceAtMost(body.length)
                "…" + body.substring(start, end).replace('\n', ' ').trim() + "…"
            } else {
                ch.title
            }
            ChapterSearchHit(ch.chapterIndex, ch.title, snippet, pIdx)
        }
    }
}
