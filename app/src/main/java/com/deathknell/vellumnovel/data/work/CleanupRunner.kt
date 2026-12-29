package com.deathknell.vellumnovel.data.work

import android.content.Context
import android.os.Environment
import com.deathknell.vellumnovel.data.engine.ChapterLook
import com.deathknell.vellumnovel.data.engine.CleanupReport
import com.deathknell.vellumnovel.data.engine.DeletedFiles
import com.deathknell.vellumnovel.data.engine.FinishedFile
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

sealed interface CleanupState {
    data object Idle : CleanupState
    data class Scanning(val step: ScanStep, val fraction: Float? = null) : CleanupState
    data class Found(val report: CleanupReport) : CleanupState
    data class Cleaning(val fraction: Float?) : CleanupState
    data class Done(val merged: Int, val files: DeletedFiles) : CleanupState
    data object Failed : CleanupState
}

class CleanupRunner(private val context: Context, private val db: VellumDatabase, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow<CleanupState>(CleanupState.Idle)
    val state: StateFlow<CleanupState> = _state.asStateFlow()
    private var job: Job? = null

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
        if (!DirectStorageScanner.hasAllFilesPermission(context)) {
            _state.value = CleanupState.Found(CleanupReport(sameBooks = sameBooks, booksLookedAt = novels.size))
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
                sameBooks, sameFiles, finished,
                folders = found.mapTo(HashSet()) { DirectStorageScanner.safeCanonical(File(it.dirPath)) },
                booksLookedAt = novels.size, filesLookedAt = files.size, sawFiles = true
            )
        )
    }

    fun clean(report: CleanupReport, books: List<SameBook>, copies: List<SameFile>, finished: List<FinishedFile>) = run(CleanupState.Cleaning(null)) {
        var merged = 0
        // With three copies, the one that stays in one pair can be the one that goes in another.
        val movedTo = HashMap<String, String>()
        books.forEachIndexed { i, pair ->
            _state.value = CleanupState.Cleaning(i.toFloat() / books.size)
            val keep = generateSequence(pair.keep.id) { movedTo[it] }.last()
            if (LibraryCleanupEngine.mergeBooks(db, keep, pair.extra.id)) {
                movedTo[pair.extra.id] = keep
                merged++
            }
        }
        val files = LibraryCleanupEngine.deleteFiles(copies, finished, report.folders)
        _state.value = CleanupState.Done(merged, files)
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
    internal fun showForTest(state: CleanupState) {
        _state.value = state
    }
}
