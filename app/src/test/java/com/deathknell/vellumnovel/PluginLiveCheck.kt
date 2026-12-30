package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.network.BrowserCheckRequiredException
import com.deathknell.vellumnovel.data.plugins.InstallResult
import com.deathknell.vellumnovel.data.plugins.PluginManager
import com.deathknell.vellumnovel.data.plugins.PluginNetwork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.file.Files

/**
 * Real plugins on real sites, a few requests each. Never part of a normal run. By hand:
 * PLUGIN_LIST=link PLUGIN_IDS=one,two ./gradlew :app:testDebugUnitTest --tests '*PluginLiveCheck' -i
 * Only for sites whose authors publish there themselves.
 */
class PluginLiveCheck {
    @Test
    fun `list, search, book and chapter`() {
        val link = System.getenv("PLUGIN_LIST").orEmpty()
        assumeTrue(link.isNotEmpty())
        val dir = Files.createTempDirectory("live").toFile()
        val manager = PluginManager(dir, PluginTestKit.libs, PluginNetwork(minGapMs = 1_500), CoroutineScope(SupervisorJob() + Dispatchers.IO))
        fun say(what: String) = println("LIVE $what")
        runBlocking {
            val list = manager.openLink(link)
            say("list ${list.id} at ${list.indexUrl}: ${list.entries.size} plugins, ${list.leftOut} left out")
            for (id in System.getenv("PLUGIN_IDS").orEmpty().split(',').filter { it.isNotEmpty() }) {
                suspend fun <T> step(name: String, what: suspend () -> T): T? {
                    val start = System.nanoTime()
                    delay(1_000)
                    return try {
                        what().also { say("$id $name ok in ${(System.nanoTime() - start) / 1_000_000 - 1_000} ms") }
                    } catch (e: Exception) {
                        val more = if (e is BrowserCheckRequiredException) "page ${e.targetUrl}" else "because ${e.cause}"
                        say("$id $name FAILED ${e.javaClass.simpleName}: ${e.message} $more")
                        null
                    }
                }
                val entry = list.entries.firstOrNull { it.id == id } ?: run { say("$id is not in the list"); null } ?: continue
                val plugin = (step("install") { manager.install(entry, list) } as? InstallResult.Done)?.plugin ?: continue
                val source = manager.source(plugin.sourceId)!!
                say("$id v${plugin.version} for ${plugin.site}, ${plugin.filters.size} filters, ${plugin.settings.size} settings, sorts ${source.meta.orderBys.size}, tags ${source.meta.genreTags.size}")
                val books = step("list") { source.browse() }.orEmpty()
                say("$id list: ${books.size}, first ${books.firstOrNull()?.title}, cover ${books.firstOrNull()?.coverUrl != null}")
                val found = step("search") { source.search(System.getenv("PLUGIN_WORDS") ?: "dragon") }.orEmpty()
                say("$id search: ${found.size}, first ${found.firstOrNull()?.title}")
                val book = books.firstOrNull() ?: found.firstOrNull() ?: continue
                val details = step("book") { source.loadDetails(book) } ?: continue
                say("$id book: ${details.novel.status}, author ${details.novel.author.isNotBlank()}, summary ${details.novel.synopsis.length} letters, ${details.chapters.size} chapters, first ${details.chapters.firstOrNull()}, last ${details.chapters.lastOrNull()?.title}")
                val c = details.chapters.firstOrNull() ?: continue
                val text = step("chapter") {
                    source.fetchChapterRaw(details.novel, ChapterEntity(id = "c", novelId = book.id, chapterIndex = 0, title = c.title, sourceUrl = c.sourceUrl))
                }
                say("$id chapter: ${text?.let { org.jsoup.Jsoup.parse(it).text().length }} letters of text")
            }
        }
        dir.deleteRecursively()
    }
}
