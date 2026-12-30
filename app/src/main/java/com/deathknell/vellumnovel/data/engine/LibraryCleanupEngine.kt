package com.deathknell.vellumnovel.data.engine

import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import com.deathknell.vellumnovel.BuildConfig
import com.deathknell.vellumnovel.data.local.ChapterTitleRef
import com.deathknell.vellumnovel.data.local.ContentRatingEntity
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

/** A book from a file with little or nothing to read in it. [sure] is false when some of its text is there. */
data class BrokenBook(val novel: NovelEntity, val why: String, val sure: Boolean)

/** A book whose chapters are in the wrong order. [ids] are its chapters in the right one. */
data class JumbledBook(val novel: NovelEntity, val why: String, val ids: List<String>)

/** How much text the chapters of one book hold. */
data class BookText(val chapters: Int, val withText: Int, val chars: Long)

data class CleanupReport(
    val sameBooks: List<SameBook> = emptyList(),
    val brokenBooks: List<BrokenBook> = emptyList(),
    val jumbledBooks: List<JumbledBook> = emptyList(),
    val sameFiles: List<SameFile> = emptyList(),
    val finishedFiles: List<FinishedFile> = emptyList(),
    /** Only files that lie directly in one of these may ever be deleted. */
    val folders: Set<String> = emptySet(),
    val booksLookedAt: Int = 0,
    val filesLookedAt: Int = 0,
    val sawFiles: Boolean = false
) {
    val isEmpty: Boolean get() = sameBooks.isEmpty() && brokenBooks.isEmpty() && jumbledBooks.isEmpty() && sameFiles.isEmpty() && finishedFiles.isEmpty()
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
     * reading time and the reader's NSFW choice end up on the one that stays. The copy is hidden with its
     * text until [forget], so [undoJoin] can bring it back. Null when one of the two is gone.
     */
    suspend fun joinBooks(db: VellumDatabase, keepId: String, extraId: String): JoinUndo? {
        if (keepId == extraId) return null
        return db.withTransaction {
            val keep = db.novelDao().getById(keepId) ?: return@withTransaction null
            val extra = db.novelDao().getById(extraId) ?: return@withTransaction null
            val lines = ArrayList<BackupLine>()
            val keepTitles = db.chapterDao().getChapterTitlesOnce(keepId)
            val map = BookIdentity.chapterMap(db.chapterDao().getChapterTitlesOnce(extraId), keepTitles)
            fun place(index: Int) = map[index] ?: if (keepTitles.isEmpty()) index else index.coerceAtMost(keepTitles.last().chapterIndex)

            val extraPlace = place(extra.lastReadChapterIndex)
            val extraIsFurther = extra.lastReadAt > 0L &&
                (keep.lastReadAt == 0L || extraPlace > keep.lastReadChapterIndex ||
                    (extraPlace == keep.lastReadChapterIndex && extra.lastReadParagraphIndex > keep.lastReadParagraphIndex))
            val keepHasCover = keep.localCoverPath?.let { File(it).isFile } == true
            val extraHasCover = extra.localCoverPath?.let { File(it).isFile } == true

            val joined = keep.copy(
                author = if (keep.author.isBlank() || keep.author in BackupMerge.UNKNOWN_AUTHORS) extra.author else keep.author,
                synopsis = if (keep.synopsis.length >= extra.synopsis.length) keep.synopsis else extra.synopsis,
                coverUrl = keep.coverUrl?.takeIf { it.isNotBlank() } ?: extra.coverUrl,
                localCoverPath = if (!keepHasCover && extraHasCover) extra.localCoverPath else keep.localCoverPath,
                tagsCsv = (keep.tags + extra.tags.filterNot { it.equals("Tracked", true) || it.startsWith("Provider:") }).distinct().joinToString(","),
                // The shelf the reader used last says most about where the book belongs.
                categoryId = if (extra.lastReadAt > keep.lastReadAt) extra.categoryId else keep.categoryId,
                lastReadChapterIndex = if (extraIsFurther) extraPlace else keep.lastReadChapterIndex,
                lastReadParagraphIndex = if (extraIsFurther) extra.lastReadParagraphIndex else keep.lastReadParagraphIndex,
                lastReadAt = maxOf(keep.lastReadAt, extra.lastReadAt),
                addedAt = minOf(keep.addedAt, extra.addedAt),
                rating = maxOf(keep.rating, extra.rating),
                userNotes = BackupMerge.joinNotes(keep.userNotes, extra.userNotes),
                inLibrary = true
            )
            db.novelDao().upsert(joined)

            val readHere = db.chapterDao().getReadIndices(keepId).toHashSet()
            val newlyRead = db.chapterDao().getReadIndices(extraId).map { place(it) }.distinct().filter { it !in readHere }
            newlyRead.chunked(400).forEach { db.chapterDao().markReadIndices(keepId, it) }

            val marks = db.bookmarkDao().getAllOnce()
            val taken = marks.filter { it.novelId == keepId }.mapTo(HashSet()) { BackupMerge.keyOf(it) }
            for (m in marks) if (m.novelId == extraId) {
                lines += BackupLine(bookmark = m)
                val moved = m.copy(novelId = keepId, chapterIndex = place(m.chapterIndex))
                if (taken.add(BackupMerge.keyOf(moved))) db.bookmarkDao().insert(moved) else db.bookmarkDao().delete(m)
            }
            val highlights = db.highlightDao().getAllOnce()
            val here = highlights.filter { it.novelId == keepId }.associateByTo(HashMap()) { BackupMerge.keyOf(it) }
            for (h in highlights) if (h.novelId == extraId) {
                lines += BackupLine(highlight = h)
                val moved = h.copy(novelId = keepId, chapterIndex = place(h.chapterIndex))
                val mine = here[BackupMerge.keyOf(moved)]
                if (mine == null) {
                    here[BackupMerge.keyOf(moved)] = moved
                    db.highlightDao().insert(moved)
                } else {
                    val note = BackupMerge.joinNotes(mine.noteText, h.noteText)
                    if (note != mine.noteText) {
                        if (mine.novelId == keepId && lines.none { it.highlight?.id == mine.id }) lines += BackupLine(highlight = mine)
                        db.highlightDao().update(mine.copy(noteText = note))
                        here[BackupMerge.keyOf(moved)] = mine.copy(noteText = note)
                    }
                    db.highlightDao().delete(h)
                }
            }
            db.replaceRuleDao().getAllOnce().filter { it.novelId == extraId }.forEach { lines += BackupLine(rule = it) }
            db.replaceRuleDao().migrateNovelId(extraId, keepId)

            db.contentRatingDao().getById(extraId)?.let { theirs ->
                val mine = db.contentRatingDao().getById(keepId)
                lines += BackupLine(rating = theirs)
                if (mine != null) lines += BackupLine(rating = mine)
                saveRating(db, BackupMerge.mergeRating(mine, theirs, keepId))
                db.contentRatingDao().deleteById(extraId)
            }
            (db.nsfwKindDao().getMarksOf(extraId) + db.nsfwKindDao().getMarksOf(keepId)).forEach { lines += BackupLine(nsfwKindMark = it) }
            db.nsfwKindDao().moveMarks(extraId, keepId)
            val sql = db.openHelper.writableDatabase
            val sessions = db.readingSessionDao().getAllOnce().filter { it.novelId == extraId }.map { it.id }
            sql.execSQL("UPDATE reading_sessions SET novelId = ? WHERE novelId = ?", arrayOf<Any>(keepId, extraId))
            // The file of the copy that goes now belongs to the one that stays, or the next import would bring it back.
            val files = db.importLedgerDao().getAllOnce().filter { it.novelId == extraId }.map { it.fingerprint }
            sql.execSQL("UPDATE import_ledger SET novelId = ? WHERE novelId = ?", arrayOf<Any>(keepId, extraId))
            db.chapterUpdateDao().getAllOnce().filter { it.novelId == extraId }.forEach { lines += BackupLine(newChapter = it) }
            db.chapterUpdateDao().deleteByNovelId(extraId)
            // Out of the library, out of the history, and without a note that would put it into a backup.
            db.novelDao().upsert(extra.copy(inLibrary = false, lastReadAt = 0L, lastReadChapterIndex = 0, lastReadParagraphIndex = 0, userNotes = ""))
            JoinUndo(keep, extra, joined, newlyRead, lines, sessions, files)
        }
    }

    /** Takes [undo] back. What the reader did with the book since then stays. */
    suspend fun undoJoin(db: VellumDatabase, undo: JoinUndo): Boolean = db.withTransaction {
        val now = db.novelDao().getById(undo.keep.id) ?: return@withTransaction false
        db.novelDao().getById(undo.extra.id) ?: return@withTransaction false
        val before = undo.keep
        val joined = undo.joined
        val readOn = now.lastReadAt > joined.lastReadAt
        db.novelDao().upsert(
            now.copy(
                author = if (now.author == joined.author) before.author else now.author,
                synopsis = if (now.synopsis == joined.synopsis) before.synopsis else now.synopsis,
                coverUrl = if (now.coverUrl == joined.coverUrl) before.coverUrl else now.coverUrl,
                localCoverPath = if (now.localCoverPath == joined.localCoverPath) before.localCoverPath else now.localCoverPath,
                tagsCsv = if (now.tagsCsv == joined.tagsCsv) before.tagsCsv else now.tagsCsv,
                categoryId = if (now.categoryId == joined.categoryId) before.categoryId else now.categoryId,
                lastReadChapterIndex = if (readOn) now.lastReadChapterIndex else before.lastReadChapterIndex,
                lastReadParagraphIndex = if (readOn) now.lastReadParagraphIndex else before.lastReadParagraphIndex,
                lastReadAt = if (readOn) now.lastReadAt else before.lastReadAt,
                addedAt = before.addedAt,
                rating = if (now.rating == joined.rating) before.rating else now.rating,
                userNotes = if (now.userNotes == joined.userNotes) before.userNotes else now.userNotes
            )
        )
        db.novelDao().upsert(undo.extra)
        val sql = db.openHelper.writableDatabase
        if (!readOn) undo.newlyRead.forEach {
            sql.execSQL("UPDATE chapters SET isRead = 0 WHERE novelId = ? AND chapterIndex = ?", arrayOf<Any>(undo.keep.id, it))
        }
        undo.lines.firstNotNullOfOrNull { l -> l.rating?.takeIf { it.novelId == undo.extra.id } }?.let { theirs ->
            saveRating(db, theirs)
            val mine = undo.lines.firstNotNullOfOrNull { l -> l.rating?.takeIf { it.novelId == undo.keep.id } }
            // An answer given since the clean up stays.
            if (db.contentRatingDao().getById(undo.keep.id)?.userChoice == (mine?.userChoice ?: theirs.userChoice)) {
                if (mine == null) db.contentRatingDao().deleteById(undo.keep.id) else saveRating(db, mine)
            }
        }
        undoKinds(db, undo)
        for (line in undo.lines) {
            line.bookmark?.let { db.bookmarkDao().insert(it) }
            line.highlight?.let { db.highlightDao().insert(it) }
            line.rule?.let { db.replaceRuleDao().insert(it) }
            line.newChapter?.let { db.chapterUpdateDao().insertAll(listOf(it)) }
        }
        undo.sessionIds.forEach { sql.execSQL("UPDATE reading_sessions SET novelId = ? WHERE id = ?", arrayOf<Any>(undo.extra.id, it)) }
        undo.fingerprints.forEach { sql.execSQL("UPDATE import_ledger SET novelId = ? WHERE fingerprint = ?", arrayOf<Any>(undo.extra.id, it)) }
        true
    }

    /** Both books get their categories back. An answer given since the clean up stays. */
    private suspend fun undoKinds(db: VellumDatabase, undo: JoinUndo) {
        val dao = db.nsfwKindDao()
        val left = dao.getKinds().mapTo(HashSet()) { it.id }
        val (theirs, mine) = undo.lines.mapNotNull { it.nsfwKindMark }.filter { it.kindId in left }.partition { it.novelId == undo.extra.id }
        dao.saveMarks(theirs)
        val before = mine.associateBy { it.kindId }
        val now = dao.getMarksOf(undo.keep.id)
        val untouched = theirs.filter { t -> now.any { it.kindId == t.kindId && it.state == t.state } && before[t.kindId]?.state != t.state }
        val back = now.filter { n -> untouched.none { it.kindId == n.kindId } } + untouched.mapNotNull { before[it.kindId] }
        dao.deleteMarksOf(undo.keep.id)
        dao.saveMarks(back)
    }

    /** The undo is over: the hidden copies go for good. One that came back into the library stays. */
    suspend fun forget(db: VellumDatabase, undo: CleanupUndo) {
        for (join in undo.joins) {
            val hidden = db.novelDao().getById(join.extra.id) ?: continue
            if (hidden.inLibrary) continue
            db.withTransaction {
                db.chapterDao().deleteByNovelId(hidden.id)
                db.novelDao().deleteById(hidden.id)
            }
            val cover = hidden.localCoverPath?.takeIf { it.isNotBlank() } ?: continue
            if (db.novelDao().getAllOnce().none { it.localCoverPath == cover }) File(cover).delete()
        }
    }

    private suspend fun saveRating(db: VellumDatabase, r: ContentRatingEntity) {
        db.contentRatingDao().saveDetected(r.novelId, r.detected, r.confidence, r.reasons, r.rulesVersion, r.checkedAt)
        db.contentRatingDao().saveUserChoice(listOf(r.novelId), r.userChoice)
    }

    // --- Books with nothing in them ---

    /** Only books from files: an online novel without chapters may simply not have been opened yet. */
    fun whyBroken(novel: NovelEntity, text: BookText?): Pair<String, Boolean>? {
        if (novel.sourceId != "local") return null
        if (text == null || text.chapters == 0) return "It has no chapters. The file may be damaged." to true
        val empty = text.chapters - text.withText
        return when {
            text.withText == 0 -> "Its chapters are empty. The file may be locked, damaged or made of pictures." to true
            text.chars < 600 -> "There is almost no text in it." to false
            empty >= 3 && empty >= text.chapters / 10 -> "$empty of its ${text.chapters} chapters are empty. A better copy of the file would help." to false
            else -> null
        }
    }

    suspend fun findBroken(db: VellumDatabase, novels: List<NovelEntity>): List<BrokenBook> {
        val texts = HashMap<String, BookText>()
        // The word count is there without reading any text. Only books that look bad by it are read.
        db.query(
            SimpleSQLiteQuery("SELECT novelId, COUNT(*), SUM(wordCount > 0), SUM(wordCount) FROM chapters GROUP BY novelId")
        ).use { c -> while (c.moveToNext()) texts[c.getString(0)] = BookText(c.getInt(1), c.getInt(2), c.getLong(3) * 5) }
        return novels.mapNotNull { n ->
            coroutineContext.ensureActive()
            whyBroken(n, texts[n.id]) ?: return@mapNotNull null
            val sql = SimpleSQLiteQuery(
                "SELECT COUNT(*), SUM(size > 1), SUM(size) FROM (SELECT MAX(LENGTH(TRIM(cleanedContent)), LENGTH(TRIM(rawContent))) AS size FROM chapters WHERE novelId = ?)",
                arrayOf<Any>(n.id)
            )
            val real = db.query(sql).use { c -> if (c.moveToFirst()) BookText(c.getInt(0), c.getInt(1), c.getLong(2)) else null }
            whyBroken(n, real)?.let { (why, sure) -> BrokenBook(n, why, sure && n.lastReadAt == 0L && n.userNotes.isBlank()) }
        }.sortedByDescending { it.sure }
    }

    suspend fun takeOut(db: VellumDatabase, novelId: String): NovelEntity? {
        val novel = db.novelDao().getById(novelId)?.takeIf { it.inLibrary } ?: return null
        db.novelDao().removeFromLibrary(listOf(novelId))
        return novel
    }

    // --- Chapters in the wrong order ---

    /** Only books from files. The order of an online novel is the site's. */
    suspend fun findJumbled(db: VellumDatabase, novels: List<NovelEntity>): List<JumbledBook> = novels.mapNotNull { n ->
        coroutineContext.ensureActive()
        if (n.sourceId != "local") return@mapNotNull null
        val titles = db.chapterDao().getChapterTitlesOnce(n.id).map { it.title }
        if (ChapterOrder.fix(titles) == null) return@mapNotNull null
        val ids = ChapterOrder.idsInOrder(db.chapterDao().getChapterRowsOnce(n.id)) ?: return@mapNotNull null
        JumbledBook(n, ChapterOrder.describe(titles), ids)
    }

    /**
     * Puts the chapters of a book in the order of [ids]. The place, bookmarks and highlights move with
     * their chapter. Gives back the order there was before, which undoes it. Chapters not in [ids] go last.
     */
    suspend fun putInOrder(db: VellumDatabase, novelId: String, ids: List<String>): OrderUndo? = db.withTransaction {
        val rows = db.chapterDao().getChapterRowsOnce(novelId)
        val byId = rows.associateBy { it.id }
        val order = ids.mapNotNull { byId[it] }.distinct().let { it + (rows - it.toSet()) }
        val novel = db.novelDao().getById(novelId)
        if (novel == null || order.isEmpty() || order == rows) return@withTransaction null
        val newPlace = HashMap<Int, Int>()
        order.forEachIndexed { i, row -> newPlace[row.chapterIndex] = rows[i].chapterIndex }

        db.chapterDao().setPlacesAside(novelId)
        val sql = db.openHelper.writableDatabase
        for (row in order) sql.execSQL("UPDATE chapters SET chapterIndex = ? WHERE id = ?", arrayOf<Any>(newPlace.getValue(row.chapterIndex), row.id))
        if (novel.lastReadAt > 0L || novel.lastReadChapterIndex > 0) {
            db.novelDao().updateReadProgress(novelId, newPlace[novel.lastReadChapterIndex] ?: novel.lastReadChapterIndex, novel.lastReadParagraphIndex, novel.lastReadAt)
        }
        for (m in db.bookmarkDao().getAllOnce()) if (m.novelId == novelId) {
            newPlace[m.chapterIndex]?.takeIf { it != m.chapterIndex }?.let { db.bookmarkDao().insert(m.copy(chapterIndex = it)) }
        }
        for (h in db.highlightDao().getAllOnce()) if (h.novelId == novelId) {
            newPlace[h.chapterIndex]?.takeIf { it != h.chapterIndex }?.let { db.highlightDao().update(h.copy(chapterIndex = it)) }
        }
        OrderUndo(novelId, rows.map { it.id })
    }

    /** Undoes the newest step first. Returns how many things went back. */
    suspend fun undo(db: VellumDatabase, undo: CleanupUndo): Int {
        var n = 0
        undo.orders.asReversed().forEach { if (putInOrder(db, it.novelId, it.ids) != null) n++ }
        undo.takenOut.forEach { book ->
            val now = db.novelDao().getById(book.id)
            if (now != null && !now.inLibrary) {
                db.novelDao().setLibraryState(book.id, true, book.categoryId, book.addedAt)
                n++
            }
        }
        undo.joins.asReversed().forEach { if (undoJoin(db, it)) n++ }
        return n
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
     * The files that [chosen] books were added from. Only the very same file counts, never one with a similar name,
     * and a file that also belongs to a book that stays is left out.
     */
    suspend fun findFilesOf(
        files: List<File>,
        chosen: Set<String>,
        novels: List<NovelEntity>,
        imports: List<ImportLedgerEntity>,
        hash: suspend (File) -> String
    ): List<FinishedFile> {
        val there = novels.associateBy { it.id }
        val added = imports.filter { it.status == "COMPLETED" && it.novelId in there }
        val byPlace = added.groupBy({ it.fingerprint }, { it.novelId })
        val byHash = (added.filter { it.contentSha256.isNotBlank() }.map { it.contentSha256 to it.novelId } +
            novels.filter { !it.contentHash.isNullOrBlank() }.map { it.contentHash!! to it.id }).groupBy({ it.first }, { it.second })
        if (byHash.values.none { ids -> ids.any { it in chosen } } && byPlace.values.none { ids -> ids.any { it in chosen } }) return emptyList()
        return files.distinctBy { DirectStorageScanner.safeCanonical(it) }.mapNotNull { file ->
            coroutineContext.ensureActive()
            val size = file.length()
            if (size <= 0L) return@mapNotNull null
            val owners = byPlace["file://${DirectStorageScanner.safeCanonical(file)}|$size|${file.lastModified()}"] ?: byHash[hash(file)] ?: return@mapNotNull null
            if (!owners.all { it in chosen }) return@mapNotNull null
            FinishedFile(file, size, owners.first(), there.getValue(owners.first()).title, "")
        }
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
