package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.PluginTestKit.Companion.saying
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.network.SiteAnswerException
import com.deathknell.vellumnovel.data.plugins.PluginOption
import com.deathknell.vellumnovel.data.plugins.PluginSource
import com.deathknell.vellumnovel.data.sources.DiscoverQuery
import com.deathknell.vellumnovel.data.sources.DiscoverSort
import com.deathknell.vellumnovel.data.sources.RemoteChapterRef
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** A made-up plugin on a made-up site, used the way the app uses every source. */
class PluginSourceTest {
    private val whole = """
        setUp() {
          this.filters = {
            order: { type: FilterTypes.Picker, label: 'Sort by', value: 'views', options: [{ label: 'New', value: 'new' }, { label: 'Views', value: 'views' }] },
            genres: { type: FilterTypes.ExcludableCheckboxGroup, label: 'Genres', value: { include: [], exclude: ['x'] }, options: [{ label: 'Magic', value: 'magic' }, { label: 'Action', value: 'a' }, { label: 'War', value: 'w' }] },
            done: { type: FilterTypes.Switch, label: 'Finished', value: false },
          };
        }
        async popularNovels(page, { showLatestNovels, filters }) {
          const p = new URLSearchParams({ page, latest: showLatestNovels, order: filters.order.value, done: filters.done.value });
          p.append('in', filters.genres.value.include.join(',')); p.append('out', filters.genres.value.exclude.join(','));
          const $ = load(await fetchText(this.site + 'list?' + p));
          return $('.book').map((i, el) => ({ name: $(el).find('a').text(), path: $(el).find('a').attr('href'), cover: $(el).find('img').attr('src') })).get();
        }
        async searchNovels(words, page) {
          const f = new FormData(); f.append('q', words); f.append('page', page);
          const r = await fetchApi(this.site + 'find', { method: 'POST', body: f });
          return (await r.json()).map(n => ({ name: n.t, path: 'novel/' + n.id }));
        }
        async parseNovel(path) {
          const $ = load(await (await fetchApi(this.resolveUrl(path))).text());
          return { path, name: $('h1').text(), author: 'A. Writer', summary: 'One.\nTwo.', genres: 'Magic, War', status: NovelStatus.OnHiatus, cover: '/c.jpg',
            chapters: this.links($), totalPages: 3 };
        }
        links($) { return $('.c').map((i, el) => ({ name: $(el).text(), path: $(el).attr('href') })).get(); }
        async parsePage(path, page) { return { chapters: this.links(load(await fetchText(this.resolveUrl(path) + '?p=' + page))) }; }
        async parseChapter(path) { return load(await fetchText(this.resolveUrl(path)))('#text').html(); }
        resolveUrl(path) { return this.site + path; }
    """.trimIndent()

    private fun site(kit: PluginTestKit) {
        kit.answer = { r ->
            val path = r.path!!
            MockResponse().setBody(
                when {
                    path.startsWith("/list") -> "<div class=book><a href='novel/1'>Caf\u00e9 &amp; Sword</a><img src='/one.jpg'></div><div class=book><a href='novel/2'>Second</a><img src='http://192.168.0.9/x.jpg'></div><div class=book><a>Broken</a></div>"
                    path == "/find" -> "[{\"t\":\"Found \\u4e2d\",\"id\":7}]"
                    path.endsWith("?p=2") -> "<a class=c href=novel/1/3>Three</a><a class=c href=novel/1/2>Again</a>"
                    path.endsWith("?p=3") -> "<a class=c href=novel/1/4></a>"
                    path.startsWith("/novel/1/") -> "<div id=text><p onclick='x()'>Hello <b>there</b></p><script>bad()</script><img src='http://10.0.0.2/a.png'><img src='http://books.test/b.png'></div>"
                    else -> "<h1>A Title</h1><a class=c href=novel/1/1>One</a><a class=c href=novel/1/2>Two</a>"
                }
            )
        }
    }

    private suspend fun PluginSource.read(details: com.deathknell.vellumnovel.data.sources.RemoteNovelDetails, c: RemoteChapterRef) =
        fetchChapterRaw(details.novel, ChapterEntity(id = "c", novelId = details.novel.id, chapterIndex = c.index, title = c.title, sourceUrl = c.sourceUrl))

    @Test
    fun `list, search, book, chapters and text`() = PluginTestKit().use { kit ->
        runBlocking {
            val source = kit.source(whole)
            site(kit)
            val books = source.browse(2)
            assertEquals(listOf("Caf\u00e9 & Sword", "Second"), books.map { it.title })
            assertEquals("/list?page=2&latest=false&order=views&done=false&in=&out=x", kit.seen.last().path)
            assertEquals(kit.url("books.test", "/novel/1"), books[0].sourceUrl)
            assertEquals(kit.url("books.test", "/one.jpg") + "#vellum-plugin=made", books[0].coverUrl)
            assertNull("a cover in the home network is dropped", books[1].coverUrl)
            assertTrue(books[0].id.startsWith("ext_js_made_"))
            assertEquals("ext_js_made", books[0].sourceId)

            val found = source.search("two words", 3).single()
            assertEquals("Found \u4e2d", found.title)
            val sent = kit.seen.last()
            assertTrue(sent.getHeader("Content-Type")!!.startsWith("multipart/form-data; boundary="))
            val form = sent.body.readUtf8()
            assertTrue(form, form.contains("name=\"q\"\r\n\r\ntwo words\r\n") && form.contains("name=\"page\"\r\n\r\n3\r\n"))

            val details = source.loadDetails(books[0])
            assertEquals("A Title", details.novel.title)
            assertEquals("A. Writer", details.novel.author)
            assertEquals("One.\nTwo.", details.novel.synopsis)
            assertEquals("Magic,War", details.novel.tagsCsv)
            assertEquals("On hold", details.novel.status)
            assertEquals(books[0].id, details.novel.id)
            assertEquals(listOf("One", "Two", "Three", "Chapter 4"), details.chapters.map { it.title })
            assertEquals(listOf(0, 1, 2, 3), details.chapters.map { it.index })
            assertEquals(kit.url("books.test", "/novel/1/3"), details.chapters[2].sourceUrl)

            val text = source.read(details, details.chapters[0])
            assertTrue(text, text.contains("Hello <b>there</b>") && text.contains("b.png"))
            assertFalse(text, text.contains("bad()") || text.contains("10.0.0.2"))

            // A pasted link gives the same novel as the list does.
            assertEquals(books[0].id, source.search(kit.url("www.books.test", "/novel/1")).single().id)
        }
    }

    @Test
    fun `sorting, tags and Discover`() = PluginTestKit().use { kit ->
        runBlocking {
            val source = kit.source(whole)
            site(kit)
            assertEquals(listOf("order=views", "order=new", "@latest"), source.meta.orderBys.map { it.value })
            assertEquals(listOf("Magic", "Action", "War"), source.meta.genreTags.map { it.label })
            assertEquals(listOf(PluginOption.Kind.PICK, PluginOption.Kind.PLUS_MINUS, PluginOption.Kind.SWITCH), source.filters.map { it.kind })
            source.browseFiltered(1, "order=new", "genres=magic")
            assertEquals("/list?page=1&latest=false&order=new&done=false&in=magic&out=x", kit.seen.last().path)
            source.browseFiltered(1, "@latest", null)
            assertTrue(kit.seen.last().path!!.contains("latest=true"))
            assertEquals(setOf("tags"), source.discover(DiscoverQuery(sort = DiscoverSort.NEWEST, anyTags = listOf("magic"))).applied)
            assertTrue(kit.seen.last().path!!.contains("latest=true") && kit.seen.last().path!!.contains("in=magic"))
            assertEquals(emptySet<String>(), source.discover(DiscoverQuery(anyTags = listOf("magic", "war"))).applied)
            assertTrue(source.tryOut().inWords(), source.tryOut().novels == 2)
        }
    }

    @Test
    fun `paths that no address shows are kept`() = PluginTestKit().use { kit ->
        runBlocking {
            val source = kit.source(
                """async popularNovels() { return [{ name: 'N', path: 'id:5/ä?x=1' }]; }
                   async parseNovel(path) { return { name: path, chapters: [{ name: '2', path: 'c|2', chapterNumber: 2 }, { name: '1', path: 'c|1', chapterNumber: 1 }] }; }
                   async parseChapter(path) { return '<p>' + path + '</p>'; }
                   resolveUrl(path, isNovel) { return this.site + (isNovel ? 'book/5' : 'read/' + path.slice(2)); }"""
            )
            val book = source.browse().single()
            assertTrue(book.sourceUrl, book.sourceUrl.startsWith(kit.url("books.test", "/book/5") + "#"))
            val details = source.loadDetails(book)
            assertEquals("id:5/ä?x=1", details.novel.title)
            assertEquals("newest first is turned round", listOf("1", "2"), details.chapters.map { it.title })
            assertTrue(source.read(details, details.chapters[1]).contains("c|2"))
        }
    }

    @Test
    fun `the helpers do what plugins expect`() = PluginTestKit().use { kit ->
        fun say(work: String) = runBlocking { kit.source(saying(work)).browse().single().title }
        kit.answer = { MockResponse().setHeader("Content-Type", "text/html").setBody(Buffer().write("\u4e2d\u6587".toByteArray(charset("GBK")))) }
        val url = kit.url("books.test")
        assertEquals("\u4e2d\u6587", say("return say(await fetchText('$url', undefined, 'gbk'));"))
        assertEquals("\u4e2d\u6587", say("const b = await (await fetchApi('$url')).blob(); return say(await new Promise(ok => { const r = new FileReader(); r.onloadend = () => ok(r.result); r.readAsText(b, 'gbk'); }));"))
        assertEquals("1tDOxA==", say("return say(await fetchFile('$url'));"))
        assertEquals("%D6%D0|\u4e2d|%E4%B8%AD", say("const u = require('urlencode'); return say(u.encode('\u4e2d', 'gbk') + '|' + u.decode('%D6%D0', 'gbk') + '|' + u.encode('\u4e2d'));"))
        assertEquals("2024-02-29", say("return say(require('dayjs')('2024-03-01').subtract(1, 'day').format('YYYY-MM-DD'));"))
        assertEquals("p:hi", say("let o = ''; const { Parser } = require('htmlparser2'); const p = new Parser({ onopentag(n) { o += n + ':'; }, ontext(t) { o += t; } }); p.write('<p>hi</p>'); p.end(); return say(o);"))
        assertEquals(
            "secret",
            say("const { gcm } = require('@libs/aes'), { utf8ToBytes, bytesToUtf8 } = require('@libs/utils'); const k = new Uint8Array(32).fill(7), n = new Uint8Array(12).fill(1); return say(bytesToUtf8(gcm(k, n).decrypt(gcm(k, n).encrypt(utf8ToBytes('secret')))));")
        )
        assertEquals("Cloudflare is blocking requests. Try again later.", say("const e = require('@libs/pluginError'); try { e.checkResponse({ ok: false, status: 403 }); } catch (x) { return say(e.isPluginError(x) && x.code); }"))
        assertEquals("true,false,false", say("const { isUrlAbsolute: a } = require('@libs/isAbsoluteUrl'); return say([a('https://a.b/c'), a('/x'), a('')].join());"))
        assertEquals("AbortError", say("const c = new AbortController(); const p = fetchApi('$url', { signal: c.signal }); c.abort(); try { await p; } catch (e) { return say(e.name); }"))
        assertEquals("3", say("let n = 0; await new Promise(ok => { const t = setInterval(() => { if (++n === 3) { clearInterval(t); ok(); } }, 5); }); return say(n);"))
        assertEquals("ok", say("Promise.reject(new Error('nobody looks')); await new Promise(r => setTimeout(r, 5)); return say('ok');"))
        assertEquals("undefined", say("storage.set('a', 1, Date.now() - 5); return say(storage.get('a'));"))
        assertEquals("http://x.test/a%20b?q=%C3%A9&z=1", say("const u = new URL('/a b?q=é', 'http://x.test'); u.searchParams.append('z', 1); return say(u.href);"))
    }

    @Test
    fun `protocol buffers go there and back`() = PluginTestKit().use { kit ->
        kit.answer = { r -> MockResponse().setBody(r.body.clone()) }
        val title = runBlocking {
            kit.source(
                saying("const m = await require('@libs/fetch').fetchProto({ proto: 'syntax = \"proto3\"; message M { int32 n = 1; string s = 2; }', requestType: 'M', requestData: { n: 150, s: 'hi' }, responseType: 'M' }, '${kit.url("books.test")}'); return say(m.n + m.s);")
            ).browse().single().title
        }
        assertEquals("150hi", title)
    }

    @Test
    fun `failures are said in plain words`() = PluginTestKit().use { kit ->
        fun fails(work: String): PlainException = try {
            runBlocking { kit.source(saying(work)).browse() }
            throw AssertionError("should have failed: $work")
        } catch (e: PlainException) {
            e
        }
        val url = kit.url("books.test")
        // The plugin hides the error, the reader still hears of it.
        assertEquals(404, (fails("return (await fetchText('$url')) ? say('x') : [];") as SiteAnswerException).code)
        kit.answer = { MockResponse().setResponseCode(500) }
        assertEquals(PlainError.Kind.SITE_DOWN, fails("await fetchApi('$url'); null.x;").kind)
        kit.answer = { MockResponse().setResponseCode(429).setHeader("Retry-After", "1") }
        assertEquals(PlainError.Kind.BUSY, fails("await fetchApi('$url'); return [];").kind)
        kit.answer = { MockResponse().setBody("fine") }
        val changed = fails("await fetchApi('$url'); null.x;")
        assertEquals(PlainError.Kind.SITE_CHANGED, changed.kind)
        assertTrue(changed.message!!, changed.message!!.startsWith("The plugin for Made Up couldn't read the page."))
        assertTrue(changed.cause.toString(), changed.cause!!.message!!.contains("TypeError"))
        assertTrue(fails("throw require('@libs/pluginError').createPluginError(require('@libs/pluginError').PluginError.AuthRequired);").message!!.contains("log in"))
        assertTrue(fails("await require('@libs/fetch').fetchViaWebview('$url');").message!!.contains("inside a web page"))
        assertTrue(fails("await new Promise(() => {});").message!!.contains("couldn't read"))
        runBlocking {
            try {
                kit.source("async parseChapter() { return '<div> </div>'; }").let { s ->
                    s.fetchChapterRaw(s.loadDetails(com.deathknell.vellumnovel.data.local.NovelEntity("n", s.meta.id, "n", "N", sourceUrl = url)).novel, ChapterEntity(id = "c", novelId = "n", chapterIndex = 0, title = "c", sourceUrl = url + "c"))
                }
                fail()
            } catch (e: PlainException) {
                assertTrue(e.message!!.contains("no text"))
            }
        }
    }
}
