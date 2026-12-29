package com.deathknell.vellumnovel.data.work

import android.content.Context
import android.os.Environment
import com.deathknell.vellumnovel.data.engine.ChapterLook
import com.deathknell.vellumnovel.data.engine.BrokenBook
import com.deathknell.vellumnovel.data.engine.CleanupReport
import com.deathknell.vellumnovel.data.engine.CleanupUndo
import com.deathknell.vellumnovel.data.engine.CleanupUndoFile
import com.deathknell.vellumnovel.data.engine.DeletedFiles
import com.deathknell.vellumnovel.data.engine.FinishedFile
import com.deathknell.vellumnovel.data.engine.JumbledBook
import com.deathknell.vellumnovel.data.engine.LibraryCleanupEngine
import com.deathknell.vellumnovel.data.engine.SameBook
import com.deathknell.vellumnovel.data.engine.SameFile
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.migration.DirectStorageScanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

enum class ScanStep { BOOKS, FOLDERS, FILES }

/** What the reader ticked. */
data class CleanupPicks(
    val books: List<SameBook> = emptyList(),
    val broken: List<BrokenBook> = emptyList(),
    val jumbled: List<JumbledBook> = emptyList(),
    val copies: List<SameFile> = emptyList(),
    val finished: List<FinishedFile> = emptyList()
)

sealed interface CleanupState {
    data object Idle : CleanupState
    data class Scanning(val step: ScanStep, val fraction: Float? = null) : CleanupState
    data class Found(val report: CleanupReport) : CleanupState
    data class Cleaning(val fraction: Float?) : CleanupState
    data class Done(val merged: Int, val takenOut: Int, val reordered: Int, val files: DeletedFiles) : CleanupState
    data class Undone(val count: Int) : CleanupState
    data object Failed : CleanupState
}

class CleanupRunner(private val context: Context, private val db: VellumDatabase, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow<CleanupState>(CleanupState.Idle)
    val state: StateFlow<CleanupState> = _state.asStateFlow()
    private var job: Job? = null
    private val undoFile = CleanupUndoFile(context)
    private val _undo = MutableStateFlow(undoFile.read())

    /** The last clean up, while it can still be taken back. */
    val undo: StateFlow<CleanupUndo?> = _undo.asStateFlow()

    /** Call at start. An undo that is a day old is over. */
    fun dropOldUndo(now: Long = System.currentTimeMillis()) {
        val last = _undo.value ?: return
        if (now - last.at in 0 until CleanupUndoFile.LASTS_MS) return
        scope.launch(Dispatchers.IO) { runCatching { forgetUndo() } }
    }

    private suspend fun forgetUndo() {
        val last = _undo.value ?: return
        LibraryCleanupEngine.forget(db, last)
        undoFile.clear()
        _undo.value = null
    }

    fun undoLast() {
        val last = _undo.value ?: return
        run(CleanupState.Cleaning(null)) {
            val count = LibraryCleanupEngine.undo(db, last)
            undoFile.clear()
            _undo.value = null
            _state.value = CleanupState.Undone(count)
        }
    }

    fun scan(root: File = Environment.getExternalStorageDirectory()) = run(CleanupState.Scanning(ScanStep.BOOKS)) {
        val novels = db.novelDao().getLibraryOnce()
        val imports = db.importLedgerDao().getAllOnce()
        val look = object : ChapterLook {
            override suspend fun titles(novelId: String) = db.chapterDao().getChapterTitlesOnce(novelId)
            override suspend fun text(novelId: String, chapterIndex: Int): String =
                runCatching { db.chapterDao().getChapter(novelId, chapterIndex)?.cleanedContent }.getOrNull().orEmpty()
        }
        val sameBooks = LibraryCleanupEngine.findSameBooks(novels, look) {
            _state.value = CleanupState.Scanning(ScanStep.BOOKS, it)
        }
        val going = sameBooks.mapTo(HashSet()) { it.extra.id }
        val rest = novels.filter { it.id !in going }
        val broken = LibraryCleanupEngine.findBroken(db, rest)
        val jumbled = LibraryCleanupEngine.findJumbled(db, rest)
        if (!DirectStorageScanner.hasAllFilesPermission(context)) {
            _state.value = CleanupState.Found(CleanupReport(sameBooks, broken, jumbled, booksLookedAt = novels.size))
            return@run
        }
        _state.value = CleanupState.Scanning(ScanStep.FOLDERS)
        val found = DirectStorageScanner.scanStorage(root).folders
        val files = found.flatMap { it.files }
        val total = files.sumOf { it.length() }.coerceAtLeast(1L)
        val sums = HashMap<String, String>()
        var read = 0L
        val hash: suspend (File) -> String = { file ->
            sums[file.path] ?: LibraryCleanupEngine.sha256Of(file).also {
                sums[file.path] = it
                read += file.length()
                _state.value = CleanupState.Scanning(ScanStep.FILES, (read.toFloat() / total).coerceAtMost(1f))
            }
        }
        val sameFiles = LibraryCleanupEngine.findSameFiles(files, hash)
        val extras = sameFiles.mapTo(HashSet()) { it.extra.path }
        val finished = LibraryCleanupEngine.findFinishedFiles(files.filter { it.path !in extras }, novels, imports, hash)
        _state.value = CleanupState.Found(
            CleanupReport(
                sameBooks, broken, jumbled, sameFiles, finished,
                folders = found.mapTo(HashSet()) { DirectStorageScanner.safeCanonical(File(it.dirPath)) },
                booksLookedAt = novels.size, filesLookedAt = files.size, sawFiles = true
            )
        )
    }

    fun clean(report: CleanupReport, picks: CleanupPicks) = run(CleanupState.Cleaning(null)) {
        forgetUndo()
        var undo = CleanupUndo(at = System.currentTimeMillis())
        // Written after each book, so the undo is right even when the app is closed half way.
        fun remember(next: CleanupUndo) {
            undo = next
            undoFile.write(next)
            _undo.value = next
        }
        val steps = picks.books.size + picks.broken.size + picks.jumbled.size
        var step = 0
        fun tick() {
            _state.value = CleanupState.Cleaning(step++.toFloat() / steps)
        }
        // With three copies, the one that stays in one pair can be the one that goes in another.
        val movedTo = HashMap<String, String>()
        for (pair in picks.books) {
            tick()
            val keep = generateSequence(pair.keep.id) { movedTo[it] }.last()
            val join = LibraryCleanupEngine.joinBooks(db, keep, pair.extra.id) ?: continue
            movedTo[pair.extra.id] = keep
            remember(undo.copy(joins = undo.joins + join))
        }
        for (book in picks.broken) {
            tick()
            val novel = LibraryCleanupEngine.takeOut(db, book.novel.id) ?: continue
            remember(undo.copy(takenOut = undo.takenOut + novel))
        }
        for (book in picks.jumbled) {
            tick()
            val order = LibraryCleanupEngine.putInOrder(db, book.novel.id, book.ids) ?: continue
            remember(undo.copy(orders = undo.orders + order))
        }
        val files = LibraryCleanupEngine.deleteFiles(picks.copies, picks.finished, report.folders)
        _state.value = CleanupState.Done(undo.joins.size, undo.takenOut.size, undo.orders.size, files)
    }

    fun cancel() {
        job?.cancel()
    }

    fun dismiss() {
        if (job?.isActive != true) _state.value = CleanupState.Idle
    }

    private fun run(first: CleanupState, block: suspend () -> Unit) {
        if (job?.isActive == true) return
        _state.value = first
        job = scope.launch(Dispatchers.IO) {
            try {
                block()
            } catch (ce: CancellationException) {
                _state.value = CleanupState.Idle
                throw ce
            } catch (e: Exception) {
                _state.value = CleanupState.Failed
            }
        }
    }

    /** Only for pictures and tests. */
    internal fun showForTest(state: CleanupState, undo: CleanupUndo? = null) {
        _state.value = state
        _undo.value = undo
    }
}
