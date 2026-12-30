package com.deathknell.vellumnovel

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.deathknell.vellumnovel.data.engine.BackupProblem
import com.deathknell.vellumnovel.data.engine.BackupProblemKind
import com.deathknell.vellumnovel.data.engine.BackupSource
import com.deathknell.vellumnovel.data.engine.LibraryBackupManager
import com.deathknell.vellumnovel.data.engine.RestoreMode
import com.deathknell.vellumnovel.data.engine.RestoreResult
import com.deathknell.vellumnovel.data.local.BookmarkEntity
import com.deathknell.vellumnovel.data.local.CategoryEntity
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.ChapterUpdateEntity
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.CustomFeedEntity
import com.deathknell.vellumnovel.data.local.ExtensionRepoEntity
import com.deathknell.vellumnovel.data.local.HighlightNoteEntity
import com.deathknell.vellumnovel.data.local.ImportLedgerEntity
import com.deathknell.vellumnovel.data.local.InstalledExtensionEntity
import com.deathknell.vellumnovel.data.local.PreferencesStore
import com.deathknell.vellumnovel.data.local.NsfwKindEntity
import com.deathknell.vellumnovel.data.local.NsfwKindMarkEntity
import com.deathknell.vellumnovel.data.local.ReadTitleEntity
import com.deathknell.vellumnovel.data.local.ReadingSessionEntity
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import com.deathknell.vellumnovel.data.local.UpdateCheckInterval
import com.deathknell.vellumnovel.data.local.VellumDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.InputStream

/** Whole backups against a real database file. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class BackupPhoneTest {
    private val app: android.app.Application = ApplicationProvider.getApplicationContext()
    private lateinit var db: VellumDatabase
    private lateinit var files: File

    @Before fun open() {
        files = File(app.filesDir, "backup_test").apply { mkdirs() }
        db = Room.databaseBuilder(app, VellumDatabase::class.java, "backup_test.db").allowMainThreadQueries().build()
    }

    @After fun close() {
        db.close()
        app.deleteDatabase("backup_test.db")
        files.deleteRecursively()
    }

    private class FileSource(private val file: File) : BackupSource {
        override val sizeBytes get() = file.length()
        override fun open(): InputStream = file.inputStream()
    }

    private val tables = listOf(
        "novels", "chapters", "categories", "bookmarks", "highlights", "replace_rules", "reading_sessions", "import_ledger",
        "content_ratings", "read_titles", "chapter_updates", "custom_feeds", "extension_repos", "installed_extensions", "nsfw_kinds", "nsfw_kind_marks"
    )

    /** Every value of every row, as text. Long texts by length and hash. Row numbers and paths may change. */
    private fun everything(skip: Map<String, Set<String>> = emptyMap()): Map<String, List<String>> = tables.associateWith { table ->
        val leave = skip[table].orEmpty() + if (table in setOf("bookmarks", "highlights", "replace_rules", "reading_sessions", "custom_feeds", "extension_repos")) setOf("id") else emptySet()
        // Without chapter text here: one row can be bigger than Android hands over at once.
        val columns = db.query("SELECT * FROM $table LIMIT 0", null).use { it.columnNames.toList() } - leave
        val asked = columns.joinToString { if (it == "rawContent" || it == "cleanedContent") "LENGTH($it) || SUBSTR($it, 1, 60) || SUBSTR($it, -60)" else it }
        db.query("SELECT $asked FROM $table", null).use { c ->
            buildList { while (c.moveToNext()) add(columns.indices.joinToString("|") { "${columns[it]}=${c.getString(it)}" }) }.sorted()
        }
    }

    /** The made-up books start with made-up numbers of chapters. A real library has the real ones. */
    private suspend fun countChapters() = db.novelDao().getAllOnce().forEach { db.novelDao().refreshChapterCounts(it.id) }

    /** 60 books, one of them with 1500 chapters, and something in every other table. */
    private suspend fun bigLibrary(): List<String> {
        val ids = DemoLibrary.seed(db, 60, chaptersEach = 40)
        val page = "He counted the \"stairs\" twice.\nThey didn’t agree. \u2014 \u00e9\u4e2d\\n\n\n".repeat(60)
        (0 until 1500).chunked(100).forEach { part ->
            db.chapterDao().upsertAll(part.map { c ->
                ChapterEntity(
                    id = "${ids[1]}_ch_$c", novelId = ids[1], chapterIndex = c, title = "Chapter ${c + 1}", rawContent = "<p>$c</p>$page",
                    cleanedContent = "$c $page", isDownloaded = true, isRead = c < 700, wordCount = 900, autoFixCount = c % 3, updatedAt = 1000L + c
                )
            })
        }
        // Bigger than one row Android can read at once.
        val letters = "A very long night. ".repeat(140_000)
        db.chapterDao().upsertAll(listOf(ChapterEntity(id = "${ids[2]}_ch_0", novelId = ids[2], chapterIndex = 0, title = "All of it", cleanedContent = letters, isDownloaded = true, wordCount = 560_000)))
        val cover = File(files, "covers/one.jpg").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(5000) { (it % 251).toByte() }) }
        val shelf = db.categoryDao().insert(CategoryEntity(name = "Rainy days", sortOrder = 9))
        val b = db.novelDao().getById(ids[1])!!
        db.novelDao().upsert(b.copy(localCoverPath = cover.path, userNotes = "Ask about the map.", rating = 4.5f, categoryId = shelf, lastReadChapterIndex = 700, lastReadParagraphIndex = 6, lastReadAt = 99_000L, title = "My own title"))
        db.novelDao().upsert(DemoLibrary.novel(900).copy(id = "rr_1", sourceId = "royalroad", externalId = "1", downloadedChapters = 0, contentHash = null))
        db.chapterDao().upsertAll((0 until 5).map { ChapterEntity(id = "rr_1_$it", novelId = "rr_1", chapterIndex = it, title = "Chapter $it", sourceUrl = "https://example.org/$it") })
        db.bookmarkDao().insertAll((0 until 30).map { BookmarkEntity(novelId = ids[it % 5], chapterIndex = it, paragraphIndex = 2, label = "Mark $it", excerpt = "said \"no\"", createdAt = 5L + it) })
        db.highlightDao().insertAll((0 until 20).map { HighlightNoteEntity(novelId = ids[1], chapterIndex = it, paragraphIndex = 1, quoteText = "quote $it", noteText = "note\n$it", createdAt = 6L) })
        db.replaceRuleDao().insertAll(listOf(ReplaceRuleEntity(pattern = "teh", replacement = "the", label = "Typo"), ReplaceRuleEntity(novelId = ids[1], pattern = "Jon", replacement = "John")))
        db.readingSessionDao().insertAll((1..40).map { ReadingSessionEntity(novelId = ids[1], dateIso = "2026-01-${10 + it % 20}", durationSeconds = 60L * it, wordsRead = 100 * it, chaptersCompleted = 1, timestamp = 7000L + it) })
        db.importLedgerDao().upsertAll(ids.map { ImportLedgerEntity(fingerprint = "file:///$it.epub|1|2", contentSha256 = "hash$it", novelId = it, fileName = "$it.epub", updatedAt = 3L) })
        db.contentRatingDao().saveUserChoice(listOf(ids[5], ids[6]), ContentRating.SAFE.name)
        db.nsfwKindDao().insertKind(NsfwKindEntity(id = 3, name = "My kind", words = "vampire", sortOrder = 1))
        db.nsfwKindDao().insertKind(NsfwKindEntity(id = 4, name = "Few", rule = "FEW", sortOrder = 0))
        db.nsfwKindDao().saveMarks(listOf(NsfwKindMarkEntity(3, ids[5], "YES"), NsfwKindMarkEntity(4, ids[5], "NO"), NsfwKindMarkEntity(3, ids[6], "APP")))
        db.readTitleDao().upsertAll((1..25).map { ReadTitleEntity("read $it", "Read $it", addedAt = 4L) })
        db.chapterUpdateDao().insertAll(listOf(ChapterUpdateEntity("rr_1_4", "rr_1", 55L)))
        db.customFeedDao().insertAll(listOf(CustomFeedEntity(name = "My shelf", url = "https://example.org/feed", username = "me", password = "secret")))
        db.extensionRepoDao().upsert(ExtensionRepoEntity(name = "Mine", url = "https://example.org/list"))
        db.installedExtensionDao().upsertAll(listOf(InstalledExtensionEntity(id = "ext_mine", name = "Mine", baseUrl = "https://example.org", specJson = "{\"a\":1}", installedAt = 1L, updatedAt = 1L)))
        countChapters()
        return ids
    }

    private suspend fun save(name: String, withText: Boolean = true, settings: Map<String, String> = emptyMap()): File {
        val file = File(files, name)
        file.outputStream().use { LibraryBackupManager.write(db, settings, "test", it, withText) }
        return file
    }

    private suspend fun restore(file: File, mode: RestoreMode, onProgress: (Float) -> Unit = {}): RestoreResult {
        val source = FileSource(file)
        return LibraryBackupManager.restore(db, files, source, LibraryBackupManager.check(source), mode, onProgress)
    }

    private fun wipe() {
        db.clearAllTables()
        File(files, "covers").deleteRecursively()
    }

    private val pathOnly = mapOf("novels" to setOf("localCoverPath", "categoryId"), "categories" to setOf("id", "sortOrder"), "custom_feeds" to setOf("password"),
        "nsfw_kinds" to setOf("id", "sortOrder"), "nsfw_kind_marks" to setOf("kindId"))

    /** A shelf may get another number, the book must stand on the shelf with the same name. */
    private suspend fun shelfOfEachBook(): Map<String, String?> {
        val names = db.categoryDao().getAllOnce().associate { it.id to it.name }
        return db.novelDao().getAllOnce().associate { it.id to names[it.categoryId] }
    }

    @Test fun aBigLibraryComesBackWhole() = runBlocking {
        val ids = bigLibrary()
        val shelvesBefore = shelfOfEachBook()
        val before = everything(pathOnly)
        assertTrue(before.values.none { it.isEmpty() })
        val cover = File(db.novelDao().getById(ids[1])!!.localCoverPath!!).readBytes()
        val file = save("big.zip")

        wipe()
        assertTrue(everything().values.all { it.isEmpty() })
        val result = restore(file, RestoreMode.ADD)
        assertEquals(61, result.booksAdded)
        assertEquals(0, result.booksWaitingForFile)
        val after = everything(pathOnly)
        for (table in tables) {
            val gone = before.getValue(table) - after.getValue(table).toSet()
            val other = after.getValue(table) - before.getValue(table).toSet()
            assertTrue("$table: ${gone.take(2)} became ${other.take(2)}", gone.isEmpty() && other.isEmpty())
            assertEquals(table, before[table], after[table])
        }
        assertEquals(shelvesBefore, shelfOfEachBook())
        assertArrayEquals(cover, File(db.novelDao().getById(ids[1])!!.localCoverPath!!).readBytes())
        assertEquals("", db.customFeedDao().getAllOnce().single().password)

        // The same file again changes nothing, and replacing gives the same library too.
        assertEquals(0, restore(file, RestoreMode.ADD).booksAdded)
        assertEquals(before, everything(pathOnly))
        db.novelDao().upsert(DemoLibrary.novel(777))
        restore(file, RestoreMode.REPLACE)
        assertEquals(before, everything(pathOnly))
    }

    @Test fun nothingNewerOnThePhoneIsLost() = runBlocking {
        val ids = DemoLibrary.seed(db, 3, chaptersEach = 10)
        db.novelDao().updateReadProgress(ids[0], 2, 0, 100L)
        db.novelDao().updateReadProgress(ids[1], 8, 0, 900L)
        db.contentRatingDao().saveUserChoice(listOf(ids[0]), "NSFW")
        db.contentRatingDao().saveUserChoice(listOf(ids[1]), "NSFW")
        db.bookmarkDao().insert(BookmarkEntity(novelId = ids[0], chapterIndex = 1, paragraphIndex = 1, label = "old", excerpt = ""))
        val file = save("a.zip")

        db.novelDao().updateReadProgress(ids[0], 6, 3, 500L)
        db.novelDao().updateReadProgress(ids[1], 1, 0, 50L)
        db.contentRatingDao().saveUserChoice(listOf(ids[0]), "SAFE")
        db.contentRatingDao().saveUserChoice(listOf(ids[1]), null)
        db.bookmarkDao().insert(BookmarkEntity(novelId = ids[0], chapterIndex = 6, paragraphIndex = 1, label = "new", excerpt = ""))
        db.novelDao().updateNotes(ids[0], "Written later")
        db.novelDao().upsert(DemoLibrary.novel(50))
        val result = restore(file, RestoreMode.ADD)

        assertEquals(0, result.booksAdded)
        val first = db.novelDao().getById(ids[0])!!
        assertEquals(listOf(6, 3), listOf(first.lastReadChapterIndex, first.lastReadParagraphIndex))
        assertEquals("Written later", first.userNotes)
        assertEquals(8, db.novelDao().getById(ids[1])!!.lastReadChapterIndex)
        assertEquals("SAFE", db.contentRatingDao().getById(ids[0])!!.userChoice)
        assertEquals("NSFW", db.contentRatingDao().getById(ids[1])!!.userChoice)
        assertEquals(listOf("new", "old"), db.bookmarkDao().getAllOnce().map { it.label }.sorted())
        assertNotNull(db.novelDao().getById(DemoLibrary.novel(50).id))
    }

    @Test fun stoppingHalfwayLeavesWholeBooksOrTheOldLibrary() = runBlocking {
        val made = DemoLibrary.seed(db, 40, chaptersEach = 60)
        // Text that doesn't pack small, or the whole file is read before the first book is in.
        val random = kotlin.random.Random(7)
        for (id in made) db.chapterDao().upsertAll(db.chapterDao().getChaptersOnce(id).map { c -> c.copy(cleanedContent = String(CharArray(3_000) { 'a' + random.nextInt(26) })) })
        countChapters()
        val whole = everything()
        val file = save("stop.zip")

        wipe()
        db.novelDao().upsert(DemoLibrary.novel(777))
        val old = everything()
        for (mode in listOf(RestoreMode.REPLACE, RestoreMode.ADD)) {
            try {
                restoreAndStop(file, mode)
                fail("It was not stopped")
            } catch (e: CancellationException) {
                // This is the stop.
            }
            if (mode == RestoreMode.REPLACE) assertEquals(old, everything())
        }
        val books = db.novelDao().getAllOnce().filter { it.id != DemoLibrary.novel(777).id }
        assertTrue("${books.size} books", books.size in 1..39)
        assertTrue(books.all { it.inLibrary })
        for (b in books) assertEquals(60, db.chapterDao().countForNovel(b.id))

        db.novelDao().deleteById(DemoLibrary.novel(777).id)
        restore(file, RestoreMode.ADD)
        assertEquals(whole, everything())
    }

    /** Stops in the middle of the chapters, by the count of chapters gone in. */
    private suspend fun restoreAndStop(file: File, mode: RestoreMode) {
        val source = FileSource(file)
        val summary = LibraryBackupManager.check(source)
        LibraryBackupManager.restore(db, files, source, summary, mode) { if (it > 0.6f) throw CancellationException("stop") }
    }

    @Test fun aSmallBackupPutsThePlaceBackWhenTheFileReturns() = runBlocking {
        val ids = DemoLibrary.seed(db, 3, chaptersEach = 5)
        db.novelDao().updateReadProgress(ids[0], 3, 2, 100L)
        db.bookmarkDao().insert(BookmarkEntity(novelId = ids[0], chapterIndex = 3, paragraphIndex = 1, label = "here", excerpt = ""))
        val file = save("small.zip", withText = false)
        wipe()
        val result = restore(file, RestoreMode.ADD)
        assertEquals(3, result.booksWaitingForFile)
        val book = db.novelDao().getById(ids[0])!!
        assertEquals("tracked", book.sourceId)
        assertNull(book.contentHash)
        assertEquals(3, book.lastReadChapterIndex)
        assertEquals("here", db.bookmarkDao().getAllOnce().single().label)
        assertTrue(db.importLedgerDao().getAllOnce().isEmpty())
    }

    @Test fun settingsComeBack() = runBlocking {
        val prefs = PreferencesStore(app)
        prefs.updateUpdates { it.copy(interval = UpdateCheckInterval.WEEKLY, wifiOnly = false, chargingOnly = true) }
        prefs.updateFontSize(23f)
        val file = save("settings.zip", settings = prefs.exportAll())
        prefs.updateUpdates { it.copy(interval = UpdateCheckInterval.OFF, wifiOnly = true, chargingOnly = false) }
        prefs.updateFontSize(12f)
        prefs.importAll(restore(file, RestoreMode.ADD).settings)
        val now = prefs.preferencesFlow.first()
        assertEquals(UpdateCheckInterval.WEEKLY, now.updates.interval)
        assertTrue(now.updates.chargingOnly && !now.updates.wifiOnly)
        assertEquals(23f, now.fontSizeSp)
    }

    @Test fun aFileFromVersion140ComesBack() = runBlocking {
        val snapshot = OldBackup140(
            novels = listOf(
                DemoLibrary.novel(0).copy(lastReadChapterIndex = 2, lastReadParagraphIndex = 4, lastReadAt = 77L, userNotes = "Good {so} far, \"really\""),
                DemoLibrary.novel(1).copy(categoryId = 12L)
            ),
            chapters = (0 until 2).flatMap { b ->
                (0 until 8).map { c ->
                    ChapterEntity(id = "${DemoLibrary.novel(b).id}_ch_$c", novelId = DemoLibrary.novel(b).id, chapterIndex = c, title = "Chapter ${c + 1}",
                        cleanedContent = "Text [$c] with \\ and \"quotes\"\n\n{brackets}", isDownloaded = true, isRead = c < 2, wordCount = 6)
                }
            },
            categories = listOf(CategoryEntity(1L, "Reading", 0, true), CategoryEntity(12L, "Rainy days", 5)),
            bookmarks = listOf(BookmarkEntity(id = 3, novelId = DemoLibrary.novel(0).id, chapterIndex = 1, paragraphIndex = 2, label = "Mark", excerpt = "x")),
            highlights = listOf(HighlightNoteEntity(id = 4, novelId = DemoLibrary.novel(0).id, chapterIndex = 1, paragraphIndex = 2, quoteText = "q", noteText = "n")),
            replaceRules = listOf(ReplaceRuleEntity(id = 1, pattern = "a", replacement = "b")),
            customFeeds = listOf(CustomFeedEntity(id = 1, name = "Feed", url = "https://example.org/f")),
            extensionRepos = listOf(ExtensionRepoEntity(id = 1, name = "List", url = "https://example.org/l")),
            installedExtensions = listOf(InstalledExtensionEntity(id = "ext_mine", name = "Mine", baseUrl = "https://example.org", specJson = "{}"))
        )
        val file = File(files, "old.json").apply { writeText(snapshot.toText()) }

        // Something newer is on the phone already and must live through it.
        db.categoryDao().insert(CategoryEntity(1L, "Reading", 0, true))
        db.novelDao().upsert(DemoLibrary.novel(5))
        db.readTitleDao().upsertAll(listOf(ReadTitleEntity("k", "Kept")))

        val summary = LibraryBackupManager.check(FileSource(file))
        assertEquals(listOf(1, 2, 16, 1, 1), listOf(summary.version, summary.books, summary.chapters, summary.bookmarks, summary.highlights))
        assertEquals(2, restore(file, RestoreMode.ADD).booksAdded)
        val book = db.novelDao().getById(DemoLibrary.novel(0).id)!!
        assertEquals(snapshot.novels[0].copy(totalChapters = 8, downloadedChapters = 8), book)
        assertEquals(snapshot.chapters.filter { it.novelId == book.id }, db.chapterDao().getChaptersOnce(book.id))
        val shelf = db.categoryDao().getAllOnce().single { it.name == "Rainy days" }
        assertEquals(shelf.id, db.novelDao().getById(DemoLibrary.novel(1).id)!!.categoryId)
        assertEquals("Mark", db.bookmarkDao().getAllOnce().single().label)
        assertEquals("n", db.highlightDao().getAllOnce().single().noteText)
        assertEquals("ext_mine", db.installedExtensionDao().getAllOnce().single().id)
        assertEquals(1, db.categoryDao().getAllOnce().count { it.name == "Reading" })
        assertNotNull(db.novelDao().getById(DemoLibrary.novel(5).id))

        // Replacing with an old file leaves alone what old files know nothing about.
        restore(file, RestoreMode.REPLACE)
        assertNull(db.novelDao().getById(DemoLibrary.novel(5).id))
        assertEquals(1, db.readTitleDao().getAllOnce().size)

        val half = File(files, "half.json").apply { writeText(file.readText().dropLast(file.length().toInt() / 3)) }
        try {
            LibraryBackupManager.check(FileSource(half))
            fail("A cut file was accepted")
        } catch (p: BackupProblem) {
            assertEquals(BackupProblemKind.CUT_SHORT, p.kind)
        }
    }
}
