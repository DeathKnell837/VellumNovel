package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.CustomFeedEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.net.URI
import java.security.MessageDigest

class OpdsSource(
    private val httpClient: ResilientHttpClient,
    private val getFeeds: suspend () -> List<CustomFeedEntity>
) : NovelSource {

    override val meta = SourceMeta(
        id = "opds",
        displayName = "OPDS Catalogs",
        shortName = "OPDS",
        badge = "BYO Feed",
        description = "Connect any OPDS 1.2/2.0 catalog (Calibre, Kavita, Komga, Gutenberg, or private servers).",
        healthCheckUrl = "https://www.gutenberg.org/ebooks/search.opds/"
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
        return httpClient.getString(chapter.sourceUrl.ifBlank { novel.sourceUrl }, meta.id, meta.displayName, maxRetries = 1)
    }

    override suspend fun downloadFullEpub(novel: NovelEntity): ByteArray? {
        val url = novel.epubUrl ?: return null
        val bytes = runCatching {
            httpClient.getBytes(url, meta.id, meta.displayName, maxRetries = 1).first
        }.getOrNull()
        return if (bytes != null && bytes.size > 200 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) bytes else null
    }

    fun parseOpdsEntries(xml: String, feedUrl: String, feedName: String): List<NovelEntity> {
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
