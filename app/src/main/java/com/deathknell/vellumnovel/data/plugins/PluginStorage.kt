package com.deathknell.vellumnovel.data.plugins

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** The notes one plugin keeps, in one small file of its own. It can't name another plugin's. */
internal class PluginStorage(private val file: File?) {
    private val all = LinkedHashMap<String, String>()
    private var changed = false

    init {
        file?.takeIf { it.length() in 1..MAX_CHARS * 8L }?.let { saved ->
            runCatching { all.putAll(Json.decodeFromString<Map<String, String>>(saved.readText())) }
        }
    }

    @Synchronized
    fun get(key: String): String? = all[key]

    @Synchronized
    fun put(key: String, value: String) {
        val size = all.entries.sumOf { (k, v) -> if (k == key) 0 else k.length + v.length } + key.length + value.length
        if (size > MAX_CHARS || (key !in all && all.size >= MAX_KEYS)) throw IOException("The plugin's storage is full")
        if (all.put(key, value) != value) changed = true
    }

    @Synchronized
    fun remove(key: String) {
        if (all.remove(key) != null) changed = true
    }

    @Synchronized
    fun keys(): List<String> = all.keys.toList()

    @Synchronized
    fun save() {
        if (!changed) return
        changed = false
        file?.writeWhole(Json.encodeToString<Map<String, String>>(all).toByteArray())
    }

    companion object {
        const val MAX_CHARS = 256 * 1024
        const val MAX_KEYS = 500
    }
}

/** Either the whole new file or the old one, also when the phone dies halfway. */
internal fun File.writeWhole(bytes: ByteArray) {
    parentFile?.mkdirs()
    val fresh = File(absoluteFile.parentFile, "$name.new")
    FileOutputStream(fresh).use { out ->
        out.write(bytes)
        out.fd.sync()
    }
    if (!fresh.renameTo(this)) {
        // Windows, where the tests run, does not replace a file by renaming.
        java.nio.file.Files.move(fresh.toPath(), toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
    }
}
