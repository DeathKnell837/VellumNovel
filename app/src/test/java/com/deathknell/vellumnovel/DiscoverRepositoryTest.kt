package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.TaggedNovel
import com.deathknell.vellumnovel.data.local.TastePrefs
import com.deathknell.vellumnovel.data.network.BrowserCheckRequiredException
import com.deathknell.vellumnovel.data.network.OfflineException
import com.deathknell.vellumnovel.data.sources.DiscoverPage
import com.deathknell.vellumnovel.data.sources.DiscoverQuery
import com.deathknell.vellumnovel.data.sources.NovelSource
import com.deathknell.vellumnovel.data.sources.Pins
import com.deathknell.vellumnovel.data.sources.RemoteNovelDetails
import com.deathknell.vellumnovel.data.sources.SourceMeta
import com.deathknell.vellumnovel.data.taste.DiscoverPicker
import com.deathknell.vellumnovel.data.taste.DiscoverRepository
import com.deathknell.vellumnovel.data.taste.DropReason
import com.deathknell.vellumnovel.data.taste.FoundNovel
import com.deathknell.vellumnovel.data.taste.KnownNovels
import com.deathknell.vellumnovel.data.taste.PicksState
import com.deathknell.vellumnovel.data.taste.ProblemKind
import com.deathknell.vellumnovel.data.taste.ResultsRequest
import com.deathknell.vellumnovel.data.taste.SeenTags
import com.deathknell.vellumnovel.data.taste.TitleIndex
import com.deathknell.vellumnovel.data.taste.Way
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
import java.util.Collections

class DiscoverRepositoryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var clock = 1_800_000_000_000L
    private val taste = TastePrefs()

    @After
    fun stop() = scope.cancel()

    private class FakeSite(id: String, var pages: Map<Int, List<NovelEntity>> = emptyMap(), var error: Exception? = null, val waits: Long = 0L) : NovelSource {
        override val meta = SourceMeta(id, id, id, id, "", healthCheckUrl = "", webUrl = "https://$id.example")
        val asked: MutableList<Any> = Collections.synchronizedList(mutableListOf())
        override suspend fun browse(page: Int) = pages[page].orEmpty()
        override suspend fun discover(query: DiscoverQuery): DiscoverPage {
            asked += query
            if (waits > 0) delay(waits)
            error?.let { throw it }
            return DiscoverPage(pages[query.page].orEmpty(), setOf("completed"))
        }
        override suspend fun search(query: String, page: Int): List<NovelEntity> {
            asked += query
            if (waits > 0) delay(waits)
            error?.let { throw it }
            return pages[page].orEmpty()
        }
        override suspend fun loadDetails(novel: NovelEntity) = RemoteNovelDetails(novel, emptyList())
        override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity) = ""
    }

    private fun novel(site: String, id: Int, title: String = "Novel $site $id", tags: String = "Male Lead,Horror,LitRPG", rating: Float = 4.5f, status: String = "Completed", chapters: Int = 200) =
        NovelEntity(id = "${site}_$id", sourceId = site, externalId = "$id", title = title, tagsCsv = tags, status = status, totalChapters = chapters, rating = rating)

    private fun repo(vararg sites: NovelSource, timeout: Long = 40_000L) =
        DiscoverRepository({ sites.toList() }, tmp.root.resolve("discover"), scope, siteTimeout = timeout) { clock }

    private fun until(what: String, check: () -> Boolean) = runBlocking {
        withTimeout(5_000) { while (!check()) delay(5) }
        assertTrue(what, check())
    }

    private fun search(words: String) = ResultsRequest(Way.SEARCH, words)
    private val DiscoverRepository.quiet get() = results.value?.isLoading == false

    @Test
    fun picksAreRememberedAndNotAskedAgainTheSameDay() {
        val rr = FakeSite("royalroad", mapOf(1 to listOf(novel("royalroad", 1), novel("royalroad", 2))))
        val sh = FakeSite("scribblehub", error = OfflineException())
        val first = repo(rr, sh)
        first.openPicks(taste)
        until("picks arrive") { first.picks.value.let { it.savedAt > 0 && it.loading.isEmpty() } }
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
        until("other wishes ask again") { rr.asked.size == 4 && again.picks.value.loading.isEmpty() }
    }

    @Test
    fun aFailedRefreshKeepsTheLastPicks() {
        val rr = FakeSite("royalroad", mapOf(1 to listOf(novel("royalroad", 1))))
        val r = repo(rr)
        r.openPicks(taste)
        until("first") { r.picks.value.savedAt > 0 && r.picks.value.loading.isEmpty() }
        val at = r.picks.value.savedAt
        clock += 48 * 3_600_000L
        rr.error = BrowserCheckRequiredException("https://api.example/x", "Royal Road")
        r.refreshPicks(taste)
        until("problem") { r.picks.value.problems.isNotEmpty() && r.picks.value.loading.isEmpty() }
        assertEquals(1, r.picks.value.found.size)
        assertEquals("the age stays true", at, r.picks.value.savedAt)
        assertEquals(ProblemKind.CHECK, r.picks.value.problems.single().kind)
        assertEquals("Royal Road", r.picks.value.problems.single().siteName)
        assertEquals("https://api.example/x", r.picks.value.problems.single().url)
    }

    @Test
    fun searchAsksEverySiteOnceAndOneFailureHidesNothing() {
        val rr = FakeSite("royalroad", mapOf(1 to (1..8).map { novel("royalroad", it) }, 2 to listOf(novel("royalroad", 9))))
        val sh = FakeSite("scribblehub", error = BrowserCheckRequiredException("https://s.example/s", "Scribble Hub"))
        val own = FakeSite("ext_mine", mapOf(1 to listOf(novel("ext_mine", 1))))
        val feed = FakeSite("rss_serial")
        val r = repo(rr, sh, own, feed)
        r.open(search("glass"), taste)
        until("answers") { r.quiet }
        val s = r.results.value!!
        assertEquals(9, s.found.size)
        assertEquals("scribblehub", s.problems.single().sourceId)
        assertTrue("feeds are not searched", feed.asked.isEmpty())

        r.loadMore(taste)
        until("next page") { r.results.value!!.found.size == 10 && r.quiet }
        assertEquals("the failed site is left alone", 1, sh.asked.size)
        assertFalse(r.results.value!!.hasMore)

        r.showOnly(setOf("ext_mine"))
        assertEquals("choosing a site asks nothing", 2, rr.asked.size)
        val shown = DiscoverPicker.arrange(r.results.value!!.found, r.results.value!!.request, taste, KnownNovels())
        assertEquals(listOf("ext_mine_1"), shown.novels.map { it.novel.id })
        assertEquals("the other sites' counts stay", mapOf("royalroad" to 9, "ext_mine" to 1), shown.perSite)

        sh.error = null
        sh.pages = mapOf(1 to listOf(novel("scribblehub", 1)))
        r.refreshResults(taste, only = setOf("scribblehub"))
        until("site back after its check") { r.results.value!!.problems.isEmpty() && r.quiet }
        assertEquals("only that site was asked", 2, rr.asked.size)
        assertEquals(11, r.results.value!!.found.size)
    }

    @Test
    fun aSlowSiteBlocksNobodyAndIsNamedInTheEnd() {
        val rr = FakeSite("royalroad", mapOf(1 to listOf(novel("royalroad", 1))))
        val slow = FakeSite("scribblehub", waits = 60_000L)
        val r = repo(rr, slow, timeout = 400L)
        r.open(search("glass"), taste)
        until("the quick site shows at once") { r.results.value!!.found.size == 1 }
        assertEquals("and the slow one is still being asked", setOf("scribblehub"), r.results.value!!.loading)
        until("then it gives up") { r.quiet }
        assertEquals("Scribble Hub", r.results.value!!.problems.single().siteName)
        assertEquals(ProblemKind.OTHER, r.results.value!!.problems.single().kind)
    }

    @Test
    fun aListComesFromMemoryAndEndsWhenItRepeats() {
        val rr = FakeSite("royalroad", mapOf(1 to listOf(novel("royalroad", 1)), 2 to listOf(novel("royalroad", 1))))
        val r = repo(rr)
        val ask = ResultsRequest(Way.TAG, "horror")
        r.open(ask, taste)
        until("list") { r.results.value!!.found.size == 1 && r.quiet }
        assertEquals(listOf("horror"), (rr.asked.single() as DiscoverQuery).anyTags)
        r.loadMore(taste)
        until("end") { !r.results.value!!.hasMore }
        r.close()
        assertNull(r.results.value)
        r.open(ask, taste)
        until("from memory") { r.results.value!!.found.size == 1 && r.quiet }
        assertEquals(2, rr.asked.size)
        r.open(ask, taste.copy(minChapters = 100))
        until("another question") { rr.asked.size == 3 }
        r.open(ResultsRequest(Way.FINISHED), taste)
        until("finished novels") { rr.asked.size == 4 && r.quiet }
        assertTrue((rr.asked.last() as DiscoverQuery).completedOnly)
    }

    @Test
    fun theNextPageNeverMovesWhatIsThere() {
        val rr = FakeSite("royalroad", mapOf(1 to (1..8).map { novel("royalroad", it) }, 2 to (11..18).map { novel("royalroad", it) }))
        val sh = FakeSite("scribblehub", mapOf(1 to (1..9).map { novel("scribblehub", it) }, 2 to (11..19).map { novel("scribblehub", it, rating = 5f) }))
        val r = repo(rr, sh)
        for (ask in listOf(ResultsRequest(Way.POPULAR), ResultsRequest(Way.TAG, "horror"), search("novel scribblehub 15"))) {
            r.open(ask, taste)
            until("first page") { r.results.value!!.found.size == 17 && r.quiet }
            val before = DiscoverPicker.arrange(r.results.value!!.found, ask, taste, KnownNovels()).novels.map { it.novel.id }
            val seen = if (ask.way == Way.SEARCH) before else emptyList()
            r.loadMore(taste)
            until("second page") { r.results.value!!.found.size > 20 && r.quiet }
            val after = DiscoverPicker.arrange(r.results.value!!.found, ask, taste, KnownNovels(), seen = seen).novels.map { it.novel.id }
            assertEquals(ask.way.name, before, after.take(before.size))
        }
    }

    @Test
    fun forYouLeavesOutWhatIsKnown() {
        val found = listOf(
            FoundNovel(novel("royalroad", 1, "Plain One", tags = "Male Lead,Horror", rating = 4.9f), rank = 1),
            FoundNovel(novel("scribblehub", 50, "Quiet Gem", "Male Protagonist,Psychological,Time Loop", 4.6f), rank = 33),
            FoundNovel(novel("scribblehub", 51, "Seen Before [Completed]"), rank = 34),
            FoundNovel(novel("scribblehub", 52, "On My Shelf"), rank = 35),
            FoundNovel(novel("scribblehub", 53, "Still Going", status = "Ongoing"), rank = 36),
            FoundNovel(novel("webnovel", 54, "Grown Up"), mature = true, applied = setOf("completed"), rank = 1)
        )
        val wishes = TastePrefs(completedOnly = true, hideInLibrary = true, likedTags = listOf("psychological", "time loop", "horror"))
        val known = KnownNovels(TitleIndex(listOf("Seen Before")), emptySet(), TitleIndex(listOf("On My Shelf")), hideNsfw = true)
        val p = DiscoverPicker.forYou(found, wishes, known)
        assertEquals(listOf("Quiet Gem", "Plain One"), p.novels.map { it.novel.title })
        assertEquals(
            mapOf(DropReason.ALREADY_READ to 1, DropReason.IN_LIBRARY to 1, DropReason.NOT_COMPLETED to 1, DropReason.NSFW to 1), p.leftOut
        )
        assertEquals(3, p.leftOutByTaste)
        assertTrue("one just marked stays for its undo", DiscoverPicker.forYou(found, wishes, known, keep = setOf("scribblehub_51")).novels.any { it.novel.title.startsWith("Seen") })

        val open = DiscoverPicker.forYou(found, TastePrefs(), KnownNovels(library = TitleIndex(listOf("On My Shelf"))))
        assertEquals("a new person sees everything", 6, open.novels.size)
        assertTrue(open.novels.single { it.novel.title == "On My Shelf" }.inLibrary)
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
    fun aTagHasToBeThereAndSearchPutsTheTitleFirst() {
        val found = listOf(
            FoundNovel(novel("royalroad", 1, "Has it", "Xianxia,Grimdark,Dungeon"), rank = 3),
            FoundNovel(novel("royalroad", 2, "Not at all", "Xianxia,Romance,Drama"), rank = 1),
            FoundNovel(novel("webnovel", 3, "Few tags", "Xianxia"), rank = 2)
        )
        val a = DiscoverPicker.arrange(found, ResultsRequest(Way.TAG, "dark cultivation"), taste, KnownNovels())
        assertEquals(listOf("Has it", "Few tags"), a.novels.map { it.novel.title })
        assertEquals(listOf(DiscoverPicker.NOTE_TAGS), a.novels[1].verdict.notes)

        val titles = listOf("Tower of Glass and Rain", "The Glass Tower: Ashes", "Garden", "The Glass Tower [Completed]")
        val strict = TastePrefs(completedOnly = true, minChapters = 5000)
        val s = DiscoverPicker.arrange(
            titles.mapIndexed { i, t -> FoundNovel(novel("royalroad", i, t), rank = i) }, search("glass tower"), strict,
            KnownNovels(read = TitleIndex(listOf("glass tower")))
        )
        assertEquals(listOf(titles[3], titles[1], titles[0], titles[2]), s.novels.map { it.novel.title })
        assertTrue("a search never hides a read novel, it says so", s.novels[0].alreadyRead)
    }

    private val noYaoi = TastePrefs(avoidedTags = listOf("yaoi"), completedOnly = true, minChapters = 5000)

    @Test
    fun aSearchFollowsNeverShowAndNothingElse() {
        val found = listOf(
            FoundNovel(novel("royalroad", 1, "Glass One", "Yaoi,Romance"), rank = 1),
            FoundNovel(novel("royalroad", 2, "Glass Two", "Romance", status = "Ongoing", chapters = 3), rank = 2),
            FoundNovel(novel("ext_a", 3, "Glass One", ""), rank = 1),
            FoundNovel(novel("ext_a", 4, "Glass Four", ""), rank = 2)
        )
        val s = DiscoverPicker.arrange(found, search("glass"), noYaoi, KnownNovels())
        assertEquals("the same title without tags goes too", setOf("Glass Two", "Glass Four"), s.novels.map { it.novel.title }.toSet())
        assertEquals(2, s.leftOutByTaste)
        assertEquals(mapOf("royalroad" to 1, "ext_a" to 1), s.perSite)
        assertEquals("and one tap brings them back", 4, DiscoverPicker.arrange(found, search("glass").copy(showAll = true), noYaoi, KnownNovels()).novels.size)
    }

    @Test
    fun aNovelStaysHiddenOnceItsPageShowedTheTag() {
        val bare = listOf(FoundNovel(novel("ext_a", 7, "Quiet Rain", ""), rank = 1), FoundNovel(novel("ext_b", 8, "Quiet Rain", ""), rank = 1), FoundNovel(novel("ext_b", 9, "Quiet Snow", ""), rank = 2))
        fun ids(known: KnownNovels, wishes: TastePrefs = noYaoi, keep: Set<String> = emptySet()) =
            DiscoverPicker.arrange(bare, search("quiet"), wishes, known, keep).novels.map { it.novel.id }.toSet()
        assertEquals(3, ids(KnownNovels()).size)
        val opened = KnownNovels(seenTags = SeenTags(listOf(TaggedNovel("saved_under_another_id", "ext_a", "7", "Quiet Rain", "Yaoi, Romance"))))
        assertEquals("on its own site and on the other one", setOf("ext_b_9"), ids(opened))
        assertEquals("another tag asks anew", 3, ids(opened, TastePrefs(avoidedTags = listOf("harem"))).size)
        assertEquals("one just saved stays for its undo", setOf("ext_a_7", "ext_b_9"), ids(opened, keep = setOf("ext_a_7")))
        val list = DiscoverPicker.arrange(bare, ResultsRequest(Way.POPULAR), TastePrefs(avoidedTags = listOf("bl")), opened)
        assertEquals("lists too", listOf("ext_b_9"), list.novels.map { it.novel.id })
    }

    @Test
    fun theClosestTitleComesFirstThenPinnedSites() {
        val titles = listOf("Garden", "Glass Shadow", "The Shadow Slave Chronicles of Glass", "Shadow Slave: Another Road", "My Shadow Slave", "Shadow Slaves", "Shadow Slave")
        val found = titles.mapIndexed { i, t -> FoundNovel(novel("ext_a", i, t, ""), rank = i) } + FoundNovel(novel("ext_z", 50, "Shadow Slave (WN)", ""), rank = 9, page = 2)
        fun order(pinned: Set<String>) = DiscoverPicker.arrange(found, search("shadow slave"), taste, KnownNovels(), pinned = pinned).novels.map { it.novel.title }
        assertEquals(listOf("Shadow Slave", "Shadow Slave (WN)"), order(emptySet()).take(2))
        assertEquals("the pinned site wins between equals only", listOf("Shadow Slave (WN)", "Shadow Slave"), order(setOf("ext_z")).take(2))
        assertEquals("Garden", order(setOf("ext_z")).last())
        assertTrue(order(emptySet()).indexOf("Shadow Slave: Another Road") < order(emptySet()).indexOf("The Shadow Slave Chronicles of Glass"))
        val equal = listOf(FoundNovel(novel("royalroad", 1, "One"), rank = 1), FoundNovel(novel("webnovel", 2, "Two"), rank = 5))
        assertEquals("For you too", listOf("Two", "One"), DiscoverPicker.forYou(equal, TastePrefs(), KnownNovels(), pinned = setOf("webnovel")).novels.map { it.novel.title })
    }

    @Test
    fun rowsStayPutWhileSitesStillAnswer() {
        val early = listOf("Garden", "Shadow Play", "Rain").mapIndexed { i, t -> FoundNovel(novel("ext_a", i, t), rank = i) }
        val late = listOf("Moon", "Shadow Slave").mapIndexed { i, t -> FoundNovel(novel("ext_b", i, t, rating = 5f), rank = i) }
        val first = DiscoverPicker.arrange(early, search("shadow slave"), taste, KnownNovels()).novels.map { it.novel.id }
        val held = DiscoverPicker.arrange(early + late, search("shadow slave"), taste, KnownNovels(), seen = first)
        assertEquals(first, held.novels.map { it.novel.id }.take(3))
        assertEquals("the very title is next, not at the end", "Shadow Slave", held.novels[3].novel.title)
        assertEquals("and the page can say so", 1, held.closer)
        val sorted = DiscoverPicker.arrange(early + late, search("shadow slave"), taste, KnownNovels())
        assertEquals("Shadow Slave", sorted.novels.first().novel.title)
        assertEquals(0, sorted.closer)
        val you = DiscoverPicker.forYou(early, TastePrefs(), KnownNovels()).novels.map { it.novel.id }
        assertEquals(you, DiscoverPicker.forYou(early + late, TastePrefs(), KnownNovels(), seen = you).novels.map { it.novel.id }.take(3))
    }

    @Test
    fun aSearchTellsWhichSitesAreBusyAndWhichWait() {
        val sites = (1..8).map { FakeSite("ext_$it", mapOf(1 to listOf(novel("ext_$it", 1))), waits = 300L) }
        val bad = FakeSite("royalroad", error = OfflineException())
        val r = repo(bad, *sites.toTypedArray())
        r.open(search("glass"), taste)
        assertEquals(9, r.results.value!!.round.size)
        until("five plugins at a time") { r.results.value!!.let { it.asking.size == 5 && it.loading.size == 8 } }
        until("the end") { r.quiet }
        val s = r.results.value!!
        assertTrue(s.asking.isEmpty())
        assertEquals(1, s.problems.size)
        assertEquals("a second try is a round of its own", 9, s.round.size)
        r.refreshResults(taste, only = setOf("royalroad"))
        until("only that one") { r.results.value!!.round == setOf("royalroad") && r.quiet }
        assertEquals(8, r.results.value!!.found.size)
    }

    @Test
    fun myTasteCanBeSetAsideForOneList() {
        val found = listOf(FoundNovel(novel("royalroad", 1, "Short", chapters = 12), rank = 1), FoundNovel(novel("royalroad", 2, "Long"), rank = 2))
        val wishes = TastePrefs(minChapters = 100)
        val a = DiscoverPicker.arrange(found, ResultsRequest(Way.POPULAR), wishes, KnownNovels())
        assertEquals(listOf("Long"), a.novels.map { it.novel.title })
        assertEquals(1, a.leftOutByTaste)
        assertEquals(2, DiscoverPicker.arrange(found, ResultsRequest(Way.POPULAR, showAll = true), wishes, KnownNovels()).novels.size)
    }

    @Test
    fun pinnedSitesOnly() {
        val sites = listOf<NovelSource>(FakeSite("royalroad"), FakeSite("scribblehub"))
        var pins = Pins()
        val repo = DiscoverRepository({ sites }, tmp.root.resolve("discover"), scope, pins = { pins }) { clock }
        fun asked() = repo.results.value!!.sites.toSet()
        repo.open(ResultsRequest(Way.POPULAR), taste)
        assertEquals(setOf("royalroad", "scribblehub"), asked())
        pins = Pins(setOf("scribblehub"), only = true)
        repo.pinsChanged(taste)
        assertEquals(setOf("scribblehub"), asked())
        val ticket = repo.results.value!!.ticket
        pins = Pins(setOf("scribblehub", "gone"), only = true)
        repo.pinsChanged(taste)
        assertEquals("nothing else belongs in it, so it stays", ticket, repo.results.value!!.ticket)
        pins = Pins(setOf("scribblehub"))
        repo.pinsChanged(taste)
        assertEquals(setOf("royalroad", "scribblehub"), asked())

        val picks = PicksState(found = listOf(FoundNovel(novel("royalroad", 1), rank = 1), FoundNovel(novel("scribblehub", 2), rank = 1)))
        assertEquals(1, picks.of(Pins(setOf("scribblehub"), only = true)).found.size)
        assertEquals(2, picks.of(Pins(setOf("scribblehub"))).found.size)
        assertEquals("a pinned plugin has no picks", 2, picks.of(Pins(setOf("ext_js_x"), only = true)).found.size)
    }

    /** What the reader saw in 2.5.1: a hundred sources on, and Popular asked four. */
    @Test
    fun popularAsksEveryAddedSourceAndTellsWhoFailed() {
        val added = (1..120).map { i ->
            if (i % 40 == 0) FakeSite("ext_js_$i", error = BrowserCheckRequiredException("https://s$i.example/", "Site $i"))
            else FakeSite("ext_js_$i", mapOf(1 to (1..50).map { novel("ext_js_$i", it) }))
        }
        val sites = listOf(FakeSite("royalroad", mapOf(1 to listOf(novel("royalroad", 1))))) + added
        val r = DiscoverRepository({ sites }, tmp.root.resolve("discover"), scope) { clock }
        r.open(ResultsRequest(Way.POPULAR), taste)
        until("all answered") { r.quiet }
        val s = r.results.value!!
        assertEquals(121, s.sites.size)
        assertTrue("every one was asked", added.all { it.asked.size == 1 })
        assertEquals(setOf("ext_js_40", "ext_js_80", "ext_js_120"), s.problems.mapTo(HashSet()) { it.sourceId })
        assertEquals("a share from each, so the phone keeps up", 1 + 117 * 30, s.found.size)

        // Another list is another question. Back at the first one, those that just failed are named and not asked again.
        r.open(ResultsRequest(Way.NEW), taste)
        until("the second list") { r.quiet }
        assertEquals(2, added[39].asked.size)
        r.open(ResultsRequest(Way.POPULAR), taste)
        until("the first one again") { r.quiet && r.results.value!!.problems.isNotEmpty() }
        assertEquals(2, added[39].asked.size)
        assertEquals(3, r.results.value!!.problems.size)
    }

    @Test
    fun ages() {
        val now = 1_800_000_000_000L
        assertEquals("just now", DiscoverPicker.ageText(now - 60_000, now))
        assertEquals("1 hour ago", DiscoverPicker.ageText(now - 3_700_000, now))
        assertEquals("yesterday", DiscoverPicker.ageText(now - 30 * 3_600_000L, now))
        assertEquals("3 days ago", DiscoverPicker.ageText(now - 80 * 3_600_000L, now))
    }
}
