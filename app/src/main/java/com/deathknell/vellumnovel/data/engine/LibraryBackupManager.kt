package com.deathknell.vellumnovel.data.engine

import androidx.sqlite.db.SimpleSQLiteQuery
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.ChapterRow
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/** Writes the library to a backup file and brings it back. The file itself is described in BackupArchive.kt. */
object LibraryBackupManager {

    /**
     * Writes everything to [out], one chapter at a time. Without [withBookText], books that came from
     * files on the phone keep their place, bookmarks and shelf but not their text.
     */
    suspend fun write(
        db: VellumDatabase,
        settings: Map<String, String>,
        appVersion: String,
        out: OutputStream,
        withBookText: Boolean,
        onBook: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): BackupEnd {
        val bookmarks = db.bookmarkDao().getAllOnce()
        val highlights = db.highlightDao().getAllOnce()
        val marked = bookmarks.mapTo(HashSet()) { it.novelId } + highlights.map { it.novelId }
        // Pages of novels the reader only looked at are not part of the library.
        val novels = db.novelDao().getAllOnce()
            .filter { it.inLibrary || it.lastReadAt > 0L || it.userNotes.isNotBlank() || it.id in marked }
        val ids = novels.mapTo(HashSet()) { it.id }

        val covers = LinkedHashMap<String, File>()
        val books = novels.map { n ->
            val file = n.localCoverPath?.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.isFile }
            val name = file?.let { coverName(it.name, covers) }
            if (file != null && name != null) covers[name] = file
            BackupBook(n.copy(localCoverPath = name), hasText = withBookText || !BackupMerge.isFromFile(n) || n.downloadedChapters == 0)
        }

        val writer = BackupWriter(out)
        writer.use {
            writer.start(
                BackupManifest(
                    createdAt = System.currentTimeMillis(),
                    appVersion = appVersion,
                    withBookText = withBookText,
                    bookmarks = bookmarks.count { it.novelId in ids },
                    highlights = highlights.count { it.novelId in ids }
                ),
                settings,
                db.categoryDao().getAllOnce(),
                books
            )
            books.forEachIndexed { index, book ->
                onBook(index, books.size)
                val rows = db.chapterDao().getChapterRowsOnce(book.novel.id).iterator()
                writer.chapters(index) {
                    if (!rows.hasNext()) null else {
                        val row = rows.next()
                        if (book.hasText) readChapter(db, row) else row.withoutText()
                    }
                }
            }
            onBook(books.size, books.size)
            for ((name, file) in covers) if (file.isFile) file.inputStream().use { writer.cover(name, it) }

            val rest = sequence {
                bookmarks.forEach { if (it.novelId in ids) yield(BackupLine(bookmark = it)) }
                highlights.forEach { if (it.novelId in ids) yield(BackupLine(highlight = it)) }
            } + buildList {
                db.replaceRuleDao().getAllOnce().forEach { add(BackupLine(rule = it)) }
                db.contentRatingDao().getAllOnce().forEach { if (it.novelId in ids) add(BackupLine(rating = it)) }
                db.nsfwKindDao().getKinds().forEach { add(BackupLine(nsfwKind = it)) }
                db.nsfwKindDao().getMarks().forEach { if (it.novelId in ids) add(BackupLine(nsfwKindMark = it)) }
                db.readTitleDao().getAllOnce().forEach { add(BackupLine(readTitle = it)) }
                db.readingSessionDao().getAllOnce().forEach { add(BackupLine(session = it)) }
                db.importLedgerDao().getAllOnce().forEach { if (it.novelId in ids) add(BackupLine(imported = it)) }
                db.chapterUpdateDao().getAllOnce().forEach { if (it.novelId in ids) add(BackupLine(newChapter = it)) }
                // The file may end up in a shared folder, so it never holds a password.
                db.customFeedDao().getAllOnce().forEach { add(BackupLine(feed = it.copy(password = ""))) }
                db.extensionRepoDao().getAllOnce().forEach { add(BackupLine(repo = it)) }
                db.installedExtensionDao().getAllOnce().forEach { add(BackupLine(ownSource = it)) }
            }
            return writer.finish(rest)
        }
    }

    suspend fun check(source: BackupSource, onProgress: (Float) -> Unit = {}): BackupSummary = BackupReader.check(source, onProgress)

    /** Call [check] first: its summary says which version the file is. */
    suspend fun restore(
        db: VellumDatabase,
        filesDir: File,
        source: BackupSource,
        summary: BackupSummary,
        mode: RestoreMode,
        onProgress: (Float) -> Unit = {}
    ): RestoreResult = LibraryRestorer(db, File(filesDir, "covers"), mode, summary.version).run(source, onProgress)

    /** For the import of a whole folder, where a 1.x backup may lie between the books. Only ever adds. */
    suspend fun restoreIntoDatabase(db: VellumDatabase, rawJson: String): Int {
        val source = object : BackupSource {
            private val bytes = rawJson.toByteArray(Charsets.UTF_8)
            override val sizeBytes: Long = bytes.size.toLong()
            override fun open(): InputStream = bytes.inputStream()
        }
        val summary = check(source)
        return restore(db, File(""), source, summary, RestoreMode.ADD).let { it.booksAdded + it.booksUpdated }
    }

    /** Room below this many free bytes is not enough to swap the library safely: old and new are both there until the end. */
    fun spaceNeededToReplace(summary: BackupSummary): Long = summary.textChars * 5 / 4 + 80_000_000L

    private fun coverName(raw: String, taken: Map<String, File>): String? {
        val clean = raw.map { if (it.isLetterOrDigit() || it == '_' || it == '-' || it == '.') it else '_' }.joinToString("").takeLast(120).trimStart('.')
        if (clean.isEmpty()) return null
        var name = clean
        var n = 1
        while (name in taken) name = "${n++}_$clean"
        return name
    }

    private fun ChapterRow.withoutText() = ChapterEntity(
        id = id, novelId = novelId, chapterIndex = chapterIndex, title = title, sourceUrl = sourceUrl,
        isRead = isRead, updatedAt = updatedAt
    )

    /**
     * Android hands over a row in a window of about 2 MB, and one very long chapter does not fit.
     * Then the text is fetched in pieces, so a single odd book cannot stop a backup.
     */
    private suspend fun readChapter(db: VellumDatabase, row: ChapterRow): ChapterEntity? = try {
        db.chapterDao().getById(row.id) ?: row.withoutText()
    } catch (ce: CancellationException) {
        throw ce
    } catch (e: Exception) {
        row.withoutText().copy(
            rawContent = readPieces(db, row.id, "rawContent"),
            cleanedContent = readPieces(db, row.id, "cleanedContent"),
            isDownloaded = row.isDownloaded,
            wordCount = row.wordCount
        )
    }

    private fun readPieces(db: VellumDatabase, chapterId: String, column: String): String {
        val piece = 200_000
        val sb = StringBuilder()
        while (true) {
            val part = db.query(SimpleSQLiteQuery("SELECT substr(`$column`, ?, ?) FROM chapters WHERE id = ?", arrayOf<Any>(sb.codePointCount(0, sb.length) + 1, piece, chapterId)))
                .use { c -> if (c.moveToFirst()) c.getString(0).orEmpty() else "" }
            sb.append(part)
            if (part.codePointCount(0, part.length) < piece) return sb.toString()
        }
    }
}
