package com.deathknell.vellumnovel

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.deathknell.vellumnovel.data.media.AddedMediaRepo
import com.deathknell.vellumnovel.data.media.MediaCenter
import com.deathknell.vellumnovel.data.media.MediaDownload
import com.deathknell.vellumnovel.data.media.MediaItem
import com.deathknell.vellumnovel.data.media.MediaPart
import com.deathknell.vellumnovel.data.media.MediaPluginEntry
import com.deathknell.vellumnovel.data.media.MediaPluginList
import com.deathknell.vellumnovel.data.media.MediaPluginTrial
import com.deathknell.vellumnovel.data.media.MediaSection
import com.deathknell.vellumnovel.data.media.MediaSourceInfo
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.sources.PickTest
import com.deathknell.vellumnovel.ui.navigation.Routes
import com.deathknell.vellumnovel.ui.screens.media.MediaDownloadsScreen
import com.deathknell.vellumnovel.ui.screens.media.MediaItemScreen
import com.deathknell.vellumnovel.ui.screens.media.MediaPluginListPage
import com.deathknell.vellumnovel.ui.screens.media.MediaScreen
import com.deathknell.vellumnovel.ui.screens.media.PictureReaderScreen
import com.deathknell.vellumnovel.ui.screens.more.SourcesScreen
import com.deathknell.vellumnovel.ui.theme.Section
import com.deathknell.vellumnovel.ui.theme.SectionTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** What is new in 2.5.4 at 720x1612: recommended sources, downloads, finished marks and the page slider. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h806dp-xhdpi", application = VellumApplication::class)
class Version254PicturesTest : PictureTestBase() {
    private val media: MediaCenter get() = container.media
    private val now get() = System.currentTimeMillis()
    private val hour = 3_600_000L

    private fun item(n: Int, title: String, kind: String) = MediaItem(
        if (kind == "movie") "t-film" else "t-comic", "i$n", title, kind, cover = DemoCovers.file(File(app.cacheDir, "v254"), n, title), licence = "CC BY 4.0",
        summary = "A made-up title, drawn for the picture of this page."
    )

    @Before fun ready() {
        DemoCovers.loadAtOnce(app)
        media.store.settings {
            it.copy(repos = listOf(AddedMediaRepo("https://test.vellum/v.json", "Demo", listOf(
                MediaSourceInfo("t-comic", "Open Comics", "manga", "peppercarrot", "https://example.com/c"),
                MediaSourceInfo("t-film", "Open Films", "movie", "commons", "https://example.com/f", query = "demo")
            ), checkedAt = 1L)))
        }
        val end = now + 5000
        while (now < end && media.sources.value.none { it.info.id == "t-film" }) settle(60)
    }

    @After fun tidy() {
        media.downloads.showForTest(emptyList())
        media.store.settings { it.copy(repos = emptyList(), newestFirst = false) }
        media.store.state.value.progress.forEach { media.store.forget(it.item.key) }
        media.store.state.value.saved.forEach { media.store.toggleSaved(it) }
    }

    @Composable private fun Look(section: Section, content: @Composable () -> Unit) = SectionTheme(section) {
        Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground, modifier = Modifier.fillMaxSize()) { content() }
    }

    @Test fun recommendedSources() {
        fun ok(ms: Long, ago: Long) = PickTest(true, ms, now - ago, at = now)
        container.novelPicks.showForTest(mapOf(
            "royalroad" to ok(800, hour), "scribblehub" to ok(1900, 2 * hour), "archiveofourown" to ok(3100, hour), "wanderinginn" to ok(1200, 3 * 24 * hour)
        ))
        media.picks.showForTest(mapOf(
            "webtoon-canvas" to ok(1500, 5 * hour), "peppercarrot" to ok(900, 9 * 24 * hour), "comicfury" to PickTest(false, problem = "The site is down", at = now),
            "muse-asia" to ok(700, 3 * hour), "gundam" to ok(900, 26 * hour), "blender" to ok(1700, 90 * 24 * hour)
        ), running = setOf("viddsee"))
        show { SourcesScreen(container, {}, {}, {}, {}, online = { true }) }
        waitForText("Recommended"); settle(600)
        capture("v254_recommended_novels")
        compose.onNodeWithText("Royal Road", useUnmergedTree = true).performClick()
        settle(900)
        capture("v254_recommended_novel_sheet")
        show { SourcesScreen(container, {}, {}, {}, {}, online = { true }, start = Section.COMICS) }
        waitForText("Recommended"); settle(600)
        capture("v254_recommended_comics")
        show { SourcesScreen(container, {}, {}, {}, {}, online = { true }, start = Section.WATCH) }
        waitForText("Muse Asia"); settle(600)
        capture("v254_recommended_watch")
    }

    @Test fun failedPluginsGoLast() {
        val entries = listOf("Alder", "Birch", "Cedar", "Dune", "Elm", "Fern").mapIndexed { i, n -> MediaPluginEntry("p$i", n, "manga", "https://$n.example", "en", "1.0.$i", "https://$n.example/p.js") }
        val list = MediaPluginList("t", "https://example.com/l.json", "someone/test-repo", "https://example.com/l.json", entries, loadedAt = 1L)
        val trials = mapOf(
            "p0" to MediaPluginTrial(false, "list", "", problem = PlainError.Kind.SITE_DOWN),
            "p1" to MediaPluginTrial(true, "done", "", itemCount = 20, partCount = 12, hasCover = true),
            "p2" to MediaPluginTrial(false, "list", "", problem = PlainError.Kind.OFFLINE)
        )
        show { MediaPluginListPage(list, emptyMap(), false, null, null, {}, {}, {}, {}, {}, {}, trials = trials) }
        waitForText("Birch"); settle(500)
        fun top(t: String) = compose.onNodeWithText(t, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        assertEquals("the failed ones are below all others", true, top("Alder") > top("Fern") && top("Cedar") > top("Fern") && top("Birch") < top("Fern"))
        capture("v254_plugins_failed_last")
    }

    @Test fun titlePageWithDownloads() {
        val comic = item(3, "Lantern Road", "manga")
        val parts = (1..30).map { MediaPart("c$it", "Chapter $it", it - 1) }
        media.showForTest("t-comic", listOf(comic), mapOf(comic.key to parts))
        media.store.record(comic, parts[3], 4, 20)
        media.store.finish(comic.key, setOf("c1", "c2", "c3"), true)
        media.downloads.showForTest(listOf(
            MediaDownload(comic, parts[3], MediaDownload.State.DONE, 20, 20, 9_400_000),
            MediaDownload(comic, parts[4], MediaDownload.State.RUNNING, 8, 21, 3_700_000),
            MediaDownload(comic, parts[5], MediaDownload.State.WAITING)
        ))
        show { Look(Section.COMICS) { MediaItemScreen(media, comic.key, {}, { _, _ -> }, {}, {}) } }
        waitForText("Chapter 1"); settle(600)
        capture("v254_title_page")
        scrollTo("Chapter 5"); settle(300)
        capture("v254_title_page_list")
        compose.onNode(hasContentDescription("More about Chapter 5")).performClick()
        settle(900)
        capture("v254_title_page_menu")
    }

    @Test fun downloadsPageAndLibrary() {
        val a = item(1, "Lantern Road", "manga"); val b = item(2, "Salt and Sky", "manga"); val film = item(4, "Harbor of Ash", "movie")
        fun p(n: Int) = MediaPart("c$n", "Chapter $n", n - 1)
        media.showForTest("t-comic", listOf(a, b)); media.showForTest("t-film", listOf(film))
        media.downloads.showForTest(listOf(
            MediaDownload(a, p(1), MediaDownload.State.DONE, 20, 20, 9_400_000), MediaDownload(a, p(2), MediaDownload.State.DONE, 22, 22, 10_100_000),
            MediaDownload(b, p(1), MediaDownload.State.RUNNING, 8, 21, 3_700_000), MediaDownload(b, p(2), MediaDownload.State.PAUSED, 3, 18, 1_200_000),
            MediaDownload(b, p(3), MediaDownload.State.FAILED, problem = "The site did not answer."),
            MediaDownload(film, MediaPart("p", "Play", 0), MediaDownload.State.DONE, 120_000_000, 120_000_000, 120_000_000)
        ))
        show { Look(Section.COMICS) { MediaDownloadsScreen(media, MediaSection.COMICS, {}, {}, {}) } }
        waitForText("Salt and Sky"); settle(600)
        capture("v254_downloads")
        compose.onNode(hasText("Watch")).performClick(); settle(600)
        waitForText("Harbor of Ash")
        capture("v254_downloads_watch")
        media.store.toggleSaved(a); media.store.toggleSaved(b)
        media.store.record(a, p(2), 5, 22)
        show(Routes.COMICS) { Look(Section.COMICS) { MediaScreen(media, MediaSection.COMICS, {}, {}, { _, _ -> }, {}) } }
        waitForText("Downloads"); settle(600)
        capture("v254_comics_library")
    }

    @Test fun readerHasAPageSlider() {
        val comic = item(6, "Paper Boats", "manga")
        val part = MediaPart("c1", "Chapter 1", 0)
        media.showForTest("t-comic", listOf(comic), mapOf(comic.key to listOf(part)))
        val place = File(app.cacheDir, "v254pages").apply { mkdirs() }
        (1..9).forEach { n -> File(DemoCovers.file(File(app.cacheDir, "v254"), 20 + n, "Page $n").removePrefix("file://")).copyTo(File(place, "%04d.img".format(n)), overwrite = true) }
        media.downloads.showForTest(listOf(MediaDownload(comic, part, MediaDownload.State.DONE, 9, 9, 900_000, path = place.path)))
        show { Look(Section.COMICS) { PictureReaderScreen(media, comic.key, 0, {}, {}) } }
        val end = now + 15_000
        while (now < end && compose.onAllNodes(hasContentDescription("Page")).fetchSemanticsNodes().isEmpty()) settle(200)
        settle(600)
        compose.onNode(hasContentDescription("Page")).assertExists()
        capture("v254_reader")
    }
}
