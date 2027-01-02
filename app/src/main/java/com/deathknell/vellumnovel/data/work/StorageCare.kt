package com.deathknell.vellumnovel.data.work

import android.content.Context
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.room.withTransaction
import coil.annotation.ExperimentalCoilApi
import coil.imageLoader
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.repository.LibraryRepository
import com.deathknell.vellumnovel.data.sources.SourceNames
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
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
    /** Saved chapters of online novels in the library, which can load again. Part of [library]. */
    val onlineText: Long = 0L,
    val onlineNovels: Int = 0,
    /** Empty room inside the library file that shrinking would give back. */
    val shrinkable: Long = 0L,
    val freeOnPhone: Long = 0L,
    /** Comics, shows and films kept on the phone. */
    val media: Long = 0L
) {
    val total: Long get() = library + covers + pictureCopies + temporary + media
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

internal fun canLoadAgain(sourceId: String, ownSources: Set<String>): Boolean = when {
    SourceNames.isRetired(sourceId) -> false
    sourceId.startsWith("ext_") -> sourceId in ownSources
    else -> LibraryRepository.isWebSerialSource(sourceId)
}

class StorageCare(
    private val context: Context,
    private val db: VellumDatabase,
    private val scope: CoroutineScope,
    /** True while files are coming in, when the import's own temporary files are in use. */
    private val importRunning: () -> Boolean,
    /** Novels a clean up has hidden and can still bring back. Their text is not left over yet. */
    private val keepForUndo: () -> Set<String> = { emptySet() },
    private val pluginIds: () -> Set<String> = { emptySet() },
    private val mediaBytes: () -> Long = { 0L }
) {
    private val _report = MutableStateFlow<StorageReport?>(null)
    val report: StateFlow<StorageReport?> = _report.asStateFlow()
    private val _job = MutableStateFlow<StorageJob?>(null)
    val job: StateFlow<StorageJob?> = _job.asStateFlow()

    fun refresh() = launchJob(StorageJob.MEASURING) { 0L }

    /** [onDone] gets the bytes that became free. */
    fun clearPicturesAndTemporary(onDone: (Long) -> Unit) = launchJob(StorageJob.CLEARING, onDone) {
        clearPictures()
        temporaryPlaces().forEach { it.deleteRecursively() }
        0L
    }

    fun clearLeftoverText(onDone: (Long) -> Unit) = launchJob(StorageJob.CLEARING, onDone) {
        val gone = db.novelDao().getAllOnce().filter { !it.inLibrary && it.id !in keepForUndo() }
        val size = textOf(gone.map { it.id }).first
        db.withTransaction {
            for (ids in gone.filter { it.sourceId == "local" }.map { it.id }.chunked(SOME)) {
                // A book from a file would be skipped as already added if its fingerprint stayed.
                run("DELETE FROM import_ledger WHERE novelId IN", ids)
                run("DELETE FROM chapters WHERE novelId IN", ids)
                run("UPDATE novels SET contentHash = NULL WHERE id IN", ids)
            }
            gone.map { it.id }.chunked(SOME).forEach { emptyText(it) }
        }
        flushLog()
        size
    }

    /** Only novels a site can give again. Books from files, and novels from sites the app no longer has, are never touched. */
    fun clearOnlineText(onDone: (Long) -> Unit) = launchJob(StorageJob.CLEARING, onDone) {
        val ids = onlineNovels()
        val size = textOf(ids).first
        db.withTransaction { ids.chunked(SOME).forEach { emptyText(it) } }
        flushLog()
        size
    }

    private suspend fun onlineNovels(): List<String> {
        val own = db.installedExtensionDao().getAllOnce().mapTo(HashSet()) { it.id } + pluginIds()
        return db.novelDao().getLibraryOnce().filter { canLoadAgain(it.sourceId, own) }.map { it.id }
    }

    private fun emptyText(ids: List<String>) {
        run("UPDATE chapters SET rawContent = '', cleanedContent = '', isDownloaded = 0, wordCount = 0 WHERE isDownloaded = 1 AND novelId IN", ids)
        run("UPDATE novels SET downloadedChapters = 0 WHERE id IN", ids)
    }

    private fun run(sql: String, ids: List<String>) =
        db.openHelper.writableDatabase.execSQL("$sql (${ids.joinToString(",") { "?" }})", ids.toTypedArray<Any>())

    /** Characters of saved text in these novels, and how many of them have any. */
    private fun textOf(ids: List<String>): Pair<Long, Int> {
        var chars = 0L
        var novels = 0
        for (some in ids.chunked(SOME)) db.openHelper.readableDatabase.query(
            "SELECT COALESCE(SUM(LENGTH(rawContent) + LENGTH(cleanedContent)), 0), COUNT(DISTINCT novelId) FROM chapters " +
                "WHERE isDownloaded = 1 AND novelId IN (${some.joinToString(",") { "?" }})",
            some.toTypedArray<Any>()
        ).use { c ->
            if (c.moveToFirst()) {
                chars += c.getLong(0)
                novels += c.getInt(1)
            }
        }
        return chars to novels
    }

    fun shrink(onDone: (Long) -> Unit) = launchJob(StorageJob.SHRINKING, onDone) {
        val now = measure()
        if (now.shrinkable > 0L) {
            db.openHelper.writableDatabase.execSQL("VACUUM")
            flushLog()
        }
        0L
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

    private fun launchJob(kind: StorageJob, onDone: ((Long) -> Unit)? = null, block: suspend () -> Long) {
        if (!_job.compareAndSet(null, kind)) return
        scope.launch(Dispatchers.IO) {
            var won = 0L
            try {
                val before = if (onDone == null) 0L else measure().total
                val removed = block()
                val after = measure()
                _report.value = after
                // Freed room inside the library file is used again by the app before the file gets smaller.
                won = maxOf(before - after.total, removed)
            } catch (e: Exception) {
                Log.w("StorageCare", "Could not measure", e)
                // Often only busy for a moment. Without an answer the page would say "Measuring" for good.
                for (wait in longArrayOf(0L, 400L, 1_500L, 3_000L, 6_000L, 12_000L)) {
                    delay(wait)
                    if (runCatching { _report.value = measure() }.isSuccess) break
                }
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
        val leftover = textOf(db.novelDao().getAllOnce().filter { !it.inLibrary }.map { it.id } - keepForUndo())
        val online = textOf(onlineNovels())
        val empty = sql.query("PRAGMA freelist_count").use { if (it.moveToFirst()) it.getLong(0) else 0L } *
            sql.query("PRAGMA page_size").use { if (it.moveToFirst()) it.getLong(0) else 0L }
        return StorageReport(
            library = library,
            covers = size(File(context.filesDir, "covers")) - coversWithoutBook().sumOf { it.length() },
            pictureCopies = size(pictures()),
            temporary = temporaryPlaces().sumOf { size(it) },
            leftoverText = leftover.first,
            leftoverNovels = leftover.second,
            onlineText = online.first,
            onlineNovels = online.second,
            shrinkable = ShrinkRule.canWin(empty, library, free),
            freeOnPhone = free,
            media = mediaBytes()
        )
    }

    private fun pictures() = File(context.cacheDir, "coil_cover_cache")

    /** Everything in the cache folder except picture copies, and except files an import is reading now. */
    private suspend fun temporaryPlaces(): List<File> = context.cacheDir.listFiles().orEmpty()
        .filter { it != pictures() && !(it.name == "import_tmp" && importRunning()) && !it.name.startsWith("WebView", ignoreCase = true) } +
        if (importRunning()) emptyList() else coversWithoutBook()

    /** A cover is saved just before its book, so a fresh one is left alone. */
    private suspend fun coversWithoutBook(): List<File> {
        val used = db.novelDao().getAllOnce().mapNotNullTo(HashSet()) { n -> n.localCoverPath?.let { File(it).name } }
        val old = System.currentTimeMillis() - 3_600_000L
        return File(context.filesDir, "covers").listFiles().orEmpty().filter { it.isFile && it.name !in used && it.lastModified() < old }
    }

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

        /** SQLite takes about a thousand values in one question. */
        const val SOME = 400
    }
}
