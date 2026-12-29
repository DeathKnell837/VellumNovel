package com.deathknell.vellumnovel.data.repository

import com.deathknell.vellumnovel.data.engine.AutoFixEngine
import com.deathknell.vellumnovel.data.engine.AutoFixReport
import com.deathknell.vellumnovel.data.local.AutoFixConfig
import com.deathknell.vellumnovel.data.local.BookmarkEntity
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.ChapterTitleRef
import com.deathknell.vellumnovel.data.local.HighlightNoteEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.ReadingSessionEntity
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.reader.AutoShelf
import com.deathknell.vellumnovel.data.reader.ChapterText
import com.deathknell.vellumnovel.data.reader.MeasuredReading
import com.deathknell.vellumnovel.data.reader.ReaderProblem
import com.deathknell.vellumnovel.data.reader.Spot
import com.deathknell.vellumnovel.data.sources.SourceNames
import com.deathknell.vellumnovel.data.sources.SourceRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

/** A chapter ready to be shown: cleaned, cut into blocks and counted. */
class LoadedChapter(
    val id: String,
    val index: Int,
    val title: String,
    val sourceUrl: String,
    val text: ChapterText,
    val wordCount: Int,
    val report: AutoFixReport
)

data class ChapterSearchHit(
    val chapterIndex: Int,
    val chapterTitle: String,
    val paragraphIndex: Int,
    val before: String,
    val match: String,
    val after: String
)

data class SearchProgress(val hits: List<ChapterSearchHit>, val done: Boolean, val cutShort: Boolean = false)

class ReaderRepository(
    private val db: VellumDatabase,
    private val sources: SourceRegistry
) {
    private data class Key(val chapterId: String, val config: AutoFixConfig, val rules: List<ReplaceRuleEntity>, val rawHash: Int)

    /** The last few chapters, so going on, going back and turning the phone are instant. */
    private val ready = object : LinkedHashMap<Key, LoadedChapter>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, LoadedChapter>?) = size > KEPT_CHAPTERS
    }
    private val busy = ConcurrentHashMap<String, Mutex>()

    suspend fun novel(novelId: String): NovelEntity? = db.novelDao().getById(novelId)

    suspend fun titles(novelId: String): List<ChapterTitleRef> = db.chapterDao().getChapterTitlesOnce(novelId)

    /**
     * Loads a chapter, from the phone or else from its site. With [onPhoneOnly] nothing is fetched
     * and a chapter without text is a failure. Failures are always a [ReaderProblem].
     */
    suspend fun loadChapter(
        novelId: String,
        chapterIndex: Int,
        config: AutoFixConfig,
        onPhoneOnly: Boolean = false
    ): Result<LoadedChapter> {
        // A chapter that is being loaded ahead isn't fetched a second time when the reader gets there.
        val turn = busy.getOrPut("$novelId/$chapterIndex") { Mutex() }
        return try {
            Result.success(withContext(Dispatchers.IO) { turn.withLock { load(novelId, chapterIndex, config, onPhoneOnly) } })
        } catch (e: CancellationException) {
            throw e
        } catch (e: ReaderProblem) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(ReaderProblem.of(e, "", ""))
        }
    }

    private suspend fun load(novelId: String, chapterIndex: Int, config: AutoFixConfig, onPhoneOnly: Boolean): LoadedChapter {
        val novel = db.novelDao().getById(novelId) ?: throw ReaderProblem(ReaderProblem.Kind.BOOK_GONE)
        val site = SourceNames.of(novel.sourceId)
        var chapter = db.chapterDao().getChapter(novelId, chapterIndex) ?: db.chapterDao().getFirstChapter(novelId)
        val rules = db.replaceRuleDao().getActiveForNovel(novelId)
        try {
            if (chapter == null && !onPhoneOnly) chapter = fetchList(novel, chapterIndex)
            if (chapter == null) {
                throw ReaderProblem(if (novel.sourceId == "tracked") ReaderProblem.Kind.NEEDS_FILE else ReaderProblem.Kind.NO_CHAPTERS, site, novel.sourceUrl)
            }
            var raw = chapter.rawContent.ifBlank { chapter.cleanedContent }
            if (raw.isBlank()) {
                if (onPhoneOnly) throw ReaderProblem(ReaderProblem.Kind.EMPTY, site, chapter.sourceUrl)
                raw = fetchText(novel, chapter)
                val cleaned = prepare(chapter, raw, config, rules)
                if (cleaned.text.isEmpty) throw ReaderProblem(ReaderProblem.Kind.EMPTY, site, chapter.sourceUrl)
                db.chapterDao().upsert(
                    chapter.copy(
                        rawContent = raw,
                        cleanedContent = cleaned.text.paragraphs.joinToString("\n\n"),
                        isDownloaded = true,
                        wordCount = cleaned.wordCount,
                        autoFixCount = cleaned.report.totalFixes,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                db.novelDao().refreshChapterCounts(novelId)
                return cleaned
            }
            val loaded = prepare(chapter, raw, config, rules)
            if (loaded.text.isEmpty) throw ReaderProblem(ReaderProblem.Kind.EMPTY, site, chapter.sourceUrl)
            return loaded
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ReaderProblem.of(e, site, chapter?.sourceUrl?.ifBlank { null } ?: novel.sourceUrl)
        }
    }

    private suspend fun prepare(
        chapter: ChapterEntity,
        raw: String,
        config: AutoFixConfig,
        rules: List<ReplaceRuleEntity>
    ): LoadedChapter {
        val key = Key(chapter.id, config, rules, raw.hashCode())
        synchronized(ready) { ready[key] }?.let { return it }
        return withContext(Dispatchers.Default) {
            val fixed = AutoFixEngine.cleanChapter(raw, chapter.title, config, rules)
            LoadedChapter(
                id = chapter.id,
                index = chapter.chapterIndex,
                title = chapter.title,
                sourceUrl = chapter.sourceUrl,
                text = ChapterText(fixed.cleanedText),
                wordCount = fixed.wordCount,
                report = fixed.report
            )
        }.also { synchronized(ready) { ready[key] = it } }
    }

    /** Sources the reader added are read from the database a moment after the app starts. */
    private suspend fun sourceOf(novel: NovelEntity) =
        sources.byId(novel.sourceId) ?: run {
            sources.refreshDynamicSources()
            sources.byId(novel.sourceId)
        }

    private suspend fun fetchText(novel: NovelEntity, chapter: ChapterEntity): String {
        if (SourceNames.isOnPhone(novel.sourceId)) throw ReaderProblem(ReaderProblem.Kind.EMPTY)
        val source = sourceOf(novel)
            ?: throw ReaderProblem(ReaderProblem.Kind.SOURCE_GONE, SourceNames.of(novel.sourceId), chapter.sourceUrl)
        return source.fetchChapterRaw(novel, chapter)
    }

    private suspend fun fetchList(novel: NovelEntity, chapterIndex: Int): ChapterEntity? {
        if (SourceNames.isOnPhone(novel.sourceId)) return null
        val source = sourceOf(novel)
            ?: throw ReaderProblem(ReaderProblem.Kind.SOURCE_GONE, SourceNames.of(novel.sourceId), novel.sourceUrl)
        val now = System.currentTimeMillis()
        val found = source.loadDetails(novel).chapters.map { ref ->
            ChapterEntity(
                id = "${novel.id}_ch_${ref.index}_${ref.sourceUrl.hashCode().toUInt()}",
                novelId = novel.id,
                chapterIndex = ref.index,
                title = ref.title,
                sourceUrl = ref.sourceUrl,
                audioUrl = ref.audioUrl,
                audioDurationSec = ref.audioDurationSec,
                isDownloaded = false,
                updatedAt = now
            )
        }
        if (found.isEmpty()) return null
        db.chapterDao().upsertAll(found)
        db.novelDao().refreshChapterCounts(novel.id)
        return db.chapterDao().getChapter(novel.id, chapterIndex) ?: db.chapterDao().getFirstChapter(novel.id)
    }

    suspend fun saveProgress(novelId: String, spot: Spot) =
        db.novelDao().updateReadProgress(novelId, spot.chapter, spot.paragraph, System.currentTimeMillis())

    /** Returns the new shelf when the book was moved, or null. */
    suspend fun bookOpened(novelId: String, autoShelves: Boolean): Long? =
        moveBook(novelId, autoShelves) { AutoShelf.onOpen(it.categoryId) }

    /** Marks a chapter read. Returns the new shelf when that moved the book, or null. */
    suspend fun chapterRead(novelId: String, chapterId: String, isLast: Boolean, autoShelves: Boolean): Long? {
        db.chapterDao().markRead(chapterId, true)
        return moveBook(novelId, autoShelves) {
            AutoShelf.onChapterEnd(it.categoryId, isLast, AutoShelf.isWhole(it.sourceId, it.status))
        }
    }

    private suspend fun moveBook(novelId: String, enabled: Boolean, choose: (NovelEntity) -> Long?): Long? {
        if (!enabled) return null
        val novel = db.novelDao().getById(novelId)?.takeIf { it.inLibrary } ?: return null
        val to = choose(novel) ?: return null
        db.novelDao().moveNovelsToCategory(listOf(novelId), to)
        return to
    }

    suspend fun addBookmark(novelId: String, spot: Spot, label: String, excerpt: String) {
        db.bookmarkDao().insert(
            BookmarkEntity(
                novelId = novelId,
                chapterIndex = spot.chapter,
                paragraphIndex = spot.paragraph,
                label = label,
                excerpt = excerpt.take(180)
            )
        )
    }

    suspend fun removeBookmark(bookmark: BookmarkEntity) = db.bookmarkDao().delete(bookmark)

    /** Puts back what was just removed, under its old id. */
    suspend fun putBack(bookmark: BookmarkEntity) {
        db.bookmarkDao().insert(bookmark)
    }

    suspend fun saveHighlight(highlight: HighlightNoteEntity) {
        db.highlightDao().insert(highlight)
    }

    suspend fun removeHighlight(highlight: HighlightNoteEntity) = db.highlightDao().delete(highlight)

    suspend fun addRule(rule: ReplaceRuleEntity) {
        db.replaceRuleDao().insert(rule)
    }

    suspend fun removeRule(rule: ReplaceRuleEntity) = db.replaceRuleDao().delete(rule)

    suspend fun logReading(novelId: String, read: MeasuredReading) {
        db.readingSessionDao().insert(
            ReadingSessionEntity(
                novelId = novelId,
                dateIso = LocalDate.now().toString(),
                durationSeconds = read.seconds,
                wordsRead = read.words,
                chaptersCompleted = read.chapters
            )
        )
    }

    /** Finds words in the text that is on the phone. Results come in as they are found. */
    fun searchInBook(novelId: String, query: String): Flow<SearchProgress> = flow {
        val words = query.trim()
        if (words.length < 2) {
            emit(SearchProgress(emptyList(), done = true))
            return@flow
        }
        val like = words.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        val chapters = db.chapterDao().findChaptersWith(novelId, like, MAX_SEARCH_CHAPTERS)
        val hits = ArrayList<ChapterSearchHit>()
        for ((n, index) in chapters.withIndex()) {
            val chapter = db.chapterDao().getChapter(novelId, index) ?: continue
            hits += hitsIn(index, chapter.title, ChapterText.splitParagraphs(chapter.displayContent), words)
            if (hits.size >= MAX_SEARCH_HITS) {
                emit(SearchProgress(hits.take(MAX_SEARCH_HITS), done = true, cutShort = true))
                return@flow
            }
            if (n % 8 == 0) emit(SearchProgress(hits.toList(), done = false))
        }
        emit(SearchProgress(hits, done = true, cutShort = chapters.size == MAX_SEARCH_CHAPTERS))
    }.flowOn(Dispatchers.IO)

    companion object {
        private const val KEPT_CHAPTERS = 6
        private const val MAX_SEARCH_CHAPTERS = 400
        private const val MAX_SEARCH_HITS = 300
        private const val HITS_PER_CHAPTER = 30

        fun hitsIn(chapterIndex: Int, title: String, paragraphs: List<String>, words: String): List<ChapterSearchHit> {
            val out = ArrayList<ChapterSearchHit>()
            for ((p, text) in paragraphs.withIndex()) {
                val at = text.indexOf(words, ignoreCase = true)
                if (at < 0) continue
                val end = at + words.length
                var from = (at - 50).coerceAtLeast(0)
                while (from > 0 && !text[from - 1].isWhitespace()) from--
                val to = (end + 80).coerceAtMost(text.length)
                out += ChapterSearchHit(
                    chapterIndex, title, p,
                    before = (if (from > 0) "…" else "") + text.substring(from, at).replace('\n', ' '),
                    match = text.substring(at, end),
                    after = text.substring(end, to).replace('\n', ' ') + if (to < text.length) "…" else ""
                )
                if (out.size == HITS_PER_CHAPTER) break
            }
            // Only the title matches.
            if (out.isEmpty() && title.contains(words, ignoreCase = true)) out += ChapterSearchHit(chapterIndex, title, 0, "", "", paragraphs.firstOrNull().orEmpty().take(130))
            return out
        }
    }
}
