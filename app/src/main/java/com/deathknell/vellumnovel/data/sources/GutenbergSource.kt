package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.net.URLEncoder

class GutenbergSource(
    private val httpClient: ResilientHttpClient
) : NovelSource {

    override val meta = SourceMeta(
        id = "gutenberg",
        displayName = "Project Gutenberg",
        shortName = "Gutenberg",
        badge = "PD · 75k+",
        description = "75,000+ public-domain classics via OPDS with 4-tier EPUB/HTML/TXT failover.",
        healthCheckUrl = "https://www.gutenberg.org/ebooks/search.opds/?sort_order=downloads"
    )

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun browse(page: Int): List<NovelEntity> {
        val startIndex = ((page - 1).coerceAtLeast(0) * 25) + 1
        val url = "https://www.gutenberg.org/ebooks/search.opds/?sort_order=downloads&start_index=$startIndex"
        return runCatching {
            val xml = httpClient.getString(url, meta.id, meta.displayName)
            parseOpdsFeed(xml)
        }.getOrElse {
            browseGutendexFallback(null, page)
        }
    }

    override suspend fun search(query: String, page: Int): List<NovelEntity> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return browse(page)
        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val startIndex = ((page - 1).coerceAtLeast(0) * 25) + 1
        val url = "https://www.gutenberg.org/ebooks/search.opds/?query=$encoded&start_index=$startIndex"
        return runCatching {
            val xml = httpClient.getString(url, meta.id, meta.displayName)
            parseOpdsFeed(xml)
        }.getOrElse {
            browseGutendexFallback(trimmed, page)
        }
    }

    override suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails {
        val gid = novel.externalId.filter { it.isDigit() }
        val opdsUrl = "https://www.gutenberg.org/ebooks/$gid.opds"
        val epubUrl = "https://www.gutenberg.org/cache/epub/$gid/pg$gid-images-3.epub"
        val coverUrl = "https://www.gutenberg.org/cache/epub/$gid/pg$gid.cover.medium.jpg"

        var synopsis = novel.synopsis
        var author = novel.author
        var title = novel.title
        runCatching {
            val xml = httpClient.getString(opdsUrl, meta.id, meta.displayName, maxRetries = 1)
            val doc = Jsoup.parse(xml, "", Parser.xmlParser())
            doc.selectFirst("feed > title")?.text()?.trim()?.let { full ->
                if (full.contains(" by ")) {
                    title = full.substringBeforeLast(" by ").trim()
                    author = full.substringAfterLast(" by ").trim()
                }
            }
            val summary = doc.selectFirst("entry > content, entry > summary")?.text()?.trim()
            if (!summary.isNullOrBlank()) synopsis = summary
        }

        val updated = novel.copy(
            title = title,
            author = author.ifBlank { "Public Domain Author" },
            synopsis = synopsis.ifBlank { "Public domain ebook from Project Gutenberg. Tap Download EPUB to unpack chapters for offline reading with Auto-Fix." },
            coverUrl = novel.coverUrl ?: coverUrl,
            epubUrl = epubUrl,
            sourceUrl = "https://www.gutenberg.org/ebooks/$gid"
        )
        return RemoteNovelDetails(
            novel = updated,
            chapters = listOf(
                RemoteChapterRef(
                    index = 0,
                    title = "Full Book (Auto-Split on Download)",
                    sourceUrl = epubUrl
                )
            )
        )
    }

    override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String {
        val gid = novel.externalId.filter { it.isDigit() }
        val htmlUrl = "https://www.gutenberg.org/cache/epub/$gid/pg$gid-images.html"
        val txtUrl = "https://www.gutenberg.org/cache/epub/$gid/pg$gid.txt"
        return runCatching { httpClient.getString(htmlUrl, meta.id, meta.displayName, maxRetries = 1) }
            .getOrElse { httpClient.getString(txtUrl, meta.id, meta.displayName, maxRetries = 1) }
    }

    /** 4-tier failover: epub3 images -> legacy epub -> returns null so repo falls back to HTML/TXT */
    override suspend fun downloadFullEpub(novel: NovelEntity): ByteArray? {
        val gid = novel.externalId.filter { it.isDigit() }
        if (gid.isEmpty()) return null
        val candidates = listOf(
            "https://www.gutenberg.org/cache/epub/$gid/pg$gid-images-3.epub",
            "https://www.gutenberg.org/cache/epub/$gid/pg$gid.epub",
            "https://www.gutenberg.org/ebooks/$gid.epub3.images"
        )
        for (url in candidates) {
            val bytes = runCatching {
                httpClient.getBytes(url, meta.id, meta.displayName, maxRetries = 1).first
            }.getOrNull()
            // Verify ZIP magic bytes ("PK")
            if (bytes != null && bytes.size > 200 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
                return bytes
            }
        }
        return null
    }

    fun parseOpdsFeed(xml: String): List<NovelEntity> {
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        val entries = doc.select("entry")
        return entries.mapNotNull { entry ->
            val rawId = entry.selectFirst("id")?.text()?.trim().orEmpty()
            val href = entry.selectFirst("link[rel=subsection], link[rel=alternate]")?.attr("href").orEmpty()
            val numericId = Regex("/ebooks/(\\d+)").find("$rawId $href")?.groupValues?.getOrNull(1)
                ?: return@mapNotNull null
            val title = entry.selectFirst("title")?.text()?.trim()?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            val author = entry.select("author > name").map { it.text().trim() }.filter { it.isNotEmpty() }
                .joinToString(", ")
                .ifBlank { entry.selectFirst("content")?.text()?.trim().orEmpty().take(60).ifBlank { "Classic Author" } }
            val contentText = entry.selectFirst("content, summary")?.text()?.trim().orEmpty()
            val synopsis = if (contentText.contains("downloads", ignoreCase = true) && contentText.length < 40) {
                "Project Gutenberg #$numericId · $contentText"
            } else {
                contentText
            }
            NovelEntity(
                id = "${meta.id}_$numericId",
                sourceId = meta.id,
                externalId = numericId,
                title = title,
                author = author,
                synopsis = synopsis,
                coverUrl = "https://www.gutenberg.org/cache/epub/$numericId/pg$numericId.cover.medium.jpg",
                tagsCsv = "Public Domain,Classic",
                status = "Completed",
                sourceUrl = "https://www.gutenberg.org/ebooks/$numericId",
                epubUrl = "https://www.gutenberg.org/cache/epub/$numericId/pg$numericId-images-3.epub",
                language = "en"
            )
        }
    }

    private suspend fun browseGutendexFallback(query: String?, page: Int): List<NovelEntity> {
        val url = buildString {
            append("https://gutendex.com/books/?page=").append(page)
            if (!query.isNullOrBlank()) {
                append("&search=").append(URLEncoder.encode(query, "UTF-8"))
            }
        }
        val body = httpClient.getString(url, meta.id, "${meta.displayName} (Gutendex)", maxRetries = 1)
        val root = json.parseToJsonElement(body).jsonObject
        val results = root["results"]?.jsonArray ?: return emptyList()
        return results.mapNotNull { item ->
            val obj = item.jsonObject
            val id = obj["id"]?.jsonPrimitive?.intOrNull?.toString() ?: return@mapNotNull null
            val title = obj["title"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val authors = obj["authors"]?.jsonArray?.mapNotNull {
                it.jsonObject["name"]?.jsonPrimitive?.content
            }?.joinToString(", ").orEmpty().ifBlank { "Classic Author" }
            val subjects = obj["subjects"]?.jsonArray?.take(3)?.mapNotNull { it.jsonPrimitive.content }
                ?.joinToString(",").orEmpty()
            NovelEntity(
                id = "${meta.id}_$id",
                sourceId = meta.id,
                externalId = id,
                title = title,
                author = authors,
                synopsis = "Project Gutenberg #$id",
                coverUrl = "https://www.gutenberg.org/cache/epub/$id/pg$id.cover.medium.jpg",
                tagsCsv = subjects.ifBlank { "Public Domain" },
                status = "Completed",
                sourceUrl = "https://www.gutenberg.org/ebooks/$id",
                epubUrl = "https://www.gutenberg.org/cache/epub/$id/pg$id-images-3.epub"
            )
        }
    }
}
