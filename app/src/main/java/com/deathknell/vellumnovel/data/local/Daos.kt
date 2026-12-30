package com.deathknell.vellumnovel.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

data class TaggedNovel(val id: String, val sourceId: String, val externalId: String, val title: String, val tagsCsv: String)

@Dao
interface NovelDao {
    @Query("SELECT * FROM novels WHERE inLibrary = 1 ORDER BY lastReadAt DESC, updatedAt DESC")
    fun observeLibrary(): Flow<List<NovelEntity>>

    /** The tags of every novel the reader ever opened, also of those that never came into the library. */
    @Query("SELECT id, sourceId, externalId, title, tagsCsv FROM novels WHERE tagsCsv != ''")
    fun observeTags(): Flow<List<TaggedNovel>>

    @Query("SELECT * FROM novels WHERE inLibrary = 1")
    suspend fun getLibraryOnce(): List<NovelEntity>

    @Query("SELECT * FROM novels WHERE sourceId = 'tracked' AND inLibrary = 1")
    suspend fun getTrackedNovels(): List<NovelEntity>

    @Query("SELECT * FROM novels WHERE contentHash = :hash LIMIT 1")
    suspend fun getByContentHash(hash: String): NovelEntity?

    @Query("SELECT * FROM novels WHERE inLibrary = 1 AND lastReadAt > 0 ORDER BY lastReadAt DESC LIMIT 1")
    fun observeLastReadNovel(): Flow<NovelEntity?>

    @Query("SELECT * FROM novels WHERE id = :id")
    fun observeById(id: String): Flow<NovelEntity?>

    @Query("SELECT * FROM novels WHERE id = :id")
    suspend fun getById(id: String): NovelEntity?

    @Query("SELECT * FROM novels WHERE sourceId = :sourceId AND externalId = :externalId LIMIT 1")
    suspend fun getBySourceAndExternalId(sourceId: String, externalId: String): NovelEntity?

    @Upsert
    suspend fun upsert(novel: NovelEntity)

    @Upsert
    suspend fun upsertAll(novels: List<NovelEntity>)

    @Update
    suspend fun update(novel: NovelEntity)

    @Query("UPDATE novels SET inLibrary = :inLibrary, categoryId = :categoryId, addedAt = :addedAt WHERE id = :novelId")
    suspend fun setLibraryState(novelId: String, inLibrary: Boolean, categoryId: Long, addedAt: Long)

    @Query("UPDATE novels SET categoryId = :categoryId WHERE id IN (:novelIds)")
    suspend fun moveNovelsToCategory(novelIds: List<String>, categoryId: Long)

    @Query("UPDATE novels SET lastReadChapterIndex = :chapterIndex, lastReadParagraphIndex = :paragraphIndex, lastReadAt = :readAt WHERE id = :novelId")
    suspend fun updateReadProgress(novelId: String, chapterIndex: Int, paragraphIndex: Int, readAt: Long)

    @Query("UPDATE novels SET userNotes = :notes, updatedAt = :updatedAt WHERE id = :novelId")
    suspend fun updateNotes(novelId: String, notes: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE novels SET title = :title, author = :author, synopsis = :synopsis, tagsCsv = :tagsCsv, localCoverPath = :localCoverPath WHERE id = :novelId")
    suspend fun updateDetails(novelId: String, title: String, author: String, synopsis: String, tagsCsv: String, localCoverPath: String?)

    @Query("UPDATE novels SET downloadedChapters = (SELECT COUNT(*) FROM chapters WHERE novelId = :novelId AND isDownloaded = 1), totalChapters = (SELECT COUNT(*) FROM chapters WHERE novelId = :novelId) WHERE id = :novelId")
    suspend fun refreshChapterCounts(novelId: String)

    @Query("UPDATE novels SET inLibrary = 0 WHERE id IN (:novelIds)")
    suspend fun removeFromLibrary(novelIds: List<String>)

    @Query("SELECT * FROM novels WHERE lastReadAt > 0 ORDER BY lastReadAt DESC LIMIT :limit")
    fun observeReadingHistory(limit: Int = 60): Flow<List<NovelEntity>>

    @Query("UPDATE novels SET lastReadAt = 0 WHERE id = :novelId")
    suspend fun clearNovelHistory(novelId: String)

    @Query("UPDATE novels SET lastReadAt = 0")
    suspend fun clearAllHistory()

    @Query("UPDATE novels SET categoryId = :toCategoryId WHERE categoryId = :fromCategoryId")
    suspend fun reassignCategory(fromCategoryId: Long, toCategoryId: Long)

    @Query("DELETE FROM novels WHERE id = :novelId")
    suspend fun deleteById(novelId: String)

    @Query("SELECT * FROM novels WHERE sourceId = 'local' AND inLibrary = 1 AND totalChapters = :chapters")
    suspend fun getLocalByChapterCount(chapters: Int): List<NovelEntity>

    @Query("UPDATE novels SET categoryId = 2 WHERE categoryId = 1 AND inLibrary = 1 AND lastReadAt = 0 AND lastReadChapterIndex = 0 AND lastReadParagraphIndex = 0")
    suspend fun movePlannedOutOfReading(): Int

    @Query("UPDATE novels SET title = :title WHERE id = :novelId")
    suspend fun updateTitle(novelId: String, title: String)

    @Query("UPDATE novels SET tagsCsv = :tagsCsv WHERE id = :novelId")
    suspend fun updateTags(novelId: String, tagsCsv: String)

    @Query("SELECT COUNT(*) FROM novels WHERE inLibrary = 1 AND categoryId = 3")
    fun observeFinishedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM novels")
    suspend fun countAll(): Int

    @Query("SELECT * FROM novels")
    suspend fun getAllOnce(): List<NovelEntity>
}

@Dao
interface ChapterDao {
    /** Holds every chapter's text in memory. Use [observeChapterRows] for lists. */
    @Query("SELECT * FROM chapters WHERE novelId = :novelId ORDER BY chapterIndex ASC")
    fun observeChapters(novelId: String): Flow<List<ChapterEntity>>

    @Query("SELECT id, novelId, chapterIndex, title, sourceUrl, isDownloaded, isRead, wordCount, updatedAt FROM chapters WHERE novelId = :novelId ORDER BY chapterIndex ASC")
    fun observeChapterRows(novelId: String): Flow<List<ChapterRow>>

    @Query("SELECT id, novelId, chapterIndex, title, sourceUrl, isDownloaded, isRead, wordCount, updatedAt FROM chapters WHERE novelId = :novelId ORDER BY chapterIndex ASC")
    suspend fun getChapterRowsOnce(novelId: String): List<ChapterRow>

    @Query("SELECT * FROM chapters WHERE novelId = :novelId ORDER BY chapterIndex ASC LIMIT 1")
    suspend fun getFirstChapter(novelId: String): ChapterEntity?

    /** One piece of a chapter's text. A whole book in one chapter can be too big for a single read. */
    @Query("SELECT SUBSTR(CASE WHEN cleanedContent != '' THEN cleanedContent ELSE rawContent END, :from, :length) FROM chapters WHERE id = :id")
    suspend fun getTextPiece(id: String, from: Int, length: Int): String?

    @Query("UPDATE chapters SET isRead = :isRead WHERE novelId = :novelId")
    suspend fun markAll(novelId: String, isRead: Boolean)

    @Query("UPDATE chapters SET isRead = :isRead WHERE id IN (:chapterIds)")
    suspend fun markReadIds(chapterIds: List<String>, isRead: Boolean)

    @Query("SELECT * FROM chapters WHERE novelId = :novelId ORDER BY chapterIndex ASC")
    suspend fun getChaptersOnce(novelId: String): List<ChapterEntity>

    @Query("SELECT chapterIndex, title FROM chapters WHERE novelId = :novelId ORDER BY chapterIndex ASC")
    suspend fun getChapterTitlesOnce(novelId: String): List<ChapterTitleRef>

    @Query("SELECT COUNT(*) FROM chapters WHERE novelId = :novelId AND isDownloaded = 1")
    suspend fun countDownloaded(novelId: String): Int

    @Query("SELECT chapterIndex FROM chapters WHERE novelId = :novelId AND isRead = 1")
    suspend fun getReadIndices(novelId: String): List<Int>

    @Query("SELECT COUNT(*) FROM chapters WHERE novelId = :novelId")
    suspend fun countForNovel(novelId: String): Int

    @Query("SELECT * FROM chapters WHERE novelId = :novelId AND chapterIndex = :index LIMIT 1")
    suspend fun getChapter(novelId: String, index: Int): ChapterEntity?

    @Query("SELECT * FROM chapters WHERE id = :id")
    suspend fun getById(id: String): ChapterEntity?

    @Query("SELECT * FROM chapters WHERE isDownloaded = 1")
    suspend fun getAllDownloaded(): List<ChapterEntity>

    @Query("SELECT * FROM chapters WHERE novelId = :novelId AND (cleanedContent LIKE '%' || :query || '%' OR title LIKE '%' || :query || '%') ORDER BY chapterIndex ASC")
    suspend fun searchInNovel(novelId: String, query: String): List<ChapterEntity>

    /** Chapters that hold [query], without their text. The caller escapes %, _ and \\ with a backslash. */
    @Query("SELECT chapterIndex FROM chapters WHERE novelId = :novelId AND (cleanedContent LIKE '%' || :query || '%' ESCAPE '\\' OR title LIKE '%' || :query || '%' ESCAPE '\\') ORDER BY chapterIndex ASC LIMIT :limit")
    suspend fun findChaptersWith(novelId: String, query: String, limit: Int): List<Int>

    @Query(
        """
        SELECT c.id AS chapterId, c.novelId, n.title AS novelTitle, n.coverUrl, n.localCoverPath, n.sourceId,
               c.chapterIndex, c.title AS chapterTitle, c.isDownloaded, c.isRead, u.foundAt AS updatedAt
        FROM chapter_updates u
        INNER JOIN chapters c ON c.id = u.chapterId
        INNER JOIN novels n ON n.id = c.novelId
        WHERE n.inLibrary = 1
        ORDER BY u.foundAt DESC, c.chapterIndex DESC
        LIMIT :limit
        """
    )
    fun observeRecentLibraryUpdates(limit: Int = 80): Flow<List<RecentChapterUpdate>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(chapter: ChapterEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(chapters: List<ChapterEntity>)

    /** Writes only the fixed text, so a chapter marked read in the meantime stays read. */
    @Query("UPDATE chapters SET cleanedContent = :text, wordCount = :words, autoFixCount = :fixes WHERE id = :chapterId")
    suspend fun saveFixedText(chapterId: String, text: String, words: Int, fixes: Int)

    @Query("UPDATE chapters SET isRead = :isRead WHERE id = :chapterId")
    suspend fun markRead(chapterId: String, isRead: Boolean)

    @Query("UPDATE chapters SET isRead = 1 WHERE novelId = :novelId AND chapterIndex <= :upToIndex")
    suspend fun markReadUpTo(novelId: String, upToIndex: Int)

    @Query("UPDATE chapters SET isRead = 1 WHERE novelId = :novelId AND chapterIndex IN (:indices)")
    suspend fun markReadIndices(novelId: String, indices: List<Int>)

    @Query("UPDATE chapters SET cleanedContent = '', rawContent = '', isDownloaded = 0, wordCount = 0 WHERE isDownloaded = 1 AND novelId NOT IN (SELECT id FROM novels WHERE inLibrary = 1)")
    suspend fun clearNonLibraryChapterCache()

    /** Takes the text of these chapters off the phone. The chapters and their read marks stay. */
    @Query("UPDATE chapters SET cleanedContent = '', rawContent = '', isDownloaded = 0 WHERE id IN (:chapterIds)")
    suspend fun clearTextOf(chapterIds: List<String>)

    @Query("UPDATE chapters SET cleanedContent = :text, wordCount = :wordCount, autoFixCount = :autoFixCount WHERE id = :chapterId")
    suspend fun updateText(chapterId: String, text: String, wordCount: Int, autoFixCount: Int)

    @Query("DELETE FROM chapters WHERE novelId = :novelId")
    suspend fun deleteByNovelId(novelId: String)

    /** Moves every chapter out of the way, so new places can be given without two chapters meeting on one. */
    @Query("UPDATE chapters SET chapterIndex = -chapterIndex - 1 WHERE novelId = :novelId AND chapterIndex >= 0")
    suspend fun setPlacesAside(novelId: String)

    @Query("UPDATE chapters SET chapterIndex = :index, title = :title, sourceUrl = :sourceUrl WHERE id = :chapterId")
    suspend fun updatePlace(chapterId: String, index: Int, title: String, sourceUrl: String)

    @Query("UPDATE chapters SET rawContent = :raw, cleanedContent = :cleaned, isDownloaded = 1, wordCount = :words, autoFixCount = :fixes, updatedAt = :at WHERE id = :chapterId")
    suspend fun saveText(chapterId: String, raw: String, cleaned: String, words: Int, fixes: Int, at: Long)

    @Query("UPDATE chapters SET cleanedContent = :cleaned, wordCount = :words, autoFixCount = :fixes WHERE id = :chapterId")
    suspend fun saveCleanedText(chapterId: String, cleaned: String, words: Int, fixes: Int)

    @Query("DELETE FROM chapters WHERE id IN (:chapterIds)")
    suspend fun deleteByIds(chapterIds: List<String>)

    @Query("SELECT COALESCE(SUM(LENGTH(rawContent) + LENGTH(cleanedContent)), 0) FROM chapters WHERE novelId NOT IN (SELECT id FROM novels WHERE inLibrary = 1)")
    suspend fun estimateClearableTextCacheBytes(): Long

    @Query("SELECT * FROM chapters")
    suspend fun getAllOnce(): List<ChapterEntity>
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY sortOrder ASC, id ASC")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY sortOrder ASC, id ASC")
    suspend fun getAllOnce(): List<CategoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(category: CategoryEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(categories: List<CategoryEntity>)

    @Update
    suspend fun update(category: CategoryEntity)

    @Delete
    suspend fun delete(category: CategoryEntity)

    @Query("SELECT COUNT(*) FROM categories")
    suspend fun count(): Int
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks WHERE novelId = :novelId ORDER BY chapterIndex ASC, paragraphIndex ASC")
    fun observeByNovel(novelId: String): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks")
    suspend fun getAllOnce(): List<BookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(bookmark: BookmarkEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(bookmarks: List<BookmarkEntity>)

    @Query("UPDATE bookmarks SET novelId = :toId WHERE novelId = :fromId")
    suspend fun migrateNovelId(fromId: String, toId: String)

    @Query("DELETE FROM bookmarks WHERE novelId = :novelId")
    suspend fun deleteByNovelId(novelId: String)

    @Delete
    suspend fun delete(bookmark: BookmarkEntity)
}

@Dao
interface HighlightDao {
    @Query("SELECT * FROM highlights WHERE novelId = :novelId ORDER BY chapterIndex ASC, paragraphIndex ASC")
    fun observeByNovel(novelId: String): Flow<List<HighlightNoteEntity>>

    @Query("SELECT * FROM highlights")
    suspend fun getAllOnce(): List<HighlightNoteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(highlight: HighlightNoteEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(highlights: List<HighlightNoteEntity>)

    @Query("UPDATE highlights SET novelId = :toId WHERE novelId = :fromId")
    suspend fun migrateNovelId(fromId: String, toId: String)

    @Update
    suspend fun update(highlight: HighlightNoteEntity)

    @Query("DELETE FROM highlights WHERE novelId = :novelId")
    suspend fun deleteByNovelId(novelId: String)

    @Delete
    suspend fun delete(highlight: HighlightNoteEntity)
}

@Dao
interface ReplaceRuleDao {
    @Query("SELECT * FROM replace_rules ORDER BY novelId IS NULL DESC, id DESC")
    fun observeAll(): Flow<List<ReplaceRuleEntity>>

    @Query("SELECT * FROM replace_rules WHERE enabled = 1 AND (novelId IS NULL OR novelId = :novelId)")
    suspend fun getActiveForNovel(novelId: String?): List<ReplaceRuleEntity>

    @Query("SELECT * FROM replace_rules")
    suspend fun getAllOnce(): List<ReplaceRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(rule: ReplaceRuleEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rules: List<ReplaceRuleEntity>)

    @Query("UPDATE replace_rules SET novelId = :toId WHERE novelId = :fromId")
    suspend fun migrateNovelId(fromId: String, toId: String)

    @Update
    suspend fun update(rule: ReplaceRuleEntity)

    @Query("DELETE FROM replace_rules WHERE novelId = :novelId")
    suspend fun deleteByNovelId(novelId: String)

    @Delete
    suspend fun delete(rule: ReplaceRuleEntity)

    @Query("SELECT COUNT(*) FROM replace_rules")
    suspend fun count(): Int
}

@Dao
interface ReadingSessionDao {
    @Query("SELECT * FROM reading_sessions ORDER BY timestamp DESC LIMIT 200")
    fun observeRecent(): Flow<List<ReadingSessionEntity>>

    @Query("SELECT dateIso, COALESCE(SUM(durationSeconds), 0) AS totalSeconds, COALESCE(SUM(wordsRead), 0) AS totalWords FROM reading_sessions GROUP BY dateIso ORDER BY dateIso DESC LIMIT 30")
    fun observeDailyTotals(): Flow<List<DailyReadingTotal>>

    @Query("SELECT DISTINCT dateIso FROM reading_sessions ORDER BY dateIso DESC")
    fun observeAllActiveDates(): Flow<List<String>>

    @Query("SELECT dateIso, SUM(durationSeconds) AS seconds, SUM(wordsRead) AS words, SUM(chaptersCompleted) AS chapters FROM reading_sessions WHERE dateIso >= :fromIso GROUP BY dateIso")
    fun observeDaysSince(fromIso: String): Flow<List<DayReading>>

    @Query("SELECT s.novelId, n.title, n.coverUrl, n.localCoverPath, SUM(s.durationSeconds) AS seconds FROM reading_sessions s INNER JOIN novels n ON n.id = s.novelId GROUP BY s.novelId HAVING seconds >= 60 ORDER BY seconds DESC LIMIT :limit")
    fun observeMostRead(limit: Int): Flow<List<BookReading>>

    @Query("SELECT COALESCE(SUM(durationSeconds), 0) FROM reading_sessions")
    fun observeTotalSeconds(): Flow<Long>

    @Query("SELECT COALESCE(SUM(wordsRead), 0) FROM reading_sessions")
    fun observeTotalWords(): Flow<Long>

    @Query("SELECT COALESCE(SUM(chaptersCompleted), 0) FROM reading_sessions")
    fun observeTotalChapters(): Flow<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: ReadingSessionEntity)

    @Query("UPDATE reading_sessions SET novelId = :toId WHERE novelId = :fromId")
    suspend fun migrateNovelId(fromId: String, toId: String)

    @Query("SELECT * FROM reading_sessions")
    suspend fun getAllOnce(): List<ReadingSessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(sessions: List<ReadingSessionEntity>)
}

@Dao
interface CustomFeedDao {
    @Query("SELECT * FROM custom_feeds ORDER BY id ASC")
    fun observeAll(): Flow<List<CustomFeedEntity>>

    @Query("SELECT * FROM custom_feeds WHERE enabled = 1 ORDER BY id ASC")
    suspend fun getEnabledOnce(): List<CustomFeedEntity>

    @Query("SELECT * FROM custom_feeds")
    suspend fun getAllOnce(): List<CustomFeedEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(feed: CustomFeedEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(feeds: List<CustomFeedEntity>)

    @Update
    suspend fun update(feed: CustomFeedEntity)

    @Delete
    suspend fun delete(feed: CustomFeedEntity)

    @Query("SELECT COUNT(*) FROM custom_feeds")
    suspend fun count(): Int
}

@Dao
interface ExtensionRepoDao {
    @Query("SELECT * FROM extension_repos ORDER BY name ASC, id ASC")
    fun observeAll(): Flow<List<ExtensionRepoEntity>>

    @Query("SELECT * FROM extension_repos ORDER BY name ASC, id ASC")
    suspend fun getAllOnce(): List<ExtensionRepoEntity>

    @Query("SELECT * FROM extension_repos WHERE url = :url LIMIT 1")
    suspend fun getByUrl(url: String): ExtensionRepoEntity?

    @Upsert
    suspend fun upsert(repo: ExtensionRepoEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(repos: List<ExtensionRepoEntity>)

    @Update
    suspend fun update(repo: ExtensionRepoEntity)

    @Delete
    suspend fun delete(repo: ExtensionRepoEntity)

    @Query("SELECT COUNT(*) FROM extension_repos")
    suspend fun count(): Int
}

@Dao
interface InstalledExtensionDao {
    @Query("SELECT * FROM installed_extensions ORDER BY name ASC")
    fun observeAll(): Flow<List<InstalledExtensionEntity>>

    @Query("SELECT * FROM installed_extensions WHERE enabled = 1 ORDER BY name ASC")
    fun observeEnabled(): Flow<List<InstalledExtensionEntity>>

    @Query("SELECT * FROM installed_extensions ORDER BY name ASC")
    suspend fun getAllOnce(): List<InstalledExtensionEntity>

    @Query("SELECT * FROM installed_extensions WHERE enabled = 1 ORDER BY name ASC")
    suspend fun getEnabledOnce(): List<InstalledExtensionEntity>

    @Query("SELECT * FROM installed_extensions WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): InstalledExtensionEntity?

    @Upsert
    suspend fun upsert(ext: InstalledExtensionEntity)

    @Upsert
    suspend fun upsertAll(items: List<InstalledExtensionEntity>)

    @Query("UPDATE installed_extensions SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean)

    @Query("DELETE FROM installed_extensions WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT COUNT(*) FROM installed_extensions")
    suspend fun count(): Int
}

@Dao
interface SourceHealthDao {
    @Query("SELECT * FROM source_health ORDER BY displayName ASC")
    fun observeAll(): Flow<List<SourceHealthEntity>>

    @Query("SELECT * FROM source_health WHERE sourceId = :sourceId LIMIT 1")
    suspend fun getById(sourceId: String): SourceHealthEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(health: SourceHealthEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<SourceHealthEntity>)
}

@Dao
interface DictionaryCacheDao {
    @Query("SELECT * FROM dictionary_cache WHERE word = :word LIMIT 1")
    suspend fun get(word: String): DictionaryCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: DictionaryCacheEntity)

    @Query("DELETE FROM dictionary_cache")
    suspend fun clearAll()
}

@Dao
interface ImportLedgerDao {
    @Query("SELECT * FROM import_ledger WHERE fingerprint = :fingerprint LIMIT 1")
    suspend fun getByFingerprint(fingerprint: String): ImportLedgerEntity?

    @Query("SELECT * FROM import_ledger WHERE contentSha256 = :sha256 AND status = 'COMPLETED' LIMIT 1")
    suspend fun getCompletedBySha256(sha256: String): ImportLedgerEntity?

    @Upsert
    suspend fun upsert(entry: ImportLedgerEntity)

    @Query("SELECT * FROM import_ledger")
    suspend fun getAllOnce(): List<ImportLedgerEntity>

    @Upsert
    suspend fun upsertAll(entries: List<ImportLedgerEntity>)

    @Query("UPDATE import_ledger SET novelId = :newId WHERE novelId = :oldId")
    suspend fun migrateNovelId(oldId: String, newId: String)

    @Query("DELETE FROM import_ledger WHERE novelId = :novelId")
    suspend fun deleteByNovelId(novelId: String)

    @Query("DELETE FROM import_ledger")
    suspend fun clearAll()
}

@Dao
interface ContentRatingDao {
    @Query("SELECT * FROM content_ratings")
    fun observeAll(): Flow<List<ContentRatingEntity>>

    @Query("SELECT * FROM content_ratings")
    suspend fun getAllOnce(): List<ContentRatingEntity>

    @Query("SELECT * FROM content_ratings WHERE novelId = :novelId")
    suspend fun getById(novelId: String): ContentRatingEntity?

    @Query("INSERT OR IGNORE INTO content_ratings (novelId, detected, confidence, reasons, userChoice, rulesVersion, checkedAt) VALUES (:novelId, 'UNCHECKED', 0, '', NULL, 0, 0)")
    suspend fun ensureRow(novelId: String)

    /** Writes only what the app worked out. The reader's own choice is a different column and stays. */
    @Query("UPDATE content_ratings SET detected = :detected, confidence = :confidence, reasons = :reasons, rulesVersion = :rulesVersion, checkedAt = :checkedAt WHERE novelId = :novelId")
    suspend fun updateDetected(novelId: String, detected: String, confidence: Int, reasons: String, rulesVersion: Int, checkedAt: Long)

    @Query("UPDATE content_ratings SET userChoice = :choice WHERE novelId = :novelId")
    suspend fun updateUserChoice(novelId: String, choice: String?)

    @Transaction
    suspend fun saveDetected(novelId: String, detected: String, confidence: Int, reasons: String, rulesVersion: Int, checkedAt: Long) {
        ensureRow(novelId)
        updateDetected(novelId, detected, confidence, reasons, rulesVersion, checkedAt)
    }

    @Transaction
    suspend fun saveUserChoice(novelIds: List<String>, choice: String?) {
        for (id in novelIds) {
            ensureRow(id)
            updateUserChoice(id, choice)
        }
    }

    /** Library books the app still has to look at. Books the reader answered for are left alone. */
    @Query(
        """
        SELECT COUNT(*) FROM novels n LEFT JOIN content_ratings r ON r.novelId = n.id
        WHERE n.inLibrary = 1 AND r.userChoice IS NULL
          AND (r.rulesVersion IS NULL OR r.rulesVersion != :done AND (r.rulesVersion != :noText OR n.downloadedChapters > 0))
        """
    )
    fun observeWaiting(done: Int, noText: Int): Flow<Int>

    /** The same books, the ones never looked at first. */
    @Query(
        """
        SELECT n.id FROM novels n LEFT JOIN content_ratings r ON r.novelId = n.id
        WHERE n.inLibrary = 1 AND r.userChoice IS NULL
          AND (r.rulesVersion IS NULL OR r.rulesVersion != :done AND (r.rulesVersion != :noText OR n.downloadedChapters > 0))
        ORDER BY r.rulesVersion IS NOT NULL AND r.rulesVersion = :firstLook, n.lastReadAt DESC, n.addedAt DESC
        """
    )
    suspend fun getWaiting(done: Int, noText: Int, firstLook: Int): List<String>

    /** Makes every book count as not looked at. What is known stays until there is a new answer. */
    @Query("UPDATE content_ratings SET rulesVersion = 0")
    suspend fun forgetChecks()

    @Upsert
    suspend fun upsertAll(items: List<ContentRatingEntity>)

    @Query("DELETE FROM content_ratings WHERE novelId = :novelId")
    suspend fun deleteById(novelId: String)
}

/** The reader's categories for NSFW books, and which book is in which. */
@Dao
interface NsfwKindDao {
    @Query("SELECT * FROM nsfw_kinds ORDER BY sortOrder, id")
    fun observeKinds(): Flow<List<NsfwKindEntity>>

    @Query("SELECT * FROM nsfw_kinds ORDER BY sortOrder, id")
    suspend fun getKinds(): List<NsfwKindEntity>

    @Insert
    suspend fun insertKind(kind: NsfwKindEntity): Long

    @Update
    suspend fun updateKinds(kinds: List<NsfwKindEntity>)

    @Query("DELETE FROM nsfw_kinds WHERE id = :kindId")
    suspend fun deleteKindRow(kindId: Long)

    @Query("DELETE FROM nsfw_kind_marks WHERE kindId = :kindId")
    suspend fun deleteMarksOfKind(kindId: Long)

    /** The books stay where they are, only the category goes. */
    @Transaction
    suspend fun deleteKind(kindId: Long) {
        deleteMarksOfKind(kindId)
        deleteKindRow(kindId)
    }

    @Query("SELECT * FROM nsfw_kind_marks WHERE state IN ('YES', 'APP')")
    fun observeInside(): Flow<List<NsfwKindMarkEntity>>

    @Query("SELECT * FROM nsfw_kind_marks")
    suspend fun getMarks(): List<NsfwKindMarkEntity>

    @Query("SELECT * FROM nsfw_kind_marks WHERE novelId = :novelId")
    suspend fun getMarksOf(novelId: String): List<NsfwKindMarkEntity>

    @Upsert
    suspend fun saveMarks(marks: List<NsfwKindMarkEntity>)

    /** For what the app finds: an answer the reader gave in the meantime stays. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addMarks(marks: List<NsfwKindMarkEntity>)

    /** Lets the app look again. The reader's own answers stay. */
    @Query("DELETE FROM nsfw_kind_marks WHERE state IN ('APP', 'MISS') AND (:kindId = 0 OR kindId = :kindId)")
    suspend fun forgetFound(kindId: Long)

    @Query("DELETE FROM nsfw_kind_marks WHERE novelId = :novelId")
    suspend fun deleteMarksOf(novelId: String)

    /** The books that go into categories: NSFW ones in the library. */
    @Query(
        """
        SELECT n.id FROM novels n JOIN content_ratings r ON r.novelId = n.id
        WHERE n.inLibrary = 1 AND (r.userChoice = 'NSFW' OR (r.userChoice IS NULL AND r.detected = 'NSFW'))
        ORDER BY n.lastReadAt DESC, n.addedAt DESC
        """
    )
    fun observeNsfwBooks(): Flow<List<String>>

    /** When a book becomes another one. The reader's answers win over what the app found, on both sides. */
    @Transaction
    suspend fun moveMarks(fromId: String, toId: String) {
        if (fromId == toId) return
        val there = getMarksOf(toId).associateBy { it.kindId }
        saveMarks(getMarksOf(fromId).filter { there[it.kindId] == null || it.isAnswer && !there.getValue(it.kindId).isAnswer }.map { it.copy(novelId = toId) })
        deleteMarksOf(fromId)
    }
}

@Dao
interface ReadTitleDao {
    @Query("SELECT * FROM read_titles ORDER BY title COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<ReadTitleEntity>>

    @Query("SELECT * FROM read_titles")
    suspend fun getAllOnce(): List<ReadTitleEntity>

    @Upsert
    suspend fun upsertAll(items: List<ReadTitleEntity>)

    @Query("DELETE FROM read_titles WHERE titleKey = :titleKey")
    suspend fun deleteByKey(titleKey: String)

    @Query("DELETE FROM read_titles")
    suspend fun clearAll()
}

@Dao
interface ChapterUpdateDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<ChapterUpdateEntity>)

    @Query("SELECT * FROM chapter_updates")
    suspend fun getAllOnce(): List<ChapterUpdateEntity>

    @Query("DELETE FROM chapter_updates")
    suspend fun clearAll()

    @Query("DELETE FROM chapter_updates WHERE novelId = :novelId")
    suspend fun deleteByNovelId(novelId: String)
}
