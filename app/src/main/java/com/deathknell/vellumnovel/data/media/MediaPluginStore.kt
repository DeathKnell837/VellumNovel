package com.deathknell.vellumnovel.data.media

import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.plugins.PluginRepo
import com.deathknell.vellumnovel.data.plugins.writeWhole
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * Isolated on-disk storage for Comics & Watch plugins (`filesDir/media_plugins`).
 * Each plugin keeps its own metadata, SHA-256 verified script file, and isolated notes.json.
 */
class MediaPluginStore(private val dir: File) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val pluginsDir = File(dir, "plugins")
    private val listsFile = File(dir, "lists.json")

    @Synchronized
    fun all(): List<InstalledMediaPlugin> = pluginsDir.listFiles().orEmpty()
        .filter { it.isDirectory }
        .mapNotNull { find(it.name) }
        .sortedBy { it.name.lowercase() }

    @Synchronized
    fun find(id: String): InstalledMediaPlugin? {
        if (!PluginRepo.isGoodId(id)) return null
        return runCatching { json.decodeFromString<InstalledMediaPlugin>(File(folder(id), META).readText()) }.getOrNull()?.takeIf { it.id == id }
    }

    @Synchronized
    fun save(plugin: InstalledMediaPlugin, code: String): InstalledMediaPlugin {
        val folder = folder(plugin.id)
        val whole = plugin.copy(sha256 = sha256(code))
        File(folder, codeName(whole)).writeWhole(code.toByteArray())
        File(folder, META).writeWhole(json.encodeToString(whole).toByteArray())
        folder.listFiles().orEmpty().filter { it.name.startsWith("code-") && it.name != codeName(whole) }.forEach { it.delete() }
        return whole
    }

    @Synchronized
    fun change(id: String, how: (InstalledMediaPlugin) -> InstalledMediaPlugin): InstalledMediaPlugin? {
        val old = find(id) ?: return null
        val new = how(old).copy(id = old.id, sha256 = old.sha256, site = old.site)
        File(folder(id), META).writeWhole(json.encodeToString(new).toByteArray())
        return new
    }

    @Synchronized
    fun code(plugin: InstalledMediaPlugin): String {
        val text = runCatching { File(folder(plugin.id), codeName(plugin)).readText() }.getOrNull()
        if (text == null || sha256(text) != plugin.sha256) {
            throw PlainException("The plugin for ${plugin.name} is damaged. Remove it, then add it again.", PlainError.Kind.SITE_GONE)
        }
        return text
    }

    @Synchronized
    fun remove(id: String) {
        val folder = folder(id)
        File(folder, META).delete()
        folder.deleteRecursively()
    }

    private fun triedFile(id: String): File {
        require(PluginRepo.isGoodId(id)) { "plugin id" }
        return File(File(dir, "tried"), "$id.json")
    }

    internal fun saveTried(plugin: InstalledMediaPlugin, code: String, listed: String) =
        triedFile(plugin.id).writeWhole(json.encodeToString(TriedMediaPlugin(plugin.copy(sha256 = sha256(code)), code, listed)).toByteArray())

    internal fun tried(entry: MediaPluginEntry): TriedMediaPlugin? =
        runCatching { json.decodeFromString<TriedMediaPlugin>(triedFile(entry.id).readText()) }.getOrNull()
            ?.takeIf { it.plugin.id == entry.id && it.plugin.url == entry.url && it.listed == entry.version && it.plugin.sha256 == sha256(it.code) }

    internal fun dropTried(id: String) { triedFile(id).delete() }

    internal fun storageFile(id: String): File = File(folder(id), "notes.json")

    private fun folder(id: String): File {
        require(PluginRepo.isGoodId(id)) { "plugin id" }
        return File(pluginsDir, id)
    }

    private fun codeName(plugin: InstalledMediaPlugin) = "code-${plugin.sha256.take(16)}.js"

    @Synchronized
    fun lists(): List<MediaPluginList> {
        val saved = runCatching { json.decodeFromString<List<MediaPluginList>>(listsFile.readText()) }.getOrDefault(emptyList())
        val byId = saved.associateBy { it.id }
        val builtInIds = MediaPluginManager.OWN_LISTS.mapTo(HashSet()) { it.id }
        val builtIn = MediaPluginManager.OWN_LISTS.map { def ->
            byId[def.id]?.copy(title = def.title, link = def.link) ?: def
        }
        return builtIn + saved.filter { it.id !in builtInIds }
    }

    @Synchronized
    fun saveList(list: MediaPluginList) {
        val saved = runCatching { json.decodeFromString<List<MediaPluginList>>(listsFile.readText()) }.getOrDefault(emptyList())
        val new = if (saved.any { it.id == list.id }) saved.map { if (it.id == list.id) list else it } else saved + list
        listsFile.writeWhole(json.encodeToString(new).toByteArray())
    }

    private val waitingFile = File(dir, "waiting.json")

    /** Plugins of a backup that still have to be fetched. */
    @Synchronized
    internal fun waiting(): List<WaitingMediaPlugin> = runCatching { json.decodeFromString<List<WaitingMediaPlugin>>(waitingFile.readText()) }.getOrDefault(emptyList())

    @Synchronized
    internal fun saveWaiting(list: List<WaitingMediaPlugin>) {
        if (list.isEmpty()) waitingFile.delete() else waitingFile.writeWhole(json.encodeToString(list).toByteArray())
    }

    @Synchronized
    fun removeList(id: String) {
        if (MediaPluginManager.isBuiltInList(id)) return
        val saved = runCatching { json.decodeFromString<List<MediaPluginList>>(listsFile.readText()) }.getOrDefault(emptyList())
        listsFile.writeWhole(json.encodeToString(saved.filter { it.id != id }).toByteArray())
    }

    private companion object {
        const val META = "plugin.json"
        fun sha256(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
