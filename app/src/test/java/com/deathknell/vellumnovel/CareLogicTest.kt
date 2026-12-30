package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.engine.BackupBook
import com.deathknell.vellumnovel.data.engine.BackupLine
import com.deathknell.vellumnovel.data.engine.BackupManifest
import com.deathknell.vellumnovel.data.engine.BackupMerge
import com.deathknell.vellumnovel.data.engine.BackupProblem
import com.deathknell.vellumnovel.data.engine.BackupProblemKind
import com.deathknell.vellumnovel.data.engine.BackupReader
import com.deathknell.vellumnovel.data.engine.BackupSource
import com.deathknell.vellumnovel.data.engine.BackupVisitor
import com.deathknell.vellumnovel.data.engine.BackupWriter
import com.deathknell.vellumnovel.data.engine.BookIdentity
import com.deathknell.vellumnovel.data.engine.BookText
import com.deathknell.vellumnovel.data.engine.ChapterOrder
import com.deathknell.vellumnovel.data.engine.LibraryCleanupEngine
import com.deathknell.vellumnovel.data.local.BookmarkEntity
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.ContentRatingEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.UpdateCheckInterval
import com.deathknell.vellumnovel.data.local.UpdatePrefs
import com.deathknell.vellumnovel.data.work.AutoBackupFiles
import com.deathknell.vellumnovel.data.work.CareNotes
import com.deathknell.vellumnovel.data.work.ChapterNotices
import com.deathknell.vellumnovel.data.work.IncomingFiles
import com.deathknell.vellumnovel.data.work.IncomingKind
import com.deathknell.vellumnovel.data.work.NewChapters
import com.deathknell.vellumnovel.data.work.WorkPlans
import com.deathknell.vellumnovel.data.work.canLoadAgain
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.LocalDate

/** Backup file, clean up rules, schedules and incoming files, all without Android. */
class CareLogicTest {
    private fun source(bytes: ByteArray) = object : BackupSource {
        override val sizeBytes = bytes.size.toLong()
        override fun open(): InputStream = bytes.inputStream()
    }

    private fun novel(id: String, title: String = "The Paper Harbor") =
        NovelEntity(id = id, sourceId = "local", externalId = id, title = title, inLibrary = true, totalChapters = 3, downloadedChapters = 3)

    private suspend fun smallFile(): ByteArray {
        val out = ByteArrayOutputStream()
        BackupWriter(out).use { w ->
            w.start(BackupManifest(createdAt = 5L, appVersion = "2.0"), mapOf("size" to "f:17.0"), emptyList(), listOf(BackupBook(novel("a"))))
            var i = 0
            w.chapters(0) {
                if (i == 3) null else ChapterEntity(id = "a_$i", novelId = "a", chapterIndex = i, title = "Chapter ${++i}", cleanedContent = "Line one.\nLine two \"é\" $i.")
            }
            w.cover("a.jpg", byteArrayOf(1, 2, 3).inputStream())
            w.finish(sequenceOf(BackupLine(bookmark = BookmarkEntity(novelId = "a", chapterIndex = 1, paragraphIndex = 0, label = "x", excerpt = "y"))))
        }
        return out.toByteArray()
    }

    private suspend fun problem(bytes: ByteArray): BackupProblemKind? = try {
        BackupReader.check(source(bytes))
        null
    } catch (p: BackupProblem) {
        p.kind
    }

    @Test fun aBackupFileReadsBackAsWritten() = runBlocking {
        val bytes = smallFile()
        val seen = ArrayList<String>()
        val summary = BackupReader.visit(source(bytes), object : BackupVisitor {
            override suspend fun settings(values: Map<String, String>) { seen += "settings $values" }
            override suspend fun book(book: BackupBook) { seen += book.novel.title }
            override suspend fun chapter(chapter: ChapterEntity) { seen += chapter.title + chapter.cleanedContent.length }
            override suspend fun chaptersDone() { seen += "done" }
            override suspend fun cover(name: String, bytes: InputStream) { seen += name + bytes.readBytes().size }
            override suspend fun line(line: BackupLine) { seen += line.bookmark!!.label }
        })
        assertEquals(3, summary.chapters)
        assertEquals(listOf("settings {size=f:17.0}", "The Paper Harbor", "Chapter 125", "Chapter 225", "Chapter 325", "done", "a.jpg3", "x"), seen)
    }

    @Test fun badFilesGetTheirOwnReason() = runBlocking {
        val good = smallFile()
        assertNull(problem(good))
        assertEquals(BackupProblemKind.EMPTY, problem(ByteArray(0)))
        assertEquals(BackupProblemKind.NOT_A_BACKUP, problem("hello there".toByteArray()))
        assertEquals(BackupProblemKind.NOT_A_BACKUP, problem("{\"a\": 1}".toByteArray()))
        assertTrue(problem(good.copyOf(good.size / 2)) in setOf(BackupProblemKind.CUT_SHORT, BackupProblemKind.BROKEN))
        val damaged = good.copyOf().also { b -> val at = String(b, Charsets.ISO_8859_1).indexOf("chapters/") + 30; for (i in 0..5) b[at + i] = 0x55 }
        assertEquals(BackupProblemKind.BROKEN, problem(damaged))
        val newer = ByteArrayOutputStream().also { out ->
            BackupWriter(out).use { it.start(BackupManifest(version = 9), emptyMap(), emptyList(), emptyList()); it.finish(emptySequence()) }
        }
        assertEquals(BackupProblemKind.TOO_NEW, problem(newer.toByteArray()))
        // No end mark: the app was closed while it wrote.
        val unfinished = ByteArrayOutputStream().also { out -> BackupWriter(out).use { it.start(BackupManifest(), emptyMap(), emptyList(), emptyList()) } }
        assertEquals(BackupProblemKind.CUT_SHORT, problem(unfinished.toByteArray()))
        assertNull(BackupReader.safeCoverName("../x.jpg"))
    }

    @Test fun mergingKeepsTheNewerPlaceAndTheAnswerOnThisPhone() {
        val mine = novel("a").copy(lastReadAt = 100, lastReadChapterIndex = 1, userNotes = "mine")
        val older = BackupMerge.merge(mine, BackupBook(novel("a").copy(lastReadAt = 50, lastReadChapterIndex = 2, userNotes = "theirs")), 4L)
        assertEquals(1, older.lastReadChapterIndex)
        assertEquals("mine\n\ntheirs", older.userNotes)
        assertEquals(2, BackupMerge.merge(mine, BackupBook(novel("a").copy(lastReadAt = 500, lastReadChapterIndex = 2)), 4L).lastReadChapterIndex)
        val answer = BackupMerge.mergeRating(ContentRatingEntity("a", userChoice = "SAFE"), ContentRatingEntity("z", detected = "NSFW", userChoice = "NSFW"), "a")
        assertEquals("SAFE", answer.userChoice)
        assertEquals("NSFW", answer.detected)
        // Without its text a book waits for its file, and that file must not be skipped as known.
        val waiting = BackupMerge.asNew(BackupBook(novel("a").copy(contentHash = "h"), hasText = false), 2L)
        assertEquals("tracked", waiting.sourceId)
        assertNull(waiting.contentHash)
    }

    @Test fun chaptersInAlphabetOrderAreSorted() {
        val alphabet = (1..30).map { "Chapter $it" }.sorted()
        val titles = listOf("Cover") + alphabet + "Prologue" + "Epilogue"
        val fixed = ChapterOrder.fix(titles)!!.map { titles[it] }
        assertEquals(listOf("Cover", "Prologue") + (1..30).map { "Chapter $it" } + "Epilogue", fixed)
        assertEquals("It goes from chapter 19 straight to chapter 2.", ChapterOrder.describe(alphabet))
    }

    @Test fun chaptersThatOnlyLookJumbledAreLeftAlone() {
        val fine = (1..40).map { "Chapter $it" }
        assertNull(ChapterOrder.fix(fine))
        assertNull(ChapterOrder.fix(fine + fine)) // a second volume
        assertNull(ChapterOrder.fix((2 downTo 1).flatMap { v -> (1..20).map { "Volume $v Chapter ${it + v * 20}" } }))
        assertNull(ChapterOrder.fix(fine.toMutableList().also { it[20] = "Chapter 2100" })) // a typing mistake
        assertNull(ChapterOrder.fix(listOf("Dawn", "Noon", "Dusk", "Night", "Chapter 2", "Chapter 1")))
        val extra = listOf("Chapter 2", "Side story", "Chapter 1", "Chapter 3", "Chapter 4", "Chapter 5")
        assertEquals(listOf(2, 0, 1, 3, 4, 5), ChapterOrder.fix(extra))
    }

    @Test fun onlyBooksFromFilesCanBeBroken() {
        assertEquals(true, LibraryCleanupEngine.whyBroken(novel("a"), null)!!.second)
        assertEquals(true, LibraryCleanupEngine.whyBroken(novel("a"), BookText(20, 0, 0))!!.second)
        assertEquals(false, LibraryCleanupEngine.whyBroken(novel("a"), BookText(20, 15, 90_000))!!.second)
        assertNull(LibraryCleanupEngine.whyBroken(novel("a"), BookText(300, 298, 900_000)))
        assertNull(LibraryCleanupEngine.whyBroken(novel("a").copy(sourceId = "royalroad"), null))
    }

    @Test fun titlesOfOtherVolumesAreNotTheSame() {
        assertEquals(BookIdentity.titleKey("The Paper Harbor"), BookIdentity.titleKey("Paper Harbor (EPUB)"))
        assertNotEquals(BookIdentity.titleKey("Paper Harbor Vol. 1"), BookIdentity.titleKey("Paper Harbor Volume 2"))
        assertEquals(BookIdentity.titleKey("Paper Harbor Vol. 2"), BookIdentity.titleKey("Paper Harbor Volume 02"))
    }

    @Test fun plansFollowTheSettings() {
        assertNull(WorkPlans.chapterChecks(UpdatePrefs()))
        val plan = WorkPlans.chapterChecks(UpdatePrefs(interval = UpdateCheckInterval.DAILY, wifiOnly = false, chargingOnly = true))!!
        assertEquals(24L, plan.everyHours)
        assertFalse(plan.wifiOnly)
        assertTrue(plan.chargingOnly)
        assertNull(WorkPlans.autoBackup(CareNotes(autoBackup = true)))
        assertEquals(168L, WorkPlans.autoBackup(CareNotes(autoBackup = true, autoFolder = "x"))!!.everyHours)
    }

    @Test fun oneNoticeAndNoHiddenTitlesInIt() {
        val found = listOf(NewChapters("a", "Glass Tower", 2, false), NewChapters("b", "Secret Garden", 9, true))
        assertEquals("Glass Tower", ChapterNotices.compose(found, hideNsfw = true)!!.title)
        assertEquals("2 novels have new chapters", ChapterNotices.compose(found, hideNsfw = false)!!.title)
        assertNull(ChapterNotices.compose(found.drop(1), hideNsfw = true))
    }

    @Test fun onlyOwnAutomaticBackupsAreEverRemoved() {
        val names = (1..5).map { AutoBackupFiles.name(LocalDate.of(2026, 1, it), false) } + "vellumnovel-backup-2026-01-01.zip" + "holiday.zip"
        assertEquals(listOf("vellumnovel-auto-2026-01-02.zip", "vellumnovel-auto-2026-01-01.zip"), AutoBackupFiles.toDelete(names, false))
        assertTrue(AutoBackupFiles.toDelete(names, testApp = true).isEmpty())
    }

    @Test fun filesFromOtherAppsAreToldApart() = runBlocking {
        val zip = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4) + ByteArray(26)
        assertEquals(IncomingKind.BOOK, IncomingFiles.kindOf("a.epub", "", 10, zip + "mimetype".toByteArray()))
        assertEquals(IncomingKind.BACKUP, IncomingFiles.kindOf("a.zip", "", 10, smallFile().copyOf(200)))
        assertEquals(IncomingKind.BACKUP, IncomingFiles.kindOf("a.txt", "text/plain", 10, "{ \"version\": 1, \"novels\": [".toByteArray()))
        assertEquals(IncomingKind.NOT_A_BOOK, IncomingFiles.kindOf("a.zip", "", 10, zip + "photo.jpg".toByteArray()))
        assertEquals(IncomingKind.NOT_A_BOOK, IncomingFiles.kindOf("a.pdf", "application/pdf", 10, "%PDF-1.4".toByteArray()))
        assertEquals(IncomingKind.TOO_BIG, IncomingFiles.kindOf("a.txt", "", IncomingFiles.MAX_TEXT + 1, "Once".toByteArray()))
        assertEquals(IncomingKind.EMPTY, IncomingFiles.kindOf("a.txt", "", 0, ByteArray(0)))
    }

    @Test fun onlyTextASiteCanGiveAgainMayGo() {
        assertTrue(canLoadAgain("royalroad", emptySet()))
        assertTrue(canLoadAgain("ext_mine", setOf("ext_mine")))
        for (id in listOf("local", "tracked", "spacebattles", "wattpad", "opds", "ext_removed")) assertFalse(id, canLoadAgain(id, setOf("ext_mine")))
    }
}
