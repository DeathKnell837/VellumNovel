package com.deathknell.vellumnovel.data.work

import android.content.Context
import android.os.Environment
import com.deathknell.vellumnovel.data.engine.DeletedFiles
import com.deathknell.vellumnovel.data.engine.FinishedFile
import com.deathknell.vellumnovel.data.engine.LibraryCleanupEngine
import com.deathknell.vellumnovel.data.edits.NovelEdits
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.migration.DirectStorageScanner
import com.deathknell.vellumnovel.data.repository.BookActions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

sealed interface DeleteState {
    data object Idle : DeleteState
    data object Looking : DeleteState

    /** Nothing is gone yet. The reader sees this and says yes or no. */
    data class Ask(val novelIds: List<String>, val files: List<FinishedFile>, val folders: Set<String>, val mayLook: Boolean) : DeleteState {
        val bytes: Long get() = files.sumOf { it.bytes }
    }

    data class Deleting(val done: Int, val total: Int) : DeleteState
    data class Done(val books: Int, val files: DeletedFiles) : DeleteState
    data object Failed : DeleteState
}

/** Deletes books together with the files they were added from. Always looks first and asks before anything goes. */
class BookDeleter(
    private val context: Context,
    private val db: VellumDatabase,
    private val edits: NovelEdits,
    private val scope: CoroutineScope,
    private val beforeBook: (novelId: String) -> Unit,
    private val mayLook: () -> Boolean = { DirectStorageScanner.hasAllFilesPermission(context) },
    private val root: () -> File = { Environment.getExternalStorageDirectory() },
    private val testApp: Boolean = com.deathknell.vellumnovel.BuildConfig.TEST_APP
) {
    private val _state = MutableStateFlow<DeleteState>(DeleteState.Idle)
    val state: StateFlow<DeleteState> = _state.asStateFlow()
    private var job: Job? = null

    fun look(novelIds: List<String>) = run {
        _state.value = DeleteState.Looking
        val may = mayLook()
        val found = if (may) DirectStorageScanner.scanStorage(root()).folders else emptyList()
        val files = LibraryCleanupEngine.findFilesOf(
            found.flatMap { it.files }, novelIds.toSet(), db.novelDao().getAllOnce(), db.importLedgerDao().getAllOnce(), LibraryCleanupEngine::sha256Of
        )
        _state.value = DeleteState.Ask(novelIds, files, found.mapTo(HashSet()) { it.dirPath }, may)
    }

    /** The reader said yes to what [Ask][DeleteState.Ask] shows. */
    fun delete() {
        val ask = _state.value as? DeleteState.Ask ?: return
        run {
            _state.value = DeleteState.Deleting(0, ask.novelIds.size)
            val files = LibraryCleanupEngine.deleteFiles(emptyList(), ask.files, ask.folders, testApp)
            ask.novelIds.forEachIndexed { i, id ->
                beforeBook(id)
                BookActions.deleteBook(context, db, edits, id)
                _state.value = DeleteState.Deleting(i + 1, ask.novelIds.size)
            }
            _state.value = DeleteState.Done(ask.novelIds.size, files)
        }
    }

    /** No, or the end was seen. A delete that runs goes on. */
    fun close() {
        if (_state.value is DeleteState.Deleting) return
        job?.cancel()
        _state.value = DeleteState.Idle
    }

    private fun run(work: suspend () -> Unit) {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.value = DeleteState.Failed
            }
        }
    }
}
