package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.PluginTestKit.Companion.saying
import com.deathknell.vellumnovel.data.network.BrowserCheckRequiredException
import com.deathknell.vellumnovel.data.network.OpenedSites
import com.deathknell.vellumnovel.data.network.PageAnswer
import com.deathknell.vellumnovel.data.network.PageAsk
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.plugins.BoxLimits
import com.deathknell.vellumnovel.data.plugins.PublicAddresses
import com.deathknell.vellumnovel.data.plugins.WebLimits
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.MockResponse
import okio.Buffer
import okio.GzipSink
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetAddress

/** Plugins that try to get out. */
class PluginBoxTest {
    private fun say(kit: PluginTestKit, work: String, id: String = "made", host: String = "books.test"): String =
        runBlocking { kit.source(saying(work), id, host).browse().single().title }

    private fun refused(kit: PluginTestKit, work: String): Exception = try {
        val got = say(kit, work)
        throw AssertionError("should have failed, but said $got")
    } catch (e: PlainException) {
        e
    }

    /** What fetchApi told the plugin, or the status it got. */
    private fun reach(kit: PluginTestKit, url: String, more: String = "undefined") =
        say(kit, "try { return say('got ' + (await fetchApi('$url', $more)).status); } catch (e) { return say(e.message); }")

    @Test
    fun `nothing of Java, Android, files or the web page is there`() = PluginTestKit().use { kit ->
        assertEquals(
            "none:",
            say(kit, "return say('none:' + ['Java','java','Packages','Android','android','process','std','os','__host','window','document','XMLHttpRequest','WebSocket','importScripts','WebAssembly'].filter(n => typeof globalThis[n] !== 'undefined').join());")
        )
        assertEquals("no,no,no,no", say(kit, "return say(['fs','child_process','@libs/../storage','constructor'].map(n => { try { require(n); return 'yes'; } catch (e) { return 'no'; } }).join());"))
        val own = say(kit, "const seen = []; for (const o of [globalThis.__vellum, load, fetchApi, storage]) for (const k of Object.getOwnPropertyNames(o)) seen.push(k); return say(seen.join());")
        assertFalse(own, own.contains("getClass"))
        assertEquals("refused", say(kit, "try { await import('fs'); return say('in'); } catch (e) { return say('refused'); }"))
    }

    @Test
    fun `private addresses are refused`() {
        for (bad in listOf(
            "127.0.0.1", "10.1.2.3", "172.16.0.1", "172.31.255.255", "192.168.1.1", "169.254.169.254", "100.64.0.1", "0.0.0.0", "224.0.0.1", "255.255.255.255",
            "192.0.2.1", "198.18.0.1", "::1", "::", "fe80::1", "fc00::1", "fd12::1", "ff02::1", "::ffff:10.0.0.1", "64:ff9b::a00:1", "2002:a00:1::", "2001:db8::1", "2001::1", "::7f00:1"
        )) assertFalse(bad, PublicAddresses.allowsAddress(InetAddress.getByName(bad)))
        for (good in listOf("1.1.1.1", "104.16.0.1", "172.32.0.1", "100.128.0.1", "2606:4700::1111", "64:ff9b::101:101")) {
            assertTrue(good, PublicAddresses.allowsAddress(InetAddress.getByName(good)))
        }
        for (bad in listOf(
            "http://localhost/", "http://LOCALHOST./", "http://a.localhost/", "http://router/", "http://nas.local/", "http://box.lan/", "http://2130706433/", "http://0x7f.1/",
            "http://017700000001/", "http://[::1]/", "http://[::ffff:127.0.0.1]/", "https://a.example.com:22/", "http://127.0.0.1.:8080/"
        )) assertFalse(bad, runCatching { PublicAddresses.allowsUrl(bad.toHttpUrl()) }.getOrDefault(false))
        assertTrue(PublicAddresses.allowsUrl("https://www.royalroad.com/".toHttpUrl()))
    }

    @Test
    fun `a plugin can't reach the phone or the home network`() = PluginTestKit().use { kit ->
        val no = "does not let plugins"
        for (url in listOf("http://127.0.0.1:${kit.port}/", "http://localhost:${kit.port}/", "http://10.0.0.1/", "http://192.168.1.1/", "http://[::1]:${kit.port}/", kit.url("sneaky.test"), kit.url("mixed.test"))) {
            val said = reach(kit, url)
            assertTrue("$url: $said", said.contains(no))
        }
        for (url in listOf("file:///etc/hosts", "content://media", "ftp://books.test/", "data:text/plain,hi", "javascript:1", "")) {
            assertTrue(url, reach(kit, url).contains("Not a web address"))
        }
        assertEquals(0, kit.seen.size)
    }

    @Test
    fun `redirects are checked one by one`() = PluginTestKit().use { kit ->
        for (to in listOf("http://127.0.0.1:${kit.port}/secret", "http://192.168.0.1/", kit.url("sneaky.test", "/secret"), "http://localhost:${kit.port}/secret")) {
            kit.answer = { r -> if (r.path == "/go") MockResponse().setResponseCode(302).setHeader("Location", to) else MockResponse().setBody("SECRET") }
            assertTrue(to, reach(kit, kit.url("books.test", "/go")).contains("does not let plugins"))
        }
        assertTrue(kit.seen.none { it.path == "/secret" })
        kit.answer = { MockResponse().setResponseCode(302).setHeader("Location", "/again") }
        assertEquals("Too many redirects", reach(kit, kit.url("books.test", "/go")))
        assertEquals(9, kit.seen.size)
        kit.answer = { r -> if (r.path == "/go") MockResponse().setResponseCode(302).setHeader("Location", kit.url("other.test", "/end")) else MockResponse() }
        assertEquals("got 200", reach(kit, kit.url("books.test", "/go"), "{ headers: { Authorization: 'mine' } }"))
        assertEquals("mine", kit.seen.first().getHeader("Authorization"))
        assertNull(kit.seen.last().getHeader("Authorization"))
    }

    @Test
    fun `cookies of other sites are never sent or shown`() {
        val asked = ArrayList<String>()
        PluginTestKit(browserCookies = { url -> asked += url.host; listOf(cookie(url, "login", "of-${url.host}")) }).use { kit ->
            kit.answer = { MockResponse().addHeader("Set-Cookie", "fresh=1").addHeader("X-Fine", "yes") }
            val work = "const a = await fetchApi('${kit.url("www.books.test")}', { headers: { Cookie: 'mine=1', cookie: 'mine=2', Host: 'x', 'X-Forwarded-For': '1.1.1.1', 'User-Agent': 'x', Referer: 'http://ok.test/' } }); " +
                "await fetchApi('${kit.url("bank.test")}', { headers: { Cookie: 'mine=1' } }); await fetchApi('${kit.url("books.test", "/2")}'); await fetchApi('${kit.url("bank.test", "/2")}'); " +
                "return say([a.headers.get('set-cookie'), a.headers.get('x-fine'), [...a.headers.keys()].filter(k => k.includes('cookie')).length, typeof document].join());"
            assertEquals(",yes,0,undefined", say(kit, work))
            val sent = kit.seen.map { it.getHeader("Cookie") }
            assertEquals(listOf("login=of-www.books.test", null, "login=of-books.test", "fresh=1"), sent)
            assertTrue("only its own site was looked up: $asked", asked.all { it.endsWith("books.test") })
            val first = kit.seen.first()
            assertEquals("www.books.test:${kit.port}", first.getHeader("Host"))
            assertNull(first.getHeader("X-Forwarded-For"))
            assertTrue(first.getHeader("User-Agent")!!.startsWith("Mozilla"))
            assertEquals("http://ok.test/", first.getHeader("Referer"))
        }
    }

    @Test
    fun `two blogs on wordpress are two sites`() {
        PluginTestKit(browserCookies = { url -> listOf(cookie(url, "login", url.host)) }).use { kit ->
            kit.answer = { MockResponse().addHeader("Set-Cookie", "shared=1; Domain=wordpress.com").addHeader("Set-Cookie", "own=${it.getHeader("Host")!!.substringBefore('.')}") }
            val visit = "await fetchApi('${kit.url("one.wordpress.com")}'); await fetchApi('${kit.url("two.wordpress.com")}'); await fetchApi('${kit.url("one.wordpress.com")}'); return say('ok');"
            say(kit, visit, host = "one.wordpress.com")
            assertEquals(listOf("login=one.wordpress.com", null, "login=one.wordpress.com; shared=1; own=one"), kit.seen.map { it.getHeader("Cookie") })
        }
    }

    @Test
    fun `plugins don't share cookies or notes`() = PluginTestKit().use { kit ->
        kit.answer = { MockResponse().addHeader("Set-Cookie", "session=first") }
        say(kit, "await fetchApi('${kit.url("books.test")}'); storage.set('secret', 'of the first'); return say('ok');", id = "first")
        kit.seen.clear()
        val got = say(
            kit,
            "await fetchApi('${kit.url("books.test")}'); return say([storage.get('secret'), storage.get('first_DB_secret'), storage.get('../first/notes.json'), storage.getAllKeys().length].join());",
            id = "second"
        )
        assertEquals(",,,0", got)
        assertNull(kit.seen.single().getHeader("Cookie"))
        // Names that look like paths stay names.
        assertEquals("1", say(kit, "storage.set('../../first/notes.json', '1'); return say(storage.get('../../first/notes.json'));", id = "second"))
        assertTrue(kit.dir.resolve("plugins/first/notes.json").readText().contains("of the first"))
    }

    @Test
    fun `storage has a limit`() = PluginTestKit().use { kit ->
        assertTrue(say(kit, "try { for (let i = 0; ; i++) storage.set('k' + i, 'x'.repeat(10000)); } catch (e) { return say(e.message + ' ' + (storage.getAllKeys().length < 30)); }").contains("full true"))
        assertTrue(kit.dir.resolve("plugins/made/notes.json").length() < 600_000)
    }

    @Test
    fun `an endless loop is stopped and the plugin works again`() = PluginTestKit(box = BoxLimits(busyMs = 1_000, busyInAllMs = 2_000, callMs = 15_000)).use { kit ->
        for (loop in listOf("while (true) {}", "for (;;) { try { for (;;) {} } catch (e) {} }", "(function f() { Promise.resolve().then(f); })(); await new Promise(() => {});", "/^(a+)+$/.test('a'.repeat(50) + 'b')")) {
            val start = System.nanoTime()
            val e = refused(kit, "$loop; return say('done');")
            val took = (System.nanoTime() - start) / 1_000_000
            assertTrue("$loop: ${e.message}", e.message!!.contains("got stuck"))
            assertTrue("$loop took $took ms", took < 8_000)
        }
        // Many short bits of work count together.
        assertTrue(refused(kit, "for (;;) { const end = Date.now() + 200; while (Date.now() < end); await new Promise(r => setTimeout(r, 1)); }").message!!.contains("got stuck"))
        assertEquals("fine", say(kit, "return say('fine');"))
    }

    @Test
    fun `the runtime is let go when nobody uses it`() = PluginTestKit(box = BoxLimits(idleMs = 300)).use { kit ->
        runBlocking {
            val source = kit.source(saying("globalThis.n = (globalThis.n || 0) + 1; return say(n);"))
            assertEquals(listOf("1", "2"), List(2) { source.browse().single().title })
            delay(900)
            assertEquals("1", source.browse().single().title)
        }
    }

    @Test
    fun `an endless loop while being added is stopped`() = PluginTestKit(box = BoxLimits(busyMs = 1_000, busyInAllMs = 2_000, callMs = 15_000)).use { kit ->
        try {
            runBlocking { kit.add("setUp() { while (true) {} }") }
            fail()
        } catch (e: PlainException) {
            assertTrue(e.message!!.contains("got stuck"))
        }
    }

    @Test
    fun `eating memory or the stack only hurts the plugin`() = PluginTestKit().use { kit ->
        refused(kit, "const a = []; for (;;) a.push('x'.repeat(1e6) + a.length);")
        refused(kit, "let a = [1]; for (;;) a = a.concat(a);")
        assertTrue(say(kit, "try { new ArrayBuffer(2e9); return say('in'); } catch (e) { return say('no'); }") == "no")
        refused(kit, "const f = () => f() + 1; f();")
        refused(kit, "let a = []; for (let i = 0; i < 300000; i++) a = [a]; throw a;")
        refused(kit, "const a = []; a.push(a); Promise.reject(a); throw a;")
        // Too deep to be written down, but nothing in it is a novel, so either answer is fine.
        runCatching { say(kit, "let a = []; for (let i = 0; i < 100000; i++) a = [a]; return [{ name: 'x', path: a }];") }
        refused(kit, "throw new Proxy({}, { get() { throw 1; } });")
        assertEquals("fine", say(kit, "return say('fine');"))
    }

    @Test
    fun `answers have a limit, also packed ones`() = PluginTestKit(web = WebLimits(answerBytes = 100_000, callBytes = 250_000)).use { kit ->
        kit.answer = { MockResponse().setBody("x".repeat(200_000)) }
        assertEquals("The answer is too large", reach(kit, kit.url("books.test")))
        val packed = Buffer().also { b -> GzipSink(b).buffer().use { out -> repeat(500) { out.writeUtf8("0".repeat(100_000)) } } }
        kit.answer = { MockResponse().setHeader("Content-Encoding", "gzip").setBody(packed.clone()) }
        assertEquals("The answer is too large", reach(kit, kit.url("books.test")))
        kit.answer = { MockResponse().setBody("x".repeat(90_000)) }
        assertEquals("2 Too much data in one go", say(kit, "let n = 0; try { for (;;) { await fetchApi('${kit.url("books.test")}'); n++; } } catch (e) { return say(n + ' ' + e.message); }"))
    }

    @Test
    fun `requests have a limit in number and at once`() = PluginTestKit(web = WebLimits(callRequests = 20, atOnce = 3)).use { kit ->
        var now = 0
        var most = 0
        kit.answer = {
            synchronized(this) { now++; most = maxOf(most, now) }
            Thread.sleep(30)
            synchronized(this) { now-- }
            MockResponse()
        }
        assertEquals(
            "20",
            say(kit, "const all = await Promise.all(Array.from({ length: 60 }, () => fetchApi('${kit.url("books.test")}').then(() => 1, () => 0))); return say(all.reduce((a, b) => a + b));")
        )
        assertEquals(20, kit.seen.size)
        assertTrue("$most at once", most <= 3)
    }

    @Test
    fun `the human check comes through, whatever the plugin makes of it`() = PluginTestKit().use { kit ->
        kit.answer = { MockResponse().setResponseCode(403).setHeader("cf-mitigated", "challenge").setBody("<title>Just a moment...</title>") }
        for (work in listOf("await fetchApi('URL')", "try { await fetchApi('URL') } catch (e) {}", "const t = await fetchText('URL'); if (!t) return [];")) {
            val e = refused(kit, work.replace("URL", kit.url("books.test", "/list?page=1")) + "; return say('ok');") as BrowserCheckRequiredException
            assertEquals(kit.url("books.test", "/list?page=1"), e.targetUrl)
            assertEquals("Made Up", e.sourceName)
            assertEquals("asked only once", 1, kit.seen.size)
        }
        // Not its own site: passing that check by hand would not help the plugin, so nobody is sent there.
        assertTrue(reach(kit, kit.url("other.test")).contains("not the plugin's own site"))
    }

    @Test
    fun `an opened site is read through its page, but no other`() {
        val asks = ArrayList<PageAsk>()
        val sites = object : OpenedSites {
            var check = false
            override fun isOpen(url: HttpUrl) = true
            override fun opened(url: HttpUrl) = Unit
            override fun closed(url: HttpUrl) = Unit
            override suspend fun ask(what: PageAsk): PageAnswer {
                asks += what
                return if (check) PageAnswer(403, "", humanCheck = true) else PageAnswer(200, "from the page")
            }
        }
        PluginTestKit(openedSites = sites).use { kit ->
            kit.answer = { MockResponse().setResponseCode(403).setHeader("cf-mitigated", "challenge") }
            assertEquals("from the page", say(kit, "return say(await fetchText('${kit.url("books.test", "/a")}'));"))
            assertEquals(
                "from the page",
                say(kit, "return say(await fetchText('${kit.url("books.test", "/b")}', { method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded' }, body: 'x=1+2&y=%26' }));")
            )
            assertEquals(mapOf("x" to "1 2", "y" to "&"), asks.last().form)
            assertEquals("the plain way is not tried again at once", 0, kit.seen.size)
            assertTrue(reach(kit, kit.url("other.test")).contains("not the plugin's own site"))
            assertEquals(2, asks.size)
            sites.check = true
            assertTrue(refused(kit, "return say(await fetchText('${kit.url("books.test", "/a")}'));") is BrowserCheckRequiredException)
        }
    }

    @Test
    fun `a closed browser page stops the plugin at once`() = PluginTestKit().use { kit ->
        runBlocking {
            val source = kit.source(saying("while (true) {}"))
            val job = async(Dispatchers.IO) { source.browse() }
            delay(700)
            val start = System.nanoTime()
            job.cancelAndJoin()
            assertTrue((System.nanoTime() - start) / 1_000_000 < 1_500)
            try {
                job.await()
                fail()
            } catch (e: CancellationException) {
                // As it should be.
            }
            // Removing a plugin that is busy ends its call with words and not with a silent stop.
            val busy = async(Dispatchers.IO) { runCatching { source.browse() }.exceptionOrNull() }
            delay(700)
            kit.manager.remove("made")
            val e = busy.await()
            assertTrue("$e", e is PlainException && e.message!!.contains("removed"))
            assertFalse(kit.dir.resolve("plugins/made").exists())
        }
    }

    private fun cookie(url: HttpUrl, name: String, value: String) = Cookie.Builder().name(name).value(value).domain(url.host).build()
}
