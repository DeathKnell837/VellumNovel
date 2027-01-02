package com.deathknell.vellumnovel

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.data.media.MediaCenter
import com.deathknell.vellumnovel.data.media.MediaItem
import com.deathknell.vellumnovel.data.media.MediaKind
import com.deathknell.vellumnovel.data.media.MediaPart
import com.deathknell.vellumnovel.data.media.MediaPluginEntry
import com.deathknell.vellumnovel.data.media.MediaPluginList
import com.deathknell.vellumnovel.data.media.MediaPluginManager
import com.deathknell.vellumnovel.data.media.MediaSection
import com.deathknell.vellumnovel.ui.navigation.Routes
import com.deathknell.vellumnovel.ui.screens.media.MediaItemScreen
import com.deathknell.vellumnovel.ui.screens.media.MediaScreen
import com.deathknell.vellumnovel.ui.screens.media.MediaPluginListPage
import com.deathknell.vellumnovel.ui.screens.media.entriesFor
import com.deathknell.vellumnovel.ui.screens.media.languageName
import com.deathknell.vellumnovel.ui.screens.media.mediaLanguages
import com.deathknell.vellumnovel.ui.screens.more.SourcesScreen
import com.deathknell.vellumnovel.ui.screens.media.PictureReaderScreen
import com.deathknell.vellumnovel.ui.theme.Section
import com.deathknell.vellumnovel.ui.theme.SectionTheme
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Comics, Watch, a title page, brightness reader, Filter sheet, sources with plugin repos, and icon at 720x1612. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h806dp-xhdpi", application = VellumApplication::class)
class MediaPicturesTest : PictureTestBase() {

    private val media: MediaCenter get() = container.media
    private val coverDir: File get() = File(app.cacheDir, "demo_media_covers")

    @Before
    fun readyCovers() {
        DemoCovers.loadAtOnce(app)
        seedTestSources()
    }

    private fun seedTestSources() {
        val testRepo = com.deathknell.vellumnovel.data.media.AddedMediaRepo(
            url = "https://test.vellum/demo.json",
            name = "Demo",
            sources = listOf(
                com.deathknell.vellumnovel.data.media.MediaSourceInfo("demo-manga", "Demo Manga", "manga", "peppercarrot", "https://example.com/manga"),
                com.deathknell.vellumnovel.data.media.MediaSourceInfo("demo-manhwa", "Demo Manhwa", "manhwa", "site", "https://example.com/manhwa"),
                com.deathknell.vellumnovel.data.media.MediaSourceInfo("demo-anime", "Demo Anime", "anime", "commons", "https://example.com/anime", query = "demo"),
                com.deathknell.vellumnovel.data.media.MediaSourceInfo("demo-movie", "Demo Movies", "movie", "commons", "https://example.com/movies", query = "demo"),
                com.deathknell.vellumnovel.data.media.MediaSourceInfo("demo-mature-1", "Mature One", "movie", "commons", "https://example.com/m1", query = "m1", mature = true),
                com.deathknell.vellumnovel.data.media.MediaSourceInfo("demo-mature-2", "Mature Two", "movie", "commons", "https://example.com/m2", query = "m2", mature = true)
            ),
            checkedAt = 1L
        )
        media.store.settings { it.copy(repos = listOf(testRepo)) }
        val deadline = System.currentTimeMillis() + 3000L
        while (System.currentTimeMillis() < deadline && media.sources.value.size < 6) settle(60)
    }

    private fun demo(source: String, kind: String, n: Int, prefix: String): List<MediaItem> {
        val titles = listOf("Lantern Road", "Harbor of Ash", "Tin Crown", "Night Post", "Ember Garden", "Salt and Sky")
        return (1..n).map { i ->
            val title = "$prefix ${titles[i % titles.size]} $i"
            val cover = DemoCovers.file(coverDir, i + (prefix.hashCode() and 0xFF), title)
            MediaItem(
                sourceId = source,
                id = "$prefix$i",
                title = title,
                kind = kind,
                cover = cover,
                year = if (kind == "anime") "Episode ${i + 10}" else "${1930 + i}",
                licence = "Public domain",
                summary = "A made-up title, drawn for the picture of this page."
            )
        }
    }

    @After
    fun tidy() {
        media.sources.value.forEach { media.setOn(it.info.id, it.info.onByDefault) }
        media.setShowMature(false)
        media.store.settings { it.copy(repos = emptyList()) }
        media.store.state.value.progress.forEach { media.store.forget(it.item.key) }
        media.store.state.value.saved.forEach { media.store.toggleSaved(it) }
    }

    @Composable
    private fun Dark(section: Section, content: @Composable () -> Unit) = SectionTheme(section) {
        Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground, modifier = Modifier.fillMaxSize()) { content() }
    }

    private fun showSection(section: MediaSection, browsing: Boolean) {
        val route = if (section == MediaSection.WATCH) Routes.WATCH else Routes.COMICS
        val look = if (section == MediaSection.WATCH) Section.WATCH else Section.COMICS
        show(route) { Dark(look) { MediaScreen(media, section, {}, {}, { _, _ -> }, {}, startBrowsing = browsing) } }
    }

    @Test
    fun comicsEmptyLibrary() {
        showSection(MediaSection.COMICS, browsing = false)
        waitForText("Nothing read yet")
        capture("comics_library_empty")
    }

    @Test
    fun comicsBrowseAndFilterSheet() {
        val first = media.onSources(MediaKind.MANGA).first { !it.opensSiteOnly }
        media.sources.value.filter { it.info.mediaKind?.section == MediaSection.COMICS && it.info.id != first.id }.forEach { media.setOn(it.info.id, false) }
        media.showForTest(first.id, demo(first.id, "manga", 12, "Comic"))
        showSection(MediaSection.COMICS, browsing = true)
        settle(1200)
        capture("comics_browse")
        compose.onNode(hasContentDescription("Filter by source")).performClick()
        settle(600)
        capture("media_filter_sheet")
    }

    @Test
    fun comicsLibraryWithNewChapterBadge() {
        val first = media.onSources(MediaKind.MANGA).first { !it.opensSiteOnly }
        val list = demo(first.id, "manga", 7, "Comic")
        media.showForTest(first.id, list)
        list.take(4).forEachIndexed { i, item -> media.store.record(item, MediaPart("c${i + 3}", "Chapter ${i + 3}", i + 2), 4, 20) }
        list.drop(2).forEach { media.store.toggleSaved(it, knownPartIds = setOf("c1", "c2")) }
        // Simulate 2 new chapters arriving on the first saved comic.
        media.store.recordPartsChecked(list[2].key, listOf("c1", "c2", "c3", "c4"))
        showSection(MediaSection.COMICS, browsing = false)
        waitForText("Keep reading")
        settle(800)
        capture("comics_library")
    }

    @Test
    fun comicsReaderBrightnessSlider() {
        val first = media.onSources(MediaKind.MANGA).first { !it.opensSiteOnly }
        val comic = demo(first.id, "manga", 1, "Reader").first()
        media.showForTest(first.id, listOf(comic), mapOf(comic.key to listOf(MediaPart("ep1", "Episode 1", 0), MediaPart("ep2", "Episode 2", 1))))
        media.store.settings { it.copy(comicBrightness = 0.65f) }
        show(Routes.MEDIA_READ) { Dark(Section.COMICS) { PictureReaderScreen(media, comic.key, 0, {}, {}) } }
        settle(800)
        capture("comics_reader_brightness")
    }

    @Test
    fun comicsSiteCard() {
        showSection(MediaSection.COMICS, browsing = true)
        settle(800)
        compose.onNode(hasText("Manhwa")).performClick()
        settle(800)
        capture("comics_site_card")
    }

    @Test
    fun watchLibraryWithNewEpisodeBadge() {
        val films = media.onSources(MediaKind.MOVIE).first { !it.opensSiteOnly }
        val list = demo(films.id, "movie", 6, "Film")
        media.showForTest(films.id, list)
        list.take(3).forEachIndexed { i, item -> media.store.record(item, MediaPart("e${i + 2}", "Episode ${i + 2}", i + 1), 500_000L + i * 200_000, 1_400_000) }
        list.drop(2).forEach { media.store.toggleSaved(it, knownPartIds = setOf("e1")) }
        media.store.recordPartsChecked(list[2].key, listOf("e1", "e2"))
        showSection(MediaSection.WATCH, browsing = false)
        waitForText("Keep watching")
        settle(800)
        capture("watch_library")
    }

    @Test
    fun watchBrowse() {
        val anime = media.onSources(MediaKind.ANIME).first { !it.opensSiteOnly }
        media.sources.value.filter { it.info.mediaKind?.section == MediaSection.WATCH && it.info.id != anime.id }.forEach { media.setOn(it.info.id, false) }
        media.showForTest(anime.id, demo(anime.id, "anime", 8, "Railgun"))
        showSection(MediaSection.WATCH, browsing = true)
        settle(1200)
        capture("watch_browse")
    }

    @Test
    fun matureStaysHiddenUntilSwitchedOn() {
        val mature = media.sources.value.filter { it.info.mature }
        assertTrue("two 18+ sources", mature.size == 2)
        assertTrue("off by default", mature.none { it.on })
        val item = demo(mature.first().info.id, "movie", 1, "Grown").first()
        media.store.record(item, MediaPart("p", "Play", 0), 10, 100)
        assertFalse(media.mayShow(item))
        media.setShowMature(true)
        val onDeadline = System.currentTimeMillis() + 3000L
        while (System.currentTimeMillis() < onDeadline && !media.sources.value.filter { it.info.mature }.all { it.on }) settle(80)
        assertTrue(media.sources.value.filter { it.info.mature }.all { it.on })
        assertTrue(media.mayShow(item))
        media.setShowMature(false)
        val offDeadline = System.currentTimeMillis() + 3000L
        while (System.currentTimeMillis() < offDeadline && media.sources.value.filter { it.info.mature }.any { it.on }) settle(80)
        assertFalse(media.mayShow(item))
    }

    @Test
    fun itemPage() {
        val anime = media.onSources(MediaKind.MOVIE).first { !it.opensSiteOnly }
        val item = demo(anime.id, "movie", 1, "Series").first()
        media.showForTest(anime.id, listOf(item), mapOf(item.key to (1..8).map { MediaPart("e$it", "Episode $it", it - 1, "${120 + it} MB") }))
        media.store.record(item, MediaPart("e3", "Episode 3", 2), 600_000, 1_400_000)
        show { Dark(Section.WATCH) { MediaItemScreen(media, item.key, {}, { _, _ -> }, {}, {}) } }
        waitForText("Episode 4")
        capture("watch_item")
    }

    @Test
    fun sourcesPage() {
        show { SourcesScreen(container, {}, {}, {}, {}, online = { true }, start = Section.COMICS) }
        reach("Add another repo")
        settle(600)
        capture("sources_comics")
        scrollTo("Show 18+ titles")
        settle(300)
        capture("sources_comics_more")
        compose.onNode(hasText("Show 18+ titles")).performClick()
        waitForText("Are you 18 or older?")
        compose.onNode(hasText("No")).performClick()
        show { SourcesScreen(container, {}, {}, {}, {}, online = { true }, start = Section.WATCH) }
        reach("Add another repo")
        settle(600)
        capture("sources_watch")
        show { SourcesScreen(container, {}, {}, {}, {}, online = { true }) }
        reach("Built in")
        settle(600)
        capture("sources_novels")
        reach("Where Browse finds novels")
        compose.onNode(hasText("Watch")).performClick()
        waitForText("Where Watch finds its titles. Turn one off and what you saved stays.")
        val lists = container.mediaPlugins.lists.value
        assertTrue("the app's repos are there", MediaPluginManager.OWN_LISTS.all { own -> lists.any { it.id == own.id } })
    }

    /** One repo with both kinds: each tab shows its own half, and neither half is ever empty. */
    @Test
    fun repoPage() {
        fun entry(n: Int, kind: String, lang: String) = MediaPluginEntry("p$n", "Plugin $n", kind, "https://site$n.example", lang, "1.0.$n", "https://site$n.example/p.js")
        val comics = (1..9).map { entry(it, if (it % 3 == 0) "manhwa" else "manga", if (it % 4 == 0) "es" else "en") }
        val list = MediaPluginList("test", "https://example.com/list.json", "someone/test-repo", "https://example.com/list.json", comics + (10..12).map { entry(it, "anime", "all") }, loadedAt = 1L)
        assertTrue(entriesFor(list, MediaSection.COMICS).size == 9 && entriesFor(list, MediaSection.WATCH).size == 3 && entriesFor(list, null).size == 12)
        assertTrue(entriesFor(list.copy(entries = comics), MediaSection.WATCH).size == 9)
        assertTrue(mediaLanguages(list.entries) == listOf("en", "es") && languageName("es") == "Spanish" && languageName("chinese") == "Chinese")
        show { MediaPluginListPage(list.copy(entries = comics), emptyMap(), false, null, null, {}, {}, {}, {}, {}, {}) }
        waitForText("Plugin 1")
        capture("media_repo")
        show { MediaPluginListPage(list.copy(entries = emptyList()), emptyMap(), false, "The site did not answer.", null, {}, {}, null, {}, null, {}) }
        waitForText("Get the list")
        capture("media_repo_empty")
    }

    /** The new icon as phones show it: cut round, cut square, and on a home screen row. */
    @Test
    fun icon() {
        show {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(28.dp)) {
                    AppIcon(220.dp, RoundedCornerShape(48.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                        AppIcon(96.dp, CircleShape)
                        AppIcon(96.dp, RoundedCornerShape(24.dp))
                        Box(Modifier.size(96.dp).clip(RoundedCornerShape(24.dp)), contentAlignment = Alignment.Center) {
                            Surface(color = Color(0xFF1C2040), modifier = Modifier.fillMaxSize()) {}
                            Icon(painterResource(R.drawable.ic_notification), contentDescription = null, tint = Color.White, modifier = Modifier.size(48.dp))
                        }
                    }
                    Text("Round, square and the notification mark", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(8.dp))
                }
            }
        }
        settle(400)
        capture("icon")
    }

    @Composable
    private fun AppIcon(size: Dp, shape: androidx.compose.ui.graphics.Shape) {
        Box(Modifier.size(size).clip(shape), contentAlignment = Alignment.Center) {
            Image(painterResource(R.drawable.ic_launcher_background), contentDescription = null, modifier = Modifier.size(size * 1.5f))
            Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.size(size * 1.5f))
        }
    }

    @Test
    fun repoFilesAreRead() {
        val text = java.io.File("../repos/media.json").takeIf { it.exists() }?.readText()
            ?: java.io.File("repos/media.json").readText()
        val repo = MediaCenter.parseRepo(text)!!
        assertTrue("Built-in media.json has 0 sources so users pick from plugin repos", repo.sources.isEmpty())
        val starterText = java.io.File("../repos/starter.json").takeIf { it.exists() }?.readText() ?: java.io.File("repos/starter.json").readText()
        val starter = MediaCenter.parseRepo(starterText)!!
        assertTrue("every starter source is usable", starter.sources.size == 5 && MediaCenter.whyNotRepo(starterText) == null)
        assertTrue(MediaCenter.whyNotRepo("""[{"name":"Tachiyomi: X","pkg":"eu.kanade.x","apk":"x.apk"}]""")!!.contains("Tachiyomi"))
        assertTrue(MediaCenter.whyNotRepo("<html></html>")!!.contains("Raw"))
        assertTrue(MediaCenter.whyNotRepo("""{"name":"x"}""")!!.contains("sources"))
        val bad = MediaCenter.parseRepo("""{"name":"x","sources":[{"id":"a","name":"A","kind":"manga","type":"script","url":"https://a"},{"id":"b","name":"B","kind":"manga","type":"site","url":"http://b"}]}""")!!
        assertTrue("unknown types and plain http are left out", bad.sources.isEmpty())
        assertTrue(MediaCenter.rawGitHub("https://github.com/a/b/blob/main/repos/media.json") == "https://raw.githubusercontent.com/a/b/main/repos/media.json")
    }
}
