package com.deathknell.vellumnovel.data.migration

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.deathknell.vellumnovel.data.engine.BookImportException
import com.deathknell.vellumnovel.data.engine.LibraryBackupManager
import com.deathknell.vellumnovel.data.engine.LocalBookImporter
import com.deathknell.vellumnovel.data.local.AutoFixConfig
import com.deathknell.vellumnovel.data.local.ImportLedgerEntity
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

enum class ImportPhase {
    IDLE, SCANNING, IMPORTING, RECONCILING, COMPLETED, CANCELLED, FAILED
}

/** A file that could not be added, with a reason written for the reader. */
data class ImportFailure(val fileName: String, val reason: String)

data class BulkImportState(
    val phase: ImportPhase = ImportPhase.IDLE,
    val totalFiles: Int = 0,
    val processedFiles: Int = 0,
    val importedCount: Int = 0,
    /** Books from another app's backup that were matched with a book already here. */
    val mergedCount: Int = 0,
    /** Books from another app's backup that still need their file. */
    val trackedCount: Int = 0,
    /** Already in the library. */
    val skippedCount: Int = 0,
    /** Left out because the reader removed them from the library before. */
    val removedBeforeCount: Int = 0,
    val failedCount: Int = 0,
    val currentFileName: String = "",
    val summaryMessage: String? = null,
    val failures: List<ImportFailure> = emptyList(),
    val canRetry: Boolean = false
) {
    val isActive: Boolean
        get() = phase == ImportPhase.SCANNING || phase == ImportPhase.IMPORTING || phase == ImportPhase.RECONCILING
}

/** One folder found on the phone, with its files sorted into new and known. */
data class FoundFolder(
    val folder: DetectedBookFolder,
    val newFiles: List<File>,
    val inLibrary: Int,
    val removedFiles: List<File>
)

data class FoundOnPhone(val folders: List<FoundFolder>, val backups: List<DetectedBackupFile>)

/**
 * Runs one import at a time in the app's own scope, so it carries on when the sheet closes. Books
 * that are done are written down, so a stopped import picks up where it was.
 */
class BulkImportCoordinator(
    private val context: Context,
    private val db: VellumDatabase,
    private val localBookImporter: LocalBookImporter,
    private val appScope: CoroutineScope
) {
    /** Called after an import that added at least one book. Set once in VellumApplication. */
    @Volatile
    var afterImport: suspend () -> Unit = {}

    private val _state = MutableStateFlow(BulkImportState())
    val state: StateFlow<BulkImportState> = _state.asStateFlow()

    private val running = AtomicBoolean(false)
    private var activeJob: Job? = null
    @Volatile
    private var failedBooks: List<BookFile> = emptyList()

    /** One file to add, whether it was found by the app or picked in the phone's own file picker. */
    private sealed interface BookFile {
        val name: String
        val size: Long
        val fingerprint: String

        class OnDisk(val file: File) : BookFile {
            private val mark = FileMark.of(file)
            override val name: String get() = file.name
            override val size get() = mark.size
            override val fingerprint get() = mark.fingerprint
        }

        class Picked(val doc: ScannedDoc) : BookFile {
            override val name get() = doc.displayName
            override val size get() = doc.sizeBytes
            override val fingerprint get() = doc.fingerprint
        }
    }

    private class BackupFile(val name: String, val read: () -> String)

    fun cancelImport() {
        activeJob?.cancel()
    }

    fun dismissBanner() {
        if (!_state.value.isActive) {
            failedBooks = emptyList()
            _state.value = BulkImportState()
        }
    }

    /** Sorts the files of a scan into new, already here, and removed before. Opens no file. */
    suspend fun compareWithLibrary(scan: StorageScanResult): FoundOnPhone = withContext(Dispatchers.IO) {
        val matcher = matcher()
        FoundOnPhone(
            folders = scan.folders.map { folder ->
                val byState = folder.files.groupBy { matcher.state(it) }
                FoundFolder(
                    folder = folder,
                    newFiles = byState[KnownState.NEW].orEmpty(),
                    inLibrary = byState[KnownState.IN_LIBRARY].orEmpty().size,
                    removedFiles = byState[KnownState.REMOVED].orEmpty()
                )
            },
            backups = scan.backups
        )
    }

    fun importBackupUri(uri: Uri) = launchImport("Reading the backup", ImportPhase.RECONCILING) {
        val raw = context.contentResolver.openInputStream(uri)?.use { String(it.readBytes(), Charsets.UTF_8) }.orEmpty()
        when (QuickNovelBackupParser.detectFileKind(raw)) {
            DetectedFileKind.QUICKNOVEL_BACKUP -> {
                val result = MigrationReconciler.reconcileBackup(db, QuickNovelBackupParser.parse(raw))
                finish(BulkImportState(mergedCount = result.mergedLocalCount, trackedCount = result.createdTrackedCount))
            }
            DetectedFileKind.VELLUM_BACKUP ->
                finish(BulkImportState(importedCount = LibraryBackupManager.restoreIntoDatabase(db, raw)))
            DetectedFileKind.PLAIN_BOOK ->
                throw BookImportException("That file is not a backup from QuickNovel, NeoQN or VellumNovel.")
        }
    }

    /** Files the app found itself. The reader chose them, so a book removed before comes back. */
    fun importDirectFiles(bookFiles: List<File>, backupFiles: List<File>, config: AutoFixConfig) {
        if (bookFiles.isEmpty() && backupFiles.isEmpty()) return
        launchImport("Getting ready", ImportPhase.SCANNING) {
            process(
                books = bookFiles.map { BookFile.OnDisk(it) },
                backups = backupFiles.map { f -> BackupFile(f.name) { f.readText(Charsets.UTF_8) } },
                config = config,
                bringBackRemoved = true
            )
        }
    }

    /** A folder picked by hand. Books the reader removed before stay out. */
    fun importFolderTree(treeUri: Uri, config: AutoFixConfig) = launchImport("Looking in the folder", ImportPhase.SCANNING) {
        SafFolderScanner.takeTreePermission(context, treeUri)
        processPicked(SafFolderScanner.scanTree(context, treeUri), config, bringBackRemoved = false)
    }

    fun importMultipleFiles(uris: List<Uri>, config: AutoFixConfig) {
        if (uris.isEmpty()) return
        launchImport("Getting ready", ImportPhase.SCANNING) {
            processPicked(uris.map(::describe), config, bringBackRemoved = true)
        }
    }

    fun retryFailed(config: AutoFixConfig) {
        val again = failedBooks
        if (again.isEmpty()) return
        launchImport("Trying again", ImportPhase.SCANNING) { process(again, emptyList(), config, bringBackRemoved = true) }
    }

    private fun launchImport(label: String, phase: ImportPhase, block: suspend () -> Unit) {
        if (!running.compareAndSet(false, true)) return
        failedBooks = emptyList()
        _state.value = BulkImportState(phase = phase, currentFileName = label)
        activeJob = appScope.launch(Dispatchers.IO) {
            try {
                block()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _state.value = BulkImportState(phase = ImportPhase.FAILED, failedCount = 1, summaryMessage = BookImportException.from(e).message)
            }
        }.also { job ->
            job.invokeOnCompletion {
                _state.update {
                    if (it.isActive) it.copy(phase = ImportPhase.CANCELLED, summaryMessage = "Stopped. ${importSummary(it)}") else it
                }
                val added = _state.value.let { it.importedCount + it.trackedCount } > 0
                running.set(false)
                if (added) appScope.launch { afterImport() }
            }
        }
    }

    private fun describe(uri: Uri): ScannedDoc {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "book"
        var size = 0L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = c.getColumnIndex(OpenableColumns.SIZE)
                    if (ni >= 0) name = c.getString(ni) ?: name
                    if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                }
            }
        }
        return ScannedDoc(uri, uri.toString(), name, context.contentResolver.getType(uri).orEmpty(), size, 0L, "")
    }

    private suspend fun processPicked(docs: List<ScannedDoc>, config: AutoFixConfig, bringBackRemoved: Boolean) {
        val books = mutableListOf<BookFile>()
        val backups = mutableListOf<Pair<Long, BackupFile>>()
        for (doc in docs) {
            currentCoroutineContext().ensureActive()
            if (doc.extension == "txt" || doc.extension == "json") {
                when (QuickNovelBackupParser.detectFileKind(headOf(doc))) {
                    DetectedFileKind.PLAIN_BOOK -> if (doc.extension == "txt") books.add(BookFile.Picked(doc))
                    else -> backups.add(doc.lastModified to BackupFile(doc.displayName) {
                        context.contentResolver.openInputStream(doc.uri)?.use { String(it.readBytes(), Charsets.UTF_8) }.orEmpty()
                    })
                }
            } else {
                books.add(BookFile.Picked(doc))
            }
        }
        // Oldest first, so the newest backup has the last word.
        process(books, backups.sortedBy { it.first }.map { it.second }, config, bringBackRemoved)
    }

    private fun headOf(doc: ScannedDoc): String = runCatching {
        context.contentResolver.openInputStream(doc.uri)?.use { stream ->
            val buf = ByteArray(16 * 1024)
            val n = stream.read(buf)
            if (n > 0) String(buf, 0, n, Charsets.UTF_8) else ""
        }.orEmpty()
    }.getOrDefault("")

    private suspend fun matcher(): ImportMatcher = ImportMatcher(
        ledger = db.importLedgerDao().getAllOnce(),
        inLibraryById = db.novelDao().getAllOnce().associate { it.id to it.inLibrary }
    )

    private suspend fun process(books: List<BookFile>, backups: List<BackupFile>, config: AutoFixConfig, bringBackRemoved: Boolean) {
        val rules = db.replaceRuleDao().getActiveForNovel(null)
        val matcher = matcher()
        val failed = ConcurrentLinkedQueue<Pair<BookFile?, ImportFailure>>()
        val queue = ConcurrentLinkedQueue(books)

        _state.value = BulkImportState(phase = ImportPhase.IMPORTING, totalFiles = books.size + backups.size)
        // Two at a time: the phone has two fast cores.
        coroutineScope {
            repeat(minOf(2, books.size)) {
                launch(Dispatchers.IO) {
                    while (true) {
                        val book = queue.poll() ?: break
                        ensureActive()
                        _state.update { it.copy(currentFileName = book.name.substringBeforeLast('.')) }
                        val step = importOne(book, matcher, config, rules, bringBackRemoved)
                        if (step is Step.Failed) failed.add(book to ImportFailure(book.name, step.reason))
                        _state.update { it.after(step) }
                    }
                }
            }
        }

        if (backups.isNotEmpty()) _state.update { it.copy(phase = ImportPhase.RECONCILING, currentFileName = "Bringing back your place") }
        for (backup in backups) {
            currentCoroutineContext().ensureActive()
            try {
                readBackup(backup)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                failed.add(null to ImportFailure(backup.name, "The backup could not be read."))
                _state.update { it.copy(failedCount = it.failedCount + 1) }
            }
            _state.update { it.copy(processedFiles = it.processedFiles + 1) }
        }

        failedBooks = failed.mapNotNull { it.first }
        finish(_state.value.copy(failures = failed.map { it.second }, canRetry = failedBooks.isNotEmpty()))
    }

    private suspend fun readBackup(backup: BackupFile) {
        val raw = backup.read()
        if (QuickNovelBackupParser.detectFileKind(raw) == DetectedFileKind.VELLUM_BACKUP) {
            val restored = LibraryBackupManager.restoreIntoDatabase(db, raw)
            _state.update { it.copy(importedCount = it.importedCount + restored) }
        } else {
            val result = MigrationReconciler.reconcileBackup(db, QuickNovelBackupParser.parse(raw))
            _state.update {
                it.copy(mergedCount = it.mergedCount + result.mergedLocalCount, trackedCount = it.trackedCount + result.createdTrackedCount)
            }
        }
    }

    private sealed interface Step {
        data object Added : Step
        data object AlreadyHere : Step
        data object LeftOut : Step
        class Failed(val reason: String) : Step
    }

    private fun BulkImportState.after(step: Step) = copy(
        processedFiles = processedFiles + 1,
        importedCount = importedCount + if (step == Step.Added) 1 else 0,
        skippedCount = skippedCount + if (step == Step.AlreadyHere) 1 else 0,
        removedBeforeCount = removedBeforeCount + if (step == Step.LeftOut) 1 else 0,
        failedCount = failedCount + if (step is Step.Failed) 1 else 0
    )

    private suspend fun importOne(
        book: BookFile,
        matcher: ImportMatcher,
        config: AutoFixConfig,
        rules: List<ReplaceRuleEntity>,
        bringBackRemoved: Boolean
    ): Step {
        when (matcher.state(book.fingerprint, book.name, book.size)) {
            KnownState.IN_LIBRARY -> return Step.AlreadyHere
            KnownState.REMOVED -> if (!bringBackRemoved) return Step.LeftOut
            KnownState.NEW -> Unit
        }
        val result = when (book) {
            is BookFile.OnDisk -> localBookImporter.importFileDetailed(book.file, config, rules)
            is BookFile.Picked -> localBookImporter.importUriDetailed(book.doc.uri, config, rules, book.doc.displayName, book.doc.mimeType)
        }
        val added = result.getOrElse { error ->
            val reason = BookImportException.from(error).message.orEmpty()
            db.importLedgerDao().upsert(
                ImportLedgerEntity(fingerprint = book.fingerprint, fileName = book.name, status = "FAILED", errorMsg = reason)
            )
            return Step.Failed(reason)
        }
        db.importLedgerDao().upsert(
            ImportLedgerEntity(
                fingerprint = book.fingerprint,
                contentSha256 = added.contentSha256,
                novelId = added.novel.id,
                fileName = book.name,
                status = "COMPLETED"
            )
        )
        return if (added.wasDuplicate) Step.AlreadyHere else Step.Added
    }

    private fun finish(result: BulkImportState) {
        _state.value = result.copy(phase = ImportPhase.COMPLETED, currentFileName = "", summaryMessage = importSummary(result))
    }
}

/** "188 added, 5 were already here, 2 could not be read." */
fun importSummary(s: BulkImportState): String {
    val parts = buildList {
        if (s.importedCount > 0) add("${s.importedCount} added")
        if (s.mergedCount > 0) add("your place came back in ${books(s.mergedCount)}")
        if (s.trackedCount > 0) add("${books(s.trackedCount)} still ${if (s.trackedCount == 1) "needs its" else "need their"} file")
        if (s.skippedCount > 0) add("${s.skippedCount} ${if (s.skippedCount == 1) "was" else "were"} already here")
        if (s.removedBeforeCount > 0) add("${s.removedBeforeCount} you removed before stayed out")
        if (s.failedCount > 0) add("${s.failedCount} could not be read")
    }
    if (parts.isEmpty()) return if (s.phase == ImportPhase.CANCELLED || s.isActive) "Nothing was added." else "No books were found there."
    return parts.joinToString(", ").replaceFirstChar { it.uppercase() } + "."
}

private fun books(n: Int) = if (n == 1) "1 book" else "$n books"
