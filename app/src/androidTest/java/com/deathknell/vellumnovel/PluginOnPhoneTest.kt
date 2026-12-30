package com.deathknell.vellumnovel

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.plugins.InstallResult
import com.deathknell.vellumnovel.data.plugins.PluginManager
import com.deathknell.vellumnovel.data.plugins.PluginNetwork
import com.deathknell.vellumnovel.data.plugins.PluginLibs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The script engine as Android loads it, with the plugin people use most for a site whose authors post there
 * themselves. A few requests, by hand or with [web page] in a commit message.
 */
@RunWith(AndroidJUnit4::class)
class PluginOnPhoneTest {
    @Test
    fun aPluginFromItsRepositoryDownToAChapter() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(app.cacheDir, "plugin-test").apply { deleteRecursively() }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val libs = PluginLibs { name -> app.assets.open("plugin-libs/$name").bufferedReader().use { it.readText() } }
        try {
            val manager = PluginManager(dir, libs, PluginNetwork(minGapMs = 1_500), scope)
            val list = manager.openLink("https://github.com/lnreader/lnreader-plugins")
            assertTrue("${list.entries.size} plugins", list.entries.size > 100)
            val entry = list.entries.first { it.id == "archiveofourown" }
            val start = System.currentTimeMillis()
            val plugin = (manager.install(entry, list) as InstallResult.Done).plugin
            val added = System.currentTimeMillis() - start
            val source = manager.source(plugin.sourceId)!!
            val book = source.browse().first()
            val details = source.loadDetails(book)
            val first = details.chapters.first()
            val text = source.fetchChapterRaw(details.novel, ChapterEntity(id = "c", novelId = book.id, chapterIndex = 0, title = first.title, sourceUrl = first.sourceUrl))
            println("PLUGIN added in $added ms, ${details.chapters.size} chapters, ${text.length} letters")
            assertTrue("${text.length} letters", text.length > 200)
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }
}
