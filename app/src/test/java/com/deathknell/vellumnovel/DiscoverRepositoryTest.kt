package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.TastePrefs
import com.deathknell.vellumnovel.data.network.BrowserCheckRequiredException
import com.deathknell.vellumnovel.data.sources.DiscoverPage
import com.deathknell.vellumnovel.data.sources.DiscoverQuery
import com.deathknell.vellumnovel.data.sources.NovelSource
import com.deathknell.vellumnovel.data.sources.RemoteNovelDetails
import com.deathknell.vellumnovel.data.sources.SourceMeta
import com.deathknell.vellumnovel.data.taste.DiscoverPicker
import com.deathknell.vellumnovel.data.taste.DiscoverRepository
import com.deathknell.vellumnovel.data.taste.DropReason
import com.deathknell.vellumnovel.data.taste.FoundNovel
import com.deathknell.vellumnovel.data.taste.KnownNovels
import com.deathknell.vellumnovel.data.taste.ProblemKind
import com.deathknell.vellumnovel.data.taste.ReadTitleMatcher
import com.deathknell.vellumnovel.data.taste.RequestKind
import com.deathknell.vellumnovel.data.taste.ResultFilters
import com.deathknell.vellumnovel.data.taste.ResultSort
import com.deathknell.vellumnovel.data.taste.ResultsRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.UnknownHostException
import java.util.Collections

class DiscoverRepositoryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var clock = 1_800_000_000_000L
    private val taste = TastePrefs()

    @After
    fun stop() = scope.cancel()

    private class FakeSite(id: String, var pages: Map<Int, List<NovelEntity>> = emptyMap(), var error: Exception? = null) : NovelSource {
        override val meta = SourceMeta(id, id, id, id, "", healthCheckUrl = "", webUrl = "https://$id.example")
        val asked: MutableList<Any> = Collections.synchronizedList(mutableListOf())
        override suspend fun browse(page: Int) = pages[page].orEmpty()
        override suspend fun discover(query: DiscoverQuery): DiscoverPage {
            asked += query
            error?.let { throw it }
            return DiscoverPage(pages[query.page].orEmpty(), setOf("completed"))
        }
        override suspend fun search(query: String, page: Int): List<NovelEntity> {
            asked += query
            error?.let { throw it }
            return pages[page].orEmpty()
        }
        override suspend fun loadDetails(novel: NovelEntity) = RemoteNovelDetails(novel, emptyList())
        override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity) = ""
    }

    private fun novel(site: String, id: Int, title: String = "Novel $site $id", tags: String = "Male Lead,Horror,LitRPG", rating: Float = 4.5f, status: String = "Completed", chapters: Int = 200) =
        NovelEntity(id = "${site}_$id", sourceId = site, externalId = "$id", title = title, tagsCsv = tags, status = status, totalChapters = chapters, rating = rating)

    private fun repo(vararg sites: NovelSource) = DiscoverRepository({ sites.toList() }, tmp.root.resolve("discover"), scope) { clock }

    private fun until(what: String, check: () -> Boolean) = runBlocking {
        withTimeout(5_000) { while (!check()) delay(5) }
        assertTrue(what, check())
    }

    @Test
    fun picksAreRememberedAndNotAskedAgainTheSameDay() {
        val rr = FakeSite("royalroad", mapOf(1 to listOf(novel("royalroad", 1), novel("royalroad", 2))))
        val sh = FakeSite("scribblehub", error = UnknownHostException())
        val first = repo(rr, sh)
        first.openPicks(taste)
        until("picks arrive") { first.picks.value.let { it.savedAt > 0 && !it.loading } }
        assertEquals(2, first.picks.value.found.size)
        assertEquals(ProblemKind.OFFLINE, first.picks.value.problems.single().kind)
        assertEquals("two questions a site", 2, rr.asked.size)

        clock += 3_600_000L
        val again = repo(rr, sh)
        again.openPicks(taste)
        until("picks come from the phone") { again.picks.value.ready }
        Thread.sleep(80)
        assertEquals(2, again.picks.value.found.size)
        assertEquals("nothing asked again", 2, rr.asked.size)

        again.openPicks(taste.copy(likedTags = listOf("time loop")))
        until("other wishes ask again") { rr.asked.size == 4 && !again.picks.value.loading }
    }

    @Test
    fun aFailedRefreshKeepsTheLastPicks() {
        val rr = FakeSite("royalroad", mapOf(1 to listOf(novel("royalroad", 1))))
        val r = repo(rr)
        r.openPicks(taste)
        until("first") { r.picks.value.savedAt > 0 && !r.picks.value.loading }
        val at = r.picks.value.savedAt
        clock += 48 * 3_600_000L
        rr.error = BrowserCheckRequiredException("https://api.example/x", "Royal Road")
        r.refreshPicks(taste)
        until("problem") { r.picks.value.problems.isNotEmpty() && !r.picks.value.loading }
        assertEquals(1, r.picks.value.found.size)
        assertEquals("the age stays true", at, r.picks.value.savedAt)
        assertEquals(ProblemKind.CHECK, r.picks.value.problems.single().kind)
        assertEquals("Royal Road", r.picks.value.problems.single().siteName)
    }

    @Test
    fun searchAsksEverySiteOnceAndOneFailureHidesNothing() {
        val rr = FakeSite("royalroad", mapOf(1 to (1..8).map { novel("royalroad", it) }, 2 to listOf(novel("royalroad", 9))))
        val wn = FakeSite("webnovel", error = BrowserCheckRequiredException("https://w.example/s", "WebNovel"))
        val own = FakeSite("ext_mine", mapOf(1 to listOf(novel("ext_mine", 1))))
        val feed = FakeSite("rss_serial")
        val r = repo(rr, wn, own, feed)
        r.open(ResultsRequest(RequestKind.SEARCH, "glass", "glass"), taste)
        until("answers") { r.results.value?.isLoading == false }
        val s = r.results.value!!
        assertEquals(9, s.found.size)
        assertEquals("webnovel", s.problems.single().sourceId)
        assertTrue("feeds are not searched", feed.asked.isEmpty())

        r.loadMore(taste)
        until("next page") { r.results.value!!.found.size == 10 && !r.results.value!!.isLoading }
        assertEquals("the failed site is left alone", 1, wn.asked.size)
        assertFalse(r.results.value!!.hasMore)

        r.setFilters(ResultFilters(sites = setOf("ext_mine")), taste)
        assertEquals("choosing a site asks nothing", 2, rr.asked.size)
        val shown = DiscoverPicker.arrange(r.results.value!!.found, r.results.value!!.request, taste, KnownNovels())
        assertEquals(listOf("ext_mine_1"), shown.novels.map { it.novel.id })

        wn.error = null
        wn.pages = mapOf(1 to listOf(novel("webnovel", 1)))
        r.refreshResults(taste, only = "webnovel")
        until("site back after its check") { r.results.value!!.problems.isEmpty() && !r.results.value!!.isLoading }
        assertEquals("only that site was asked", 2, rr.asked.size)
        assertEquals(11, r.results.value!!.found.size)
    }

    @Test
    fun aListComesFromMemoryAndEndsWhenItRepeats() {
        val rr = FakeSite("royalroad", mapOf(1 to listOf(novel("royalroad", 1)), 2 to listOf(novel("royalroad", 1))))
        val r = repo(rr)
        val ask = ResultsRequest(RequestKind.BROWSE, "Horror", filters = ResultFilters(withTags = listOf("horror"), sort = ResultSort.POPULAR))
        r.open(ask, taste)
        until("list") { r.results.value!!.found.size == 1 && !r.results.value!!.isLoading }
        r.loadMore(taste)
        until("end") { !r.results.value!!.hasMore }
        r.close()
        assertNull(r.results.value)
        r.open(ask, taste)
        until("from memory") { r.results.value!!.found.size == 1 && !r.results.value!!.isLoading }
        assertEquals(2, rr.asked.size)
        r.setFilters(ask.filters.copy(minChapters = 100), taste)
        until("another question") { rr.asked.size == 3 }
    }

    @Test
    fun picksLeaveOutWhatIsKnownAndFindGems() {
        val found = buildList {
            repeat(20) { add(FoundNovel(novel("royalroad", it, tags = "Male Lead,Horror", rating = 4.9f), rank = it + 1)) }
            add(FoundNovel(novel("scribblehub", 50, "Quiet Gem", "Male Protagonist,Psychological,Time Loop", 4.6f), rank = 33))
            add(FoundNovel(novel("scribblehub", 51, "Seen Before [Completed]"), rank = 34))
            add(FoundNovel(novel("scribblehub", 52, "On My Shelf"), rank = 35))
            add(FoundNovel(novel("scribblehub", 53, "Still Going", status = "Ongoing"), rank = 36))
            add(FoundNovel(novel("webnovel", 54, "Grown Up"), mature = true, applied = setOf("completed"), rank = 1))
        }
        val known = KnownNovels(setOf(ReadTitleMatcher.keyOf("Seen Before")), emptySet(), setOf(ReadTitleMatcher.keyOf("On My Shelf")), hideNsfw = true)
        val p = DiscoverPicker.picks(found, taste, known)
        assertEquals(listOf("Quiet Gem"), p.gems.map { it.novel.title })
        assertTrue(p.forYou.none { it.novel.title in setOf("Quiet Gem", "Seen Before [Completed]", "On My Shelf", "Still Going", "Grown Up") })
        assertEquals(
            mapOf(DropReason.ALREADY_READ to 1, DropReason.IN_LIBRARY to 1, DropReason.NOT_COMPLETED to 1, DropReason.NSFW to 1), p.leftOut
        )
        assertEquals(21, p.fitting)
        assertEquals("one just marked stays for its undo", 1, DiscoverPicker.picks(found, taste, known, keep = setOf("scribblehub_51")).gems.count { it.novel.title.startsWith("Seen") })
    }

    @Test
    fun aStandInStatusIsNoAnswer() {
        assertNull(FoundNovel(novel("webnovel", 1, status = "Ongoing")).completed)
        assertEquals(true, FoundNovel(novel("webnovel", 1, status = "Ongoing"), applied = setOf("completed")).completed)
        assertEquals(false, FoundNovel(novel("royalroad", 1, status = "Ongoing")).completed)
        assertEquals(false, FoundNovel(novel("royalroad", 1, status = "Hiatus")).completed)
        assertNull(FoundNovel(novel("rss_serial", 1, status = "Completed")).completed)
    }

    @Test
    fun tagPairsNeedBothAndSearchPutsTheTitleFirst() {
        val found = listOf(
            FoundNovel(novel("royalroad", 1, "Both", "Horror,GameLit,Dungeon"), rank = 3),
            FoundNovel(novel("royalroad", 2, "One", "Horror,Romance,Drama"), rank = 1),
            FoundNovel(novel("webnovel", 3, "Few tags", "Horror"), rank = 2)
        )
        val ask = ResultsRequest(RequestKind.BROWSE, "Horror + system", filters = ResultFilters(withTags = listOf("horror", "system")))
        val a = DiscoverPicker.arrange(found, ask, taste, KnownNovels())
        assertEquals(listOf("Both", "Few tags"), a.novels.map { it.novel.title })
        assertEquals(listOf(DiscoverPicker.NOTE_TAGS), a.novels[1].verdict.notes)

        val titles = listOf("Tower of Glass and Rain", "The Glass Tower: Ashes", "Garden", "The Glass Tower [Completed]")
        val s = DiscoverPicker.arrange(
            titles.mapIndexed { i, t -> FoundNovel(novel("royalroad", i, t), rank = i) },
            ResultsRequest(RequestKind.SEARCH, "glass tower", "glass tower"), taste, KnownNovels(readKeys = setOf("glass tower"))
        )
        assertEquals(listOf(titles[3], titles[1], titles[0], titles[2]), s.novels.map { it.novel.title })
        assertTrue("a search never hides a read novel, it says so", s.novels[0].alreadyRead)
    }

    @Test
    fun ages() {
        val now = 1_800_000_000_000L
        assertEquals("Just now", DiscoverPicker.ageText(now - 60_000, now))
        assertEquals("1 hour ago", DiscoverPicker.ageText(now - 3_700_000, now))
        assertEquals("Yesterday", DiscoverPicker.ageText(now - 30 * 3_600_000L, now))
        assertEquals("3 days ago", DiscoverPicker.ageText(now - 80 * 3_600_000L, now))
    }
}
