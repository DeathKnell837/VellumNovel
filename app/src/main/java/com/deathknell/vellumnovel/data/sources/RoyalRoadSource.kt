package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.OfflineException
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.network.SiteAnswerException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import java.net.URLEncoder

/**
 * Royal Road answers two ways: small data answers, and the normal web pages. The data answers are asked
 * first for lists and details because they are quick and light. When they stop working, the web pages
 * do the same job. Chapters come from the web page, which keeps italics and bold.
 * Searching with filters always uses the web page, where the site's own form shows every option.
 */
class RoyalRoadSource(
    private val httpClient: ResilientHttpClient
) : NovelSource {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    override val meta = SourceMeta(
        id = "royalroad",
        displayName = "Royal Road",
        shortName = "Royal Road",
        badge = "RR",
        description = "Free fantasy, game and progression stories",
        healthCheckUrl = "$WEB_BASE/fictions/best-rated",
        accentColorHex = 0xFF5C85FFL,
        iconLabel = "RR",
        supportsReviews = true,
        webUrl = WEB_BASE,
        orderBys = listOf(
            SourceFilterOption("Best rated", "bestrated"),
            SourceFilterOption("Rising stars", "RisingStars"),
            SourceFilterOption("Most popular", "trending"),
            SourceFilterOption("Finished", "Completed"),
            SourceFilterOption("Just updated", "LatestUpdates"),
            SourceFilterOption("Newest", "newreleases")
        ),
        genreTags = listOf(SourceFilterOption("All", "")) + listOf(
            "LitRPG" to "litrpg", "Progression" to "progression", "Fantasy" to "fantasy", "Isekai" to "summoned_hero",
            "Cultivation" to "cultivation", "Wuxia" to "wuxia", "Reincarnation" to "reincarnation", "Action" to "action",
            "Adventure" to "adventure", "Magic" to "magic", "Sci-Fi" to "sci_fi", "Romance" to "romance_main",
            "Psychological" to "psychological", "Grimdark" to "grimdark", "Time loop" to "loop", "Strong lead" to "strong_lead",
            "Anti-hero" to "anti-hero_lead", "Dungeon" to "dungeon_crawler", "Kingdom building" to "kingdom_building",
            "Post-apocalyptic" to "post_apocalyptic", "Comedy" to "comedy", "Mystery" to "mystery", "Horror" to "horror"
        ).map { (label, value) -> SourceFilterOption(label, value) }
    )

    private val tags = SourceTags.Vocabulary(SourceTags.Vocabulary.parse(SiteTagLists.ROYAL_ROAD))
    private val turns = TurnTaker<String>()
    private val matureSeen = MatureMemory()

    @Volatile
    private var dataPausedUntil = 0L

    /** Asks the data address, and the web page when that fails. */
    private suspend fun <T> dataOrWeb(data: suspend () -> T, web: suspend () -> T): T {
        if (System.currentTimeMillis() >= dataPausedUntil) {
            try {
                return data()
            } catch (e: OfflineException) {
                throw e
            } catch (e: IOException) {
                pauseUnlessMissing(e)
            } catch (e: IllegalArgumentException) { // unreadable JSON
                pauseUnlessMissing(e)
            }
        }
        return web()
    }

    private fun pauseUnlessMissing(e: Exception) {
        if (e is SiteAnswerException && (e.code == 404 || e.code == 410)) return
        dataPausedUntil = System.currentTimeMillis() + 10 * 60_000L
    }

    private suspend fun data(path: String): String =
        httpClient.getString("$API_BASE$path", meta.id, meta.displayName, maxRetries = 0, checkUrl = WEB_BASE)

    private suspend fun page(url: String): String = httpClient.getString(url, meta.id, meta.displayName)

    override suspend fun browse(page: Int): List<NovelEntity> = browseFiltered(page, "trending", null)

    override suspend fun latest(): List<NovelEntity> = browseFiltered(1, "LatestUpdates", null)

    override suspend fun browseFiltered(page: Int, orderBy: String?, tag: String?): List<NovelEntity> {
        val p = page.coerceAtLeast(1)
        val type = orderBy?.takeIf { it.isNotBlank() } ?: "bestrated"
        val genre = tag.orEmpty()
        return dataOrWeb(
            data = {
                parseListJson(data("/fiction/list/$type?genre=$genre&showStubs=false&page=$p&perPage=20"), p)
                    .ifEmpty { if (p == 1 && genre.isEmpty()) throw PlainException("Royal Road sent an empty list.") else emptyList() }
            },
            web = {
                val query = if (genre.isEmpty()) "?page=$p" else "?genre=$genre&page=$p"
                parseListHtml(page("$WEB_BASE/fictions/${WEB_LISTS[type] ?: "best-rated"}$query"))
            }
        )
    }

    override suspend fun search(query: String, page: Int): List<NovelEntity> {
        val pasted = FICTION_ID_REGEX.find(query)?.groupValues?.get(1)
        if (pasted != null) return if (page <= 1) listOf(loadDetails(stub(pasted)).novel) else emptyList()
        val title = URLEncoder.encode(query.trim(), "UTF-8")
        return parseListHtml(page("$WEB_BASE/fictions/search?globalFilters=false&title=$title&page=${page.coerceAtLeast(1)}"))
    }

    override suspend fun discover(query: DiscoverQuery): DiscoverPage {
        val applied = mutableSetOf<String>()
        val base = StringBuilder("$WEB_BASE/fictions/search?globalFilters=false")
        if (query.completedOnly) {
            base.append("&status=COMPLETED")
            applied += "completed"
        }
        val without = query.withoutTags.flatMap { tags.find(it) }.distinct()
        without.forEach { base.append("&tagsRemove=$it") }
        if (query.withoutTags.isNotEmpty() && query.withoutTags.all { tags.find(it).isNotEmpty() }) applied += "withoutTags"
        base.append(
            when (query.sort) {
                DiscoverSort.POPULAR -> "&orderBy=popularity"
                // Sorted by rating, the site puts stories nobody rated first. Well-liked and read a lot works better.
                DiscoverSort.TOP_RATED -> "&minRating=4.5&orderBy=popularity"
                DiscoverSort.NEWEST -> "&orderBy=release_date"
            }
        ).append("&dir=desc")
        // Two included tags must both match here, so each wanted tag gets its own turn.
        val wanted = query.anyTags.flatMap { tags.find(it).take(2) }.distinct() - without.toSet()
        if (wanted.isNotEmpty()) applied += "tags"
        if (query.minChapters > 0) {
            // The form only knows pages. Few stories have more than three chapters for each page.
            base.append("&minPages=${query.minChapters / 3}")
            applied += "minChapters"
        }

        val key = query.copy(page = 0)
        if (query.page <= 1) turns.restart(key)
        val options = wanted.ifEmpty { listOf("") }
        repeat(options.size) {
            val (tag, sitePage) = turns.turn(key, options, query.page) ?: return DiscoverPage(emptyList(), applied, hasMore = false)
            val html = page("$base${if (tag.isEmpty()) "" else "&tagsAdd=$tag"}&page=$sitePage")
            val found = parseListHtml(html)
            if (found.isNotEmpty()) {
                val fitting = found.filter {
                    it.totalChapters >= query.minChapters && (query.sort != DiscoverSort.TOP_RATED || it.rating > 0f)
                }
                return DiscoverPage(fitting, applied, hasMore = true)
            }
            turns.ranOut(key, query.page)
        }
        return DiscoverPage(emptyList(), applied, hasMore = false)
    }

    /** Web lists don't show the site's warnings, so this only knows novels that came with one. */
    override fun isMature(novel: NovelEntity): Boolean? = if (novel.sourceId == meta.id) matureSeen[novel.id] else null

    override suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails {
        val id = novel.externalId
        return dataOrWeb(
            data = { parseDetailJson(data("/fiction/$id"), null, novel) },
            web = { parseDetailHtml(page("$WEB_BASE/fiction/$id"), novel) }
        ).also { d -> d.mature?.let { matureSeen.put(d.novel.id, it) } }
    }

    override suspend fun loadReviews(novel: NovelEntity, page: Int): List<NovelReview> {
        val p = page.coerceAtLeast(1)
        return dataOrWeb(
            data = { parseReviewsJson(data("/review/${novel.externalId}?page=$p&sort=Top&dir=Descending")) },
            web = { parseReviewsHtml(page("$WEB_BASE/fiction/${novel.externalId}?sorting=top&reviews=$p")) }
        )
    }

    override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String {
        val id = CHAPTER_ID_REGEX.find(chapter.sourceUrl)?.groupValues?.get(1)
            ?: chapter.sourceUrl.trimEnd('/').substringAfterLast('/')
        // The data answer has the words without italics or bold, so the page goes first here.
        val url = chapter.sourceUrl.takeIf { it.startsWith("http") } ?: "$WEB_BASE/fiction/${novel.externalId}/-/chapter/$id"
        val fromPage = try {
            parseChapterHtml(page(url))
        } catch (e: SiteAnswerException) {
            if (e.code == 404 || e.code == 410) throw e
            ""
        }
        return fromPage.ifBlank { parseChapterJson(data("/fiction/chapters/$id")) }
    }

    private fun stub(id: String) = NovelEntity(
        id = "rr_$id", sourceId = meta.id, externalId = id, title = "Royal Road story",
        status = "Ongoing", sourceUrl = "$WEB_BASE/fiction/$id/"
    )

    // Data answers

    fun parseListJson(raw: String, requestedPage: Int? = null): List<NovelEntity> {
        val root = json.parseToJsonElement(raw).jsonObject
        val returned = (root["paginate"] as? JsonObject)?.int("page")
        if (requestedPage != null && returned != null && returned < requestedPage) return emptyList()
        return (root["data"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::novelFromList) }
    }

    fun parseDetailJson(detailRaw: String, similarJson: String?, baseNovel: NovelEntity): RemoteNovelDetails {
        val obj = json.parseToJsonElement(detailRaw).jsonObject
        val id = obj.text("id").ifBlank { baseNovel.externalId }
        val labels = obj.labels()
        val warnings = labels.filter { it.second == "Warning" }.map { it.first }
        val url = "$WEB_BASE/fiction/$id/${obj.text("slug")}"

        val rows = (obj["chapters"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val free = rows.filter { it.isOpenChapter() && it.text("id").isNotBlank() }
        val chapters = free.sortedBy { it.int("order") ?: 0 }.mapIndexed { i, ch ->
            RemoteChapterRef(i, ch.text("title").ifBlank { "Chapter ${i + 1}" }, "$url/chapter/${ch.text("id")}/", postedAt = ch.posted())
        }

        val numbers = obj["advancedStats"] as? JsonObject
        val stats = NovelRichStats(
            views = numbers?.long("totalViews") ?: 0L,
            followers = numbers?.long("followers") ?: 0L,
            favorites = numbers?.long("favorites") ?: 0L,
            ratingCount = numbers?.int("ratings") ?: 0,
            wordCount = numbers?.long("wordCount") ?: 0L,
            pageCount = numbers?.long("pageCount") ?: 0L,
            contentWarnings = warnings,
            advancedScores = scores(obj["advancedScores"] as? JsonObject),
            similarNovels = similarJson?.let { raw ->
                runCatching { json.parseToJsonElement(raw).jsonArray.mapNotNull { (it as? JsonObject)?.let(::novelFromList) } }.getOrNull()
            }.orEmpty(),
            lockedChapters = rows.count { !it.isOpenChapter() && it.bool("visible") != false }
        )
        val names = labels.filter { it.second == "Genre" } + labels.filter { it.second != "Genre" && it.second != "Warning" }
        return RemoteNovelDetails(
            novel = baseNovel.copy(
                title = obj.text("title").ifBlank { baseNovel.title },
                author = (obj["authorInfo"] as? JsonObject)?.text("username").orEmpty().ifBlank { baseNovel.author },
                synopsis = htmlToText(obj.text("description")).ifBlank { baseNovel.synopsis },
                coverUrl = obj.text("cover").ifBlank { null } ?: baseNovel.coverUrl,
                tagsCsv = names.map { it.first }.distinct().joinToString(",").ifBlank { baseNovel.tagsCsv },
                status = normalizeStatus(obj.text("status")).ifBlank { baseNovel.status },
                rating = obj.rating("averageRating") ?: baseNovel.rating,
                totalChapters = chapters.size,
                sourceUrl = url
            ),
            chapters = chapters,
            richStats = stats,
            mature = warnings.any(::isMatureWord)
        )
    }

    fun parseReviewsJson(raw: String): List<NovelReview> {
        val rows = json.parseToJsonElement(raw).jsonObject["data"] as? JsonArray ?: return emptyList()
        return rows.mapNotNull { it as? JsonObject }.mapIndexedNotNull { i, obj ->
            val content = Jsoup.parse(obj.text("content").replace("\n", "<br>"))
            val body = textWithBreaks(content.body())
            if (body.isBlank()) return@mapIndexedNotNull null
            NovelReview(
                id = obj.text("id").ifBlank { "rr_rev_$i" },
                author = (obj["user"] as? JsonObject)?.text("userName").orEmpty().ifBlank { "Reader" },
                rating5 = ((obj.double("overallScore") ?: 0.0) / 2.0).toFloat().coerceIn(0f, 5f),
                title = obj.text("title"),
                body = body,
                dateText = obj.text("reviewDate").take(10),
                containsSpoilers = content.select("[class*=spoiler]").isNotEmpty(),
                subScores = scores(obj["advancedScores"] as? JsonObject, outOfTen = true)
            )
        }
    }

    fun parseChapterJson(raw: String): String {
        val obj = json.parseToJsonElement(raw).jsonObject
        return withNotes(asHtml(obj.text("preAuthorsNote")), asHtml(obj.text("content")), asHtml(obj.text("postAuthorsNote")))
    }

    private fun novelFromList(obj: JsonObject): NovelEntity? {
        val id = obj.text("id").ifBlank { return null }
        val title = obj.text("title").ifBlank { return null }
        val labels = obj.labels()
        if (labels.isNotEmpty()) matureSeen.put("rr_$id", labels.any { it.second == "Warning" && isMatureWord(it.first) })
        return NovelEntity(
            id = "rr_$id",
            sourceId = meta.id,
            externalId = id,
            title = title,
            author = obj.text("authorName").ifBlank { (obj["authorInfo"] as? JsonObject)?.text("username").orEmpty() }.ifBlank { "Unknown Author" },
            synopsis = htmlToText(obj.text("description")),
            coverUrl = obj.text("cover").ifBlank { null },
            tagsCsv = labels.filter { it.second != "Warning" }.map { it.first }.distinct().take(16).joinToString(","),
            status = normalizeStatus(obj.text("status")).ifBlank { "Ongoing" },
            totalChapters = obj.int("chapterCount") ?: 0,
            rating = obj.rating("averageRating") ?: 0f,
            sourceUrl = "$WEB_BASE/fiction/$id/"
        )
    }

    // Web pages

    fun parseListHtml(html: String): List<NovelEntity> {
        val doc = Jsoup.parse(html, WEB_BASE)
        return doc.select(".fiction-list-item").mapNotNull { card ->
            val link = card.selectFirst(".fiction-title a, h2 a") ?: return@mapNotNull null
            val id = FICTION_PATH_REGEX.find(link.attr("href"))?.groupValues?.get(1) ?: return@mapNotNull null
            NovelEntity(
                id = "rr_$id",
                sourceId = meta.id,
                externalId = id,
                title = link.text().trim(),
                synopsis = card.selectFirst("[id^=description-]")?.let(::textWithBreaks).orEmpty(),
                coverUrl = coverOf(card.selectFirst("img[data-type=cover], figure img")),
                tagsCsv = card.select("a.fiction-tag").map { it.text().trim() }.distinct().take(16).joinToString(","),
                status = labelStatus(card).ifBlank { "Ongoing" },
                totalChapters = card.select(".stats span").firstOrNull { it.text().endsWith("Chapters", true) || it.text().endsWith("Chapter", true) }
                    ?.text()?.filter { it.isDigit() }?.toIntOrNull() ?: 0,
                rating = RATING_REGEX.find(card.selectFirst("[aria-label^=Rating]")?.attr("aria-label").orEmpty())?.groupValues?.get(1)
                    ?.toFloatOrNull()?.coerceIn(0f, 5f) ?: 0f,
                sourceUrl = "$WEB_BASE/fiction/$id/"
            )
        }.distinctBy { it.id }
    }

    fun parseDetailHtml(html: String, baseNovel: NovelEntity): RemoteNovelDetails {
        val doc = Jsoup.parse(html, WEB_BASE)
        val title = doc.selectFirst(".fic-header h1, .fic-title h1")?.text()?.trim().orEmpty()
        if (title.isEmpty()) throw PlainException("Royal Road sent a page the app can't read. Open the site to look at this story there.")
        val rows = CHAPTERS_REGEX.find(html)?.groupValues?.get(1)
            ?.let { runCatching { json.parseToJsonElement(it).jsonArray.mapNotNull { row -> row as? JsonObject } }.getOrNull() }
        val chapters = rows?.filter { it.isOpenChapter() }?.sortedBy { it.int("order") ?: 0 }?.mapIndexed { i, ch ->
            val path = ch.text("url")
            RemoteChapterRef(
                i, ch.text("title").ifBlank { "Chapter ${i + 1}" },
                "$WEB_BASE${path.substringBefore("/chapter/")}/chapter/${ch.text("id")}/", postedAt = ch.posted()
            )
        } ?: doc.select("table#chapters tbody tr").mapIndexedNotNull { i, row ->
            val a = row.selectFirst("a[href*=/chapter/]") ?: return@mapIndexedNotNull null
            RemoteChapterRef(i, a.text().trim(), a.absUrl("href").substringBefore('?'), postedAt = PostedDates.read(row.selectFirst("time")?.attr("datetime")))
        }.mapIndexed { i, ref -> ref.copy(index = i) }

        val warnings = doc.select(".fiction-info .font-red-sunglo ul.list-inline li").map { it.text().trim() }.filter { it.isNotEmpty() }
        val stars = doc.select(".stats-content [data-original-title][data-content]").associate { el ->
            el.attr("data-original-title").removeSuffix(" Score") to
                (RATING_REGEX.find(el.attr("data-content"))?.groupValues?.get(1)?.toFloatOrNull() ?: 0f)
        }
        val cells = doc.select(".stats-content li").map { it.text().trim() }
        fun number(label: String): Long =
            cells.indexOfFirst { it.startsWith(label, ignoreCase = true) }.takeIf { it >= 0 }
                ?.let { cells.getOrNull(it + 1) }?.filter { it.isDigit() }?.toLongOrNull() ?: 0L
        val id = baseNovel.externalId
        return RemoteNovelDetails(
            novel = baseNovel.copy(
                title = title,
                author = doc.selectFirst(".fic-header h4 a[href*=/profile/], .fic-title h4 a")?.text()?.trim().orEmpty().ifBlank { baseNovel.author },
                synopsis = doc.selectFirst(".fiction-info .description")?.let(::textWithBreaks).orEmpty().ifBlank { baseNovel.synopsis },
                coverUrl = coverOf(doc.selectFirst(".fic-header img[data-type=cover], .cover-art-container img")) ?: baseNovel.coverUrl,
                tagsCsv = doc.select(".fiction-info a.fiction-tag").map { it.text().trim() }.distinct().joinToString(",").ifBlank { baseNovel.tagsCsv },
                status = doc.selectFirst(".fiction-info")?.let(::labelStatus).orEmpty().ifBlank { baseNovel.status },
                rating = stars["Overall"]?.takeIf { it > 0f } ?: baseNovel.rating,
                totalChapters = chapters.size,
                sourceUrl = "$WEB_BASE/fiction/$id/"
            ),
            chapters = chapters,
            richStats = NovelRichStats(
                views = number("Total Views"),
                followers = number("Followers"),
                favorites = number("Favorites"),
                ratingCount = number("Ratings").toInt(),
                wordCount = WORDS_REGEX.find(doc.select(".stats-content [data-content*=words]").attr("data-content"))
                    ?.groupValues?.get(1)?.filter { it.isDigit() }?.toLongOrNull() ?: 0L,
                pageCount = number("Pages"),
                contentWarnings = warnings,
                advancedScores = listOf("Story", "Style", "Grammar", "Character").mapNotNull { n -> stars[n]?.takeIf { it > 0f }?.let { n to it } },
                lockedChapters = rows?.count { !it.isOpenChapter() && it.int("visible") != 0 } ?: 0
            ),
            mature = warnings.any(::isMatureWord)
        )
    }

    fun parseReviewsHtml(html: String): List<NovelReview> {
        val doc = Jsoup.parse(html, WEB_BASE)
        return doc.select("div.review").mapNotNull { el ->
            val content = el.selectFirst(".review-inner, .review-content") ?: return@mapNotNull null
            val body = textWithBreaks(content)
            if (body.isBlank()) return@mapNotNull null
            NovelReview(
                id = el.id().removePrefix("review-"),
                author = el.selectFirst(".review-meta a[href*=/profile/]")?.text()?.trim().orEmpty().ifBlank { "Reader" },
                rating5 = RATING_REGEX.find(el.selectFirst(".overall-score-container [aria-label*=star]")?.attr("aria-label").orEmpty())
                    ?.groupValues?.get(1)?.toFloatOrNull()?.coerceIn(0f, 5f) ?: 0f,
                title = el.selectFirst(".review-header h4")?.text()?.trim().orEmpty(),
                body = body,
                dateText = el.selectFirst(".review-meta time")?.attr("datetime")?.take(10).orEmpty(),
                containsSpoilers = content.select("[class*=spoiler]").isNotEmpty()
            )
        }
    }

    fun parseChapterHtml(html: String): String {
        val doc = Jsoup.parse(html, WEB_BASE)
        val content = doc.selectFirst(".chapter-inner.chapter-content, .chapter-content") ?: return ""
        // Paragraphs the page itself hides from readers stay hidden here too.
        val hidden = doc.select("style").flatMap { s -> HIDDEN_CLASS_REGEX.findAll(s.data()).map { it.groupValues[1] } }
        hidden.forEach { cls -> content.getElementsByClass(cls).remove() }
        content.select("script, style, [style*=display: none], [style*=display:none], .bold.uppercase.text-center").remove()
        val notes = doc.select(".author-note")
        val before = notes.filter { note -> isBefore(doc, note, content) }.joinToString("\n") { it.html() }
        val after = notes.filterNot { note -> isBefore(doc, note, content) }.joinToString("\n") { it.html() }
        return withNotes(before, content.html(), after)
    }

    private fun isBefore(doc: Document, a: Element, b: Element): Boolean {
        for (el in doc.allElements) {
            if (el === a) return true
            if (el === b) return false
        }
        return false
    }

    private fun withNotes(before: String, content: String, after: String): String {
        if (Jsoup.parse(content).text().isBlank()) return ""
        return buildString {
            if (before.isNotBlank()) append("<p><strong>Author's note</strong></p>$before<hr/>")
            append(content)
            if (after.isNotBlank()) append("<hr/><p><strong>Author's note</strong></p>$after")
        }
    }

    /** Some data answers are plain text with line breaks and some are HTML. */
    private fun asHtml(raw: String): String {
        if (raw.isBlank() || Regex("<(p|br|div|table)\\b", RegexOption.IGNORE_CASE).containsMatchIn(raw)) return raw
        return raw.split(Regex("\\n+")).filter { it.isNotBlank() }.joinToString("\n") { "<p>${it.trim()}</p>" }
    }

    private fun htmlToText(raw: String): String =
        if (raw.isBlank()) "" else textWithBreaks(Jsoup.parse(raw.trim().replace("\n", "<br>")).body())

    private fun labelStatus(el: Element): String =
        el.select("span.label").map { normalizeStatus(it.ownText()) }.firstOrNull { it.isNotEmpty() }.orEmpty()

    private fun coverOf(img: Element?): String? =
        img?.absUrl("src")?.takeIf { it.startsWith("http") && "nocover" !in it }

    private fun scores(obj: JsonObject?, outOfTen: Boolean = false): List<Pair<String, Float>> =
        listOf("Story" to "storyScore", "Style" to "styleScore", "Grammar" to "grammarScore", "Character" to "characterScore")
            .mapNotNull { (label, key) ->
                val v = obj?.double(key)?.takeIf { it > 0.0 } ?: return@mapNotNull null
                label to (if (outOfTen || v > 5.0) v / 2.0 else v).toFloat().coerceIn(0f, 5f)
            }

    private fun JsonObject.labels(): List<Pair<String, String>> = (this["tags"] as? JsonArray).orEmpty()
        .mapNotNull { it as? JsonObject }
        .map { it.text("name") to it.text("type") }
        .filter { it.first.isNotBlank() }

    private fun JsonObject.isOpenChapter(): Boolean =
        bool("visible") != false && int("visible") != 0 && bool("isUnlocked") != false &&
            bool("isEarlyAccess") != true && bool("isExclusiveChapter") != true

    private fun JsonObject.prim(key: String): JsonPrimitive? = this[key] as? JsonPrimitive
    private fun JsonObject.text(key: String): String = prim(key)?.contentOrNull?.trim().orEmpty()
    private fun JsonObject.posted(): Long = POSTED_KEYS.firstNotNullOfOrNull { k -> PostedDates.read(text(k)).takeIf { it > 0L } } ?: 0L
    private fun JsonObject.int(key: String): Int? = prim(key)?.intOrNull
    private fun JsonObject.long(key: String): Long? = prim(key)?.longOrNull
    private fun JsonObject.double(key: String): Double? = prim(key)?.doubleOrNull
    private fun JsonObject.bool(key: String): Boolean? = prim(key)?.booleanOrNull
    private fun JsonObject.rating(key: String): Float? = double(key)?.toFloat()?.coerceIn(0f, 5f)
    private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()

    companion object {
        const val API_BASE = "https://api.royalroad.com/v1"
        const val WEB_BASE = "https://www.royalroad.com"
        private val POSTED_KEYS = listOf("date", "releaseDate", "publishedAt", "createdAt")
        private val WEB_LISTS = mapOf(
            "bestrated" to "best-rated",
            "RisingStars" to "rising-stars",
            "trending" to "active-popular",
            "PopularThisWeek" to "active-popular",
            "Completed" to "complete",
            "LatestUpdates" to "latest-updates",
            "newreleases" to "new"
        )
        private val FICTION_ID_REGEX = Regex("royalroad\\.com/fiction/(\\d+)", RegexOption.IGNORE_CASE)
        private val FICTION_PATH_REGEX = Regex("/fiction/(\\d+)")
        private val CHAPTER_ID_REGEX = Regex("/chapter/(\\d+)")
        private val CHAPTERS_REGEX = Regex("window\\.chapters\\s*=\\s*(\\[.*?])\\s*;\\s*(?:\\n|window)", RegexOption.DOT_MATCHES_ALL)
        private val HIDDEN_CLASS_REGEX = Regex("\\.([A-Za-z0-9_-]+)\\s*\\{[^}]*display:\\s*none")
        private val RATING_REGEX = Regex("([0-5](?:\\.[0-9]+)?)")
        private val WORDS_REGEX = Regex("from ([0-9,]+) words")
    }
}
