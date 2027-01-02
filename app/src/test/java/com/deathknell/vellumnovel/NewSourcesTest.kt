package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.network.SiteAnswerException
import com.deathknell.vellumnovel.data.reader.ReaderProblem
import com.deathknell.vellumnovel.data.sources.GutenbergSource
import com.deathknell.vellumnovel.data.sources.SourceNames
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

/** The sources that came with this version, read from cut-down copies of their real pages. */
class NewSourcesTest {
    private val asked = Collections.synchronizedList(ArrayList<okhttp3.Request>())

    private fun client(answer: (String) -> Pair<Int, String>) = ResilientHttpClient(
        okHttpClient = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            asked += chain.request()
            val (code, body) = answer(chain.request().url.toString())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("x")
                .body(body.toResponseBody("text/html; charset=utf-8".toMediaType())).build()
        }).build(),
        minGapMs = 0L
    )

    private fun sample(name: String) = javaClass.getResourceAsStream("/sites/$name")!!.readBytes().toString(Charsets.UTF_8)

    // Project Gutenberg

    @Test
    fun gutenbergListsBooksAndNamesTheApp() = runBlocking {
        val pg = GutenbergSource(client { 200 to sample("gutenberg_list.opds.xml") }, "https://contact.example")
        val list = pg.browse(2)
        assertEquals("Pride and Prejudice" to "Jane Austen", list.first().let { it.title to it.author })
        assertEquals("pg_1342", list.first().id)
        assertEquals("VellumNovel (+https://contact.example)", asked.single().header("User-Agent"))
        assertEquals("26", asked.single().url.queryParameter("start_index"))
        val found = pg.parseList(Jsoup.parse(sample("gutenberg_search.opds.xml"), "", Parser.xmlParser()))
        assertTrue("authors and subjects are not books", found.isNotEmpty() && found.none { it.title in setOf("Authors", "Subjects") })
    }

    @Test
    fun gutenbergBookIsOneFile() = runBlocking {
        val pg = GutenbergSource(client { 200 to sample("gutenberg_book.opds.xml") }, "https://contact.example")
        val d = pg.loadDetails(NovelEntity(id = "pg_1661", sourceId = "gutenberg", externalId = "1661", title = ""))
        assertEquals("The Adventures of Sherlock Holmes", d.novel.title)
        assertEquals("Arthur Conan Doyle", d.novel.author)
        assertTrue(d.novel.epubUrl!!, d.novel.epubUrl!!.endsWith("1661.epub3.images"))
        assertEquals(1, d.chapters.size)
        assertTrue("without an address to give, the source stays out", GutenbergSource.CONTACT.isNotBlank() || d.novel.sourceId in SourceNames.CATALOGS)
    }

    @Test
    fun readerProblemsMatchWhatTheSiteSaid() {
        fun kind(code: Int) = ReaderProblem.of(SiteAnswerException(code, "https://a.example"), "A", "").kind
        assertEquals(ReaderProblem.Kind.PAGE_GONE, kind(404))
        assertEquals("a plain no is no paywall", ReaderProblem.Kind.REFUSED, kind(403))
        assertEquals(ReaderProblem.Kind.LOCKED, kind(401))
        assertEquals(ReaderProblem.Kind.LOCKED, kind(402))
        assertEquals(ReaderProblem.Kind.LOCKED, ReaderProblem.of(com.deathknell.vellumnovel.data.network.LockedPageException("Log in first"), "A", "").kind)
        assertEquals(ReaderProblem.Kind.SLOW_SITE, kind(503))
        assertEquals(ReaderProblem.Kind.OFFLINE, ReaderProblem.of(java.io.IOException("closed"), "A", "").kind)
    }
}
