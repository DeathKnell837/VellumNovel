package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.net.URLEncoder

class StandardEbooksSource(
    private val httpClient: ResilientHttpClient
) : NovelSource {

    override val meta = SourceMeta(
        id = "standard_ebooks",
        displayName = "Standard Ebooks",
        shortName = "Standard",
        badge = "Curated",
        description = "Hand-typeset public-domain editions with gorgeous covers and typography.",
        healthCheckUrl = "https://standardebooks.org/feeds/atom/new-releases"
    )

    override suspend fun browse(page: Int): List<NovelEntity> {
        return if (page <= 1) {
            runCatching {
                val xml = httpClient.getString(
                    "https://standardebooks.org/feeds/atom/new-releases",
                    meta.id,
                    meta.displayName
                )
                parseAtomReleases(xml)
            }.getOrElse {
                browseCatalogHtml(null, 1)
            }
        } else {
            browseCatalogHtml(null, page)
        }
    }

    override suspend fun search(query: String, page: Int): List<NovelEntity> {
        return browseCatalogHtml(query.trim().takeIf { it.isNotEmpty() }, page)
    }

    private suspend fun browseCatalogHtml(query: String?, page: Int): List<NovelEntity> {
        val url = buildString {
            append("https://standardebooks.org/ebooks?page=").append(page)
            if (!query.isNullOrBlank()) {
                append("&query=").append(URLEncoder.encode(query, "UTF-8"))
            }
        }
        val html = httpClient.getString(url, meta.id, meta.displayName)
        return parseCatalogHtml(html)
    }

    override suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails {
        val pageUrl = novel.sourceUrl.ifBlank { "https://standardebooks.org${novel.externalId}" }
        var epubUrl = novel.epubUrl
        var synopsis = novel.synopsis
        var coverUrl = novel.coverUrl
        var tags = novel.tagsCsv

        runCatching {
            val html = httpClient.getString(pageUrl, meta.id, meta.displayName, maxRetries = 1)
            val doc = Jsoup.parse(html, "https://standardebooks.org")
            if (epubUrl.isNullOrBlank()) {
                val epubAnchor = doc.selectFirst("a[href$=.epub], a.epub")
                epubUrl = epubAnchor?.absUrl("href")?.takeIf { it.isNotBlank() }
                    ?: epubAnchor?.attr("href")?.let { if (it.startsWith("http")) it else "https://standardebooks.org$it" }
            }
            val desc = doc.selectFirst("section#description, [property=schema:description]")?.text()?.trim()
            if (!desc.isNullOrBlank()) synopsis = desc
            val img = doc.selectFirst("img[property=schema:image], picture img")
            val src = img?.absUrl("src")?.takeIf { it.isNotBlank() }
            if (!src.isNullOrBlank()) coverUrl = src
            val tagList = doc.select("ul.tags a").map { it.text().trim() }.filter { it.isNotEmpty() }.take(4)
            if (tagList.isNotEmpty()) tags = tagList.joinToString(",")
        }

        val updated = novel.copy(
            synopsis = synopsis.ifBlank { "Professionally formatted public-domain edition from Standard Ebooks." },
            epubUrl = epubUrl,
            coverUrl = coverUrl,
            tagsCsv = tags.ifBlank { "Curated,Public Domain" },
            sourceUrl = pageUrl
        )
        return RemoteNovelDetails(
            novel = updated,
            chapters = listOf(
                RemoteChapterRef(
                    index = 0,
                    title = "Full Curated EPUB",
                    sourceUrl = epubUrl ?: pageUrl
                )
            )
        )
    }

    override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String {
        val singlePageUrl = "${novel.sourceUrl.trimEnd('/')}/text/single-page"
        return httpClient.getString(singlePageUrl, meta.id, meta.displayName, maxRetries = 1)
    }

    override suspend fun downloadFullEpub(novel: NovelEntity): ByteArray? {
        val directUrl = novel.epubUrl ?: loadDetails(novel).novel.epubUrl ?: return null
        val bytes = runCatching {
            httpClient.getBytes(directUrl, meta.id, meta.displayName, maxRetries = 1).first
        }.getOrNull()
        return if (bytes != null && bytes.size > 200 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            bytes
        } else {
            null
        }
    }

    fun parseAtomReleases(xml: String): List<NovelEntity> {
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        return doc.select("entry").mapNotNull { entry ->
            val idUrl = entry.selectFirst("id")?.text()?.trim().orEmpty()
            val slug = idUrl.removePrefix("https://standardebooks.org").ifBlank { return@mapNotNull null }
            val title = entry.selectFirst("title")?.text()?.trim()?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            val author = entry.select("author > name").map { it.text().trim() }.filter { it.isNotEmpty() }
                .joinToString(", ").ifBlank { "Classic Author" }
            val summary = entry.selectFirst("summary, content")?.text()?.let { Jsoup.parse(it).text().trim() }.orEmpty()
            val thumb = entry.selectFirst("media|thumbnail, media\\:thumbnail")?.attr("url")
            val epubLink = entry.select("link[rel=enclosure]")
                .firstOrNull { it.attr("type").contains("epub+zip") && !it.attr("href").contains("_advanced") }
                ?.attr("href")
            val categories = entry.select("category").mapNotNull { it.attr("term").takeIf(String::isNotBlank) }
                .take(4).joinToString(",")
            val safeId = slug.replace(Regex("[^a-zA-Z0-9_]"), "_").trim('_')
            NovelEntity(
                id = "${meta.id}_$safeId",
                sourceId = meta.id,
                externalId = slug,
                title = title,
                author = author,
                synopsis = summary,
                coverUrl = thumb,
                tagsCsv = categories.ifBlank { "Curated,Public Domain" },
                status = "Completed",
                sourceUrl = "https://standardebooks.org$slug",
                epubUrl = epubLink
            )
        }
    }

    fun parseCatalogHtml(html: String): List<NovelEntity> {
        val doc = Jsoup.parse(html, "https://standardebooks.org")
        return doc.select("ol.ebooks-list > li").mapNotNull { li ->
            val about = li.attr("about").trim().ifBlank {
                li.selectFirst("a[property=schema:url]")?.attr("href").orEmpty()
            }
            if (about.isBlank()) return@mapNotNull null
            val title = li.selectFirst("span[property=schema:name]")?.text()?.trim()?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            val author = li.select("p.author span[property=schema:name]")
                .map { it.text().trim() }.filter { it.isNotEmpty() }
                .joinToString(", ").ifBlank { "Classic Author" }
            val imgAttr = li.selectFirst("img")?.attr("src").orEmpty()
            val coverUrl = when {
                imgAttr.startsWith("http") -> imgAttr
                imgAttr.startsWith("/") -> "https://standardebooks.org$imgAttr"
                else -> null
            }
            val safeId = about.replace(Regex("[^a-zA-Z0-9_]"), "_").trim('_')
            val fullUrl = if (about.startsWith("http")) about else "https://standardebooks.org$about"
            NovelEntity(
                id = "${meta.id}_$safeId",
                sourceId = meta.id,
                externalId = about,
                title = title,
                author = author,
                synopsis = "Standard Ebooks curated edition.",
                coverUrl = coverUrl,
                tagsCsv = "Curated,Public Domain",
                status = "Completed",
                sourceUrl = fullUrl
            )
        }
    }
}
