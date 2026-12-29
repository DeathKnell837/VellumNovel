package com.deathknell.vellumnovel.data.engine

import android.content.Context
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.ImportLedgerEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.PreferencesStore
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.migration.DirectStorageScanner
import com.deathknell.vellumnovel.data.migration.FileMark
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * One-off repairs of libraries made by older versions. It never changes a book's id, its text, the
 * reader's place or anything the reader wrote, and it only reads the original files.
 */
object LibraryTidy {

    /** Call once at start, after the shelves exist. [onTagsRead] runs when books got tags they did not have. */
    suspend fun run(context: Context, db: VellumDatabase, prefs: PreferencesStore, onTagsRead: () -> Unit) = withContext(Dispatchers.IO) {
        prefs.runOnce("library_tidy_2_0") { tidyShelvesAndTitles(context, db) }
        TitleChanges.load(context)
        // Without access to the files this waits for a later start.
        if (DirectStorageScanner.hasAllFilesPermission(context)) {
            var changed = 0
            prefs.runOnce("library_tags_2_0") { changed = readMissingTags(db) { DirectStorageScanner.scanStorage().folders.flatMap { it.files } } }
            if (changed > 0 && prefs.preferencesFlow.first().content.sortAfterImport) onTagsRead()
        }
    }

    suspend fun tidyShelvesAndTitles(context: Context, db: VellumDatabase) {
        db.novelDao().movePlannedOutOfReading()
        val books = db.novelDao().getLibraryOnce().filter(::isFromFile)
        val changes = books.map { TitleChange(it.id, it.title, TitleCleaner.clean(it.title)) }.filter { it.before != it.after }
        // The old titles are written down before the first one changes.
        if (changes.isNotEmpty()) TitleChanges.save(context, changes)
        for (change in changes) db.novelDao().updateTitle(change.novelId, change.after)
        for (book in books) {
            val tags = BookTags.csv(book.tags)
            if (book.sourceId == "local" && tags != book.tagsCsv) db.novelDao().updateTags(book.id, tags)
        }
    }

    /** Returns how many books got tags. [filesOnPhone] is only asked when a file is not where it was. */
    suspend fun readMissingTags(db: VellumDatabase, filesOnPhone: () -> List<File>): Int {
        val books = db.novelDao().getLibraryOnce().filter { it.sourceId == "local" && BookTags.tidy(it.tags).isEmpty() }
        if (books.isEmpty()) return 0
        val rows = db.importLedgerDao().getAllOnce().filter { it.status == "COMPLETED" }.groupBy { it.novelId }
        val byName by lazy { filesOnPhone().groupBy { it.name.lowercase() } }
        var changed = 0
        for (book in books) {
            val file = locate(rows[book.id].orEmpty(), book.contentHash) { byName[it.lowercase()].orEmpty() } ?: continue
            val tags = try {
                BookTags.csv(EpubParser.readTags(file))
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                ""
            }
            if (tags.isNotEmpty()) {
                db.novelDao().updateTags(book.id, tags)
                // The rating was worked out without these tags, so it is worked out again. The reader's own choice stays.
                val rating = db.contentRatingDao().getById(book.id)
                if (rating != null && rating.detected != ContentRating.UNCHECKED.name) {
                    db.contentRatingDao().updateDetected(book.id, ContentRating.UNCHECKED.name, 0, "", 0, 0L)
                }
                changed++
            }
            delay(20L)
        }
        return changed
    }

    /** The original file: where it was at import, or a file with that name and the same size or content. */
    fun locate(rows: List<ImportLedgerEntity>, contentHash: String?, sameName: (String) -> List<File>): File? {
        val marks = rows.mapNotNull { row -> FileMark.parse(row.fingerprint)?.let { row to it } }
        for ((_, mark) in marks) {
            val file = mark.path?.let(::File) ?: continue
            if (isEpub(file) && file.isFile && file.length() == mark.size) return file
        }
        for (row in rows) {
            val candidates = sameName(row.fileName).filter { isEpub(it) && it.isFile }
            if (candidates.isEmpty()) continue
            val sizes = marks.filter { it.first === row }.map { it.second.size }.filter { it > 0L }
            candidates.firstOrNull { it.length() in sizes }?.let { return it }
            val hash = row.contentSha256.ifBlank { contentHash.orEmpty() }
            if (hash.isNotBlank()) candidates.firstOrNull { sha256(it) == hash }?.let { return it }
        }
        return null
    }

    private fun isFromFile(book: NovelEntity) = book.sourceId == "local" || book.sourceId == "tracked"
    private fun isEpub(file: File) = file.name.endsWith(".epub", ignoreCase = true)

    private fun sha256(file: File): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n == -1) break
                digest.update(buf, 0, n)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()
}
