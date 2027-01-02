package com.deathknell.vellumnovel.data.media

import com.deathknell.vellumnovel.data.plugins.PluginBox
import com.deathknell.vellumnovel.data.plugins.PluginPictures
import com.deathknell.vellumnovel.data.plugins.PublicAddresses
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Wraps one sandboxed Comics/Watch QuickJS plugin as a [MediaAdapter].
 * Every image URL is marked via [PluginPictures] so it loads cookie-free, and every video/web
 * URL is checked against [PublicAddresses] so a plugin can never open local files or LAN addresses.
 */
class MediaPluginAdapter internal constructor(
    val plugin: InstalledMediaPlugin,
    private val box: PluginBox,
    override val info: MediaSourceInfo = plugin.toSourceInfo()
) : MediaAdapter {

    @Volatile
    var closed = false
        private set

    /** Whether the last thing it opened may be kept on the phone. Null until it opened something. */
    @Volatile
    var saysKeep: Boolean? = null
        private set

    override suspend fun list(page: Int): List<MediaItem> {
        val args = buildJsonObject {
            put("page", page)
            if (plugin.sampleQuery.isNotBlank()) put("sampleQuery", plugin.sampleQuery)
            put("site", plugin.site)
        }
        val raw = box.call("mediaList", args, mustFind = page == 1) as? JsonArray ?: return emptyList()
        return parseItems(raw)
    }

    override suspend fun search(words: String, page: Int): List<MediaItem> {
        val args = buildJsonObject {
            put("words", words)
            put("page", page)
            put("site", plugin.site)
        }
        val raw = box.call("mediaSearch", args) as? JsonArray ?: return emptyList()
        return parseItems(raw)
    }

    override suspend fun parts(item: MediaItem): List<MediaPart> {
        val itemJson = buildJsonObject {
            put("id", item.id)
            put("title", item.title)
            put("pageUrl", item.pageUrl)
        }
        val raw = box.call("mediaParts", buildJsonObject { put("item", itemJson) }, mustFind = true) as? JsonArray ?: return emptyList()
        return raw.mapNotNull { it as? JsonObject }.mapIndexedNotNull { i, o ->
            val id = o.text("id").ifBlank { return@mapIndexedNotNull null }
            val title = o.text("title").ifBlank { "Part ${i + 1}" }.take(200)
            val idx = o.int("index") ?: i
            MediaPart(id, title, idx, o.text("detail").take(120))
        }.sortedBy { it.index }
    }

    override suspend fun open(item: MediaItem, part: MediaPart): Playable {
        val args = buildJsonObject {
            put("item", buildJsonObject { put("id", item.id); put("title", item.title); put("pageUrl", item.pageUrl) })
            put("part", buildJsonObject { put("id", part.id); put("title", part.title); put("index", part.index) })
        }
        val o = box.call("mediaOpen", args, mustFind = true) as? JsonObject ?: error("This plugin returned nothing to open")
        val pages = (o["pages"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
            .filter(::isAllowedPublicHttp)
            .map { PluginPictures.marked(it, InstalledMediaPlugin.PICTURE_PREFIX + plugin.id) }
        val mayKeep = (o["downloadable"] as? JsonPrimitive)?.booleanOrNull == true && item.licence.isNotBlank()
        saysKeep = mayKeep
        if (pages.isNotEmpty()) return Playable.Pages(pages, mayKeep)

        val video = o.text("video").trim()
        if (video.isNotBlank()) {
            if (!isAllowedPublicHttp(video)) error("This plugin returned a blocked video address")
            val subs = (o["subtitles"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { s ->
                val url = s.text("url").trim()
                if (!isAllowedPublicHttp(url)) return@mapNotNull null
                Subtitle(url, s.text("label").ifBlank { "Subtitles" }.take(60), s.text("lang").take(16))
            }
            val headers = (o["headers"] as? JsonObject).orEmpty().mapNotNull { (k, v) ->
                val value = (v as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (value.isNotEmpty() && com.deathknell.vellumnovel.data.plugins.PluginWeb.mayName(k) &&
                    !k.equals("Cookie", ignoreCase = true) && !k.equals("Authorization", ignoreCase = true)
                ) k to value else null
            }.toMap()
            return Playable.Video(video, subs, mayKeep && !video.contains(".m3u8", ignoreCase = true), o.text("fileName").take(120), headers)
        }

        val yt = o.text("youtube").trim()
        if (yt.isNotBlank() && Regex("^[A-Za-z0-9_-]{6,20}$").matches(yt)) return Playable.YouTube(yt)

        val web = o.text("web").trim()
        if (web.isNotBlank()) {
            if (!isAllowedPublicHttp(web)) error("This plugin returned a blocked page address")
            return Playable.Web(web)
        }
        error("This plugin returned nothing the app can open")
    }

    internal suspend fun close() {
        closed = true
        box.close()
    }

    internal fun withPlugin(updated: InstalledMediaPlugin): MediaPluginAdapter =
        MediaPluginAdapter(updated, box, updated.toSourceInfo()).also { it.saysKeep = saysKeep }

    private fun parseItems(raw: JsonArray): List<MediaItem> {
        val kind = MediaKind.of(plugin.kind)
        return raw.mapNotNull { it as? JsonObject }.mapNotNull { o ->
            val id = o.text("id").ifBlank { return@mapNotNull null }
            val rawTitle = o.text("title").ifBlank { id }.take(240)
            if (kind?.isVideo == true && !WatchCatalog.isFullWatchEntry(rawTitle)) return@mapNotNull null
            val cleanedTitle = if (kind?.isVideo == true) WatchCatalog.cleanWatchTitle(rawTitle, kind).showTitle else rawTitle
            val coverRaw = o.text("cover").trim()
            val cover = if (coverRaw.isNotBlank() && isAllowedPublicHttp(coverRaw)) {
                PluginPictures.marked(coverRaw, InstalledMediaPlugin.PICTURE_PREFIX + plugin.id)
            } else ""
            val pageUrl = o.text("pageUrl").trim().takeIf(::isAllowedPublicHttp).orEmpty()
            MediaItem(
                sourceId = plugin.sourceId,
                id = id,
                title = cleanedTitle,
                kind = plugin.kind,
                cover = cover,
                summary = o.text("summary").clean(600),
                licence = o.text("licence").take(60),
                year = o.text("year").take(40),
                pageUrl = pageUrl
            )
        }
    }

    private fun isAllowedPublicHttp(raw: String): Boolean {
        val url = raw.toHttpUrlOrNull() ?: return false
        return (url.scheme == "https" || url.scheme == "http") && PublicAddresses.allowsUrl(url)
    }

    private fun JsonObject.text(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
}
