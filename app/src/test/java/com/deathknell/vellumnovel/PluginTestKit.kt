package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.network.OpenedSites
import com.deathknell.vellumnovel.data.plugins.AddressRules
import com.deathknell.vellumnovel.data.plugins.BoxLimits
import com.deathknell.vellumnovel.data.plugins.InstallResult
import com.deathknell.vellumnovel.data.plugins.InstalledPlugin
import com.deathknell.vellumnovel.data.plugins.PluginEntry
import com.deathknell.vellumnovel.data.plugins.PluginLibs
import com.deathknell.vellumnovel.data.plugins.PluginList
import com.deathknell.vellumnovel.data.plugins.PluginManager
import com.deathknell.vellumnovel.data.plugins.PluginNetwork
import com.deathknell.vellumnovel.data.plugins.PluginQuestion
import com.deathknell.vellumnovel.data.plugins.PluginSource
import com.deathknell.vellumnovel.data.plugins.PublicAddresses
import com.deathknell.vellumnovel.data.plugins.WebLimits
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.Cookie
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ServerSocketFactory

/**
 * A made-up internet for plugin tests. Every *.test and *.wordpress.com name leads to a server in the test,
 * under an address that the rules are told to accept. Everything else follows the app's real rules.
 */
class PluginTestKit(
    browserCookies: (HttpUrl) -> List<Cookie> = { emptyList() },
    openedSites: OpenedSites? = null,
    web: WebLimits = WebLimits(),
    box: BoxLimits = BoxLimits(busyMs = 6_000, busyInAllMs = 12_000, callMs = 20_000)
) : AutoCloseable {
    val server = MockWebServer()
    val seen = CopyOnWriteArrayList<RecordedRequest>()
    var answer: (RecordedRequest) -> MockResponse = { MockResponse().setResponseCode(404) }
    val dir: File = Files.createTempDirectory("plugins").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                seen += request
                return answer(request)
            }
        }
        // The server asks for the name of its own address with every request, which takes seconds on Windows
        // unless the address already has one.
        server.serverSocketFactory = object : ServerSocketFactory() {
            private fun made() = object : ServerSocket() {
                override fun accept(): Socket = object : Socket() {
                    override fun getLocalAddress(): InetAddress = InetAddress.getByAddress("server.test", HERE_BYTES)
                }.also { implAccept(it) }
            }
            override fun createServerSocket(): ServerSocket = made()
            override fun createServerSocket(port: Int): ServerSocket = made()
            override fun createServerSocket(port: Int, backlog: Int): ServerSocket = made()
            override fun createServerSocket(port: Int, backlog: Int, address: InetAddress?): ServerSocket = made()
        }
        server.start(InetAddress.getByName(HERE), 0)
    }

    private val rules = object : AddressRules {
        override fun allowsUrl(url: HttpUrl) = PublicAddresses.allowsUrl(url)
        override fun allowsAddress(address: InetAddress) = address.hostAddress == HERE || PublicAddresses.allowsAddress(address)
    }

    /** Names the tests may use. "sneaky.test" looks fine and leads to the home network. */
    private val names = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> = when (hostname) {
            "sneaky.test" -> listOf(InetAddress.getByAddress(hostname, byteArrayOf(10, 0, 0, 1)))
            "mixed.test" -> listOf(InetAddress.getByAddress(hostname, HERE_BYTES), InetAddress.getByAddress(hostname, byteArrayOf(127, 0, 0, 1)))
            else -> listOf(InetAddress.getByAddress(hostname, HERE_BYTES))
        }
    }

    val network = PluginNetwork(browserCookies, openedSites, rules, minGapMs = 0, limits = web, lookup = names)
    val manager = PluginManager(dir, libs, network, scope, box)
    val port get() = server.port
    fun url(host: String, path: String = "/") = "http://$host:$port$path"

    /** Adds a plugin whose class body is [body], for the site [host]. */
    suspend fun add(
        body: String, id: String = "made", host: String = "books.test", codeId: String = id, codeHost: String = host, version: String = "1.0.0",
        listId: String = "list", yesTo: Set<PluginQuestion> = emptySet()
    ): InstallResult {
        val path = "/code/$id-$version-$codeHost.js"
        val code = plugin(body, codeId, url(codeHost), version)
        val before = answer
        answer = { r -> if (r.path == path) MockResponse().setBody(code) else before(r) }
        try {
            return manager.install(PluginEntry(id, "Made Up", url(host), "English", version, url("list.test", path)), list(listId), yesTo)
        } finally {
            answer = before
            seen.clear()
        }
    }

    suspend fun source(body: String, id: String = "made", host: String = "books.test"): PluginSource {
        val done = add(body, id, host) as InstallResult.Done
        return manager.source(done.plugin.sourceId)!!
    }

    fun folderOf(plugin: InstalledPlugin) = File(dir, "plugins/${plugin.id}")

    override fun close() {
        scope.cancel()
        server.shutdown()
        dir.deleteRecursively()
    }

    companion object {
        /** Any loopback address but 127.0.0.1, so that tests can tell the made-up internet from the phone itself. */
        const val HERE = "127.0.0.7"
        private val HERE_BYTES = byteArrayOf(127, 0, 0, 7)

        private fun asset(name: String): String =
            listOf("src/main/assets/plugin-libs/$name", "app/src/main/assets/plugin-libs/$name").map(::File).first { it.exists() }.readText()

        val libs = PluginLibs(::asset)

        fun list(id: String, vararg entries: PluginEntry) = PluginList(id, "https://lists.test", "List", "https://lists.test/plugins.json", entries.toList())

        fun plugin(body: String, id: String = "made", site: String = "http://books.test/", version: String = "1.0.0") = """
            "use strict";
            Object.defineProperty(exports, "__esModule", { value: true });
            const { fetchApi, fetchText, fetchFile } = require("@libs/fetch");
            const { storage } = require("@libs/storage");
            const { load } = require("cheerio");
            const { NovelStatus } = require("@libs/novelStatus");
            const { FilterTypes } = require("@libs/filterInputs");
            class Made {
              constructor() { this.id = "$id"; this.name = "Made Up"; this.site = "$site"; this.version = "$version"; if (this.setUp) this.setUp(); }
              async popularNovels(page, options) { return []; }
              async searchNovels(words, page) { return []; }
              async parseNovel(path) { return { path, name: "Nothing", chapters: [] }; }
              async parseChapter(path) { return "<p>Nothing</p>"; }
              $body
            }
            exports.default = new Made();
        """.trimIndent()

        /** A plugin method that does [work] and shows its result as the name of one novel. */
        fun saying(work: String) = "async popularNovels(page, options) { const say = v => [{ name: String(v), path: 'x' }]; $work }"
    }
}
