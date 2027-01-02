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

    @Test
    fun builtInReposArePreSeededAndProtected() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val tmp = Files.createTempDirectory("mplug_own").toFile()
        PluginTestKit().use { kit ->
            val manager = MediaPluginManager(tmp, libs(), kit.network, scope)
            manager.loaded()
            val ids = manager.lists.value.map { it.id }
            assertTrue(MediaPluginManager.SORA_LIST.id in ids)
            assertTrue(MediaPluginManager.MIRU_LIST.id in ids)
            // Built-in repos cannot be deleted.
            manager.removeList(MediaPluginManager.SORA_LIST.id)
            assertTrue(MediaPluginManager.SORA_LIST.id in manager.lists.value.map { it.id })
        }
        tmp.deleteRecursively()
        scope.cancel()
    }

    @Test
    fun soraRepoManifestAndModulesWorkInSandbox() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val tmp = Files.createTempDirectory("mplug_sora").toFile()
        PluginTestKit().use { kit ->
            val animeBase = kit.url("anime.test", "").trimEnd('/')
            val animeJs = """
                async function searchResults(keyword) {
                  const res = await fetchv2('$animeBase/api/search?q=' + encodeURIComponent(keyword));
                  const data = await res.json();
                  return JSON.stringify(data.items);
                }
                async function extractDetails(url) {
                  return JSON.stringify([{ description: 'Action anime', airdate: '2026' }]);
                }
                async function extractEpisodes(url) {
                  return JSON.stringify([
                    { number: 1, href: '$animeBase/watch/1' },
                    { number: 2, href: '$animeBase/watch/2' }
                  ]);
                }
                async function extractStreamUrl(url) {
                  return JSON.stringify({
                    streams: [{ title: '1080p', streamUrl: 'https://cdn.anime.example/ep1/master.m3u8', headers: { Referer: '$animeBase/', Cookie: 'secret=no' } }],
                    subtitles: [{ url: 'https://cdn.anime.example/ep1/en.vtt', label: 'English', lang: 'en' }]
                  });
                }
            """.trimIndent()
            val mangaJs = """
                async function searchResults(keyword) {
                  return [{ title: 'Sky Blade', image: 'https://cdn.manga.example/cover.jpg', href: 'https://manga.example/m/sky' }];
                }
                async function extractChapters(url) {
                  return [{ number: 1, href: 'https://manga.example/read/sky/1', title: 'Chapter 1' }];
                }
                async function extractImages(url) {
                  return ['https://cdn.manga.example/p1.jpg', 'https://cdn.manga.example/p2.jpg', 'http://127.0.0.1/bad.jpg'];
                }
            """.trimIndent()

            val animeManifestUrl = kit.url("sora.test", "/anime/manifest.json")
            val animeScriptUrl = kit.url("sora.test", "/anime/anime.js")
            val mangaManifestUrl = kit.url("sora.test", "/manga/manifest.json")
            val mangaScriptUrl = kit.url("sora.test", "/manga/manga.js")
            val modulesUrl = kit.url("sora.test", "/modules.json")

            kit.answer = { req ->
                when {
                    req.path == "/modules.json" -> MockResponse().setBody(
                        """{
                          "repo": { "name": "Demo Sora Repo" },
                          "modules": [
                            { "id": "demoanime", "name": "Demo Anime", "iconUrl": "$animeBase/icon.png", "category": "anime", "manifestUrl": "$animeManifestUrl", "sampleQuery": "naruto", "updated": "2026-12-27" },
                            { "id": "demomanga", "name": "Demo Manga", "iconUrl": "https://manga.example/icon.png", "category": "mangas", "manifestUrl": "$mangaManifestUrl", "sampleQuery": "sky", "updated": "2026-12-27" },
                            { "id": "skipnovel", "name": "Skip Novel", "category": "novels", "manifestUrl": "$mangaManifestUrl" }
                          ]
                        }"""
                    )
                    req.path == "/anime/manifest.json" -> MockResponse().setBody(
                        """{"sourceName":"Demo Anime","version":"1.2.0","language":"English (SUB/DUB)","baseUrl":"$animeBase/","scriptUrl":"$animeScriptUrl","type":"anime"}"""
                    )
                    req.path == "/anime/anime.js" -> MockResponse().setBody(animeJs)
                    req.path == "/manga/manifest.json" -> MockResponse().setBody(
                        """{"sourceName":"Demo Manga","version":"1.0.0","language":"English","baseUrl":"https://manga.example/","scriptUrl":"$mangaScriptUrl","type":"mangas"}"""
                    )
                    req.path == "/manga/manga.js" -> MockResponse().setBody(mangaJs)
                    req.path?.startsWith("/api/search") == true -> MockResponse().setBody(
                        """{"items":[{"title":"Railgun S","image":"https://cdn.anime.example/r.jpg","href":"$animeBase/show/railgun"}]}"""
                    )
                    else -> MockResponse().setResponseCode(404)
                }
            }

            val manager = MediaPluginManager(tmp, libs(), kit.network, scope)
            manager.loaded()
            val list = manager.openLink(modulesUrl)
            assertEquals("Demo Sora Repo", list.title)
            assertEquals(2, list.entries.size) // novels entry filtered out

            val animeEntry = list.entries.first { it.kind == "anime" }
            val animeTrial = manager.tryOut(animeEntry)
            assertTrue("Anime Sora trial failed: ${animeTrial.detail}", animeTrial.works)
            val animeInstalled = (manager.install(animeEntry, list) as MediaInstallResult.Done).plugin
            val animeAdapter = manager.adapter(animeInstalled.sourceId)!!
            val shows = animeAdapter.list(1)
            assertEquals("Railgun S", shows.single().title)
            val eps = animeAdapter.parts(shows.single())
            assertEquals(2, eps.size)
            val video = animeAdapter.open(shows.single(), eps.first()) as Playable.Video
            assertEquals("https://cdn.anime.example/ep1/master.m3u8", video.url)
            assertEquals("$animeBase/", video.headers["Referer"])
            assertFalse("Cookie header must be stripped", video.headers.keys.any { it.equals("Cookie", ignoreCase = true) })
            assertEquals(1, video.subtitles.size)

            val mangaEntry = list.entries.first { it.kind == "manga" }
            val mangaTrial = manager.tryOut(mangaEntry)
            assertTrue("Manga Sora trial failed: ${mangaTrial.detail}", mangaTrial.works)
            val mangaInstalled = (manager.install(mangaEntry, list) as MediaInstallResult.Done).plugin
            val mangaAdapter = manager.adapter(mangaInstalled.sourceId)!!
            val comics = mangaAdapter.search("sky", 1)
            assertEquals("Sky Blade", comics.single().title)
            val pages = mangaAdapter.open(comics.single(), mangaAdapter.parts(comics.single()).first()) as Playable.Pages
            assertEquals(2, pages.urls.size) // loopback URL stripped
        }
        tmp.deleteRecursively()
        scope.cancel()
    }

    @Test
    fun miruRepoExtensionsWorkInSandbox() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val tmp = Files.createTempDirectory("mplug_miru").toFile()
        PluginTestKit().use { kit ->
            val miruBase = kit.url("mirucomics.test", "").trimEnd('/')
            val miruMangaJs = """
                // ==MiruExtension==
                // @name         Miru Comics
                // @version      v0.1.2
                // @lang         en
                // @package      mirucomics.test
                // @type         manga
                // @webSite      $miruBase
                // ==/MiruExtension==

                export default class extends Extension {
                  async load() {
                    await this.registerSetting({ key: 'api', defaultValue: '$miruBase' });
                  }
                  async latest(page) {
                    const html = await this.request('/latest?p=' + page);
                    const cards = await this.querySelectorAll(html, '.card');
                    const out = [];
                    for (const c of cards) {
                      const link = await this.querySelector(c.content, 'a');
                      const img = await this.querySelector(c.content, 'img');
                      out.push({ title: link.text.trim(), url: link.getAttributeText('href'), cover: img.getAttributeText('src') });
                    }
                    return out;
                  }
                  async search(kw, page) { return this.latest(page); }
                  async detail(url) {
                    return { title: 'Star Quest', episodes: [{ title: 'Chapters', urls: [{ name: 'Ch 1', url: '/ch/1' }] }] };
                  }
                  async watch(url) {
                    return { urls: ['https://cdn.mirucomics.example/img/1.jpg', 'https://cdn.mirucomics.example/img/2.jpg'] };
                  }
                }
            """.trimIndent()

            val indexUrl = kit.url("miru.test", "/index.json")
            kit.answer = { req ->
                when (req.path) {
                    "/index.json" -> MockResponse().setBody(
                        """[
                          { "name": "Miru Comics", "package": "mirucomics.test", "version": "v0.1.2", "type": "manga", "lang": "en", "webSite": "$miruBase" },
                          { "name": "Skip Novel", "package": "novel.test", "version": "v0.1.0", "type": "fikushon", "lang": "en", "webSite": "$miruBase" }
                        ]"""
                    )
                    "/repo/mirucomics.test.js" -> MockResponse().setBody(miruMangaJs)
                    "/latest?p=1" -> MockResponse().setBody(
                        """<div class="card"><a href="/m/star">Star Quest</a><img src="/covers/star.jpg"/></div>"""
                    )
                    else -> MockResponse().setResponseCode(404)
                }
            }

            val manager = MediaPluginManager(tmp, libs(), kit.network, scope)
            manager.loaded()
            val list = manager.openLink(indexUrl)
            assertEquals(1, list.entries.size) // fikushon filtered out
            val entry = list.entries.single()
            assertEquals("manga", entry.kind)

            val trial = manager.tryOut(entry)
            assertTrue("Miru trial failed: ${trial.detail}", trial.works)
            val installed = (manager.install(entry, list) as MediaInstallResult.Done).plugin
            val adapter = manager.adapter(installed.sourceId)!!
            val items = adapter.list(1)
            assertEquals("Star Quest", items.single().title)
            assertTrue(items.single().cover.startsWith("$miruBase/covers/star.jpg#vellum-plugin=media_"))
            val parts = adapter.parts(items.single())
            assertEquals("Ch 1", parts.single().title)
            val opened = adapter.open(items.single(), parts.single()) as Playable.Pages
            assertEquals(2, opened.urls.size)
        }
        tmp.deleteRecursively()
        scope.cancel()
    }
}
