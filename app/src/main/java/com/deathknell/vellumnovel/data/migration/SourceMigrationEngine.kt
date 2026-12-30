package com.deathknell.vellumnovel.data.migration

import androidx.room.withTransaction
import com.deathknell.vellumnovel.data.edits.NovelEdits
import com.deathknell.vellumnovel.data.edits.details
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.ChapterRow
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.network.BrowserCheckRequiredException
import com.deathknell.vellumnovel.data.sources.NovelSource
import com.deathknell.vellumnovel.data.sources.RemoteChapterRef
import com.deathknell.vellumnovel.data.sources.RemoteNovelDetails
import com.deathknell.vellumnovel.data.sources.SourceNames
import com.deathknell.vellumnovel.data.sources.SourceRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

enum class MigrationEligibility {
    RECOMMENDED,     // as many chapters as now, or more
    FEWER_CHAPTERS   // only moved to when the reader says so after a warning
}

data class SourceMigrationCandidate(
    val novel: NovelEntity,
    val sourceName: String,
    val titleSimilarity: Float,
    val verifiedChapterCount: Int,
    val currentChapterCount: Int,
    val eligibility: MigrationEligibility,
    /** Null when one of the two authors is not known. */
    val sameAuthor: Boolean? = null,
    /** What the site answered during the search, so moving doesn't ask again. */
    val details: RemoteNovelDetails? = null
) {
    val chapterDelta: Int get() = verifiedChapterCount - currentChapterCount
}

/** A site that wants its human check first. */
data class SiteCheckNeeded(val sourceName: String, val url: String)

data class MoveSearch(
    val candidates: List<SourceMigrationCandidate>,
    val checks: List<SiteCheckNeeded> = emptyList(),
    /** Names of sites that didn't answer. */
    val unreachable: List<String> = emptyList(),
    val searched: List<String> = emptyList()
)

class FewerChaptersException(val found: Int, val current: Int) :
    IllegalStateException("The other site has $found chapters and this book has $current.")

data class BatchMigrationReport(
    val totalChecked: Int,
    val autoMigrated: Int,
    val skippedLowerChapters: Int,
    val noMatchFound: Int,
    val details: List<String>
)

/**
 * Moves a book to another source and brings along what belongs to the reader: place, read marks,
 * bookmarks, highlights, notes, text rules, shelf, NSFW choice, own title and cover, reading time.
 */
object SourceMigrationEngine {

    val DEFAULT_MIGRATION_SOURCES = SourceNames.BUILT_IN
    private const val SITE_TIMEOUT_MS = 40_000L

    fun evaluateEligibility(currentChapterCount: Int, candidateChapterCount: Int): MigrationEligibility = when {
        candidateChapterCount <= 0 -> MigrationEligibility.FEWER_CHAPTERS
        candidateChapterCount >= currentChapterCount -> MigrationEligibility.RECOMMENDED
        else -> MigrationEligibility.FEWER_CHAPTERS
    }

    suspend fun findCandidates(
        currentNovel: NovelEntity,
        sources: SourceRegistry,
        enabledSourceIds: Set<String> = DEFAULT_MIGRATION_SOURCES
    ): List<SourceMigrationCandidate> = search(currentNovel, sources, enabledSourceIds = enabledSourceIds).candidates

    /** With [query] the reader's own words are searched, and looser matches are shown too. */
    suspend fun search(
        currentNovel: NovelEntity,
        sources: SourceRegistry,
        query: String? = null,
        enabledSourceIds: Set<String> = DEFAULT_MIGRATION_SOURCES
    ): MoveSearch = searchIn(
        currentNovel,
        sources.pins.value.choose(
            sources.allSources.filter { (it.meta.id in enabledSourceIds || it.meta.id.startsWith("ext_")) && it.meta.id != currentNovel.sourceId }
        ),
        query
    )

    private class SiteAnswer(
        val found: List<SourceMigrationCandidate> = emptyList(),
        val check: SiteCheckNeeded? = null,
        val failed: Boolean = false
    )

    internal suspend fun searchIn(currentNovel: NovelEntity, targets: List<NovelSource>, query: String? = null): MoveSearch =
        withContext(Dispatchers.IO) {
            val ownWords = query?.trim()?.takeIf { it.isNotEmpty() && !it.equals(currentNovel.title, ignoreCase = true) }
            // Plugins run in engines of their own, and only a few fit in the phone's memory together.
            val gate = Semaphore(5)
            val answers = coroutineScope {
                targets.map { src ->
                    async {
                        try {
                            suspend fun look() = withTimeout(SITE_TIMEOUT_MS) { SiteAnswer(found = searchOne(currentNovel, src, ownWords)) }
                            if (src.meta.id.startsWith("ext_")) gate.withPermit { look() } else look()
                        } catch (check: BrowserCheckRequiredException) {
                            SiteAnswer(check = SiteCheckNeeded(src.meta.displayName, check.targetUrl))
                        } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
                            SiteAnswer(failed = true)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            SiteAnswer(failed = true)
                        }
                    }
                }.awaitAll()
            }
            MoveSearch(
                candidates = answers.flatMap { it.found }.sortedWith(
                    compareBy<SourceMigrationCandidate> { it.eligibility != MigrationEligibility.RECOMMENDED }
                        .thenBy { it.sameAuthor == false }
                        .thenByDescending { it.titleSimilarity }
                        .thenByDescending { it.verifiedChapterCount }
                ),
                checks = answers.mapNotNull { it.check },
                unreachable = targets.zip(answers).filter { it.second.failed }.map { it.first.meta.displayName },
                searched = targets.map { it.meta.displayName }
            )
        }

    private suspend fun searchOne(current: NovelEntity, src: NovelSource, ownWords: String?): List<SourceMigrationCandidate> {
        val sanitized = QuickNovelBackupParser.sanitizeFilename(current.title).lowercase()
        val normTitle = MigrationReconciler.normalizeTitle(current.title)
        val normAuthor = MigrationReconciler.normalizeAuthor(current.author)
        val currentCount = current.totalChapters.coerceAtLeast(0)
        val hits = src.search(ownWords ?: current.title, page = 1)
            .map { hit ->
                val score = MigrationReconciler.matchScore(sanitized, normTitle, normAuthor, hit)
                hit to if (score > 0f) score else tokenOverlap(normTitle, MigrationReconciler.normalizeTitle(hit.title))
            }
            .filter { ownWords != null || it.second >= 0.72f }
            .sortedByDescending { it.second }
            .take(if (ownWords != null) 3 else 2)
        return hits.mapNotNull { (hit, score) ->
            // Search pages count locked chapters too. Only the book's own page says what can be read.
            val details = try {
                src.loadDetails(hit)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (check: BrowserCheckRequiredException) {
                throw check
            } catch (_: Exception) {
                return@mapNotNull null
            }
            val count = details.chapters.size
            if (count == 0) return@mapNotNull null
            val author = MigrationReconciler.normalizeAuthor(details.novel.author)
            SourceMigrationCandidate(
                novel = details.novel.copy(totalChapters = count),
                sourceName = src.meta.displayName,
                titleSimilarity = score,
                verifiedChapterCount = count,
                currentChapterCount = currentCount,
                eligibility = evaluateEligibility(currentCount, count),
                sameAuthor = if (author.isEmpty() || normAuthor.isEmpty()) null else author == normAuthor,
                details = details
            )
        }
    }

    suspend fun migrateNovelSource(
        db: VellumDatabase,
        sources: SourceRegistry,
        oldNovelId: String,
        candidate: SourceMigrationCandidate,
        allowLowerChapters: Boolean = false,
        keepSavedText: Boolean = true,
        edits: NovelEdits? = null
    ): Result<NovelEntity> = withContext(Dispatchers.IO) {
        try {
            val details = candidate.details
                ?: sources.byId(candidate.novel.sourceId)?.loadDetails(candidate.novel)
                ?: error("The source ${candidate.novel.sourceId} is not in the app.")
            Result.success(moveTo(db, oldNovelId, details, allowLowerChapters, keepSavedText, edits))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Local books that may be [novel], for a book that came from a list and still needs its file. */
    suspend fun similarOnPhone(db: VellumDatabase, novel: NovelEntity, otherTitle: String? = null): List<NovelEntity> = withContext(Dispatchers.Default) {
        val wanted = setOfNotNull(novel.title, otherTitle).map(MigrationReconciler::normalizeTitle)
        db.novelDao().getLibraryOnce()
            .filter { it.sourceId == "local" && it.id != novel.id && it.totalChapters > 0 }
            .map { book -> book to wanted.maxOf { tokenOverlap(it, MigrationReconciler.normalizeTitle(book.title)) } }
            .filter { it.second >= 0.6f }
            .sortedByDescending { it.second }
            .take(4)
            .map { it.first }
    }

    /** Joins a book that has no chapters with one that is already in the app. The second keeps its text. */
    suspend fun joinWithBook(db: VellumDatabase, fromId: String, toId: String, edits: NovelEdits? = null): Result<NovelEntity> =
        withContext(Dispatchers.IO) {
            try {
                val to = db.novelDao().getById(toId) ?: error("The other book is not in the app any more.")
                val chapters = db.chapterDao().getChapterRowsOnce(toId).map { RemoteChapterRef(it.chapterIndex, it.title, it.sourceUrl) }
                Result.success(moveTo(db, fromId, RemoteNovelDetails(to, chapters), allowLowerChapters = true, keepSavedText = false, edits = edits))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /** All or nothing: if anything goes wrong the old book is still there, untouched. */
    internal suspend fun moveTo(
        db: VellumDatabase,
        oldNovelId: String,
        details: RemoteNovelDetails,
        allowLowerChapters: Boolean = false,
        keepSavedText: Boolean = true,
        edits: NovelEdits? = null
    ): NovelEntity {
        val old = db.novelDao().getById(oldNovelId) ?: error("The book is not in the app any more.")
        val refs = details.chapters.sortedBy { it.index }
        val newId = details.novel.id
        check(refs.isNotEmpty()) { "The other site has no chapters for this book." }
        check(newId != oldNovelId) { "The book is already on that site." }

        val oldRows = db.chapterDao().getChapterRowsOnce(oldNovelId)
        val currentCount = maxOf(old.totalChapters, oldRows.size)
        if (!allowLowerChapters && refs.size < currentCount) throw FewerChaptersException(refs.size, currentCount)

        val plan = planMove(old, oldRows, refs)
        // Written first, so being cut off right after the move can't lose the reader's own title or cover.
        val undoEdits = edits?.copyTo(oldNovelId, newId, details.novel.details())
        try {
            db.withTransaction { moveInside(db, old, oldRows, refs, details, plan, keepSavedText) }
        } catch (e: Throwable) {
            withContext(NonCancellable) { undoEdits?.invoke() }
            throw e
        }
        edits?.reapply(db, newId)
        edits?.forget(oldNovelId)
        return db.novelDao().getById(newId) ?: error("The book could not be moved.")
    }

    private suspend fun moveInside(
        db: VellumDatabase,
        old: NovelEntity,
        oldRows: List<ChapterRow>,
        refs: List<RemoteChapterRef>,
        details: RemoteNovelDetails,
        plan: MovePlan,
        keepSavedText: Boolean
    ) {
        val oldNovelId = old.id
        val newId = details.novel.id
        val already = db.novelDao().getById(newId)
        val alreadyRows = if (already != null) db.chapterDao().getChapterRowsOnce(newId) else emptyList()
        val now = System.currentTimeMillis()

        val furtherThere = already != null && already.lastReadAt > 0L && already.lastReadChapterIndex > plan.readingIndex
        val moved = details.novel.copy(
            author = details.novel.author.takeIf { it.isNotBlank() && it != "Unknown Author" } ?: old.author,
            synopsis = details.novel.synopsis.ifBlank { old.synopsis },
            tagsCsv = details.novel.tagsCsv.ifBlank { old.tagsCsv },
            localCoverPath = already?.localCoverPath ?: if (details.novel.coverUrl.isNullOrBlank()) old.localCoverPath else null,
            rating = if (details.novel.rating > 0f) details.novel.rating else old.rating,
            categoryId = if (old.inLibrary || already == null) old.categoryId else already.categoryId,
            inLibrary = old.inLibrary || already?.inLibrary == true,
            totalChapters = refs.size,
            lastReadChapterIndex = if (furtherThere) already!!.lastReadChapterIndex else plan.readingIndex,
            lastReadParagraphIndex = if (furtherThere) already!!.lastReadParagraphIndex else plan.readingParagraph,
            lastReadAt = maxOf(old.lastReadAt, already?.lastReadAt ?: 0L),
            addedAt = old.addedAt,
            updatedAt = now,
            userNotes = listOfNotNull(old.userNotes, already?.userNotes)
                .map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n\n")
        )
        db.novelDao().upsert(moved)

        val taken = alreadyRows.mapTo(HashSet()) { it.chapterIndex }
        // A few at a time, because each one can carry the text of a whole chapter.
        for (group in refs.filter { it.index !in taken }.chunked(20)) {
            db.chapterDao().upsertAll(group.map { ref ->
                val from = if (keepSavedText) plan.textFrom[ref.index] else null
                newChapter(newId, ref, ref.index in plan.readIndexes, from?.let { db.chapterDao().getById(it) }, now)
            })
        }
        val readThere = alreadyRows.filter { it.chapterIndex in plan.readIndexes && !it.isRead }.map { it.id }
        readThere.chunked(500).forEach { db.chapterDao().markReadIds(it, true) }

        val bookmarks = db.bookmarkDao().observeByNovel(oldNovelId).first()
        db.bookmarkDao().insertAll(bookmarks.map {
            val to = plan.placeOf(it.chapterIndex)
            it.copy(novelId = newId, chapterIndex = to.newIndex, paragraphIndex = if (to.sure) it.paragraphIndex else 0)
        })
        val highlights = db.highlightDao().observeByNovel(oldNovelId).first()
        db.highlightDao().insertAll(highlights.map {
            val to = plan.placeOf(it.chapterIndex)
            it.copy(novelId = newId, chapterIndex = to.newIndex, paragraphIndex = if (to.sure) it.paragraphIndex else 0)
        })
        db.replaceRuleDao().migrateNovelId(oldNovelId, newId)
        db.readingSessionDao().migrateNovelId(oldNovelId, newId)

        // Same as ContentRatingRepository.moveRating, inside the transaction.
        val choice = db.contentRatingDao().getById(oldNovelId)?.userChoice
        if (choice != null && db.contentRatingDao().getById(newId)?.userChoice == null) {
            db.contentRatingDao().saveUserChoice(listOf(newId), choice)
        }
        db.contentRatingDao().deleteById(oldNovelId)
        db.nsfwKindDao().moveMarks(oldNovelId, newId)
        db.chapterUpdateDao().deleteByNovelId(oldNovelId)
        db.chapterDao().deleteByNovelId(oldNovelId)
        db.novelDao().deleteById(oldNovelId)
        db.novelDao().refreshChapterCounts(newId)
    }

    private fun newChapter(novelId: String, ref: RemoteChapterRef, isRead: Boolean, text: ChapterEntity?, now: Long) =
        ChapterEntity(
            id = "${novelId}_ch_${ref.index}_${ref.sourceUrl.hashCode().toUInt()}",
            novelId = novelId,
            chapterIndex = ref.index,
            title = ref.title,
            sourceUrl = ref.sourceUrl,
            audioUrl = ref.audioUrl,
            audioDurationSec = ref.audioDurationSec,
            rawContent = text?.rawContent.orEmpty(),
            cleanedContent = text?.cleanedContent.orEmpty(),
            isDownloaded = text != null && text.displayContent.isNotBlank(),
            isRead = isRead,
            wordCount = text?.wordCount ?: 0,
            autoFixCount = text?.autoFixCount ?: 0,
            updatedAt = now
        )

    internal class MovePlan(
        val readingIndex: Int,
        val readingParagraph: Int,
        val readIndexes: Set<Int>,
        /** New chapter index to the id of the old chapter with the same text. */
        val textFrom: Map<Int, String>,
        private val places: Map<Int, ChapterMatch>,
        private val lastIndex: Int
    ) {
        fun placeOf(oldIndex: Int): ChapterMatch =
            // A book without a chapter list has only its numbers to go by, so they are taken as they are.
            places[oldIndex] ?: ChapterMatch(oldIndex.coerceIn(0, lastIndex), sure = places.isEmpty() && oldIndex <= lastIndex)
    }

    internal fun planMove(old: NovelEntity, oldRows: List<ChapterRow>, refs: List<RemoteChapterRef>): MovePlan {
        val lastIndex = refs.last().index
        val started = old.lastReadAt > 0L || old.lastReadChapterIndex > 0
        if (oldRows.isEmpty()) {
            // Came from a list without chapters, so only the chapter number is known.
            val at = old.lastReadChapterIndex.coerceIn(0, lastIndex)
            return MovePlan(
                readingIndex = at,
                readingParagraph = if (old.lastReadChapterIndex <= lastIndex) old.lastReadParagraphIndex else 0,
                readIndexes = if (started) refs.map { it.index }.filter { it <= at }.toSet() else emptySet(),
                textFrom = emptyMap(),
                places = emptyMap(),
                lastIndex = lastIndex
            )
        }
        val matches = ChapterMatcher.align(oldRows.map { it.title }, refs.map { it.title })
        val places = HashMap<Int, ChapterMatch>()
        val textFrom = HashMap<Int, String>()
        val readAt = java.util.TreeSet<Int>() // positions in refs
        var readRunOpen = false
        var lastReadAt = -1
        oldRows.forEachIndexed { i, row ->
            val match = matches[i]
            if (match == null) return@forEachIndexed
            val newIndex = refs[match.newIndex].index
            places[row.chapterIndex] = ChapterMatch(newIndex, match.sure)
            if (match.sure && row.isDownloaded) textFrom[newIndex] = row.id
            if (row.isRead) {
                // A site can cut one chapter in two. What lies between two read chapters is read.
                if (readRunOpen) for (p in lastReadAt + 1 until match.newIndex) readAt.add(p)
                readAt.add(match.newIndex)
                lastReadAt = match.newIndex
            }
            readRunOpen = row.isRead
        }
        val here = places[old.lastReadChapterIndex]
        return MovePlan(
            readingIndex = here?.newIndex ?: old.lastReadChapterIndex.coerceIn(0, lastIndex),
            readingParagraph = if (here?.sure == true) old.lastReadParagraphIndex else 0,
            readIndexes = readAt.mapTo(HashSet()) { refs[it].index },
            textFrom = textFrom,
            places = places,
            lastIndex = lastIndex
        )
    }

    suspend fun batchAutoMigrateTracked(
        db: VellumDatabase,
        sources: SourceRegistry,
        onProgress: (done: Int, total: Int, title: String) -> Unit = { _, _, _ -> }
    ): BatchMigrationReport = withContext(Dispatchers.IO) {
        val tracked = db.novelDao().getTrackedNovels()
        var moved = 0
        var skippedLower = 0
        var noMatch = 0
        val notes = mutableListOf<String>()

        tracked.forEachIndexed { idx, novel ->
            onProgress(idx + 1, tracked.size, novel.title)
            // Nobody looks at each match here, so a different author is never accepted.
            val alike = findCandidates(novel, sources).filter { it.titleSimilarity >= 0.88f && it.sameAuthor != false }
            val best = alike.firstOrNull { it.eligibility == MigrationEligibility.RECOMMENDED }
            if (best != null) {
                val res = migrateNovelSource(db, sources, novel.id, best)
                if (res.isSuccess) {
                    moved++
                    notes.add("${novel.title}: moved to ${best.sourceName}, ${best.verifiedChapterCount} chapters")
                } else {
                    skippedLower++
                    notes.add("${novel.title}: could not be moved")
                }
            } else if (alike.isNotEmpty()) {
                skippedLower++
                notes.add("${novel.title}: left alone, ${alike.first().sourceName} has only ${alike.first().verifiedChapterCount} of ${novel.totalChapters} chapters")
            } else {
                noMatch++
            }
        }
        BatchMigrationReport(tracked.size, moved, skippedLower, noMatch, notes)
    }

    private fun tokenOverlap(a: String, b: String): Float {
        if (a.isBlank() || b.isBlank()) return 0f
        if (a == b) return 1f
        val aSet = a.split(' ').filter { it.length >= 2 }.toSet()
        val bSet = b.split(' ').filter { it.length >= 2 }.toSet()
        if (aSet.size < 2 || bSet.size < 2) return 0f
        return aSet.intersect(bSet).size.toFloat() / aSet.union(bSet).size
    }
}
