package com.deathknell.vellumnovel

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.deathknell.vellumnovel.data.engine.LibraryTidy
import com.deathknell.vellumnovel.data.engine.SampleLibrarySeeder
import com.deathknell.vellumnovel.data.local.AppThemeMode
import com.deathknell.vellumnovel.data.local.BookmarkEntity
import com.deathknell.vellumnovel.data.local.CategoryEntity
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.ChapterUpdateEntity
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.ContentRatingEntity
import com.deathknell.vellumnovel.data.local.CustomFeedEntity
import com.deathknell.vellumnovel.data.local.ExtensionRepoEntity
import com.deathknell.vellumnovel.data.local.HighlightNoteEntity
import com.deathknell.vellumnovel.data.local.ImportLedgerEntity
import com.deathknell.vellumnovel.data.local.InstalledExtensionEntity
import com.deathknell.vellumnovel.data.local.LibraryLayoutMode
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.NsfwKindEntity
import com.deathknell.vellumnovel.data.local.NsfwKindMarkEntity
import com.deathknell.vellumnovel.data.local.PreferencesStore
import com.deathknell.vellumnovel.data.local.ReadTitleEntity
import com.deathknell.vellumnovel.data.local.ReaderFontOption
import com.deathknell.vellumnovel.data.local.ReadingSessionEntity
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.reader.ReaderMemory
import com.deathknell.vellumnovel.data.reader.Spot
import com.deathknell.vellumnovel.data.repository.LibraryRepository
import com.deathknell.vellumnovel.data.sources.SourceNames
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Simulates an in-place upgrade from v2.4.1 (Room schema v5 + DataStore + ReaderMemory + care prefs + covers)
 * to v2.5.1 and verifies zero loss of library, reading places, downloads, covers, and settings.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w360dp-h806dp-xhdpi", application = VellumApplication::class)
class UpgradeFrom241PhoneTest {

    @Test
    fun upgradeFrom241KeepsLibraryPlacesDownloadsAndSettings() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<VellumApplication>()

        // 1. Populate v2.4.1 database state directly.
        VellumDatabase.closeInstance()
        val oldDb = Room.databaseBuilder(app, VellumDatabase::class.java, "vellum_novel.db").allowMainThreadQueries().build()
        val coverDir = File(app.filesDir, "covers").apply { mkdirs() }
        val localCover = File(coverDir, "local_1.webp").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val now = 1_767_000_000_000L

        oldDb.categoryDao().insert(CategoryEntity(id = 10L, name = "Favorites 241", sortOrder = 6))
        oldDb.novelDao().upsert(
            NovelEntity(
                id = "rr_100", sourceId = "royalroad", externalId = "100", title = "Clockwork Harbor",
                author = "Ada", categoryId = 10L, inLibrary = true, totalChapters = 25, downloadedChapters = 2,
                lastReadChapterIndex = 1, lastReadParagraphIndex = 7, lastReadAt = now, addedAt = now, updatedAt = now
            )
        )
        oldDb.novelDao().upsert(
            NovelEntity(
                id = "wn_200", sourceId = "webnovel", externalId = "200", title = "Retired Serial",
                author = "Bao", categoryId = 1L, inLibrary = true, totalChapters = 12, downloadedChapters = 1,
                lastReadChapterIndex = 0, lastReadParagraphIndex = 4, lastReadAt = now - 1000L, addedAt = now, updatedAt = now
            )
        )
        oldDb.novelDao().upsert(
            NovelEntity(
                id = "local_1", sourceId = "local", externalId = "local_1", title = "Local Tome",
                author = "Cora", localCoverPath = localCover.absolutePath, categoryId = 1L, inLibrary = true,
                totalChapters = 1, downloadedChapters = 1, lastReadChapterIndex = 0, lastReadParagraphIndex = 2,
                lastReadAt = now - 2000L, addedAt = now, updatedAt = now
            )
        )
        oldDb.chapterDao().upsertAll(
            listOf(
                ChapterEntity(id = "rr_100_0", novelId = "rr_100", chapterIndex = 0, title = "Ch 1", rawContent = "Raw one", cleanedContent = "Clean one", isDownloaded = true),
                ChapterEntity(id = "rr_100_1", novelId = "rr_100", chapterIndex = 1, title = "Ch 2", rawContent = "Raw two", cleanedContent = "Clean two", isDownloaded = true),
                ChapterEntity(id = "wn_200_0", novelId = "wn_200", chapterIndex = 0, title = "Wn Ch 1", rawContent = "Saved webnovel text", cleanedContent = "Saved webnovel text", isDownloaded = true),
                ChapterEntity(id = "local_1_0", novelId = "local_1", chapterIndex = 0, title = "Part 1", rawContent = "Local text", cleanedContent = "Local text", isDownloaded = true)
            )
        )
        oldDb.bookmarkDao().insert(BookmarkEntity(novelId = "rr_100", chapterIndex = 1, paragraphIndex = 7, label = "Ch 2", excerpt = "Snippet"))
        oldDb.highlightDao().insert(HighlightNoteEntity(novelId = "rr_100", chapterIndex = 1, paragraphIndex = 7, quoteText = "Harbor", noteText = "Keep this note"))
        oldDb.replaceRuleDao().insert(ReplaceRuleEntity(pattern = "teh", replacement = "the", enabled = true))
        oldDb.readingSessionDao().insert(ReadingSessionEntity(novelId = "rr_100", dateIso = "2026-12-30", durationSeconds = 420, wordsRead = 1200, chaptersCompleted = 1))
        oldDb.contentRatingDao().upsertAll(listOf(ContentRatingEntity(novelId = "local_1", detected = ContentRating.SAFE.name, confidence = 80, reasons = "test", userChoice = ContentRating.NSFW.name, rulesVersion = 1, checkedAt = now)))
        val kindId = oldDb.nsfwKindDao().insertKind(NsfwKindEntity(name = "Custom Kind", words = "tag", rule = "ANY", sortOrder = 9))
        oldDb.nsfwKindDao().saveMarks(listOf(NsfwKindMarkEntity(kindId = kindId, novelId = "local_1", state = "YES")))
        oldDb.readTitleDao().upsertAll(listOf(ReadTitleEntity(titleKey = "oldbook", title = "Old Book", author = "D", origin = "manual", addedAt = now)))
        oldDb.chapterUpdateDao().insertAll(listOf(ChapterUpdateEntity(chapterId = "rr_100_1", novelId = "rr_100", foundAt = now)))
        oldDb.customFeedDao().insert(CustomFeedEntity(name = "My Feed", url = "https://feed.example/rss", feedType = "RSS", enabled = true))
        oldDb.extensionRepoDao().upsert(ExtensionRepoEntity(name = "Repo", url = "https://repo.example/index.json", description = "", sourceCount = 1, lastSyncedAt = now, lastError = null, enabled = true))
        oldDb.installedExtensionDao().upsert(InstalledExtensionEntity(id = "ext_1", name = "Ext 1", version = 1, lang = "en", baseUrl = "https://ext.example", repoUrl = "https://repo.example/index.json", specJson = "{}", enabled = true, installedAt = now, updatedAt = now))
        oldDb.importLedgerDao().upsert(ImportLedgerEntity(fingerprint = "fp1", contentSha256 = "abc", novelId = "local_1", fileName = "tome.epub", status = "COMPLETED", updatedAt = now))
        oldDb.close()

        // 2. Populate v2.4.1 DataStore settings + ReaderMemory + care prefs.
        val prefs = PreferencesStore(app)
        prefs.updateThemeMode(AppThemeMode.SEPIA_TEA)
        prefs.updateFontSize(18f)
        prefs.updateLineHeight(1.6f)
        prefs.updateLibraryLayout(LibraryLayoutMode.GRID)
        prefs.updateReaderFont(ReaderFontOption.SERIF)
        prefs.updateAutoShelves(false)
        prefs.setSourceOn("scribblehub", false)
        prefs.setSourcesPinned(setOf("royalroad"), true)

        val memory = ReaderMemory(app)
        memory.saveSpot("rr_100", Spot(1, 7, 42), now)
        memory.brightness = 0.35f
        memory.statusLine = true

        app.getSharedPreferences("care", Context.MODE_PRIVATE).edit().putString("notes", """{"autoBackup":true,"lastCheckAt":$now}""").commit()

        // 3. Reopen as v2.5.1 AppContainer and run startup tasks.
        VellumDatabase.closeInstance()
        val container = AppContainer(app)
        SampleLibrarySeeder.seedIfNeeded(container.database)
        LibraryTidy.tidyShelvesAndTitles(app, container.database)

        val db = container.database
        // Library & shelves intact.
        val library = db.novelDao().getLibraryOnce().associateBy { it.id }
        assertTrue(library.containsKey("rr_100"))
        assertTrue(library.containsKey("wn_200"))
        assertTrue(library.containsKey("local_1"))
        assertEquals(10L, library["rr_100"]!!.categoryId)
        assertEquals("Favorites 241", db.categoryDao().getAllOnce().first { it.id == 10L }.name)

        // Reading places intact.
        assertEquals(1, library["rr_100"]!!.lastReadChapterIndex)
        assertEquals(7, library["rr_100"]!!.lastReadParagraphIndex)
        assertEquals(0, library["wn_200"]!!.lastReadChapterIndex)
        assertEquals(4, library["wn_200"]!!.lastReadParagraphIndex)
        assertEquals(Spot(1, 7, 42), ReaderMemory(app).spot("rr_100")?.first)
        assertEquals(0.35f, ReaderMemory(app).brightness)
        assertTrue(ReaderMemory(app).statusLine)

        // Downloads and cover file intact.
        assertEquals("Raw two", db.chapterDao().getById("rr_100_1")!!.rawContent)
        assertEquals("Saved webnovel text", db.chapterDao().getById("wn_200_0")!!.rawContent)
        assertEquals("Local text", db.chapterDao().getById("local_1_0")!!.rawContent)
        assertTrue(File(library["local_1"]!!.localCoverPath!!).isFile)

        // WebNovel is properly retired and no longer treated as an active online source.
        assertTrue(SourceNames.isRetired("webnovel"))
        assertFalse(LibraryRepository.isOnlineSource("webnovel"))
        assertTrue(container.readerRepository.loadChapter("wn_200", 0, com.deathknell.vellumnovel.data.local.AutoFixConfig(), onPhoneOnly = true).isSuccess)

        // Marks, rules, ratings, feeds, extensions intact.
        assertEquals(1, db.bookmarkDao().getAllOnce().size)
        assertEquals("Keep this note", db.highlightDao().getAllOnce().single().noteText)
        assertEquals("the", db.replaceRuleDao().getAllOnce().single().replacement)
        assertEquals(420L, db.readingSessionDao().getAllOnce().single().durationSeconds)
        assertEquals(ContentRating.NSFW.name, db.contentRatingDao().getById("local_1")!!.userChoice)
        assertTrue(db.nsfwKindDao().getKinds().any { it.name == "Custom Kind" })
        assertTrue(db.customFeedDao().getAllOnce().any { it.name == "My Feed" })
        assertTrue(db.extensionRepoDao().getAllOnce().any { it.name == "Repo" })
        assertTrue(db.installedExtensionDao().getAllOnce().any { it.id == "ext_1" })

        // DataStore settings intact.
        val after = container.preferencesStore.preferencesFlow.first()
        assertEquals(AppThemeMode.SEPIA_TEA, after.themeMode)
        assertEquals(18f, after.fontSizeSp)
        assertEquals(1.6f, after.lineHeightMultiplier)
        assertEquals(LibraryLayoutMode.GRID, after.libraryLayout)
        assertEquals(ReaderFontOption.SERIF, after.readerFont)
        assertFalse(after.autoShelves)
        assertTrue("scribblehub" in after.sourcesOff)
        assertTrue("royalroad" in after.sourcesPinned)

        VellumDatabase.closeInstance()
    }
}
