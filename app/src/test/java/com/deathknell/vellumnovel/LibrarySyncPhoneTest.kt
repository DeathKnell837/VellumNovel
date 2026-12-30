package com.deathknell.vellumnovel

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.deathknell.vellumnovel.data.engine.MetadataAutoFixer
import com.deathknell.vellumnovel.data.extensions.ExtensionManager
import com.deathknell.vellumnovel.data.extensions.ExtensionPresets
import com.deathknell.vellumnovel.data.extensions.ExtensionRepoParser
import com.deathknell.vellumnovel.data.local.AutoFixConfig
import com.deathknell.vellumnovel.data.local.BookmarkEntity
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.HighlightNoteEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.repository.DownloadProgress
import com.deathknell.vellumnovel.data.repository.DownloadRange
import com.deathknell.vellumnovel.data.repository.LibraryRepository
import com.deathknell.vellumnovel.data.sources.SourceRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Getting new chapters and saving chapters, against a real database and a made-up site. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class LibrarySyncPhoneTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var db: VellumDatabase
    private lateinit var library: LibraryRepository
    private lateinit var registry: SourceRegistry
    private val site = FakeSite()
    private val config = AutoFixConfig()

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(context, VellumDatabase::class.java).build()
        registry = SourceRegistry(site.client, db.customFeedDao(), db.installedExtensionDao())
        library = LibraryRepository(context, db, registry, MetadataAutoFixer(site.client))
    }

    @After
    fun close() {
        scope.cancel()
        db.close()
    }

    private fun serve(chapters: List<Int>, warning: String? = null, page: (Int) -> FakeSite.Answer = { FakeSite.Answer(body = FakeSite.chapterPage(it)) }) {
        site.answer = { url ->
            val chapter = Regex("/chapter/(\\d+)").find(url)?.groupValues?.get(1)?.toInt()
            when {
                chapter != null -> page(chapter)
                url.startsWith("https://api.royalroad.com/v1/fiction/7") -> FakeSite.Answer(body = FakeSite.story(7, chapters, warning = warning))
                else -> FakeSite.Answer(404)
            }
        }
    }

    private suspend fun saveNovel(status: String = "Ongoing", id: String = "rr_7", sourceId: String = "royalroad", ext: String = "7", rows: List<Int> = emptyList()) {
        db.novelDao().upsert(NovelEntity(id = id, sourceId = sourceId, externalId = ext, title = "Made up", status = status, inLibrary = true, totalChapters = rows.size))
        db.chapterDao().upsertAll(rows.mapIndexed { i, n ->
            ChapterEntity("$id-$n", id, i, "Part $n", "https://www.royalroad.com/fiction/7/made-up/chapter/$n/")
        })
    }

    private suspend fun finished(id: String = "rr_7"): DownloadProgress =
        withTimeout(60_000L) { library.downloads.first { it[id]?.isActive == false }.getValue(id) }

    @Test
    fun aNewChapterInTheMiddleKeepsEverythingInItsPlace() = runBlocking {
        saveNovel(rows = listOf(11, 12, 13))
        db.chapterDao().saveText("rr_7-12", "<p>raw</p>", "Saved words.", 2, 0, 1L)
        db.chapterDao().markRead("rr_7-11", true)
        db.chapterDao().markRead("rr_7-12", true)
        db.novelDao().updateReadProgress("rr_7", 1, 4, 5L)
        db.bookmarkDao().insert(BookmarkEntity(novelId = "rr_7", chapterIndex = 2, paragraphIndex = 1, label = "b", excerpt = "e"))
        db.highlightDao().insert(HighlightNoteEntity(novelId = "rr_7", chapterIndex = 1, paragraphIndex = 1, quoteText = "q"))
        var mature: Boolean? = null
        library.onSourceMature = { _, m -> mature = m }

        serve(listOf(11, 99, 12, 13, 14), warning = "Sexual Content")
        assertTrue(library.syncNovelDetails("rr_7").isSuccess)

        val rows = db.chapterDao().getChapterRowsOnce("rr_7")
        assertEquals(listOf("Part 11", "Part 99", "Part 12", "Part 13", "Part 14"), rows.map { it.title })
        assertEquals(listOf(true, false, true, false, false), rows.map { it.isRead })
        assertEquals("Saved words.", db.chapterDao().getChapter("rr_7", 2)?.cleanedContent)
        val novel = db.novelDao().getById("rr_7")!!
        assertEquals(2, novel.lastReadChapterIndex)
        assertEquals(4, novel.lastReadParagraphIndex)
        assertEquals(5, novel.totalChapters)
        assertEquals(3, db.bookmarkDao().getAllOnce().single().chapterIndex)
        assertEquals(2, db.highlightDao().getAllOnce().single().chapterIndex)
        assertEquals(2, db.chapterUpdateDao().getAllOnce().size)
        assertEquals(true, mature)
    }

    @Test
    fun theFirstLoadIsNotNews() = runBlocking {
        saveNovel()
        serve(listOf(1, 2, 3))
        library.syncNovelDetails("rr_7").getOrThrow()
        assertEquals(3, db.chapterDao().countForNovel("rr_7"))
        assertTrue(db.chapterUpdateDao().getAllOnce().isEmpty())
    }

    @Test
    fun checkingTheLibraryReturnsOnlyNovelsWithNewChapters() = runBlocking {
        saveNovel(rows = listOf(1, 2))
        saveNovel(id = "rr_8", ext = "8", status = "Completed", rows = emptyList())
        db.chapterDao().upsert(ChapterEntity("rr_8-1", "rr_8", 0, "Only", "https://www.royalroad.com/fiction/8/x/chapter/80/"))
        db.novelDao().refreshChapterCounts("rr_8")
        saveNovel(id = "tp_1", sourceId = "tapas", ext = "1")
        serve(listOf(1, 2, 3, 4))
        val found = library.checkAllLibraryUpdates()
        assertEquals(listOf("rr_7" to 2), found.map { it.novelId to it.newChapters })
        assertTrue("finished and dropped-source novels are left alone", site.asked.none { "/8" in it || "tapas" in it })
        assertEquals(1, library.updateCheck.value.total)
        assertTrue(library.checkAllLibraryUpdates().isEmpty())
    }

    @Test
    fun aDroppedSourceSaysSoKindlyAndKeepsTheBook() = runBlocking {
        saveNovel(id = "sb_5", sourceId = "spacebattles", ext = "5")
        db.chapterDao().upsert(ChapterEntity("sb_5-1", "sb_5", 0, "One", cleanedContent = "Words.", isDownloaded = true))
        val error = library.syncNovelDetails("sb_5").exceptionOrNull()
        assertEquals(PlainError.Kind.SITE_GONE, PlainError.kind(error))
        assertTrue(PlainError.of(error).contains("saved chapters still open"))
        library.startDownload(scope, "sb_5", config)
        assertNotNull(finished("sb_5").error)
        assertEquals("Words.", db.chapterDao().getChapter("sb_5", 0)?.cleanedContent)
    }

    @Test
    fun oneBadChapterDoesNotStopTheRest() = runBlocking {
        saveNovel(rows = listOf(1, 2, 3))
        serve(listOf(1, 2, 3)) { if (it == 2) FakeSite.Answer(404) else FakeSite.Answer(body = FakeSite.chapterPage(it)) }
        library.startDownload(scope, "rr_7", config)
        val end = finished()
        assertEquals(end.toString(), 2, end.completed)
        assertEquals(1, end.failed)
        assertTrue(end.error!!.startsWith("1 chapter didn't come in."))
        assertEquals(2, db.novelDao().getById("rr_7")!!.downloadedChapters)
        assertTrue(db.chapterDao().getChapter("rr_7", 0)!!.rawContent.contains("<em>"))
    }

    @Test
    fun aSiteCheckStopsAndCanGoOnLater() = runBlocking {
        saveNovel(rows = listOf(1, 2, 3))
        serve(listOf(1, 2, 3)) { if (it == 2) FakeSite.Answer(humanCheck = true) else FakeSite.Answer(body = FakeSite.chapterPage(it)) }
        library.startDownload(scope, "rr_7", config)
        val stop = finished()
        assertEquals("Royal Road", stop.browserCheckSource)
        assertTrue(stop.error!!.contains("wants to check you're human"))
        assertFalse(db.chapterDao().getChapterRowsOnce("rr_7")[2].isDownloaded)

        library.dismissDownloadBanner("rr_7")
        serve(listOf(1, 2, 3))
        library.startDownload(scope, "rr_7", config, DownloadRange.Unread)
        assertNull(finished().error)
        assertTrue(db.chapterDao().getChapterRowsOnce("rr_7").all { it.isDownloaded })
    }

    @Test
    fun cancellingKeepsWhatIsSavedAndLetsTheNextNovelGo() = runBlocking {
        saveNovel(rows = (1..30).toList())
        saveNovel(id = "rr_9", ext = "9", rows = listOf(301))
        serve((1..30).toList())
        library.startDownload(scope, "rr_7", config)
        library.startDownload(scope, "rr_9", config, DownloadRange.Next(1))
        assertTrue(library.downloads.value.getValue("rr_9").isWaiting)
        withTimeout(60_000L) { library.downloads.first { (it["rr_7"]?.completed ?: 0) >= 2 } }
        library.cancelDownload("rr_7")
        assertEquals(1, finished("rr_9").completed)
        assertNull(library.downloads.value["rr_7"])
        assertTrue(db.novelDao().getById("rr_7")!!.downloadedChapters in 2..29)
    }

    @Test
    fun anAddedListIsStillThereAfterTheAppWasClosed() = runBlocking {
        val specs = listOf("One", "Two").map { ExtensionPresets.blogSerialPreset(it, "https://${it.lowercase()}.example") }
        site.answer = { FakeSite.Answer(body = "[" + specs.joinToString(",") { ExtensionRepoParser.encodeSpec(it) } + "]") }
        val dir = File(context.filesDir, "lists")
        val repo = ExtensionManager(db, site.client, registry, scope, dir).addRepo("https://lists.example/mine").getOrThrow()
        site.answer = { FakeSite.Answer(503) }
        val again = ExtensionManager(db, site.client, registry, scope, dir)
        val shown = withTimeout(20_000L) { again.catalogByRepo.first { it.isNotEmpty() } }
        assertEquals(listOf("One", "Two"), shown.getValue(repo.id).map { it.name })
    }
}
