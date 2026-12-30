package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.BrowserCheckRequiredException
import com.deathknell.vellumnovel.data.network.LockedPageException
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.network.SiteAnswerException
import com.deathknell.vellumnovel.data.reader.ReaderProblem
import com.deathknell.vellumnovel.data.sources.Ao3Source
import com.deathknell.vellumnovel.data.sources.AuthorSerial
import com.deathknell.vellumnovel.data.sources.AuthorSitesSource
import com.deathknell.vellumnovel.data.sources.DiscoverQuery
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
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

    private val quiet = client { 500 to "" }
    private fun sample(name: String) = javaClass.getResourceAsStream("/sites/$name")!!.readBytes().toString(Charsets.UTF_8)
    private val sites = AuthorSitesSource(quiet)
    private fun serial(key: String): AuthorSerial = sites.serials.first { it.key == key }
    private fun contents(key: String, file: String) = sites.parseContents(serial(key), sample(file))

    // Authors' own sites

    @Test
    fun contentsPagesGiveOnlyChapters() {
        val inn = contents("wandering_inn", "twi_toc.html")
        assertEquals("1.00", inn.first().title)
        assertEquals("https://wanderinginn.com/2017/03/03/rw1-00/", inn.first().sourceUrl)

        val guide = contents("practical_guide", "pgte_toc.html")
        assertEquals(listOf("Book 2, Prologue", "Book 2, Chapter 1: Supply"), guide.take(2).map { it.title })

        assertEquals("Book I, Chapter 1", contents("pale_lights", "palelights_toc.html").first().title)
        assertEquals("1.1", contents("katalepsis", "katalepsis_toc.html").first().title)
        assertEquals("001: JAVELIN", contents("time_to_orbit", "derin_tto_toc.html").first().title)

        val hp = contents("hpmor", "hpmor_toc.html")
        assertEquals("Chapter 1: A Day of Very Low Probability", hp.first().title)
        assertEquals("the address has a line break in the page", "https://hpmor.com/chapter/1", hp.first().sourceUrl)

        for (list in listOf(inn, guide, hp)) {
            assertEquals(list.indices.toList(), list.map { it.index })
            assertEquals(list.size, list.map { it.sourceUrl }.toSet().size)
            assertTrue(list.none { "share=" in it.sourceUrl })
        }
    }

    @Test
    fun chaptersComeWithoutTheirWayfinding() {
        for ((key, file) in listOf("wandering_inn" to "twi_chapter.html", "practical_guide" to "pgte_chapter.html", "time_to_orbit" to "derin_chapter.html", "hpmor" to "hpmor_chapter.html")) {
            val text = Jsoup.parse(sites.parseChapter(serial(key), sample(file))).text()
            assertTrue(key, "The kettle whistled before anyone reached the kitchen." in text)
            for (rest in listOf("Next Chapter", "Next>", "[Archive]", "Share this", "Like Loading")) assertFalse("$key keeps $rest", rest in text)
        }
    }

    @Test
    fun aSupportersOnlyChapterIsLockedAndNotBroken() {
        val e = assertThrows(LockedPageException::class.java) { sites.parseChapter(serial("wandering_inn"), sample("twi_patreon_locked.html")) }
        assertEquals(ReaderProblem.Kind.LOCKED, ReaderProblem.of(e, "Author sites", "").kind)
        assertThrows(PlainException::class.java) { sites.parseChapter(serial("wandering_inn"), "<p>Something else</p>") }
    }

    @Test
    fun storiesAreFoundWithoutAskingAnySite() = runBlocking {
        assertEquals(listOf("The Wandering Inn"), sites.search("wandering inn").map { it.title })
        assertEquals("a link to a chapter finds its story", "practical_guide", sites.serialAt("https://practicalguidetoevil.wordpress.com/2015/11/11/chapter-1-supply/")?.key)
        assertEquals("void_behind", sites.serialAt("https://derinstories.com/the-void-behind")?.key)
        assertNull("another author's site on the same host", sites.serialAt("https://parahumans.wordpress.com/table-of-contents/"))
        assertTrue(sites.discover(DiscoverQuery(completedOnly = true)).novels.all { it.status == "Completed" })
        assertTrue(asked.isEmpty())
        assertEquals(sites.serials.size, sites.serials.map { it.key }.toSet().size)
    }

    // Archive of Our Own

    @Test
    fun ao3ListShowsWhatTheSiteSays() {
        val ao3 = Ao3Source(quiet)
        val list = ao3.parseList(Jsoup.parse(sample("ao3_list.html"), Ao3Source.BASE))
        val first = list.first()
        assertEquals("ao3_79279941", first.id)
        assertEquals(8, first.totalChapters)
        assertEquals("Ongoing", first.status)
        assertEquals("The kettle whistled before anyone reached the kitchen.", first.synopsis)
        assertEquals("Explicit is its own mark", true, ao3.isMature(first))
        assertTrue("Original Work" in first.tags)
    }

    @Test
    fun ao3WorkAndItsChapters() = runBlocking {
        val work = sample("ao3_work_full.html")
        val ao3 = Ao3Source(client { 200 to work })
        val stub = NovelEntity(id = "ao3_98662196", sourceId = "ao3", externalId = "98662196", title = "")
        val d = ao3.loadDetails(stub)
        assertEquals("Sample h2 1", d.novel.title)
        assertEquals(false, d.mature)
        assertEquals("https://archiveofourown.org/works/98662196/chapters/264278856", d.chapters.first().sourceUrl)
        val text = ao3.parseChapter(Jsoup.parse(work, Ao3Source.BASE))
        assertTrue("Rain tapped the tin roof" in text)
        assertFalse("Chapter Text" in text)
    }

    @Test
    fun ao3JumpListIndexAndSingleChapter() {
        val ao3 = Ao3Source(quiet)
        val stub = NovelEntity(id = "ao3_5", sourceId = "ao3", externalId = "5", title = "")
        fun work(inside: String) = Jsoup.parse("<div id=main><dl class=stats><dd class=chapters>2/2</dd></dl>$inside<div id=workskin><h2 class='title heading'>A Work</h2><div id=chapters><div class=userstuff><p>Words</p></div></div></div></div>")
        val d = ao3.parseWork(work("<select id=selected_id><option value=11>1. Chapter 1</option><option value=12>2. The Lamp</option></select>"), stub)
        assertEquals(listOf("Chapter 1", "Chapter 2: The Lamp"), d.chapters.map { it.title })
        assertEquals("https://archiveofourown.org/works/5/chapters/12", d.chapters[1].sourceUrl)
        assertEquals("Completed", d.novel.status)
        assertEquals("A Work", ao3.parseWork(work("").also { it.select("dd.chapters").first()!!.text("1/1") }, stub).chapters.single().title)
        val index = ao3.parseIndex(Jsoup.parse("<ol class='chapter index group'><li><a href='/works/5/chapters/11'>1. Start</a></li></ol>"))
        assertEquals("Chapter 1: Start", index.single().title)
        assertEquals("<p>Words</p>", ao3.parseChapter(work("")))
    }

    @Test
    fun ao3QuestionsAreLeftToTheReader() {
        val ao3 = Ao3Source(client { 200 to "<div id=main><p class='caution notice'>This work could have adult content.</p><a href='/works/5?view_adult=true'>Yes, Continue</a></div>" })
        val stub = NovelEntity(id = "ao3_5", sourceId = "ao3", externalId = "5", title = "")
        val e = assertThrows(BrowserCheckRequiredException::class.java) { runBlocking { ao3.loadDetails(stub) } }
        assertTrue(e.adultQuestion)
        assertEquals("https://archiveofourown.org/works/5", e.targetUrl)
        assertTrue("the app never says yes by itself", asked.none { "view_adult" in it.url.toString() })
        assertTrue(ReaderProblem.of(e, "AO3", "").adultQuestion)

        val members = Ao3Source(client { 200 to "<div id=main><form action='/users/login'><input name='user[login]'></form></div>" })
        assertThrows(LockedPageException::class.java) { runBlocking { members.loadDetails(stub) } }
    }

    @Test
    fun ao3IsNotAskedAgainWhenItIsBusy() {
        val busy = Ao3Source(client { 429 to "The bot servers are currently overloaded, please try again later" })
        val e = assertThrows(SiteAnswerException::class.java) { runBlocking { busy.browse(1) } }
        assertEquals(1, asked.size)
        assertEquals(ReaderProblem.Kind.SLOW_SITE, ReaderProblem.of(e, "AO3", "").kind)
        assertFalse("no picks by itself", "ao3" in SourceNames.PICKS)
    }

    @Test
    fun ao3Addresses() {
        assertEquals("https://archiveofourown.org/tags/Hurt*s*Comfort/works?page=2", Ao3Source.tagAddress("Hurt/Comfort", 2))
        assertEquals("https://archiveofourown.org/tags/Original%20Work/works", Ao3Source.tagAddress("Original Work", 1))
        assertEquals("42", Ao3Source.workId("https://archiveofourown.org/collections/some/works/42/chapters/7"))
        assertNull(Ao3Source.workId("https://archiveofourown.org/tags/42"))
    }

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
        assertEquals(ReaderProblem.Kind.LOCKED, kind(403))
        assertEquals(ReaderProblem.Kind.SLOW_SITE, kind(503))
        assertEquals(ReaderProblem.Kind.OFFLINE, ReaderProblem.of(java.io.IOException("closed"), "A", "").kind)
    }
}
