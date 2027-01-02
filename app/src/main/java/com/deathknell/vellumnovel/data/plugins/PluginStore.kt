package com.deathknell.vellumnovel.data.plugins

import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.PlainException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * The plugins and lists on this phone, as files in one folder. Each plugin has a folder of its own:
 * plugin.json (what it is), code-*.js (named after its own checksum) and notes.json (what it stored).
 * plugin.json is written last, so a plugin is either the whole new version or the whole old one.
 */
class PluginStore(private val dir: File) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val pluginsDir = File(dir, "plugins")
    private val listsFile = File(dir, "lists.json")

    @Synchronized
    fun all(): List<InstalledPlugin> = pluginsDir.listFiles().orEmpty()
        .filter { it.isDirectory }
        .mapNotNull { find(it.name) }
        .sortedBy { it.name.lowercase() }

    @Synchronized
    fun find(id: String): InstalledPlugin? {
        if (!PluginRepo.isGoodId(id)) return null
        return runCatching { json.decodeFromString<InstalledPlugin>(File(folder(id), META).readText()) }.getOrNull()?.takeIf { it.id == id }
    }

    /** Saves the code and what is known of it. Keeps what the plugin stored. */
    @Synchronized
    fun save(plugin: InstalledPlugin, code: String): InstalledPlugin {
        val folder = folder(plugin.id)
        val whole = plugin.copy(sha256 = sha256(code))
        File(folder, codeName(whole)).writeWhole(code.toByteArray())
        File(folder, META).writeWhole(json.encodeToString(whole).toByteArray())
        folder.listFiles().orEmpty().filter { it.name.startsWith("code-") && it.name != codeName(whole) }.forEach { it.delete() }
        return whole
    }

    @Synchronized
    fun change(id: String, how: (InstalledPlugin) -> InstalledPlugin): InstalledPlugin? {
        val old = find(id) ?: return null
        val new = how(old).copy(id = old.id, sha256 = old.sha256, site = old.site)
        File(folder(id), META).writeWhole(json.encodeToString(new).toByteArray())
        return new
    }

    /** The code, if it is still what was installed. */
    @Synchronized
    fun code(plugin: InstalledPlugin): String {
        val text = runCatching { File(folder(plugin.id), codeName(plugin)).readText() }.getOrNull()
        if (text == null || sha256(text) != plugin.sha256) {
            throw PlainException("The plugin for ${plugin.name} is damaged. Remove it, then add it again.", PlainError.Kind.SITE_GONE)
        }
        return text
    }

    /** Takes the plugin and everything it stored off the phone. */
    @Synchronized
    fun remove(id: String) {
        val folder = folder(id)
        // Without this file it counts as gone, also when the phone dies halfway.
        File(folder, META).delete()
        folder.deleteRecursively()
    }

    // ---- tested, but not added ----

    private fun triedFile(id: String): File {
        require(PluginRepo.isGoodId(id)) { "plugin id" }
        return File(File(dir, "tried"), "$id.json")
    }

    /** Keeps the very code that passed a test, so that adding it later needs no internet and brings no surprise. */
    internal fun saveTried(plugin: InstalledPlugin, code: String, listed: String) =
        triedFile(plugin.id).writeWhole(json.encodeToString(TriedPlugin(plugin.copy(sha256 = sha256(code)), code, listed)).toByteArray())

    internal fun tried(entry: PluginEntry): TriedPlugin? = runCatching { json.decodeFromString<TriedPlugin>(triedFile(entry.id).readText()) }.getOrNull()
        ?.takeIf { it.plugin.id == entry.id && it.plugin.url == entry.url && it.listed == entry.version && it.plugin.sha256 == sha256(it.code) }

    internal fun dropTried(id: String) { triedFile(id).delete() }

    internal fun storageFile(id: String): File = File(folder(id), "notes.json")

    private fun folder(id: String): File {
        require(PluginRepo.isGoodId(id)) { "plugin id" }
        return File(pluginsDir, id)
    }

    private fun codeName(plugin: InstalledPlugin) = "code-${plugin.sha256.take(16)}.js"

    @Synchronized
    fun lists(): List<PluginList> = runCatching { json.decodeFromString<List<PluginList>>(listsFile.readText()) }.getOrDefault(emptyList())

    @Synchronized
    fun saveList(list: PluginList) {
        val old = lists()
        val new = if (old.any { it.id == list.id }) old.map { if (it.id == list.id) list else it } else old + list
        listsFile.writeWhole(json.encodeToString(new).toByteArray())
    }

    private val waitingFile = File(dir, "waiting.json")

    /** Plugins of a backup that still have to be fetched. */
    @Synchronized
    internal fun waiting(): List<WaitingPlugin> = runCatching { json.decodeFromString<List<WaitingPlugin>>(waitingFile.readText()) }.getOrDefault(emptyList())

    @Synchronized
    internal fun saveWaiting(list: List<WaitingPlugin>) {
        if (list.isEmpty()) waitingFile.delete() else waitingFile.writeWhole(json.encodeToString(list).toByteArray())
    }

    @Synchronized
    fun removeList(id: String) = listsFile.writeWhole(json.encodeToString(lists().filter { it.id != id }).toByteArray())

    internal companion object {
        private const val META = "plugin.json"

        fun sha256(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
