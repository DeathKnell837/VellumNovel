package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.media.MediaItem
import com.deathknell.vellumnovel.data.media.MediaPart
import com.deathknell.vellumnovel.data.media.MediaPicks
import com.deathknell.vellumnovel.data.media.MediaSection
import com.deathknell.vellumnovel.data.media.MediaStore
import com.deathknell.vellumnovel.data.plugins.PluginVersion
import com.deathknell.vellumnovel.data.sources.NovelPicks
import com.deathknell.vellumnovel.data.sources.PickTest
import com.deathknell.vellumnovel.data.sources.PostedDates
import com.deathknell.vellumnovel.data.work.ChapterNotices
import com.deathknell.vellumnovel.data.work.NewChapters
import com.deathknell.vellumnovel.ui.screens.media.fitsPart
import com.deathknell.vellumnovel.ui.screens.media.keepChoices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant
import java.time.ZoneOffset

/** The order of the recommended sources, dates, versions, and the lists of chapters and episodes. */
class RecommendedTest {
    @get:Rule val tmp = TemporaryFolder()

    private val now = Instant.parse("2027-01-02T12:00:00Z").toEpochMilli()
    private val day = 86_400_000L
    private fun ok(ms: Long, daysOld: Int) = PickTest(true, ms, now - daysOld * day - 1000, at = now)

    @Test fun aPluginJustAddedAsksForNoUpdate() {
        // The list counts by day, the plugin itself by number. That is no update.
        assertFalse(PluginVersion.isUpdate("2026-12-23", "", "1.0.4"))
        assertFalse(PluginVersion.isUpdate("2026-12-23", "2026-12-23", "1.0.4"))
        assertTrue(PluginVersion.isUpdate("2026-12-30", "2026-12-23", "1.0.4"))
        assertTrue(PluginVersion.isUpdate("1.0.5", "", "1.0.4"))
        assertFalse(PluginVersion.isUpdate("1.0.4", "1.0.4", "1.0.4"))
        assertTrue(PluginVersion.isDate("20261223") && !PluginVersion.isDate("2.5.3"))
    }

    @Test fun newestBiggestAndFastestTogetherDecide() {
        val all = NovelPicks.ALL
        val good = all.associate { it.id to ok(900, 0) }
        assertEquals("royalroad", NovelPicks.inOrder(all, good, now).first().id)
        // One that is slow and has nothing new falls back.
        assertEquals("scribblehub", NovelPicks.inOrder(all, good + ("royalroad" to ok(9000, 50)), now).first().id)
        // One that doesn't work is last, whatever its size.
        assertEquals("royalroad", NovelPicks.inOrder(all, good + ("royalroad" to PickTest(false, problem = "The site is down", at = now)), now).last().id)
        assertEquals(all.size, NovelPicks.inOrder(all, emptyMap(), now).size)
    }

    @Test fun eachSaysWhy() {
        assertEquals("Fast, updated today", NovelPicks.reason(ok(900, 0), now))
        assertEquals("Normal speed, updated yesterday", NovelPicks.reason(ok(3000, 1), now))
        assertEquals("Slow, updated 9 days ago", NovelPicks.reason(ok(8000, 9), now))
        assertEquals("Fast", NovelPicks.reason(PickTest(true, 100), now))
        assertEquals("Not tested yet", NovelPicks.reason(null, now))
        assertEquals("157,000 stories, 54 million visits a month", NovelPicks.numbers(NovelPicks.ALL.first { it.id == "royalroad" }))
    }

    @Test fun comicsAndWatchOrderTheSameWay() {
        val watch = MediaPicks.of(MediaSection.WATCH)
        val comics = MediaPicks.of(MediaSection.COMICS)
        assertEquals(MediaPicks.ALL.size, watch.size + comics.size)
        assertEquals("all ids are their own", MediaPicks.ALL.size, MediaPicks.ALL.map { it.id }.toSet().size)
        assertEquals("gundam", MediaPicks.inOrder(watch, mapOf("gundam" to ok(500, 0)), now).first().id)
        assertEquals("gundam", MediaPicks.inOrder(watch, mapOf("gundam" to PickTest(false, at = now)), now).last().id)
        assertTrue(MediaPicks.same(comics[0], comics[0].copy(id = "theirs", url = comics[0].url + "/")))
        assertFalse(MediaPicks.same(watch[0], watch[1]))
    }

    @Test fun datesAreReadTheWaySitesWriteThem() {
        fun at(s: String) = PostedDates.read(s, now, ZoneOffset.UTC)
        assertEquals(now - 2 * 3_600_000L, at("2 hours ago"))
        assertEquals(now - 7 * day, at("a week ago"))
        assertEquals(Instant.parse("2026-12-31T00:00:00Z").toEpochMilli(), at("2026-12-31"))
        assertEquals(Instant.parse("2026-12-31T10:20:00Z").toEpochMilli(), at("2026-12-31T10:20:00Z"))
        assertEquals(Instant.parse("2026-12-30T00:00:00Z").toEpochMilli(), at("Dec 30, 2026"))
        assertEquals(Instant.parse("2026-12-30T15:05:00Z").toEpochMilli(), at("Dec 30, 2026 03:05 PM"))
        assertEquals(0L, at("Chapter 12")); assertEquals(0L, at("2031-01-01")); assertEquals(0L, PostedDates.read(null))
    }

    @Test fun findingAndKeepingParts() {
        val list = (1..120).map { MediaPart("c$it", "Chapter $it", it - 1) }
        assertEquals(listOf("c12"), list.filter { fitsPart(it, "12") }.map { it.id })
        assertEquals(120, list.count { fitsPart(it, " ") })
        assertTrue(fitsPart(MediaPart("x", "Ch. 012 The Door", 40), "12") && fitsPart(MediaPart("x", "The Door", 40), "door"))
        val choices = keepChoices(list, from = 10, finished = (1..10).mapTo(HashSet()) { "c$it" }, have = setOf("c11"), word = "chapter")
        assertEquals(listOf("The next 5 chapters", "The next 20 chapters", "All that are not finished", "All the rest"), choices.map { it.title })
        assertEquals("c12", choices[0].parts.first().id)
        assertEquals(109, choices[2].parts.size)
        assertEquals(listOf("All 3 episodes"), keepChoices(list.take(3), 0, emptySet(), emptySet(), "episode").map { it.title })
    }

    @Test fun finishedIsMarkedAtTheEndAndCanBeTakenBack() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val store = MediaStore(tmp.newFile("s.json").apply { delete() }, scope)
            val film = MediaItem("s", "f", "Harbor", "movie"); val comic = MediaItem("s", "c", "Road", "manga")
            store.record(film, MediaPart("p", "Play", 0), 500, 1000)
            assertTrue(store.state.value.finished[film.key].isNullOrEmpty())
            store.record(film, MediaPart("p", "Play", 0), 950, 1000)
            assertEquals(setOf("p"), store.state.value.finished[film.key])
            store.record(comic, MediaPart("e1", "Chapter 1", 0), 9, 10)
            assertEquals(setOf("e1"), store.state.value.finished[comic.key])
            store.finish(comic.key, setOf("e1"), false)
            assertTrue(store.state.value.finished[comic.key].isNullOrEmpty())
        } finally { scope.cancel() }
    }

    @Test fun noticesSayWhatIsNew() {
        fun n(title: String, count: Int, media: Boolean, video: Boolean) = NewChapters(title, title, count, false, isMedia = media, isVideo = video)
        assertEquals("1 new episode", ChapterNotices.compose(listOf(n("Show", 1, true, true)), true)!!.text)
        assertEquals("2 shows have new episodes", ChapterNotices.compose(listOf(n("A", 1, true, true), n("B", 2, true, true)), true)!!.title)
        assertEquals("18+ ones stay out of it", "1 new episode", ChapterNotices.compose(listOf(n("A", 1, true, true), n("B", 2, true, true).copy(isNsfw = true)), true)!!.text)
        assertEquals("2 titles have something new", ChapterNotices.compose(listOf(n("A", 1, false, false), n("B", 2, true, true)), true)!!.title)
    }
}
