package com.deathknell.vellumnovel.data.work

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.room.withTransaction
import coil.annotation.ExperimentalCoilApi
import coil.imageLoader
import com.deathknell.vellumnovel.data.local.VellumDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

/** Sizes in bytes. */
data class StorageReport(
    val library: Long = 0L,
    val covers: Long = 0L,
    val pictureCopies: Long = 0L,
    val temporary: Long = 0L,
    /** Text of novels that are not in the library any more. Part of [library]. */
    val leftoverText: Long = 0L,
    val leftoverNovels: Int = 0,
    /** Empty room inside the library file that shrinking would give back. */
    val shrinkable: Long = 0L,
    val freeOnPhone: Long = 0L
) {
    val total: Long get() = library + covers + pictureCopies + temporary
}

enum class StorageJob { MEASURING, CLEARING, SHRINKING }

object ShrinkRule {
    const val WORTH_IT = 20L * 1024 * 1024

    /** Android builds the smaller copy in memory, so a big library must not try. */
    const val MAX_LIBRARY = 150L * 1024 * 1024

    /** Bytes that can be won, or 0 when shrinking would not help or would not be safe. */
    fun canWin(emptyBytes: Long, libraryBytes: Long, freeOnPhone: Long): Long =
        if (emptyBytes >= WORTH_IT && libraryBytes <= MAX_LIBRARY && freeOnPhone > libraryBytes * 5 / 2) emptyBytes else 0L
}

class StorageCare(
    private val context: Context,
    private val db: VellumDatabase,
    private val scope: CoroutineScope,
    /** True while files are coming in, when the import's own temporary files are in use. */
    private val importRunning: () -> Boolean
) {
    private val _report = MutableStateFlow<StorageReport?>(null)
    val report: StateFlow<StorageReport?> = _report.asStateFlow()
    private val _job = MutableStateFlow<StorageJob?>(null)
    val job: StateFlow<StorageJob?> = _job.asStateFlow()

    fun refresh() = launchJob(StorageJob.MEASURING) {}

    /** [onDone] gets the bytes that became free. */
    fun clearPicturesAndTemporary(onDone: (Long) -> Unit) = launchJob(StorageJob.CLEARING, onDone) {
        clearPictures()
        temporaryPlaces().forEach { it.deleteRecursively() }
    }

    fun clearLeftoverText(onDone: (Long) -> Unit) = launchJob(StorageJob.CLEARING, onDone) {
        db.withTransaction {
            val sql = db.openHelper.writableDatabase
            // A book from a file would be skipped as already added if its fingerprint stayed.
            sql.execSQL("DELETE FROM import_ledger WHERE novelId IN (SELECT id FROM novels WHERE inLibrary = 0 AND sourceId = 'local')")
            sql.execSQL("DELETE FROM chapters WHERE novelId IN (SELECT id FROM novels WHERE inLibrary = 0 AND sourceId = 'local')")
            sql.execSQL("UPDATE novels SET contentHash = NULL, downloadedChapters = 0 WHERE inLibrary = 0 AND sourceId = 'local'")
            sql.execSQL("UPDATE chapters SET rawContent = '', cleanedContent = '', isDownloaded = 0, wordCount = 0 WHERE isDownloaded = 1 AND novelId IN (SELECT id FROM novels WHERE inLibrary = 0)")
            sql.execSQL("UPDATE novels SET downloadedChapters = 0 WHERE inLibrary = 0")
        }
        flushLog()
    }

    fun shrink(onDone: (Long) -> Unit) = launchJob(StorageJob.SHRINKING, onDone) {
        val now = measure()
        if (now.shrinkable > 0L) {
            db.openHelper.writableDatabase.execSQL("VACUUM")
            flushLog()
        }
    }

    /** Forgets that the reader passed a site's check. Also signs them out of sites opened in the app. */
    fun resetSiteChecks(onDone: () -> Unit) {
        scope.launch(Dispatchers.Main) {
            runCatching {
                val cookies = CookieManager.getInstance()
                suspendCancellableCoroutine { c -> cookies.removeAllCookies { c.resume(Unit) } }
                cookies.flush()
                WebStorage.getInstance().deleteAllData()
            }
            onDone()
        }
    }

    private fun launchJob(kind: StorageJob, onDone: ((Long) -> Unit)? = null, block: suspend () -> Unit) {
        if (!_job.compareAndSet(null, kind)) return
        scope.launch(Dispatchers.IO) {
            var won = 0L
            try {
                val before = if (onDone == null) 0L else measure().total
                block()
                val after = measure()
                _report.value = after
                won = (before - after.total).coerceAtLeast(0L)
            } catch (e: Exception) {
                runCatching { _report.value = measure() }
            } finally {
                _job.value = null
            }
            if (onDone != null) withContext(Dispatchers.Main) { onDone(won) }
        }
    }

    internal suspend fun measure(): StorageReport {
        val dbFile = context.getDatabasePath(DB_NAME)
        val library = listOf("", "-wal", "-shm").sumOf { File(dbFile.path + it).length() }
        val free = context.filesDir.usableSpace
        val sql = db.openHelper.readableDatabase
        val leftover = sql.query(
            "SELECT COALESCE(SUM(LENGTH(rawContent) + LENGTH(cleanedContent)), 0), COUNT(DISTINCT novelId) FROM chapters " +
                "WHERE isDownloaded = 1 AND novelId IN (SELECT id FROM novels WHERE inLibrary = 0)"
        ).use { c -> if (c.moveToFirst()) c.getLong(0) to c.getInt(1) else 0L to 0 }
        val empty = sql.query("PRAGMA freelist_count").use { if (it.moveToFirst()) it.getLong(0) else 0L } *
            sql.query("PRAGMA page_size").use { if (it.moveToFirst()) it.getLong(0) else 0L }
        return StorageReport(
            library = library,
            covers = size(File(context.filesDir, "covers")),
            pictureCopies = size(pictures()),
            temporary = temporaryPlaces().sumOf { size(it) },
            leftoverText = leftover.first,
            leftoverNovels = leftover.second,
            shrinkable = ShrinkRule.canWin(empty, library, free),
            freeOnPhone = free
        )
    }

    private fun pictures() = File(context.cacheDir, "coil_cover_cache")

    /** Everything in the cache folder except picture copies, and except files an import is reading now. */
    private fun temporaryPlaces(): List<File> = context.cacheDir.listFiles().orEmpty()
        .filter { it != pictures() && !(it.name == "import_tmp" && importRunning()) && !it.name.startsWith("WebView", ignoreCase = true) }

    @OptIn(ExperimentalCoilApi::class)
    private fun clearPictures() {
        val loader = context.imageLoader
        loader.memoryCache?.clear()
        loader.diskCache?.clear()
    }

    /** Moves what is waiting beside the library file into it, so the freed room shows at once. */
    private fun flushLog() {
        runCatching { db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() } }
    }

    private fun size(place: File): Long =
        runCatching { place.walkTopDown().filter { it.isFile }.sumOf { it.length() } }.getOrDefault(0L)

    /** Only for pictures and tests. */
    internal fun showForTest(report: StorageReport?, job: StorageJob?) {
        _report.value = report
        _job.value = job
    }

    private companion object {
        const val DB_NAME = "vellum_novel.db"
    }
}
