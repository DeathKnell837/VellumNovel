package com.deathknell.vellumnovel.data.engine

import androidx.room.withTransaction
import com.deathknell.vellumnovel.data.local.AutoFixConfig
import com.deathknell.vellumnovel.data.local.VellumDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlin.coroutines.coroutineContext

data class TextFixProgress(
    val running: Boolean = false,
    val booksDone: Int = 0,
    val booksTotal: Int = 0,
    val currentTitle: String = "",
    val chaptersChanged: Int = 0,
    /** The fixes are off, so this run puts the original text back. */
    val restoring: Boolean = false,
    val end: End? = null
) {
    enum class End { DONE, STOPPED, FAILED }
}

/**
 * Runs the text fixes over every saved chapter, one chapter in memory at a time. It goes on when the
 * page is closed and can be stopped at any point: each chapter is saved whole or not at all. Only the
 * cleaned copy is written, never the original, so a run with the fixes off puts everything back.
 */
object LibraryTextFixer {
    private const val SAVE_EVERY = 20

    private val _progress = MutableStateFlow(TextFixProgress())
    val progress: StateFlow<TextFixProgress> = _progress.asStateFlow()

    private var job: Job? = null

    private class Fixed(val chapterId: String, val text: String, val words: Int, val fixes: Int)

    @Synchronized
    fun start(db: VellumDatabase, scope: CoroutineScope, config: AutoFixConfig) {
        if (job?.isActive == true) return
        _progress.value = TextFixProgress(running = true, restoring = !config.autoFixEnabled)
        job = scope.launch(Dispatchers.IO) {
            val end = try {
                run(db, config)
                TextFixProgress.End.DONE
            } catch (e: CancellationException) {
                _progress.update { it.copy(running = false, end = TextFixProgress.End.STOPPED) }
                throw e
            } catch (_: Exception) {
                TextFixProgress.End.FAILED
            }
            _progress.update { it.copy(running = false, end = end) }
        }
    }

    @Synchronized
    fun stop() {
        job?.cancel()
    }

    /** Clears how the last run ended, once the reader has seen it. */
    fun forgetEnd() = _progress.update { if (it.running) it else TextFixProgress() }

    internal suspend fun run(db: VellumDatabase, config: AutoFixConfig) {
        val books = db.novelDao().getLibraryOnce().filter { it.downloadedChapters > 0 }.map { it.id to it.title }
        _progress.update { it.copy(booksTotal = books.size) }
        for ((id, title) in books) {
            _progress.update { it.copy(currentTitle = title) }
            fixBook(db, id, config)
            _progress.update { it.copy(booksDone = it.booksDone + 1) }
        }
    }

    private suspend fun fixBook(db: VellumDatabase, novelId: String, config: AutoFixConfig) {
        val dao = db.chapterDao()
        val rules = db.replaceRuleDao().getActiveForNovel(novelId)
        val waiting = ArrayList<Fixed>(SAVE_EVERY)
        suspend fun save() {
            if (waiting.isEmpty()) return
            db.withTransaction { for (f in waiting) dao.saveFixedText(f.chapterId, f.text, f.words, f.fixes) }
            _progress.update { it.copy(chaptersChanged = it.chaptersChanged + waiting.size) }
            waiting.clear()
        }
        for (row in dao.getChapterRowsOnce(novelId)) {
            coroutineContext.ensureActive()
            if (!row.isDownloaded) continue
            val chapter = dao.getById(row.id) ?: continue
            // An old backup can bring a chapter without its original. Writing over it could not be undone,
            // and the reader fixes it anyway each time it opens.
            if (chapter.rawContent.isBlank()) continue
            val result = AutoFixEngine.cleanChapter(chapter.rawContent, chapter.title, config, rules)
            if (result.cleanedText.isNotBlank() && result.cleanedText != chapter.cleanedContent) {
                waiting += Fixed(chapter.id, result.cleanedText, result.wordCount, result.report.totalFixes)
                if (waiting.size >= SAVE_EVERY) save()
            }
            yield()
        }
        save()
    }
}
