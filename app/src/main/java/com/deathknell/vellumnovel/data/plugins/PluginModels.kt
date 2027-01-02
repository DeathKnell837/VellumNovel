package com.deathknell.vellumnovel.data.plugins

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull

/** One plugin as a list offers it. Its [id] and [site] are what the reader agrees to. */
@Serializable
data class PluginEntry(
    val id: String,
    val name: String,
    val site: String,
    val lang: String,
    val version: String,
    /** Where its code is. */
    val url: String,
    val iconUrl: String = "",
    /** The list also has a page script for it, which this app never runs. */
    val wantsPageScript: Boolean = false
)

/** What a pasted link led to. */
@Serializable
data class PluginList(
    /** Stays the same when a project moves its list to a new branch, so updates are found again. */
    val id: String,
    /** The link as the reader gave it. */
    val link: String,
    val title: String,
    /** Where the list itself was found. */
    val indexUrl: String,
    val entries: List<PluginEntry>,
    /** Entries that could not be read and are left out. */
    val leftOut: Int = 0,
    val loadedAt: Long = 0L
)

@Serializable
data class PluginChoice(val label: String, val value: String)

/** A filter or a setting that a plugin offers. [value] is what it starts with. */
@Serializable
data class PluginOption(
    val key: String,
    val label: String,
    val kind: Kind,
    val value: JsonElement = JsonNull,
    val choices: List<PluginChoice> = emptyList(),
    val suggests: Boolean = false
) {
    /** TEXT and PICK hold a text, SWITCH a yes or no, CHECKS and WORDS a list, PLUS_MINUS an object with "include" and "exclude". */
    enum class Kind { TEXT, PICK, SWITCH, CHECKS, PLUS_MINUS, WORDS }
}

/** A plugin on this phone. Everything the app shows about it is here, so no code runs to draw a list. */
@Serializable
data class InstalledPlugin(
    val id: String,
    val name: String,
    /** The site the reader agreed to. Cookies of this site and no other are lent to the plugin. */
    val site: String,
    val lang: String = "",
    val version: String,
    val url: String,
    val iconUrl: String = "",
    val listId: String = "",
    /** What its list called this version. Lists may count in another way than the plugin itself, so updates go by this. */
    val listedVersion: String = "",
    /** SHA-256 of the code. Code that doesn't match any more is not run. */
    val sha256: String,
    val enabled: Boolean = true,
    val installedAt: Long = 0L,
    val updatedAt: Long = 0L,
    val filters: List<PluginOption> = emptyList(),
    val settings: List<PluginOption> = emptyList(),
    /** Headers its pictures need, such as Referer. */
    val pictureHeaders: Map<String, String> = emptyMap(),
    val chapterPages: Boolean = false
) {
    val sourceId: String get() = SOURCE_PREFIX + id

    companion object {
        const val SOURCE_PREFIX = "ext_js_"
    }
}

/** A plugin that was tested before the reader decided. [listed] is the version its list showed then. */
@Serializable
internal data class TriedPlugin(val plugin: InstalledPlugin, val code: String, val listed: String = "")

/** A plugin of a backup that is not on this phone yet. */
@Serializable
internal data class WaitingPlugin(val entry: PluginEntry, val listId: String, val on: Boolean = true, val tries: Int = 0)

/** What the reader has to say yes to before a plugin they have is replaced. */
enum class PluginQuestion {
    /** The new version is for another site than the one they agreed to. */
    OTHER_SITE,

    /** The same plugin name, but from another list. */
    OTHER_LIST
}

sealed interface InstallResult {
    data class Done(val plugin: InstalledPlugin) : InstallResult

    /** Nothing was changed. Ask, then call again with [questions]. */
    data class Ask(val questions: Set<PluginQuestion>, val installed: InstalledPlugin, val entry: PluginEntry) : InstallResult
}

/** "1.10.0" is newer than "1.9.3". A version with a tail, such as "1.2.0-beta", comes before "1.2.0". */
object PluginVersion : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        val (aNumbers, aTail) = split(a)
        val (bNumbers, bTail) = split(b)
        for (i in 0 until maxOf(aNumbers.size, bNumbers.size)) {
            val order = (aNumbers.getOrNull(i) ?: ZERO).compareTo(bNumbers.getOrNull(i) ?: ZERO)
            if (order != 0) return order
        }
        if (aTail == bTail) return 0
        if (aTail.isEmpty()) return 1
        if (bTail.isEmpty()) return -1
        val x = aTail.split('.')
        val y = bTail.split('.')
        for (i in 0 until maxOf(x.size, y.size)) {
            val p = x.getOrNull(i) ?: return -1
            val q = y.getOrNull(i) ?: return 1
            val pn = p.toBigIntegerOrNull()
            val qn = q.toBigIntegerOrNull()
            val order = when {
                pn != null && qn != null -> pn.compareTo(qn)
                pn != null -> -1
                qn != null -> 1
                else -> p.compareTo(q)
            }
            if (order != 0) return order
        }
        return 0
    }

    fun isNewer(candidate: String, than: String): Boolean = compare(candidate, than) > 0

    /**
     * Whether a list now has a newer one than it had when the plugin was added. [listedThen] is empty for plugins from
     * before the app kept it: then the plugin's [own] version counts, unless one is a date and the other is not.
     */
    fun isUpdate(listed: String, listedThen: String, own: String): Boolean = when {
        listedThen.isNotEmpty() -> isNewer(listed, listedThen)
        isDate(listed) != isDate(own) -> false
        else -> isNewer(listed, own)
    }

    /** "2026-12-23" or "20261223". */
    fun isDate(version: String): Boolean = DATE.containsMatchIn(version.trim())

    private val DATE = Regex("^v?20\\d\\d[-._/]?(0[1-9]|1[0-2])[-._/]?[0-3]\\d")

    private val ZERO = java.math.BigInteger.ZERO

    private fun split(raw: String): Pair<List<java.math.BigInteger>, String> {
        val v = raw.trim().take(64).removePrefix("v").removePrefix("V").substringBefore('+')
        val numbers = v.takeWhile { it.isDigit() || it == '.' }
        val tail = v.drop(numbers.length).trimStart('-', '.', '_')
        return numbers.split('.').map { it.toBigIntegerOrNull() ?: ZERO } to tail
    }
}
