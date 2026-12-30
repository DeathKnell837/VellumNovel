package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.extensions.DynamicJsonSource
import com.deathknell.vellumnovel.data.extensions.ExtensionPresets
import com.deathknell.vellumnovel.data.local.SourceHealthDao
import com.deathknell.vellumnovel.data.local.SourceHealthEntity
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.sources.SourceTrial
import com.deathknell.vellumnovel.data.sources.SourceTrial.Step
import com.deathknell.vellumnovel.ui.screens.more.SourceStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceTrialTest {
    private val list = """<div class="page-item-detail"><div class="post-title"><h3><a href="https://s.example/novel/one/">One</a></h3></div></div>"""
    private val chapterRow = """<li class="wp-manga-chapter"><a href="https://s.example/novel/one/chapter-1/">Chapter 1</a></li>"""
    private val words = "The rain kept falling on the old town. ".repeat(12)

    private fun trial(book: FakeSite.Answer, later: FakeSite.Answer = FakeSite.Answer(404), chapter: FakeSite.Answer = FakeSite.Answer(404), front: FakeSite.Answer = FakeSite.Answer(200, list)): SourceTrial {
        val site = FakeSite { url ->
            when {
                url.endsWith("/ajax/chapters/") -> later
                "chapter-1" in url -> chapter
                url.endsWith("/novel/one/") -> book
                else -> front
            }
        }
        return runBlocking { SourceTrial.run(DynamicJsonSource(ExtensionPresets.madaraPreset("S", "https://s.example"), site.client)) }
    }

    private val good = FakeSite.Answer(200, """<div class="reading-content"><div class="text-left"><p>$words</p></div></div>""")

    @Test
    fun everythingWorksOnlyWhenAChapterHasText() {
        val book = FakeSite.Answer(200, "<h1>One</h1><ul>$chapterRow</ul>")
        assertTrue(trial(book, chapter = good).works)
        assertEquals(Step.TEXT, trial(book, chapter = FakeSite.Answer(200, "<p>Log in</p>")).failedAt)
        assertEquals(Step.TEXT, trial(book, chapter = FakeSite.Answer(403)).failedAt)
    }

    @Test
    fun saysWhichPartFailed() {
        assertEquals(Step.LIST, trial(good, front = FakeSite.Answer(200, "<p>nothing</p>")).failedAt)
        assertEquals(Step.BOOK, trial(FakeSite.Answer(500)).failedAt)
        val none = trial(FakeSite.Answer(200, "<h1>One</h1>"))
        assertEquals(Step.CHAPTERS, none.failedAt)
        assertEquals("The novels show up, but the app can't find their chapters.", none.inWords())
    }

    /** Many WordPress novel sites send the chapter list after the page. */
    @Test
    fun findsChaptersThatLoadAfterThePage() {
        val book = FakeSite.Answer(200, """<h1>One</h1><div id="manga-chapters-holder" data-id="4"></div>""")
        val got = trial(book, later = FakeSite.Answer(200, "<ul>$chapterRow</ul>"), chapter = good)
        assertTrue(got.works)
        assertEquals(1, got.chapters)
    }

    /** NovelCodex's own words. Its chapters are buttons that mark progress. */
    @Test
    fun aTrackingSiteIsNotCalledWorking() {
        val note = "Update your progress by selecting one of the chapters below. The chapter list is for tracking purposes only."
        val got = trial(FakeSite.Answer(200, "<h1>One</h1><i>$note</i><button>Chapter 1</button>"))
        assertTrue(got.trackingOnly)
        assertFalse(got.works)
        assertTrue(SourceTrial.saysItOnlyTracks("Our platform does not host novel chapters and cannot be used to read novels."))
        assertFalse(SourceTrial.saysItOnlyTracks("The host did not read novels, only tracks in the snow."))
    }

    @Test
    fun aHumanCheckKeepsItsPage() {
        val got = trial(FakeSite.Answer(200, "<ul>$chapterRow</ul>"), chapter = FakeSite.Answer(humanCheck = true))
        assertEquals("https://s.example/novel/one/chapter-1/", PlainError.siteCheck(got.error)?.targetUrl)
        assertEquals("Browser check", got.healthError("Browser check"))
    }

    private class Rows : SourceHealthDao {
        val rows = HashMap<String, SourceHealthEntity>()
        override fun observeAll(): Flow<List<SourceHealthEntity>> = flowOf(rows.values.toList())
        override suspend fun getById(sourceId: String) = rows[sourceId]
        override suspend fun upsert(health: SourceHealthEntity) { rows[health.sourceId] = health }
        override suspend fun upsertAll(items: List<SourceHealthEntity>) = items.forEach { upsert(it) }
    }

    @Test
    fun aListThatLoadsDoesNotUndoTheAnswer() = runBlocking {
        val dao = Rows()
        val client = ResilientHttpClient(dao)
        fun shown() = SourceStatus.of(dao.rows["ext_a"], true, System.currentTimeMillis()).text
        client.recordHealth("ext_a", "A", true, 100, null)
        assertEquals("Not tried yet", shown())
        client.recordHealth("ext_a", "A", false, 100, SourceTrial.TRACKING, tried = true)
        assertEquals("Tracking only", shown())
        client.recordHealth("ext_a", "A", true, 100, null)
        assertEquals("Tracking only", shown())
        client.recordHealth("ext_a", "A", false, 100, SourceTrial.MARK + "TEXT", tried = true)
        assertEquals("Chapters don't open", shown())
        client.recordHealth("ext_a", "A", true, 100, null, tried = true)
        assertEquals("Works", shown())
    }
}
