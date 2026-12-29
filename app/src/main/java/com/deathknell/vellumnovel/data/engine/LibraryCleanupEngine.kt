package com.deathknell.vellumnovel.data.engine

import androidx.room.withTransaction
import com.deathknell.vellumnovel.BuildConfig
import com.deathknell.vellumnovel.data.local.ChapterTitleRef
import com.deathknell.vellumnovel.data.local.ImportLedgerEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.migration.DirectStorageScanner
import com.deathknell.vellumnovel.data.repository.LibraryRepository
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/** Two entries in the library that are one book. [sure] is false when the reader should look first. */
data class SameBook(val keep: NovelEntity, val extra: NovelEntity, val why: String, val whyKeep: String, val sure: Boolean)

data class SameFile(val keep: File, val extra: File, val bytes: Long)

data class FinishedFile(val file: File, val bytes: Long, val novelId: String, val title: String, val why: String)

data class CleanupReport(
    val sameBooks: List<SameBook> = emptyList(),
    val sameFiles: List<SameFile> = emptyList(),
    val finishedFiles: List<FinishedFile> = emptyList(),
    /** Only files that lie directly in one of these may ever be deleted. */
    val folders: Set<String> = emptySet(),
    val booksLookedAt: Int = 0,
    val filesLookedAt: Int = 0,
    val sawFiles: Boolean = false
) {
    val isEmpty: Boolean get() = sameBooks.isEmpty() && sameFiles.isEmpty() && finishedFiles.isEmpty()
}

data class DeletedFiles(val count: Int = 0, val bytes: Long = 0L, val failed: Int = 0)

/** Reads chapters for the comparison. Apart from the database so the rules can be tested. */
interface ChapterLook {
    suspend fun titles(novelId: String): List<ChapterTitleRef>
    suspend fun text(novelId: String, chapterIndex: Int): String
}

object LibraryCleanupEngine {
    const val COMPLETED_SHELF = 3L

    // --- The same book twice in the library ---

    suspend fun findSameBooks(
        novels: List<NovelEntity>,
        look: ChapterLook,
        onProgress: (Float) -> Unit = {}
    ): List<SameBook> {
        val found = ArrayList<SameBook>()
        val gone = HashSet<String>()

        novels.filter { !it.contentHash.isNullOrBlank() }.groupBy { it.contentHash }.values.filter { it.size > 1 }.forEach { copies ->
            val ranked = copies.sortedWith(bestFirst)
            ranked.drop(1).forEach { extra ->
                gone += extra.id
                found += SameBook(ranked.first(), extra, "The same file was added twice.", whyKeep(ranked.first(), extra), sure = true)
            }
        }

        val clusters = novels.filter { it.id !in gone }.groupBy { BookIdentity.titleKey(it.title) }
            .filter { (key, list) -> key.length >= 3 && list.size > 1 }.values.toList()
        clusters.forEachIndexed { i, cluster ->
            onProgress(i.toFloat() / clusters.size)
            val left = cluster.sortedWith(bestFirst).toMutableList()
            while (left.size > 1) {
                coroutineContext.ensureActive()
                val keep = left.removeAt(0)
                val others = left.iterator()
                while (others.hasNext()) {
                    val extra = others.next()
                    val same = compare(keep, extra, look) ?: continue
                    found += same
                    others.remove()
                }
            }
        }
        return found.sortedWith(compareByDescending<SameBook> { it.sure }.thenBy { it.keep.title.lowercase() })
    }

    private val bestFirst = compareByDescending<NovelEntity> { it.downloadedChapters }
        .thenByDescending { it.sourceId != "tracked" }
        .thenByDescending { it.totalChapters }
        .thenByDescending { it.lastReadAt }
        .thenBy { it.addedAt }

    /** Both have the same title already. Null means: treat them as two books. */
    private suspend fun compare(keep: NovelEntity, extra: NovelEntity, look: ChapterLook): SameBook? {
        val sameAuthor = BookIdentity.sameAuthor(keep.author, extra.author)
        if (sameAuthor == false) return null
        fun same(why: String, sure: Boolean) = SameBook(keep, extra, why, whyKeep(keep, extra), sure)

        if (extra.downloadedChapters == 0) {
            if (keep.downloadedChapters == 0 && LibraryRepository.isOnlineSource(keep.sourceId)) return null
            if (LibraryRepository.isOnlineSource(extra.sourceId)) {
                if (sameAuthor != true) return null
                return same("Same title and author. The other one comes from a site and can still get new chapters.", sure = false)
            }
            return if (sameAuthor == true) same("Same title and author. The other one has no text.", sure = true)
            else same("Same title. The other one has no text, and its author is not known.", sure = false)
        }

        val keepTitles = look.titles(keep.id)
        val extraTitles = look.titles(extra.id)
        if (keepTitles.isEmpty() || extraTitles.isEmpty()) return null
        val missing = BookIdentity.missingIn(keepTitles, extraTitles)
        if (missing > extraTitles.size / 10) return null

        val map = BookIdentity.chapterMap(extraTitles, keepTitles)
        // Volumes of one series often share a title, an author, "Chapter 1, 2, 3" and the first and last
        // page. So the text inside decides, looked at in five places away from both ends.
        val picks = listOf(1, 3, 5, 7, 9).map { it * extraTitles.size / 10 }.distinct().map { extraTitles[it].chapterIndex }
        val answers = picks.mapNotNull { index ->
            BookIdentity.sameText(look.text(extra.id, index), look.text(keep.id, map[index] ?: index))
        }
        val different = answers.count { !it }
        if (answers.isEmpty() || different > answers.size / 5) return null
        return when {
            missing > 0 -> same("Same title and text, but the other one has $missing ${if (missing == 1) "chapter" else "chapters"} this one lacks.", sure = false)
            LibraryRepository.isOnlineSource(extra.sourceId) && !LibraryRepository.isOnlineSource(keep.sourceId) ->
                same("Same title and text. The other one comes from a site and can still get new chapters.", sure = false)
            else -> same("Same title and the same text.", sure = different == 0)
        }
    }

    private fun whyKeep(keep: NovelEntity, extra: NovelEntity): String = when {
        keep.downloadedChapters > extra.downloadedChapters && extra.downloadedChapters == 0 -> "It has the text."
        keep.downloadedChapters > extra.downloadedChapters -> "It has more chapters."
        keep.lastReadAt > extra.lastReadAt -> "You read this one last."
        else -> "It was added first."
    }

    /**
     * Joins [extraId] into [keepId]. The further place, all bookmarks, highlights, notes, read chapters,
     * reading time and the reader's NSFW choice end up on the one that stays.
     */
    suspend fun mergeBooks(db: VellumDatabase, keepId: String, extraId: String): Boolean {
        if (keepId == extraId) return false
        var coverToDrop: String? = null
        val done = db.withTransaction {
            val keep = db.novelDao().getById(keepId) ?: return@withTransaction false
            val extra = db.novelDao().getById(extraId) ?: return@withTransaction false
            val keepTitles = db.chapterDao().getChapterTitlesOnce(keepId)
            val map = BookIdentity.chapterMap(db.chapterDao().getChapterTitlesOnce(extraId), keepTitles)
            fun place(index: Int) = map[index] ?: if (keepTitles.isEmpty()) index else index.coerceAtMost(keepTitles.last().chapterIndex)

            val extraPlace = place(extra.lastReadChapterIndex)
            val extraIsFurther = extra.lastReadAt > 0L &&
                (keep.lastReadAt == 0L || extraPlace > keep.lastReadChapterIndex ||
                    (extraPlace == keep.lastReadChapterIndex && extra.lastReadParagraphIndex > keep.lastReadParagraphIndex))
            val keepHasCover = keep.localCoverPath?.let { File(it).isFile } == true
            val extraHasCover = extra.localCoverPath?.let { File(it).isFile } == true
            if (extraHasCover && keepHasCover && extra.localCoverPath != keep.localCoverPath) coverToDrop = extra.localCoverPath

            db.novelDao().upsert(
                keep.copy(
                    author = if (keep.author.isBlank() || keep.author in BackupMerge.UNKNOWN_AUTHORS) extra.author else keep.author,
                    synopsis = if (keep.synopsis.length >= extra.synopsis.length) keep.synopsis else extra.synopsis,
                    coverUrl = keep.coverUrl?.takeIf { it.isNotBlank() } ?: extra.coverUrl,
                    localCoverPath = if (!keepHasCover && extraHasCover) extra.localCoverPath else keep.localCoverPath,
                    tagsCsv = (keep.tags + extra.tags.filterNot { it.equals("Tracked", true) || it.startsWith("Provider:") }).distinct().joinToString(","),
                    // The shelf the reader used last says most about where the book belongs.
                    categoryId = if (extra.lastReadAt > keep.lastReadAt || (keep.categoryId == 1L && keep.lastReadAt == 0L)) extra.categoryId else keep.categoryId,
                    lastReadChapterIndex = if (extraIsFurther) extraPlace else keep.lastReadChapterIndex,
                    lastReadParagraphIndex = if (extraIsFurther) extra.lastReadParagraphIndex else keep.lastReadParagraphIndex,
                    lastReadAt = maxOf(keep.lastReadAt, extra.lastReadAt),
                    addedAt = minOf(keep.addedAt, extra.addedAt),
                    rating = maxOf(keep.rating, extra.rating),
                    userNotes = BackupMerge.joinNotes(keep.userNotes, extra.userNotes),
                    inLibrary = true
                )
            )

            db.chapterDao().getChapterRowsOnce(extraId).filter { it.isRead }.map { place(it.chapterIndex) }.distinct()
                .chunked(400).forEach { db.chapterDao().markReadIndices(keepId, it) }

            val marks = db.bookmarkDao().getAllOnce()
            val taken = marks.filter { it.novelId == keepId }.mapTo(HashSet()) { BackupMerge.keyOf(it) }
            for (m in marks) if (m.novelId == extraId) {
                val moved = m.copy(novelId = keepId, chapterIndex = place(m.chapterIndex))
                if (taken.add(BackupMerge.keyOf(moved))) db.bookmarkDao().insert(moved) else db.bookmarkDao().delete(m)
            }
            val highlights = db.highlightDao().getAllOnce()
            val here = highlights.filter { it.novelId == keepId }.associateByTo(HashMap()) { BackupMerge.keyOf(it) }
            for (h in highlights) if (h.novelId == extraId) {
                val moved = h.copy(novelId = keepId, chapterIndex = place(h.chapterIndex))
                val mine = here[BackupMerge.keyOf(moved)]
                if (mine == null) {
                    here[BackupMerge.keyOf(moved)] = moved
                    db.highlightDao().insert(moved)
                } else {
                    db.highlightDao().update(mine.copy(noteText = BackupMerge.joinNotes(mine.noteText, h.noteText)))
                    db.highlightDao().delete(h)
                }
            }
            db.replaceRuleDao().migrateNovelId(extraId, keepId)

            db.contentRatingDao().getById(extraId)?.let { theirs ->
                val mine = db.contentRatingDao().getById(keepId)
                db.contentRatingDao().upsertAll(listOf(BackupMerge.mergeRating(mine, theirs, keepId)))
                db.contentRatingDao().deleteById(extraId)
            }
            val sql = db.openHelper.writableDatabase
            sql.execSQL("UPDATE reading_sessions SET novelId = ? WHERE novelId = ?", arrayOf<Any>(keepId, extraId))
            // The file of the copy that goes now belongs to the one that stays, or the next import would bring it back.
            sql.execSQL("UPDATE import_ledger SET novelId = ? WHERE novelId = ?", arrayOf<Any>(keepId, extraId))
            db.chapterUpdateDao().deleteByNovelId(extraId)
            db.chapterDao().deleteByNovelId(extraId)
            db.novelDao().deleteById(extraId)
            true
        }
        if (done) coverToDrop?.let { File(it).delete() }
        return done
    }

    // --- Files on the phone ---

    suspend fun findSameFiles(files: List<File>, hash: suspend (File) -> String): List<SameFile> {
        val result = ArrayList<SameFile>()
        val distinct = files.distinctBy { DirectStorageScanner.safeCanonical(it) }
        for ((size, sameSize) in distinct.filter { it.length() > 0L }.groupBy { it.length() }) {
            if (sameSize.size < 2) continue
            for ((sum, copies) in sameSize.groupBy { hash(it) }) {
                if (sum.isBlank() || copies.size < 2) continue
                val sorted = copies.sortedWith(
                    compareByDescending<File> { it.parentFile?.name.equals("Epub", ignoreCase = true) }
                        .thenBy { it.name.length }
                        .thenBy { it.absolutePath }
                )
                sorted.drop(1).forEach { result += SameFile(sorted.first(), it, size) }
            }
        }
        return result.sortedByDescending { it.bytes }
    }

    /** Why the file of [novel] is not needed any more, or null when it has to stay. */
    fun whyFinished(novel: NovelEntity): String? = when {
        // The file may be the only place the text is.
        novel.downloadedChapters <= 0 || novel.downloadedChapters < novel.totalChapters -> null
        !novel.inLibrary -> null
        novel.lastReadAt > 0L && novel.readChapterCount >= novel.totalChapters -> "You read it to the last chapter."
        novel.categoryId == COMPLETED_SHELF && novel.lastReadAt > 0L -> "It is on your Completed shelf."
        novel.categoryId == COMPLETED_SHELF -> "It is on your Completed shelf, but you never opened it in this app."
        else -> null
    }

    /** A file belongs to a book only when it was imported as that book or is the very same file. Titles are not enough. */
    suspend fun findFinishedFiles(
        files: List<File>,
        novels: List<NovelEntity>,
        imports: List<ImportLedgerEntity>,
        hash: suspend (File) -> String
    ): List<FinishedFile> {
        val finished = novels.mapNotNull { n -> whyFinished(n)?.let { n.id to (n to it) } }.toMap()
        if (finished.isEmpty()) return emptyList()
        val added = imports.filter { it.status == "COMPLETED" }
        val byPlace = added.associate { it.fingerprint to it.novelId }
        val byHash = added.filter { it.contentSha256.isNotBlank() }.associate { it.contentSha256 to it.novelId } +
            novels.filter { !it.contentHash.isNullOrBlank() }.associate { it.contentHash!! to it.id }
        return files.distinctBy { DirectStorageScanner.safeCanonical(it) }.mapNotNull { file ->
            coroutineContext.ensureActive()
            val size = file.length()
            if (size <= 0L) return@mapNotNull null
            val id = byPlace["file://${DirectStorageScanner.safeCanonical(file)}|$size|${file.lastModified()}"] ?: byHash[hash(file)]
            finished[id]?.let { (novel, why) -> FinishedFile(file, size, novel.id, novel.title, why) }
        }.sortedByDescending { it.bytes }
    }

    /**
     * Deletes files the reader ticked. Everything is looked at again right before: the file must still be
     * the one that was shown and lie in a scanned folder, and a copy goes only while the other one is there.
     */
    fun deleteFiles(copies: List<SameFile>, finished: List<FinishedFile>, folders: Set<String>, testApp: Boolean = BuildConfig.TEST_APP): DeletedFiles {
        if (testApp) return DeletedFiles()
        var count = 0
        var bytes = 0L
        var failed = 0
        fun delete(file: File, size: Long, extraCheck: Boolean) {
            val parent = file.parentFile?.let { DirectStorageScanner.safeCanonical(it) }
            val inside = parent != null && parent in folders && DirectStorageScanner.safeCanonical(file).startsWith("$parent${File.separator}")
            if (inside && extraCheck && file.isFile && file.length() == size && file.delete()) {
                count++
                bytes += size
            } else failed++
        }
        copies.forEach { delete(it.extra, it.bytes, it.keep.isFile && it.keep.length() == it.bytes && it.keep != it.extra) }
        finished.forEach { delete(it.file, it.bytes, true) }
        return DeletedFiles(count, bytes, failed)
    }

    suspend fun sha256Of(file: File): String = try {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                coroutineContext.ensureActive()
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    } catch (e: java.io.IOException) {
        ""
    }
}
