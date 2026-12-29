package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.engine.LibraryBackupManager
import com.deathknell.vellumnovel.data.engine.VellumBackupSnapshot
import com.deathknell.vellumnovel.data.extensions.DynamicJsonSource
import com.deathknell.vellumnovel.data.extensions.ExtensionPresets
import com.deathknell.vellumnovel.data.extensions.ExtensionRepoParser
import com.deathknell.vellumnovel.data.extensions.VellumExtensionSpec
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.ExtensionRepoEntity
import com.deathknell.vellumnovel.data.local.InstalledExtensionEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionEngineTest {

    @Test
    fun specNormalization_enforcesExtPrefixAndParsesColor() {
        val spec = VellumExtensionSpec(
            id = "My-Cool Site!",
            name = "My Cool Site",
            accentColor = "#10B981",
            baseUrl = "https://example.com/"
        )
        assertEquals("ext_my_cool_site", spec.normalizedId())
        assertEquals("https://example.com", spec.normalizedBaseUrl())
        assertEquals(0xFF10B981L, spec.accentColorLong())
        assertEquals("MC", spec.resolvedIconLabel())

        val alreadyPrefixed = spec.copy(id = "ext_alpha")
        assertEquals("ext_alpha", alreadyPrefixed.normalizedId())
    }

    @Test
    fun repoParser_supportsIndexArrayAndSingleSpec() {
        val indexJson = """
            {
              "name": "Demo Repo",
              "description": "Free public sources",
              "sources": [
                { "id": "site_a", "name": "Site A", "baseUrl": "https://a.example.org" },
                { "id": "invalid", "name": "", "baseUrl": "https://bad.example.org" }
              ]
            }
        """.trimIndent()
        val parsedIndex = ExtensionRepoParser.parseRepoPayload(indexJson).getOrThrow()
        assertEquals("Demo Repo", parsedIndex.name)
        assertEquals(1, parsedIndex.sources.size)
        assertEquals("ext_site_a", parsedIndex.sources.first().id)

        val arrayJson = """[{"id":"b","name":"Site B","baseUrl":"https://b.example.org"}]"""
        val parsedArray = ExtensionRepoParser.parseRepoPayload(arrayJson, "Array Repo").getOrThrow()
        assertEquals("Array Repo", parsedArray.name)
        assertEquals(1, parsedArray.sources.size)

        val singleJson = """{"id":"c","name":"Site C","baseUrl":"https://c.example.org"}"""
        val parsedSingle = ExtensionRepoParser.parseRepoPayload(singleJson).getOrThrow()
        assertEquals(1, parsedSingle.sources.size)
        assertEquals("ext_c", parsedSingle.sources.first().id)
    }

    @Test
    fun repoParser_detectsTachiyomiApkAndLnReaderJsFormats() {
        val tachiyomiJson = """[{"name":"MangaFoo","pkg":"eu.kanade.tachiyomi.extension.en.foo","apk":"foo.apk","version":"1.2"}]"""
        val tRes = ExtensionRepoParser.parseRepoPayload(tachiyomiJson)
        assertTrue(tRes.isFailure)
        assertTrue(tRes.exceptionOrNull()!!.message!!.contains("another reader app"))

        val lnReaderJson = """[{"id":"foo","name":"Foo","site":"https://foo.example","pluginUrl":"https://foo.example/plugin.js"}]"""
        val lRes = ExtensionRepoParser.parseRepoPayload(lnReaderJson)
        assertTrue(lRes.isFailure)
        assertTrue(lRes.exceptionOrNull()!!.message!!.contains("another reader app"))
    }

    @Test
    fun autoDetect_classifiesMadaraCatalogAndBlog() {
        val madaraHtml = """<html><head><title>Star Novels - Read</title></head><body><div class="c-tabs-item__content wp-manga"></div></body></html>"""
        val (mSpec, mLabel) = ExtensionPresets.autoDetectSpec("https://starnovels.example.com", madaraHtml)
        assertTrue(mLabel.contains("Madara"))
        assertEquals("Star Novels", mSpec.name)
        assertTrue(mSpec.reverseChapters)

        val blogHtml = """<html><head><title>Quiet Serial</title></head><body><article class="entry-content"><p>Hello</p></article></body></html>"""
        val (bSpec, bLabel) = ExtensionPresets.autoDetectSpec("https://quiet.example.com", blogHtml)
        assertTrue(bLabel.contains("Blog"))
        assertEquals("", bSpec.contentSelector)
    }

    @Test
    fun dynamicJsonSource_parsesBrowseSearchDetailsReverseSkipAndChapter() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val base = server.url("").toString().trimEnd('/')
            val listHtml = """
                <html><body>
                  <div class="card">
                    <a class="title" href="/novel/sky-tower">Sky Tower</a>
                    <img data-src="/covers/sky.jpg" />
                    <span class="author">A. Writer</span>
                    <span class="rating">9.0</span>
                    <span class="chapters">42 chapters</span>
                    <a class="tag">Fantasy</a><a class="tag">Progression</a>
                  </div>
                </body></html>
            """.trimIndent()
            val detailHtml = """
                <html><body>
                  <h1>Sky Tower</h1>
                  <div class="desc">A grand climb.</div>
                  <ul class="toc">
                    <li class="locked"><a href="/ch/3">Ch 3 Paid</a></li>
                    <li><a href="/ch/2">Ch 2 Ascent</a></li>
                    <li><a href="/ch/1">Ch 1 Awakening</a></li>
                  </ul>
                </body></html>
            """.trimIndent()
            val chHtml = """
                <html><body>
                  <div class="chapter-body">
                    <div class="ad-banner">Buy coins!</div>
                    <p>The brass gate groaned open beneath the storm clouds.</p>
                    <p>Kael stepped onto the first obsidian stair and smiled.</p>
                  </div>
                </body></html>
            """.trimIndent()

            // Enqueue: browse, search(POST), detail, chapter
            server.enqueue(MockResponse().setBody(listHtml))
            server.enqueue(MockResponse().setBody(listHtml))
            server.enqueue(MockResponse().setBody(detailHtml))
            server.enqueue(MockResponse().setBody(chHtml))

            val spec = VellumExtensionSpec(
                id = "mock_novels",
                name = "Mock Novels",
                baseUrl = base,
                browseUrl = "{baseUrl}/browse?page={page}",
                searchUrl = "{baseUrl}/search",
                searchMethod = "POST",
                searchFormBody = mapOf("q" to "{rawQuery}"),
                listItemSelector = ".card",
                listTitleSelector = ".title",
                listUrlSelector = ".title",
                listCoverSelector = "img",
                listAuthorSelector = ".author",
                listRatingSelector = ".rating",
                listChaptersSelector = ".chapters",
                listTagsSelector = ".tag",
                detailTitleSelector = "h1",
                detailSynopsisSelector = ".desc",
                chapterItemSelector = ".toc li",
                chapterTitleSelector = "a",
                skipChapterSelector = ".locked",
                reverseChapters = true,
                contentSelector = ".chapter-body",
                removeSelectors = listOf(".ad-banner")
            )

            val source = DynamicJsonSource(spec, ResilientHttpClient())

            val browsed = source.browse(1)
            assertEquals(1, browsed.size)
            assertEquals("Sky Tower", browsed.first().title)
            assertEquals("$base/covers/sky.jpg", browsed.first().coverUrl)
            assertEquals(4.5f, browsed.first().rating, 0.01f)
            assertEquals(42, browsed.first().totalChapters)
            assertEquals("ext_mock_novels", browsed.first().sourceId)

            val searched = source.search("Sky", 1)
            assertEquals(1, searched.size)
            val req1 = server.takeRequest()
            val req2 = server.takeRequest()
            assertEquals("/browse?page=1", req1.path)
            assertEquals("POST", req2.method)
            assertTrue(req2.body.readUtf8().contains("q=Sky"))

            val details = source.loadDetails(browsed.first())
            assertEquals("A grand climb.", details.novel.synopsis)
            assertEquals(2, details.chapters.size) // skipped locked ch 3
            assertEquals("Ch 1 Awakening", details.chapters[0].title) // reversed order
            assertEquals("Ch 2 Ascent", details.chapters[1].title)

            val raw = source.fetchChapterRaw(
                details.novel,
                ChapterEntity(id = "c1", novelId = details.novel.id, chapterIndex = 0, title = "Ch 1", sourceUrl = details.chapters[0].sourceUrl)
            )
            assertTrue(raw.contains("brass gate groaned"))
            assertFalse(raw.contains("Buy coins"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun backupSnapshot_roundTripsExtensionReposAndInstalled() {
        val snapshot = VellumBackupSnapshot(
            extensionRepos = listOf(
                ExtensionRepoEntity(id = 1L, name = "My Repo", url = "https://repo.example/index.json", sourceCount = 2)
            ),
            installedExtensions = listOf(
                InstalledExtensionEntity(
                    id = "ext_demo",
                    name = "Demo Ext",
                    version = 2,
                    lang = "en",
                    baseUrl = "https://demo.example",
                    specJson = """{"id":"ext_demo","name":"Demo Ext","baseUrl":"https://demo.example"}"""
                )
            )
        )
        val encoded = LibraryBackupManager.encodeSnapshot(snapshot)
        val decoded = LibraryBackupManager.decodeSnapshot(encoded)
        assertEquals(1, decoded.extensionRepos.size)
        assertEquals("My Repo", decoded.extensionRepos.first().name)
        assertEquals(1, decoded.installedExtensions.size)
        assertEquals("ext_demo", decoded.installedExtensions.first().id)
        assertEquals(2, decoded.installedExtensions.first().version)
    }

    @Test
    fun headOk_fallsBackToGetOn403AndClassifiesCloudflareChallenge() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val client = ResilientHttpClient()
            val url = server.url("/check").toString()

            // Case 1: HEAD returns 405, fallback GET returns 200 -> online
            server.enqueue(MockResponse().setResponseCode(405))
            server.enqueue(MockResponse().setResponseCode(200).setBody("<html>ok</html>"))
            val (ok1, _) = client.headOk(url)
            assertTrue(ok1)
            assertEquals("HEAD", server.takeRequest().method)
            assertEquals("GET", server.takeRequest().method)

            // Case 2: HEAD returns 403, fallback GET returns 403 with cf-mitigated -> offline
            server.enqueue(MockResponse().setResponseCode(403))
            server.enqueue(
                MockResponse()
                    .setResponseCode(403)
                    .addHeader("cf-mitigated", "challenge")
                    .setBody("<html>Just a moment...</html>")
            )
            val (ok2, _) = client.headOk(url)
            assertFalse(ok2)
            assertEquals("HEAD", server.takeRequest().method)
            assertEquals("GET", server.takeRequest().method)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun autoDetect_extractsFaviconSearchFormAndNovelPageSelectors() {
        val homeHtml = """
            <html>
              <head>
                <title>Starlight Fiction | Free Web Novels</title>
                <link rel="apple-touch-icon" href="/icons/apple-180.png" />
              </head>
              <body>
                <form action="/find"><input name="keyword" type="text" /></form>
                <div class="novel-item"><a href="/b/1">One</a></div>
                <div class="novel-item"><a href="/b/2">Two</a></div>
                <div class="novel-item"><a href="/b/3">Three</a></div>
              </body>
            </html>
        """.trimIndent()
        val (spec, label) = ExtensionPresets.autoDetectSpec("https://starlight.example.org", homeHtml)
        assertEquals("https://starlight.example.org/icons/apple-180.png", spec.iconUrl)
        assertEquals("https://starlight.example.org/find?keyword={query}", spec.searchUrl)
        assertEquals(".novel-item", spec.listItemSelector)
        assertTrue(label.contains("3 items"))

        val novelHtml = """
            <html><body>
              <div class="book-cover"><img data-src="/img/cover1.jpg" /></div>
              <a href="/author/lin">S. Lin</a>
              <div class="synopsis">A sweeping fantasy tale of sky ships and forgotten runes across seven storms.</div>
              <a href="/genre/fantasy">Fantasy</a>
              <ul class="chapters">
                <li><a href="/chapter/1">Chapter 1</a></li>
                <li><a href="/chapter/2">Chapter 2</a></li>
              </ul>
            </body></html>
        """.trimIndent()
        val (refined, summary) = ExtensionPresets.autoDetectFromNovelPage("https://starlight.example.org/b/1", novelHtml, spec)
        assertEquals(".book-cover img", refined.detailCoverSelector)
        assertEquals("a[href*='/author/']", refined.detailAuthorSelector)
        assertTrue(summary.contains("2 chapters"))
    }

    @Test
    fun dynamicJsonSource_usesOpenGraphAndChapterFallbackWhenSelectorsEmpty() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val base = server.url("").toString().trimEnd('/')
            val detailHtml = """
                <html>
                  <head>
                    <meta property="og:image" content="/covers/og-hero.jpg" />
                    <meta property="og:description" content="Fallback OG synopsis." />
                  </head>
                  <body>
                    <h1>Cloud Citadel</h1>
                    <a href="/author/maya">Maya</a>
                    <a href="/ch-1">Chapter 1: Dawn</a>
                    <a href="/ch-2">Chapter 2: Gate</a>
                    <a href="/ch-3">Next</a>
                  </body>
                </html>
            """.trimIndent()
            server.enqueue(MockResponse().setBody(detailHtml))

            val spec = VellumExtensionSpec(
                id = "og_demo",
                name = "OG Demo",
                baseUrl = base
            )
            val source = DynamicJsonSource(spec, ResilientHttpClient())
            val stub = com.deathknell.vellumnovel.data.local.NovelEntity(
                id = "ext_og_demo_1",
                sourceId = "ext_og_demo",
                externalId = "1",
                title = "Cloud Citadel",
                sourceUrl = "$base/novel/cloud-citadel"
            )
            val details = source.loadDetails(stub)
            assertEquals("$base/covers/og-hero.jpg", details.novel.coverUrl)
            assertEquals("Fallback OG synopsis.", details.novel.synopsis)
            assertEquals("Maya", details.novel.author)
            assertEquals(2, details.chapters.size) // filtered out "Next" nav link
            assertEquals("Chapter 1: Dawn", details.chapters[0].title)
        } finally {
            server.shutdown()
        }
    }
}
