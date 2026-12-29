package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.sources.OpdsSource
import com.deathknell.vellumnovel.data.sources.RoyalRoadSource
import com.deathknell.vellumnovel.data.sources.ScribbleHubSource
import com.deathknell.vellumnovel.data.sources.WebArticleExtractor
import com.deathknell.vellumnovel.data.sources.WebNovelSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceParsersTest {

    private val client = ResilientHttpClient(sourceHealthDao = null)

    @Test
    fun scribbleHubGenreIdsMatchVerifiedIds() {
        val sh = ScribbleHubSource(client)
        val byName = sh.meta.genreTags.associate { it.label to it.value }
        assertEquals("907", byName["Martial Arts"])
        assertEquals("909", byName["Mystery"])
        assertEquals("910", byName["Psychological"])
        assertEquals("912", byName["Sci-Fi"])
        assertEquals("914", byName["Slice of Life"])
        assertEquals("1180", byName["LitRPG"])
        assertEquals("37", byName["Isekai"])
    }

    @Test
    fun scribbleHubParsesCardsDetailsTocReviewsAndChapter() {
        val sh = ScribbleHubSource(client)
        val searchHtml = """
            <div class="search_main_box">
                <div class="search_img"><img src="https://cdn.scribblehub.com/cover.jpg"/></div>
                <div class="search_title"><a href="https://www.scribblehub.com/series/12345/my-isekai-shop/">My Isekai Shop</a></div>
                <span class="search_ratings">(4.7)</span>
                <span class="nl_stat">Chapters: 120</span>
                <span class="search_genre"><a class="fic_genre">Isekai</a><a class="fic_genre">LitRPG</a></span>
                <div class="search_body">A cozy magical shopkeeper adventure. more >></div>
            </div>
        """.trimIndent()
        val cards = sh.parseSeriesCardsHtml(searchHtml)
        assertEquals(1, cards.size)
        assertEquals("12345", cards[0].externalId)
        assertEquals("My Isekai Shop", cards[0].title)
        assertEquals(4.7f, cards[0].rating, 0.01f)
        assertEquals(120, cards[0].totalChapters)
        assertTrue(cards[0].tags.contains("LitRPG"))

        val detailHtml = """
            <div class="fic_title">My Isekai Shop</div>
            <span class="auth_name_fic">AuthorOne</span>
            <div class="wi_fic_desc">Great story<br/>Line two.</div>
            <span class="wi_fic_genre"><a class="fic_genre">Fantasy</a></span>
            <span class="wi_fic_showtags"><a class="stag">Cozy</a></span>
            <span id="ratefic_user"><span><span>4.8</span><span>(350 ratings)</span></span></span>
            <span class="st_item">12.5K Views</span>
            <span class="st_item">1.2K Readers</span>
            <ul><li><i class="status"></i> Completed</li></ul>
            <div class="wi_fic_similar"><a href="https://www.scribblehub.com/series/999/other/">Other Book</a></div>
        """.trimIndent()
        val (enriched, stats) = sh.parseSeriesDetailHtml(detailHtml, cards[0])
        assertEquals("AuthorOne", enriched.author)
        assertEquals("Completed", enriched.status)
        assertTrue(enriched.tags.contains("Cozy"))
        assertEquals(12500L, stats.views)
        assertEquals(1200L, stats.followers)
        assertEquals(1, stats.similarNovels.size)

        val tocHtml = """
            <div class="toc_w" order="2"><a class="toc_a" href="https://www.scribblehub.com/read/12345-my-isekai-shop/chapter/2/">Ch 2</a></div>
            <div class="toc_w" order="1"><a class="toc_a" href="https://www.scribblehub.com/read/12345-my-isekai-shop/chapter/1/">Ch 1</a></div>
        """.trimIndent()
        val toc = sh.parseTocHtml(tocHtml)
        assertEquals(2, toc.size)
        assertEquals("Ch 1", toc[0].title)
        assertEquals("Ch 2", toc[1].title)

        val revHtml = """
            <div class="w-comments-item" id="comment-1">
                <a id="revname" href="/profile/1/">Alice</a>
                <i class="userreview fa fa-star"></i><i class="userreview fa fa-star"></i><i class="userreview fa fa-star"></i>
                <i class="userreview fa fa-star"></i><i class="userreview fa fa-star-half-o"></i>
                <div class="w-comments-item-text"><div class="sp-wrap">Secret twist</div>Loved every chapter so far!<span class="read-more-review">more</span></div>
            </div>
        """.trimIndent()
        val revs = sh.parseReviewsHtml(revHtml)
        assertEquals(1, revs.size)
        assertEquals("Alice", revs[0].author)
        assertEquals(4.5f, revs[0].rating5, 0.01f)
        assertFalse(revs[0].body.endsWith("more"))
        assertTrue(revs[0].containsSpoilers)

        val chHtml = """<div class="chp_raw"><p>Chapter body.</p></div><div class="wi_authornotes">Thanks!</div>"""
        val chOut = sh.parseChapterHtml(chHtml)
        assertTrue(chOut.contains("Chapter body."))
        assertTrue(chOut.contains("Author's note"))
    }

    @Test
    fun royalRoadParsesListDetails4AxisScoresWarningsFreeChaptersAndReviews() {
        val rr = RoyalRoadSource(client)
        val listJson = """
            {"paginate":{"total":50,"perPage":20,"page":1},"data":[
                {"id":990001,"title":"The Clockmaker's Loop","description":"<p>Time loop mage.</p>","averageRating":4.82,"status":"COMPLETED","authorInfo":{"username":"inkwright"},"tags":[{"name":"Fantasy","type":"Genre"},{"name":"Time Loop","type":"Tag"},{"name":"Gore","type":"Warning"}]}
            ]}
        """.trimIndent()
        val list = rr.parseListJson(listJson, requestedPage = 1)
        assertEquals(1, list.size)
        assertEquals("The Clockmaker's Loop", list[0].title)
        assertFalse(list[0].tags.contains("Gore"))
        assertTrue(rr.parseListJson(listJson, requestedPage = 3).isEmpty())

        val detailJson = """
            {
              "id":990001,"slug":"the-clockmakers-loop","title":"The Clockmaker's Loop",
              "description":"<p>Best loop.</p>","averageRating":4.82,"status":"COMPLETED",
              "authorInfo":{"username":"inkwright"},
              "tags":[{"name":"Fantasy","type":"Genre"},{"name":"Violence","type":"Warning"}],
              "advancedScores":{"storyScore":4.9,"styleScore":4.6,"grammarScore":9.0,"characterScore":4.7},
              "advancedStats":{"totalViews":1000000,"followers":50000,"favorites":25000,"ratings":4000,"wordCount":800000},
              "chapters":[
                {"id":1,"title":"Ch 1","order":1,"visible":true,"isEarlyAccess":false},
                {"id":2,"title":"Stub","order":2,"visible":false},
                {"id":3,"title":"Patreon","order":3,"visible":true,"isEarlyAccess":true}
              ]
            }
        """.trimIndent()
        val details = rr.parseDetailJson(detailJson, null, NovelEntity(id = "rr_990001", sourceId = "royalroad", externalId = "990001", title = "MoL"))
        assertEquals(1, details.chapters.size)
        assertEquals("Ch 1", details.chapters[0].title)
        assertEquals(listOf("Violence"), details.richStats?.contentWarnings)
        val grammar = details.richStats?.advancedScores?.firstOrNull { it.first == "Grammar" }?.second
        assertEquals(4.5f, grammar ?: 0f, 0.01f)

        val revJson = """{"data":[{"id":"r1","title":"Masterpiece","content":"<div class='spoiler-new'>Huge reveal</div> Amazing","overallScore":10,"user":{"userName":"Bob"},"reviewDate":"2026-01-01T00:00:00Z","advancedScores":{"storyScore":10,"styleScore":9,"grammarScore":9,"characterScore":10}}]}"""
        val revs = rr.parseReviewsJson(revJson)
        assertEquals(1, revs.size)
        assertTrue(revs[0].containsSpoilers)
        assertEquals(5.0f, revs[0].rating5, 0.01f)

        val chJson = """{"preAuthorsNote":"Hi!","content":"<p>Main story</p>","postAuthorsNote":"Bye!"}"""
        val ch = rr.parseChapterJson(chJson)
        assertTrue(ch.contains("Hi!") && ch.contains("Main story") && ch.contains("Bye!"))
    }

    @Test
    fun webArticleExtractorPrunesNoiseAndKeepsProse() {
        val html = """
            <html><body>
              <nav>Menu Home About</nav>
              <article class="chapter-content">
                <p>The storm broke over the tower as Elena drew her silver blade and waited for the signal.</p>
                <p>Down below, lanterns flared one by one across the rain-slick courtyard until the whole wall glowed.</p>
                <div class="sharedaddy">Share on X</div>
              </article>
              <footer>Copyright</footer>
            </body></html>
        """.trimIndent()
        val extracted = WebArticleExtractor.extract(html)
        assertTrue(extracted.contains("storm broke"))
        assertFalse(extracted.contains("Menu Home"))
        assertFalse(extracted.contains("Share on X"))
    }

    @Test
    fun opdsParsesOpds2JsonFeed() {
        val opds = OpdsSource(client) { emptyList() }
        val json = """
            {
              "publications": [
                {
                  "metadata": {"title": "Skyward Arc", "author": {"name": "K. Writer"}},
                  "links": [{"rel": "http://opds-spec.org/acquisition", "type": "application/epub+zip", "href": "https://example.org/sky.epub"}]
                }
              ]
            }
        """.trimIndent()
        val items = opds.parseOpds2Json(json, "https://example.org/opds.json", feedName = "MyOPDS")
        assertEquals(1, items.size)
        assertEquals("Skyward Arc", items[0].title)
        assertEquals("https://example.org/sky.epub", items[0].epubUrl)
    }

    @Test
    fun webNovelParsesAjaxJsonAndSkipsLockedChapters() {
        val wn = WebNovelSource(client)
        val ajaxJson = """
            {"code":0,"data":{"items":[
              {"bookId":"229901","bookName":"Shadow Archivist","authorName":"A. Vance","categoryName":"Fantasy","totalScore":4.7,"chapterNum":420}
            ]}}
        """.trimIndent()
        val list = wn.parseCategoryAjaxJson(ajaxJson)
        assertEquals(1, list.size)
        assertEquals("wn_229901", list[0].id)
        assertEquals("Shadow Archivist", list[0].title)
        assertEquals(420, list[0].totalChapters)

        val catalogHtml = """
            <div class="volume-item">
              <ul>
                <li><a href="/book/229901/1" title="Chapter 1: Awakening">Chapter 1: Awakening</a></li>
                <li><a href="/book/229901/2" title="Chapter 2: Guild Hall">Chapter 2: Guild Hall</a><svg class="lock"></svg></li>
                <li class="j_locked"><a href="/book/229901/3" title="Chapter 3: Locked">Chapter 3: Locked</a></li>
              </ul>
            </div>
        """.trimIndent()
        val chs = wn.parseCatalogFreeChaptersHtml(catalogHtml)
        assertEquals(1, chs.size)
        assertEquals("Chapter 1: Awakening", chs[0].title)
    }

}
