package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.network.BrowserCheckRequiredException
import com.deathknell.vellumnovel.data.network.OpenedSites
import com.deathknell.vellumnovel.data.network.PageAnswer
import com.deathknell.vellumnovel.data.network.PageAsk
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.network.SiteAnswerException
import com.deathknell.vellumnovel.data.sources.WebNovelSource
import kotlinx.coroutines.runBlocking
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** A site that turns the app's own requests away with its human check, and lets the in-app page in. */
class OpenedSitesTest {
    private class FakePages(var answer: (PageAsk) -> PageAnswer) : OpenedSites {
        val open = HashSet<String>()
        val asked = ArrayList<PageAsk>()
        var fresh = false
        override fun isOpen(url: HttpUrl) = OpenedSites.siteOf(url) in open
        override fun opened(url: HttpUrl) { open.add(OpenedSites.siteOf(url)) }
        override fun closed(url: HttpUrl) { open.remove(OpenedSites.siteOf(url)) }
        override fun justOpened(url: HttpUrl) = fresh
        override suspend fun ask(what: PageAsk): PageAnswer = answer(what).also { asked.add(what) }
    }

    private val direct = ArrayList<String>()
    private val pages = FakePages { PageAnswer(200, "<p>the real page</p>") }

    private fun client(cookies: CookieJar = CookieJar.NO_COOKIES, answer: (HttpUrl) -> Pair<Int, String?>) = ResilientHttpClient(
        okHttpClient = OkHttpClient.Builder().cookieJar(cookies).addInterceptor { chain ->
            val url = chain.request().url
            direct.add(url.toString())
            val (code, body) = answer(url)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("x").code(code)
                .apply { if (body == null) header("cf-mitigated", "challenge") }
                .body((body ?: "Just a moment...").toResponseBody("text/html".toMediaType())).build()
        }.build(),
        minGapMs = 0L, openedSites = pages
    )

    private val wall = client { 403 to null }

    @Test
    fun aSiteNobodyOpenedAsksTheReaderAndIsNotReadThroughThePage() = runBlocking {
        val e = assertThrows(BrowserCheckRequiredException::class.java) {
            runBlocking { wall.getString("https://www.example.com/data", checkUrl = "https://www.example.com/book/1") }
        }
        assertEquals("https://www.example.com/book/1", e.targetUrl)
        assertTrue(pages.asked.isEmpty())
    }

    @Test
    fun afterTheReaderOpenedItPagesComeThroughThePage() = runBlocking {
        pages.opened("https://m.example.com/".toHttpUrl())
        assertEquals("<p>the real page</p>", wall.getString("https://www.example.com/list"))
        wall.postForm("https://www.example.com/more", mapOf("a" to "1"), headers = mapOf("X-A" to "b"))
        // The second request doesn't knock on the closed door first.
        assertEquals(listOf("https://www.example.com/list"), direct)
        assertEquals(mapOf("a" to "1"), pages.asked[1].form)
        assertEquals("b", pages.asked[1].headers["X-A"])
    }

    @Test
    fun aSiteThatAnswersIsNeverReadThroughThePage() = runBlocking {
        pages.opened("https://www.example.com/".toHttpUrl())
        assertEquals("hello", client { 200 to "hello" }.getString("https://www.example.com/"))
        assertTrue(pages.asked.isEmpty())
    }

    @Test
    fun aCheckInThePageGoesBackToTheReader() {
        pages.opened("https://www.example.com/".toHttpUrl())
        pages.answer = { PageAnswer(403, "", humanCheck = true) }
        assertThrows(BrowserCheckRequiredException::class.java) { runBlocking { wall.getString("https://www.example.com/list") } }
        assertEquals("One look only, never a second try against a check", 1, pages.asked.size)
        assertFalse(pages.isOpen("https://www.example.com/".toHttpUrl()))
    }

    @Test
    fun aSiteThatStaysShutRightAfterOpeningSaysSoInsteadOfAskingAgain() {
        pages.opened("https://www.example.com/".toHttpUrl())
        pages.fresh = true
        pages.answer = { PageAnswer(403, "", humanCheck = true) }
        assertThrows(SiteAnswerException::class.java) { runBlocking { wall.getString("https://www.example.com/list") } }
    }

    @Test
    fun sitesOnASharedHostAreKeptApart() {
        fun site(u: String) = OpenedSites.siteOf(u.toHttpUrl())
        assertEquals("webnovel.com", site("https://m.webnovel.com/book/1"))
        assertEquals(site("https://www.scribblehub.com/"), site("https://scribblehub.com/x"))
        assertTrue(site("https://one.wordpress.com/") != site("https://two.wordpress.com/"))
    }

    /** What the real site did on 30 December 2026: 200 without cookies, 400 once its cookie was there, 200 with the token named. */
    @Test
    fun webNovelListsWorkAfterItsPageWasOpened() = runBlocking {
        val url = "https://www.webnovel.com/"
        var kept = emptyList<Cookie>()
        val jar = object : CookieJar {
            override fun loadForRequest(url: HttpUrl) = kept
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = Unit
        }
        val list = """{"code":0,"data":{"isLast":0,"items":[{"bookId":"22","bookName":"Made Up","categoryId":70002}]}}"""
        val site = client(jar) { asked ->
            val token = kept.firstOrNull { it.name == "_csrfToken" }?.value
            if (token != null && asked.queryParameter("_csrfToken") != token) 400 to "{}" else 200 to list
        }
        val source = WebNovelSource(site)
        assertEquals("Made Up", source.browse(1).single().title)
        assertNull(site.cookie(url, "_csrfToken"))
        kept = listOf(Cookie.Builder().name("_csrfToken").value("ab-12").domain("webnovel.com").build())
        assertEquals("Made Up", source.browse(1).single().title)
        assertTrue(direct.last().endsWith("&_csrfToken=ab-12"))
    }
}
