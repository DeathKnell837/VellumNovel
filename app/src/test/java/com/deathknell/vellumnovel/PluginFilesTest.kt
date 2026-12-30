package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.PluginTestKit.Companion.list
import com.deathknell.vellumnovel.PluginTestKit.Companion.saying
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.plugins.InstallResult
import com.deathknell.vellumnovel.data.plugins.PluginEntry
import com.deathknell.vellumnovel.data.plugins.PluginQuestion
import com.deathknell.vellumnovel.data.plugins.PluginRepo
import com.deathknell.vellumnovel.data.plugins.PluginManager
import com.deathknell.vellumnovel.data.plugins.PluginStore
import com.deathknell.vellumnovel.data.plugins.PluginVersion
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class PluginFilesTest {
    private val from = "https://raw.githubusercontent.com/Some/repo/plugins/v3.0.0/.dist/plugins.min.json".toHttpUrl()

    private fun refused(what: () -> Unit): String {
        try {
            what()
        } catch (e: PlainException) {
            return e.message.orEmpty()
        }
        fail("should have been refused")
        return ""
    }

    @Test
    fun `reads a list like LNReader's`() {
        val list = PluginRepo.parse(
            """[{"id":"royalroad","name":"Royal Road","site":"https://www.royalroad.com/","lang":"English","version":"2.3.6","url":"https://raw.example.com/rr.js","iconUrl":"https://raw.example.com/i.png"},
               {"id":"arabic","name":"Site","site":"https://a.example.com","lang":"\u200eالعربية","version":"1.0.0","url":"../.js/a.js","iconUrl":"","customJS":"https://x.example.com/c.js"}]""",
            from, "https://github.com/Some/repo"
        )
        assertEquals("github.com/some/repo", list.id)
        assertEquals(2, list.entries.size)
        assertEquals("العربية", list.entries[1].lang)
        assertEquals("https://raw.githubusercontent.com/Some/repo/plugins/v3.0.0/.js/a.js", list.entries[1].url)
        assertTrue(list.entries[1].wantsPageScript)
        assertEquals(0, list.leftOut)
    }

    @Test
    fun `bad entries are left out and counted`() {
        val good = """{"id":"a","name":"A","site":"https://a.example.com","version":"1","url":"https://a.example.com/a.js"}"""
        val list = PluginRepo.parse(
            """[$good, null, 5, "x", {}, {"id":"../../x","name":"A","site":"https://a.example.com","url":"https://a/a.js"},
                {"id":"b","name":"","site":"https://a.example.com","url":"https://a/a.js"},
                {"id":"c","name":"C","site":"http://192.168.0.1/","url":"https://a/a.js"},
                {"id":"d","name":"D","site":"file:///etc","url":"https://a/a.js"},
                {"id":"e","name":"E","site":"https://a.example.com"},
                {"id":"f","name":{"x":1},"site":"https://a.example.com","url":"https://a/a.js"},
                {"id":"a","name":"A new","site":"https://a.example.com","version":"1.1","url":"https://a.example.com/a2.js"}]""",
            from, "x"
        )
        assertEquals(listOf("A new"), list.entries.map { it.name })
        assertEquals(10, list.leftOut)
    }

    @Test
    fun `what is no list is said in plain words`() {
        assertTrue(refused { PluginRepo.parse("<!DOCTYPE html><html>", from, "x") }.contains("web page"))
        assertTrue(refused { PluginRepo.parse("{\"a\":1}", from, "x") }.contains("plugin list"))
        assertTrue(refused { PluginRepo.parse("[{\"id\"", from, "x") }.contains("plugin list"))
        assertTrue(refused { PluginRepo.parse("[]", from, "x") }.contains("empty"))
        assertTrue(refused { PluginRepo.parse("[{}]", from, "x") }.contains("another app"))
    }

    @Test
    fun `versions are compared as numbers`() {
        val sorted = listOf("0.9", "1.0.0-alpha", "1.0.0-alpha.2", "1.0.0-alpha.10", "1.0.0-beta", "1.0.0", "1.0.1", "1.2", "1.10.0", "2", "12.0.0")
        assertEquals(sorted, sorted.shuffled().sortedWith(PluginVersion))
        assertEquals(0, PluginVersion.compare("v1.2", "1.2.0+build7"))
        assertFalse(PluginVersion.isNewer("1.2.0", "1.2"))
        assertFalse(PluginVersion.isNewer("junk", "1.0"))
        assertTrue(PluginVersion.isNewer("99999999999999999999.0", "3"))
    }

    @Test
    fun `odd links are turned away before anything is asked`() = PluginTestKit().use { kit ->
        for (link in listOf("hello", "", "https://", "a b.com", "http://localhost/x.json", "http://192.168.1.5/plugins.json", "ftp://a.example.com/x", "http://10.0.2.2/.dist/plugins.min.json", kit.url("sneaky.test", "/p.json"))) {
            refused { runBlocking { kit.manager.openLink(link) } }
        }
        assertEquals(0, kit.seen.size)
    }

    @Test
    fun `a link to one plugin is looked into without network`() = PluginTestKit().use { kit ->
        runBlocking {
            kit.answer = { MockResponse().setBody(PluginTestKit.plugin("setUp() { try { fetchApi('http://books.test/x').catch(() => {}) } catch (e) {} }", "single", kit.url("books.test"))) }
            val list = kit.manager.openLink(kit.url("list.test", "/one.js"))
            assertEquals(listOf("single"), list.entries.map { it.id })
            assertEquals(1, kit.seen.size)
            val done = kit.manager.install(list.entries[0], list)
            assertTrue(done is InstallResult.Done)
        }
    }

    @Test
    fun `installs, updates, keeps notes, removes`() = PluginTestKit().use { kit ->
        runBlocking {
            val counts = saying("const n = (storage.get('n') || 0) + 1; storage.set('n', n); return say('one ' + n);")
            val first = (kit.add(counts, version = "1.9.0") as InstallResult.Done).plugin
            assertEquals("ext_js_made", first.sourceId)
            assertEquals("one 1", kit.manager.source(first.sourceId)!!.browse().single().title)
            assertEquals(64, first.sha256.length)

            val offered = list("list", PluginEntry("made", "Made Up", first.site, "", "1.10.0", "https://x.example.com/a.js"))
            assertEquals(1, kit.manager.updates(offered).size)
            assertEquals("another list can't offer an update", 0, kit.manager.updates(offered.copy(id = "other")).size)

            kit.manager.setEnabled("made", false)
            val second = (kit.add(counts.replace("one", "two"), version = "1.10.0") as InstallResult.Done).plugin
            assertFalse(second.enabled)
            assertEquals("two 2", kit.manager.source(second.sourceId)!!.browse().single().title)
            assertEquals(0, kit.manager.updates(offered).size)
            assertEquals(1, kit.folderOf(second).listFiles()!!.count { it.name.startsWith("code-") })

            // As after a restart of the app.
            assertEquals("1.10.0", PluginStore(kit.dir).find("made")!!.version)

            kit.manager.remove("made")
            assertFalse(kit.folderOf(second).exists())
            assertNull(kit.manager.source("ext_js_made"))
            assertEquals("one 1", kit.source(counts).browse().single().title)
        }
    }

    @Test
    fun `another site or another list needs a yes`() = PluginTestKit().use { kit ->
        runBlocking {
            kit.add("")
            val site = kit.add("", host = "elsewhere.test", version = "2.0.0") as InstallResult.Ask
            assertEquals(setOf(PluginQuestion.OTHER_SITE), site.questions)
            assertEquals("1.0.0", kit.manager.installed.value.single().version)
            val list = kit.add("", version = "2.0.0", listId = "other") as InstallResult.Ask
            assertEquals(setOf(PluginQuestion.OTHER_LIST), list.questions)
            assertTrue(kit.add("", host = "elsewhere.test", version = "2.0.0", yesTo = setOf(PluginQuestion.OTHER_SITE)) is InstallResult.Done)
            assertEquals(kit.url("elsewhere.test"), kit.manager.installed.value.single().site)
        }
    }

    @Test
    fun `notes don't go to a plugin of the same name from another list`() = PluginTestKit().use { kit ->
        runBlocking {
            kit.source(saying("storage.set('secret', 1); return say('ok');")).browse()
            kit.add(saying("return say(storage.get('secret'));"), version = "2.0.0", listId = "other", yesTo = setOf(PluginQuestion.OTHER_LIST))
            assertEquals("undefined", kit.manager.source("ext_js_made")!!.browse().single().title)
        }
    }

    @Test
    fun `code that is not what the list says is not added`() = PluginTestKit().use { kit ->
        assertTrue(refused { runBlocking { kit.add("", codeId = "other") } }.contains("calls itself \"other\""))
        assertTrue(refused { runBlocking { kit.add("", codeHost = "elsewhere.test") } }.contains("elsewhere.test"))
        assertTrue(refused { runBlocking { kit.add("setUp() { this.parseChapter = 5; }") } }.contains("leaves out"))
        assertTrue(refused { runBlocking { kit.add("setUp() { require('fs'); }") } }.contains("helper"))
        assertTrue(refused { runBlocking { kit.add("}}} not code {{{") } }.contains("can't start"))
        assertEquals(0, PluginStore(kit.dir).all().size)
    }

    @Test
    fun `changed code is not run`() = PluginTestKit().use { kit ->
        runBlocking {
            val plugin = (kit.add(saying("return say('fine');")) as InstallResult.Done).plugin
            kit.folderOf(plugin).listFiles()!!.first { it.name.startsWith("code-") }.appendText("\n// more")
            assertTrue(refused { runBlocking { kit.manager.source(plugin.sourceId)!!.browse() } }.contains("damaged"))
        }
    }

    @Test
    fun `lists are kept`() = PluginTestKit().use { kit ->
        runBlocking {
            kit.manager.keepList(list("a"))
            kit.manager.keepList(list("b"))
            kit.manager.keepList(list("a").copy(title = "New"))
            assertEquals(listOf("New", "List"), PluginStore(kit.dir).lists().map { it.title })
            kit.manager.removeList("a")
            kit.manager.removeList(PluginManager.OWN_LIST.id)
            assertEquals(listOf(PluginManager.OWN_LIST.id, "b"), kit.manager.lists.value.map { it.id })
            File(kit.dir, "lists.json").writeText("broken")
            assertEquals(0, PluginStore(kit.dir).lists().size)
        }
    }

    @Test
    fun `settings reach the plugin`() = PluginTestKit().use { kit ->
        runBlocking {
            val source = kit.source(
                "setUp() { this.hide = storage.get('hide'); this.pluginSettings = { hide: { type: 'Switch', label: 'Hide', value: false } }; }" +
                    saying("return say(this.hide);")
            )
            assertEquals("undefined", source.browse().single().title)
            assertEquals(JsonPrimitive(false), source.settings().single().value)
            source.setSetting("hide", JsonPrimitive(true))
            assertEquals("true", source.browse().single().title)
            assertEquals(JsonPrimitive(true), source.settings().single().value)
        }
    }
}
