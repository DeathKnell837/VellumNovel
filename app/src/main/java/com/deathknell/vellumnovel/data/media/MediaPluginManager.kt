package com.deathknell.vellumnovel.data.media

import android.content.Context
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.network.SiteAnswerException
import com.deathknell.vellumnovel.data.plugins.BoxLimits
import com.deathknell.vellumnovel.data.plugins.PluginBox
import com.deathknell.vellumnovel.data.plugins.PluginLibs
import com.deathknell.vellumnovel.data.plugins.PluginManager
import com.deathknell.vellumnovel.data.plugins.PluginNetwork
import com.deathknell.vellumnovel.data.plugins.PluginQuestion
import com.deathknell.vellumnovel.data.plugins.PluginRepo
import com.deathknell.vellumnovel.data.plugins.PluginScriptException
import com.deathknell.vellumnovel.data.plugins.PluginStorage
import com.deathknell.vellumnovel.data.plugins.PluginVersion
import com.deathknell.vellumnovel.data.plugins.PluginWeb
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Manages Comics & Watch plugin repos and installed plugins using the exact same closed-in
 * QuickJS sandbox ([PluginBox]) and public-internet-only firewall ([PluginNetwork]) as Novel plugins.
 */
class MediaPluginManager(
    dir: File,
    private val libs: PluginLibs,
    val network: PluginNetwork,
    private val scope: CoroutineScope,
    private val limits: BoxLimits = BoxLimits()
) {
    private val store = MediaPluginStore(dir)
    private val change = Mutex()
    private val first = CompletableDeferred<Unit>()

    private val _installed = MutableStateFlow<List<InstalledMediaPlugin>>(emptyList())
    val installed: StateFlow<List<InstalledMediaPlugin>> = _installed.asStateFlow()

    private val _lists = MutableStateFlow<List<MediaPluginList>>(emptyList())
    val lists: StateFlow<List<MediaPluginList>> = _lists.asStateFlow()

    private val _adapters = MutableStateFlow<List<MediaPluginAdapter>>(emptyList())
    val adapters: StateFlow<List<MediaPluginAdapter>> = _adapters.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            try {
                change.withLock { reload() }
            } finally {
                first.complete(Unit)
            }
            if (store.waiting().isNotEmpty()) fetchWaiting()
        }
    }

    suspend fun loaded() = first.await()

    fun adapter(sourceId: String): MediaPluginAdapter? = _adapters.value.firstOrNull { it.info.id == sourceId }

    fun pluginById(id: String): InstalledMediaPlugin? = _installed.value.firstOrNull { it.id == id }

    // ---- repos ----

    suspend fun openLink(link: String): MediaPluginList = withContext(Dispatchers.IO) {
        val pasted = link.trim().trim('<', '>', '"', '\'')
        val address = (if ("://" in pasted) pasted else "https://$pasted").toHttpUrlOrNull()
            ?.takeIf { '.' in it.host && ' ' !in pasted }
            ?: throw PlainException("That doesn't look like a link. Copy the whole address, starting with https://.")
        val project = address.takeIf { it.host == "github.com" || it.host == "www.github.com" }?.pathSegments?.filter { it.isNotEmpty() }
        if (project != null && project.size >= 2) {
            val (owner, name) = project
            val rest = project.drop(2)
            if (rest.size >= 3 && rest[0] in setOf("blob", "raw")) {
                return@withContext read(raw(owner, name.removeSuffix(".git"), rest.drop(1).joinToString("/")), pasted)
            }
            val branch = rest.takeIf { it.size >= 2 && it[0] == "tree" }?.drop(1)?.joinToString("/") ?: "HEAD"
            for (path in LIST_PATHS) {
                val url = raw(owner, name.removeSuffix(".git"), "$branch/$path")
                try {
                    return@withContext read(url, pasted)
                } catch (e: SiteAnswerException) {
                    if (e.code != 404) throw e
                }
            }
            throw PlainException("Could not find a plugins.json file in that GitHub repo. Paste its Raw link instead.", PlainError.Kind.NOT_FOUND)
        }
        read(address, pasted)
    }

    private suspend fun read(address: HttpUrl, link: String): MediaPluginList {
        if (address.encodedPath.endsWith(".js", ignoreCase = true)) {
            val code = downloadCode(address.toString())
            val about = about(code, null)
            val entry = MediaPluginEntry(about.id, about.name, about.kind, about.site, about.lang, about.version, address.toString())
            return MediaPluginList(address.toString(), link, entry.name, address.toString(), listOf(entry), loadedAt = System.currentTimeMillis())
        }
        val got = network.download(address.toString(), MAX_LIST_BYTES, address.host)
        return parseList(ResilientHttpClient.decodeSmart(got.body, got.contentType), address, link)
    }

    suspend fun keepList(list: MediaPluginList) = changing {
        store.saveList(list)
        // Plugins from before the app kept the repo's own version: what the repo says now is what later ones are newer than.
        for (p in store.all()) {
            if (p.listId != list.id || p.listedVersion.isNotEmpty()) continue
            val listed = list.entries.firstOrNull { it.id == p.id }?.version ?: continue
            if (PluginVersion.isDate(listed) != PluginVersion.isDate(p.version)) store.change(p.id) { it.copy(listedVersion = listed) }
        }
    }

    suspend fun removeList(id: String) = changing { store.removeList(id) }

    suspend fun refreshList(id: String): MediaPluginList {
        val old = _lists.value.firstOrNull { it.id == id } ?: throw PlainException("That plugin repo isn't in the app anymore.", PlainError.Kind.NOT_FOUND)
        val builtInTitle = OWN_LISTS.firstOrNull { it.id == id }?.title
        return openLink(old.link).copy(id = old.id, link = old.link, title = builtInTitle ?: old.title).also { keepList(it) }
    }

    fun updates(list: MediaPluginList): List<MediaPluginEntry> = list.entries.filter { e ->
        _installed.value.any { it.id == e.id && it.listId == list.id && PluginVersion.isUpdate(e.version, it.listedVersion, it.version) }
    }

    // ---- install / enable / remove / test ----

    suspend fun install(entry: MediaPluginEntry, list: MediaPluginList, yesTo: Set<PluginQuestion> = emptySet()): MediaInstallResult = withContext(Dispatchers.IO) {
        val questions = questions(entry, list)
        if (!yesTo.containsAll(questions)) return@withContext MediaInstallResult.Ask(questions, store.find(entry.id)!!, entry)
        val (plugin, code) = fetch(entry)
        changing { MediaInstallResult.Done(put(plugin, code, list)) }
    }

    /** Adds or updates many. One that fails doesn't stop the others. Returns how many worked. */
    suspend fun installAll(entries: List<MediaPluginEntry>, list: MediaPluginList, onEach: (MediaPluginEntry, Exception?) -> Unit = { _, _ -> }): Int {
        var done = 0
        for (entry in entries) {
            val problem = try {
                if (install(entry, list) is MediaInstallResult.Ask) throw PlainException("${entry.name} changed its site or its repo. Open it in the list to decide.")
                done++
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e
            }
            onEach(entry, problem)
        }
        return done
    }

    /** How far adding or updating many is. */
    data class Adding(val listId: String, val done: Int, val total: Int)

    private val _adding = MutableStateFlow<Adding?>(null)
    val adding: StateFlow<Adding?> = _adding.asStateFlow()

    /** Goes on when the reader leaves the page. [onDone] gets how many worked and the names of those that didn't. */
    fun addMany(entries: List<MediaPluginEntry>, list: MediaPluginList, onDone: (Int, List<String>) -> Unit) {
        if (entries.isEmpty() || !_adding.compareAndSet(null, Adding(list.id, 0, entries.size))) return
        scope.launch {
            val failed = ArrayList<String>()
            try {
                val done = installAll(entries, list) { e, problem ->
                    if (problem != null) failed += e.name
                    _adding.value = _adding.value?.let { it.copy(done = it.done + 1) }
                }
                onDone(done, failed)
            } finally {
                _adding.value = null
            }
        }
    }

    private val fetching = Mutex()

    /** Adds repos and plugins as they were before. The repos are here at once, the plugins are fetched beside it. */
    suspend fun bringBack(entries: List<MediaPluginEntry>, from: Map<String, String>, off: Set<String>, lists: List<MediaPluginList>) {
        loaded()
        changing {
            val have = store.lists().mapTo(HashSet()) { it.id }
            lists.filter { it.id !in have }.forEach(store::saveList)
            val here = store.all().mapTo(HashSet()) { it.id }
            val new = entries.filter { it.id !in here }.map { WaitingMediaPlugin(it, from[it.id].orEmpty(), it.id !in off) }
            store.saveWaiting((new + store.waiting()).distinctBy { it.entry.id })
        }
        scope.launch(Dispatchers.IO) { fetchWaiting() }
    }

    private suspend fun fetchWaiting() {
        if (!fetching.tryLock()) return
        try {
            val all = store.waiting()
            val failed = HashMap<String, Exception>()
            for ((listId, group) in all.groupBy { it.listId }) {
                val list = _lists.value.firstOrNull { it.id == listId } ?: MediaPluginList(listId, "", listId, "", emptyList())
                val here = _installed.value.mapTo(HashSet()) { it.id }
                installAll(group.map { it.entry }.filter { it.id !in here }, list) { e, problem -> if (problem != null) failed[e.id] = problem }
                group.filter { !it.on && it.entry.id !in failed }.forEach { setEnabled(it.entry.id, false) }
            }
            store.saveWaiting(all.mapNotNull { w ->
                val problem = failed[w.entry.id] ?: return@mapNotNull null
                val tries = if (PlainError.kind(problem) == PlainError.Kind.OFFLINE) w.tries else w.tries + 1
                w.copy(tries = tries).takeIf { tries < 5 }
            })
        } finally {
            fetching.unlock()
        }
    }

    suspend fun setEnabled(id: String, on: Boolean) = changing {
        store.change(id) { it.copy(enabled = on) }
    }

    suspend fun remove(id: String) = changing {
        _adapters.value.firstOrNull { it.plugin.id == id }?.close()
        store.remove(id)
    }

    private val _trials = MutableStateFlow<Map<String, MediaPluginTrial>>(emptyMap())

    /** What came out of the tries since the app started, by plugin id. */
    val trials: StateFlow<Map<String, MediaPluginTrial>> = _trials.asStateFlow()

    private fun noted(id: String, trial: MediaPluginTrial): MediaPluginTrial = trial.also { t -> _trials.update { it + (id to t) } }

    /** Runs the plugin closed-in to confirm it lists items, has parts, and opens the first chapter or video. */
    suspend fun tryOut(entry: MediaPluginEntry): MediaPluginTrial = noted(entry.id, withContext(Dispatchers.IO) {
        store.dropTried(entry.id)
        val (plugin, code) = try {
            fetch(entry)
        } catch (e: Exception) {
            return@withContext MediaPluginTrial(false, "download", PlainError.of(e), problem = PlainError.kind(e))
        }
        tryPluginCode(plugin, code, saveIfOk = true, listedVersion = entry.version)
    })

    /** Tests an already-installed plugin in its own throwaway trial box (no edits to its saved state). */
    suspend fun tryInstalled(plugin: InstalledMediaPlugin): MediaPluginTrial = noted(plugin.id, withContext(Dispatchers.IO) {
        val code = try {
            store.code(plugin)
        } catch (e: Exception) {
            return@withContext MediaPluginTrial(false, "code", PlainError.of(e), problem = PlainError.kind(e))
        }
        tryPluginCode(plugin, code, saveIfOk = false, listedVersion = plugin.version)
    })

    private suspend fun tryPluginCode(
        plugin: InstalledMediaPlugin,
        code: String,
        saveIfOk: Boolean,
        listedVersion: String
    ): MediaPluginTrial {
        val notes = PluginStorage(null)
        val box = PluginBox(
            plugin.name, { code }, PluginWeb(plugin.site.toHttpUrlOrNull(), plugin.name, network), notes, libs, scope,
            network.limits, limits.copy(callMs = minOf(limits.callMs, TRY_MS))
        )
        val adapter = MediaPluginAdapter(plugin, box)
        try {
            val items = try {
                adapter.list(1)
            } catch (e: Exception) {
                return MediaPluginTrial(false, "list", PlainError.of(e), problem = PlainError.kind(e))
            }
            if (items.isEmpty()) return MediaPluginTrial(false, "list", "It found no titles.", problem = PlainError.Kind.SITE_CHANGED)
            val first = items.first()
            val hasCover = first.cover.isNotBlank()
            val parts = try {
                adapter.parts(first)
            } catch (e: Exception) {
                return MediaPluginTrial(false, "parts", PlainError.of(e), problem = PlainError.kind(e), itemCount = items.size, hasCover = hasCover)
            }
            if (parts.isEmpty()) return MediaPluginTrial(false, "parts", "No chapters or episodes found for \"${first.title}\".", problem = PlainError.Kind.SITE_CHANGED, itemCount = items.size, hasCover = hasCover)
            val opened = try {
                adapter.open(first, parts.first())
            } catch (e: Exception) {
                return MediaPluginTrial(false, "open", PlainError.of(e), problem = PlainError.kind(e), itemCount = items.size, partCount = parts.size, hasCover = hasCover)
            }
            val openDetail = when (opened) {
                is Playable.Pages -> "${opened.urls.size} pages"
                is Playable.Video -> "video ready"
                is Playable.YouTube -> "YouTube video"
                is Playable.Web -> "web page"
            }
            if (saveIfOk) store.saveTried(plugin, code, listedVersion)
            val coverText = if (hasCover) "cover ok" else "no cover"
            return MediaPluginTrial(
                works = true,
                step = "done",
                detail = "Works · ${items.size} titles, ${parts.size} parts, $openDetail, $coverText",
                itemCount = items.size,
                partCount = parts.size,
                hasCover = hasCover
            )
        } finally {
            withContext(NonCancellable) { box.close() }
        }
    }

    private fun questions(entry: MediaPluginEntry, list: MediaPluginList): Set<PluginQuestion> {
        if (!PluginRepo.isGoodId(entry.id) || PluginRepo.siteHost(entry.site) == null || entry.mediaKind == null) {
            throw PlainException("The app can't use this plugin.")
        }
        val old = store.find(entry.id) ?: return emptySet()
        return buildSet {
            if (!PluginManager.sameSite(old.site, entry.site)) add(PluginQuestion.OTHER_SITE)
            if (old.listId != list.id) add(PluginQuestion.OTHER_LIST)
        }
    }

    private suspend fun fetch(entry: MediaPluginEntry): Pair<InstalledMediaPlugin, String> {
        store.tried(entry)?.let { return it.plugin.copy(listedVersion = entry.version) to it.code }
        val resolved = resolveEntry(entry)
        val code = downloadCode(resolved.url)
        val about = about(code, resolved)
        return InstalledMediaPlugin(
            id = resolved.id,
            name = resolved.name,
            kind = about.kind,
            site = about.site,
            lang = resolved.lang.ifBlank { about.lang },
            version = about.version.ifBlank { resolved.version },
            url = resolved.url,
            iconUrl = resolved.iconUrl,
            listedVersion = entry.version,
            sha256 = "",
            pictureHeaders = about.pictureHeaders,
            format = about.format,
            sampleQuery = resolved.sampleQuery
        ) to code
    }

    /** For Sora modules listed by manifestUrl (.json), downloads the manifest to locate scriptUrl and baseUrl. */
    private suspend fun resolveEntry(entry: MediaPluginEntry): MediaPluginEntry {
        if (entry.format != InstalledMediaPlugin.FORMAT_SORA || !entry.url.substringBefore('?').endsWith(".json", ignoreCase = true)) {
            return entry
        }
        val baseAddr = entry.url.toHttpUrlOrNull() ?: throw PlainException("Invalid plugin manifest link.")
        val got = network.download(entry.url, MAX_MANIFEST_BYTES, entry.name)
        val text = ResilientHttpClient.decodeSmart(got.body, got.contentType)
        val o = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            ?: throw PlainException("Could not read manifest for ${entry.name}.", PlainError.Kind.SITE_CHANGED)
        val rawScript = o.text("scriptUrl").ifEmpty { o.text("scriptURL") }.ifEmpty {
            throw PlainException("The manifest for ${entry.name} has no scriptUrl.", PlainError.Kind.SITE_CHANGED)
        }
        val scriptUrl = baseAddr.resolve(rawScript)?.toString()
            ?: throw PlainException("The scriptUrl for ${entry.name} is not a valid address.", PlainError.Kind.SITE_CHANGED)
        val site = o.text("baseUrl").ifEmpty { o.text("baseURL") }.takeIf { PluginRepo.siteHost(it) != null } ?: entry.site
        val version = o.text("version").take(40).ifEmpty { entry.version }
        val lang = normalizeLang(o.text("language").ifEmpty { entry.lang })
        val icon = o.text("iconUrl").ifEmpty { o.text("iconURL") }.ifEmpty { entry.iconUrl }
        return entry.copy(url = scriptUrl, site = site, version = version, lang = lang, iconUrl = icon)
    }

    private suspend fun put(plugin: InstalledMediaPlugin, code: String, list: MediaPluginList): InstalledMediaPlugin {
        val now = System.currentTimeMillis()
        val before = store.find(plugin.id)
        _adapters.value.firstOrNull { it.plugin.id == plugin.id }?.close()
        if (before != null && before.listId != list.id) store.storageFile(plugin.id).delete()
        val saved = store.save(
            plugin.copy(listId = list.id, enabled = before?.enabled ?: true, installedAt = before?.installedAt ?: now, updatedAt = now),
            code
        )
        store.dropTried(plugin.id)
        return saved
    }

    private suspend fun <T> changing(what: suspend () -> T): T = withContext(Dispatchers.IO) {
        change.withLock {
            try {
                what()
            } finally {
                withContext(NonCancellable) { reload() }
            }
        }
    }

    private suspend fun reload() {
        val now = store.all()
        val old = _adapters.value.associateBy { it.plugin.id }
        val next = now.map { p ->
            val prev = old[p.id]
            if (prev != null && !prev.closed && prev.plugin.copy(enabled = p.enabled, listedVersion = p.listedVersion) == p) {
                if (prev.plugin == p) prev else prev.withPlugin(p)
            } else {
                build(p)
            }
        }
        old.values.filter { gone -> next.none { it.plugin.id == gone.plugin.id && !gone.closed && it.plugin.sha256 == gone.plugin.sha256 && it.plugin.site == gone.plugin.site } }
            .forEach { it.close() }
        _adapters.value = next
        _installed.value = now
        _lists.value = store.lists()
    }

    private fun build(plugin: InstalledMediaPlugin): MediaPluginAdapter {
        val storage = PluginStorage(store.storageFile(plugin.id))
        val web = PluginWeb(plugin.site.toHttpUrlOrNull(), plugin.name, network)
        val box = PluginBox(plugin.name, { store.code(plugin) }, web, storage, libs, scope, network.limits, limits)
        return MediaPluginAdapter(plugin, box)
    }

    private suspend fun downloadCode(url: String): String {
        val got = network.download(url, PluginRepo.MAX_CODE_BYTES, "The plugin")
        val code = String(got.body, Charsets.UTF_8).removePrefix("\uFEFF")
        if (code.isBlank() || code.trimStart().startsWith("<")) {
            throw PlainException("That link doesn't lead to a plugin, but to a web page.", PlainError.Kind.SITE_CHANGED)
        }
        return code
    }

    private class About(
        val id: String,
        val name: String,
        val kind: String,
        val site: String,
        val lang: String,
        val version: String,
        val pictureHeaders: Map<String, String>,
        val format: String
    )

    /** Starts the plugin with NO network and NO storage to verify its identity and contract before installing. */
    private suspend fun about(code: String, entry: MediaPluginEntry?): About {
        val name = entry?.name ?: "this plugin"
        val meta = kotlinx.serialization.json.buildJsonObject {
            if (entry != null) {
                put("id", JsonPrimitive(entry.id))
                put("name", JsonPrimitive(entry.name))
                put("kind", JsonPrimitive(entry.kind))
                put("site", JsonPrimitive(entry.site))
                put("version", JsonPrimitive(entry.version))
                put("lang", JsonPrimitive(entry.lang))
                put("format", JsonPrimitive(entry.format))
            }
        }
        val box = PluginBox(name, { code }, null, PluginStorage(null), libs, scope, network.limits, limits.copy(callMs = minOf(limits.callMs, 30_000L)))
        val o = try {
            box.call("mediaAbout", meta) as? JsonObject
        } catch (e: PlainException) {
            if (e.cause is PluginScriptException && e.kind == PlainError.Kind.SITE_CHANGED) {
                throw PlainException("Could not start the plugin for $name. Check that it is a valid VellumNovel, Sora, or Miru JS plugin.", PlainError.Kind.OTHER, e.cause)
            }
            throw e
        } finally {
            box.close()
        } ?: throw PlainException("Could not read plugin details for $name.")

        val format = o.text("format").ifBlank { entry?.format ?: InstalledMediaPlugin.FORMAT_VELLUM }
        val id = o.text("id").ifBlank { entry?.id.orEmpty() }
        val site = o.text("site").trim().ifBlank { entry?.site.orEmpty() }
        val kind = o.text("kind").trim().lowercase().ifBlank { entry?.kind.orEmpty() }
        val displayName = o.text("name").trim().ifBlank { entry?.name.orEmpty() }.take(100)
        if (!PluginRepo.isGoodId(id) || PluginRepo.siteHost(site) == null || displayName.isBlank()) {
            throw PlainException("That file isn't a valid Comics/Watch plugin. It needs id, name, kind, site and playback functions.")
        }
        if (MediaKind.of(kind) == null) {
            throw PlainException("Plugin kind \"$kind\" must be manga, manhwa, anime or movie.")
        }
        if (format == InstalledMediaPlugin.FORMAT_VELLUM) {
            if (entry != null && id != entry.id) {
                throw PlainException("The repo calls this plugin \"${entry.id}\", but its code calls itself \"$id\". Refused.")
            }
            if (entry != null && !PluginManager.sameSite(entry.site, site)) {
                throw PlainException("The repo says this plugin is for ${PluginRepo.siteHost(entry.site)}, but its code is for ${PluginRepo.siteHost(site)}. Refused.")
            }
        }
        val missing = (o["missing"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        if (missing.isNotEmpty()) {
            throw PlainException("The plugin for $name is missing required functions: ${missing.joinToString(", ")}.")
        }
        val headers = (o["imageHeaders"] as? JsonObject).orEmpty().mapNotNull { (k, v) ->
            (v as? JsonPrimitive)?.contentOrNull?.takeIf { PluginWeb.mayName(k) }?.let { k to it }
        }.toMap()
        return About(
            id = id,
            name = displayName,
            kind = kind,
            site = site,
            lang = normalizeLang(o.text("lang").ifBlank { entry?.lang ?: "en" }),
            version = o.text("version").trim().ifBlank { entry?.version ?: "1.0.0" }.take(40),
            pictureHeaders = headers,
            format = format
        )
    }

    private fun raw(owner: String, name: String, path: String): HttpUrl =
        "https://raw.githubusercontent.com/$owner/$name/$path".toHttpUrlOrNull() ?: throw PlainException("That doesn't look like a link.")

    companion object {
        const val STARTER_PLUGIN_REPO = "https://raw.githubusercontent.com/DeathKnell837/VellumNovel/main/repos/media-plugins/plugins.json"

        /** Built-in community JS plugin repos for Comics & Watch (empty until opened, zero plugins pre-installed). */
        val SORA_LIST = MediaPluginList(
            id = "github.com/xdfkenny/xdfkenny-sora-modules",
            link = "https://raw.githubusercontent.com/xdfkenny/xdfkenny-sora-modules/main/modules.json",
            title = "Sora Modules",
            indexUrl = "",
            entries = emptyList()
        )
        val MIRU_LIST = MediaPluginList(
            id = "github.com/miru-project/repo",
            link = "https://raw.githubusercontent.com/miru-project/repo/main/index.json",
            title = "Miru Extensions",
            indexUrl = "",
            entries = emptyList()
        )
        val OWN_LISTS: List<MediaPluginList> = listOf(SORA_LIST, MIRU_LIST)

        fun isBuiltInList(id: String): Boolean = OWN_LISTS.any { it.id == id }

        private const val MAX_LIST_BYTES = 8L * 1024 * 1024
        private const val MAX_MANIFEST_BYTES = 512L * 1024
        private const val MAX_ENTRIES = 1_500
        private const val TRY_MS = 45_000L
        private val LIST_PATHS = listOf("modules.json", "index.json", "plugins.min.json", "plugins.json", ".dist/plugins.min.json", ".dist/plugins.json")

        internal fun parseList(text: String, address: HttpUrl, link: String): MediaPluginList {
            val start = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
            if (start.startsWith("<")) {
                throw PlainException("That link opens a web page, not a plugin repo JSON file. Copy the Raw link.", PlainError.Kind.SITE_CHANGED)
            }
            val root = runCatching { Json.parseToJsonElement(start) }.getOrNull()
                ?: throw PlainException("That file is not valid JSON.", PlainError.Kind.SITE_CHANGED)

            // 1. Single Sora module manifest (.json with scriptUrl).
            if (root is JsonObject && (root["scriptUrl"] != null || root["scriptURL"] != null)) {
                val entry = parseSoraSingleManifest(root, address)
                    ?: throw PlainException("Could not read that Sora module manifest.", PlainError.Kind.SITE_CHANGED)
                return MediaPluginList(
                    id = PluginRepo.listId(address),
                    link = link,
                    title = entry.name,
                    indexUrl = address.toString(),
                    entries = listOf(entry),
                    leftOut = 0,
                    loadedAt = System.currentTimeMillis()
                )
            }

            // 2. Sora multi-module repo ({ "modules": [...] }).
            if (root is JsonObject && root["modules"] is JsonArray) {
                val arr = root["modules"] as JsonArray
                val repoObj = root["repo"] as? JsonObject
                val title = repoObj?.text("name")?.takeIf { it.isNotBlank() }
                    ?: root.text("name").takeIf { it.isNotBlank() }
                    ?: PluginRepo.listId(address).removePrefix("github.com/")
                val good = arr.take(MAX_ENTRIES).mapNotNull { item -> (item as? JsonObject)?.let { parseSoraEntry(it, address) } }
                if (good.isEmpty()) {
                    throw PlainException("No Comics or Watch modules were found in that Sora repo.", PlainError.Kind.SITE_CHANGED)
                }
                val entries = LinkedHashMap<String, MediaPluginEntry>()
                good.forEach { e -> entries.putIfAbsent(e.id, e) }
                return MediaPluginList(
                    id = PluginRepo.listId(address),
                    link = link,
                    title = title,
                    indexUrl = address.toString(),
                    entries = entries.values.toList(),
                    leftOut = arr.size - good.size,
                    loadedAt = System.currentTimeMillis()
                )
            }

            // 3. Miru repo array ([ { "package", "type", "webSite", ... } ]).
            if (root is JsonArray && root.firstOrNull()?.let { it is JsonObject && it["package"] != null && it["webSite"] != null } == true) {
                val good = root.take(MAX_ENTRIES).mapNotNull { item -> (item as? JsonObject)?.let { parseMiruEntry(it, address) } }
                if (good.isEmpty()) {
                    throw PlainException("No Comics or Watch extensions were found in that Miru repo.", PlainError.Kind.SITE_CHANGED)
                }
                val entries = LinkedHashMap<String, MediaPluginEntry>()
                good.forEach { e -> entries.merge(e.id, e) { a, b -> if (PluginVersion.isNewer(b.version, a.version)) b else a } }
                val title = PluginRepo.listId(address).let { if (it.startsWith("github.com/")) it.removePrefix("github.com/") else address.host }
                return MediaPluginList(
                    id = PluginRepo.listId(address),
                    link = link,
                    title = title,
                    indexUrl = address.toString(),
                    entries = entries.values.toList(),
                    leftOut = root.size - good.size,
                    loadedAt = System.currentTimeMillis()
                )
            }

            // 4. VellumNovel native repo ({ "plugins": [...] } or plain array).
            val title = (root as? JsonObject)?.text("name")?.takeIf { it.isNotBlank() }
                ?: PluginRepo.listId(address).let { if (it.startsWith("github.com/")) it.removePrefix("github.com/") else address.host }
            val items = root as? JsonArray ?: (root as? JsonObject)?.get("plugins") as? JsonArray
                ?: throw PlainException("That link is not a VellumNovel, Sora, or Miru plugin repo JSON file.", PlainError.Kind.SITE_CHANGED)
            val good = items.take(MAX_ENTRIES).mapNotNull { item -> (item as? JsonObject)?.let { parseVellumEntry(it, address) } }
            if (good.isEmpty()) {
                throw PlainException(
                    if (items.isEmpty()) "That plugin repo is empty." else "No valid Comics/Watch plugins were found in that repo.",
                    PlainError.Kind.SITE_CHANGED
                )
            }
            val entries = LinkedHashMap<String, MediaPluginEntry>()
            good.forEach { e -> entries.merge(e.id, e) { a, b -> if (PluginVersion.isNewer(b.version, a.version)) b else a } }
            return MediaPluginList(
                id = PluginRepo.listId(address),
                link = link,
                title = title,
                indexUrl = address.toString(),
                entries = entries.values.toList(),
                leftOut = items.size - good.size,
                loadedAt = System.currentTimeMillis()
            )
        }

        private fun parseSoraEntry(o: JsonObject, base: HttpUrl): MediaPluginEntry? {
            val rawId = o.text("id").ifEmpty { return null }
            val id = sanitizeId("sora_$rawId") ?: return null
            val name = o.text("name").trim().take(100).ifEmpty { return null }
            val kind = mapSoraCategory(o.text("category").ifEmpty { o.text("type") }) ?: return null
            val rawManifest = o.text("manifestUrl").ifEmpty { o.text("manifestURL") }.ifEmpty { return null }
            val manifest = base.resolve(rawManifest) ?: return null
            if (manifest.scheme != "https" && manifest.scheme != "http") return null
            val icon = o.text("iconUrl").ifEmpty { o.text("iconURL") }.let { if (it.isBlank()) "" else base.resolve(it)?.toString().orEmpty() }
            val site = originOf(o.text("baseUrl")) ?: originOf(icon) ?: "${manifest.scheme}://${manifest.host}"
            val version = o.text("version").ifEmpty { o.text("updated") }.ifEmpty { "1.0.0" }.take(40)
            val lang = normalizeLang(o.text("language").ifEmpty { o.text("lang") }.ifEmpty { "en" })
            val sampleQuery = o.text("sampleQuery").take(80)
            return MediaPluginEntry(
                id = id,
                name = name,
                kind = kind,
                site = site,
                lang = lang,
                version = version,
                url = manifest.toString(),
                iconUrl = icon,
                format = InstalledMediaPlugin.FORMAT_SORA,
                sampleQuery = sampleQuery
            )
        }

        private fun parseSoraSingleManifest(o: JsonObject, base: HttpUrl): MediaPluginEntry? {
            val name = o.text("sourceName").ifEmpty { o.text("name") }.trim().take(100).ifEmpty { return null }
            val rawScript = o.text("scriptUrl").ifEmpty { o.text("scriptURL") }.ifEmpty { return null }
            val script = base.resolve(rawScript) ?: return null
            val kind = mapSoraCategory(o.text("type").ifEmpty { o.text("streamType") }) ?: "anime"
            val id = sanitizeId("sora_" + name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')) ?: return null
            val site = o.text("baseUrl").ifEmpty { o.text("baseURL") }.takeIf { PluginRepo.siteHost(it) != null }
                ?: "${script.scheme}://${script.host}"
            val icon = o.text("iconUrl").ifEmpty { o.text("iconURL") }
            val version = o.text("version").ifEmpty { "1.0.0" }.take(40)
            val lang = normalizeLang(o.text("language").ifEmpty { "en" })
            return MediaPluginEntry(
                id = id,
                name = name,
                kind = kind,
                site = site,
                lang = lang,
                version = version,
                url = script.toString(),
                iconUrl = icon,
                format = InstalledMediaPlugin.FORMAT_SORA
            )
        }

        private fun parseMiruEntry(o: JsonObject, base: HttpUrl): MediaPluginEntry? {
            val pkg = o.text("package").ifEmpty { return null }
            val id = sanitizeId("miru_$pkg") ?: return null
            val name = o.text("name").trim().take(100).ifEmpty { return null }
            val type = o.text("type").lowercase()
            val kind = when (type) {
                "manga" -> "manga"
                "bangumi" -> {
                    val hint = "${o.text("name")} ${o.text("description")}".lowercase()
                    if ("movie" in hint || "film" in hint || "drama" in hint || "tv show" in hint) "movie" else "anime"
                }
                else -> return null
            }
            val site = o.text("webSite").takeIf { PluginRepo.siteHost(it) != null } ?: return null
            val script = base.resolve("repo/$pkg.js") ?: return null
            val version = o.text("version").trim().removePrefix("v").take(40).ifEmpty { "1.0.0" }
            val icon = o.text("icon").let { if (it.isBlank()) "" else base.resolve(it)?.toString().orEmpty() }
            val lang = normalizeLang(o.text("lang").ifEmpty { "en" })
            return MediaPluginEntry(
                id = id,
                name = name,
                kind = kind,
                site = site,
                lang = lang,
                version = version,
                url = script.toString(),
                iconUrl = icon,
                format = InstalledMediaPlugin.FORMAT_MIRU
            )
        }

        private fun parseVellumEntry(o: JsonObject, base: HttpUrl): MediaPluginEntry? {
            val id = o.text("id").takeIf(PluginRepo::isGoodId) ?: return null
            val name = o.text("name").trim().take(100).ifEmpty { return null }
            val kind = o.text("kind").trim().lowercase().takeIf { MediaKind.of(it) != null } ?: return null
            val site = o.text("site").takeIf { PluginRepo.siteHost(it) != null } ?: return null
            val rawUrl = o.text("url").ifEmpty { return null }
            val resolved = base.resolve(rawUrl) ?: return null
            if (resolved.scheme != "https" && resolved.scheme != "http") return null
            val version = o.text("version").trim().take(40).ifEmpty { "1.0.0" }
            val icon = o.text("iconUrl").ifEmpty { null }?.let { base.resolve(it) }?.toString().orEmpty()
            return MediaPluginEntry(id, name, kind, site, normalizeLang(o.text("lang").ifEmpty { "en" }), version, resolved.toString(), icon)
        }

        private fun mapSoraCategory(raw: String): String? {
            val c = raw.trim().lowercase()
            if (c.isEmpty() || "novel" in c || c == "live" || c == "torrent") return null
            return when {
                "manhwa" in c -> "manhwa"
                "manga" in c || "comic" in c -> "manga"
                "movie" in c || "film" in c || "show" in c -> "movie"
                "anime" in c -> "anime"
                else -> null
            }
        }

        private fun sanitizeId(raw: String): String? {
            val clean = raw.replace(Regex("[^A-Za-z0-9._-]"), "_").replace("..", "_").take(80)
            return clean.takeIf(PluginRepo::isGoodId)
        }

        private fun originOf(url: String): String? {
            val u = url.trim().toHttpUrlOrNull() ?: return null
            if (u.scheme != "https" && u.scheme != "http") return null
            return "${u.scheme}://${u.host}"
        }

        internal fun normalizeLang(raw: String): String {
            val s = raw.trim().lowercase()
            return when {
                s.isEmpty() || s.startsWith("english") || s == "en" -> "en"
                s == "all" || s == "multi" -> "all"
                else -> s.substringBefore(' ').substringBefore('(').trim().take(20).ifEmpty { "en" }
            }
        }

        private fun JsonObject.text(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()

        fun create(context: Context, libs: PluginLibs, network: PluginNetwork, scope: CoroutineScope): MediaPluginManager {
            return MediaPluginManager(File(context.applicationContext.filesDir, "media_plugins"), libs, network, scope)
        }
    }
}
