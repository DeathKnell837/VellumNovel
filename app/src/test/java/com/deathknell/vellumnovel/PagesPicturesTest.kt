package com.deathknell.vellumnovel

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Density
import com.deathknell.vellumnovel.data.engine.LibraryTextFixer
import com.deathknell.vellumnovel.data.local.AppThemeMode
import com.deathknell.vellumnovel.data.local.ReadingSessionEntity
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import com.deathknell.vellumnovel.data.local.Shelves
import com.deathknell.vellumnovel.data.local.SourceHealthEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.ui.components.SheetBody
import com.deathknell.vellumnovel.ui.navigation.Routes
import com.deathknell.vellumnovel.ui.screens.more.AboutScreen
import com.deathknell.vellumnovel.ui.screens.more.AppearanceScreen
import com.deathknell.vellumnovel.ui.screens.more.HelpScreen
import com.deathknell.vellumnovel.ui.screens.more.MoreScreen
import com.deathknell.vellumnovel.ui.screens.more.ReadingSettingsScreen
import com.deathknell.vellumnovel.ui.screens.more.StatsScreen
import com.deathknell.vellumnovel.ui.screens.more.TextFixesScreen
import com.deathknell.vellumnovel.ui.screens.more.WordChange
import com.deathknell.vellumnovel.ui.screens.more.WordChangeForm
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h806dp-xhdpi", application = VellumApplication::class)
class PagesPicturesTest : PictureTestBase() {
    private val db get() = container.database

    private fun page(theme: AppThemeMode = AppThemeMode.OBSIDIAN_INK, fontScale: Float = 1f, tab: String? = null, screen: @Composable () -> Unit) =
        show(tab, themeMode = theme) {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) { screen() }
        }

    /** Drags the page up by [dp]. The finger rests at the end, so nothing glides on. */
    private fun scroll(dp: Int) {
        var left = dp
        while (left > 0) {
            val step = minOf(left, 400)
            compose.onAllNodes(hasScrollAction()).onFirst().performTouchInput {
                val x = right - 4f
                swipe(androidx.compose.ui.geometry.Offset(x, bottom - 20f), androidx.compose.ui.geometry.Offset(x, bottom - 20f - step * density), 1200)
            }
            settle(500)
            left -= step
        }
    }

    private suspend fun seedRules(id: String) {
        db.replaceRuleDao().insert(ReplaceRuleEntity(pattern = "Ye Feng", replacement = "Leaf"))
        db.replaceRuleDao().insert(ReplaceRuleEntity(pattern = "the the", replacement = "the"))
        db.replaceRuleDao().insert(ReplaceRuleEntity(novelId = id, pattern = "Senior Brother", replacement = "", enabled = false))
    }

    private suspend fun seedReading(ids: List<String>) {
        val today = LocalDate.now()
        listOf(55, 20, 0, 95, 40, 12, 70, 0, 30).forEachIndexed { back, minutes ->
            if (minutes > 0) db.readingSessionDao().insert(
                ReadingSessionEntity(novelId = ids[back % 3], dateIso = today.minusDays(back.toLong()).toString(), durationSeconds = minutes * 60L, wordsRead = minutes * 230, chaptersCompleted = minutes / 9)
            )
        }
    }

    @Test
    fun more() {
        runBlocking {
            val ids = DemoLibrary.seed(db, 195, chaptersEach = 1)
            seedRules(ids[0])
            seedReading(ids)
            db.sourceHealthDao().upsert(SourceHealthEntity("scribblehub", "Scribble Hub", status = "DEGRADED", lastError = ResilientHttpClient.HEALTH_SITE_CHECK, lastCheckedAt = System.currentTimeMillis()))
        }
        val screen: @Composable () -> Unit = { MoreScreen(container, {}, lastBackupAt = 0L) }
        page(tab = Routes.MORE, screen = screen)
        waitForText("need your answer")
        waitForText("wants you to open")
        capture("pages_more")
        scroll(800)
        capture("pages_more_2")
        page(AppThemeMode.VELLUM_PAPER, tab = Routes.MORE, screen = screen)
        waitForText("need your answer")
        capture("pages_more_light")
        page(fontScale = 1.3f, tab = Routes.MORE, screen = screen)
        waitForText("need your answer")
        capture("pages_more_big")
    }

    @Test
    fun textFixes() {
        val ids = runBlocking { DemoLibrary.seed(db, 12).also { seedRules(it[1]) } }
        LibraryTextFixer.forgetEnd()
        page { TextFixesScreen(container, {}, {}) }
        waitForText("Repair broken letters")
        capture("pages_fixes")
        compose.onNodeWithText("Before").performClick()
        capture("pages_fixes_before")
        scroll(900)
        capture("pages_fixes_2")
        scroll(1200)
        compose.onNodeWithText("Go back to the original text").performClick()
        waitForText("Go back to the original text?")
        compose.onNodeWithText("Go back").performClick()
        waitForText("Your books show their original text.")
        capture("pages_fixes_3")
        LibraryTextFixer.forgetEnd()
        runBlocking { container.preferencesStore.updateAutoFixConfig { it.copy(autoFixEnabled = true) } }
        page(AppThemeMode.SEPIA_TEA) {
            SheetBody("Word change") {
                WordChangeForm(WordChange(id = 1, find = "Ye Feng", put = "Leaf", novelId = ids[1]), DemoLibrary.title(1), {}, {}, {}, {})
            }
        }
        capture("pages_word")
        page {
            SheetBody("Add a word change") { WordChangeForm(WordChange(find = "(a+", isPattern = true), null, {}, {}, {}, {}) }
        }
        capture("pages_word_pattern")
    }

    @Test
    fun readingSettings() {
        page { ReadingSettingsScreen(container, {}, {}) }
        settle()
        capture("pages_reading")
        scroll(620)
        capture("pages_reading_2")
        runBlocking { container.preferencesStore.updatePagedMode(true) }
        settle()
        scroll(420)
        capture("pages_reading_3")
        page(AppThemeMode.VELLUM_PAPER, fontScale = 1.3f) { ReadingSettingsScreen(container, {}, {}) }
        capture("pages_reading_big")
        runBlocking { container.preferencesStore.updatePagedMode(false) }
    }

    @Test
    fun appearance() {
        page { AppearanceScreen(container, {}) }
        capture("pages_look")
        scroll(700)
        capture("pages_look_2")
        runBlocking { container.preferencesStore.updateFollowPhone(true) }
        page(AppThemeMode.VELLUM_PAPER) { AppearanceScreen(container, {}) }
        capture("pages_look_light")
        runBlocking { container.preferencesStore.updateFollowPhone(false) }
    }

    @Test
    fun stats() {
        page { StatsScreen(container, {}) }
        waitForText("Nothing to count yet")
        capture("pages_stats_empty")
        DemoCovers.loadAtOnce(app)
        runBlocking {
            val ids = DemoLibrary.seed(db, 12)
            seedReading(ids)
            for (i in 0..2) db.novelDao().getById(ids[i])?.let {
                db.novelDao().upsert(it.copy(localCoverPath = DemoCovers.file(File(app.cacheDir, "covers"), i, it.title), title = if (i == 1) "The Iron Archivist Who Was Sent Back to the First Day of the Endless Tower" else it.title))
            }
            db.novelDao().moveNovelsToCategory(ids.takeLast(4), Shelves.FINISHED)
        }
        page { StatsScreen(container, {}) }
        waitForText("In numbers")
        capture("pages_stats")
        scroll(700)
        capture("pages_stats_2")
        page(AppThemeMode.EINK_DAYLIGHT) { StatsScreen(container, {}) }
        waitForText("In numbers")
        capture("pages_stats_light")
    }

    @Test
    fun helpAndAbout() {
        page { HelpScreen({}, {}) }
        compose.onNodeWithText("Can I bring my list from another reader app?").performClick()
        capture("pages_help")
        page { AboutScreen({}, {}) }
        capture("pages_about")
        scroll(1300)
        capture("pages_about_2")
    }
}
