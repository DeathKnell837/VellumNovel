package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.CustomFeedEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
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
        displayName = "OPDS Catalogs",
        shortName = "OPDS",
        badge = "OPDS",
        description = "Connect any OPDS 1.2 or 2.0 catalog (Calibre, Kavita, Komga, or private servers) with Basic Auth.",
        healthCheckUrl = "https://opds.io/",
        accentColorHex = 0xFF0E7490L,
        iconLabel = "OPDS",
        webUrl = "https://opds.io/"
    )

    override suspend fun browse(page: Int): List<NovelEntity> {
        val feeds = getFeeds().filter { it.enabled && it.feedType.equals("OPDS", ignoreCase = true) }
        val results = mutableListOf<NovelEntity>()
        for (feed in feeds) {
            runCatching {
                val raw = httpClient.getString(
                    feed.url,
                    meta.id,
                    feed.name,
                    basicAuthUser = feed.username.takeIf { it.isNotBlank() },
                    basicAuthPass = feed.password
                )
                results.addAll(parseOpdsEntries(raw, feed.url, feed.name))
            }
        }
        return results
    }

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
                    title = if (!epub.isNullOrBlank()) "Download OPDS EPUB" else "Open Entry",
                    sourceUrl = epub ?: novel.sourceUrl
                )
            )
        )
    }

    override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String {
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
        val bytes = runCatching {
            httpClient.getBytes(
                url,
                meta.id,
                meta.displayName,
                basicAuthUser = auth?.first,
                basicAuthPass = auth?.second,
                maxRetries = 1
            ).first
        }.getOrNull()
        return if (bytes != null && bytes.size > 200 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) bytes else null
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

            val resolvedEpub = epubHref?.let { resolveUrl(baseUri, it) }
            val resolvedCover = coverHref?.let { resolveUrl(baseUri, it) }
            val key = sha1Short(resolvedEpub ?: "$feedUrl::$title")
            NovelEntity(
                id = "${meta.id}_$key",
                sourceId = meta.id,
                externalId = key,
                title = title,
                author = author,
                synopsis = synopsis.ifBlank { "From OPDS 2.0 catalog: $feedName" },
                coverUrl = resolvedCover,
                tagsCsv = (listOf("OPDS") + tags).distinct().take(8).joinToString(","),
                status = "Catalog",
                sourceUrl = resolvedEpub ?: feedUrl,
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

            val resolvedEpub = epubHref?.let { resolveUrl(baseUri, it) }
            val resolvedCover = coverHref?.let { resolveUrl(baseUri, it) }
            val resolvedSub = subHref?.let { resolveUrl(baseUri, it) } ?: feedUrl
            val key = sha1Short(resolvedEpub ?: "$feedUrl::$title")
            NovelEntity(
                id = "${meta.id}_$key",
                sourceId = meta.id,
                externalId = key,
                title = title,
                author = author,
                synopsis = synopsis.ifBlank { "From OPDS catalog: $feedName" },
                coverUrl = resolvedCover,
                tagsCsv = "OPDS,$feedName",
                status = "Catalog",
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
}
