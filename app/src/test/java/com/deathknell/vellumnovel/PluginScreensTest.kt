package com.deathknell.vellumnovel

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.plugins.InstalledPlugin
import com.deathknell.vellumnovel.data.plugins.PluginEntry
import com.deathknell.vellumnovel.data.plugins.PluginPictures
import com.deathknell.vellumnovel.data.sources.SourceNames
import com.deathknell.vellumnovel.data.sources.SourceRegistry
import com.deathknell.vellumnovel.ui.screens.more.PluginLists
import com.deathknell.vellumnovel.ui.screens.more.PluginState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.first
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Added plugins inside the app: what a list shows, how pictures load, and that they count as sources. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class PluginScreensTest {
    private fun entry(id: String, name: String, site: String, lang: String = "English", version: String = "1.0.0") =
        PluginEntry(id, name, site, lang, version, "https://lists.test/$id.js")

    private fun mine(id: String, version: String, listId: String = "list") =
        id to InstalledPlugin(id = id, name = id, site = "https://$id.test", version = version, url = "", listId = listId, sha256 = "")

    private val list = PluginTestKit.list(
        "list",
        entry("zeta", "Zeta Tales", "https://www.zeta.test/"), entry("alfa", "Alfa", "https://alfa.test"),
        entry("beta", "Beta", "https://beta.test", version = "1.10.0"), entry("cuentos", "Cuentos", "https://cuentos.test", "\u200eEspañol")
    )
    private val have = mapOf(mine("beta", "1.9.0"), mine("alfa", "3.0.0", "another"))

    @Test
    fun `a list can be searched and shows new versions first`() {
        fun ids(words: String = "", language: String? = null) = PluginLists.find(list, have, words, language).map { it.id }
        assertEquals(listOf("beta", "alfa", "cuentos", "zeta"), ids())
        assertEquals("by site and in any order", listOf("zeta"), ids("zeta.test TALES"))
        assertEquals(listOf("cuentos"), ids("español"))
        assertEquals(listOf("cuentos"), ids(language = "Español"))
        assertEquals(emptyList<String>(), ids("nothing"))
        assertEquals(listOf("English", "Español"), PluginLists.languages(list))
        assertEquals("zeta.test", PluginLists.host(list.entries[0].site))
        val states = list.entries.associate { it.id to PluginLists.state(it, list, have[it.id]) }
        assertEquals(mapOf("zeta" to PluginState.NEW, "alfa" to PluginState.FROM_ELSEWHERE, "beta" to PluginState.UPDATE, "cuentos" to PluginState.NEW), states)
    }

    @Test
    fun `a plugin's pictures load without the reader's cookies`() = PluginTestKit().use { kit ->
        runBlocking {
            kit.source("")
            kit.answer = { MockResponse().setBody("picture") }
            val login = object : CookieJar {
                override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = Unit
                override fun loadForRequest(url: HttpUrl) = listOf(Cookie.Builder().name("login").value("secret").domain(url.host).build())
            }
            // Stands in for the app's own client. It only knows the way to the test server by address.
            val app = OkHttpClient.Builder().cookieJar(login).build()
            val loader = PluginPictures.loader(app, kit.manager)
            loader.newCall(Request.Builder().url("http://${PluginTestKit.HERE}:${kit.port}/own.jpg").build()).execute().close()
            assertEquals("login=secret", kit.seen.last().getHeader("Cookie"))

            val marked = PluginPictures.marked(kit.url("books.test", "/logout.jpg"), "made")
            loader.newCall(Request.Builder().url(marked).build()).execute().close()
            val asked = kit.seen.last()
            assertEquals("the mark never leaves the phone", "/logout.jpg", asked.path)
            assertNull(asked.getHeader("Cookie"))

            // Also when the plugin is gone and only its novels are left.
            kit.manager.remove("made")
            loader.newCall(Request.Builder().url(marked).build()).execute().close()
            assertNull(kit.seen.last().getHeader("Cookie"))

            val home = PluginPictures.marked("http://192.168.1.1/picture.jpg", "made")
            assertTrue(runCatching { loader.newCall(Request.Builder().url(home).build()).execute() }.isFailure)
        }
    }

    @Test
    fun `an added plugin is a source like the others`() = PluginTestKit().use { kit ->
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), VellumDatabase::class.java).allowMainThreadQueries().build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            runBlocking {
                val registry = SourceRegistry(ResilientHttpClient(db.sourceHealthDao()), db.customFeedDao(), db.installedExtensionDao(), scope, plugins = kit.manager)
                val id = kit.source("").meta.id
                withTimeout(10_000) { registry.sourcesFlow.first { all -> all.any { it.meta.id == id } } }
                assertNotNull(registry.byId(id))
                assertEquals(id, registry.routeUrl(kit.url("books.test", "/novel/1")))
                kit.manager.setEnabled("made", false)
                withTimeout(10_000) { registry.sourcesFlow.first { all -> all.none { it.meta.id == id } } }
                assertNotNull("saved novels still load", registry.awaitOnline(id))
                kit.manager.remove("made")
                registry.refreshDynamicSources()
                assertNull(registry.byId(id))
                assertFalse(SourceNames.isBuiltIn(id))
                assertEquals("Made", SourceNames.of(id))
            }
        } finally {
            scope.cancel()
            db.close()
        }
    }
}
