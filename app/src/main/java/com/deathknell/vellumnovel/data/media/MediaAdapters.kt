package com.deathknell.vellumnovel.data.media

import android.net.Uri
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** One built-in way of reading a source. Site sources have none: they open in the app's browser. */
interface MediaAdapter {
    val info: MediaSourceInfo
    suspend fun list(page: Int): List<MediaItem>
    suspend fun search(words: String, page: Int): List<MediaItem>
    suspend fun parts(item: MediaItem): List<MediaPart>
    suspend fun open(item: MediaItem, part: MediaPart): Playable
}

/** Wikimedia and others turn away unnamed apps, so every media request says who it is. */
const val MEDIA_USER_AGENT = "VellumNovel/2.5.4 (Android app; https://github.com/DeathKnell837/VellumNovel)"

internal fun OkHttpClient.text(url: String): String =
    newCall(Request.Builder().url(url).header("User-Agent", MEDIA_USER_AGENT).build()).execute().use { r ->
        if (!r.isSuccessful) error("The site answered ${r.code}")
        r.body?.string() ?: error("Empty answer")
    }

internal fun JsonElement?.str(): String = when (this) {
    null -> ""
    is JsonPrimitive -> contentOrNull.orEmpty()
    is JsonArray -> firstOrNull().str()
    else -> ""
}

internal fun JsonObject.obj(name: String): JsonObject? = this[name] as? JsonObject
internal fun JsonObject.arr(name: String): JsonArray = this[name] as? JsonArray ?: JsonArray(emptyList())

internal fun String.clean(max: Int = 600): String =
    replace(Regex("<[^>]+>"), " ").replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
        .replace(Regex("\\s+"), " ").trim().take(max)

/**
 * Internet Archive. Only items whose licence says public domain or Creative Commons are asked for,
 * whatever the repo's search says, so everything it shows may be kept and shared.
 */
class ArchiveAdapter(override val info: MediaSourceInfo, private val http: OkHttpClient, private val json: Json) : MediaAdapter {
    private val isVideo get() = info.mediaKind?.isVideo == true

    private fun query(words: String?): String {
        val base = "(${info.query.ifBlank { if (isVideo) "mediatype:movies" else "mediatype:texts" }}) AND $LICENCE"
        return if (words.isNullOrBlank()) base else "$base AND (title:(${words.replace(Regex("[():\"]"), " ")}))"
    }

    private fun find(words: String?, page: Int): List<MediaItem> {
        val url = "https://archive.org/advancedsearch.php".toHttpUrl().newBuilder()
            .addQueryParameter("q", query(words))
            .apply { listOf("identifier", "title", "licenseurl", "description", "year").forEach { addQueryParameter("fl[]", it) } }
            .apply { if (words.isNullOrBlank()) addQueryParameter("sort[]", "downloads desc") }
            .addQueryParameter("rows", "36").addQueryParameter("page", "$page").addQueryParameter("output", "json")
            .build().toString()
        val docs = json.parseToJsonElement(http.text(url)).jsonObject.obj("response")?.arr("docs") ?: return emptyList()
        return docs.mapNotNull { it as? JsonObject }.mapNotNull { d ->
            val id = d["identifier"].str().ifBlank { return@mapNotNull null }
            val rawTitle = d["title"].str().ifBlank { id }
            if (isVideo && !WatchCatalog.isFullWatchEntry(rawTitle)) return@mapNotNull null
            MediaItem(
                sourceId = info.id, id = id, title = rawTitle, kind = info.kind,
                cover = "https://archive.org/services/img/$id", summary = d["description"].str().clean(),
                licence = licenceName(d["licenseurl"].str()), year = d["year"].str(), pageUrl = "https://archive.org/details/$id"
            )
        }
    }

    override suspend fun list(page: Int) = find(null, page)
    override suspend fun search(words: String, page: Int) = find(words, page)

    private fun files(id: String): List<JsonObject> =
        json.parseToJsonElement(http.text("https://archive.org/metadata/$id/files")).jsonObject.arr("result").mapNotNull { it as? JsonObject }

    override suspend fun parts(item: MediaItem): List<MediaPart> {
        if (!isVideo) return listOf(MediaPart("read", "Read", 0))
        val all = files(item.id)
        val names = all.map { it["name"].str() }
        val picked = VIDEO_ORDER.asSequence().map { ext -> names.filter { it.endsWith(ext, true) } }.firstOrNull { it.isNotEmpty() }.orEmpty()
        // One file per episode: the same name in two sizes is one part.
        val parts = picked.groupBy { it.substringBeforeLast('.').removeSuffix(".512kb").removeSuffix("_512kb") }.values
            .map { same -> same.minByOrNull { if (it.contains("512kb")) 1 else 0 }!! }
            .sortedWith(compareBy(NaturalOrder) { it })
        return parts.mapIndexed { i, name ->
            val size = all.firstOrNull { it["name"].str() == name }?.get("size").str().toLongOrNull()
            MediaPart(name, if (parts.size == 1) "Play" else name.substringBeforeLast('.').replace('_', ' '), i,
                size?.let { "%.0f MB".format(it / 1_048_576.0) }.orEmpty())
        }
    }

    override suspend fun open(item: MediaItem, part: MediaPart): Playable {
        val base = "https://archive.org/download/${item.id}/"
        if (isVideo) {
            val subs = files(item.id).map { it["name"].str() }.filter { it.endsWith(".srt", true) || it.endsWith(".vtt", true) }
                .map { Subtitle(base + Uri.encode(it, "/"), it.substringBeforeLast('.').substringAfterLast('.').ifBlank { "Subtitles" }) }
            return Playable.Video(base + Uri.encode(part.id, "/"), subs, downloadable = true, fileName = "${item.id}-${part.id}")
        }
        // Only public domain and Creative Commons items are ever listed, see [LICENCE].
        return Playable.Pages(pages(item.id), downloadable = true)
    }

    private fun pages(id: String): List<String> {
        runCatching {
            val manifest = json.parseToJsonElement(http.text("https://iiif.archive.org/iiif/3/$id/manifest.json")).jsonObject
            val urls = manifest.arr("items").mapNotNull { canvas ->
                (canvas as? JsonObject)?.arr("items")?.firstOrNull()?.jsonObject?.arr("items")?.firstOrNull()?.jsonObject?.obj("body")?.get("id").str()
                    .takeIf { it.startsWith("https://") }
            }
            if (urls.isNotEmpty()) return urls.map { it.replace("/full/max/", "/full/800,/") }
        }
        val count = json.parseToJsonElement(http.text("https://archive.org/metadata/$id/metadata")).jsonObject.obj("result")?.get("imagecount").str().toIntOrNull() ?: 0
        return (0 until count).map { "https://archive.org/download/$id/page/n${it}_w800.jpg" }
    }

    companion object {
        const val LICENCE = "(licenseurl:*publicdomain* OR licenseurl:*creativecommons*)"
        private val VIDEO_ORDER = listOf(".mp4", ".m4v", ".webm", ".ogv")
        fun licenceName(url: String): String = when {
            url.contains("publicdomain/zero") -> "CC0, public domain"
            url.contains("publicdomain") -> "Public domain"
            url.contains("creativecommons.org/licenses/") -> "CC " + url.substringAfter("/licenses/").substringBefore('/').uppercase()
            else -> ""
        }
    }
}

/** Sorts "ep 2" before "ep 10". */
object NaturalOrder : Comparator<String> {
    private val chunk = Regex("\\d+|\\D+")
    override fun compare(a: String, b: String): Int {
        val x = chunk.findAll(a.lowercase()).map { it.value }.toList()
        val y = chunk.findAll(b.lowercase()).map { it.value }.toList()
        for (i in 0 until minOf(x.size, y.size)) {
            val p = x[i]; val q = y[i]
            val c = if (p[0].isDigit() && q[0].isDigit()) (p.toBigInteger().compareTo(q.toBigInteger())) else p.compareTo(q)
            if (c != 0) return c
        }
        return x.size - y.size
    }
}

/**
 * An official YouTube channel. Without a key it shows the channel's newest videos from YouTube's own feed.
 * With the person's own free YouTube key it lists the channel's series (playlists) and can search them.
 * Videos always play in YouTube's embedded player.
 */
class YouTubeAdapter(
    override val info: MediaSourceInfo,
    private val http: OkHttpClient,
    private val json: Json,
    private val key: () -> String
) : MediaAdapter {
    private val tokens = HashMap<Int, String>()
    private val showParts = java.util.concurrent.ConcurrentHashMap<String, List<MediaPart>>()

    private fun api(path: String, vararg q: Pair<String, String>): JsonObject {
        val url = "https://www.googleapis.com/youtube/v3/$path".toHttpUrl().newBuilder().apply {
            q.forEach { (k, v) -> addQueryParameter(k, v) }
            addQueryParameter("key", key())
        }.build().toString()
        return json.parseToJsonElement(http.text(url)).jsonObject
    }

    private fun thumb(snippet: JsonObject?): String {
        val t = snippet?.obj("thumbnails") ?: return ""
        return (t.obj("high") ?: t.obj("medium") ?: t.obj("default"))?.get("url").str()
    }

    private fun rawFeed(): List<RawWatchEntry> {
        val xml = http.text("https://www.youtube.com/feeds/videos.xml?channel_id=${info.channelId}")
        return Regex("<entry>(.*?)</entry>", RegexOption.DOT_MATCHES_ALL).findAll(xml).mapNotNull { m ->
            val e = m.groupValues[1]
            val id = Regex("<yt:videoId>([^<]+)</yt:videoId>").find(e)?.groupValues?.get(1) ?: return@mapNotNull null
            val title = Regex("<title>([^<]*)</title>").find(e)?.groupValues?.get(1).orEmpty().clean(240)
            val link = Regex("<link[^>]+rel=\"alternate\"[^>]+href=\"([^\"]+)\"").find(e)?.groupValues?.get(1)
                ?: Regex("<link[^>]+href=\"([^\"]+)\"").find(e)?.groupValues?.get(1).orEmpty()
            RawWatchEntry(
                videoId = id,
                title = title,
                cover = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
                summary = Regex("<media:description>([^<]*)</media:description>").find(e)?.groupValues?.get(1).orEmpty().clean(),
                published = Regex("<published>(\\d{4}-\\d\\d-\\d\\d)").find(e)?.groupValues?.get(1).orEmpty(),
                linkUrl = link,
                pageUrl = link.ifBlank { "https://www.youtube.com/watch?v=$id" }
            )
        }.toList()
    }

    private fun feed(): List<MediaItem> {
        val (grouped, partsMap) = WatchCatalog.groupShowEntries(info.id, info.kind, rawFeed())
        showParts.putAll(partsMap)
        return grouped
    }

    override suspend fun list(page: Int): List<MediaItem> {
        if (key().isBlank()) return if (page == 1) feed() else emptyList()
        if (page > 1 && tokens[page] == null) return emptyList()
        val r = api("playlists", "part" to "snippet,contentDetails", "channelId" to info.channelId, "maxResults" to "30",
            *(tokens[page]?.let { arrayOf("pageToken" to it) } ?: emptyArray()))
        r["nextPageToken"].str().takeIf { it.isNotBlank() }?.let { tokens[page + 1] = it }
        val kind = info.mediaKind ?: MediaKind.ANIME
        return r.arr("items").mapNotNull { it as? JsonObject }.mapNotNull { p ->
            val s = p.obj("snippet")
            val rawTitle = s?.get("title").str()
            if (!WatchCatalog.isFullWatchEntry(rawTitle)) return@mapNotNull null
            val cleaned = WatchCatalog.cleanWatchTitle(rawTitle, kind)
            MediaItem(info.id, "pl:${p["id"].str()}", cleaned.showTitle, info.kind, thumb(s), s?.get("description").str().clean(),
                year = p.obj("contentDetails")?.get("itemCount").str().let { if (it.isBlank()) "" else "$it episodes" },
                pageUrl = "https://www.youtube.com/playlist?list=${p["id"].str()}")
        }
    }

    override suspend fun search(words: String, page: Int): List<MediaItem> {
        if (key().isBlank()) return feed().filter { it.title.contains(words, ignoreCase = true) }
        val r = api("search", "part" to "snippet", "channelId" to info.channelId, "q" to words, "maxResults" to "20", "type" to "playlist,video")
        val kind = info.mediaKind ?: MediaKind.ANIME
        return r.arr("items").mapNotNull { it as? JsonObject }.mapNotNull { h ->
            val id = h.obj("id") ?: return@mapNotNull null
            val s = h.obj("snippet")
            val rawTitle = s?.get("title").str().clean(240)
            if (!WatchCatalog.isFullWatchEntry(rawTitle)) return@mapNotNull null
            val pl = id["playlistId"].str(); val v = id["videoId"].str()
            val itemKey = if (pl.isNotBlank()) "pl:$pl" else if (v.isNotBlank()) "v:$v" else return@mapNotNull null
            val cleaned = WatchCatalog.cleanWatchTitle(rawTitle, kind)
            MediaItem(info.id, itemKey, cleaned.showTitle, info.kind, thumb(s), s?.get("description").str().clean(), year = cleaned.episodeLabel.ifBlank { cleaned.year })
        }
    }

    override suspend fun parts(item: MediaItem): List<MediaPart> {
        if (item.id.startsWith("show:")) {
            showParts[item.key]?.takeIf { it.isNotEmpty() }?.let { return it }
            feed()
            return showParts[item.key].orEmpty()
        }
        if (item.id.startsWith("v:")) return listOf(MediaPart(item.id.removePrefix("v:"), "Play", 0))
        val out = ArrayList<MediaPart>()
        var token = ""
        repeat(6) {
            val r = api("playlistItems", "part" to "snippet", "playlistId" to item.id.removePrefix("pl:"), "maxResults" to "50",
                *(if (token.isNotBlank()) arrayOf("pageToken" to token) else emptyArray()))
            r.arr("items").mapNotNull { it as? JsonObject }.forEach { v ->
                val s = v.obj("snippet")
                val vid = s?.obj("resourceId")?.get("videoId").str()
                val title = s?.get("title").str()
                if (vid.isNotBlank() && title != "Private video" && title != "Deleted video" && WatchCatalog.isFullWatchEntry(title)) {
                    out += MediaPart(vid, WatchCatalog.cleanEpisodeTitle(title, item.title, out.size), out.size)
                }
            }
            token = r["nextPageToken"].str()
            if (token.isBlank()) return out
        }
        return out
    }

    override suspend fun open(item: MediaItem, part: MediaPart): Playable = Playable.YouTube(part.id)
}

/** Pepper&Carrot by David Revoy, CC BY 4.0. One series, every episode a chapter. */
class PepperCarrotAdapter(override val info: MediaSourceInfo, private val http: OkHttpClient, private val json: Json) : MediaAdapter {
    private val base = "https://www.peppercarrot.com/0_sources/"
    private val lang get() = info.lang.ifBlank { "en" }
    private val series = MediaItem(info.id, "peppercarrot", "Pepper&Carrot", info.kind,
        cover = "${base}ep01_Potion-of-Flight/low-res/en_Pepper-and-Carrot_by-David-Revoy_E01P01.jpg",
        summary = "Pepper, a young witch, and her cat Carrot, in a world of magic and potions. By David Revoy.",
        licence = "CC BY 4.0", pageUrl = "https://www.peppercarrot.com/$lang/")

    private fun episodes(): List<JsonObject> = json.parseToJsonElement(http.text("${base}episodes-v1.json")).jsonArray.mapNotNull { it as? JsonObject }

    override suspend fun list(page: Int) = if (page == 1) listOf(series) else emptyList()
    override suspend fun search(words: String, page: Int) =
        if (page == 1 && ("pepper".contains(words.lowercase()) || words.lowercase().contains("pepper") || words.lowercase().contains("carrot"))) listOf(series) else emptyList()

    override suspend fun parts(item: MediaItem): List<MediaPart> = episodes().mapIndexed { i, e ->
        val name = e["name"].str()
        MediaPart(name, "Episode ${i + 1}: " + name.substringAfter('_').replace('-', ' '), i)
    }

    override suspend fun open(item: MediaItem, part: MediaPart): Playable {
        val ep = episodes().firstOrNull { it["name"].str() == part.id } ?: error("This episode is gone")
        val pages = ep.obj("pages") ?: error("This episode has no pages")
        val translated = ep.arr("translated_languages").any { it.str() == lang }
        val l = if (translated) lang else "en"
        val order = listOf("title") + pages.keys.filter { it.all(Char::isDigit) }.sortedBy { it.toInt() } + listOf("credits")
        return Playable.Pages(order.mapNotNull { k -> pages[k].str().takeIf { it.isNotBlank() } }.map { "$base${part.id}/low-res/${l}_$it" }, downloadable = true)
    }
}

/**
 * Wikimedia Commons: films whose licence Commons has checked. [MediaSourceInfo.query] is a category.
 * Plays the 720p copy Commons makes of each film, not the large original.
 */
class CommonsAdapter(override val info: MediaSourceInfo, private val http: OkHttpClient, private val json: Json) : MediaAdapter {
    private val tokens = HashMap<Int, String>()

    private fun ask(extra: List<Pair<String, String>>): JsonObject {
        val url = "https://commons.wikimedia.org/w/api.php".toHttpUrl().newBuilder().apply {
            (listOf("action" to "query", "format" to "json", "prop" to "imageinfo", "iiprop" to "url|extmetadata|mediatype", "iiurlwidth" to "480") + extra)
                .forEach { (k, v) -> addQueryParameter(k, v) }
        }.build().toString()
        return json.parseToJsonElement(http.text(url)).jsonObject
    }

    private fun items(r: JsonObject): List<MediaItem> = r.obj("query")?.obj("pages")?.values.orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { p ->
        val ii = p.arr("imageinfo").firstOrNull() as? JsonObject ?: return@mapNotNull null
        if (ii["mediatype"].str() != "VIDEO") return@mapNotNull null
        val meta = ii.obj("extmetadata")
        val title = p["title"].str().removePrefix("File:")
        val displayTitle = meta?.obj("ObjectName")?.get("value").str().clean(120).ifBlank { title.substringBeforeLast('.') }
        if (!WatchCatalog.isFullWatchEntry(displayTitle)) return@mapNotNull null
        MediaItem(
            info.id, title, displayTitle, info.kind,
            cover = ii["thumburl"].str(), summary = meta?.obj("ImageDescription")?.get("value").str().clean(),
            licence = meta?.obj("LicenseShortName")?.get("value").str().clean(40),
            year = meta?.obj("DateTimeOriginal")?.get("value").str().clean(20).take(4),
            pageUrl = ii["descriptionurl"].str()
        )
    }.sortedBy { it.title }

    override suspend fun list(page: Int): List<MediaItem> {
        if (page > 1 && tokens[page] == null) return emptyList()
        val r = ask(listOf("generator" to "categorymembers", "gcmtitle" to "Category:${info.query}", "gcmtype" to "file", "gcmlimit" to "40") +
            (tokens[page]?.let { listOf("gcmcontinue" to it) } ?: emptyList()))
        r.obj("continue")?.get("gcmcontinue").str().takeIf { it.isNotBlank() }?.let { tokens[page + 1] = it }
        return items(r)
    }

    override suspend fun search(words: String, page: Int): List<MediaItem> =
        items(ask(listOf("generator" to "search", "gsrsearch" to "$words incategory:\"${info.query}\"", "gsrnamespace" to "6", "gsrlimit" to "20")))

    override suspend fun parts(item: MediaItem) = listOf(MediaPart(item.id, "Play", 0))

    override suspend fun open(item: MediaItem, part: MediaPart): Playable {
        val url = "https://commons.wikimedia.org/w/api.php".toHttpUrl().newBuilder()
            .addQueryParameter("action", "query").addQueryParameter("format", "json").addQueryParameter("titles", "File:${item.id}")
            .addQueryParameter("prop", "videoinfo").addQueryParameter("viprop", "derivatives|url").build().toString()
        val info = json.parseToJsonElement(http.text(url)).jsonObject.obj("query")?.obj("pages")?.values?.firstOrNull()?.jsonObject
            ?.arr("videoinfo")?.firstOrNull()?.jsonObject ?: error("This film is gone")
        // The phone's screen is 720 pixels high: the largest copy up to 720p, else the smallest one.
        val copies = info.arr("derivatives").mapNotNull { it as? JsonObject }
            .filter { it["src"].str().startsWith("https://") && it["type"].str().startsWith("video/webm") }
            .map { it["src"].str() to (it["height"].str().toIntOrNull() ?: 0) }
        val pick = copies.filter { it.second in 1..720 }.maxByOrNull { it.second } ?: copies.minByOrNull { it.second }
        val src = pick?.first ?: info["url"].str().substringBefore('?')
        return Playable.Video(src, downloadable = true, fileName = src.substringAfterLast('/'))
    }
}
