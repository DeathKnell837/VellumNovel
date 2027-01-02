package com.deathknell.vellumnovel

import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.deathknell.vellumnovel.data.plugins.PluginEntry
import com.deathknell.vellumnovel.data.plugins.PluginManager
import com.deathknell.vellumnovel.data.plugins.PluginTest
import com.deathknell.vellumnovel.data.plugins.PluginTest.Result
import com.deathknell.vellumnovel.data.plugins.TestRun
import com.deathknell.vellumnovel.data.sources.SourceTrial
import com.deathknell.vellumnovel.ui.components.SheetBody
import com.deathknell.vellumnovel.ui.screens.discover.PinPicker
import com.deathknell.vellumnovel.ui.screens.more.AddPluginsActions
import com.deathknell.vellumnovel.ui.screens.more.AddPluginsPage
import com.deathknell.vellumnovel.ui.screens.more.AddPluginsUi
import com.deathknell.vellumnovel.ui.screens.more.MyPluginsScreen
import com.deathknell.vellumnovel.ui.screens.more.PluginListPage
import com.deathknell.vellumnovel.ui.screens.more.SourcesScreen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The pages for adding, pinning and tidying many plugins, at the size of the user's phone. The names are made up. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h806dp-xhdpi", application = VellumApplication::class)
class ManyPluginsPicturesTest : PictureTestBase() {
    private val names = listOf("Lantern House", "Quiet Harbor Stories", "Paper Moon", "Northwind Serials", "The Long Archive of Very Patient Readers", "Inkwell", "Marble Stairs", "Ember Tales", "Foxglove", "Slow River")
    private val entries = names.mapIndexed { i, n -> PluginEntry("p$i", n, "https://${n.lowercase().filter(Char::isLetter).take(18)}.example/", "English", "1.0.0", "") }
    private val languages = listOf("English" to 138, "Español" to 31, "Français" to 22, "Bahasa Indonesia" to 14)
    private fun test(i: Int, r: Result, words: String = "") = PluginTest("p$i", "1.0.0", r, words, at = 1)
    private val some = listOf(
        test(0, Result.WORKS), test(1, Result.WORKS), test(2, Result.SLOW), test(3, Result.WANTS_CHECK),
        test(4, Result.FAILS, "The novels show up, but the app can't find their chapters."), test(5, Result.FAILS, "The site can't be reached right now. Try again later.")
    ).associateBy { it.id }

    @Test
    fun addMany() {
        var asked = 0
        show { AddPluginsPage(AddPluginsUi(languages, "English", entries, emptyMap()), AddPluginsActions(onTest = { asked = it.size })) }
        compose.onNodeWithText("Test 10 plugins").performClick()
        assertEquals(10, asked)
        capture("many_1_start")
        show { AddPluginsPage(AddPluginsUi(languages, "English", entries, some, TestRun("l", 138, 6, listOf("Marble Stairs", "Ember Tales", "Foxglove"))), AddPluginsActions()) }
        waitForText("Testing 6 of 138")
        capture("many_2_testing")
        show { AddPluginsPage(AddPluginsUi(languages, "English", entries.take(6), some, ticked = setOf("p0", "p1", "p2")), AddPluginsActions()) }
        waitForText("Add 3 plugins")
        capture("many_3_choose")
        show { AddPluginsPage(AddPluginsUi(languages, "English", entries, some, adding = PluginManager.Adding("l", 41, 12)), AddPluginsActions()) }
        waitForText("Adding them")
        capture("many_4_adding")
    }

    @Test
    fun theBuiltInList() {
        show { PluginListPage(PluginManager.OWN_LIST, emptyMap(), false, null, onBack = {}, onRefresh = {}, onRemove = null, onOpen = {}) }
        waitForText("Get the list")
        capture("many_list_empty")
    }

    @Test
    fun pins() {
        runBlocking { container.preferencesStore.setSourcesPinned(setOf("royalroad"), true) }
        show { SourcesScreen(container, {}, {}, {}, {}, online = { true }) }
        waitForText("Built in")
        capture("sources_pins_top")
        scrollTo("Pinned sources only")
        settle(1_000L)
        capture("sources_pins")
        show { SheetBody("Pin your favourite sites") { PinPicker(listOf("a" to "Royal Road", "b" to "Scribble Hub", "c" to "WebNovel", "d" to "Lantern House"), setOf("a"), { _, _ -> }, {}) } }
        waitForText("Show only these")
        capture("pins_sheet")
        runBlocking { container.preferencesStore.setSourcesPinned(setOf("royalroad"), false) }
    }

    @Test
    fun yourPlugins() {
        PluginTestKit().use { kit ->
            runBlocking {
                val list = PluginTestKit.list("list", *entries.map { it.copy(url = kit.url("list.test", "/${it.id}.js")) }.toTypedArray())
                kit.answer = { r ->
                    val id = r.path.orEmpty().trim('/').removeSuffix(".js")
                    okhttp3.mockwebserver.MockResponse().setBody(PluginTestKit.plugin("", id, entries.first { it.id == id }.site))
                }
                // Tested code can be added without the internet, so the app's own manager gets it the same way.
                list.entries.forEach { e ->
                    val code = PluginTestKit.plugin("", e.id, e.site)
                    com.deathknell.vellumnovel.data.plugins.PluginStore(app.filesDir.resolve("added_plugins"))
                        .saveTried(com.deathknell.vellumnovel.data.plugins.InstalledPlugin(id = e.id, name = e.name, site = e.site, version = e.version, url = e.url, listId = "", sha256 = ""), code, e.version)
                }
                assertEquals(10, container.plugins.installAll(list.entries, list))
                container.plugins.installed.value.forEachIndexed { i, p ->
                    val r = some["p$i"] ?: test(i, Result.WORKS)
                    container.sourceRegistry.keepTest(p.sourceId, p.name, if (r.works) r else r.copy(healthError = SourceTrial.MARK + "CHAPTERS"))
                }
                container.preferencesStore.setSourcesPinned(setOf(container.plugins.installed.value[2].sourceId), true)
            }
            show { MyPluginsScreen(container, {}, {}, {}) }
            waitForText("Your plugins")
            settle(1_000L)
            capture("your_plugins")
            compose.onNodeWithText("Select").performClick()
            compose.onAllNodesWithText("Ember Tales")[0].performClick()
            settle()
            capture("your_plugins_select")
            runBlocking { container.plugins.removeAll(entries.mapTo(HashSet()) { it.id }) }
        }
    }
}
