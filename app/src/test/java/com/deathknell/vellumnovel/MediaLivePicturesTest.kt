package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.media.MediaKind
import com.deathknell.vellumnovel.data.media.MediaSourceInfo
import com.deathknell.vellumnovel.data.media.Playable
import com.deathknell.vellumnovel.ui.navigation.Routes
import com.deathknell.vellumnovel.ui.screens.media.MediaItemScreen
import com.deathknell.vellumnovel.ui.screens.media.MediaScreen
import com.deathknell.vellumnovel.ui.screens.media.PictureReaderScreen
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Asks the real sources the app reads by itself (not the site ones) and draws the real pages.
 * Runs with the other picture tests on the build machine. Writes what each source gave to media-live.txt.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h806dp-xhdpi", application = VellumApplication::class)
class MediaLivePicturesTest : PictureTestBase() {
    private val media get() = container.media
    private val report = File("build/pictures/media-live.txt").apply { parentFile?.mkdirs() }

    /** Pictures and pages come over the real network, so this waits real time too. */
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
                // The build machine is often turned away by YouTube's feed; a phone is not. Reported, not failed.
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
                media.http.newCall(okhttp3.Request.Builder().url(picture).header("User-Agent", com.deathknell.vellumnovel.data.media.MEDIA_USER_AGENT).build()).execute().use { r ->
                    val bytes = r.body?.bytes() ?: ByteArray(0)
                    val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    "${r.code}, ${bytes.size} bytes, ${bmp?.width}x${bmp?.height}"
                }
            }.getOrElse { it.message })
            line("${s.id}: ${list.size} items, first \"${item.title}\" (${item.licence} ${item.year}), ${parts.size} parts, $what")
            if (opened is Playable.Video) {
                val code = runCatching {
                    media.http.newCall(okhttp3.Request.Builder().url(opened.url).header("User-Agent", com.deathknell.vellumnovel.data.media.MEDIA_USER_AGENT).header("Range", "bytes=0-1023").build()).execute().use { "${it.code} ${it.header("Content-Type")} ${it.header("Content-Length")}" }
                }.getOrElse { it.message }
                line("   file answers: $code")
            }
        }
        val hits = media.searchAll("the")
        line("search 'the': " + hits.joinToString { "${it.source.id}=${it.items.size}${if (it.failed) "(failed)" else ""}" })
        assertTrue("These sources gave nothing that opens: $failed", failed.isEmpty())
    }

    @Test
    fun realPages() {
        // The picture tests can't draw hardware pictures, so this test loads them the plain way.
        coil.Coil.setImageLoader(coil.ImageLoader.Builder(app).allowHardware(false).build())
        runBlocking { media.sources.value.map { it.info }.filter { !it.opensSiteOnly && it.type != MediaSourceInfo.TYPE_YOUTUBE }.forEach { runCatching { media.browse(it) } } }
        show(Routes.WATCH) {
            com.deathknell.vellumnovel.ui.theme.SectionTheme(com.deathknell.vellumnovel.ui.theme.Section.WATCH) {
                androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                    MediaScreen(media, com.deathknell.vellumnovel.data.media.MediaSection.WATCH, {}, {}, { _, _ -> }, {}, startBrowsing = true)
                }
            }
        }
        compose.onNode(hasText("Movies")).performClick()
        waitReal(6000)
        capture("live_watch")

        val pepper = media.cached("peppercarrot")!!.first()
        show { com.deathknell.vellumnovel.ui.theme.SectionTheme(com.deathknell.vellumnovel.ui.theme.Section.COMICS) { androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) { MediaItemScreen(media, pepper.key, {}, { _, _ -> }, {}, {}) } } }
        waitForText("Episode 1", 40_000)
        waitReal(4000)
        capture("live_pepper_item")

        show { com.deathknell.vellumnovel.ui.theme.SectionTheme(com.deathknell.vellumnovel.ui.theme.Section.COMICS) { androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) { PictureReaderScreen(media, pepper.key, 0, {}, {}) } } }
        waitReal(12_000)
        capture("live_reader_strip")
        media.store.settings { it.copy(stripMode = com.deathknell.vellumnovel.data.media.StripMode.PAGES.name) }
        waitReal(8000)
        capture("live_reader_pages")
        media.store.settings { it.copy(stripMode = com.deathknell.vellumnovel.data.media.StripMode.STRIP.name) }

        val film = media.cached("blender")?.firstOrNull()
        if (film != null) {
            show { com.deathknell.vellumnovel.ui.theme.SectionTheme(com.deathknell.vellumnovel.ui.theme.Section.WATCH) { androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) { MediaItemScreen(media, film.key, {}, { _, _ -> }, {}, {}) } } }
            waitReal(6000)
            capture("live_blender_item")
        }
        assertTrue(MediaKind.entries.size == 4)
    }
}
