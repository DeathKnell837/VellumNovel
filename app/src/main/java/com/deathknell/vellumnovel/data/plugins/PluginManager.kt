package com.deathknell.vellumnovel.data.plugins

import android.content.Context
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

/**
 * Everything the screens need for plugins of other apps: opening a list, adding, updating and removing
 * plugins, and the sources they become. The app comes with no list and no plugin.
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

    private val _sources = MutableStateFlow<List<PluginSource>>(emptyList())
    /** Also the switched-off ones, so saved novels keep working. See [InstalledPlugin.enabled]. */
    val sources: StateFlow<List<PluginSource>> = _sources.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            try {
                change.withLock { reload() }
            } finally {
                first.complete(Unit)
            }
        }
    }

    /** Waits until the plugins on this phone are known, which takes a moment after the app starts. */
    suspend fun loaded() = first.await()

    fun source(sourceId: String): PluginSource? = _sources.value.firstOrNull { it.meta.id == sourceId }

    // ---- lists ----

    /** Looks what a pasted link offers. Nothing is saved or added yet. */
    suspend fun openLink(link: String): PluginList = withContext(Dispatchers.IO) { repo.open(link) }

    suspend fun keepList(list: PluginList) = changing { store.saveList(list) }

    /** The plugins of that list stay. */
    suspend fun removeList(id: String) = changing { store.removeList(id) }

    /** Loads a kept list again, so that new versions show up. */
    suspend fun refreshList(id: String): PluginList {
        val old = _lists.value.firstOrNull { it.id == id } ?: throw PlainException("That list isn't in the app anymore.", PlainError.Kind.NOT_FOUND)
        return openLink(old.link).also { keepList(it.copy(id = old.id)) }
    }

    /** New versions, but only from the list a plugin came from. Another list can't slip in its own. */
    fun updates(list: PluginList): List<PluginEntry> = list.entries.filter { e ->
        _installed.value.any { it.id == e.id && it.listId == list.id && PluginVersion.isNewer(e.version, it.version) }
    }

    // ---- plugins ----

    /**
     * Adds a plugin, or brings one up to date and keeps what it stored, unless it now comes from another list. [yesTo] is what the reader agreed to
     * after an [InstallResult.Ask]. Until then nothing is downloaded or changed.
     */
    suspend fun install(entry: PluginEntry, list: PluginList, yesTo: Set<PluginQuestion> = emptySet()): InstallResult = withContext(Dispatchers.IO) {
        if (!PluginRepo.isGoodId(entry.id) || PluginRepo.siteHost(entry.site) == null) throw PlainException("The app can't use this plugin.")
        val old = store.find(entry.id)
        if (old != null) {
            val questions = buildSet {
                if (!sameSite(old.site, entry.site)) add(PluginQuestion.OTHER_SITE)
                if (old.listId != list.id) add(PluginQuestion.OTHER_LIST)
            }
            if (!yesTo.containsAll(questions)) return@withContext InstallResult.Ask(questions, old, entry)
        }
        val code = repo.downloadCode(entry.url)
        val about = about(code, entry)
        changing {
            val now = System.currentTimeMillis()
            val before = store.find(entry.id)
            // The old one first writes down its notes, so that the new one finds them.
            _sources.value.firstOrNull { it.plugin.id == entry.id }?.close()
            // From another list it is another plugin that only has the same name. It gets nothing of the old one.
            if (before != null && before.listId != list.id) store.storageFile(entry.id).delete()
            val saved = store.save(
                InstalledPlugin(
                    id = entry.id, name = entry.name, site = about.site, lang = entry.lang,
                    version = about.version.ifBlank { entry.version }, url = entry.url, iconUrl = entry.iconUrl, listId = list.id, sha256 = "",
                    enabled = before?.enabled ?: true, installedAt = before?.installedAt ?: now, updatedAt = now,
                    filters = about.filters, settings = about.settings, pictureHeaders = about.pictureHeaders, chapterPages = about.chapterPages
                ),
                code
            )
            InstallResult.Done(saved)
        }
    }

    suspend fun setEnabled(id: String, on: Boolean) = changing { store.change(id) { it.copy(enabled = on) } }

    /** Also deletes what the plugin stored and its cookies. Saved novels and chapters stay. */
    suspend fun remove(id: String) = changing {
        _sources.value.firstOrNull { it.plugin.id == id }?.close()
        store.remove(id)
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
        val sources = now.map { p -> old[p.id]?.takeIf { !it.closed && it.plugin.copy(enabled = p.enabled) == p }?.let { if (it.plugin == p) it else it.with(p) } ?: build(p) }
        old.values.filter { gone -> sources.none { it.sharesBoxWith(gone) } }.forEach { it.close() }
        _sources.value = sources
        _installed.value = now
        _lists.value = store.lists()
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

        fun create(context: Context, http: ResilientHttpClient, scope: CoroutineScope): PluginManager {
            val app = context.applicationContext
            val libs = PluginLibs { name -> app.assets.open("plugin-libs/$name").bufferedReader().use { it.readText() } }
            return PluginManager(File(app.filesDir, "added_plugins"), libs, PluginNetwork.of(http), scope)
        }
    }
}
