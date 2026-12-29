package com.deathknell.vellumnovel.data.taste

import androidx.room.withTransaction
import com.deathknell.vellumnovel.data.content.ContentRatingRepository
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.repository.LibraryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Moves everything the reader has in a saved entry over to a novel found online. */
object NovelLinker {
    /** Returns the novel that took over, or null when the old entry is gone. */
    suspend fun link(
        db: VellumDatabase,
        library: LibraryRepository,
        ratings: ContentRatingRepository,
        oldId: String,
        found: NovelEntity
    ): NovelEntity? = withContext(Dispatchers.IO) {
        if (db.novelDao().getById(oldId) == null) return@withContext null
        val newId = library.cacheSearchResult(found).id
        if (newId == oldId) return@withContext db.novelDao().getById(newId)
        // The chapter list comes first, so read chapters can be marked. Without a connection the page loads it later.
        withTimeoutOrNull(25_000L) { library.syncNovelDetails(newId) }

        db.withTransaction {
            val old = db.novelDao().getById(oldId) ?: return@withTransaction
            val new = db.novelDao().getById(newId) ?: found
            val further = if (new.lastReadAt > 0L && new.lastReadChapterIndex > old.lastReadChapterIndex) new else old
            val place = if (new.totalChapters > 0) further.lastReadChapterIndex.coerceIn(0, new.totalChapters - 1) else further.lastReadChapterIndex
            db.novelDao().upsert(
                new.copy(
                    inLibrary = true,
                    categoryId = old.categoryId,
                    lastReadChapterIndex = place,
                    lastReadParagraphIndex = if (place == further.lastReadChapterIndex) further.lastReadParagraphIndex else 0,
                    lastReadAt = maxOf(old.lastReadAt, new.lastReadAt),
                    addedAt = old.addedAt,
                    rating = if (new.rating > 0f) new.rating else old.rating,
                    userNotes = listOf(old.userNotes, new.userNotes).filter { it.isNotBlank() }.distinct().joinToString("\n\n")
                )
            )
            db.bookmarkDao().migrateNovelId(oldId, newId)
            db.highlightDao().migrateNovelId(oldId, newId)
            db.replaceRuleDao().migrateNovelId(oldId, newId)
            if (place > 0 || old.lastReadAt > 0L || new.lastReadAt > 0L) db.chapterDao().markReadUpTo(newId, place)
            db.chapterUpdateDao().deleteByNovelId(oldId)
            db.chapterDao().deleteByNovelId(oldId)
            db.novelDao().deleteById(oldId)
        }
        ratings.moveRating(oldId, newId)
        db.novelDao().getById(newId)
    }
}
