package com.deathknell.vellumnovel

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.deathknell.vellumnovel.data.engine.CleanupUndo
import com.deathknell.vellumnovel.data.engine.LibraryCleanupEngine
import com.deathknell.vellumnovel.data.local.BookmarkEntity
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.HighlightNoteEntity
import com.deathknell.vellumnovel.data.local.ImportLedgerEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.ReadingSessionEntity
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.work.StorageCare
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Joining, sorting and taking out books in a real database, and taking all of it back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class CleanupPhoneTest {
    private lateinit var db: VellumDatabase

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), VellumDatabase::class.java).allowMainThreadQueries().build()
    }

    @After fun close() = db.close()

    private suspend fun book(id: String, titles: List<String>, text: (Int) -> String = { "Text of page $it." }, change: (NovelEntity) -> NovelEntity = { it }) {
        db.novelDao().upsert(
            change(NovelEntity(id = id, sourceId = "local", externalId = id, title = "The Glass Tower", author = "R. Okafor", inLibrary = true, totalChapters = titles.size, downloadedChapters = titles.size, addedAt = 1L, updatedAt = 1L))
        )
        db.chapterDao().upsertAll(titles.mapIndexed { i, t ->
            ChapterEntity(id = "${id}_$i", novelId = id, chapterIndex = i, title = t, cleanedContent = text(i), isDownloaded = text(i).isNotEmpty(), wordCount = if (text(i).isEmpty()) 0 else 200, updatedAt = 1L)
        })
    }

    private fun everything() = listOf("novels", "chapters", "bookmarks", "highlights", "replace_rules", "reading_sessions", "import_ledger", "content_ratings").associateWith { t ->
        db.query("SELECT * FROM $t", null).use { c -> buildList { while (c.moveToNext()) add((0 until c.columnCount).joinToString("|") { c.getString(it) ?: "-" }) }.sorted() }
    }

    @Test fun joiningKeepsEverythingAndCanBeTakenBack() = runBlocking {
        book("keep", listOf("Cover") + (1..10).map { "Chapter $it" }) { it.copy(lastReadChapterIndex = 2, lastReadAt = 10L, userNotes = "one") }
        book("extra", (1..10).map { "Ch. $it" }) { it.copy(lastReadChapterIndex = 6, lastReadParagraphIndex = 3, lastReadAt = 20L, userNotes = "two", rating = 4f) }
        db.chapterDao().markReadUpTo("extra", 6)
        db.bookmarkDao().insertAll(listOf(BookmarkEntity(novelId = "keep", chapterIndex = 3, paragraphIndex = 0, label = "same", excerpt = ""), BookmarkEntity(novelId = "extra", chapterIndex = 2, paragraphIndex = 0, label = "same", excerpt = ""), BookmarkEntity(novelId = "extra", chapterIndex = 5, paragraphIndex = 1, label = "own", excerpt = "")))
        db.highlightDao().insertAll(listOf(HighlightNoteEntity(novelId = "keep", chapterIndex = 1, paragraphIndex = 0, quoteText = "q", noteText = "a"), HighlightNoteEntity(novelId = "extra", chapterIndex = 0, paragraphIndex = 0, quoteText = "q", noteText = "b")))
        db.replaceRuleDao().insert(ReplaceRuleEntity(novelId = "extra", pattern = "x", replacement = "y"))
        db.readingSessionDao().insert(ReadingSessionEntity(novelId = "extra", dateIso = "2026-01-01", durationSeconds = 60, wordsRead = 9))
        db.importLedgerDao().upsert(ImportLedgerEntity(fingerprint = "f", novelId = "extra", fileName = "x.epub"))
        db.contentRatingDao().saveUserChoice(listOf("extra"), "NSFW")
        val before = everything()

        val join = LibraryCleanupEngine.joinBooks(db, "keep", "extra")!!
        val kept = db.novelDao().getById("keep")!!
        assertEquals(listOf(7, 3), listOf(kept.lastReadChapterIndex, kept.lastReadParagraphIndex)) // one further, because of the cover page
        assertEquals("one\n\ntwo", kept.userNotes)
        assertEquals(4f, kept.rating)
        assertEquals(listOf("keep"), db.novelDao().getLibraryOnce().map { it.id })
        assertEquals((1..7).toList(), db.chapterDao().getReadIndices("keep").sorted())
        assertEquals(listOf(3 to "same", 6 to "own"), db.bookmarkDao().getAllOnce().map { it.chapterIndex to it.label }.sortedBy { it.first })
        assertEquals("a\n\nb", db.highlightDao().getAllOnce().single().noteText)
        assertEquals("NSFW", db.contentRatingDao().getById("keep")!!.userChoice)
        assertTrue((db.replaceRuleDao().getAllOnce().map { it.novelId } + db.readingSessionDao().getAllOnce().map { it.novelId } + db.importLedgerDao().getAllOnce().map { it.novelId }).all { it == "keep" })

        assertTrue(LibraryCleanupEngine.undoJoin(db, join))
        assertEquals(before, everything())

        val again = LibraryCleanupEngine.joinBooks(db, "keep", "extra")!!
        LibraryCleanupEngine.forget(db, CleanupUndo(1L, joins = listOf(again)))
        assertNull(db.novelDao().getById("extra"))
        assertEquals(0, db.chapterDao().countForNovel("extra"))
        assertEquals(11, db.chapterDao().countForNovel("keep"))
    }

    @Test fun undoKeepsWhatWasReadSince() = runBlocking {
        book("keep", (1..10).map { "Chapter $it" }) { it.copy(lastReadChapterIndex = 1, lastReadAt = 10L) }
        book("extra", (1..10).map { "Chapter $it" })
        val join = LibraryCleanupEngine.joinBooks(db, "keep", "extra")!!
        db.novelDao().updateReadProgress("keep", 9, 0, 500L)
        LibraryCleanupEngine.undoJoin(db, join)
        assertEquals(9, db.novelDao().getById("keep")!!.lastReadChapterIndex)
        assertEquals(2, db.novelDao().getLibraryOnce().size)
    }

    @Test fun chaptersGoInOrderWithTheirMarksAndBack() = runBlocking {
        val titles = (1..12).map { "Chapter $it" }.sorted() // 1, 10, 11, 12, 2 ...
        book("b", titles, text = { "This is ${titles[it]}." }) { it.copy(lastReadChapterIndex = 4, lastReadAt = 5L) } // at chapter 2
        db.bookmarkDao().insert(BookmarkEntity(novelId = "b", chapterIndex = 1, paragraphIndex = 0, label = "ten", excerpt = ""))
        db.highlightDao().insert(HighlightNoteEntity(novelId = "b", chapterIndex = 3, paragraphIndex = 0, quoteText = "twelve"))
        val before = everything()

        val found = LibraryCleanupEngine.findJumbled(db, db.novelDao().getLibraryOnce()).single()
        assertEquals("It goes from chapter 12 straight to chapter 2.", found.why)
        val undo = LibraryCleanupEngine.putInOrder(db, "b", found.ids)!!
        assertEquals((1..12).map { "This is Chapter $it." }, db.chapterDao().getChaptersOnce("b").map { it.cleanedContent })
        assertEquals((0 until 12).toList(), db.chapterDao().getChaptersOnce("b").map { it.chapterIndex })
        assertEquals(1, db.novelDao().getById("b")!!.lastReadChapterIndex)
        assertEquals(9, db.bookmarkDao().getAllOnce().single().chapterIndex)
        assertEquals(11, db.highlightDao().getAllOnce().single().chapterIndex)
        assertTrue(LibraryCleanupEngine.findJumbled(db, db.novelDao().getLibraryOnce()).isEmpty())

        assertEquals(1, LibraryCleanupEngine.undo(db, CleanupUndo(1L, orders = listOf(undo))))
        assertEquals(before, everything())
    }

    @Test fun findsBooksWithNothingInThem() = runBlocking {
        val long = "Rain fell on the roof all night. ".repeat(40)
        book("good", listOf("Chapter 1", "Chapter 2"), text = { long })
        book("empty", listOf("Chapter 1", "Chapter 2"), text = { "" })
        book("none", emptyList())
        book("holes", (1..20).map { "Chapter $it" }, text = { if (it % 4 == 0) "" else long })
        // Its word count was never worked out, but the text is there.
        book("uncounted", listOf("Chapter 1"), text = { long })
        db.openHelper.writableDatabase.execSQL("UPDATE chapters SET wordCount = 0 WHERE novelId = 'uncounted'")
        val found = LibraryCleanupEngine.findBroken(db, db.novelDao().getLibraryOnce())
        assertEquals(mapOf("empty" to true, "none" to true, "holes" to false), found.associate { it.novel.id to it.sure })

        val out = LibraryCleanupEngine.takeOut(db, "empty")!!
        assertEquals(4, db.novelDao().getLibraryOnce().size)
        LibraryCleanupEngine.undo(db, CleanupUndo(1L, takenOut = listOf(out)))
        assertEquals(5, db.novelDao().getLibraryOnce().size)
    }

    @Test fun clearingOnlineChaptersNeverTouchesBooksFromFiles() = runBlocking {
        val text = "Rain. ".repeat(500)
        book("file", listOf("Chapter 1"), text = { text })
        for (site in listOf("royalroad", "spacebattles", "ext_gone")) book(site, listOf("Chapter 1", "Chapter 2"), text = { text }) { it.copy(sourceId = site, lastReadChapterIndex = 1, lastReadAt = 9L) }
        book("hidden", listOf("Chapter 1"), text = { text }) { it.copy(inLibrary = false) }
        val care = StorageCare(ApplicationProvider.getApplicationContext(), db, CoroutineScope(Dispatchers.IO), { false }, { setOf("hidden") })
        val now = care.measure()
        assertEquals(1, now.onlineNovels)
        assertEquals(6000L, now.onlineText)
        assertEquals(0, now.leftoverNovels)

        var freed = -1L
        care.clearOnlineText { freed = it }
        val end = System.currentTimeMillis() + 10_000
        while (freed < 0 && System.currentTimeMillis() < end) {
            Thread.sleep(20)
            shadowOf(android.os.Looper.getMainLooper()).idle()
        }
        assertTrue(freed >= 6000L)
        assertEquals(0, db.chapterDao().countDownloaded("royalroad"))
        assertEquals(1, db.novelDao().getById("royalroad")!!.lastReadChapterIndex)
        for ((id, n) in listOf("file" to 1, "spacebattles" to 2, "ext_gone" to 2, "hidden" to 1)) assertEquals(id, n, db.chapterDao().countDownloaded(id))
        assertNotNull(db.chapterDao().getById("royalroad_1"))
    }
}
