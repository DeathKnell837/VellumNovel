package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.sources.WebNovelSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pages m.webnovel.com sends to phones. Same shape as the real ones, made-up words. */
class WebNovelPhonePagesTest {
    private val source = WebNovelSource(ResilientHttpClient())
    private val base = NovelEntity(id = "wn_22", sourceId = "webnovel", externalId = "22", title = "?", sourceUrl = "https://www.webnovel.com/book/22")

    private fun page(entities: String) =
        """<html><body><div id="__next"></div><script id="__NEXT_DATA__" type="application/json">{"props":{"isServer":true,"initialState":{"entities":$entities}}}</script></body></html>"""

    private fun row(id: Int, name: String, vip: Int, open: Int) = """"$id":{"chapterId":"$id","chapterIndex":$id,"chapterLevel":0,"chapterName":"$name","isAuth":$open,"isVip":$vip}"""

    @Test
    fun freeChaptersComeInTheSitesOrderAndLockedOnesAreOnlyCounted() {
        val html = page(
            """{"books":{"22":{"bookId":"22","bookName":"The Paper Lantern","authorName":"I. Wright","actionStatus":50,"categoryName":"Fantasy","description":"A clerk.\r\nA door.","totalScore":4.71,"pvNum":120,"voters":9,"tagInfos":[{"tagName":"WEAKTOSTRONG"}]},"23":{"bookId":"23","name":"Another"}},
               "catalog":{"22":{"bookInfo":"22","volumeItems":["22-0","22-1"]}},
               "volume":{"22-0":{"chapterItems":["900"]},"22-1":{"chapterItems":["901","902","903"]}},
               "chapter":{${row(901, "First", 0, 1)},${row(903, "Third", 2, 0)},${row(900, "Before", 0, 1)},${row(902, "Second", 0, 0)}}}"""
        )
        val got = source.parseCatalogPage(html, base)
        assertEquals(listOf("Before", "First"), got.chapters.map { it.title })
        assertEquals("https://www.webnovel.com/book/22/901", got.chapters[1].sourceUrl)
        assertEquals(2, got.richStats?.lockedChapters)
        assertEquals("The Paper Lantern", got.novel.title)
        assertEquals("Completed", got.novel.status)
        assertEquals("A clerk.\nA door.", got.novel.synopsis)
        assertTrue("Weak to strong" in got.novel.tags)
    }

    private fun chapter(extra: String) = page(
        """{"chapter":{"901":{"chapterId":"901",$extra,"contents":[{"contentId":"","content":"<p>Rain fell.</p>"},{"contentId":"","content":"The door opened."}]}}}"""
    )

    @Test
    fun readsAFreeChapterAndNeverALockedOne() {
        assertEquals("<p>Rain fell.</p>\n<p>The door opened.</p>", source.parseChapterHtml(chapter(""""isAuth":1,"vipStatus":0,"encryptType":0""")))
        listOf(""""isAuth":0,"vipStatus":2,"encryptType":0""", """"isAuth":1,"vipStatus":0,"encryptType":1""").forEach {
            assertThrows(PlainException::class.java) { source.parseChapterHtml(chapter(it)) }
        }
        assertEquals("", source.parseChapterHtml(page("{}")))
    }

    @Test
    fun searchAndTagListsKeepTheSitesOrder() {
        val books = """"books":{"5":{"bookId":"5","bookName":"Five","tagInfo":["SYSTEM","R18"]},"3":{"bookId":"3","bookName":"Three","authorName":"T"}}"""
        val search = page("""{$books,"searchResultList":{"x-1-novel-1":{"bookInfo":{"bookItems":["5","3","8"]}}}}""")
        assertEquals(listOf("wn_5", "wn_3"), source.parseSearchHtml(search).map { it.id })
        assertEquals(true, source.isMature(source.parseSearchHtml(search)[0]))
        assertEquals(listOf("wn_3", "wn_5"), source.parseTagHtml(page("""{$books,"pageTag":{"system-1-1":{"items":["3","5"]}}}""")).map { it.id })
    }
}
