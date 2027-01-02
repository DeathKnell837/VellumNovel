package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.media.MediaInstallResult
import com.deathknell.vellumnovel.data.media.MediaPluginEntry
import com.deathknell.vellumnovel.data.media.MediaPluginList
import com.deathknell.vellumnovel.data.media.MediaPluginManager
import com.deathknell.vellumnovel.data.media.Playable
import com.deathknell.vellumnovel.data.plugins.PluginLibs
import com.deathknell.vellumnovel.data.plugins.PluginPictures
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MediaPluginTest {

    private fun libs(): PluginLibs {
        val dir = listOf(File("../app/src/main/assets/plugin-libs"), File("app/src/main/assets/plugin-libs")).first { it.isDirectory }
        return PluginLibs { name -> File(dir, name).readText() }
    }

    @Test
    fun sandboxedMediaPluginListsSearchesOpensAndBlocksBadUrls() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val tmp = Files.createTempDirectory("mplug_test").toFile()
        PluginTestKit().use { kit ->
            val pluginCode = """
                exports.default = {
                  id: 'demo-comic',
                  name: 'Demo Comic',
                  kind: 'manga',
                  site: 'https://comics.example',
                  lang: 'en',
                  version: '1.0.0',
                  imageRequestInit: { headers: { Referer: 'https://comics.example/' } },
                  async list(page) {
                    if (page !== 1) return [];
                    return [{ id: 's1', title: 'Lantern Tale', cover: 'https://cdn.comics.example/c1.jpg', summary: 'Demo', year: '2026' }];
                  },
                  async search(words) {
                    return String(words).toLowerCase().includes('lantern')
                      ? [{ id: 's1', title: 'Lantern Tale', cover: 'https://cdn.comics.example/c1.jpg' }]
                      : [];
                  },
                  async parts() {
                    return [
                      { id: 'ch2', title: 'Chapter 2', index: 1 },
                      { id: 'ch1', title: 'Chapter 1', index: 0 }
                    ];
                  },
                  async open(item, part) {
                    if (part.id === 'evil-video') return { video: 'file:///etc/passwd' };
                    return { pages: ['https://cdn.comics.example/p1.jpg', 'http://127.0.0.1/secret.jpg', 'file:///data/data/secret.png'] };
                  }
                };
            """.trimIndent()
            val listUrl = kit.url("plugins.test", "/plugins.json")
            val codeUrl = kit.url("plugins.test", "/demo-comic.js")
            kit.answer = { req ->
                when (req.path) {
                    "/plugins.json" -> MockResponse().setBody(
                        """{"name":"Test Repo","plugins":[{"id":"demo-comic","name":"Demo Comic","kind":"manga","site":"https://comics.example","version":"1.0.0","url":"$codeUrl"}]}"""
                    )
                    "/demo-comic.js" -> MockResponse().setBody(pluginCode)
                    else -> MockResponse().setResponseCode(404)
                }
            }

            val manager = MediaPluginManager(tmp, libs(), kit.network, scope)
            manager.loaded()

            val list: MediaPluginList = manager.openLink(listUrl)
            assertEquals("Test Repo", list.title)
            assertEquals(1, list.entries.size)
            val entry: MediaPluginEntry = list.entries.single()

            // Trial runs closed-in before install.
            val trial = manager.tryOut(entry)
            assertTrue("Trial should pass: ${trial.detail}", trial.works)
            assertEquals(1, trial.itemCount)
            assertEquals(2, trial.partCount)
            assertTrue(trial.hasCover)

            // Install & verify adapter behavior.
            val res = manager.install(entry, list)
            assertTrue(res is MediaInstallResult.Done)
            val installed = (res as MediaInstallResult.Done).plugin
            val adapter = manager.adapter(installed.sourceId)!!

            val items = adapter.list(1)
            assertEquals(1, items.size)
            assertEquals("media_demo-comic", PluginPictures.pluginOf(items.first().cover.toHttpUrl()))

            val hits = adapter.search("lantern", 1)
            assertEquals(1, hits.size)
            assertTrue(adapter.search("missing", 1).isEmpty())

            val parts = adapter.parts(items.first())
            assertEquals(listOf("Chapter 1", "Chapter 2"), parts.map { it.title })

            // Only public HTTPS page URL survives; loopback and file:// are stripped.
            val opened = adapter.open(items.first(), parts.first()) as Playable.Pages
            assertEquals(1, opened.urls.size)
            assertTrue(opened.urls.first().startsWith("https://cdn.comics.example/p1.jpg#vellum-plugin=media_demo-comic"))

            // Blocked file:// video URL throws.
            val blocked = runCatching { adapter.open(items.first(), com.deathknell.vellumnovel.data.media.MediaPart("evil-video", "Evil", 2)) }
            assertTrue(blocked.isFailure)

            // Toggle off/on and remove.
            manager.setEnabled("demo-comic", false)
            assertFalse(manager.installed.value.first().enabled)
            manager.setEnabled("demo-comic", true)
            assertTrue(manager.installed.value.first().enabled)
            manager.remove("demo-comic")
            assertTrue(manager.installed.value.isEmpty())
        }
        tmp.deleteRecursively()
        scope.cancel()
    }

    @Test
    fun starterPluginRepoFilesParseAndValidateInSandbox() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val tmp = Files.createTempDirectory("mplug_starter").toFile()
        val repoDir = listOf(File("../repos/media-plugins"), File("repos/media-plugins")).first { it.isDirectory }
        val manifest = File(repoDir, "plugins.json").readText()
        val parsed = MediaPluginManager.parseList(manifest, "https://example.com/repos/media-plugins/plugins.json".toHttpUrl(), "https://example.com/plugins.json")
        assertEquals(2, parsed.entries.size)

        PluginTestKit().use { kit ->
            val manager = MediaPluginManager(tmp, libs(), kit.network, scope)
            manager.loaded()
            kit.answer = { req ->
                when {
                    req.path?.endsWith("/plugins.json") == true -> MockResponse().setBody(manifest)
                    req.path?.endsWith("/starter-comic.js") == true -> MockResponse().setBody(File(repoDir, "starter-comic.js").readText())
                    req.path?.endsWith("/starter-watch.js") == true -> MockResponse().setBody(File(repoDir, "starter-watch.js").readText())
                    else -> MockResponse().setResponseCode(404)
                }
            }
            val list = manager.openLink(kit.url("plugins.test", "/plugins.json"))
            assertEquals(2, list.entries.size)
            for (entry in list.entries) {
                val res = manager.install(entry, list)
                assertTrue("Starter plugin ${entry.id} should pass contract verification", res is MediaInstallResult.Done)
            }
            assertEquals(2, manager.installed.value.size)
        }
        tmp.deleteRecursively()
        scope.cancel()
    }
}
