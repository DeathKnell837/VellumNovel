package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.CustomFeedEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.net.URI
import java.security.MessageDigest

class OpdsSource(
    private val httpClient: ResilientHttpClient,
    private val getFeeds: suspend () -> List<CustomFeedEntity>
) : NovelSource {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    override val meta = SourceMeta(
        id = "opds",
        displayName = "Book catalogs",
        shortName = "Book catalog",
        badge = "BC",
        description = "Your own book collections on the web",
        healthCheckUrl = "",
        accentColorHex = 0xFF0E7490L,
        iconLabel = "BC"
    )

    override suspend fun browse(page: Int): List<NovelEntity> {
        val feeds = getFeeds().filter { it.enabled && it.feedType.equals("OPDS", ignoreCase = true) }
        if (page > 1) return emptyList()
        return everyFeed(feeds) { feed ->
            val root = load(feed, feed.url)
            parseOpdsEntries(root, feed.url, feed.name).ifEmpty {
                // Many catalogs open with a list of sections, such as "New" and "By author".
                sections(root, feed.url).take(MAX_SECTIONS).flatMap { parseOpdsEntries(load(feed, it), it, feed.name) }.distinctBy { it.id }
            }
        }
    }

    private suspend fun load(feed: CustomFeedEntity, url: String): String = httpClient.getString(
        url, meta.id, feed.name,
        basicAuthUser = feed.username.takeIf { it.isNotBlank() },
        basicAuthPass = feed.password
    )

    /** Addresses of the lists inside a catalog page that has no books itself. */
    fun sections(raw: String, feedUrl: String): List<String> {
        if (raw.trimStart('\uFEFF', ' ', '\n').startsWith("{")) {
            val root = runCatching { json.parseToJsonElement(raw.trimStart('\uFEFF')).jsonObject }.getOrNull() ?: return emptyList()
            return (root["navigation"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonObject)?.get("href")?.jsonPrimitive?.contentOrNull }
                .map { resolveUrl(runCatching { URI(feedUrl) }.getOrNull(), it) }.distinct()
        }
        return Jsoup.parse(raw, feedUrl, Parser.xmlParser()).select("entry > link")
            .filter { "atom+xml" in it.attr("type") || it.attr("rel") == "subsection" }
            .map { resolveUrl(runCatching { URI(feedUrl) }.getOrNull(), it.attr("href")) }
            .filter { it != feedUrl }.distinct()
    }

    private fun JsonArray?.orEmpty(): List<kotlinx.serialization.json.JsonElement> = this ?: emptyList()

    override suspend fun search(query: String, page: Int): List<NovelEntity> {
        val q = query.trim().lowercase()
        val all = browse(page)
        if (q.isEmpty()) return all
        return all.filter {
            it.title.lowercase().contains(q) || it.author.lowercase().contains(q) || it.synopsis.lowercase().contains(q)
        }
    }

    override suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails {
        val epub = novel.epubUrl
        return RemoteNovelDetails(
            novel = novel,
            chapters = listOf(
                RemoteChapterRef(
                    index = 0,
                    title = "Whole book",
                    sourceUrl = epub ?: novel.sourceUrl
                )
            )
        )
    }

    override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String {
        if (!novel.epubUrl.isNullOrBlank()) throw PlainException("This is a whole book. Save it on your phone first, then open it.")
        val url = chapter.sourceUrl.ifBlank { novel.sourceUrl }
        val auth = findAuthForUrl(url)
        return httpClient.getString(
            url,
            meta.id,
            meta.displayName,
            basicAuthUser = auth?.first,
            basicAuthPass = auth?.second,
            maxRetries = 1
        )
    }

    override suspend fun downloadFullEpub(novel: NovelEntity): ByteArray? {
        val url = novel.epubUrl ?: return null
        val auth = findAuthForUrl(url)
        val bytes = httpClient.getBytes(
            url, meta.id, meta.displayName,
            basicAuthUser = auth?.first, basicAuthPass = auth?.second, maxRetries = 1
        ).first
        // Every EPUB is a zip file, which starts with these two letters.
        return bytes.takeIf { it.size > 200 && it[0] == 'P'.code.toByte() && it[1] == 'K'.code.toByte() }
    }

    private suspend fun findAuthForUrl(url: String): Pair<String, String>? {
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull() ?: return null
        val feed = getFeeds().firstOrNull {
            it.feedType.equals("OPDS", ignoreCase = true) &&
                it.username.isNotBlank() &&
                runCatching { URI(it.url).host?.lowercase() }.getOrNull() == host
        } ?: return null
        return feed.username to feed.password
    }

    fun parseOpdsEntries(raw: String, feedUrl: String, feedName: String): List<NovelEntity> {
        val trimmed = raw.trimStart('\uFEFF').trimStart()
        if (trimmed.startsWith("{")) {
            return parseOpds2Json(trimmed, feedUrl, feedName)
        }
        return parseOpds1Xml(trimmed, feedUrl, feedName)
    }

    fun parseOpds2Json(rawJson: String, feedUrl: String, feedName: String): List<NovelEntity> {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return emptyList()
        val baseUri = runCatching { URI(feedUrl) }.getOrNull()
        val pubs = buildList {
            root["publications"]?.jsonArray?.forEach { if (it is JsonObject) add(it) }
            root["groups"]?.jsonArray?.forEach { grp ->
                (grp as? JsonObject)?.get("publications")?.jsonArray?.forEach { if (it is JsonObject) add(it) }
            }
        }
        return pubs.mapNotNull { pub ->
            val metadata = pub["metadata"] as? JsonObject ?: return@mapNotNull null
            val title = metadata["title"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val author = when (val a = metadata["author"]) {
                is JsonArray -> a.mapNotNull { el ->
                    when (el) {
                        is JsonObject -> el["name"]?.jsonPrimitive?.contentOrNull
                        else -> el.jsonPrimitive.contentOrNull
                    }
                }.joinToString(", ")
                is JsonObject -> a["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                else -> a?.jsonPrimitive?.contentOrNull.orEmpty()
            }.ifBlank { feedName }
            val synopsis = metadata["description"]?.jsonPrimitive?.contentOrNull?.let { Jsoup.parse(it).text().trim() }.orEmpty()
            val tags = (metadata["subject"] as? JsonArray)?.mapNotNull { el ->
                when (el) {
                    is JsonObject -> el["name"]?.jsonPrimitive?.contentOrNull
                    else -> el.jsonPrimitive.contentOrNull
                }
            }?.filter { it.isNotBlank() }.orEmpty()
            val epubHref = (pub["links"] as? JsonArray)?.firstOrNull { el ->
                val obj = el as? JsonObject ?: return@firstOrNull false
                obj["type"]?.jsonPrimitive?.contentOrNull?.contains("epub", ignoreCase = true) == true
            }?.jsonObject?.get("href")?.jsonPrimitive?.contentOrNull
            val coverHref = (pub["images"] as? JsonArray)?.firstOrNull()?.let { (it as? JsonObject)?.get("href")?.jsonPrimitive?.contentOrNull }

            val resolvedEpub = resolveUrl(baseUri, epubHref ?: return@mapNotNull null)
            val resolvedCover = coverHref?.let { resolveUrl(baseUri, it) }
            val key = sha1Short(resolvedEpub)
            NovelEntity(
                id = "${meta.id}_$key",
                sourceId = meta.id,
                externalId = key,
                title = title,
                author = author,
                synopsis = synopsis,
                coverUrl = resolvedCover,
                tagsCsv = tags.distinct().take(8).joinToString(","),
                status = "Completed",
                sourceUrl = resolvedEpub,
                epubUrl = resolvedEpub
            )
        }
    }

    private fun parseOpds1Xml(xml: String, feedUrl: String, feedName: String): List<NovelEntity> {
        val doc = Jsoup.parse(xml, feedUrl, Parser.xmlParser())
        val baseUri = runCatching { URI(feedUrl) }.getOrNull()
        return doc.select("entry").mapNotNull { entry ->
            val title = entry.selectFirst("title")?.text()?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val author = entry.select("author > name").map { it.text().trim() }.filter { it.isNotEmpty() }
                .joinToString(", ").ifBlank { feedName }
            val synopsis = entry.selectFirst("summary, content")?.text()?.let { Jsoup.parse(it).text().trim() }.orEmpty()
            val epubHref = entry.select("link").firstOrNull {
                it.attr("type").contains("epub", ignoreCase = true) && it.attr("rel").contains("acquisition", ignoreCase = true)
            }?.attr("href") ?: entry.select("link").firstOrNull { it.attr("type").contains("epub", ignoreCase = true) }?.attr("href")
            val coverHref = entry.select("link").firstOrNull {
                it.attr("rel").contains("image", ignoreCase = true) && !it.attr("href").startsWith("data:")
            }?.attr("href")
            val subHref = entry.selectFirst("link[rel=subsection], link[rel=alternate]")?.attr("href")

            val resolvedEpub = resolveUrl(baseUri, epubHref ?: return@mapNotNull null)
            val resolvedCover = coverHref?.let { resolveUrl(baseUri, it) }
            val resolvedSub = subHref?.let { resolveUrl(baseUri, it) } ?: feedUrl
            val key = sha1Short(resolvedEpub)
            NovelEntity(
                id = "${meta.id}_$key",
                sourceId = meta.id,
                externalId = key,
                title = title,
                author = author,
                synopsis = synopsis,
                coverUrl = resolvedCover,
                tagsCsv = entry.select("category").map { it.attr("label").ifBlank { it.attr("term") }.trim() }.filter { it.isNotEmpty() && "://" !in it }.distinct().take(8).joinToString(","),
                status = "Completed",
                sourceUrl = resolvedSub,
                epubUrl = resolvedEpub
            )
        }
    }

    private fun resolveUrl(base: URI?, href: String): String {
        if (href.startsWith("http://") || href.startsWith("https://")) return href
        return runCatching { base?.resolve(href)?.toString() ?: href }.getOrDefault(href)
    }

    private fun sha1Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray())
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val MAX_SECTIONS = 5
    }
}
