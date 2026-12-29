package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.sources.DiscoverQuery
import com.deathknell.vellumnovel.data.sources.DiscoverSort
import com.deathknell.vellumnovel.data.sources.RoyalRoadSource
import com.deathknell.vellumnovel.data.sources.ScribbleHubSource
import com.deathknell.vellumnovel.data.sources.WebNovelSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What Discover asks each site for, and what the source says it took care of. */
class SourceDiscoverTest {

    private val wish = DiscoverQuery(
        sort = DiscoverSort.TOP_RATED, completedOnly = true,
        anyTags = listOf("time loop", "psychological"), withoutTags = listOf("harem"), minChapters = 90
    )

    private fun rrCard(id: Int, chapters: Int, rating: String) = """
        <div class="fiction-list-item"><h2 class="fiction-title"><a href="/fiction/$id/x">Story $id</a></h2>
        <span class="label">COMPLETED</span><div class="stats"><span>$chapters Chapters</span><div aria-label="Rating: $rating out of 5"></div></div></div>
    """

    @Test
    fun royalRoadFiltersOnTheSiteAndTakesTurnsBetweenTags() = runBlocking {
        val site = FakeSite { url -> FakeSite.Answer(body = if ("tagsAdd=loop" in url && "&page=2" in url) "" else rrCard(1, 120, "4.7") + rrCard(2, 40, "4.8") + rrCard(3, 200, "0")) }
        val rr = RoyalRoadSource(site.client)
        val first = rr.discover(wish)
        assertEquals(listOf("rr_1"), first.novels.map { it.id })
        assertEquals("Completed", first.novels[0].status)
        assertEquals(setOf("completed", "tags", "withoutTags", "minChapters"), first.applied)
        val url = site.asked.single()
        for (part in listOf("status=COMPLETED", "tagsRemove=harem", "minPages=30", "tagsAdd=loop", "minRating=4.5", "page=1")) assertTrue("$part in $url", part in url)

        rr.discover(wish.copy(page = 2))
        assertTrue(site.asked.last().let { "tagsAdd=psychological" in it && "page=1" in it })
        // The first tag has no second page, so the other tag steps in.
        rr.discover(wish.copy(page = 3))
        assertTrue(site.asked.last().let { "tagsAdd=psychological" in it && "page=2" in it })
    }

    @Test
    fun anEmptyFirstTagMovesOnToTheNextOne() = runBlocking {
        val site = FakeSite { url -> FakeSite.Answer(body = if ("tagsAdd=loop" in url) "" else rrCard(5, 150, "4.9")) }
        val page = RoyalRoadSource(site.client).discover(wish)
        assertEquals(listOf("rr_5"), page.novels.map { it.id })
        assertEquals(2, site.asked.size)
        site.answer = { FakeSite.Answer(body = "") }
        val none = RoyalRoadSource(site.client).discover(wish)
        assertTrue(none.novels.isEmpty())
        assertFalse(none.hasMore)
    }

    @Test
    fun unknownTagsAreNotClaimed() = runBlocking {
        val site = FakeSite { FakeSite.Answer(body = rrCard(1, 120, "4.7")) }
        val page = RoyalRoadSource(site.client).discover(DiscoverQuery(anyTags = listOf("zzz nothing"), withoutTags = listOf("zzz nothing")))
        assertEquals(emptySet<String>(), page.applied)
        val sh = ScribbleHubSource(FakeSite { FakeSite.Answer() }.client).discover(DiscoverQuery(withoutTags = listOf("zzz nothing", "harem")))
        assertFalse("withoutTags" in sh.applied)
    }

    @Test
    fun scribbleHubAsksForAnyOfTheTagsAtOnce() = runBlocking {
        val card = """<div class="search_main_box"><div class="search_title"><a href="https://www.scribblehub.com/series/7/x/">Seven</a></div>
            <span class="search_genre"><a class="fic_genre">Mature</a><a class="fic_genre">Completed</a></span></div>"""
        val site = FakeSite { FakeSite.Answer(body = card) }
        val sh = ScribbleHubSource(site.client)
        val page = sh.discover(wish.copy(sort = DiscoverSort.POPULAR))
        val url = site.asked.single()
        for (part in listOf("cp=completed", "mnc=90", "mtgi=or", "tgi=828", "tge=", "sort=pageviews")) assertTrue("$part in $url", part in url)
        assertEquals("Completed", page.novels[0].status)
        assertEquals(true, sh.isMature(page.novels[0]))
        assertEquals(setOf("completed", "tags", "withoutTags", "minChapters"), page.applied)
    }

    @Test
    fun webNovelChecksTagsAndLengthFromItsOwnList() = runBlocking {
        fun book(id: Int, tag: String, chapters: Int) =
            """{"bookId":"$id","bookName":"Book $id","categoryName":"Fantasy","categoryId":70002,"chapterNum":$chapters,"tagInfo":[{"tagName":"$tag"}]}"""
        val rows = listOf(book(1, "REINCARNATION", 300), book(2, "HAREM", 300), book(3, "REINCARNATION", 20), book(4, "R18", 300)).joinToString(",")
        val site = FakeSite { FakeSite.Answer(body = """{"code":0,"data":{"isLast":1,"items":[$rows]}}""") }
        val wn = WebNovelSource(site.client)
        val page = wn.discover(DiscoverQuery(completedOnly = true, anyTags = listOf("reincarnation"), withoutTags = listOf("harem"), minChapters = 90))
        assertEquals(listOf("wn_1"), page.novels.map { it.id })
        assertEquals("Completed", page.novels[0].status)
        assertFalse(page.hasMore)
        assertTrue("bookStatus=2" in site.asked.first())
        val all = wn.discover(DiscoverQuery(completedOnly = true)).novels
        assertEquals(listOf("wn_4"), all.filter { wn.isMature(it) == true }.map { it.id })
    }
}
