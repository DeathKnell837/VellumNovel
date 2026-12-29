package com.deathknell.vellumnovel

import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.deathknell.vellumnovel.data.extensions.ExtensionPresets
import com.deathknell.vellumnovel.data.extensions.ExtensionRepoParser
import com.deathknell.vellumnovel.data.local.AppThemeMode
import com.deathknell.vellumnovel.data.local.CustomFeedEntity
import com.deathknell.vellumnovel.data.local.InstalledExtensionEntity
import com.deathknell.vellumnovel.data.local.SourceHealthEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.ui.components.SourceBrowserPage
import com.deathknell.vellumnovel.ui.screens.more.SourcesScreen
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h806dp-xhdpi", application = VellumApplication::class)
class SourcesPicturesTest : PictureTestBase() {
    private val now = 1_798_540_800_000L

    private fun seed(scribble: String? = null, mine: Boolean = false) = runBlocking {
        val db = container.database
        fun row(id: String, name: String, error: String?, minutes: Long) = SourceHealthEntity(
            id, name, status = if (error == null) "HEALTHY" else "DEGRADED", lastLatencyMs = 400, lastError = error, lastCheckedAt = now - minutes * 60_000L
        )
        db.sourceHealthDao().upsertAll(
            listOf(row("royalroad", "Royal Road", null, 1), row("scribblehub", "Scribble Hub", scribble, 12), row("webnovel", "WebNovel", null, 190))
        )
        if (mine) {
            val spec = ExtensionPresets.blogSerialPreset("The Long Lantern Chronicles by M. K. Halvorsen", "https://lantern.example").copy(iconGlyph = "book")
            db.installedExtensionDao().upsert(
                InstalledExtensionEntity(id = spec.normalizedId(), name = spec.name, baseUrl = spec.baseUrl, specJson = ExtensionRepoParser.encodeSpec(spec))
            )
            db.sourceHealthDao().upsert(row(spec.normalizedId(), spec.name, "SITE_DOWN", 60 * 50))
            db.customFeedDao().insert(CustomFeedEntity(name = "Letters from the ninth floor", url = "https://ninth.example/feed", feedType = "RSS"))
            db.customFeedDao().insert(CustomFeedEntity(name = "My books at home", url = "https://home.example/opds", feedType = "OPDS"))
        }
    }

    private fun page(online: Boolean = true, theme: AppThemeMode = AppThemeMode.OBSIDIAN_INK) {
        show(themeMode = theme) { SourcesScreen(container, {}, {}, {}, {}, online = { online }, now = now) }
        waitForText("Works, checked just now")
    }

    @Test
    fun allFine() {
        seed()
        page()
        capture("sources_fine")
        compose.onNodeWithText("Royal Road").performClick()
        waitForText("Open site")
        capture("sources_one")
    }

    @Test
    fun wantsCheckWithAddedOnes() {
        seed(scribble = ResilientHttpClient.HEALTH_SITE_CHECK, mine = true)
        page()
        waitForText("Letters from")
        capture("sources_check")
    }

    @Test
    fun offline() {
        seed()
        page(online = false)
        capture("sources_offline")
    }

    @Test
    fun light() {
        seed(mine = true)
        page(theme = AppThemeMode.entries.first { "LIGHT" in it.name || "PAPER" in it.name || "SEPIA" in it.name })
        waitForText("Letters from")
        capture("sources_light")
    }

    @Test
    fun addSource() {
        seed()
        page()
        compose.onNodeWithText("Add a source").performClick()
        waitForText("Pick a file")
        capture("sources_add")
    }

    @Test
    fun addCatalog() {
        seed()
        page()
        compose.onNodeWithText("Add a feed").performClick()
        waitForText("Story feed")
        compose.onNodeWithText("Book catalog").performClick()
        waitForText("Password, if it needs one")
        capture("sources_add_feed")
    }

    @Test
    fun siteCheckPage() {
        show { SourceBrowserPage("https://www.scribblehub.com/series-ranking/", "Scribble Hub", {}, {}) }
        capture("sources_site_check")
    }
}
