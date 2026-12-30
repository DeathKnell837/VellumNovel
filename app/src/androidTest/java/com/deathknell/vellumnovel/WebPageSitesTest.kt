package com.deathknell.vellumnovel

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.deathknell.vellumnovel.data.network.BrowserCheckRequiredException
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.network.WebPageSites
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Collections

/**
 * The real Android web page against a made-up site on the phone itself. The site does what Scribble Hub did:
 * it turns plain requests away with a human check and lets a web page in.
 */
@RunWith(AndroidJUnit4::class)
class WebPageSitesTest {
    private val server = MockWebServer()
    private val seen: MutableList<String> = Collections.synchronizedList(ArrayList())
    @Volatile private var checkFront = false
    @Volatile private var checkEverything = false
    private lateinit var sites: WebPageSites
    private lateinit var client: ResilientHttpClient
    private val long = "Lantern – light. ".repeat(180_000)

    private fun check() = MockResponse().setResponseCode(403).setHeader("cf-mitigated", "challenge").setHeader("Content-Type", "text/html")
        .setBody("<title>Just a moment...</title><script src='/check.js'></script><script>fetch('/ran')</script>")

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                // Every request of a web page carries this header, and the app's own ones don't.
                val page = request.getHeader("Sec-Fetch-Mode") != null
                seen.add("${if (page) "page" else "app"} ${request.method} $path")
                return when {
                    !page || checkEverything || (path == "/" && checkFront) -> check()
                    path == "/" -> html("<title>Made up</title><img src='/cover.png'><script src='/ads.js'></script>")
                    path == "/list" -> html("<p>The list</p>").addHeader("Set-Cookie", "seen=yes; Path=/")
                    path == "/cookie" -> html(request.getHeader("Cookie").orEmpty())
                    path == "/long" -> html(long)
                    path == "/form" -> html(request.body.readUtf8() + "|" + request.getHeader("X-Requested-With"))
                    path == "/checked" -> check()
                    path == "/busy" -> MockResponse().setResponseCode(404)
                    else -> html("other")
                }
            }
        }
        server.start()
        sites = WebPageSites(InstrumentationRegistry.getInstrumentation().targetContext)
        client = ResilientHttpClient(minGapMs = 0L, openedSites = sites)
        sites.closed(at("/"))
    }

    @After
    fun stop() {
        sites.closed(at("/"))
        server.shutdown()
    }

    private fun html(body: String) = MockResponse().setHeader("Content-Type", "text/html; charset=utf-8").setBody(body)
    private fun at(path: String): HttpUrl = server.url(path)
    private fun get(path: String) = runBlocking { client.getString(at(path).toString(), maxRetries = 0) }

    @Test
    fun aSiteNobodyOpenedIsLeftAlone() {
        assertThrows(BrowserCheckRequiredException::class.java) { get("/list") }
        assertEquals(listOf("app GET /list"), seen.toList())
    }

    @Test
    fun readsListsFormsAndLongPagesOnceOpened() {
        sites.opened(at("/"))
        assertEquals("<p>The list</p>", get("/list"))
        assertTrue("seen=yes" in get("/cookie"))
        assertEquals(long, get("/long"))
        val form = runBlocking { client.postForm(at("/form").toString(), mapOf("a" to "1 & 2", "b" to "é"), headers = mapOf("X-Requested-With" to "XMLHttpRequest")) }
        assertEquals("a=1+%26+2&b=%C3%A9|XMLHttpRequest", form)
        assertThrows(java.io.IOException::class.java) { get("/busy") }
        assertEquals("One plain request, then the page", 1, seen.count { it.startsWith("app") })
        assertFalse("No pictures or scripts are loaded", seen.any { "cover" in it || "ads" in it })
    }

    @Test
    fun aCheckOnTheFrontPageStopsAtOnceAndItsScriptsNeverRun() {
        checkFront = true
        sites.opened(at("/"))
        Thread.sleep(50)
        assertThrows(java.io.IOException::class.java) { get("/list") }
        Thread.sleep(1_500)
        assertFalse(seen.any { "/check.js" in it || "/ran" in it })
        assertFalse(sites.isOpen(at("/")))
        assertEquals(1, seen.count { it == "page GET /" })
    }

    @Test
    fun aCheckOnOnePageGoesBackToTheReader() {
        sites.opened(at("/"))
        assertEquals("<p>The list</p>", get("/list"))
        assertThrows(java.io.IOException::class.java) { get("/checked") }
        assertEquals(1, seen.count { it == "page GET /checked" })
        assertFalse(sites.isOpen(at("/")))
    }
}
