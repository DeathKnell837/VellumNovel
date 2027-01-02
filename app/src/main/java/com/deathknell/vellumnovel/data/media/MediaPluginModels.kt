package com.deathknell.vellumnovel.data.media

import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.plugins.PluginQuestion
import kotlinx.serialization.Serializable

/** One Comics or Watch plugin as a repo JSON file lists it. */
@Serializable
data class MediaPluginEntry(
    val id: String,
    val name: String,
    val kind: String,
    val site: String,
    val lang: String = "en",
    val version: String = "1.0.0",
    val url: String,
    val iconUrl: String = "",
    val format: String = InstalledMediaPlugin.FORMAT_VELLUM,
    val sampleQuery: String = ""
) {
    val mediaKind: MediaKind? get() = MediaKind.of(kind)
}

/** A Comics/Watch plugin repo loaded by link. */
@Serializable
data class MediaPluginList(
    val id: String,
    val link: String,
    val title: String,
    val indexUrl: String,
    val entries: List<MediaPluginEntry>,
    val leftOut: Int = 0,
    val loadedAt: Long = 0L
)

/** An installed Comics/Watch plugin kept in `filesDir/media_plugins`. */
@Serializable
data class InstalledMediaPlugin(
    val id: String,
    val name: String,
    val kind: String,
    /** The only site whose cookies may be lent to this plugin. */
    val site: String,
    val lang: String = "en",
    val version: String = "1.0.0",
    val url: String,
    val iconUrl: String = "",
    val listId: String = "",
    /** What its repo called this version. Repos may count in another way than the plugin itself, so updates go by this. */
    val listedVersion: String = "",
    val sha256: String,
    val enabled: Boolean = true,
    val installedAt: Long = 0L,
    val updatedAt: Long = 0L,
    val pictureHeaders: Map<String, String> = emptyMap(),
    val format: String = FORMAT_VELLUM,
    val sampleQuery: String = ""
) {
    val sourceId: String get() = SOURCE_PREFIX + id
    val mediaKind: MediaKind? get() = MediaKind.of(kind)

    fun toSourceInfo(): MediaSourceInfo = MediaSourceInfo(
        id = sourceId,
        name = name,
        kind = kind,
        type = MediaSourceInfo.TYPE_PLUGIN,
        url = site,
        note = "Plugin · ${site.removePrefix("https://").removePrefix("http://").substringBefore('/')}",
        lang = lang,
        onByDefault = true
    )

    companion object {
        const val SOURCE_PREFIX = "mplug_"
        const val PICTURE_PREFIX = "media_"
        const val FORMAT_VELLUM = "vellum"
        const val FORMAT_SORA = "sora"
        const val FORMAT_MIRU = "miru"
    }
}

@Serializable
internal data class TriedMediaPlugin(val plugin: InstalledMediaPlugin, val code: String, val listed: String = "")

/** A plugin of a backup that is not on this phone yet. */
@Serializable
internal data class WaitingMediaPlugin(val entry: MediaPluginEntry, val listId: String, val on: Boolean = true, val tries: Int = 0)

sealed interface MediaInstallResult {
    data class Done(val plugin: InstalledMediaPlugin) : MediaInstallResult
    data class Ask(val questions: Set<PluginQuestion>, val installed: InstalledMediaPlugin, val entry: MediaPluginEntry) : MediaInstallResult
}

/** Result of testing a Comics/Watch plugin inside the sandbox. */
data class MediaPluginTrial(
    val works: Boolean,
    val step: String,
    val detail: String,
    val itemCount: Int = 0,
    val partCount: Int = 0,
    val hasCover: Boolean = false,
    /** What kind of problem it was. Null when it works. */
    val problem: PlainError.Kind? = null
)
