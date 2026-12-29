package com.deathknell.vellumnovel

import androidx.test.core.app.ApplicationProvider
import com.deathknell.vellumnovel.data.engine.AutoFixConfig
import com.deathknell.vellumnovel.data.engine.BookImportException
import com.deathknell.vellumnovel.data.engine.LibraryTidy
import com.deathknell.vellumnovel.data.engine.TitleChanges
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.Shelves
import com.deathknell.vellumnovel.data.migration.BulkImportState
import com.deathknell.vellumnovel.data.migration.ImportPhase
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Real files through the real importer and a real database. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = VellumApplication::class)
class ImportPhoneTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val app: VellumApplication get() = ApplicationProvider.getApplicationContext()
    private val db get() = app.container.database

    private suspend fun add(files: List<File>): BulkImportState {
        val coordinator = app.container.bulkImportCoordinator
        coordinator.dismissBanner()
        coordinator.importDirectFiles(files, emptyList(), AutoFixConfig())
        return withTimeout(60_000L) {
            while (coordinator.state.value.summaryMessage == null) delay(20L)
            coordinator.state.value
        }
    }

    @Test
    fun aMixedFolderGoesInAndBadFilesStopNothing() = runBlocking {
        val good = DemoEpub(title = "The Quiet Orchard | SomeNovelSite", subjects = listOf("Fantasy", "Slow Burn")).writeTo(folder.newFile("orchard.epub"))
        val copy = good.copyTo(File(folder.root, "orchard (1).epub"))
        val other = DemoEpub(title = "The Ninth Ferry", chapters = 5).writeTo(folder.newFile("ferry.epub"))
        val cut = folder.newFile("cut.epub").apply { writeBytes(other.readBytes().copyOf(300)) }
        val locked = DemoEpub(title = "The Shut Gate", lockedPages = true).writeTo(folder.newFile("gate.epub"))

        val first = add(listOf(good, copy, other, cut, locked))
        assertEquals(ImportPhase.COMPLETED, first.phase)
        assertEquals(listOf(2, 1, 2), listOf(first.importedCount, first.skippedCount, first.failedCount))
        assertEquals("2 added, 1 was already here, 2 could not be read.", first.summaryMessage)
        val reasons = first.failures.associate { it.fileName to it.reason }
        assertEquals(BookImportException.DAMAGED, reasons["cut.epub"])
        assertEquals(BookImportException.LOCKED, reasons["gate.epub"])

        val orchard = db.novelDao().getLibraryOnce().single { it.title.startsWith("The Quiet Orchard") }
        assertEquals("The Quiet Orchard", orchard.title)
        assertEquals(listOf("Fantasy", "Slow Burn"), orchard.tags)
        assertEquals(Shelves.PLAN_TO_READ, orchard.categoryId)
        assertEquals(0L, orchard.lastReadAt)

        val again = add(listOf(good, copy, other))
        assertEquals(listOf(0, 3, 0), listOf(again.importedCount, again.skippedCount, again.failedCount))
    }

    @Test
    fun tidyKeepsWhatTheReaderDid() = runBlocking {
        fun book(id: String, title: String, readAt: Long = 0L, source: String = "local") = NovelEntity(
            id = id, sourceId = source, externalId = id, title = title, categoryId = Shelves.READING, inLibrary = true,
            totalChapters = 10, downloadedChapters = 10, lastReadAt = readAt, lastReadChapterIndex = if (readAt > 0) 4 else 0
        )
        db.novelDao().upsertAll(
            listOf(
                book("tidy_new", "The Salt Road | NovelPing"),
                book("tidy_open", "The Glass Harbor - Read Online Free", readAt = 5L),
                book("tidy_plain", "Night Shift | Part Two"),
                book("tidy_online", "The Site Name | NovelPing", source = "royalroad")
            )
        )
        suspend fun get(id: String) = db.novelDao().getById(id)!!

        LibraryTidy.tidyShelvesAndTitles(app, db)
        assertEquals("The Salt Road", get("tidy_new").title)
        assertEquals("The Glass Harbor", get("tidy_open").title)
        assertEquals("Night Shift | Part Two", get("tidy_plain").title)
        assertEquals("only books from files", "The Site Name | NovelPing", get("tidy_online").title)
        assertEquals(Shelves.PLAN_TO_READ, get("tidy_new").categoryId)
        assertEquals(Shelves.READING, get("tidy_open").categoryId)
        assertEquals(4, get("tidy_open").lastReadChapterIndex)
        assertTrue(TitleChanges.toShow.value.any { it.before == "The Salt Road | NovelPing" })

        db.novelDao().updateTitle("tidy_open", "My own title")
        TitleChanges.putBack(app, db)
        assertEquals("The Salt Road | NovelPing", get("tidy_new").title)
        assertEquals("a title the reader typed stays", "My own title", get("tidy_open").title)
        assertTrue(TitleChanges.toShow.value.isEmpty())
    }
}
