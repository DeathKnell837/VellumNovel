package com.deathknell.vellumnovel.data.engine

import androidx.room.withTransaction
import com.deathknell.vellumnovel.data.local.BookmarkEntity
import com.deathknell.vellumnovel.data.local.CategoryEntity
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.HighlightNoteEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.NsfwKindEntity
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

enum class RestoreMode { ADD, REPLACE }

data class RestoreResult(
    val booksAdded: Int = 0,
    val booksUpdated: Int = 0,
    /** Books that came without their text and wait for their file. */
    val booksWaitingForFile: Int = 0,
    val settings: Map<String, String> = emptyMap()
)

/**
 * Puts a backup into the library.
 *
 * ADD goes book by book. A new book stays out of the library until its last chapter is in, so
 * stopping half way leaves whole books only.
 * REPLACE runs inside one transaction: until the last line is in, the old library is what is there.
 */
class LibraryRestorer(
    private val db: VellumDatabase,
    private val coversDir: File,
    private val mode: RestoreMode,
    /** From the checked file. 1.x files know fewer things, and what they don't know is left alone. */
    private val fileVersion: Int = BACKUP_VERSION,
    private val onBook: (Int) -> Unit = {}
) : BackupVisitor {

    private class OpenBook(val saved: BackupBook, val id: String, val isNew: Boolean) {
        /** Chapters on the phone: index to (id, has text, read). Filled only for books that were already here. */
        val here = HashMap<Int, Triple<String, Boolean, Boolean>>()
        val readMarks = ArrayList<Int>()
        var chapters = 0
    }

    private val shelves = HashMap<Long, Long>()
    private val books = LinkedHashMap<String, BackupBook>()
    private val newId = HashMap<String, String>()
    private val finished = HashSet<String>()
    private val coverUsers = HashMap<String, MutableList<String>>()
    private val coversWritten = ArrayList<File>()
    private val batch = ArrayList<ChapterEntity>()
    private var batchChars = 0
    private var open: OpenBook? = null
    private var settings: Map<String, String> = emptyMap()
    private var added = 0
    private var updated = 0
    private var waiting = 0

    // What is already here, so nothing is doubled. Read once, small tables only.
    private var bookmarkKeys: HashSet<List<Any>>? = null
    private var highlightsHere: HashMap<List<Any>, HighlightNoteEntity>? = null
    private var ruleKeys: HashSet<List<Any?>>? = null
    private var sessionKeys: HashSet<List<Any>>? = null
    private var feedUrls: HashSet<String>? = null
    private var repoUrls: HashSet<String>? = null
    private var sourceIds: HashSet<String>? = null
    private var readKeys: HashSet<String>? = null
    private var importKeys: HashSet<String>? = null
    private val kinds = HashMap<Long, Long>()
    private var kindsHere: MutableList<NsfwKindEntity>? = null

    suspend fun run(source: BackupSource, onProgress: (Float) -> Unit = {}): RestoreResult {
        try {
            if (mode == RestoreMode.REPLACE) {
                db.withTransaction {
                    val sql = db.openHelper.writableDatabase
                    for (table in LIBRARY_TABLES + if (fileVersion >= 2) NEWER_TABLES else emptyList()) sql.execSQL("DELETE FROM `$table`")
                    BackupReader.visit(source, this, onProgress)
                }
                sweepCovers()
            } else {
                BackupReader.visit(source, this, onProgress)
            }
        } catch (t: Throwable) {
            withContext(NonCancellable) { undoUnfinished() }
            throw t
        }
        return RestoreResult(added, updated, waiting, settings)
    }

    private suspend fun undoUnfinished() {
        if (mode == RestoreMode.REPLACE) {
            coversWritten.forEach { it.delete() }
            return
        }
        val half = open ?: return
        if (half.isNew && half.id !in finished) runCatching {
            db.withTransaction {
                db.chapterDao().deleteByNovelId(half.id)
                db.novelDao().deleteById(half.id)
            }
        }
    }

    override suspend fun settings(values: Map<String, String>) {
        settings = values
    }

    override suspend fun shelf(shelf: CategoryEntity) {
        if (mode == RestoreMode.REPLACE) {
            db.categoryDao().insert(shelf)
            shelves[shelf.id] = shelf.id
            return
        }
        val here = db.categoryDao().getAllOnce()
        shelves[shelf.id] = here.firstOrNull { it.name.trim().equals(shelf.name.trim(), ignoreCase = true) }?.id
            ?: db.categoryDao().insert(shelf.copy(id = 0L, sortOrder = (here.maxOfOrNull { it.sortOrder } ?: 0) + 1, isSystem = false))
    }

    override suspend fun book(book: BackupBook) {
        books[book.novel.id] = book
    }

    private fun shelfFor(saved: NovelEntity): Long = shelves[saved.categoryId] ?: DEFAULT_SHELF

    private suspend fun find(saved: NovelEntity): NovelEntity? {
        if (mode == RestoreMode.REPLACE) return null
        return db.novelDao().getById(saved.id)
            ?: db.novelDao().getBySourceAndExternalId(saved.sourceId, saved.externalId)
            ?: saved.contentHash?.takeIf { it.isNotBlank() }?.let { db.novelDao().getByContentHash(it) }
    }

    override suspend fun chapter(chapter: ChapterEntity) {
        var book = open
        if (book == null || book.saved.novel.id != chapter.novelId) {
            closeBook()
            val saved = books[chapter.novelId] ?: return
            book = openBook(saved)
        }
        val hasText = chapter.rawContent.isNotBlank() || chapter.cleanedContent.isNotBlank()
        if (book.isNew) {
            // A book that waits for its file gets its chapters from that file.
            if (!book.saved.hasText) return
            put(chapter)
            book.chapters++
            return
        }
        val here = book.here[chapter.chapterIndex]
        if (here == null) {
            if (book.saved.hasText) {
                put(chapter.copy(id = if (book.id == chapter.novelId) chapter.id else "${book.id}_ch_${chapter.chapterIndex}", novelId = book.id))
                book.chapters++
            }
            return
        }
        val (id, textHere, readHere) = here
        if (!textHere && hasText) {
            put(chapter.copy(id = id, novelId = book.id, isRead = chapter.isRead || readHere))
            book.chapters++
        } else if (chapter.isRead && !readHere) {
            book.readMarks += chapter.chapterIndex
        }
    }

    private suspend fun openBook(saved: BackupBook): OpenBook {
        val known = newId[saved.novel.id]?.let { db.novelDao().getById(it) }
        val mine = known ?: find(saved.novel)
        val book = OpenBook(saved, mine?.id ?: saved.novel.id, isNew = mine == null)
        newId[saved.novel.id] = book.id
        open = book
        if (mine == null) {
            db.novelDao().upsert(BackupMerge.asNew(saved, shelfFor(saved.novel)).copy(inLibrary = false))
        } else {
            for (row in db.chapterDao().getChapterRowsOnce(mine.id)) {
                book.here[row.chapterIndex] = Triple(row.id, row.isDownloaded, row.isRead)
            }
        }
        return book
    }

    private suspend fun put(chapter: ChapterEntity) {
        batch += chapter
        batchChars += chapter.rawContent.length + chapter.cleanedContent.length
        if (batch.size >= 60 || batchChars > 1_500_000) flush()
    }

    private suspend fun flush() {
        if (batch.isEmpty()) return
        db.chapterDao().upsertAll(batch.toList())
        batch.clear()
        batchChars = 0
    }

    private suspend fun closeBook() {
        val book = open ?: return
        flush()
        val savedId = book.saved.novel.id
        db.withTransaction {
            if (book.isNew) {
                db.novelDao().upsert(BackupMerge.asNew(book.saved, shelfFor(book.saved.novel)))
            } else {
                // Read again: the reader may have turned pages while chapters were going in.
                val mine = db.novelDao().getById(book.id)
                if (mine != null) db.novelDao().upsert(BackupMerge.merge(mine, book.saved, shelfFor(book.saved.novel)))
                book.readMarks.chunked(400).forEach { db.chapterDao().markReadIndices(book.id, it) }
            }
            // Only for books that have chapters: a book without any keeps the count it came with.
            if (book.chapters > 0) db.novelDao().refreshChapterCounts(book.id)
        }
        if (finished.add(book.id)) {
            if (book.isNew) {
                added++
                if (!book.saved.hasText) waiting++
            } else updated++
            onBook(finished.size)
        }
        book.saved.novel.localCoverPath?.let { coverUsers.getOrPut(it) { ArrayList() }.add(book.id) }
        newId[savedId] = book.id
        open = null
    }

    override suspend fun chaptersDone() {
        closeBook()
        for (book in books.values) {
            if (book.novel.id in newId) continue
            openBook(book)
            closeBook()
        }
        keepOldCovers()
    }

    /** 1.x files hold the path of a cover, not the cover. It still works on the phone that made the file. */
    private suspend fun keepOldCovers() {
        for ((path, ids) in coverUsers.filterKeys { it.contains('/') }) {
            val file = File(path)
            if (file.isFile && file.parentFile?.name == coversDir.name) ids.forEach { setCover(it, file) }
        }
    }

    override suspend fun cover(name: String, bytes: InputStream) {
        val users = coverUsers[name].orEmpty().filter { id ->
            val path = db.novelDao().getById(id)?.localCoverPath
            path.isNullOrBlank() || !File(path).isFile
        }
        if (users.isEmpty()) return
        coversDir.mkdirs()
        var file = File(coversDir, name)
        var n = 1
        while (file.exists()) file = File(coversDir, "r${n++}_$name")
        coversWritten += file
        file.outputStream().use { bytes.copyTo(it, 32 * 1024) }
        users.forEach { setCover(it, file) }
    }

    private suspend fun setCover(novelId: String, file: File) {
        val novel = db.novelDao().getById(novelId) ?: return
        if (novel.localCoverPath?.let { File(it).isFile } != true) db.novelDao().upsert(novel.copy(localCoverPath = file.absolutePath))
    }

    override suspend fun line(line: BackupLine) {
        line.bookmark?.let { addBookmark(it) }
        line.highlight?.let { addHighlight(it) }
        line.rule?.let { addRule(it) }
        line.rating?.let { r ->
            val id = newId[r.novelId] ?: return
            val mine = db.contentRatingDao().getById(id)
            // The two halves of a rating are written apart, so what the app worked out can never wipe an answer.
            val joined = BackupMerge.mergeRating(mine, r, id)
            db.contentRatingDao().saveDetected(id, joined.detected, joined.confidence, joined.reasons, joined.rulesVersion, joined.checkedAt)
            if (joined.userChoice != null && mine?.userChoice == null) db.contentRatingDao().saveUserChoice(listOf(id), joined.userChoice)
        }
        line.nsfwKind?.let { addKind(it) }
        line.nsfwKindMark?.let { m ->
            val mark = m.copy(kindId = kinds[m.kindId] ?: return, novelId = newId[m.novelId] ?: return)
            val mine = db.nsfwKindDao().getMarksOf(mark.novelId).firstOrNull { it.kindId == mark.kindId }
            if (mine == null || mark.isAnswer && !mine.isAnswer) db.nsfwKindDao().saveMarks(listOf(mark))
        }
        line.readTitle?.let { t ->
            val keys = readKeys ?: db.readTitleDao().getAllOnce().mapTo(HashSet()) { it.titleKey }.also { readKeys = it }
            if (keys.add(t.titleKey)) db.readTitleDao().upsertAll(listOf(t))
        }
        line.session?.let { s ->
            val keys = sessionKeys ?: db.readingSessionDao().getAllOnce()
                .mapTo(HashSet()) { listOf<Any>(it.novelId, it.timestamp, it.durationSeconds) }.also { sessionKeys = it }
            val moved = s.copy(id = 0L, novelId = newId[s.novelId] ?: s.novelId)
            if (keys.add(listOf(moved.novelId, moved.timestamp, moved.durationSeconds))) db.readingSessionDao().insert(moved)
        }
        line.imported?.let { i ->
            // A note that a file was added is only true when the book came with its text.
            val saved = books[i.novelId]
            if (i.status == "COMPLETED" && saved?.hasText == true) {
                val keys = importKeys ?: db.importLedgerDao().getAllOnce().mapTo(HashSet()) { it.fingerprint }.also { importKeys = it }
                if (keys.add(i.fingerprint)) db.importLedgerDao().upsert(i.copy(novelId = newId[i.novelId] ?: i.novelId))
            }
        }
        line.newChapter?.let { c ->
            if (newId[c.novelId] == c.novelId) db.chapterUpdateDao().insertAll(listOf(c))
        }
        line.feed?.let { f ->
            val urls = feedUrls ?: db.customFeedDao().getAllOnce().mapTo(HashSet()) { it.url }.also { feedUrls = it }
            if (urls.add(f.url)) db.customFeedDao().insert(f.copy(id = 0L))
        }
        line.repo?.let { r ->
            val urls = repoUrls ?: db.extensionRepoDao().getAllOnce().mapTo(HashSet()) { it.url }.also { repoUrls = it }
            if (urls.add(r.url)) db.extensionRepoDao().upsert(r.copy(id = 0L))
        }
        line.ownSource?.let { s ->
            val ids = sourceIds ?: db.installedExtensionDao().getAllOnce().mapTo(HashSet()) { it.id }.also { sourceIds = it }
            if (ids.add(s.id)) db.installedExtensionDao().upsert(s)
        }
    }

    /** Backups from before 2.1 have no categories. Then the ones on the phone stay, also when the library is replaced. */
    private suspend fun addKind(saved: NsfwKindEntity) {
        val here = kindsHere ?: run {
            if (mode == RestoreMode.REPLACE) db.nsfwKindDao().getKinds().forEach { db.nsfwKindDao().deleteKind(it.id) }
            db.nsfwKindDao().getKinds().toMutableList().also { kindsHere = it }
        }
        val same = here.firstOrNull { it.name.trim().equals(saved.name.trim(), ignoreCase = true) }
        kinds[saved.id] = same?.id ?: run {
            val order = if (mode == RestoreMode.REPLACE) saved.sortOrder else (here.maxOfOrNull { it.sortOrder } ?: -1) + 1
            val new = saved.copy(id = 0L, sortOrder = order)
            db.nsfwKindDao().insertKind(new).also { here += new.copy(id = it) }
        }
    }

    private suspend fun addBookmark(saved: BookmarkEntity) {
        val b = saved.copy(id = 0L, novelId = newId[saved.novelId] ?: return)
        val keys = bookmarkKeys ?: db.bookmarkDao().getAllOnce().mapTo(HashSet()) { BackupMerge.keyOf(it) as List<Any> }.also { bookmarkKeys = it }
        if (keys.add(BackupMerge.keyOf(b))) db.bookmarkDao().insert(b)
    }

    private suspend fun addHighlight(saved: HighlightNoteEntity) {
        val h = saved.copy(id = 0L, novelId = newId[saved.novelId] ?: return)
        val here = highlightsHere ?: HashMap<List<Any>, HighlightNoteEntity>().also { map ->
            db.highlightDao().getAllOnce().forEach { map[BackupMerge.keyOf(it)] = it }
            highlightsHere = map
        }
        val mine = here[BackupMerge.keyOf(h)]
        if (mine == null) {
            here[BackupMerge.keyOf(h)] = h.copy(id = db.highlightDao().insert(h))
        } else {
            val note = BackupMerge.joinNotes(mine.noteText, h.noteText)
            if (note != mine.noteText) db.highlightDao().update(mine.copy(noteText = note))
        }
    }

    private suspend fun addRule(saved: ReplaceRuleEntity) {
        val r = saved.copy(id = 0L, novelId = saved.novelId?.let { newId[it] ?: return })
        val keys = ruleKeys ?: db.replaceRuleDao().getAllOnce()
            .mapTo(HashSet()) { listOf<Any?>(it.novelId, it.pattern, it.replacement, it.isRegex) }.also { ruleKeys = it }
        if (keys.add(listOf<Any?>(r.novelId, r.pattern, r.replacement, r.isRegex))) db.replaceRuleDao().insert(r)
    }

    /** After REPLACE the covers of the old library have no book left. */
    private suspend fun sweepCovers() {
        val used = db.novelDao().getAllOnce().mapNotNullTo(HashSet()) { it.localCoverPath }
        coversDir.listFiles()?.forEach { if (it.isFile && it.absolutePath !in used) it.delete() }
    }

    companion object {
        const val DEFAULT_SHELF = 1L

        /** Everything a backup brings back. Site status and the dictionary are not the reader's data and stay. */
        val LIBRARY_TABLES = listOf(
            "chapters", "novels", "categories", "bookmarks", "highlights", "replace_rules",
            "custom_feeds", "extension_repos", "installed_extensions"
        )
        val NEWER_TABLES = listOf("reading_sessions", "import_ledger", "content_ratings", "read_titles", "chapter_updates", "nsfw_kind_marks")
    }
}
