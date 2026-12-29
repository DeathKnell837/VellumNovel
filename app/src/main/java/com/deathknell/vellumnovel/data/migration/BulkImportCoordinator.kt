package com.deathknell.vellumnovel.data.migration

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.deathknell.vellumnovel.data.engine.LibraryBackupManager
import com.deathknell.vellumnovel.data.engine.LocalBookImporter
import com.deathknell.vellumnovel.data.local.AutoFixConfig
import com.deathknell.vellumnovel.data.local.ImportLedgerEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

enum class ImportPhase {
    IDLE, SCANNING, IMPORTING, RECONCILING, COMPLETED, CANCELLED, FAILED
}

data class BulkImportState(
    val phase: ImportPhase = ImportPhase.IDLE,
    val totalFiles: Int = 0,
    val processedFiles: Int = 0,
    val importedCount: Int = 0,
    val mergedCount: Int = 0,
    val trackedCount: Int = 0,
    val skippedCount: Int = 0,
    val failedCount: Int = 0,
    val currentFileName: String = "",
    val summaryMessage: String? = null
) {
    val isActive: Boolean
        get() = phase == ImportPhase.SCANNING || phase == ImportPhase.IMPORTING || phase == ImportPhase.RECONCILING
}

class BulkImportCoordinator(
    private val context: Context,
    private val db: VellumDatabase,
    private val localBookImporter: LocalBookImporter,
    private val appScope: CoroutineScope
) {
    private val _state = MutableStateFlow(BulkImportState())
    val state: StateFlow<BulkImportState> = _state.asStateFlow()

    private val running = AtomicBoolean(false)
    private var activeJob: Job? = null

    fun cancelImport() {
        activeJob?.cancel()
        running.set(false)
        _state.update {
            it.copy(phase = ImportPhase.CANCELLED, summaryMessage = "Import cancelled (${it.importedCount} imported)")
        }
    }

    fun dismissBanner() {
        if (!_state.value.isActive) {
            _state.value = BulkImportState()
        }
    }

    fun importBackupUri(uri: Uri) {
        if (!running.compareAndSet(false, true)) return
        activeJob = appScope.launch(Dispatchers.IO) {
            _state.value = BulkImportState(phase = ImportPhase.RECONCILING, currentFileName = "Reading backup file…")
            try {
                val raw = context.contentResolver.openInputStream(uri)?.use { String(it.readBytes(), Charsets.UTF_8) }
                    ?: error("Could not read backup file.")
                when (QuickNovelBackupParser.detectFileKind(raw)) {
                    DetectedFileKind.QUICKNOVEL_BACKUP -> {
                        val parsed = QuickNovelBackupParser.parse(raw)
                        val res = MigrationReconciler.reconcileBackup(db, parsed)
                        _state.value = BulkImportState(
                            phase = ImportPhase.COMPLETED,
                            mergedCount = res.mergedLocalCount,
                            trackedCount = res.createdTrackedCount,
                            summaryMessage = "Migrated ${parsed.flavor}: ${res.mergedLocalCount} matched, ${res.createdTrackedCount} tracked" +
                                if (res.rulesImported > 0) ", ${res.rulesImported} rules" else ""
                        )
                    }
                    DetectedFileKind.VELLUM_BACKUP -> {
                        val count = LibraryBackupManager.restoreIntoDatabase(db, raw)
                        _state.value = BulkImportState(
                            phase = ImportPhase.COMPLETED,
                            importedCount = count,
                            summaryMessage = "Restored $count books from VellumNovel backup"
                        )
                    }
                    DetectedFileKind.PLAIN_BOOK -> {
                        error("This file does not look like a QuickNovel, NeoQN, or VellumNovel backup.")
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _state.value = BulkImportState(
                    phase = ImportPhase.FAILED,
                    failedCount = 1,
                    summaryMessage = "Backup import failed: ${e.message}"
                )
            } finally {
                running.set(false)
            }
        }
    }

    /**
     * Zero-copy direct bulk import for native java.io.File lists (from Auto-Scan or In-App Folder Browser).
     * Runs 2-worker parallel ingestion with ImportLedger resumability, then reconciles QuickNovel/NeoQN backups.
     */
    fun importDirectFiles(bookFiles: List<File>, backupFiles: List<File>, config: AutoFixConfig) {
        if (bookFiles.isEmpty() && backupFiles.isEmpty()) return
        if (!running.compareAndSet(false, true)) return
        activeJob = appScope.launch(Dispatchers.IO) {
            try {
                processDirectFiles(bookFiles, backupFiles, config)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _state.value = BulkImportState(
                    phase = ImportPhase.FAILED,
                    summaryMessage = "Bulk import failed: ${e.message}"
                )
            } finally {
                running.set(false)
            }
        }
    }

    /**
     * Scans a user-chosen local folder directly via java.io.File and imports every book & backup inside.
     */
    fun importDirectFolder(folder: File, config: AutoFixConfig) {
        if (!running.compareAndSet(false, true)) return
        activeJob = appScope.launch(Dispatchers.IO) {
            _state.value = BulkImportState(phase = ImportPhase.SCANNING, currentFileName = "Scanning ${folder.name}…")
            try {
                val scanned = DirectStorageScanner.scanExplicitFolder(folder)
                if (scanned.bookFiles.isEmpty() && scanned.backupFiles.isEmpty()) {
                    _state.value = BulkImportState(
                        phase = ImportPhase.COMPLETED,
                        summaryMessage = "No EPUB, TXT, FB2, or backup files found in ${folder.name}."
                    )
                    return@launch
                }
                processDirectFiles(scanned.bookFiles, scanned.backupFiles, config)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _state.value = BulkImportState(
                    phase = ImportPhase.FAILED,
                    summaryMessage = "Folder import failed: ${e.message}"
                )
            } finally {
                running.set(false)
            }
        }
    }

    private suspend fun processDirectFiles(bookFiles: List<File>, backupFiles: List<File>, config: AutoFixConfig) {
        val rules = db.replaceRuleDao().getActiveForNovel(null)
        val total = bookFiles.size + backupFiles.size
        val processed = AtomicInteger(0)
        val imported = AtomicInteger(0)
        val merged = AtomicInteger(0)
        val tracked = AtomicInteger(0)
        val skipped = AtomicInteger(0)
        val failed = AtomicInteger(0)

        _state.value = BulkImportState(
            phase = ImportPhase.IMPORTING,
            totalFiles = total,
            currentFileName = if (bookFiles.isNotEmpty()) "Importing ${bookFiles.size} books…" else "Preparing backups…"
        )

        val semaphore = Semaphore(2)
        val lastEmitMs = AtomicLong(0L)
        coroutineScope {
            bookFiles.map { file ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        coroutineContext.ensureActive()
                        val canonicalPath = DirectStorageScanner.safeCanonical(file)
                        val fingerprint = "file://$canonicalPath|${file.length()}|${file.lastModified()}"
                        val existingLedger = if (file.length() > 0L && file.lastModified() > 0L) {
                            db.importLedgerDao().getByFingerprint(fingerprint)
                        } else null

                        if (existingLedger?.status == "COMPLETED" && db.novelDao().getById(existingLedger.novelId) != null) {
                            skipped.incrementAndGet()
                        } else {
                            val res = localBookImporter.importFileDetailed(
                                file = file,
                                config = config,
                                globalRules = rules,
                                skipIfHashExists = true
                            )
                            res.onSuccess { detail ->
                                when {
                                    detail.wasDuplicate -> skipped.incrementAndGet()
                                    detail.upgradedTracked -> {
                                        imported.incrementAndGet()
                                        merged.incrementAndGet()
                                    }
                                    else -> imported.incrementAndGet()
                                }
                                db.importLedgerDao().upsert(
                                    ImportLedgerEntity(
                                        fingerprint = fingerprint,
                                        contentSha256 = detail.contentSha256,
                                        novelId = detail.novel.id,
                                        fileName = file.name,
                                        status = "COMPLETED"
                                    )
                                )
                            }.onFailure { err ->
                                failed.incrementAndGet()
                                db.importLedgerDao().upsert(
                                    ImportLedgerEntity(
                                        fingerprint = fingerprint,
                                        fileName = file.name,
                                        status = "FAILED",
                                        errorMsg = err.message
                                    )
                                )
                            }
                        }

                        val done = processed.incrementAndGet()
                        val now = System.currentTimeMillis()
                        val prev = lastEmitMs.get()
                        if ((now - prev >= 120L && lastEmitMs.compareAndSet(prev, now)) || done == bookFiles.size) {
                            _state.update {
                                it.copy(
                                    processedFiles = done,
                                    importedCount = imported.get(),
                                    mergedCount = merged.get(),
                                    skippedCount = skipped.get(),
                                    failedCount = failed.get(),
                                    currentFileName = file.name
                                )
                            }
                        }
                    }
                }
            }.awaitAll()
        }

        if (backupFiles.isNotEmpty()) {
            _state.update { it.copy(phase = ImportPhase.RECONCILING, currentFileName = "Matching QuickNovel progress…") }
            for (backupFile in backupFiles) {
                coroutineContext.ensureActive()
                try {
                    val raw = backupFile.readText(Charsets.UTF_8)
                    when (QuickNovelBackupParser.detectFileKind(raw)) {
                        DetectedFileKind.QUICKNOVEL_BACKUP -> {
                            val parsed = QuickNovelBackupParser.parse(raw)
                            val r = MigrationReconciler.reconcileBackup(db, parsed)
                            merged.addAndGet(r.mergedLocalCount)
                            tracked.addAndGet(r.createdTrackedCount)
                        }
                        DetectedFileKind.VELLUM_BACKUP -> {
                            imported.addAndGet(LibraryBackupManager.restoreIntoDatabase(db, raw))
                        }
                        DetectedFileKind.PLAIN_BOOK -> Unit
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    failed.incrementAndGet()
                }
                val done = processed.incrementAndGet()
                _state.update {
                    it.copy(
                        processedFiles = done,
                        importedCount = imported.get(),
                        mergedCount = merged.get(),
                        trackedCount = tracked.get(),
                        failedCount = failed.get(),
                        currentFileName = backupFile.name
                    )
                }
            }
        }

        val summary = buildString {
            append("Imported ${imported.get()}")
            if (merged.get() > 0) append(" · Linked ${merged.get()} QN")
            if (tracked.get() > 0) append(" · ${tracked.get()} tracked")
            if (skipped.get() > 0) append(" · ${skipped.get()} skipped")
            if (failed.get() > 0) append(" · ${failed.get()} failed")
        }
        _state.value = BulkImportState(
            phase = ImportPhase.COMPLETED,
            totalFiles = total,
            processedFiles = total,
            importedCount = imported.get(),
            mergedCount = merged.get(),
            trackedCount = tracked.get(),
            skippedCount = skipped.get(),
            failedCount = failed.get(),
            summaryMessage = summary
        )
    }

    fun importFolderTree(treeUri: Uri, config: AutoFixConfig) {
        if (!running.compareAndSet(false, true)) return
        SafFolderScanner.takeTreePermission(context, treeUri)
        activeJob = appScope.launch(Dispatchers.IO) {
            _state.value = BulkImportState(phase = ImportPhase.SCANNING, currentFileName = "Scanning folder…")
            try {
                val docs = SafFolderScanner.scanTree(context, treeUri)
                if (docs.isEmpty()) {
                    _state.value = BulkImportState(
                        phase = ImportPhase.COMPLETED,
                        summaryMessage = "No EPUB, TXT, or backup files found in that folder."
                    )
                    return@launch
                }
                processScannedDocs(docs, config)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _state.value = BulkImportState(
                    phase = ImportPhase.FAILED,
                    summaryMessage = "Folder scan failed: ${e.message}"
                )
            } finally {
                running.set(false)
            }
        }
    }

    fun importMultipleFiles(uris: List<Uri>, config: AutoFixConfig) {
        if (uris.isEmpty()) return
        if (!running.compareAndSet(false, true)) return
        activeJob = appScope.launch(Dispatchers.IO) {
            _state.value = BulkImportState(phase = ImportPhase.SCANNING, currentFileName = "Inspecting selected files…")
            try {
                val docs = uris.map { uri ->
                    var name = uri.lastPathSegment?.substringAfterLast('/') ?: "book"
                    var size = 0L
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            val si = c.getColumnIndex(OpenableColumns.SIZE)
                            if (ni >= 0) name = c.getString(ni) ?: name
                            if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                        }
                    }
                    ScannedDoc(uri, uri.toString(), name, context.contentResolver.getType(uri).orEmpty(), size, 0L, "")
                }
                processScannedDocs(docs, config)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _state.value = BulkImportState(
                    phase = ImportPhase.FAILED,
                    summaryMessage = "Import failed: ${e.message}"
                )
            } finally {
                running.set(false)
            }
        }
    }

    private suspend fun processScannedDocs(docs: List<ScannedDoc>, config: AutoFixConfig) {
        val rules = db.replaceRuleDao().getActiveForNovel(null)
        val processed = AtomicInteger(0)
        val imported = AtomicInteger(0)
        val merged = AtomicInteger(0)
        val tracked = AtomicInteger(0)
        val skipped = AtomicInteger(0)
        val failed = AtomicInteger(0)

        val backupDocs = mutableListOf<Pair<ScannedDoc, DetectedFileKind>>()
        val bookDocs = mutableListOf<ScannedDoc>()

        // Sniff first 16 KB of .txt and .json files so QN_Backup_*.txt & neoQN_Backup_*.json are processed cleanly!
        for (doc in docs) {
            coroutineContext.ensureActive()
            if (doc.extension == "txt" || doc.extension == "json") {
                val head = runCatching {
                    context.contentResolver.openInputStream(doc.uri)?.use { stream ->
                        val buf = ByteArray(16 * 1024)
                        val n = stream.read(buf)
                        if (n > 0) String(buf, 0, n, Charsets.UTF_8) else ""
                    }.orEmpty()
                }.getOrDefault("")
                val kind = QuickNovelBackupParser.detectFileKind(head)
                if (kind == DetectedFileKind.QUICKNOVEL_BACKUP || kind == DetectedFileKind.VELLUM_BACKUP) {
                    backupDocs.add(doc to kind)
                } else if (doc.extension == "txt") {
                    bookDocs.add(doc)
                }
            } else {
                bookDocs.add(doc)
            }
        }

        val total = bookDocs.size + backupDocs.size
        _state.value = BulkImportState(phase = ImportPhase.IMPORTING, totalFiles = total, currentFileName = "Importing ${bookDocs.size} books…")

        // Pass 1: Bounded 2-worker parallel EPUB/TXT ingestion (tuned for Unisoc T606 2× A75 cores!)
        val semaphore = Semaphore(2)
        val lastEmitMs = AtomicLong(0L)
        coroutineScope {
            bookDocs.map { doc ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        coroutineContext.ensureActive()
                        // Resumability check via ImportLedger
                        val existingLedger = if (doc.sizeBytes > 0L && doc.lastModified > 0L) {
                            db.importLedgerDao().getByFingerprint(doc.fingerprint)
                        } else null

                        if (existingLedger?.status == "COMPLETED" && db.novelDao().getById(existingLedger.novelId) != null) {
                            skipped.incrementAndGet()
                        } else {
                            val res = localBookImporter.importUriDetailed(
                                uri = doc.uri,
                                config = config,
                                globalRules = rules,
                                knownFileName = doc.displayName,
                                knownMime = doc.mimeType,
                                skipIfHashExists = true
                            )
                            res.onSuccess { detail ->
                                when {
                                    detail.wasDuplicate -> skipped.incrementAndGet()
                                    detail.upgradedTracked -> {
                                        imported.incrementAndGet()
                                        merged.incrementAndGet()
                                    }
                                    else -> imported.incrementAndGet()
                                }
                                db.importLedgerDao().upsert(
                                    ImportLedgerEntity(
                                        fingerprint = doc.fingerprint,
                                        contentSha256 = detail.contentSha256,
                                        novelId = detail.novel.id,
                                        fileName = doc.displayName,
                                        status = "COMPLETED"
                                    )
                                )
                            }.onFailure { err ->
                                failed.incrementAndGet()
                                db.importLedgerDao().upsert(
                                    ImportLedgerEntity(
                                        fingerprint = doc.fingerprint,
                                        fileName = doc.displayName,
                                        status = "FAILED",
                                        errorMsg = err.message
                                    )
                                )
                            }
                        }

                        val done = processed.incrementAndGet()
                        val now = System.currentTimeMillis()
                        val prev = lastEmitMs.get()
                        if ((now - prev >= 120L && lastEmitMs.compareAndSet(prev, now)) || done == bookDocs.size) {
                            _state.update {
                                it.copy(
                                    processedFiles = done,
                                    importedCount = imported.get(),
                                    mergedCount = merged.get(),
                                    skippedCount = skipped.get(),
                                    failedCount = failed.get(),
                                    currentFileName = doc.displayName
                                )
                            }
                        }
                    }
                }
            }.awaitAll()
        }

        // Pass 2: Apply QuickNovel / NeoQN / VellumNovel backups and reconcile with newly imported EPUBs
        if (backupDocs.isNotEmpty()) {
            _state.update { it.copy(phase = ImportPhase.RECONCILING, currentFileName = "Matching QuickNovel progress…") }
            for ((doc, kind) in backupDocs) {
                coroutineContext.ensureActive()
                try {
                    val raw = context.contentResolver.openInputStream(doc.uri)?.use { String(it.readBytes(), Charsets.UTF_8) }.orEmpty()
                    when (kind) {
                        DetectedFileKind.QUICKNOVEL_BACKUP -> {
                            val parsed = QuickNovelBackupParser.parse(raw)
                            val r = MigrationReconciler.reconcileBackup(db, parsed)
                            merged.addAndGet(r.mergedLocalCount)
                            tracked.addAndGet(r.createdTrackedCount)
                        }
                        DetectedFileKind.VELLUM_BACKUP -> {
                            imported.addAndGet(LibraryBackupManager.restoreIntoDatabase(db, raw))
                        }
                        else -> Unit
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    failed.incrementAndGet()
                }
                val done = processed.incrementAndGet()
                _state.update {
                    it.copy(
                        processedFiles = done,
                        importedCount = imported.get(),
                        mergedCount = merged.get(),
                        trackedCount = tracked.get(),
                        failedCount = failed.get(),
                        currentFileName = doc.displayName
                    )
                }
            }
        }

        val summary = buildString {
            append("Imported ${imported.get()}")
            if (merged.get() > 0) append(" · Linked ${merged.get()} QN")
            if (tracked.get() > 0) append(" · ${tracked.get()} tracked")
            if (skipped.get() > 0) append(" · ${skipped.get()} skipped")
            if (failed.get() > 0) append(" · ${failed.get()} failed")
        }
        _state.value = BulkImportState(
            phase = ImportPhase.COMPLETED,
            totalFiles = total,
            processedFiles = total,
            importedCount = imported.get(),
            mergedCount = merged.get(),
            trackedCount = tracked.get(),
            skippedCount = skipped.get(),
            failedCount = failed.get(),
            summaryMessage = summary
        )
    }
}
