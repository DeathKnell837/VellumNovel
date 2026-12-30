package com.deathknell.vellumnovel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import com.deathknell.vellumnovel.data.network.BrowserCheckRequiredException
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.plugins.InstallResult
import com.deathknell.vellumnovel.data.plugins.InstalledPlugin
import com.deathknell.vellumnovel.data.plugins.PluginEntry
import com.deathknell.vellumnovel.data.sources.SourceTrial
import com.deathknell.vellumnovel.ui.components.SheetBody
import com.deathknell.vellumnovel.ui.screens.more.AddRepositoryBody
import com.deathknell.vellumnovel.ui.screens.more.PluginBody
import com.deathknell.vellumnovel.ui.screens.more.PluginListPage
import com.deathknell.vellumnovel.ui.screens.more.PluginState
import com.deathknell.vellumnovel.ui.screens.more.SourcesScreen
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h806dp-xhdpi", application = VellumApplication::class)
class PluginPicturesTest : PictureTestBase() {
    private fun entry(id: String, name: String, site: String, lang: String = "English", version: String = "1.0.0") = PluginEntry(id, name, site, lang, version, "")
    private val ao3 = entry("archiveofourown", "Archive Of Our Own", "https://archiveofourown.org/", version = "1.3.0")
    private val list = PluginTestKit.list(
        "list", ao3,
        entry("inn", "The Wandering Inn", "https://wanderinginn.com/"), entry("royalroad", "Royal Road", "https://www.royalroad.com/", version = "2.3.6"),
        entry("scribblehub", "Scribble Hub", "https://www.scribblehub.com/"),
        entry("lantern", "The Quiet Archive of Very Long Serial Names", "https://quiet-archive-of-long-names.example/"),
        entry("cuentos", "Cuentos del Noveno Piso", "https://cuentos.example/", "Español"), entry("contes", "Contes du soir", "https://contes.example/", "Français"),
        entry("cerita", "Cerita Malam", "https://cerita.example/", "Bahasa Indonesia")
    ).copy(title = "lnreader/lnreader-plugins")

    private fun mine(e: PluginEntry, version: String) =
        InstalledPlugin(id = e.id, name = e.name, site = e.site, version = version, url = "", listId = "list", sha256 = "")

    @Test
    fun repository() {
        val installed = listOf(mine(list.entries[2], "2.3.0"), mine(list.entries[1], "1.0.0")).associateBy { it.id }
        show { PluginListPage(list, installed, false, null, onBack = {}, onRefresh = {}, onRemove = {}, onOpen = {}) }
        waitForText("lnreader-plugins")
        capture("plugins_list")
        compose.onNodeWithText("Name or site").performTextInput("archive")
        settle()
        capture("plugins_search")
    }

    @Test
    fun onePlugin() {
        fun body(state: PluginState, installed: InstalledPlugin?, trial: SourceTrial? = null) = show {
            SheetBody(ao3.name) { PluginBody(ao3, state, installed, { InstallResult.Done(mine(ao3, "1.3.0")) }, { trial }, {}, {}) }
        }
        body(PluginState.NEW, null, SourceTrial(SourceTrial.Step.CHAPTERS, novels = 20))
        capture("plugin_new")
        compose.onNodeWithText("Add").performClick()
        waitForText("Keep it")
        capture("plugin_part_failed")
        body(PluginState.NEW, null, SourceTrial(SourceTrial.Step.LIST, error = BrowserCheckRequiredException("https://archiveofourown.org/", "AO3")))
        compose.onNodeWithText("Add").performClick()
        waitForText("wants to check")
        capture("plugin_human_check")
        body(PluginState.UPDATE, mine(ao3, "1.2.0"))
        capture("plugin_update")
    }

    /** While the app tries a plugin that was just added, the sheet says so. */
    @Test
    fun tryingAfterAdding() {
        show {
            var state by remember { mutableStateOf(PluginState.NEW) }
            SheetBody(ao3.name) {
                PluginBody(ao3, state, null, { state = PluginState.ADDED; InstallResult.Done(mine(ao3, "1.3.0")) }, { awaitCancellation() }, {}, {})
            }
        }
        compose.onNodeWithText("Add").performClick()
        waitForText("Trying a novel and a chapter")
        capture("plugin_trying")
    }

    @Test
    fun adding() {
        show { SheetBody("Add another list") { AddRepositoryBody({ Result.failure(PlainException("There is no list of plugins at that link.")) }, {}) } }
        compose.onNodeWithText("Link").performTextInput("https://github.com/someone/something")
        compose.onNodeWithText("Show its plugins").performClick()
        waitForText("There is no list")
        capture("plugins_add")
    }

    @Test
    fun onTheSourcesPage() {
        runBlocking { container.plugins.keepList(list) }
        show { SourcesScreen(container, {}, {}, {}, {}, online = { true }) }
        waitForText("Built in")
        settle(1_000L)
        compose.onNodeWithText("Check now").performTouchInput { swipe(center, center.copy(y = center.y - 1_400f), 300L) }
        waitForText("Add another list")
        capture("sources_plugins")
        runBlocking { container.plugins.removeList(list.id) }
    }
}
