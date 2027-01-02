package com.deathknell.vellumnovel.data.work

import com.deathknell.vellumnovel.data.media.MediaStore
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.deathknell.vellumnovel.BuildConfig
import com.deathknell.vellumnovel.data.engine.BackupProblem
import com.deathknell.vellumnovel.data.engine.BackupProblemKind
import com.deathknell.vellumnovel.data.engine.BackupReader
import com.deathknell.vellumnovel.data.engine.BackupSource
import com.deathknell.vellumnovel.data.engine.BackupSummary
import com.deathknell.vellumnovel.data.engine.LibraryBackupManager
import com.deathknell.vellumnovel.data.engine.LibraryTidy
import com.deathknell.vellumnovel.data.engine.RestoreMode
import com.deathknell.vellumnovel.data.engine.RestoreResult
import com.deathknell.vellumnovel.data.engine.SampleLibrarySeeder
import com.deathknell.vellumnovel.data.local.PreferencesStore
import com.deathknell.vellumnovel.data.local.VellumDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.time.LocalDate

enum class BackupStep { SAVING, TESTING, CHECKING, RESTORING }

sealed interface BackupState {
    data object Idle : BackupState

    /** [fraction] is null while there is nothing to measure yet. */
    data class Working(val step: BackupStep, val fraction: Float? = null, val book: Int = 0, val books: Int = 0) : BackupState
    data class Saved(val books: Int, val bytes: Long, val withText: Boolean) : BackupState

    /** The file is good. Nothing has been changed yet. */
    data class Ready(val uri: Uri, val fileName: String, val summary: BackupSummary, val libraryIsEmpty: Boolean) : BackupState
    data class OtherApp(val uri: Uri, val fileName: String) : BackupState
    data class Restored(val result: RestoreResult, val mode: RestoreMode, val sources: Int = 0) : BackupState
    data class Failed(val step: BackupStep, val problem: BackupProblemKind, val mode: RestoreMode? = null) : BackupState
    data class Stopped(val step: BackupStep, val mode: RestoreMode? = null) : BackupState
}

/** Saves and restores in the app's own scope, so leaving the page does not stop it. One job at a time. */
class BackupRunner(
    private val context: Context,
    private val db: VellumDatabase,
    private val preferences: PreferencesStore,
    private val notes: CareState,
    private val scope: CoroutineScope,
    /** The plugins and repos to keep in the file, and how to put them back. */
    private val pluginsNow: suspend () -> PluginSetup? = { null },
    private val bringBack: suspend (PluginSetup) -> Unit = {}
) {
    private val _state = MutableStateFlow<BackupState>(BackupState.Idle)
    val state: StateFlow<BackupState> = _state.asStateFlow()

    private val lock = Mutex()
    private var job: Job? = null

    val isBusy: Boolean get() = _state.value is BackupState.Working

    fun save(uri: Uri, withText: Boolean) = run(BackupStep.SAVING) {
        val (books, bytes) = writeAndTest(uri, withText) { _state.value = it }
        noteBackup(books, bytes)
        _state.value = BackupState.Saved(books, bytes, withText)
    }

    fun check(uri: Uri) = run(BackupStep.CHECKING) {
        val source = UriSource(context, uri)
        try {
            val summary = LibraryBackupManager.check(source) { _state.value = BackupState.Working(BackupStep.CHECKING, it) }
            _state.value = BackupState.Ready(uri, source.name, summary, libraryIsEmpty = db.novelDao().getLibraryOnce().isEmpty())
        } catch (p: BackupProblem) {
            if (p.kind != BackupProblemKind.OTHER_APP) throw p
            _state.value = BackupState.OtherApp(uri, source.name)
        }
    }

    fun restore(ready: BackupState.Ready, mode: RestoreMode, withSettings: Boolean) = run(BackupStep.RESTORING, mode) {
        if (mode == RestoreMode.REPLACE && context.filesDir.usableSpace < LibraryBackupManager.spaceNeededToReplace(ready.summary)) {
            throw BackupProblem(BackupProblemKind.NO_SPACE)
        }
        val result = LibraryBackupManager.restore(db, context.filesDir, UriSource(context, ready.uri), ready.summary, mode) {
            _state.value = BackupState.Working(BackupStep.RESTORING, it)
        }
        // A library from 1.x has not had the repairs this version did when it first started.
        if (mode == RestoreMode.REPLACE && ready.summary.version < 2) LibraryTidy.tidyShelvesAndTitles(context, db)
        if (withSettings) preferences.importAll(result.settings)
        // Comics and Watch ride along in the same file: Saved and where you stopped always come back.
        result.settings[MediaStore.BACKUP_KEY]?.let { MediaStore.importFrom(context.filesDir, it.substringAfter(':'), withSettings) }
        SampleLibrarySeeder.seedIfNeeded(db)
        val setup = PluginSetup.read(result.settings[PluginSetup.BACKUP_KEY])
        if (setup != null) bringBack(setup)
        _state.value = BackupState.Restored(result, mode, setup?.count ?: 0)
    }

    fun cancel() {
        job?.cancel()
    }

    fun dismiss() {
        if (!isBusy) _state.value = BackupState.Idle
    }

    /** Only for pictures and tests. */
    internal fun showForTest(state: BackupState) {
        _state.value = state
    }

    private fun run(step: BackupStep, mode: RestoreMode? = null, block: suspend () -> Unit) {
        if (!lock.tryLock()) return
        _state.value = BackupState.Working(step)
        job = scope.launch(Dispatchers.IO) {
            try {
                block()
            } catch (ce: CancellationException) {
                _state.value = BackupState.Stopped(step, mode)
                throw ce
            } catch (t: Throwable) {
                _state.value = BackupState.Failed(step, kindOf(t), mode)
            } finally {
                lock.unlock()
            }
        }
    }

    /** Called by the weekly worker. Leaves the page's state alone. Returns true when a tested file is in the folder. */
    suspend fun autoBackup(): Boolean = withContext(Dispatchers.IO) {
        val now = notes.notes.value
        if (!now.autoBackup || now.autoFolder.isBlank()) return@withContext true
        if (!lock.tryLock()) return@withContext false
        try {
            val folder = Uri.parse(now.autoFolder)
            val parent = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
            val file = DocumentsContract.createDocument(
                context.contentResolver, parent, ZIP, AutoBackupFiles.name(LocalDate.now(), BuildConfig.TEST_APP)
            ) ?: throw FileNotFoundException()
            val (books, bytes) = writeAndTest(file, now.autoWithText) {}
            noteBackup(books, bytes)
            notes.update { it.copy(autoProblem = "") }
            // Old files go only after the new one was read back.
            runCatching { dropOldFiles(folder) }
            true
        } catch (ce: CancellationException) {
            notes.update { it.copy(autoProblem = AUTO_STOPPED) }
            throw ce
        } catch (t: Throwable) {
            val kind = kindOf(t)
            notes.update { it.copy(autoProblem = if (kind == BackupProblemKind.NO_SPACE) AUTO_NO_SPACE else AUTO_NO_FOLDER) }
            false
        } finally {
            lock.unlock()
        }
    }

    private fun noteBackup(books: Int, bytes: Long) =
        notes.update { it.copy(lastBackupAt = System.currentTimeMillis(), lastBackupBytes = bytes, lastBackupBooks = books) }

    /** Writes the file, then reads all of it back. Only then is it called a backup. */
    private suspend fun writeAndTest(uri: Uri, withText: Boolean, tell: (BackupState.Working) -> Unit): Pair<Int, Long> {
        try {
            val out = try {
                context.contentResolver.openOutputStream(uri, "wt")
            } catch (e: IllegalArgumentException) {
                context.contentResolver.openOutputStream(uri)
            } ?: throw FileNotFoundException()
            val end = out.use {
                LibraryBackupManager.write(db, preferences.exportAll() + listOfNotNull(
                    MediaStore.exportFor(context.filesDir)?.let { m -> MediaStore.BACKUP_KEY to "m:$m" },
                    pluginsNow()?.takeUnless { p -> p.isEmpty }?.let { p -> PluginSetup.BACKUP_KEY to PluginSetup.write(p) }
                ), BuildConfig.VERSION_NAME, it, withText) { done, total ->
                    tell(BackupState.Working(BackupStep.SAVING, if (total == 0) null else done.toFloat() / total, done, total))
                }
            }
            val source = UriSource(context, uri)
            val back = BackupReader.check(source) { tell(BackupState.Working(BackupStep.TESTING, it)) }
            if (back.books != end.books || back.chapters != end.chapters) throw BackupProblem(BackupProblemKind.BROKEN)
            return end.books to source.sizeBytes
        } catch (t: Throwable) {
            deleteUnfinished(uri)
            throw if (t is IOException && t !is FileNotFoundException && !isFull(t)) BackupProblem(BackupProblemKind.CANNOT_WRITE, t) else t
        }
    }

    /** The test app never deletes a file on the phone, not even its own half-written one. */
    private fun deleteUnfinished(uri: Uri) {
        if (BuildConfig.TEST_APP) return
        runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
    }

    private fun dropOldFiles(folder: Uri) {
        if (BuildConfig.TEST_APP) return
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
        val byName = HashMap<String, String>()
        context.contentResolver.query(
            children,
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_DOCUMENT_ID),
            null, null, null
        )?.use { c -> while (c.moveToNext()) byName[c.getString(0) ?: continue] = c.getString(1) ?: continue }
        for (name in AutoBackupFiles.toDelete(byName.keys.toList(), BuildConfig.TEST_APP)) {
            DocumentsContract.deleteDocument(context.contentResolver, DocumentsContract.buildDocumentUriUsingTree(folder, byName.getValue(name)))
        }
    }

    /** Keeps the right to write in [folder] after a restart. False when Android does not give it. */
    fun useFolder(folder: Uri): Boolean = runCatching {
        val rights = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        context.contentResolver.takePersistableUriPermission(folder, rights)
        val old = notes.notes.value.autoFolder
        if (old.isNotBlank() && old != folder.toString()) {
            runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(old), rights) }
        }
        val name = DocumentsContract.getTreeDocumentId(folder).substringAfter(':').ifBlank { "Phone storage" }
        notes.update { it.copy(autoFolder = folder.toString(), autoFolderName = name, autoProblem = "", autoBackup = true) }
    }.isSuccess

    companion object {
        const val ZIP = "application/zip"
        const val AUTO_STOPPED = "The phone stopped the last automatic backup before it was finished."
        const val AUTO_NO_SPACE = "There was not enough room for the last automatic backup."
        const val AUTO_NO_FOLDER = "The app could not write in the folder. Choose the folder again."

        internal fun kindOf(t: Throwable): BackupProblemKind = when {
            t is BackupProblem && t.cause?.let { isFull(it) } == true -> BackupProblemKind.NO_SPACE
            t is BackupProblem -> t.kind
            isFull(t) || t is android.database.sqlite.SQLiteFullException -> BackupProblemKind.NO_SPACE
            t is OutOfMemoryError -> BackupProblemKind.BROKEN
            else -> BackupProblemKind.CANNOT_READ
        }

        private fun isFull(t: Throwable): Boolean =
            generateSequence(t) { it.cause }.take(5).any { it.message?.contains("ENOSPC") == true || it.message?.contains("No space left") == true }
    }
}

/** A file the reader picked. */
class UriSource(private val context: Context, private val uri: Uri) : BackupSource {
    private val described: Pair<String, Long> by lazy {
        var name = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
        var size = 0L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    if (!c.isNull(0)) name = c.getString(0)
                    if (!c.isNull(1)) size = c.getLong(1)
                }
            }
        }
        if (size <= 0L) size = runCatching { context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } }.getOrNull()?.coerceAtLeast(0L) ?: 0L
        name to size
    }
    val name: String get() = described.first
    override val sizeBytes: Long get() = described.second
    override fun open(): InputStream = context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException()
}
