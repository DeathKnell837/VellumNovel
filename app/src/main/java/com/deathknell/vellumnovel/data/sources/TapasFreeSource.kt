package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.jsoup.Jsoup
import java.net.URLEncoder

/**
 * Tapas Free Community Novels — uses Tapas's official public COMMUNITY_NOVEL JSON API (HTTP 200, no Cloudflare)
 * and strictly filters OUT any wait-until-free (WUF), charging, or paid series/episodes.
 */
class TapasFreeSource(
    private val httpClient: ResilientHttpClient
) : NovelSource {

    override val meta = SourceMeta(
        id = "tapas",
        displayName = "Tapas (Free)",
        shortName = "Tapas",
        badge = "TP",
        description = "100% free Tapas community web novels & light novels via official JSON API. Paid/WUF episodes are strictly filtered out.",
        supportsAudio = false,
        supportsSearch = true,
        healthCheckUrl = "$API_BASE/cosmos/api/v1/landing/genre?category_type=COMMUNITY_NOVEL&size=1&page=0",
        accentColorHex = 0xFFFFC107L,
        iconLabel = "TP",
        subtitleTag = "Web Novels",
        orderBys = listOf(
            SourceFilterOption("Popular", "popular"),
            SourceFilterOption("Action Fantasy", "Action Fantasy"),
            SourceFilterOption("Romance Fantasy", "Romance Fantasy"),
            SourceFilterOption("Fantasy", "Fantasy"),
            SourceFilterOption("Completed", "completed")
        ),
        genreTags = listOf(
            SourceFilterOption("All", ""),
            SourceFilterOption("Action Fantasy", "Action Fantasy"),
            SourceFilterOption("Fantasy", "Fantasy"),
            SourceFilterOption("Romance Fantasy", "Romance Fantasy"),
            SourceFilterOption("Action", "Action"),
            SourceFilterOption("Romance", "Romance"),
            SourceFilterOption("Mystery", "Mystery"),
            SourceFilterOption("Comedy", "Comedy"),
            SourceFilterOption("Drama", "Drama"),
            SourceFilterOption("Slice of Life", "Slice of life"),
            SourceFilterOption("BL", "BL"),
            SourceFilterOption("GL", "GL")
        ),
        supportsReviews = false,
        webUrl = "$MAIN_URL/novels"
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    override suspend fun browse(page: Int): List<NovelEntity> = browseFiltered(page, "popular", "")

    override suspend fun browseFiltered(page: Int, orderBy: String?, tag: String?): List<NovelEntity> {
        val zeroPage = (page - 1).coerceAtLeast(0)
        val genreParam = when {
            !tag.isNullOrBlank() -> tag
            orderBy in setOf("Action Fantasy", "Romance Fantasy", "Fantasy") -> orderBy
            else -> null
        }
        val url = buildString {
            append("$API_BASE/cosmos/api/v1/landing/genre?category_type=COMMUNITY_NOVEL&size=24&page=$zeroPage")
            if (!genreParam.isNullOrBlank()) {
                append("&genre_name=").append(URLEncoder.encode(genreParam, "UTF-8"))
            }
        }
        val raw = httpClient.getString(
            url = url,
            sourceId = meta.id,
            sourceDisplayName = meta.displayName,
            headers = mapOf("Accept" to "application/json", "Referer" to MAIN_URL)
        )
        val items = parseLandingJson(raw)
        return if (orderBy == "completed") items.filter { it.status == "Completed" }.ifEmpty { items } else items
    }

    override suspend fun search(query: String, page: Int): List<NovelEntity> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return browse(page)

        val directId = SERIES_ID_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
        if (directId != null && trimmed.contains("tapas.io", ignoreCase = true)) {
            val stub = NovelEntity(
                id = "tp_$directId",
                sourceId = meta.id,
                externalId = directId,
                title = "Tapas Series #$directId",
                sourceUrl = "$MAIN_URL/series/$directId/info",
                status = "Ongoing"
            )
            return listOf(loadDetails(stub).novel)
        }

        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val url = "$MAIN_URL/search?q=$encoded&t=NOVELS&page=${page.coerceAtLeast(1)}"
        val html = httpClient.getString(
            url = url,
            sourceId = meta.id,
            sourceDisplayName = meta.displayName,
            headers = mapOf("Referer" to MAIN_URL)
        )
        return parseSearchHtml(html)
    }

    override suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails {
        val seriesId = novel.externalId.ifBlank { SERIES_ID_REGEX.find(novel.sourceUrl)?.groupValues?.getOrNull(1).orEmpty() }
        val infoUrl = if (seriesId.isNotBlank()) "$MAIN_URL/series/$seriesId/info" else novel.sourceUrl
        val infoHtml = httpClient.getString(
            url = infoUrl,
            sourceId = meta.id,
            sourceDisplayName = meta.displayName,
            headers = mapOf("Referer" to MAIN_URL)
        )
        val doc = Jsoup.parse(infoHtml, MAIN_URL)
        val resolvedId = seriesId.ifBlank {
            doc.selectFirst("[data-series-id]")?.attr("data-series-id").orEmpty()
        }

        val title = doc.selectFirst("meta[property='og:title']")?.attr("content")
            ?.replace(Regex("^Read\\s+", RegexOption.IGNORE_CASE), "")
            ?.replace(Regex("\\s*\\|\\s*Tapas.*$", RegexOption.IGNORE_CASE), "")
            ?.trim()
            ?.takeIf { it.isNotBlank() } ?: novel.title

        val synopsis = doc.selectFirst(".js-series-description, .description__body")?.text()?.trim()
            ?.takeIf { it.isNotBlank() } ?: novel.synopsis

        val author = doc.selectFirst(".creator a.name, a.js-fb-tracking[data-ga-action='AuthorName'], .creator-info .name")
            ?.text()?.trim()?.takeIf { it.isNotBlank() } ?: novel.author

        val cover = doc.selectFirst("meta[property='og:image']")?.attr("content")?.trim()
            ?.takeIf { it.isNotBlank() } ?: novel.coverUrl

        val genres = doc.select(".genre-btn-group a.genre-btn").map { it.text().trim() }.filter { it.isNotBlank() && it != "Novel" }
        val hashTags = doc.select(".tags__item").map { it.text().trim().removePrefix("#") }.filter { it.isNotBlank() }
        val tags = (genres + hashTags + novel.tags).distinct().take(18)

        val statsText = doc.select(".stats__row").map { it.text().trim() }
        val views = parseCompactStat(statsText.firstOrNull { it.contains("view", ignoreCase = true) })
        val subs = parseCompactStat(statsText.firstOrNull { it.contains("sub", ignoreCase = true) })
        val likes = parseCompactStat(statsText.firstOrNull { it.contains("like", ignoreCase = true) })

        val episodes = mutableListOf<RemoteChapterRef>()
        if (resolvedId.isNotBlank()) {
            var epPage = 1
            while (epPage <= MAX_EPISODE_PAGES) {
                val epUrl = "$MAIN_URL/series/$resolvedId/episodes?page=$epPage&sort=OLDEST&init_load=0&large=true&last_access=0"
                val raw = httpClient.getString(
                    url = epUrl,
                    sourceId = meta.id,
                    sourceDisplayName = meta.displayName,
                    headers = mapOf("Accept" to "application/json", "Referer" to infoUrl)
                )
                val (pageItems, hasNext) = parseEpisodesJson(raw, startIndex = episodes.size)
                episodes.addAll(pageItems)
                if (!hasNext || pageItems.isEmpty()) break
                epPage++
                delay(150L)
            }
        }

        val updated = novel.copy(
            id = if (resolvedId.isNotBlank()) "tp_$resolvedId" else novel.id,
            externalId = resolvedId.ifBlank { novel.externalId },
            title = title,
            author = author.ifBlank { "Tapas Author" },
            synopsis = synopsis,
            coverUrl = cover,
            tagsCsv = tags.joinToString(","),
            totalChapters = episodes.size,
            sourceUrl = if (resolvedId.isNotBlank()) "$MAIN_URL/series/$resolvedId/info" else novel.sourceUrl
        )

        return RemoteNovelDetails(
            novel = updated,
            chapters = episodes,
            richStats = NovelRichStats(
                views = views,
                followers = subs,
                favorites = likes
            )
        )
    }

    override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String {
        val url = if (chapter.sourceUrl.startsWith("http")) chapter.sourceUrl else "$MAIN_URL${chapter.sourceUrl}"
        val html = httpClient.getString(
            url = url,
            sourceId = meta.id,
            sourceDisplayName = meta.displayName,
            headers = mapOf("Referer" to novel.sourceUrl.ifBlank { MAIN_URL })
        )
        return parseEpisodeBodyHtml(html)
    }

    /**
     * Parses Tapas landing/genre JSON and strictly filters out non-FREE items.
     */
    internal fun parseLandingJson(rawJson: String): List<NovelEntity> {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return emptyList()
        val items = root["data"]?.let { it as? JsonObject }?.get("items")?.let { it as? JsonArray } ?: return emptyList()
        return items.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val bmType = obj["bmType"]?.jsonPrimitive?.contentOrNull?.uppercase()
            val badges = obj["badgeList"]?.let { it as? JsonArray }?.mapNotNull { b ->
                (b as? JsonObject)?.get("type")?.jsonPrimitive?.contentOrNull?.uppercase()
            }.orEmpty()
            // Strictly keep free community novels only (skip WUF/PAID)
            if (bmType != null && bmType != "FREE") return@mapNotNull null
            if (badges.any { it == "WUF" || it == "WUF_PLUS" || it == "PAY" }) return@mapNotNull null

            val seriesId = obj["seriesId"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val authors = obj["authorList"]?.let { it as? JsonArray }?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim() }
                ?.filter { it.isNotBlank() }.orEmpty()
            val synopsis = obj["description"]?.jsonPrimitive?.contentOrNull?.replace("\r\n", "\n")?.trim().orEmpty()
            val genres = obj["genreList"]?.let { it as? JsonArray }?.mapNotNull { g ->
                (g as? JsonObject)?.get("value")?.jsonPrimitive?.contentOrNull?.trim()
            }.orEmpty()
            val issueStatus = obj["issueStatus"]?.jsonPrimitive?.contentOrNull?.uppercase()
            val status = if (issueStatus == "COMPLETED") "Completed" else "Ongoing"

            val asset = obj["assetProperty"]?.let { it as? JsonObject }
            val cover = asset?.get("bookCoverImage")?.let { it as? JsonObject }?.get("path")?.jsonPrimitive?.contentOrNull
                ?: asset?.get("thumbnailImage")?.let { it as? JsonObject }?.get("path")?.jsonPrimitive?.contentOrNull

            val service = obj["serviceProperty"]?.let { it as? JsonObject }
            val views = service?.get("viewCount")?.jsonPrimitive?.longOrNull ?: 0L
            val likes = service?.get("likeCount")?.jsonPrimitive?.longOrNull ?: 0L
            val pseudoRating = if (views > 1000 && likes > 0) {
                (4.0f + ((likes.toFloat() / views.toFloat()) * 12f)).coerceIn(4.0f, 4.9f)
            } else 0f

            NovelEntity(
                id = "tp_$seriesId",
                sourceId = meta.id,
                externalId = seriesId,
                title = title,
                author = authors.joinToString(", ").ifBlank { "Tapas Author" },
                synopsis = synopsis,
                coverUrl = cover,
                tagsCsv = genres.distinct().take(10).joinToString(","),
                status = status,
                sourceUrl = "$MAIN_URL/series/$seriesId/info",
                rating = pseudoRating
            )
        }
    }

    internal fun parseSearchHtml(html: String): List<NovelEntity> {
        val doc = Jsoup.parse(html, MAIN_URL)
        return doc.select("li[data-series-id]").mapNotNull { li ->
            val saleType = li.attr("data-sale-type").uppercase()
            val seriesType = li.attr("data-series-type").uppercase()
            if (saleType.isNotBlank() && saleType != "FREE") return@mapNotNull null
            if (seriesType.isNotBlank() && !seriesType.contains("COMMUNITY") && saleType != "FREE") return@mapNotNull null

            val seriesId = li.attr("data-series-id").trim().takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = li.selectFirst(".title, img.thumb")?.let { el ->
                if (el.tagName() == "img") el.attr("alt") else el.text()
            }?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val author = li.selectFirst(".author, .creator")?.text()?.trim().takeUnless { it.isNullOrBlank() } ?: "Tapas Author"
            val cover = li.selectFirst("img.thumb")?.attr("src")?.trim()?.takeIf { it.isNotBlank() }
            val genre = li.selectFirst(".genre, .info .sub")?.text()?.trim().orEmpty()
            NovelEntity(
                id = "tp_$seriesId",
                sourceId = meta.id,
                externalId = seriesId,
                title = title,
                author = author,
                coverUrl = cover,
                tagsCsv = genre,
                status = "Ongoing",
                sourceUrl = "$MAIN_URL/series/$seriesId/info"
            )
        }
    }

    internal fun parseEpisodesJson(rawJson: String, startIndex: Int = 0): Pair<List<RemoteChapterRef>, Boolean> {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return emptyList<RemoteChapterRef>() to false
        val data = root["data"]?.let { it as? JsonObject } ?: return emptyList<RemoteChapterRef>() to false
        val hasNext = data["pagination"]?.let { it as? JsonObject }?.get("has_next")?.jsonPrimitive?.booleanOrNull ?: false
        val bodyHtml = data["body"]?.jsonPrimitive?.contentOrNull.orEmpty()
        return parseEpisodesHtml(bodyHtml, startIndex) to hasNext
    }

    /**
     * Strictly parses ONLY free Tapas episodes (excludes WUF, WUF+, charging, wait-or-pay).
     */
    internal fun parseEpisodesHtml(html: String, startIndex: Int = 0): List<RemoteChapterRef> {
        val doc = Jsoup.parse(html, MAIN_URL)
        val out = mutableListOf<RemoteChapterRef>()
        for (item in doc.select("a.episode-item[href]")) {
            val isWaitOrPay = item.attr("data-is-wait-or-pay").equals("true", ignoreCase = true)
            val isWuf = item.attr("data-is-wuf").equals("true", ignoreCase = true)
            val isWufPlus = item.attr("data-is-wuf-plus").equals("true", ignoreCase = true)
            val isCharging = item.attr("data-is-charging").equals("true", ignoreCase = true)
            if (isWaitOrPay || isWuf || isWufPlus || isCharging) continue

            val href = item.attr("href").trim().takeIf { it.isNotBlank() } ?: continue
            val absUrl = if (href.startsWith("http")) href else "$MAIN_URL$href"
            val title = item.selectFirst(".title, .info__title")?.text()?.trim()
                ?: item.attr("data-title").trim()
                .ifBlank { "Episode ${startIndex + out.size + 1}" }
            out.add(RemoteChapterRef(index = startIndex + out.size, title = title, sourceUrl = absUrl))
        }
        return out
    }

    internal fun parseEpisodeBodyHtml(html: String): String {
        val doc = Jsoup.parse(html, MAIN_URL)
        val body = doc.selectFirst("article.viewer__body, article.js-episode-article, .ep-html-contents")
            ?: return WebArticleExtractor.extract(html, MAIN_URL)
        body.select("script, style, .ep-nav, .comment-section, .js-banner").remove()
        return body.html()
    }

    private fun parseCompactStat(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        val m = Regex("([\\d,.]+)\\s*([KkMmBb])?").find(raw) ?: return 0L
        val num = m.groupValues[1].replace(",", "").toDoubleOrNull() ?: return 0L
        return when (m.groupValues[2].uppercase()) {
            "K" -> (num * 1_000).toLong()
            "M" -> (num * 1_000_000).toLong()
            "B" -> (num * 1_000_000_000).toLong()
            else -> num.toLong()
        }
    }

    companion object {
        const val MAIN_URL = "https://tapas.io"
        const val API_BASE = "https://story-api.tapas.io"
        private const val MAX_EPISODE_PAGES = 15
        val SERIES_ID_REGEX = Regex("/series/(\\d+)")
    }
}
