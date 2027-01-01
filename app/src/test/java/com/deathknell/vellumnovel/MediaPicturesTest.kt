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
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.data.media.MediaCenter
import com.deathknell.vellumnovel.data.media.MediaItem
import com.deathknell.vellumnovel.data.media.MediaKind
import com.deathknell.vellumnovel.data.media.MediaPart
import com.deathknell.vellumnovel.data.media.MediaSection
import com.deathknell.vellumnovel.ui.navigation.Routes
import com.deathknell.vellumnovel.ui.screens.media.MediaItemScreen
import com.deathknell.vellumnovel.ui.screens.media.MediaScreen
import com.deathknell.vellumnovel.ui.screens.media.MediaSourcesScreen
import com.deathknell.vellumnovel.ui.theme.Section
import com.deathknell.vellumnovel.ui.theme.SectionTheme
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Comics, Watch, a title page, the sources with 18+ and the new icon, at 720x1612. Titles are made up; no site is asked. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h806dp-xhdpi", application = VellumApplication::class)
class MediaPicturesTest : PictureTestBase() {

    private val media: MediaCenter get() = container.media

    private fun demo(source: String, kind: String, n: Int, prefix: String) = (1..n).map {
        MediaItem(source, "$prefix$it", "$prefix ${listOf("Lantern Road", "Harbor of Ash", "Tin Crown", "Night Post", "Ember Garden", "Salt and Sky")[it % 6]} $it", kind,
            year = "${1930 + it}", licence = "Public domain", summary = "A made-up title, drawn for the picture of this page.")
    }

    @After
    fun tidy() {
        media.sources.value.forEach { media.setOn(it.info.id, it.info.onByDefault) }
        media.setShowMature(false)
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
    fun comicsBrowse() {
        val first = media.onSources(MediaKind.MANGA).first { !it.opensSiteOnly }
        media.sources.value.filter { it.info.mediaKind?.section == MediaSection.COMICS && it.info.id != first.id }.forEach { media.setOn(it.info.id, false) }
        media.showForTest(first.id, demo(first.id, "manga", 12, "Comic"))
        showSection(MediaSection.COMICS, browsing = true)
        settle(1200)
        capture("comics_browse")
    }

    @Test
    fun comicsLibrary() {
        val first = media.onSources(MediaKind.MANGA).first { !it.opensSiteOnly }
        val list = demo(first.id, "manga", 7, "Comic")
        media.showForTest(first.id, list)
        list.take(4).forEachIndexed { i, item -> media.store.record(item, MediaPart("c${i + 3}", "Chapter ${i + 3}", i + 2), 4, 20) }
        list.drop(2).forEach { media.store.toggleSaved(it) }
        showSection(MediaSection.COMICS, browsing = false)
        waitForText("Keep reading")
        capture("comics_library")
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
    fun watchLibrary() {
        val films = media.onSources(MediaKind.MOVIE).first { !it.opensSiteOnly }
        val list = demo(films.id, "movie", 6, "Film")
        media.showForTest(films.id, list)
        list.take(3).forEachIndexed { i, item -> media.store.record(item, MediaPart("e${i + 2}", "Episode ${i + 2}", i + 1), 500_000L + i * 200_000, 1_400_000) }
        list.drop(2).forEach { media.store.toggleSaved(it) }
        showSection(MediaSection.WATCH, browsing = false)
        waitForText("Keep watching")
        capture("watch_library")
    }

    @Test
    fun watchBrowse() {
        val films = media.onSources(MediaKind.MOVIE).first { !it.opensSiteOnly }
        media.sources.value.filter { it.info.mediaKind?.section == MediaSection.WATCH && it.info.id != films.id }.forEach { media.setOn(it.info.id, false) }
        media.showForTest(films.id, demo(films.id, "movie", 8, "Film"))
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
        assertTrue(media.sources.value.filter { it.info.mature }.all { it.on })
        assertTrue(media.mayShow(item))
        media.setShowMature(false)
        assertFalse(media.mayShow(item))
    }

    @Test
    fun itemPage() {
        val anime = media.onSources(MediaKind.MOVIE).first { !it.opensSiteOnly }
        val item = demo(anime.id, "movie", 1, "Series").first()
        media.showForTest(anime.id, listOf(item), mapOf(item.key to (1..8).map { MediaPart("e$it", "Episode $it", it - 1, "${120 + it} MB") }))
        media.store.record(item, MediaPart("e3", "Episode 3", 2), 600_000, 1_400_000)
        show { Dark(Section.WATCH) { MediaItemScreen(media, item.key, {}, { _, _ -> }, {}, {}) } }
        waitForText("Episode 8")
        capture("watch_item")
    }

    @Test
    fun sourcesPage() {
        show { Dark(Section.COMICS) { MediaSourcesScreen(media, {}, {}) } }
        settle(800)
        capture("sources_18_off")
        compose.onNode(hasText("Show 18+ titles")).performClick()
        settle(600)
        capture("sources_age_question")
        assertTrue(media.sources.value.size >= 20)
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
        // A launcher shows the middle 72 of the icon's 108, so it is drawn that much larger and cut.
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
        assertTrue(repo.sources.size >= 20)
        assertTrue(repo.sources.count { it.mature } == 2)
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
