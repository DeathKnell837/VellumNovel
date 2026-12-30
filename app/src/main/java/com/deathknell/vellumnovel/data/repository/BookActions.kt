package com.deathknell.vellumnovel.data.repository

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.deathknell.vellumnovel.data.edits.NovelEdits
import com.deathknell.vellumnovel.data.engine.AutoFixEngine
import com.deathknell.vellumnovel.data.engine.EpubExporter
import com.deathknell.vellumnovel.data.local.AutoFixConfig
import com.deathknell.vellumnovel.data.local.CategoryEntity
import com.deathknell.vellumnovel.data.local.Shelves
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.local.shelfName
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** A longer job on one book, shown on its page while it runs. */
data class BookJob(val label: String, val done: Int, val total: Int)

/** What the page of a book can do to it. Never loads more than one chapter's text at a time. */
object BookActions {
    private val _jobs = MutableStateFlow<Map<String, BookJob>>(emptyMap())
    val jobs: StateFlow<Map<String, BookJob>> = _jobs.asStateFlow()

    suspend fun addToLibrary(db: VellumDatabase, novelId: String): CategoryEntity? {
        val novel = db.novelDao().getById(novelId) ?: return null
        val shelves = db.categoryDao().getAllOnce()
        val wanted = if (novel.lastReadAt > 0L) Shelves.READING else Shelves.PLAN_TO_READ
        val shelf = shelves.firstOrNull { it.id == wanted } ?: shelves.firstOrNull()
        db.novelDao().setLibraryState(novelId, true, shelf?.id ?: Shelves.READING, System.currentTimeMillis())
        return shelf
    }

    suspend fun putOnShelf(db: VellumDatabase, novelId: String, shelfId: Long) {
        val novel = db.novelDao().getById(novelId) ?: return
        db.novelDao().setLibraryState(novelId, true, shelfId, if (novel.inLibrary) novel.addedAt else System.currentTimeMillis())
    }

    /** Uses the shelf of that name when there is one. */
    suspend fun newShelf(db: VellumDatabase, name: String): Long {
        val clean = name.trim().replace(Regex("\\s+"), " ").take(40)
        val all = db.categoryDao().getAllOnce()
        all.firstOrNull { it.name.equals(clean, ignoreCase = true) || it.shelfName.equals(clean, ignoreCase = true) }?.let { return it.id }
        return db.categoryDao().insert(CategoryEntity(name = clean, sortOrder = (all.maxOfOrNull { it.sortOrder } ?: 0) + 1))
    }

    suspend fun markFinished(db: VellumDatabase, novelId: String, moveShelf: Boolean) = db.withTransaction {
        val novel = db.novelDao().getById(novelId) ?: return@withTransaction
        val last = db.chapterDao().getChapterRowsOnce(novelId).lastOrNull()?.chapterIndex ?: (novel.totalChapters - 1).coerceAtLeast(0)
        db.chapterDao().markAll(novelId, true)
        db.novelDao().updateReadProgress(novelId, last, 0, System.currentTimeMillis())
        if (moveShelf && novel.inLibrary && db.categoryDao().getAllOnce().any { it.id == Shelves.FINISHED }) {
            db.novelDao().moveNovelsToCategory(listOf(novelId), Shelves.FINISHED)
        }
    }

    suspend fun markNotStarted(db: VellumDatabase, novelId: String) = db.withTransaction {
        db.chapterDao().markAll(novelId, false)
        db.novelDao().updateReadProgress(novelId, 0, 0, 0L)
    }

    suspend fun markRead(db: VellumDatabase, ids: Collection<String>, isRead: Boolean) = db.withTransaction {
        // Older phones take at most 999 values in one question to the database.
        ids.chunked(500).forEach { db.chapterDao().markReadIds(it, isRead) }
    }

    suspend fun removeSavedText(db: VellumDatabase, novelId: String, ids: Collection<String>) = db.withTransaction {
        ids.chunked(500).forEach { db.chapterDao().clearTextOf(it) }
        db.novelDao().refreshChapterCounts(novelId)
    }

    /** The book and everything the reader added to it. Files on the phone are not touched. */
    suspend fun deleteBook(context: Context, db: VellumDatabase, edits: NovelEdits, novelId: String) = withContext(Dispatchers.IO) {
        val novel = db.novelDao().getById(novelId) ?: return@withContext
        db.withTransaction {
            db.bookmarkDao().deleteByNovelId(novelId)
            db.highlightDao().deleteByNovelId(novelId)
            db.replaceRuleDao().deleteByNovelId(novelId)
            db.contentRatingDao().deleteById(novelId)
            db.nsfwKindDao().deleteMarksOf(novelId)
            db.chapterUpdateDao().deleteByNovelId(novelId)
            db.importLedgerDao().deleteByNovelId(novelId)
            db.chapterDao().deleteByNovelId(novelId)
            db.novelDao().deleteById(novelId)
        }
        val original = edits.get(novelId)?.original?.coverPath
        edits.forget(novelId)
        val covers = File(context.filesDir, "covers").canonicalFile
        for (path in setOfNotNull(novel.localCoverPath, original)) {
            // Only the app's own copy of the cover.
            File(path).takeIf { it.canonicalFile.parentFile == covers }?.delete()
        }
    }

    /** Runs the text fixes over every saved chapter. Returns how many chapters changed. */
    suspend fun fixText(db: VellumDatabase, novelId: String, config: AutoFixConfig): Int = withContext(Dispatchers.IO) {
        asJob(novelId, "Fixing the text") { step ->
            val rules = db.replaceRuleDao().getActiveForNovel(novelId)
            val rows = db.chapterDao().getChapterRowsOnce(novelId).filter { it.isDownloaded }
            var changed = 0
            rows.forEachIndexed { i, row ->
                if (i % 10 == 0) step(i, rows.size)
                val chapter = db.chapterDao().getById(row.id) ?: return@forEachIndexed
                val source = chapter.rawContent.ifBlank { chapter.cleanedContent }
                if (source.isBlank()) return@forEachIndexed
                val fixed = AutoFixEngine.cleanChapter(source, chapter.title, config, rules)
                if (fixed.cleanedText.isNotBlank() && fixed.cleanedText != chapter.cleanedContent) {
                    db.chapterDao().updateText(row.id, fixed.cleanedText, fixed.wordCount, fixed.report.totalFixes)
                    changed++
                }
            }
            changed
        }
    }

    /** Builds the file in the app's own space first, so a half-made book never lands on the phone. */
    suspend fun saveAsFile(context: Context, db: VellumDatabase, novelId: String, target: Uri): Int = withContext(Dispatchers.IO) {
        asJob(novelId, "Making the e-book file") { step ->
            val (file, chapters) = EpubExporter.exportFromDatabase(context, db, novelId, step)
            try {
                val out = context.contentResolver.openOutputStream(target, "wt") ?: error("The chosen place can't be written to.")
                out.use { o -> file.inputStream().use { it.copyTo(o) } }
            } finally {
                file.delete()
            }
            chapters
        }
    }

    private suspend fun <T> asJob(novelId: String, label: String, work: suspend (step: (Int, Int) -> Unit) -> T): T {
        _jobs.update { it + (novelId to BookJob(label, 0, 0)) }
        try {
            return work { done, total -> _jobs.update { it + (novelId to BookJob(label, done, total)) } }
        } finally {
            _jobs.update { it - novelId }
        }
    }
}
