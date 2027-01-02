package com.deathknell.vellumnovel

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import com.deathknell.vellumnovel.data.media.MEDIA_USER_AGENT
import com.deathknell.vellumnovel.data.media.MediaCenter
import com.deathknell.vellumnovel.data.media.MediaKind
import com.deathknell.vellumnovel.data.media.MediaSection
import com.deathknell.vellumnovel.data.media.MediaSourceInfo
import com.deathknell.vellumnovel.data.media.Playable
import com.deathknell.vellumnovel.ui.navigation.Routes
import com.deathknell.vellumnovel.ui.screens.media.MediaItemScreen
import com.deathknell.vellumnovel.ui.screens.media.MediaScreen
import com.deathknell.vellumnovel.ui.screens.media.PictureReaderScreen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Asks the real sources the app reads by itself and verifies vellum-sources/my-repo.json.
 * Uses the app's real ImageLoader (with host-aware User-Agent headers) and allowHardware=false.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h806dp-xhdpi", application = VellumApplication::class)
class MediaLivePicturesTest : PictureTestBase() {
    private val media get() = container.media
    private val report = File("build/pictures/media-live.txt").apply { parentFile?.mkdirs() }

    private fun waitReal(ms: Long) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { settle(160); Thread.sleep(120) }
    }

    private fun line(text: String) = report.appendText(text + "\n")

    @Test
    fun everySourceTheAppReadsGivesSomethingThatOpens() = runBlocking {
        val native = media.sources.value.map { it.info }.filter { !it.opensSiteOnly }
        val failed = ArrayList<String>()
        for (s in native) {
            val got = runCatching { media.browse(s) }
            val list = got.getOrNull().orEmpty()
            if (list.isEmpty()) {
                line("${s.id}: nothing (${got.exceptionOrNull()?.message})")
                if (s.type != MediaSourceInfo.TYPE_YOUTUBE) failed += s.id
                continue
            }
            val item = list.first()
            val partsTry = runCatching { media.parts(item) }
            val parts = partsTry.getOrNull()
            if (parts.isNullOrEmpty()) { line("${s.id}: ${list.size} items, no parts: ${partsTry.exceptionOrNull()?.message}"); failed += s.id; continue }
            val openTry = runCatching { media.open(item, parts.first()) }
            val opened = openTry.getOrNull()
            if (opened == null) { line("${s.id}: open failed: ${openTry.exceptionOrNull()?.message}"); failed += s.id; continue }
            val what = when (opened) {
                is Playable.Pages -> "${opened.urls.size} pages, first ${opened.urls.firstOrNull()}"
                is Playable.Video -> "video ${opened.url} subtitles ${opened.subtitles.size}"
                is Playable.YouTube -> "youtube ${opened.videoId}"
                is Playable.Web -> "web ${opened.url}"
            }
            val picture = (opened as? Playable.Pages)?.urls?.firstOrNull() ?: item.cover
            if (picture.isNotBlank()) line("   picture ${picture.takeLast(60)}: " + runCatching {
                media.http.newCall(okhttp3.Request.Builder().url(picture).header("User-Agent", MEDIA_USER_AGENT).build()).execute().use { r ->
                    val bytes = r.body?.bytes() ?: ByteArray(0)
                    val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    "${r.code}, ${bytes.size} bytes, ${bmp?.width}x${bmp?.height}"
                }
            }.getOrElse { it.message })
            line("${s.id}: ${list.size} items, first \"${item.title}\" (${item.licence} ${item.year}), ${parts.size} parts, $what")
        }
        assertTrue("These built-in sources gave nothing that opens: $failed", failed.isEmpty())
    }

    @Test
    fun vellumSourcesRepoOpensEverySource() = runBlocking {
        val rawUrl = "https://raw.githubusercontent.com/DeathKnell837/vellum-sources/main/my-repo.json"
        val res = media.addRepo(rawUrl)
        assertTrue("Expected Added, got $res", res is MediaCenter.RepoAnswer.Added)
        val added = res as MediaCenter.RepoAnswer.Added
        assertTrue("Left out sources: ${added.leftOut}", added.leftOut.isEmpty())
        assertEquals(24, added.count)
        line("=== vellum-sources repo: ${added.name} (${added.count} sources) ===")

        val ua = "Mozilla/5.0 (Linux; Android 13; Infinix X6528) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        val repoSources = media.store.state.value.settings.repos.first { it.url == rawUrl }.sources
        val bad = ArrayList<String>()
        for (s in repoSources) {
            if (s.opensSiteOnly) {
                val status = runCatching {
                    media.http.newCall(okhttp3.Request.Builder().url(s.url).header("User-Agent", ua).build()).execute().use { r ->
                        val ok = r.code in 200..399
                        "${r.code} ok=$ok"
                    }
                }.getOrElse { "ERR ${it.message}" }
                line("site ${s.id} (${s.url}): $status")
                if (!status.contains("ok=true")) bad += "${s.id}:$status"
            } else {
                val items = runCatching { media.browse(s, 1) }.getOrNull().orEmpty()
                val first = items.firstOrNull()
                val parts = if (first != null) runCatching { media.parts(first) }.getOrNull().orEmpty() else emptyList()
                val opened = if (first != null && parts.isNotEmpty()) runCatching { media.open(first, parts.first()) }.getOrNull() else null
                line("native ${s.id}: items=${items.size} parts=${parts.size} opened=${opened != null}")
                if (items.isEmpty() || parts.isEmpty() || opened == null) bad += "${s.id}:items=${items.size},parts=${parts.size},open=${opened != null}"
            }
        }
        assertTrue("Some vellum-sources entries failed: $bad", bad.isEmpty())
    }

    @Test
    fun realPages() {
        // Use the app's REAL ImageLoader (with MEDIA_USER_AGENT interceptor) with software bitmaps for Robolectric.
        coil.Coil.setImageLoader(app.createImageLoader(allowHardware = false))
        // The app comes without sources of its own, so the starter list stands in.
        runBlocking { media.addRepo("https://raw.githubusercontent.com/DeathKnell837/VellumNovel/main/repos/starter.json") }
        runBlocking { media.sources.value.map { it.info }.filter { !it.opensSiteOnly && it.type != MediaSourceInfo.TYPE_YOUTUBE }.forEach { runCatching { media.browse(it) } } }

        show(Routes.COMICS) {
            com.deathknell.vellumnovel.ui.theme.SectionTheme(com.deathknell.vellumnovel.ui.theme.Section.COMICS) {
                androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                    MediaScreen(media, MediaSection.COMICS, {}, {}, { _, _ -> }, {}, startBrowsing = true)
                }
            }
        }
        waitForText("Pepper&Carrot", 30_000)
        waitReal(8000)
        capture("live_comics")

        show(Routes.WATCH) {
            com.deathknell.vellumnovel.ui.theme.SectionTheme(com.deathknell.vellumnovel.ui.theme.Section.WATCH) {
                androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                    MediaScreen(media, MediaSection.WATCH, {}, {}, { _, _ -> }, {}, startBrowsing = true)
                }
            }
        }
        compose.onNode(hasText("Movies")).performClick()
        waitReal(8000)
        capture("live_watch")

        val pepper = media.cached("my-peppercarrot")?.firstOrNull()
        if (pepper != null) {
            show { com.deathknell.vellumnovel.ui.theme.SectionTheme(com.deathknell.vellumnovel.ui.theme.Section.COMICS) { androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) { MediaItemScreen(media, pepper.key, {}, { _, _ -> }, {}, {}) } } }
            waitForText("Episode 1", 40_000)
            waitReal(5000)
            capture("live_pepper_item")

            show { com.deathknell.vellumnovel.ui.theme.SectionTheme(com.deathknell.vellumnovel.ui.theme.Section.COMICS) { androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) { PictureReaderScreen(media, pepper.key, 0, {}, {}) } } }
            waitReal(10_000)
            capture("live_reader_strip")
        }

        val film = media.cached("my-blender")?.firstOrNull()
        if (film != null) {
            show { com.deathknell.vellumnovel.ui.theme.SectionTheme(com.deathknell.vellumnovel.ui.theme.Section.WATCH) { androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) { MediaItemScreen(media, film.key, {}, { _, _ -> }, {}, {}) } } }
            waitReal(8000)
            capture("live_blender_item")
        }
        media.store.settings { it.copy(repos = emptyList()) }
        assertTrue(MediaKind.entries.size == 4)
    }

    @Test
    fun builtInSoraAndMiruReposLoadLive() = runBlocking {
        val pm = container.mediaPlugins
        pm.loaded()
        assertTrue("Built-in media.json should be empty", media.sources.value.isEmpty())

        val sora = pm.refreshList(com.deathknell.vellumnovel.data.media.MediaPluginManager.SORA_LIST.id)
        line("LIVE SORA: ${sora.entries.size} modules (manga=${sora.entries.count { it.kind == "manga" }}, anime=${sora.entries.count { it.kind == "anime" }}, movie=${sora.entries.count { it.kind == "movie" }})")
        assertTrue("Expected >100 Sora modules, got ${sora.entries.size}", sora.entries.size > 100)
        assertTrue(sora.entries.any { it.kind == "manga" })
        assertTrue(sora.entries.any { it.kind == "anime" })
        assertTrue(sora.entries.any { it.kind == "movie" })

        val miru = pm.refreshList(com.deathknell.vellumnovel.data.media.MediaPluginManager.MIRU_LIST.id)
        line("LIVE MIRU: ${miru.entries.size} plugins (manga=${miru.entries.count { it.kind == "manga" }}, anime=${miru.entries.count { it.kind == "anime" }}, movie=${miru.entries.count { it.kind == "movie" }})")
        assertTrue("Expected >100 Miru plugins, got ${miru.entries.size}", miru.entries.size > 100)
        assertTrue(miru.entries.any { it.kind == "manga" })
        assertTrue(miru.entries.any { it.kind == "anime" })

        val firstVisible = sora.entries.minBy { it.name.lowercase() }.name
        show {
            com.deathknell.vellumnovel.ui.theme.SectionTheme(com.deathknell.vellumnovel.ui.theme.Section.COMICS) {
                androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                    com.deathknell.vellumnovel.ui.screens.media.MediaPluginListScreen(
                        manager = pm,
                        listId = sora.id,
                        onBack = {},
                        onMessage = {}
                    )
                }
            }
        }
        waitForText(firstVisible, 15_000)
        settle(600)
        capture("live_sora_repo")
    }
}
