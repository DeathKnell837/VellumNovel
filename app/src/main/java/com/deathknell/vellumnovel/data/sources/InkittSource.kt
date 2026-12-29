package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import java.net.URLEncoder

class InkittSource(
    private val httpClient: ResilientHttpClient
) : NovelSource {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    override val meta = SourceMeta(
        id = "inkitt",
        displayName = "Inkitt",
        shortName = "Inkitt",
        badge = "In",
        description = "Free indie fiction across fantasy, sci-fi, romance & thriller with verified reader reviews",
        supportsAudio = false,
        supportsSearch = true,
        healthCheckUrl = "https://www.inkitt.com/genres/fantasy",
        accentColorHex = 0xFF34D399L,
        iconLabel = "In",
        supportsReviews = true,
        webUrl = "https://www.inkitt.com",
        orderBys = listOf(
            SourceFilterOption("Popular", "popular")
        ),
        genreTags = listOf(
            SourceFilterOption("Fantasy", "fantasy"),
            SourceFilterOption("Sci-Fi", "scifi"),
            SourceFilterOption("Action", "action"),
            SourceFilterOption("Adventure", "adventure"),
            SourceFilterOption("Romance", "romance"),
            SourceFilterOption("Thriller", "thriller"),
            SourceFilterOption("Mystery", "mystery"),
            SourceFilterOption("Horror", "horror"),
            SourceFilterOption("Young Adult", "young-adult"),
            SourceFilterOption("Drama", "drama")
        )
    )

    override suspend fun browse(page: Int): List<NovelEntity> =
        browseFiltered(page = page, orderBy = "popular", tag = "fantasy")

    override suspend fun browseFiltered(page: Int, orderBy: String?, tag: String?): List<NovelEntity> {
        val genre = tag?.takeIf { it.isNotBlank() } ?: "fantasy"
        val url = "$MAIN_URL/genres/$genre?page=${page.coerceAtLeast(1)}"
        val html = httpClient.getString(url, meta.id, meta.displayName)
        return parseCardsHtml(html, fallbackGenre = genre.replace('-', ' ').replaceFirstChar { it.uppercase() })
    }

    override suspend fun search(query: String, page: Int): List<NovelEntity> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "$MAIN_URL/search?q=$encoded&page=${page.coerceAtLeast(1)}"
        val html = httpClient.getString(url, meta.id, meta.displayName)
        return parseCardsHtml(html, fallbackGenre = "Fiction")
    }

    override suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails {
        val url = "$MAIN_URL/stories/${novel.externalId}"
        val html = httpClient.getString(url, meta.id, meta.displayName)
        return parseDetailHtml(html, novel.copy(sourceUrl = url))
    }

    override suspend fun loadReviews(novel: NovelEntity, page: Int): List<NovelReview> {
        if (page > 1) return emptyList()
        val url = "$MAIN_URL/stories/${novel.externalId}/reviews"
        val html = httpClient.getString(url, meta.id, meta.displayName)
        return parseReviewsHtml(html)
    }

    override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String {
        val html = httpClient.getString(chapter.sourceUrl, meta.id, meta.displayName)
        return parseChapterHtml(html)
    }

    fun parseCardsHtml(html: String, fallbackGenre: String = "Fiction"): List<NovelEntity> {
        val doc = Jsoup.parse(html, MAIN_URL)
        return doc.select("div[data-test-id=story-card]").mapNotNull { card ->
            val storyId = card.attr("data-story-id").trim()
                .ifBlank { STORY_ID_REGEX.find(card.selectFirst("a[href*=/stories/]")?.attr("href").orEmpty())?.groupValues?.getOrNull(1).orEmpty() }
            if (storyId.isBlank()) return@mapNotNull null

            val title = card.attr("data-title").trim()
                .ifBlank { card.selectFirst("a[href*=/stories/]")?.text()?.trim().orEmpty() }
            if (title.isBlank()) return@mapNotNull null

            val cover = card.attr("data-cover-url").trim().takeIf { it.startsWith("http") }
                ?: card.selectFirst("img")?.let { it.absUrl("src").ifBlank { it.attr("src") } }?.takeIf { it.startsWith("http") }
            val summary = card.attr("data-summary").replace(Regex("\\s+"), " ").trim()

            val ratingAria = card.selectFirst("[data-test-id=rating-stars], [aria-label*='out of 5']")?.attr("aria-label").orEmpty()
            val rating = RATING_REGEX.find(ratingAria)?.groupValues?.getOrNull(1)?.toFloatOrNull()?.coerceIn(0f, 5f) ?: 0f

            NovelEntity(
                id = "ink_$storyId",
                sourceId = meta.id,
                externalId = storyId,
                title = title,
                author = "Inkitt Author",
                synopsis = summary,
                coverUrl = cover,
                tagsCsv = fallbackGenre,
                status = "Ongoing",
                rating = rating,
                sourceUrl = "$MAIN_URL/stories/$storyId"
            )
        }.distinctBy { it.id }
    }

    fun parseDetailHtml(html: String, baseNovel: NovelEntity): RemoteNovelDetails {
        val doc = Jsoup.parse(html, MAIN_URL)
        var title = doc.selectFirst("meta[property=og:title]")?.attr("content")
            ?.substringBefore(" - Free Novel")?.trim().orEmpty().ifBlank { baseNovel.title }
        var author = baseNovel.author
        var synopsis = doc.selectFirst("meta[property=og:description]")?.attr("content")?.trim().orEmpty()
            .ifBlank { baseNovel.synopsis }
        var cover = doc.selectFirst("meta[property=og:image]")?.attr("content")?.trim()?.takeIf { it.startsWith("http") }
            ?: baseNovel.coverUrl
        var rating = baseNovel.rating
        var reviewCount = 0
        var status = baseNovel.status
        val genres = mutableListOf<String>()

        doc.select("script[type=application/ld+json]").forEach { script ->
            val raw = script.data().trim()
            if (raw.isBlank()) return@forEach
            val obj = runCatching { json.parseToJsonElement(raw) }.getOrNull()?.let { findBookJsonLd(it) } ?: return@forEach
            obj["name"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }?.let { title = it }
            obj["author"]?.let { a ->
                when (a) {
                    is JsonObject -> a["name"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }?.let { author = it }
                    is JsonArray -> a.firstOrNull()?.let { (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull }?.let { author = it }
                    else -> Unit
                }
            }
            obj["description"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }?.let { synopsis = it }
            obj["genre"]?.let { g ->
                when (g) {
                    is JsonArray -> g.mapNotNull { it.jsonPrimitive.contentOrNull?.trim() }.forEach { genres.add(it.replaceFirstChar { c -> c.uppercase() }) }
                    else -> g.jsonPrimitive.contentOrNull?.trim()?.takeIf { it.isNotBlank() }?.let { genres.add(it.replaceFirstChar { c -> c.uppercase() }) }
                }
            }
            obj["creativeWorkStatus"]?.jsonPrimitive?.contentOrNull?.let { st ->
                status = if (st.contains("Complete", ignoreCase = true)) "Completed" else st.replaceFirstChar { it.uppercase() }
            }
            obj["aggregateRating"]?.let { it as? JsonObject }?.let { agg ->
                agg["ratingValue"]?.jsonPrimitive?.doubleOrNull?.toFloat()?.let { rating = it.coerceIn(0f, 5f) }
                agg["reviewCount"]?.jsonPrimitive?.intOrNull?.let { reviewCount = it }
            }
        }

        // Extract chapter numbers across both HTML links and Next.js RSC payload
        val chRegex = Regex("/stories/${Regex.escape(baseNovel.externalId)}/chapters/(\\d+)")
        val chapterNums = chRegex.findAll(html).mapNotNull { it.groupValues[1].toIntOrNull() }.distinct().sorted().toList()
        val chapters = chapterNums.mapIndexed { idx, num ->
            RemoteChapterRef(
                index = idx,
                title = "Chapter $num",
                sourceUrl = "$MAIN_URL/stories/${baseNovel.externalId}/chapters/$num"
            )
        }

        val tagList = (genres + baseNovel.tags).map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val enriched = baseNovel.copy(
            title = title,
            author = author,
            synopsis = synopsis,
            coverUrl = cover,
            tagsCsv = tagList.take(12).joinToString(","),
            status = status,
            rating = rating,
            totalChapters = chapters.size.coerceAtLeast(baseNovel.totalChapters)
        )
        return RemoteNovelDetails(
            novel = enriched,
            chapters = chapters,
            richStats = NovelRichStats(ratingCount = reviewCount)
        )
    }

    fun parseReviewsHtml(html: String): List<NovelReview> {
        val doc = Jsoup.parse(html, MAIN_URL)
        val reviews = mutableListOf<NovelReview>()
        doc.select("script[type=application/ld+json]").forEach { script ->
            val raw = script.data().trim()
            if (raw.isBlank()) return@forEach
            val obj = runCatching { json.parseToJsonElement(raw) }.getOrNull()?.let { findBookJsonLd(it) } ?: return@forEach
            val arr = obj["review"] as? JsonArray ?: return@forEach
            arr.forEachIndexed { idx, el ->
                val r = el as? JsonObject ?: return@forEach
                val body = r["reviewBody"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (body.isBlank()) return@forEach
                val authorName = (r["author"] as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "Reader" }
                val ratingVal = (r["reviewRating"] as? JsonObject)?.get("ratingValue")?.jsonPrimitive?.doubleOrNull?.toFloat() ?: 0f
                val date = r["datePublished"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val revTitle = r["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                reviews.add(
                    NovelReview(
                        id = r["url"]?.jsonPrimitive?.contentOrNull ?: "ink_rev_$idx",
                        author = authorName,
                        rating5 = ratingVal.coerceIn(0f, 5f),
                        title = revTitle,
                        body = body,
                        dateText = date
                    )
                )
            }
        }
        return reviews
    }

    fun parseChapterHtml(html: String): String {
        val doc = Jsoup.parse(html, MAIN_URL)
        val direct = doc.selectFirst("div#chapterText")?.html().orEmpty()
        if (direct.isNotBlank()) return direct
        val fallback = doc.select("article p, main p")
            .map { it.outerHtml() }
            .filter { it.length > 40 }
        return fallback.joinToString("\n")
    }

    private fun findBookJsonLd(el: JsonElement): JsonObject? {
        return when (el) {
            is JsonObject -> {
                val type = el["@type"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (type.equals("Book", ignoreCase = true) || el.containsKey("aggregateRating") || el.containsKey("review")) el
                else null
            }
            is JsonArray -> el.firstNotNullOfOrNull { findBookJsonLd(it) }
            else -> null
        }
    }

    companion object {
        const val MAIN_URL = "https://www.inkitt.com"
        private val STORY_ID_REGEX = Regex("/stories/(\\d+)")
        private val RATING_REGEX = Regex("([0-5](?:\\.[0-9]+)?)\\s*out of 5", RegexOption.IGNORE_CASE)
    }
}
