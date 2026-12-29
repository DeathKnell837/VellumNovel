package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URLEncoder

/**
 * WebNovel (Free Chapters Only) — strictly filters OUT locked/paid chapters (<li> containing <svg> lock icons).
 * Never bypasses paywalls; if Cloudflare challenges the request, ResilientHttpClient raises BrowserCheckRequiredException.
 */
class WebNovelSource(
    private val httpClient: ResilientHttpClient
) : NovelSource {

    override val meta = SourceMeta(
        id = "webnovel",
        displayName = "WebNovel (Free)",
        shortName = "WebNovel",
        badge = "WN",
        description = "Free-only chapters from WebNovel (locked/paid chapters strictly skipped). Supports System, Cultivation, Isekai & Xuanhuan.",
        supportsAudio = false,
        supportsSearch = true,
        healthCheckUrl = "$MAIN_URL/stories/novel",
        accentColorHex = 0xFF6B8CFFL,
        iconLabel = "WN",
        subtitleTag = "Web Novels",
        orderBys = listOf(
            SourceFilterOption("Popular", "1"),
            SourceFilterOption("Recommended", "2"),
            SourceFilterOption("Most Collections", "3"),
            SourceFilterOption("Rating", "4"),
            SourceFilterOption("Time Updated", "5")
        ),
        genreTags = listOf(
            SourceFilterOption("All", "0"),
            SourceFilterOption("Fantasy", "41000884"),
            SourceFilterOption("Action", "41000121"),
            SourceFilterOption("System", "41000016"),
            SourceFilterOption("Cultivation", "41000224"),
            SourceFilterOption("Isekai", "41000057"),
            SourceFilterOption("Reincarnation", "41000075"),
            SourceFilterOption("Transmigration", "41000132"),
            SourceFilterOption("Level Up", "41000578"),
            SourceFilterOption("Xianxia", "41000298"),
            SourceFilterOption("Xuanhuan", "41001307"),
            SourceFilterOption("Martial Arts", "51065843"),
            SourceFilterOption("Sci-Fi", "41000861"),
            SourceFilterOption("Romance", "41000010"),
            SourceFilterOption("Adventure", "41000120"),
            SourceFilterOption("Urban", "41002630")
        ),
        supportsReviews = false,
        webUrl = MAIN_URL
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    override suspend fun browse(page: Int): List<NovelEntity> = browseFiltered(page, "1", "0")

    override suspend fun browseFiltered(page: Int, orderBy: String?, tag: String?): List<NovelEntity> {
        val safePage = page.coerceAtLeast(1)
        val order = orderBy?.takeIf { it.isNotBlank() } ?: "1"
        val categoryId = tag?.takeIf { it.isNotBlank() } ?: "0"
        val ajaxUrl = "$MAIN_URL/go/pcm/category/categoryAjax?pageIndex=$safePage&categoryId=$categoryId&categoryType=1&bookStatus=0&orderBy=$order"

        val items = runCatching {
            val raw = httpClient.getString(
                url = ajaxUrl,
                sourceId = meta.id,
                sourceDisplayName = meta.displayName,
                headers = mapOf("X-Requested-With" to "XMLHttpRequest", "Referer" to "$MAIN_URL/stories/novel")
            )
            parseCategoryAjaxJson(raw)
        }.getOrElse { emptyList() }

        if (items.isNotEmpty()) return items

        val htmlUrl = "$MAIN_URL/stories/novel?pageIndex=$safePage&bookStatus=0&orderBy=$order"
        val html = httpClient.getString(
            url = htmlUrl,
            sourceId = meta.id,
            sourceDisplayName = meta.displayName,
            headers = mapOf("Referer" to MAIN_URL)
        )
        return parseBrowseHtml(html)
    }

    override suspend fun search(query: String, page: Int): List<NovelEntity> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return browse(page)

        val directId = BOOK_URL_ID_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
        if (directId != null && trimmed.contains("webnovel.com", ignoreCase = true)) {
            val url = "$MAIN_URL/book/$directId"
            val stub = NovelEntity(
                id = "wn_$directId",
                sourceId = meta.id,
                externalId = directId,
                title = "WebNovel #$directId",
                sourceUrl = url,
                status = "Ongoing"
            )
            return listOf(loadDetails(stub).novel)
        }

        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val url = "$MAIN_URL/search?keywords=$encoded&pageIndex=${page.coerceAtLeast(1)}"
        val html = httpClient.getString(
            url = url,
            sourceId = meta.id,
            sourceDisplayName = meta.displayName,
            headers = mapOf("Referer" to MAIN_URL)
        )
        return parseSearchHtml(html)
    }

    override suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails {
        val bookId = novel.externalId.ifBlank { BOOK_URL_ID_REGEX.find(novel.sourceUrl)?.groupValues?.getOrNull(1).orEmpty() }
        val baseUrl = if (bookId.isNotBlank()) "$MAIN_URL/book/$bookId" else novel.sourceUrl.replace(Regex("/catalog$"), "")
        val catalogUrl = "${baseUrl.trimEnd('/')}/catalog"

        val bookHtml = httpClient.getString(
            url = baseUrl,
            sourceId = meta.id,
            sourceDisplayName = meta.displayName,
            headers = mapOf("Referer" to MAIN_URL)
        )
        val catalogHtml = httpClient.getString(
            url = catalogUrl,
            sourceId = meta.id,
            sourceDisplayName = meta.displayName,
            headers = mapOf("Referer" to baseUrl)
        )

        val gData = parseGDataBookJson(bookHtml)
        val doc = Jsoup.parse(bookHtml, baseUrl)

        val title = gData?.get("bookName")?.jsonPrimitive?.contentOrNull?.trim()
            ?: metaContent(doc, "og:title")?.replace(Regex("\\s*-\\s*WebNovel.*$", RegexOption.IGNORE_CASE), "")
            ?: doc.selectFirst("h1")?.text()?.trim()
            ?: novel.title

        val author = gData?.get("authorName")?.jsonPrimitive?.contentOrNull?.trim()
            ?: metaContent(doc, "og:novel:author")
            ?: doc.selectFirst(".det-info .c_s:matchesOwn(Author:)")?.nextElementSibling()?.text()?.trim()
            ?: novel.author

        val synopsis = gData?.get("description")?.jsonPrimitive?.contentOrNull?.replace("\r\n", "\n")?.trim()
            ?: doc.selectFirst(".j_synopsis > p, .g_txt_over p")?.text()?.trim()
            ?: metaContent(doc, "description")?.substringAfter("synopsis is: ")
            ?: novel.synopsis

        val coverTime = gData?.get("coverUpdateTime")?.jsonPrimitive?.contentOrNull
        val cover = when {
            bookId.isNotBlank() && !coverTime.isNullOrBlank() ->
                "https://book-pic.webnovel.com/bookcover/$bookId?imageMogr2/thumbnail/600x&imageId=$coverTime"
            else -> fixUrl(metaContent(doc, "og:image")) ?: novel.coverUrl
        }

        val jsonTags = gData?.get("tagInfos")?.let { it as? JsonArray }?.mapNotNull { el ->
            (el as? JsonObject)?.get("tagName")?.jsonPrimitive?.contentOrNull?.trim()
        }.orEmpty()
        val htmlTags = doc.select(".m-tags a, .book-info a[href*='/tags/']").map { it.text().trim() }.filter { it.isNotEmpty() }
        val categoryName = gData?.get("categoryName")?.jsonPrimitive?.contentOrNull?.trim()
        val tags = (listOfNotNull(categoryName) + jsonTags + htmlTags).distinct().take(18)

        val actionStatus = gData?.get("actionStatus")?.jsonPrimitive?.intOrNull
        val statusMeta = metaContent(doc, "og:novel:status")
        val status = when {
            actionStatus == 50 || statusMeta?.contains("Complete", ignoreCase = true) == true -> "Completed"
            actionStatus == 30 || statusMeta?.contains("Ongoing", ignoreCase = true) == true -> "Ongoing"
            else -> novel.status.ifBlank { "Ongoing" }
        }

        val rating = (gData?.get("totalScore")?.jsonPrimitive?.floatOrNull ?: novel.rating).coerceIn(0f, 5f)
        val voters = gData?.get("voters")?.jsonPrimitive?.intOrNull ?: 0
        val views = gData?.get("pvNum")?.jsonPrimitive?.longOrNull ?: 0L
        val totalFromMeta = gData?.get("totalChapterNum")?.jsonPrimitive?.intOrNull
            ?: gData?.get("chapterNum")?.jsonPrimitive?.intOrNull ?: 0

        val freeChapters = parseCatalogFreeChaptersHtml(catalogHtml)

        val updated = novel.copy(
            id = if (bookId.isNotBlank()) "wn_$bookId" else novel.id,
            externalId = bookId.ifBlank { novel.externalId },
            title = title,
            author = author.ifBlank { "WebNovel Author" },
            synopsis = synopsis,
            coverUrl = cover,
            tagsCsv = tags.joinToString(","),
            status = status,
            totalChapters = maxOf(freeChapters.size, totalFromMeta),
            sourceUrl = baseUrl,
            rating = rating
        )

        val richStats = NovelRichStats(
            views = views,
            ratingCount = voters
        )

        return RemoteNovelDetails(novel = updated, chapters = freeChapters, richStats = richStats)
    }

    override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String {
        val url = fixUrl(chapter.sourceUrl) ?: return ""
        val html = httpClient.getString(
            url = url,
            sourceId = meta.id,
            sourceDisplayName = meta.displayName,
            headers = mapOf("Referer" to novel.sourceUrl.ifBlank { MAIN_URL })
        )
        return parseChapterHtml(html)
    }

    internal fun parseCategoryAjaxJson(rawJson: String): List<NovelEntity> {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return emptyList()
        val items = root["data"]?.let { it as? JsonObject }?.get("items")?.let { it as? JsonArray } ?: return emptyList()
        return items.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val bookId = obj["bookId"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = obj["bookName"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val author = obj["authorName"]?.jsonPrimitive?.contentOrNull?.trim().takeUnless { it.isNullOrBlank() } ?: "WebNovel Author"
            val synopsis = obj["description"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val category = obj["categoryName"]?.jsonPrimitive?.contentOrNull?.trim()
            val score = (obj["totalScore"]?.jsonPrimitive?.floatOrNull ?: 0f).coerceIn(0f, 5f)
            val coverUpdate = obj["coverUpdateTime"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val totalCh = obj["chapterNum"]?.jsonPrimitive?.intOrNull ?: obj["totalChapterNum"]?.jsonPrimitive?.intOrNull ?: 0
            NovelEntity(
                id = "wn_$bookId",
                sourceId = meta.id,
                externalId = bookId,
                title = title,
                author = author,
                synopsis = synopsis,
                coverUrl = "https://book-pic.webnovel.com/bookcover/$bookId?imageMogr2/thumbnail/300x&imageId=$coverUpdate",
                tagsCsv = listOfNotNull(category).joinToString(","),
                status = "Ongoing",
                totalChapters = totalCh,
                sourceUrl = "$MAIN_URL/book/$bookId",
                rating = score
            )
        }
    }

    internal fun parseBrowseHtml(html: String): List<NovelEntity> {
        val doc = Jsoup.parse(html, MAIN_URL)
        return doc.select(".j_category_wrapper li").mapNotNull { li ->
            val a = li.selectFirst(".g_thumb") ?: return@mapNotNull null
            val href = a.attr("href").trim().takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val bookId = BOOK_URL_ID_REGEX.find(href)?.groupValues?.getOrNull(1) ?: return@mapNotNull null
            val title = a.attr("title").ifBlank { li.selectFirst("h3, .g_h3")?.text().orEmpty() }.trim()
                .takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val img = a.selectFirst("img")
            val cover = fixUrl(img?.attr("data-original")?.ifBlank { img.attr("src") })
            val synopsis = li.selectFirst("p._txt, p.c_666")?.text()?.trim().orEmpty()
            NovelEntity(
                id = "wn_$bookId",
                sourceId = meta.id,
                externalId = bookId,
                title = title,
                author = "WebNovel Author",
                synopsis = synopsis,
                coverUrl = cover,
                status = "Ongoing",
                sourceUrl = "$MAIN_URL/book/$bookId"
            )
        }
    }

    internal fun parseSearchHtml(html: String): List<NovelEntity> {
        val doc = Jsoup.parse(html, MAIN_URL)
        return doc.select(".j_list_container li, .g_book_item").mapNotNull { li ->
            val a = li.selectFirst("h3 a, a.c_000, a.g_thumb") ?: return@mapNotNull null
            val href = a.attr("href").trim().takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val bookId = BOOK_URL_ID_REGEX.find(href)?.groupValues?.getOrNull(1) ?: return@mapNotNull null
            val title = a.attr("title").ifBlank { a.text() }.trim().takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val img = li.selectFirst("img")
            val cover = fixUrl(
                img?.attr("data-original")?.ifBlank { img.attr("data-src") }?.ifBlank { img.attr("src") }
            )
            val author = li.selectFirst(".g_book_author a, a[href*='/profile/']")?.text()?.trim()
                .takeUnless { it.isNullOrBlank() } ?: "WebNovel Author"
            val synopsis = li.selectFirst(".g_txt_over, p")?.text()?.trim().orEmpty()
            val tags = li.select("a[href*='/tags/'], .g_tags a, .g_tag").map { it.text().trim() }.filter { it.isNotBlank() }.distinct().take(6)
            NovelEntity(
                id = "wn_$bookId",
                sourceId = meta.id,
                externalId = bookId,
                title = title,
                author = author,
                synopsis = synopsis,
                coverUrl = cover,
                tagsCsv = tags.joinToString(","),
                status = "Ongoing",
                sourceUrl = "$MAIN_URL/book/$bookId"
            )
        }
    }

    /**
     * Strictly parses ONLY free chapters (skips any <li> with an <svg> lock icon or locked class).
     */
    internal fun parseCatalogFreeChaptersHtml(html: String): List<RemoteChapterRef> {
        val doc = Jsoup.parse(html, MAIN_URL)
        val out = mutableListOf<RemoteChapterRef>()
        val items = doc.select(".volume-item li, .content-list li")
        for (li in items) {
            // Strictly skip paid/locked chapters
            if (li.selectFirst("svg") != null) continue
            if (li.hasClass("j_locked") || li.attr("data-is-locked").equals("true", ignoreCase = true)) continue
            val a = li.selectFirst("a[href]") ?: continue
            val href = fixUrl(a.attr("href")) ?: continue
            if (href.contains("javascript:", ignoreCase = true)) continue
            val title = a.attr("title").ifBlank { a.text() }.replace(Regex("\\s+"), " ").trim()
                .ifBlank { "Chapter ${out.size + 1}" }
            out.add(RemoteChapterRef(index = out.size, title = title, sourceUrl = href))
        }
        return out
    }

    internal fun parseChapterHtml(html: String): String {
        val doc = Jsoup.parse(html, MAIN_URL)
        val words = doc.selectFirst(".cha-words") ?: return WebArticleExtractor.extract(html, MAIN_URL)
        words.select("script, style, .para-comment, nav, header, footer, .cha-tip").remove()
        val titleHtml = doc.selectFirst(".cha-tit h3, .cha-tit h1")?.text()?.trim()?.let { "<h2>$it</h2>\n" }.orEmpty()
        return titleHtml + words.html()
    }

    private fun parseGDataBookJson(html: String): JsonObject? {
        val marker = html.indexOf("g_data.book=")
        if (marker < 0) return null
        val start = html.indexOf('{', marker)
        val end = html.indexOf(",g_data.", start)
        if (start < 0 || end <= start) return null
        return runCatching {
            val sanitized = html.substring(start, end)
                .replace(Regex("""\\(["\\/bfnrtu])|\\""")) { m -> m.groupValues[1].ifEmpty { "" }.let { if (it.isNotEmpty()) m.value else "" } }
            json.parseToJsonElement(sanitized).jsonObject["bookInfo"]?.jsonObject
        }.getOrNull()
    }

    private fun metaContent(doc: Document, name: String): String? =
        (doc.selectFirst("meta[property='$name']") ?: doc.selectFirst("meta[name='$name']"))
            ?.attr("content")?.trim()?.takeIf { it.isNotBlank() }

    private fun fixUrl(raw: String?): String? {
        val s = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return when {
            s.startsWith("http://") || s.startsWith("https://") -> s
            s.startsWith("//") -> "https:$s"
            s.startsWith("/") -> "$MAIN_URL$s"
            else -> "$MAIN_URL/$s"
        }
    }

    companion object {
        const val MAIN_URL = "https://www.webnovel.com"
        val BOOK_URL_ID_REGEX = Regex("/book/(?:[^/]+_)?(\\d+)")
    }
}
