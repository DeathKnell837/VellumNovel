package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import org.jsoup.Jsoup
import java.net.URLEncoder

class ScribbleHubSource(
    private val httpClient: ResilientHttpClient
) : NovelSource {

    override val meta = SourceMeta(
        id = "scribblehub",
        displayName = "Scribble Hub",
        shortName = "ScribbleHub",
        badge = "SH",
        description = "Original web novels, LitRPG, fantasy, romance & tags with reader reviews",
        supportsAudio = false,
        supportsSearch = true,
        healthCheckUrl = "https://www.scribblehub.com/",
        accentColorHex = 0xFF4A9EFFL,
        iconLabel = "SH",
        supportsReviews = true,
        webUrl = "https://www.scribblehub.com",
        orderBys = listOf(
            SourceFilterOption("Trending", "trending"),
            SourceFilterOption("Popular", "popular"),
            SourceFilterOption("Best Rated", "best_rated"),
            SourceFilterOption("Latest Updates", "latest"),
            SourceFilterOption("Completed", "completed")
        ),
        genreTags = listOf(
            SourceFilterOption("All", ""),
            SourceFilterOption("Action", "9"),
            SourceFilterOption("Adventure", "8"),
            SourceFilterOption("Comedy", "7"),
            SourceFilterOption("Drama", "903"),
            SourceFilterOption("Fanfiction", "38"),
            SourceFilterOption("Fantasy", "19"),
            SourceFilterOption("Harem", "1015"),
            SourceFilterOption("Historical", "21"),
            SourceFilterOption("Horror", "22"),
            SourceFilterOption("Isekai", "37"),
            SourceFilterOption("LitRPG", "1180"),
            SourceFilterOption("Martial Arts", "907"),
            SourceFilterOption("Mature", "20"),
            SourceFilterOption("Mystery", "909"),
            SourceFilterOption("Psychological", "910"),
            SourceFilterOption("Romance", "6"),
            SourceFilterOption("School Life", "911"),
            SourceFilterOption("Sci-Fi", "912"),
            SourceFilterOption("Seinen", "913"),
            SourceFilterOption("Slice of Life", "914"),
            SourceFilterOption("Supernatural", "5"),
            SourceFilterOption("Tragedy", "901")
        )
    )

    override suspend fun browse(page: Int): List<NovelEntity> =
        browseFiltered(page = page, orderBy = "trending", tag = null)

    override suspend fun browseFiltered(page: Int, orderBy: String?, tag: String?): List<NovelEntity> {
        val safePage = page.coerceAtLeast(1)
        val url = when {
            !tag.isNullOrBlank() -> {
                val cp = if (orderBy == "completed") "&cp=completed" else ""
                "$MAIN_URL/series-finder/?sf=1&gi=$tag$cp&sort=ratings&order=desc&pg=$safePage"
            }
            orderBy == "popular" -> "$MAIN_URL/series-ranking/?sort=1&order=4&pg=$safePage"
            orderBy == "best_rated" -> "$MAIN_URL/series-ranking/?sort=3&order=4&pg=$safePage"
            orderBy == "completed" -> "$MAIN_URL/series-finder/?sf=1&cp=completed&sort=ratings&order=desc&pg=$safePage"
            orderBy == "latest" -> "$MAIN_URL/?pg=$safePage"
            else -> "$MAIN_URL/series-ranking/?sort=5&order=1&pg=$safePage"
        }
        val html = httpClient.getString(url, meta.id, meta.displayName)
        return parseSeriesCardsHtml(html)
    }

    override suspend fun search(query: String, page: Int): List<NovelEntity> {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "$MAIN_URL/series-finder/?sf=1&sh=$q&sort=ratings&order=desc&pg=${page.coerceAtLeast(1)}"
        val html = httpClient.getString(url, meta.id, meta.displayName)
        return parseSeriesCardsHtml(html)
    }

    override suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails {
        val detailUrl = novel.sourceUrl.takeIf { it.startsWith("http") }
            ?: "$MAIN_URL/series/${novel.externalId}/-/"
        val html = httpClient.getString(detailUrl, meta.id, meta.displayName)
        val (enrichedNovel, stats) = parseSeriesDetailHtml(html, novel.copy(sourceUrl = detailUrl))
        val pageChapters = parseTocHtml(html)
        val postId = Jsoup.parse(html).selectFirst("input#mypostid")?.attr("value")
            ?.takeIf { it.isNotBlank() } ?: enrichedNovel.externalId

        val ajaxHeaders = mapOf(
            "X-Requested-With" to "XMLHttpRequest",
            "Referer" to detailUrl,
            "Origin" to MAIN_URL
        )
        var tocHtml = runCatching {
            httpClient.postForm(
                url = "$MAIN_URL/wp-admin/admin-ajax.php",
                formFields = mapOf(
                    "action" to "wi_getreleases_pagination",
                    "pagenum" to "-1",
                    "mypostid" to postId,
                    "int_order" to "1"
                ),
                sourceId = meta.id,
                sourceDisplayName = meta.displayName,
                headers = ajaxHeaders
            )
        }.getOrDefault("")
        var ajaxChapters = parseTocHtml(tocHtml)
        if (ajaxChapters.isEmpty()) {
            tocHtml = runCatching {
                httpClient.postForm(
                    url = "$MAIN_URL/wp-admin/admin-ajax.php",
                    formFields = mapOf(
                        "action" to "wi_getreleases_pagination",
                        "pagenum" to "1",
                        "mypostid" to postId
                    ),
                    sourceId = meta.id,
                    sourceDisplayName = meta.displayName,
                    headers = ajaxHeaders
                )
            }.getOrDefault("")
            ajaxChapters = parseTocHtml(tocHtml)
        }
        val chapters = if (ajaxChapters.size >= pageChapters.size) ajaxChapters else pageChapters
        return RemoteNovelDetails(
            novel = enrichedNovel.copy(totalChapters = maxOf(enrichedNovel.totalChapters, chapters.size)),
            chapters = chapters,
            richStats = stats
        )
    }

    override suspend fun loadReviews(novel: NovelEntity, page: Int): List<NovelReview> {
        val baseUrl = novel.sourceUrl.takeIf { it.startsWith("http") }
            ?: "$MAIN_URL/series/${novel.externalId}/-/"
        val cleanBase = baseUrl.substringBefore("?").substringBefore("#")
        val url = "$cleanBase?pg=${page.coerceAtLeast(1)}#review"
        val html = httpClient.getString(url, meta.id, meta.displayName)
        return parseReviewsHtml(html)
    }

    override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String {
        val html = httpClient.getString(chapter.sourceUrl, meta.id, meta.displayName)
        return parseChapterHtml(html)
    }

    fun parseSeriesCardsHtml(html: String): List<NovelEntity> {
        val doc = Jsoup.parse(html, MAIN_URL)
        val finderCards = doc.select("div.search_main_box")
        if (finderCards.isNotEmpty()) {
            return finderCards.mapNotNull { box ->
                val titleLink = box.selectFirst("div.search_title > a") ?: return@mapNotNull null
                val href = titleLink.absUrl("href").ifBlank { titleLink.attr("href") }
                val id = SERIES_ID_REGEX.find(href)?.groupValues?.getOrNull(1) ?: return@mapNotNull null
                val title = titleLink.text().trim()
                if (title.isBlank()) return@mapNotNull null

                val cover = box.selectFirst("div.search_img img")?.let {
                    it.absUrl("src").ifBlank { it.attr("data-src").ifBlank { it.attr("src") } }
                }?.takeIf { it.isNotBlank() }

                val ratingText = box.selectFirst("span.search_ratings")?.text().orEmpty()
                val rating = RATING_REGEX.find(ratingText)?.groupValues?.getOrNull(1)?.toFloatOrNull() ?: 0f

                val chaptersCount = box.select("span.nl_stat")
                    .firstOrNull { it.text().contains("Chapter", ignoreCase = true) }
                    ?.text()?.let { INT_REGEX.find(it.replace(",", ""))?.value?.toIntOrNull() } ?: 0

                val genres = box.select("span.search_genre a.fic_genre, span.search_genre a").map { it.text().trim() }
                    .filter { it.isNotBlank() }.distinct()
                val bodyText = box.selectFirst("div.search_body")?.text()
                    ?.replace(Regex("more\\s*>>.*", RegexOption.IGNORE_CASE), "")
                    ?.replace(Regex("\\s+"), " ")
                    ?.trim()
                    .orEmpty()

                val status = when {
                    bodyText.contains("Completed", ignoreCase = true) && genres.any { it.equals("Completed", true) } -> "Completed"
                    else -> "Ongoing"
                }

                NovelEntity(
                    id = "sh_$id",
                    sourceId = meta.id,
                    externalId = id,
                    title = title,
                    author = "Scribble Hub Author",
                    synopsis = bodyText,
                    coverUrl = cover,
                    tagsCsv = genres.take(8).joinToString(","),
                    status = status,
                    totalChapters = chaptersCount,
                    rating = rating.coerceIn(0f, 5f),
                    sourceUrl = href
                )
            }
        }

        // Fallback: latest releases table on homepage
        return doc.select("table#main_releases > tbody > tr, table#main_releases > tr").mapNotNull { row ->
            val a = row.selectFirst("a.fp_title") ?: return@mapNotNull null
            val href = a.absUrl("href").ifBlank { a.attr("href") }
            val id = SERIES_ID_REGEX.find(href)?.groupValues?.getOrNull(1) ?: return@mapNotNull null
            val title = a.text().trim()
            if (title.isBlank()) return@mapNotNull null
            val cover = row.selectFirst("img")?.let { it.absUrl("src").ifBlank { it.attr("src") } }?.takeIf { it.isNotBlank() }
            NovelEntity(
                id = "sh_$id",
                sourceId = meta.id,
                externalId = id,
                title = title,
                author = row.selectFirst("a.fp_author")?.text()?.trim().takeUnless { it.isNullOrBlank() } ?: "Scribble Hub Author",
                coverUrl = cover,
                tagsCsv = "Web Novel",
                status = "Ongoing",
                sourceUrl = href
            )
        }
    }

    fun parseSeriesDetailHtml(html: String, baseNovel: NovelEntity): Pair<NovelEntity, NovelRichStats> {
        val doc = Jsoup.parse(html, MAIN_URL)
        val title = doc.selectFirst("div.fic_title")?.text()?.trim().takeUnless { it.isNullOrBlank() } ?: baseNovel.title
        val author = doc.selectFirst("span.auth_name_fic")?.text()?.trim().takeUnless { it.isNullOrBlank() } ?: baseNovel.author
        val cover = doc.selectFirst("div.fic_image > img")?.let { it.absUrl("src").ifBlank { it.attr("src") } }
            ?.takeIf { it.isNotBlank() } ?: baseNovel.coverUrl
        val synopsis = doc.selectFirst("div.wi_fic_desc")?.let { el ->
            el.select("br").append("\\n")
            el.text().replace("\\n", "\n").trim()
        }.takeUnless { it.isNullOrBlank() } ?: baseNovel.synopsis

        val genres = doc.select("span.wi_fic_genre a.fic_genre").map { it.text().trim() }
        val tags = doc.select("span.wi_fic_showtags a.stag").map { it.text().trim() }
        val combinedTags = (genres + tags).filter { it.isNotBlank() }.distinct()

        val ratingSpans = doc.select("span#ratefic_user > span > span")
        val ratingVal = ratingSpans.firstOrNull()?.text()?.trim()?.toFloatOrNull()
            ?: RATING_REGEX.find(doc.selectFirst("span#ratefic_user")?.text().orEmpty())?.groupValues?.getOrNull(1)?.toFloatOrNull()
            ?: baseNovel.rating
        val ratingCount = ratingSpans.getOrNull(1)?.text()?.replace(",", "")
            ?.let { INT_REGEX.find(it)?.value?.toIntOrNull() } ?: 0

        var views = 0L
        var favorites = 0L
        var followers = 0L
        var chaptersStat = baseNovel.totalChapters
        doc.select("span.st_item").forEach { item ->
            val raw = item.text().trim()
            val num = parseCompactCount(raw)
            when {
                raw.contains("View", ignoreCase = true) -> views = num
                raw.contains("Favorite", ignoreCase = true) -> favorites = num
                raw.contains("Reader", ignoreCase = true) -> followers = num
                raw.contains("Chapter", ignoreCase = true) -> if (num > 0) chaptersStat = num.toInt()
            }
        }

        val statusRaw = doc.selectFirst("i.status")?.closest("li")?.text()?.trim()
            ?: doc.select("ul.widget_fic_similar li span")
                .map { it.text().trim() }
                .firstOrNull {
                    it.contains("Ongoing", true) || it.contains("Completed", true) || it.contains("Hiatus", true)
                }.orEmpty()
        val status = when {
            statusRaw.contains("Completed", true) -> "Completed"
            statusRaw.contains("Hiatus", true) -> "Hiatus"
            else -> baseNovel.status.ifBlank { "Ongoing" }
        }

        val similar = doc.select("div.wi_fic_similar a, ul.widget_fic_similar li a").mapNotNull { a ->
            val href = a.absUrl("href").ifBlank { a.attr("href") }
            val sid = SERIES_ID_REGEX.find(href)?.groupValues?.getOrNull(1) ?: return@mapNotNull null
            if (sid == baseNovel.externalId) return@mapNotNull null
            val stitle = a.text().trim()
            if (stitle.isBlank()) return@mapNotNull null
            val simg = a.selectFirst("img")?.let { it.absUrl("src").ifBlank { it.attr("src") } }?.takeIf { it.isNotBlank() }
            NovelEntity(
                id = "sh_$sid",
                sourceId = meta.id,
                externalId = sid,
                title = stitle,
                author = "Scribble Hub",
                coverUrl = simg,
                status = "Ongoing",
                sourceUrl = href
            )
        }.distinctBy { it.id }.take(12)

        val enriched = baseNovel.copy(
            title = title,
            author = author,
            synopsis = synopsis,
            coverUrl = cover,
            tagsCsv = combinedTags.take(18).joinToString(",").ifBlank { baseNovel.tagsCsv },
            rating = ratingVal.coerceIn(0f, 5f),
            status = status,
            totalChapters = chaptersStat
        )
        val stats = NovelRichStats(
            views = views,
            followers = followers,
            favorites = favorites,
            ratingCount = ratingCount,
            similarNovels = similar
        )
        return enriched to stats
    }

    fun parseTocHtml(html: String): List<RemoteChapterRef> {
        val doc = Jsoup.parse(html, MAIN_URL)
        val tocNodes = doc.select(".toc_w").ifEmpty { doc.select("ol.toc_ol > li") }
        val rawItems = tocNodes.mapIndexedNotNull { idx, node ->
            val a = node.selectFirst("a.toc_a") ?: node.selectFirst("> a") ?: node.selectFirst("a") ?: return@mapIndexedNotNull null
            val href = a.absUrl("href").ifBlank { a.attr("href") }
            if (href.isBlank()) return@mapIndexedNotNull null
            val orderAttr = node.attr("order").toIntOrNull()
            val title = a.ownText().ifBlank { a.text() }.trim().ifBlank { "Chapter ${idx + 1}" }
            Triple(orderAttr ?: -1, title, href)
        }.distinctBy { it.third }
        if (rawItems.isEmpty()) return emptyList()
        val ordered = if (rawItems.all { it.first >= 0 }) {
            rawItems.sortedBy { it.first }
        } else {
            // Scribble Hub returns newest chapter first when order attr is absent
            rawItems.reversed()
        }
        return ordered.mapIndexed { idx, (_, title, href) ->
            RemoteChapterRef(index = idx, title = title, sourceUrl = href)
        }
    }

    fun parseReviewsHtml(html: String): List<NovelReview> {
        val doc = Jsoup.parse(html, MAIN_URL)
        val blocks = doc.select("div.review_box, div.rev_box, div[id^=review-]")
        return blocks.mapIndexedNotNull { idx, el ->
            val bodyEl = el.selectFirst("div.review_comment, div.rev_content, div.wi_review_body") ?: return@mapIndexedNotNull null
            val hasSpoiler = bodyEl.select(".spoiler, .spoiler_content, .spoilers").isNotEmpty()
            val body = bodyEl.text().trim()
            if (body.length < 3) return@mapIndexedNotNull null
            val author = el.selectFirst("a.rev_author, span.rev_user, a.username")?.text()?.trim().orEmpty().ifBlank { "Reader" }
            val dateText = el.selectFirst("span.rev_date, span.date_rev, time")?.text()?.trim().orEmpty()
            val scoreText = el.selectFirst("span.rev_score, span.rating_review, span.star_score")?.text().orEmpty()
            val rating = RATING_REGEX.find(scoreText)?.groupValues?.getOrNull(1)?.toFloatOrNull()
                ?: el.select("i.fa-star, span.star_full").size.takeIf { it in 1..5 }?.toFloat()
                ?: 0f
            val id = el.id().ifBlank { "sh_rev_$idx" }
            NovelReview(
                id = id,
                author = author,
                rating5 = rating.coerceIn(0f, 5f),
                title = el.selectFirst("div.rev_title, h4")?.text()?.trim().orEmpty(),
                body = body,
                dateText = dateText,
                containsSpoilers = hasSpoiler
            )
        }
    }

    fun parseChapterHtml(html: String): String {
        val doc = Jsoup.parse(html, MAIN_URL)
        val chp = doc.selectFirst("div#chp_raw, div.chp_raw")?.html().orEmpty()
        val notes = doc.select("div.wi_authornotes").joinToString("\n") { it.html() }
        return buildString {
            append(chp.ifBlank { doc.select("div#chp_contents p").joinToString("\n") { it.outerHtml() } })
            if (notes.isNotBlank()) {
                append("<hr/><p><strong>Author's Note</strong></p>")
                append(notes)
            }
        }
    }

    private fun parseCompactCount(raw: String): Long {
        val m = Regex("([0-9]+(?:\\.[0-9]+)?)\\s*([KkMm])?").find(raw.replace(",", "")) ?: return 0L
        val base = m.groupValues[1].toDoubleOrNull() ?: return 0L
        return when (m.groupValues[2].lowercase()) {
            "k" -> (base * 1_000).toLong()
            "m" -> (base * 1_000_000).toLong()
            else -> base.toLong()
        }
    }

    companion object {
        const val MAIN_URL = "https://www.scribblehub.com"
        private val SERIES_ID_REGEX = Regex("series/(\\d+)/?")
        private val RATING_REGEX = Regex("([0-5](?:\\.[0-9]+)?)")
        private val INT_REGEX = Regex("\\d+")
    }
}
