package com.deathknell.vellumnovel.data.engine

import com.deathknell.vellumnovel.data.local.BookmarkEntity
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.ContentRatingEntity
import com.deathknell.vellumnovel.data.local.HighlightNoteEntity
import com.deathknell.vellumnovel.data.local.NovelEntity

/** The rules for putting a saved library into one that already has books. No Android, no database. */
object BackupMerge {

    /** Imported from a file on the phone, so its text can only come from that file. */
    fun isFromFile(novel: NovelEntity): Boolean = novel.sourceId == "local"

    /**
     * How a book goes in when the phone does not have it yet. Without its text it becomes a book that
     * waits for its file: adding the file again puts the text back under the same id, so the place,
     * bookmarks and shelf fit. The hash is cleared, or that import would be skipped as a duplicate.
     */
    fun asNew(book: BackupBook, shelfId: Long): NovelEntity {
        val n = book.novel.copy(categoryId = shelfId, localCoverPath = null)
        return if (book.hasText) n else n.copy(sourceId = "tracked", contentHash = null, downloadedChapters = 0, autoFixApplied = false)
    }

    /** [mine] is on the phone, [saved] is in the backup. Newer progress wins, my own words stay. */
    fun merge(mine: NovelEntity, saved: BackupBook, savedShelfId: Long): NovelEntity {
        val s = saved.novel
        val takeProgress = s.lastReadAt > mine.lastReadAt ||
            (s.lastReadAt == mine.lastReadAt && place(s) > place(mine))
        val takeText = mine.isTrackedOnly && saved.hasText && s.sourceId != "tracked"
        return mine.copy(
            sourceId = if (takeText) s.sourceId else mine.sourceId,
            externalId = if (takeText) s.externalId else mine.externalId,
            contentHash = mine.contentHash ?: s.contentHash.takeIf { takeText },
            status = if (takeText) s.status else mine.status,
            sourceUrl = mine.sourceUrl.ifBlank { s.sourceUrl },
            author = if (mine.author.isBlank() || mine.author in UNKNOWN_AUTHORS) s.author else mine.author,
            synopsis = mine.synopsis.ifBlank { s.synopsis },
            coverUrl = mine.coverUrl?.takeIf { it.isNotBlank() } ?: s.coverUrl,
            tagsCsv = mine.tagsCsv.ifBlank { s.tagsCsv },
            categoryId = if (mine.inLibrary) mine.categoryId else savedShelfId,
            inLibrary = mine.inLibrary || s.inLibrary,
            lastReadChapterIndex = if (takeProgress) s.lastReadChapterIndex else mine.lastReadChapterIndex,
            lastReadParagraphIndex = if (takeProgress) s.lastReadParagraphIndex else mine.lastReadParagraphIndex,
            lastReadAt = maxOf(mine.lastReadAt, s.lastReadAt),
            rating = if (mine.rating > 0f) mine.rating else s.rating,
            userNotes = joinNotes(mine.userNotes, s.userNotes)
        )
    }

    private fun place(n: NovelEntity): Long = n.lastReadChapterIndex * 100_000L + n.lastReadParagraphIndex

    fun joinNotes(mine: String, saved: String): String = when {
        saved.isBlank() || mine.contains(saved.trim()) -> mine
        mine.isBlank() || saved.contains(mine.trim()) -> saved
        else -> mine.trimEnd() + "\n\n" + saved.trim()
    }

    /** The reader's answer on this phone wins, then the answer in the backup, then what the app worked out. */
    fun mergeRating(mine: ContentRatingEntity?, saved: ContentRatingEntity, novelId: String): ContentRatingEntity {
        if (mine == null) return saved.copy(novelId = novelId)
        val base = if (mine.detected == ContentRating.UNCHECKED.name) saved else mine
        return base.copy(novelId = novelId, userChoice = mine.userChoice ?: saved.userChoice)
    }

    fun keyOf(b: BookmarkEntity) = listOf(b.novelId, b.chapterIndex, b.paragraphIndex)
    fun keyOf(h: HighlightNoteEntity) = listOf(h.novelId, h.chapterIndex, h.paragraphIndex, h.quoteText)

    val UNKNOWN_AUTHORS = setOf("Unknown Author", "Unknown", "Local Import")
}
