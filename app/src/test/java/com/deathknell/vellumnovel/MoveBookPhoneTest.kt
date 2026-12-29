package com.deathknell.vellumnovel

import androidx.test.core.app.ApplicationProvider
import com.deathknell.vellumnovel.data.edits.details
import com.deathknell.vellumnovel.data.engine.EpubExporter
import com.deathknell.vellumnovel.data.engine.EpubParser
import com.deathknell.vellumnovel.data.local.BookmarkEntity
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.HighlightNoteEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.ReadingSessionEntity
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import com.deathknell.vellumnovel.data.local.Shelves
import com.deathknell.vellumnovel.data.migration.SourceMigrationEngine
import com.deathknell.vellumnovel.data.repository.BookActions
import com.deathknell.vellumnovel.data.sources.RemoteChapterRef
import com.deathknell.vellumnovel.data.sources.RemoteNovelDetails
import com.deathknell.vellumnovel.ui.screens.novel.ChapterList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Moving, editing and saving a book, on a real database. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = VellumApplication::class)
class MoveBookPhoneTest {
    private val app: VellumApplication get() = ApplicationProvider.getApplicationContext()
    private val db get() = app.container.database
    private val edits get() = app.container.novelEdits

    /** A half-read book with something of the reader's in every table. */
    private suspend fun ownBook(id: String, source: String = "local", chapters: Int = 30) {
        db.novelDao().upsert(
            NovelEntity(
                id = id, sourceId = source, externalId = id, title = "The Lantern Keeper", author = "M. K. Halvorsen", categoryId = Shelves.ON_HOLD,
                inLibrary = true, totalChapters = 30, downloadedChapters = chapters, lastReadChapterIndex = 12, lastReadParagraphIndex = 5,
                lastReadAt = 5_000L, addedAt = 1_000L, userNotes = "Good so far."
            )
        )
        db.chapterDao().upsertAll((0 until chapters).map {
            ChapterEntity(
                id = "${id}_ch_$it", novelId = id, chapterIndex = it, title = "Chapter ${it + 1}: Door $it", cleanedContent = "Old text $it. " + "Rain ticked against the tall windows. ".repeat(12),
                isDownloaded = true, isRead = it < 12, wordCount = 3
            )
        })
        db.bookmarkDao().insertAll(listOf(BookmarkEntity(novelId = id, chapterIndex = 4, paragraphIndex = 2, label = "Mark", excerpt = "x")))
        db.highlightDao().insertAll(listOf(HighlightNoteEntity(novelId = id, chapterIndex = 7, paragraphIndex = 3, quoteText = "q", noteText = "my note")))
        db.replaceRuleDao().insertAll(listOf(ReplaceRuleEntity(novelId = id, pattern = "Bob", replacement = "Rob")))
        db.readingSessionDao().insert(ReadingSessionEntity(novelId = id, dateIso = "2026-12-01", durationSeconds = 600, wordsRead = 900))
        db.contentRatingDao().saveUserChoice(listOf(id), ContentRating.SAFE.name)
        edits.save(db, id, db.novelDao().getById(id)!!.details().copy(title = "My own title"))
    }

    /** The same book on a site that has a prologue in front and more chapters at the end. */
    private fun onSite(id: String, count: Int = 40) = RemoteNovelDetails(
        novel = NovelEntity(id = id, sourceId = "royalroad", externalId = id, title = "The Lantern Keeper", author = "M. K. Halvorsen", coverUrl = "https://example.org/c.jpg"),
        chapters = listOf(RemoteChapterRef(0, "Prologue", "https://example.org/0")) +
            (1..count).map { RemoteChapterRef(it, "$it. Door ${it - 1}", "https://example.org/$it") }
    )

    private suspend fun assertAllCameAlong(id: String, shift: Int) {
        assertEquals(listOf(4 + shift to 2), db.bookmarkDao().observeByNovel(id).first().map { it.chapterIndex to it.paragraphIndex })
        val note = db.highlightDao().observeByNovel(id).first().single()
        assertEquals(listOf(7 + shift, 3, "my note"), listOf(note.chapterIndex, note.paragraphIndex, note.noteText))
        assertEquals(listOf("Bob"), db.replaceRuleDao().getActiveForNovel(id).filter { it.novelId == id }.map { it.pattern })
        assertEquals(listOf(600L), db.readingSessionDao().getAllOnce().filter { it.novelId == id }.map { it.durationSeconds })
        assertEquals(ContentRating.SAFE.name, db.contentRatingDao().getById(id)?.userChoice)
        val book = db.novelDao().getById(id)!!
        assertEquals("My own title", book.title)
        assertEquals("Good so far.", book.userNotes)
        assertEquals(Shelves.ON_HOLD, book.categoryId)
        assertEquals(12 + shift, book.lastReadChapterIndex)
        assertTrue(book.inLibrary)
    }

    private suspend fun assertGone(id: String) {
        assertNull(db.novelDao().getById(id))
        assertTrue(db.chapterDao().getChapterRowsOnce(id).isEmpty())
        assertTrue(db.bookmarkDao().observeByNovel(id).first().isEmpty())
        assertTrue(db.highlightDao().observeByNovel(id).first().isEmpty())
        assertNull(db.contentRatingDao().getById(id))
        assertNull(edits.get(id))
    }

    @Test
    fun movingToASiteBringsEverythingAlong() = runBlocking {
        ownBook("move_a")
        SourceMigrationEngine.moveTo(db, "move_a", onSite("rr_a"), edits = edits)
        assertAllCameAlong("rr_a", shift = 1)
        val book = db.novelDao().getById("rr_a")!!
        assertEquals(5, book.lastReadParagraphIndex)
        assertEquals(listOf(41, 30), listOf(book.totalChapters, book.downloadedChapters))
        val rows = db.chapterDao().getChapterRowsOnce("rr_a")
        assertEquals((1..12).toList(), rows.filter { it.isRead }.map { it.chapterIndex })
        assertTrue(db.chapterDao().getById(rows[10].id)!!.cleanedContent.startsWith("Old text 9."))
        assertGone("move_a")

        edits.reset(db, "rr_a")
        assertEquals("The Lantern Keeper", db.novelDao().getById("rr_a")!!.title)
    }

    @Test
    fun aMoveThatFailsChangesNothing() = runBlocking {
        ownBook("move_b")
        val site = onSite("rr_b")
        // The database refuses the last step, after everything else was written.
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER stop_here BEFORE DELETE ON novels WHEN OLD.id = 'move_b' BEGIN SELECT RAISE(ABORT, 'stop'); END")
        val result = runCatching { SourceMigrationEngine.moveTo(db, "move_b", site, edits = edits) }
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER stop_here")
        assertTrue(result.isFailure)
        assertAllCameAlong("move_b", shift = 0)
        assertEquals(30, db.chapterDao().getChapterRowsOnce("move_b").size)
        assertGone("rr_b")

        val fewer = runCatching { SourceMigrationEngine.moveTo(db, "move_b", onSite("rr_b", count = 10), edits = edits) }
        assertTrue(fewer.isFailure)
        assertNotNull(db.novelDao().getById("move_b"))
    }

    @Test
    fun aBookWithoutItsFileIsJoinedWithOneInTheApp() = runBlocking {
        ownBook("tracked_c", source = "tracked", chapters = 0)
        db.novelDao().upsert(NovelEntity(id = "local_c", sourceId = "local", externalId = "c", title = "The Lantern Keeper", author = "M. K. Halvorsen", inLibrary = true, totalChapters = 30, localCoverPath = "/x/c.webp"))
        db.chapterDao().upsertAll((0 until 30).map { ChapterEntity(id = "local_c_$it", novelId = "local_c", chapterIndex = it, title = "Part $it", cleanedContent = "File text $it.", isDownloaded = true) })
        assertEquals(listOf("local_c"), SourceMigrationEngine.similarOnPhone(db, db.novelDao().getById("tracked_c")!!, "The Lantern Keeper").map { it.id })

        assertTrue(SourceMigrationEngine.joinWithBook(db, "tracked_c", "local_c", edits).isSuccess)
        assertAllCameAlong("local_c", shift = 0)
        val book = db.novelDao().getById("local_c")!!
        assertEquals("/x/c.webp", book.localCoverPath)
        assertEquals(30, book.downloadedChapters)
        assertEquals((0..12).toList(), db.chapterDao().getReadIndices("local_c").sorted())
        assertEquals("File text 3.", db.chapterDao().getById("local_c_3")!!.cleanedContent)
        assertGone("tracked_c")
    }

    @Test
    fun ownDetailsStayWhenTheSiteWritesOverThem() = runBlocking {
        ownBook("edit_d", source = "royalroad")
        val book = db.novelDao().getById("edit_d")!!
        db.novelDao().upsert(book.copy(title = "Newest site title", author = "New pen name"))
        app.container.libraryRepository.onDetailsWritten!!.invoke("edit_d")
        val now = db.novelDao().getById("edit_d")!!
        assertEquals("My own title" to "New pen name", now.title to now.author)
        edits.reset(db, "edit_d")
        assertEquals("Newest site title", db.novelDao().getById("edit_d")!!.title)
        assertNull(edits.get("edit_d"))
    }

    @Test
    fun savedAsAFileOneChapterAtATime() = runBlocking {
        ownBook("file_e")
        db.chapterDao().clearTextOf(listOf("file_e_ch_29"))
        db.novelDao().refreshChapterCounts("file_e")
        val (file, count) = EpubExporter.exportFromDatabase(app, db, "file_e")
        assertEquals(29, count)
        val back = EpubParser.parseFile(file)
        assertEquals("My own title", back.title)
        assertEquals("Chapter 1: Door 0", back.chapters.first().title)
        assertTrue(back.chapters.last().cleanedText.contains("Old text 28."))
        file.delete()
        Unit
    }

    @Test
    fun marksShelvesAndDeleting() = runBlocking {
        ownBook("acts_f")
        BookActions.markFinished(db, "acts_f", moveShelf = true)
        assertEquals(30, ChapterList.of(db.chapterDao().getChapterRowsOnce("acts_f")).readCount)
        BookActions.markNotStarted(db, "acts_f")
        val fresh = db.novelDao().getById("acts_f")!!
        assertEquals(listOf(0L, 0L), listOf(fresh.lastReadAt, fresh.lastReadChapterIndex.toLong()))
        assertEquals(1, db.bookmarkDao().observeByNovel("acts_f").first().size)
        db.categoryDao().getAllOnce().firstOrNull { it.id == Shelves.PLAN_TO_READ }?.let {
            assertEquals(Shelves.PLAN_TO_READ, BookActions.newShelf(db, "want to read"))
        }
        BookActions.deleteBook(app, db, edits, "acts_f")
        assertGone("acts_f")
    }

    @Test
    fun aVeryLongBookOpensWithoutItsText() = runBlocking {
        db.novelDao().upsert(NovelEntity(id = "long_g", sourceId = "local", externalId = "g", title = "Long", inLibrary = true))
        val text = "word ".repeat(2_000)
        (0 until 1_500).chunked(50).forEach { part ->
            db.chapterDao().upsertAll(part.map { ChapterEntity(id = "g_$it", novelId = "long_g", chapterIndex = it, title = "Chapter ${it + 1}", cleanedContent = text, isDownloaded = true, wordCount = 2_000) })
        }
        val start = System.nanoTime()
        val list = ChapterList.of(db.chapterDao().getChapterRowsOnce("long_g"))
        val ms = (System.nanoTime() - start) / 1_000_000
        println("1500 chapters listed in $ms ms")
        assertEquals(1_500, list.size)
        assertEquals(3_000_000L, list.words)
        assertFalse("took $ms ms", ms > 1_500)
    }
}
