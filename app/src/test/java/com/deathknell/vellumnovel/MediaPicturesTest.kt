package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.media.MediaCenter
import com.deathknell.vellumnovel.data.media.MediaItem
import com.deathknell.vellumnovel.data.media.MediaPart
import com.deathknell.vellumnovel.ui.navigation.Routes
import com.deathknell.vellumnovel.ui.screens.media.MediaItemScreen
import com.deathknell.vellumnovel.ui.screens.media.MediaScreen
import com.deathknell.vellumnovel.ui.screens.media.MediaSourcesScreen
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Media tab, an item page and the sources page at 720x1612. Titles are made up; no site is asked. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h806dp-xhdpi", application = VellumApplication::class)
class MediaPicturesTest : PictureTestBase() {

    private val media: MediaCenter get() = container.media

    private fun demo(source: String, kind: String, n: Int, prefix: String) = (1..n).map {
        MediaItem(source, "$prefix$it", "$prefix ${listOf("Lantern Road", "Harbor of Ash", "Tin Crown", "Night Post", "Ember Garden", "Salt and Sky")[it % 6]} $it", kind,
            year = "${1930 + it}", licence = "Public domain", summary = "A made-up title, drawn for the picture of this page.")
    }

    @Test
    fun mangaTab() {
        val first = media.onSources(com.deathknell.vellumnovel.data.media.MediaKind.MANGA).first { !it.opensSiteOnly }
        media.showForTest(first.id, demo(first.id, "manga", 12, "Comic"))
        media.sources.value.filter { it.info.mediaKind == com.deathknell.vellumnovel.data.media.MediaKind.MANGA && it.info.opensSiteOnly }
            .forEach { media.setOn(it.info.id, false) }
        show(Routes.MEDIA) { MediaScreen(media, {}, {}, { _, _ -> }, {}) }
        settle(1200)
        capture("media_manga")
        media.sources.value.forEach { media.setOn(it.info.id, it.info.onByDefault) }
    }

    @Test
    fun siteSource() {
        show(Routes.MEDIA) { MediaScreen(media, {}, {}, { _, _ -> }, {}) }
        settle(800)
        compose.onNode(hasText("Manhwa")).performClick()
        settle(800)
        capture("media_manhwa_site")
    }

    @Test
    fun moviesTab() {
        val films = media.onSources(com.deathknell.vellumnovel.data.media.MediaKind.MOVIE).first { !it.opensSiteOnly }
        media.showForTest(films.id, demo(films.id, "movie", 8, "Film"))
        show(Routes.MEDIA) { MediaScreen(media, {}, {}, { _, _ -> }, {}) }
        settle(800)
        compose.onNode(hasText("Movies")).performClick()
        settle(1200)
        capture("media_movies")
    }

    @Test
    fun itemPage() {
        val anime = media.onSources(com.deathknell.vellumnovel.data.media.MediaKind.MOVIE).first { !it.opensSiteOnly }
        val item = demo(anime.id, "movie", 1, "Series").first()
        media.showForTest(anime.id, listOf(item), mapOf(item.key to (1..8).map { MediaPart("e$it", "Episode $it", it - 1, "${120 + it} MB") }))
        media.store.record(item, MediaPart("e3", "Episode 3", 2), 600_000, 1_400_000)
        show { MediaItemScreen(media, item.key, {}, { _, _ -> }, {}, {}) }
        waitForText("Episode 8")
        capture("media_item")
        media.store.forget(item.key)
    }

    @Test
    fun sourcesPage() {
        show { MediaSourcesScreen(media, {}, {}) }
        settle(800)
        capture("media_sources")
        assertTrue(media.sources.value.size >= 20)
    }

    @Test
    fun repoFilesAreRead() {
        val text = java.io.File("../repos/media.json").takeIf { it.exists() }?.readText()
            ?: java.io.File("repos/media.json").readText()
        val repo = MediaCenter.parseRepo(text)!!
        assertTrue(repo.sources.size >= 20)
        val bad = MediaCenter.parseRepo("""{"name":"x","sources":[{"id":"a","name":"A","kind":"manga","type":"script","url":"https://a"},{"id":"b","name":"B","kind":"manga","type":"site","url":"http://b"}]}""")!!
        assertTrue("unknown types and plain http are left out", bad.sources.isEmpty())
        assertTrue(MediaCenter.rawGitHub("https://github.com/a/b/blob/main/repos/media.json") == "https://raw.githubusercontent.com/a/b/main/repos/media.json")
    }
}
