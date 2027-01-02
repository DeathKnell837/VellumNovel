package com.deathknell.vellumnovel.data.plugins

import android.content.Context
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.network.SiteAnswerException
import com.deathknell.vellumnovel.data.sources.SourceTrial
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * Everything the screens need for plugins of other apps: opening a list, adding, updating and removing
 * plugins, and the sources they become. The app knows where LNReader's list is, which the reader asked for as a
 * fixed part of it, and shows what that list says. It comes with no plugin: the reader picks each one.
 */
class PluginManager(
    dir: File,
    private val libs: PluginLibs,
    val network: PluginNetwork,
    private val scope: CoroutineScope,
    private val limits: BoxLimits = BoxLimits()
) {
    private val store = PluginStore(dir)
    private val change = Mutex()
    private val first = CompletableDeferred<Unit>()
    private val repo = PluginRepo(network) { code -> about(code, null).entry("") }

    private val _installed = MutableStateFlow<List<InstalledPlugin>>(emptyList())
    val installed: StateFlow<List<InstalledPlugin>> = _installed.asStateFlow()

    private val _lists = MutableStateFlow<List<PluginList>>(emptyList())
    /** The lists the reader added, with what they offered when last loaded. */
    val lists: StateFlow<List<PluginList>> = _lists.asStateFlow()

    /** Many plugins that are being added right now, or null. */
    data class Adding(val listId: String, val total: Int, val done: Int = 0)

    private val _adding = MutableStateFlow<Adding?>(null)
    val adding: StateFlow<Adding?> = _adding.asStateFlow()

    private val _sources = MutableStateFlow<List<PluginSource>>(emptyList())
    /** Also the switched-off ones, so saved novels keep working. See [InstalledPlugin.enabled]. */
    val sources: StateFlow<List<PluginSource>> = _sources.asStateFlow()

    private val _waiting = MutableStateFlow(0)
    /** How many plugins of a backup are still to be fetched. */
    val waiting: StateFlow<Int> = _waiting.asStateFlow()
    private val fetching = Mutex()

    init {
        scope.launch(Dispatchers.IO) {
            try {
                change.withLock { reload() }
            } finally {
                first.complete(Unit)
            }
            _waiting.value = store.waiting().size
            if (_waiting.value > 0) fetchWaiting()
        }
    }

    /** Waits until the plugins on this phone are known, which takes a moment after the app starts. */
    suspend fun loaded() = first.await()

    fun source(sourceId: String): PluginSource? = _sources.value.firstOrNull { it.meta.id == sourceId }

    // ---- lists ----

    /** Looks what a pasted link offers. Nothing is saved or added yet. */
    suspend fun openLink(link: String): PluginList = withContext(Dispatchers.IO) { repo.open(link) }

    suspend fun keepList(list: PluginList) = changing {
        store.saveList(list)
        // Plugins from before the app kept the list's own version: what the list says now is what later ones are newer than.
        for (p in store.all()) {
            if (p.listId != list.id || p.listedVersion.isNotEmpty()) continue
            val listed = list.entries.firstOrNull { it.id == p.id }?.version ?: continue
            if (PluginVersion.isDate(listed) != PluginVersion.isDate(p.version)) store.change(p.id) { it.copy(listedVersion = listed) }
        }
    }

    /** The plugins of that list stay. The app's own list can't be removed. */
    suspend fun removeList(id: String) = changing { if (id != OWN_LIST.id) store.removeList(id) }

    /** Loads a kept list again, so that new versions show up. */
    suspend fun refreshList(id: String): PluginList {
        val old = _lists.value.firstOrNull { it.id == id } ?: throw PlainException("That list isn't in the app anymore.", PlainError.Kind.NOT_FOUND)
        val fresh = try {
            openLink(old.link)
        } catch (e: SiteAnswerException) {
            // LNReader puts each big version of its list at a new address. Its project page leads to the newest.
            if (id != OWN_LIST.id || e.code != 404) throw e
            openLink(OWN_PROJECT)
        }
        return fresh.copy(id = old.id, link = old.link, title = if (id == OWN_LIST.id) OWN_LIST.title else fresh.title).also { keepList(it) }
    }

    /** New versions, but only from the list a plugin came from. Another list can't slip in its own. */
    fun updates(list: PluginList): List<PluginEntry> = list.entries.filter { e ->
        _installed.value.any { it.id == e.id && it.listId == list.id && PluginVersion.isUpdate(e.version, it.listedVersion, it.version) }
    }

    // ---- plugins ----

    /**
     * Adds a plugin, or brings one up to date and keeps what it stored, unless it now comes from another list. [yesTo] is what the reader agreed to
     * after an [InstallResult.Ask]. Until then nothing is downloaded or changed.
     */
    suspend fun install(entry: PluginEntry, list: PluginList, yesTo: Set<PluginQuestion> = emptySet()): InstallResult = withContext(Dispatchers.IO) {
        val questions = questions(entry, list)
        if (!yesTo.containsAll(questions)) return@withContext InstallResult.Ask(questions, store.find(entry.id)!!, entry)
        val (plugin, code) = fetch(entry)
        changing { InstallResult.Done(put(plugin, code, list)) }
    }

    /**
     * Adds many, or brings many up to date, a few at a time. One that fails doesn't stop the others, and one that needs the
     * reader's yes is left out. [onEach] hears of every one, with the problem if there was one.
     */
    suspend fun installAll(entries: List<PluginEntry>, list: PluginList, onEach: (PluginEntry, Exception?) -> Unit = { _, _ -> }): Int = withContext(Dispatchers.IO) {
        val added = AtomicInteger()
        val gate = Semaphore(AT_ONCE)
        _adding.value = Adding(list.id, entries.size)
        try {
            coroutineScope {
                entries.distinctBy { it.id }.forEach { entry ->
                    launch {
                        gate.withPermit {
                            val problem = try {
                                if (questions(entry, list).isNotEmpty()) throw PlainException("${entry.name} changed its site. Open it in the list to decide.")
                                val (plugin, code) = fetch(entry)
                                change.withLock { withContext(NonCancellable) { put(plugin, code, list) } }
                                added.incrementAndGet()
                                null
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                e
                            }
                            onEach(entry, problem)
                            _adding.update { it?.copy(done = it.done + 1) }
                        }
                    }
                }
            }
        } finally {
            withContext(NonCancellable) { change.withLock { reload() } }
            _adding.value = null
        }
        added.get()
    }

    /** Tries a plugin down to a chapter without adding it. It gets no notes and leaves none. */
    suspend fun tryOut(entry: PluginEntry): SourceTrial = tryOut(entry) {}

    /** [ifItWorks] may ask it something more before it is put away. */
    suspend fun tryOut(entry: PluginEntry, ifItWorks: suspend (PluginSource) -> Unit): SourceTrial = withContext(Dispatchers.IO) {
        store.dropTried(entry.id)
        val (plugin, code) = fetch(entry)
        val notes = PluginStorage(null)
        val box = PluginBox(
            plugin.name, { code }, PluginWeb(plugin.site.toHttpUrlOrNull(), plugin.name, network), notes, libs, scope,
            network.limits, limits.copy(callMs = minOf(limits.callMs, TRY_MS))
        )
        val trial = try {
            val source = PluginSource(plugin, box, notes, network, shortLook = true)
            SourceTrial.run(source).also { if (it.works) ifItWorks(source) }
        } finally {
            withContext(NonCancellable) { box.close() }
        }
        if (trial.works || PlainError.siteCheck(trial.error) != null) store.saveTried(plugin, code, entry.version)
        trial
    }

    // ---- back from a backup ----

    /** Adds lists and plugins as they were before. The lists are here at once, the plugins are fetched beside it. */
    suspend fun bringBack(entries: List<PluginEntry>, from: Map<String, String>, off: Set<String>, lists: List<PluginList>) {
        loaded()
        changing {
            val have = store.lists().mapTo(HashSet()) { it.id } + OWN_LIST.id
            lists.filter { it.id !in have }.forEach(store::saveList)
            val here = store.all().mapTo(HashSet()) { it.id }
            val new = entries.filter { it.id !in here }.map { WaitingPlugin(it, from[it.id] ?: OWN_LIST.id, it.id !in off) }
            store.saveWaiting((new + store.waiting()).distinctBy { it.entry.id })
        }
        _waiting.value = store.waiting().size
        scope.launch(Dispatchers.IO) { fetchWaiting() }
    }

    /** Fetches what is still missing. What can't be had now is tried again at the next start, a few times. */
    suspend fun fetchWaiting() {
        if (!fetching.tryLock()) return
        try {
            loaded()
            val all = store.waiting()
            val failed = java.util.concurrent.ConcurrentHashMap<String, Exception>()
            for ((listId, group) in all.groupBy { it.listId }) {
                val list = _lists.value.firstOrNull { it.id == listId } ?: PluginList(listId, "", listId, "", emptyList())
                val here = _installed.value.mapTo(HashSet()) { it.id }
                installAll(group.map { it.entry }.filter { it.id !in here }, list) { e, problem ->
                    if (problem != null) failed[e.id] = problem else _waiting.update { (it - 1).coerceAtLeast(0) }
                }
                val off = group.filter { !it.on && !failed.containsKey(it.entry.id) }.mapTo(HashSet()) { it.entry.id }
                if (off.isNotEmpty()) setEnabled(off, false)
            }
            store.saveWaiting(all.mapNotNull { w ->
                val problem = failed[w.entry.id] ?: return@mapNotNull null
                val tries = if (PlainError.kind(problem) == PlainError.Kind.OFFLINE) w.tries else w.tries + 1
                w.copy(tries = tries).takeIf { tries < MOST_TRIES }
            })
        } finally {
            _waiting.value = store.waiting().size
            fetching.unlock()
        }
    }

    private fun questions(entry: PluginEntry, list: PluginList): Set<PluginQuestion> {
        if (!PluginRepo.isGoodId(entry.id) || PluginRepo.siteHost(entry.site) == null) throw PlainException("The app can't use this plugin.")
        val old = store.find(entry.id) ?: return emptySet()
        return buildSet {
            if (!sameSite(old.site, entry.site)) add(PluginQuestion.OTHER_SITE)
            if (old.listId != list.id) add(PluginQuestion.OTHER_LIST)
        }
    }

    /** The code of a plugin and what it says about itself. Taken from its test, if there was one, else from the internet. */
    private suspend fun fetch(entry: PluginEntry): Pair<InstalledPlugin, String> {
        store.tried(entry)?.let { return it.plugin.copy(listedVersion = entry.version) to it.code }
        val code = repo.downloadCode(entry.url)
        val about = about(code, entry)
        return InstalledPlugin(
            id = entry.id, name = entry.name, site = about.site, lang = entry.lang,
            version = about.version.ifBlank { entry.version }, url = entry.url, iconUrl = entry.iconUrl, listedVersion = entry.version, sha256 = "",
            filters = about.filters, settings = about.settings, pictureHeaders = about.pictureHeaders, chapterPages = about.chapterPages
        ) to code
    }

    /** Only while holding [change]. */
    private suspend fun put(plugin: InstalledPlugin, code: String, list: PluginList): InstalledPlugin {
        val now = System.currentTimeMillis()
        val before = store.find(plugin.id)
        // The old one first writes down its notes, so that the new one finds them.
        _sources.value.firstOrNull { it.plugin.id == plugin.id }?.close()
        // From another list it is another plugin that only has the same name. It gets nothing of the old one.
        if (before != null && before.listId != list.id) store.storageFile(plugin.id).delete()
        val saved = store.save(
            plugin.copy(listId = list.id, enabled = before?.enabled ?: true, installedAt = before?.installedAt ?: now, updatedAt = now), code
        )
        store.dropTried(plugin.id)
        return saved
    }

    suspend fun setEnabled(id: String, on: Boolean) = setEnabled(setOf(id), on)

    suspend fun setEnabled(ids: Set<String>, on: Boolean) = changing { ids.forEach { id -> store.change(id) { it.copy(enabled = on) } } }

    /** Also deletes what the plugin stored and its cookies. Saved novels and chapters stay. */
    suspend fun remove(id: String) = removeAll(setOf(id))

    suspend fun removeAll(ids: Set<String>) = changing {
        _sources.value.filter { it.plugin.id in ids }.forEach { it.close() }
        ids.forEach(store::remove)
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
        val old = _sources.value.associateBy { it.plugin.id }
        val sources = now.map { p -> old[p.id]?.takeIf { !it.closed && it.plugin.copy(enabled = p.enabled, listedVersion = p.listedVersion) == p }?.let { if (it.plugin == p) it else it.with(p) } ?: build(p) }
        old.values.filter { gone -> sources.none { it.sharesBoxWith(gone) } }.forEach { it.close() }
        _sources.value = sources
        _installed.value = now
        val kept = store.lists()
        _lists.value = listOf(kept.firstOrNull { it.id == OWN_LIST.id } ?: OWN_LIST) + kept.filter { it.id != OWN_LIST.id }
    }

    private fun build(plugin: InstalledPlugin): PluginSource {
        val storage = PluginStorage(store.storageFile(plugin.id))
        val web = PluginWeb(plugin.site.toHttpUrlOrNull(), plugin.name, network)
        val box = PluginBox(plugin.name, { store.code(plugin) }, web, storage, libs, scope, network.limits, limits)
        return PluginSource(plugin, box, storage, network)
    }

    // ---- looking inside before adding ----

    private class About(
        val id: String, val name: String, val site: String, val version: String, val filters: List<PluginOption>,
        val settings: List<PluginOption>, val pictureHeaders: Map<String, String>, val chapterPages: Boolean
    ) {
        fun entry(url: String) = PluginEntry(id, name, site, "", version.ifBlank { "0" }, url)
    }

    /** Starts the plugin once without network or storage and asks what it is. It has to be what [entry] says. */
    private suspend fun about(code: String, entry: PluginEntry?): About {
        val name = entry?.name ?: "this link"
        val box = PluginBox(name, { code }, null, PluginStorage(null), libs, scope, network.limits, limits.copy(callMs = minOf(limits.callMs, 60_000L)))
        val o = try {
            box.call("about") as? JsonObject
        } catch (e: PlainException) {
            if (e.cause is PluginScriptException && e.kind == PlainError.Kind.SITE_CHANGED) {
                throw PlainException("The app can't start the plugin for $name. It may be made for another app or be broken.", PlainError.Kind.OTHER, e.cause)
            }
            throw e
        } finally {
            box.close()
        } ?: throw PlainException("The app can't start the plugin for $name.")

        val id = o.text("id")
        val site = o.text("site").trim()
        if (!PluginRepo.isGoodId(id) || PluginRepo.siteHost(site) == null || o.text("name").isBlank()) {
            throw PlainException("That file isn't a plugin the app can use. It doesn't say which site it is for.")
        }
        if (entry != null && id != entry.id) {
            throw PlainException("The list calls this plugin \"${entry.id}\", but its code calls itself \"$id\". That isn't right, so the app didn't add it.")
        }
        if (entry != null && !sameSite(entry.site, site)) {
            throw PlainException(
                "The list says this plugin is for ${PluginRepo.siteHost(entry.site)}, but its code is for ${PluginRepo.siteHost(site)}. That isn't right, so the app didn't add it."
            )
        }
        if ((o["missing"] as? JsonArray).orEmpty().isNotEmpty()) {
            throw PlainException("The plugin for $name leaves out a part the app needs, so the app didn't add it.")
        }
        return About(
            id, o.text("name").trim().take(100), site, o.text("version").trim().take(40),
            options(o["filters"], FILTER_KINDS), options(o["settings"], SETTING_KINDS),
            (o["imageHeaders"] as? JsonObject).orEmpty().mapNotNull { (k, v) ->
                (v as? JsonPrimitive)?.contentOrNull?.takeIf { PluginWeb.mayName(k) }?.let { k to it }
            }.toMap(),
            (o["pages"] as? JsonPrimitive)?.booleanOrNull == true
        )
    }

    private fun options(all: JsonElement?, kinds: Map<String, PluginOption.Kind>): List<PluginOption> =
        (all as? JsonObject).orEmpty().entries.take(100).mapNotNull { (key, v) ->
            val o = v as? JsonObject ?: return@mapNotNull null
            PluginOption(
                key = key, label = o.text("label").ifBlank { key }.take(200),
                kind = kinds[o.text("type")] ?: if (o.text("type").isEmpty()) PluginOption.Kind.TEXT else return@mapNotNull null,
                value = o["value"] ?: JsonNull,
                choices = (o["options"] as? JsonArray).orEmpty().take(3_000).mapNotNull { c ->
                    (c as? JsonObject)?.let { PluginChoice(it.text("label").ifBlank { it.text("value") }.take(200), it.text("value")) }
                },
                suggests = (o["autocomplete"] as? JsonPrimitive)?.booleanOrNull == true
            )
        }

    companion object {
        private const val OWN_PROJECT = "https://github.com/LNReader/lnreader-plugins"

        /** LNReader's list. Empty until the reader opens it for the first time. */
        val OWN_LIST = PluginList(
            id = "github.com/lnreader/lnreader-plugins",
            link = "https://raw.githubusercontent.com/LNReader/lnreader-plugins/plugins/v3.0.0/.dist/plugins.min.json",
            title = "LNReader/lnreader-plugins", indexUrl = "", entries = emptyList()
        )

        internal const val AT_ONCE = 3
        private const val TRY_MS = 45_000L
        private const val MOST_TRIES = 5

        private val FILTER_KINDS = mapOf(
            "Text" to PluginOption.Kind.TEXT, "Picker" to PluginOption.Kind.PICK, "Switch" to PluginOption.Kind.SWITCH,
            "Checkbox" to PluginOption.Kind.CHECKS, "XCheckbox" to PluginOption.Kind.PLUS_MINUS, "MultiText" to PluginOption.Kind.WORDS
        )
        private val SETTING_KINDS = mapOf(
            "Text" to PluginOption.Kind.TEXT, "Switch" to PluginOption.Kind.SWITCH, "Select" to PluginOption.Kind.PICK, "CheckboxGroup" to PluginOption.Kind.CHECKS
        )

        /** The same host and no step down from https. Paths and a closing slash don't matter. */
        internal fun sameSite(agreed: String, now: String): Boolean {
            val a = agreed.trim().toHttpUrlOrNull() ?: return false
            val b = now.trim().toHttpUrlOrNull() ?: return false
            return a.host == b.host && (b.isHttps || !a.isHttps)
        }

        fun create(
            context: Context,
            http: ResilientHttpClient,
            scope: CoroutineScope,
            libs: PluginLibs = PluginLibs { name -> context.applicationContext.assets.open("plugin-libs/$name").bufferedReader().use { it.readText() } }
        ): PluginManager {
            val app = context.applicationContext
            return PluginManager(File(app.filesDir, "added_plugins"), libs, PluginNetwork.of(http), scope)
        }
    }
}
