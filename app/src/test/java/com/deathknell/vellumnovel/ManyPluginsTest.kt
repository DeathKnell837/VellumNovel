package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.network.OfflineException
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.plugins.PluginEntry
import com.deathknell.vellumnovel.data.plugins.PluginManager
import com.deathknell.vellumnovel.data.plugins.PluginTest
import com.deathknell.vellumnovel.data.plugins.PluginTests
import com.deathknell.vellumnovel.data.plugins.TestRun
import com.deathknell.vellumnovel.data.sources.Pins
import com.deathknell.vellumnovel.data.sources.SourceTrial
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** Testing many plugins before any is added, and adding the ones the reader ticked. All sites here are made up. */
class ManyPluginsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val file = File.createTempFile("tests", ".json").apply { delete() }

    @After
    fun tidy() { scope.cancel(); file.delete() }

    private fun entry(id: String, version: String = "1.0.0") = PluginEntry(id, "Plugin $id", "https://$id.test/", "English", version, "https://list.test/$id.js")
    private val works = SourceTrial(null, novels = 5)
    private fun PluginTests.of(list: String = "l") = found.value[list].orEmpty()
    private suspend fun PluginTests.done() = withTimeout(20_000) { run.first { it == null } }

    // ---- with the real plugin engine ----

    private val good = """
        async popularNovels() { return [{ name: "The Lantern", path: "lantern" }]; }
        async parseNovel(path) { return { path, name: "The Lantern", summary: "A light.", chapters: [{ name: "One", path: "lantern/1" }] }; }
        async parseChapter(path) { return "<p>" + "The lamp burned all night long. ".repeat(20) + "</p>"; }
    """
    private val asks = """async popularNovels() { return [{ name: await fetchText(this.site + "list"), path: "x" }]; }"""

    private fun PluginTestKit.offer(bodies: Map<String, String>) = PluginTestKit.list(
        "list", *bodies.keys.map { PluginEntry(it, "Plugin $it", url("$it.test"), "English", "1.0.0", url("list.test", "/$it.js")) }.toTypedArray()
    ).also {
        answer = { r ->
            val id = r.path.orEmpty().trim('/').removeSuffix(".js")
            val body = bodies[id]
            when {
                body != null -> MockResponse().setBody(PluginTestKit.plugin(body, id, url("$id.test")))
                r.path == "/list" -> MockResponse().setResponseCode(403).setHeader("cf-mitigated", "challenge").setBody("<title>Just a moment...</title>")
                else -> MockResponse().setResponseCode(404)
            }
        }
    }

    @Test
    fun `plugins are tried without being added, then added from what was tested`() = PluginTestKit().use { kit ->
        runBlocking {
            val list = kit.offer(mapOf("good" to good, "bad" to "", "asks" to asks, "crash" to "setUp() { throw new Error('no'); }"))
            val (yes, no, check, crash) = list.entries
            assertTrue(kit.manager.tryOut(yes).works)
            assertEquals(SourceTrial.Step.LIST, kit.manager.tryOut(no).failedAt)
            assertNotNull(PlainError.siteCheck(kit.manager.tryOut(check).error))
            assertTrue(runCatching { kit.manager.tryOut(crash) }.exceptionOrNull() is PlainException)
            assertEquals("nothing was added", emptyList<String>(), kit.manager.installed.value.map { it.id })

            // From here on there is no internet for the tested ones, and they can still be added.
            kit.answer = { MockResponse().setResponseCode(404) }
            val problems = CopyOnWriteArrayList<String>()
            val added = kit.manager.installAll(listOf(yes, check, no), list) { e, problem -> if (problem != null) problems += e.id }
            assertEquals(2, added)
            assertEquals(listOf("bad"), problems.toList())
            assertEquals(setOf("good", "asks"), kit.manager.installed.value.mapTo(HashSet()) { it.id })
            assertNull(kit.manager.adding.value)
            val source = kit.manager.source(kit.manager.installed.value.first { it.id == "good" }.sourceId)!!
            assertEquals("The Lantern", source.browse().first().title)
        }
    }

    @Test
    fun `one that moved to another site waits for the reader`() = PluginTestKit().use { kit ->
        runBlocking {
            val list = kit.offer(mapOf("good" to good))
            kit.manager.installAll(list.entries, list)
            val moved = list.entries.first().copy(site = kit.url("elsewhere.test"), version = "2.0.0")
            var problem: Exception? = null
            assertEquals(0, kit.manager.installAll(listOf(moved), list) { _, e -> problem = e })
            assertTrue(problem is PlainException)
            assertEquals("1.0.0", kit.manager.installed.value.single().version)
        }
    }

    @Test
    fun `many plugins used one after another keep working`() = PluginTestKit().use { kit ->
        runBlocking {
            val list = kit.offer((1..9).associate { "p$it" to good })
            assertEquals(9, kit.manager.installAll(list.entries, list))
            repeat(2) { kit.manager.sources.value.forEach { assertEquals("The Lantern", it.browse().first().title) } }
            kit.manager.removeAll(setOf("p1", "p2"))
            assertEquals(7, kit.manager.installed.value.size)
        }
    }

    // ---- the run itself ----

    @Test
    fun `results are sorted and kept`() = runBlocking {
        var time = 0L
        val tests = PluginTests(file, scope, { e ->
            when (e.id) {
                "ok" -> works
                "part" -> SourceTrial(SourceTrial.Step.TEXT, novels = 5)
                else -> throw PlainException("It is broken.")
            }
        }, { true }, { time })
        tests.start("l", listOf(entry("ok"), entry("part"), entry("dead")))
        tests.done()
        assertEquals(PluginTest.Result.WORKS, tests.of()["ok"]?.result)
        assertEquals(PluginTest.Result.FAILS, tests.of()["part"]?.result)
        assertEquals("It is broken.", tests.of()["dead"]?.words)
        val later = PluginTests(file, scope, { works }, { true })
        withTimeout(5_000) { later.found.first { it["l"]?.size == 3 } }
        assertEquals(tests.found.value, later.found.value)
    }

    @Test
    fun `it can be paused, goes on, and stops`() = runBlocking {
        val asked = AtomicInteger()
        val gate = CompletableDeferred<Unit>()
        val tests = PluginTests(file, scope, { asked.incrementAndGet(); gate.await(); works }, { true })
        tests.start("l", (1..10).map { entry("p$it") })
        withTimeout(5_000) { while (asked.get() < PluginManager.AT_ONCE) delay(10) }
        delay(100)
        assertEquals("only a few at a time", PluginManager.AT_ONCE, asked.get())
        tests.pause()
        gate.complete(Unit)
        withTimeout(5_000) { tests.run.first { it?.done == PluginManager.AT_ONCE } }
        delay(150)
        assertEquals("nothing new while paused", PluginManager.AT_ONCE, asked.get())
        tests.goOn()
        tests.done()
        assertEquals(10, tests.of().size)

        val stuck = PluginTests(File(file.path + "2"), scope, { CompletableDeferred<SourceTrial>().await() }, { true })
        stuck.start("l", listOf(entry("x")))
        stuck.stop()
        assertNull(stuck.run.value)
    }

    @Test
    fun `offline is not the plugin's fault`() = runBlocking {
        var online = true
        val asked = AtomicInteger()
        val tests = PluginTests(file, scope, { if (asked.incrementAndGet() == 2) { online = false; throw OfflineException() }; works }, { online })
        tests.start("l", (1..5).map { entry("p$it") })
        withTimeout(5_000) { tests.run.first { it?.phase == TestRun.Phase.OFFLINE } }
        online = true
        tests.done()
        assertEquals(5, tests.of().size)
        assertTrue(tests.of().values.all { it.works })
    }

    @Test
    fun `when nothing answers it stops and blames nobody`() = runBlocking {
        val tests = PluginTests(file, scope, { SourceTrial(SourceTrial.Step.LIST, error = java.net.ConnectException()) }, { true })
        tests.start("l", (1..20).map { entry("p$it") })
        withTimeout(5_000) { tests.run.first { it?.phase == TestRun.Phase.NO_ANSWER } }
        delay(200)
        assertTrue("${tests.of().size}", tests.of().size < PluginManager.AT_ONCE)
        tests.stop()
    }

    // ---- pins ----

    @Test
    fun `pinned sources come first, or alone, but never leave a page empty`() {
        val kit = PluginTestKit()
        kit.use {
            runBlocking {
                val list = kit.offer(mapOf("a" to good, "b" to good, "c" to good))
                kit.manager.installAll(list.entries, list)
            }
            val all = kit.manager.sources.value
            val b = all.first { it.plugin.id == "b" }
            assertEquals(b, Pins(setOf(b.meta.id)).choose(all).first())
            assertEquals(3, Pins(setOf(b.meta.id)).choose(all).size)
            assertEquals(listOf(b), Pins(setOf(b.meta.id), only = true).choose(all))
            assertEquals(2, Pins(setOf(b.meta.id), only = true).choose(all - b).size)
            assertFalse(Pins(only = true).choose(all).isEmpty())
        }
    }

    @Test
    fun `the built-in list can not be removed`() = PluginTestKit().use { kit ->
        runBlocking {
            kit.manager.loaded()
            assertEquals(listOf(PluginManager.OWN_LIST), kit.manager.lists.value)
            kit.manager.removeList(PluginManager.OWN_LIST.id)
            assertEquals(1, kit.manager.lists.value.size)
        }
    }
}
