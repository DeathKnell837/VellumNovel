package com.deathknell.vellumnovel

import androidx.test.core.app.ApplicationProvider
import com.deathknell.vellumnovel.data.media.MediaPluginEntry
import com.deathknell.vellumnovel.data.media.MediaPluginList
import com.deathknell.vellumnovel.data.media.MediaPluginManager
import com.deathknell.vellumnovel.data.media.MediaStore
import com.deathknell.vellumnovel.data.plugins.PluginEntry
import com.deathknell.vellumnovel.data.plugins.PluginManager
import com.deathknell.vellumnovel.data.work.SetupKeeper
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Taking the app off and putting it back: sources, repos, pins and settings come back from the copy on the phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = VellumApplication::class)
class KeptSetupPhoneTest {
    private val app: VellumApplication = ApplicationProvider.getApplicationContext()
    private val work = Files.createTempDirectory("kept").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** One install of the app. [name] stands for its private folder, which goes with it. */
    private inner class Install(name: String, kit: PluginTestKit) {
        val dir = File(work, name)
        val novels = PluginManager(File(dir, "plugins"), PluginTestKit.libs, kit.network, scope)
        val media = MediaPluginManager(File(dir, "media"), PluginTestKit.libs, kit.network, scope)
        val mediaStore = MediaStore(File(dir, "media/state.json"), scope)
        val keeper = SetupKeeper(app, app.container.database, app.container.preferencesStore, novels, media, mediaStore, scope, File(work, "Documents")) { true }
    }

    private suspend fun until(what: String, check: () -> Boolean) =
        runCatching { withTimeout(20_000) { while (!check()) delay(20) } }.onFailure { throw AssertionError("Never: $what") }

    @Test
    fun everythingComesBackAfterAReinstall() = PluginTestKit().use { kit ->
        runBlocking {
            val prefs = app.container.preferencesStore
            val comic = """exports.default = { id: 'comic', name: 'Comic', kind: 'manga', site: 'https://comics.example', version: '1.0.0',
                async list() { return []; }, async search() { return []; }, async parts() { return []; }, async open() { return { pages: [] }; } };"""
            kit.answer = { r ->
                when (val path = r.path.orEmpty()) {
                    "/one.js", "/two.js" -> path.trim('/').removeSuffix(".js").let { MockResponse().setBody(PluginTestKit.plugin("", it, kit.url("$it.test"))) }
                    "/comic.js" -> MockResponse().setBody(comic)
                    else -> MockResponse().setResponseCode(404)
                }
            }
            val list = PluginTestKit.list("mine", *listOf("one", "two").map { PluginEntry(it, "Plugin $it", kit.url("$it.test"), "English", "1.0.0", kit.url("list.test", "/$it.js")) }.toTypedArray())
            val comics = MediaPluginList("comics", "https://lists.test", "Comics", "https://lists.test/plugins.json",
                listOf(MediaPluginEntry("comic", "Comic", "manga", "https://comics.example", url = kit.url("list.test", "/comic.js"))))

            val old = Install("old", kit)
            old.novels.keepList(list)
            assertEquals(2, old.novels.installAll(list.entries, list))
            old.novels.setEnabled("two", false)
            old.media.keepList(comics)
            assertEquals(1, old.media.installAll(comics.entries, comics))
            old.mediaStore.settings { it.copy(showMature = false, youtubeKey = "secret-key", keepScreenOn = !it.keepScreenOn) }
            val pin = old.novels.installed.value.first { it.id == "one" }.sourceId
            prefs.setSourcesPinned(setOf(pin), true)
            old.keeper.refresh()
            until("the copy is written") { old.keeper.state.value.keptAt > 0 }
            assertNull("its own copy is nothing to offer", old.keeper.state.value.found)
            val file = File(work, "Documents").listFiles()!!.single()
            ZipFile(file).use { zip ->
                zip.entries().asSequence().forEach { e -> assertFalse("no key in ${e.name}", "secret-key" in zip.getInputStream(e).readBytes().decodeToString()) }
            }

            // Android removes the app's own folder and its settings. The file in Documents stays.
            app.getSharedPreferences("setup_keeper", 0).edit().clear().commit()
            prefs.setSourcesPinned(setOf(pin), false)
            val new = Install("new", kit)
            new.keeper.refresh()
            until("the copy is found") { new.keeper.state.value.found != null }
            assertEquals(3, new.keeper.state.value.found!!.sources)
            assertEquals(2, new.keeper.state.value.found!!.repos)
            assertTrue("nothing wrote over it", file.isFile)

            new.keeper.bringBack {}
            until("the plugins are back") { new.novels.installed.value.size == 2 && new.media.installed.value.size == 1 }
            until("and the one that was off is off") { new.novels.installed.value.first { it.id == "two" }.enabled.not() }
            assertTrue(new.novels.lists.value.any { it.id == "mine" })
            assertTrue(new.media.lists.value.any { it.id == "comics" })
            assertEquals(setOf(pin), prefs.preferencesFlow.first { it.sourcesPinned.isNotEmpty() }.sourcesPinned)
            until("it is offered once") { new.keeper.state.value.found == null && !new.keeper.state.value.bringing }
            prefs.setSourcesPinned(setOf(pin), false)
        }
        scope.cancel()
        work.deleteRecursively()
        Unit
    }
}
