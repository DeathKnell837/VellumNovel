package com.deathknell.vellumnovel

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.deathknell.vellumnovel.data.content.ContentClassifier
import com.deathknell.vellumnovel.data.content.ContentRatingRepository
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The background sorting against a real database. Texts are word counts in filler, not scenes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class ContentRatingPhoneTest {
    private lateinit var db: VellumDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var repo: ContentRatingRepository

    private val clean = List(12) { "The rain had stopped and he walked to the old gate with a lamp in his hand, but nobody was there." }.joinToString("\n\n")
    private val explicit = List(40) { "He was with her and the orgasm naked penis it aroused vagina thighs had masturbated and intercourse to the end." }.joinToString("\n\n")

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), VellumDatabase::class.java).build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        repo = ContentRatingRepository(db, scope)
    }

    @After fun close() {
        scope.cancel()
        Thread.sleep(100)
        db.close()
    }

    private suspend fun add(id: String, chapters: Int, hot: Set<Int> = emptySet(), text: String = clean, saved: Boolean = true) {
        db.novelDao().upsert(
            NovelEntity(id = id, sourceId = "local", externalId = id, title = "Book $id", inLibrary = true, totalChapters = chapters, downloadedChapters = if (saved) chapters else 0)
        )
        (0 until chapters).chunked(200).forEach { part ->
            db.chapterDao().upsertAll(part.map { c ->
                ChapterEntity(
                    id = "${id}_$c", novelId = id, chapterIndex = c, title = "Chapter ${c + 1}",
                    cleanedContent = if (!saved) "" else if (c in hot) explicit else text, isDownloaded = saved, wordCount = if (saved) 200 else 0
                )
            })
        }
    }

    private suspend fun row(id: String) = db.contentRatingDao().getById(id)

    private suspend fun scanAll(onlyMissing: Boolean = true) {
        repo.startScan(onlyMissing)
        withTimeout(60_000) { repo.waiting.first { it == 0 } }
        withTimeout(60_000) { repo.scan.first { !it.running } }
    }

    @Test fun sortsBooksAndFindsAFewScenesOnTheCloserLook() = runBlocking {
        add("clean", 120)
        add("hot", 60, hot = (0 until 60 step 5).toSet())
        add("few", 400, hot = setOf(3, 111, 222, 333))
        add("one", 400, hot = setOf(3))
        scanAll()
        assertEquals("SAFE", row("clean")!!.detected)
        assertEquals("NSFW", row("hot")!!.detected)
        assertEquals("NSFW", row("few")!!.detected)
        assertEquals("UNSURE", row("one")!!.detected)
        assertEquals("Only one of 400 chapters looks explicit.", row("one")!!.reasons)
    }

    @Test fun aHugeSingleChapterDoesNotBreakTheRead() = runBlocking {
        add("flat", 1, text = List(2_500) { clean }.joinToString("\n")) // about 3 million letters in one row
        scanAll()
        assertEquals("SAFE", row("flat")!!.detected)
    }

    @Test fun theReadersAnswerSurvivesScansRulesBackupsAndMoves() = runBlocking {
        add("a", 60, hot = (0 until 60 step 5).toSet())
        add("b", 60)
        repo.setUserChoice(listOf("a"), ContentRating.SAFE)
        scanAll()
        assertEquals("UNCHECKED", row("a")!!.detected) // answered books are not even looked at
        repo.setUserChoice(listOf("b"), ContentRating.NSFW)
        scanAll(onlyMissing = false)
        assertEquals(ContentRating.SAFE, row("a")!!.effective)
        assertEquals(ContentRating.NSFW, row("b")!!.effective)

        repo.saveSourceRating("a", mature = true)
        assertEquals(ContentRating.SAFE, row("a")!!.effective)

        val saved = repo.choicesForBackup()
        assertEquals(mapOf("a" to "SAFE", "b" to "NSFW"), saved)
        repo.setUserChoice(listOf("a"), ContentRating.NSFW)
        repo.restoreChoices(saved + ("new" to "NSFW") + ("bad" to "whatever"))
        assertEquals(ContentRating.NSFW, row("a")!!.effective)
        assertEquals(ContentRating.NSFW, row("new")!!.effective)
        assertNull(row("bad"))

        repo.moveRating("b", "b2")
        assertEquals(ContentRating.NSFW, row("b2")!!.effective)
        assertNull(row("b"))
        repo.moveRating("b2", "b2")
        assertEquals(ContentRating.NSFW, row("b2")!!.effective)
    }

    @Test fun manyAnswersAtOnceCanBeUndone() = runBlocking {
        repo.setUserChoice(listOf("x"), ContentRating.NSFW)
        val before = repo.setUserChoice(listOf("x", "y", "z"), ContentRating.SAFE)
        assertEquals("SAFE", row("y")!!.userChoice)
        repo.undoChoices(before)
        assertEquals("NSFW", row("x")!!.userChoice)
        assertNull(row("y")!!.userChoice)
        repo.setUserChoice(listOf("x"), null)
        assertNull(row("x")!!.userChoice)
    }

    @Test fun picksUpNewBooksAndLeftoversByItself() = runBlocking {
        add("old", 50)
        db.contentRatingDao().saveDetected("old", "SAFE", 70, "", ContentRatingRepository.FIRST_LOOK, 1L)
        add("outdated", 50)
        db.contentRatingDao().saveDetected("outdated", "NSFW", 70, "", 0, 1L)
        repo.keepSorted(flowOf(true))
        withTimeout(60_000) { repo.waiting.first { it == 0 } }
        assertEquals("SAFE", row("outdated")!!.detected)
        assertEquals(ContentClassifier.RULES_VERSION, row("old")!!.rulesVersion)
        add("later", 50)
        withTimeout(60_000) { while (row("later")?.rulesVersion != ContentClassifier.RULES_VERSION) delay(50) }
    }

    @Test fun aStoppedScanStaysStoppedAndGoesOnWhereItWas() = runBlocking {
        repeat(30) { add("s$it", 60) }
        repo.keepSorted(flowOf(true))
        withTimeout(60_000) { repo.scan.first { it.running } }
        repo.cancelScan()
        withTimeout(60_000) { repo.scan.first { !it.running } }
        val left = repo.waiting.first()
        delay(3_500)
        assertEquals(left, repo.waiting.first())
        scanAll()
        assertEquals(30, db.contentRatingDao().getAllOnce().count { it.detected == "SAFE" })
    }

    @Test fun onlineBooksWithoutSavedTextGoByTheSite() = runBlocking {
        add("m", 20, saved = false)
        add("n", 20, saved = false)
        repo.saveSourceRating("m", true)
        repo.saveSourceRating("n", false)
        add("u", 20, saved = false)
        scanAll()
        assertEquals("NSFW", row("m")!!.detected)
        assertEquals("SAFE", row("n")!!.detected)
        assertEquals("UNSURE", row("u")!!.detected)
        // Once chapters are saved, the text itself is read.
        add("n", 20, hot = (0 until 20 step 2).toSet())
        scanAll()
        assertEquals("NSFW", row("n")!!.detected)
        repo.saveSourceRating("n", false)
        assertEquals("NSFW", row("n")!!.detected)
    }

    @Test fun howLongItTakes() = runBlocking {
        val page = List(8) { clean }.joinToString("\n\n") // about 9,500 letters
        repeat(4) { add("t$it", 1500, text = page) }
        val from = System.nanoTime()
        repo.startScan()
        withTimeout(120_000) { repo.scan.first { it.closer } }
        val first = (System.nanoTime() - from) / 1_000_000
        withTimeout(120_000) { repo.waiting.first { it == 0 } }
        val all = (System.nanoTime() - from) / 1_000_000
        val line = "First look ${first / 4} ms a book, full read ${(all - first) / 4} ms a book of 1500 chapters, ${page.length} letters each"
        val cwd = File(System.getProperty("user.dir") ?: ".")
        File(if (cwd.name == "app") cwd else File(cwd, "app"), "build/pictures").apply { mkdirs() }.resolve("content_speed.txt").writeText(line)
        assertTrue(all < 120_000)
    }
}
