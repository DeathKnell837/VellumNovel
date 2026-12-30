package com.deathknell.vellumnovel

import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import com.deathknell.vellumnovel.data.extensions.AddedSource
import com.deathknell.vellumnovel.data.extensions.ExtensionPresets
import com.deathknell.vellumnovel.data.extensions.ExtensionRepoParser
import com.deathknell.vellumnovel.data.local.AppThemeMode
import com.deathknell.vellumnovel.data.local.CustomFeedEntity
import com.deathknell.vellumnovel.data.local.ExtensionRepoEntity
import com.deathknell.vellumnovel.data.local.InstalledExtensionEntity
import com.deathknell.vellumnovel.data.local.SourceHealthEntity
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.sources.SourceTrial
import com.deathknell.vellumnovel.ui.components.SheetBody
import com.deathknell.vellumnovel.ui.components.SourceBrowserPage
import com.deathknell.vellumnovel.ui.screens.more.AddFeedBody
import com.deathknell.vellumnovel.ui.screens.more.AddSourceBody
import com.deathknell.vellumnovel.ui.screens.more.SourceBody
import com.deathknell.vellumnovel.ui.screens.more.SourceListBody
import com.deathknell.vellumnovel.ui.screens.more.SourceStatus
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
            listOf(row("royalroad", "Royal Road", null, 1), row("scribblehub", "Scribble Hub", scribble, 12), row("webnovel", "WebNovel", null, 190), row("ao3", "Archive of Our Own", "BUSY", 3), row("author_sites", "Authors' own sites", null, 5))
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
        waitForText("Checked just now")
    }

    @Test
    fun allFine() {
        seed()
        page()
        capture("sources_fine")
    }

    @Test
    fun wantsCheckWithAddedOnes() {
        seed(scribble = ResilientHttpClient.HEALTH_SITE_CHECK, mine = true)
        page()
        waitForText("Scribble Hub wants")
        capture("sources_check")
        compose.onNodeWithText("Check now").performTouchInput { swipe(center, center.copy(y = center.y - 1_400f), 300L) }
        settle(1_500L)
        capture("sources_check_end")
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
        waitForText("Authors' own sites")
        capture("sources_light")
    }

    /** Sheets live in a window of their own, so their insides are drawn on the page here. */
    @Test
    fun sheets() {
        val good = SourceStatus(SourceStatus.Mood.GOOD, "Works", "Checked 5 minutes ago")
        show { SheetBody("Royal Road") { SourceBody(container.sourceRegistry.royalRoad, good, false, true, {}, {}, {}, {}, { "" }) } }
        capture("sources_one")
        show { SheetBody("Add a source") { AddSourceBody("lantern.example", { _, _ -> Result.failure(PlainException("That doesn't look like a web address. It should start with https://")) }, {}, {}, {}) } }
        compose.onNodeWithText("Add").performClick()
        waitForText("look like a web address")
        capture("sources_add")
        show { SheetBody("Add a feed") { AddFeedBody({ Result.success("") }, {}) } }
        compose.onNodeWithText("Book catalog").performClick()
        waitForText("Password, if it needs one")
        capture("sources_add_feed")
        val offers = listOf("Lantern Library", "The Quiet Archive of Very Long Serial Names", "Ninth Floor").map {
            ExtensionPresets.blogSerialPreset(it, "https://${it.filter(Char::isLetter).lowercase()}.example").copy(description = "Stories by their own writers")
        }
        val list = ExtensionRepoEntity(id = 1, name = "A friend's list", url = "https://x.example", description = "Small sites with free stories.")
        show { SheetBody("A friend's list") { SourceListBody(list, offers, mapOf(offers[0].normalizedId() to 1), { Result.success("") }, { null }, {}) } }
        capture("sources_list")
    }

    /** Adding a site by its address when a part of it doesn't work. */
    @Test
    fun addedSiteThatFallsShort() {
        fun ask(name: String, trial: SourceTrial, wait: String, picture: String) {
            show { SheetBody("Add a source") { AddSourceBody("https://lantern.example", { _, _ -> Result.success(AddedSource.Doubtful(name, trial)) }, {}, {}, {}) } }
            compose.onNodeWithText("Add").performClick()
            waitForText(wait)
            capture(picture)
        }
        ask("Lantern Index", SourceTrial(SourceTrial.Step.CHAPTERS, trackingOnly = true, novels = 20), "Add it for tracking only", "sources_tracking_only")
        ask("Lantern Library", SourceTrial(SourceTrial.Step.TEXT, novels = 20, chapters = 40), "Add it anyway", "sources_part_failed")
    }

    @Test
    fun trackingOnlyInTheList() {
        seed(mine = true)
        runBlocking {
            val dao = container.database.sourceHealthDao()
            val mine = container.database.installedExtensionDao().getAllOnce().single()
            dao.upsert(SourceHealthEntity(mine.id, mine.name, status = "DEGRADED", lastError = SourceTrial.TRACKING, lastCheckedAt = now - 60_000L))
            dao.upsert(SourceHealthEntity("webnovel", "WebNovel", status = "DEGRADED", lastError = SourceTrial.MARK + "TEXT", lastCheckedAt = now - 60_000L))
        }
        page()
        waitForText("Tracking only")
        capture("sources_tracking_row")
    }

    @Test
    fun siteCheckPage() {
        show { SourceBrowserPage("https://www.scribblehub.com/series-ranking/", "Scribble Hub", {}, {}) }
        capture("sources_site_check")
    }
}
