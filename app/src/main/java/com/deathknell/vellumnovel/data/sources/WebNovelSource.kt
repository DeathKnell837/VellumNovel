package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URLEncoder

/**
 * WebNovel, free chapters only. Locked chapters are counted so the reader knows about them, and never
 * listed, opened or fetched.
 */
class WebNovelSource(
    private val httpClient: ResilientHttpClient
) : NovelSource {

    override val meta = SourceMeta(
        id = "webnovel",
        displayName = "WebNovel",
        shortName = "WebNovel",
        badge = "WN",
        description = "Free chapters only, paid ones are left out",
        healthCheckUrl = "$MAIN_URL/stories/novel",
        accentColorHex = 0xFF6B8CFFL,
        iconLabel = "WN",
        orderBys = listOf(
            SourceFilterOption("Most popular", "1"),
            SourceFilterOption("Most saved", "3"),
            SourceFilterOption("Best rated", "4"),
            SourceFilterOption("Just updated", "5"),
            SourceFilterOption("Finished", FINISHED)
        ),
        genreTags = listOf(SourceFilterOption("All", "0")) + listOf(
            "Fantasy" to "70002", "Eastern" to "70009", "Urban" to "70001", "Sci-Fi" to "70006", "Games" to "70008",
            "Action" to "70012", "Horror" to "70004", "War" to "70013", "History" to "70003", "Sports" to "70007",
            "Realistic" to "70010", "Fantasy romance" to "70016", "City romance" to "70014", "LGBT+" to "70019", "Teen" to "70018",
            "System" to "tag:system", "Cultivation" to "tag:cultivation", "Isekai" to "tag:isekai",
            "Reincarnation" to "tag:reincarnation", "Transmigration" to "tag:transmigration", "Weak to strong" to "tag:weaktostrong",
            "Apocalypse" to "tag:apocalypse", "Kingdom building" to "tag:kingdombuilding", "Villain" to "tag:villain"
        ).map { (label, value) -> SourceFilterOption(label, value) },
        supportsReviews = true,
        webUrl = MAIN_URL
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val turns = TurnTaker<String>()
    private val tagWords = SourceTags.Vocabulary(TAGS.associateWith { it })

    override suspend fun browse(page: Int): List<NovelEntity> = browseFiltered(page, "1", "0")

    override suspend fun browseFiltered(page: Int, orderBy: String?, tag: String?): List<NovelEntity> {
        val p = page.coerceAtLeast(1)
        val finished = orderBy == FINISHED
        val order = orderBy?.takeIf { it.isNotBlank() && !finished } ?: "1"
        if (tag != null && tag.startsWith("tag:")) return tagPage(tag.removePrefix("tag:"), p)
        val category = tag?.toLongOrNull() ?: 0L
        val list = categoryPage(p, category, finished, order, maleLead = false)
        if (list.items.isNotEmpty() || p > 1) return list.items
        // The plain web page shows the same list when the data answer is empty.
        val status = if (finished) 2 else 0
        return parseBrowseHtml(page("$MAIN_URL/stories/novel?pageIndex=$p&bookStatus=$status&orderBy=$order", MAIN_URL))
            .map { if (finished) it.copy(status = "Completed") else it }
    }

    override suspend fun search(query: String, page: Int): List<NovelEntity> {
        val q = query.trim()
        if (q.isEmpty()) return browse(page)
        val pasted = LINK_ID_REGEX.find(q)?.groupValues?.get(1)
        if (pasted != null) return if (page <= 1) listOf(loadDetails(stub(pasted)).novel) else emptyList()
        return parseSearchHtml(
            page("$MAIN_URL/search?keywords=${URLEncoder.encode(q, "UTF-8")}&pageIndex=${page.coerceAtLeast(1)}", MAIN_URL)
        )
    }

    override suspend fun discover(query: DiscoverQuery): DiscoverPage {
        val applied = mutableSetOf<String>()
        val wanted = query.anyTags.flatMap { tagWords.find(it) }.map(SourceTags::key).toSet()
        val wantedCategories = query.anyTags.mapNotNull { CATEGORY_FOR[SourceTags.plain(it)] }.distinct()
        val without = query.withoutTags.flatMap { tagWords.find(it) }.map(SourceTags::key).toSet()
        val withoutPlain = query.withoutTags.map(SourceTags::plain).toSet()
        val noFemaleLead = "female lead" in withoutPlain || "male lead" in query.anyTags.map(SourceTags::plain)
        val noHistory = withoutPlain.any { it == "historical" || it == "history" }

        // Lists carry every tag of a novel, so leaving tags out can be checked right here.
        fun allowed(n: NovelEntity, category: Long): Boolean {
            if (n.tags.any { siteKey(it) in without }) return false
            if (noFemaleLead && (category in FEMALE_LEAD_CATEGORIES || n.tags.any { siteKey(it) in FEMALE_LEAD_TAGS })) return false
            return !(noHistory && category in HISTORY_CATEGORIES)
        }
        if (query.withoutTags.isNotEmpty() && query.withoutTags.all { t ->
                val plain = SourceTags.plain(t)
                plain == "female lead" || plain == "historical" || plain == "history" || tagWords.find(t).isNotEmpty()
            }
        ) applied += "withoutTags"
        if (wanted.isNotEmpty() || wantedCategories.isNotEmpty()) applied += "tags"
        val key = query.copy(page = 0)
        if (query.page <= 1) turns.restart(key)

        // The site's tag pages can't be narrowed to finished novels and don't show lengths.
        if (wanted.isNotEmpty() && !query.completedOnly && query.minChapters == 0) {
            val options = query.anyTags.flatMap { tagWords.find(it) }.distinct()
            repeat(options.size) {
                val (tag, sitePage) = turns.turn(key, options, query.page) ?: return DiscoverPage(emptyList(), applied, hasMore = false)
                val found = tagPage(tag, sitePage)
                if (found.isNotEmpty()) return DiscoverPage(found.filter { allowed(it, 0L) }, applied, hasMore = true)
                turns.ranOut(key, query.page)
            }
            return DiscoverPage(emptyList(), applied, hasMore = false)
        }

        if (query.completedOnly) applied += "completed"
        if (query.minChapters > 0) applied += "minChapters"
        val order = when (query.sort) {
            DiscoverSort.POPULAR -> "1"
            DiscoverSort.TOP_RATED -> "4"
            DiscoverSort.NEWEST -> "5"
        }
        val options = when {
            wantedCategories.isEmpty() -> listOf("0")
            wanted.isEmpty() -> wantedCategories.map { it.toString() }
            else -> listOf("0") + wantedCategories.map { it.toString() }
        }
        val out = ArrayList<NovelEntity>()
        var more = true
        for (step in 0 until SITE_PAGES) {
            val at = (query.page - 1) * SITE_PAGES + step + 1
            val turn = turns.turn(key, options, at)
            if (turn == null) {
                more = false
                break
            }
            val (category, sitePage) = turn
            val list = categoryPage(sitePage, category.toLong(), query.completedOnly, order, noFemaleLead)
            if (list.isLast) turns.ranOutAfter(key, at)
            list.items.zip(list.categories).filterTo(ArrayList()) { (n, cat) ->
                allowed(n, cat) && n.totalChapters >= query.minChapters &&
                    (wanted.isEmpty() || category != "0" || n.tags.any { siteKey(it) in wanted })
            }.mapTo(out) { it.first }
            if (!turns.hasMore(key)) {
                more = false
                break
            }
            if (out.size >= 20) break
        }
        return DiscoverPage(out.distinctBy { it.id }, applied, hasMore = more)
    }

    override fun isMature(novel: NovelEntity): Boolean? =
        if (novel.sourceId == meta.id && novel.tags.any(::isMatureWord)) true else null

    override suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails {
        val id = novel.externalId.takeIf { it.all(Char::isDigit) && it.isNotEmpty() }
            ?: LINK_ID_REGEX.find(novel.sourceUrl)?.groupValues?.get(1)
            ?: throw PlainException("This book's WebNovel address is missing. Move it to another source from its page.")
        // The chapter page also holds the book's facts, and is half the size of the book page.
        val html = page("$MAIN_URL/book/$id/catalog", "$MAIN_URL/book/$id")
        return parseCatalogPage(html, novel.copy(externalId = id))
    }

    fun parseCatalogPage(html: String, base: NovelEntity): RemoteNovelDetails {
        val id = base.externalId
        phoneData(html)?.let { return parsePhoneCatalog(it, base) }
        val book = bookData(html)
        val doc = Jsoup.parse(html, MAIN_URL)
        val chapters = parseCatalogFreeChaptersHtml(doc)
        val locked = doc.select(CATALOG_ROWS).count(::isLocked)
        if (book == null && chapters.isEmpty() && locked == 0) {
            throw PlainException("WebNovel sent a page the app can't read. Open the site to look at this novel there.")
        }
        return bookDetails(book, chapters, locked, base)
    }

    private fun bookDetails(book: JsonObject?, chapters: List<RemoteChapterRef>, locked: Int, base: NovelEntity): RemoteNovelDetails {
        val id = base.externalId
        val tagNames = tagNames(book?.get("tagInfos"))
        val category = book?.text("categoryName").orEmpty()
        val novel = base.copy(
            id = "wn_$id",
            title = book?.text("bookName").orEmpty().ifBlank { base.title },
            author = book?.text("authorName").orEmpty().ifBlank { base.author },
            synopsis = book?.text("description").orEmpty().replace("\r\n", "\n").ifBlank { base.synopsis },
            coverUrl = "https://book-pic.webnovel.com/bookcover/$id?imageMogr2/thumbnail/600x",
            tagsCsv = (listOf(category) + tagNames).filter { it.isNotBlank() }.distinct().joinToString(",").ifBlank { base.tagsCsv },
            status = when (book?.int("actionStatus")) {
                50 -> "Completed"
                30 -> "Ongoing"
                else -> normalizeStatus(base.status).ifBlank { "Ongoing" }
            },
            totalChapters = chapters.size,
            rating = (book?.get("totalScore") as? JsonPrimitive)?.floatOrNull?.coerceIn(0f, 5f) ?: base.rating,
            sourceUrl = "$MAIN_URL/book/$id"
        )
        return RemoteNovelDetails(
            novel = novel,
            chapters = chapters,
            richStats = NovelRichStats(
                views = (book?.get("pvNum") as? JsonPrimitive)?.longOrNull ?: 0L,
                ratingCount = book?.int("voters") ?: 0,
                lockedChapters = locked
            ),
            // Authors may add an adult tag. Without one the site says nothing either way.
            mature = if (novel.tags.any(::isMatureWord) || book?.text("ageGroup").orEmpty().contains("18")) true else null
        )
    }

    override suspend fun loadReviews(novel: NovelEntity, page: Int): List<NovelReview> = parseReviewsJson(
        data(
            "$MAIN_URL/go/pcm/bookReview/get-reviews?bookId=${novel.externalId}&pageIndex=${page.coerceAtLeast(1)}" +
                "&pageSize=20&orderBy=1&novelType=0&needSummary=1",
            "$MAIN_URL/book/${novel.externalId}"
        )
    )

    fun parseReviewsJson(raw: String): List<NovelReview> {
        val rows = dataOf(raw)?.get("bookReviewInfos") as? JsonArray ?: return emptyList()
        return rows.mapNotNull { it as? JsonObject }.mapNotNull { r ->
            val body = r.text("content").ifBlank { return@mapNotNull null }
            NovelReview(
                id = r.text("reviewId"),
                author = r.text("userName").ifBlank { "Reader" },
                rating5 = (r["totalScore"] as? JsonPrimitive)?.floatOrNull?.coerceIn(0f, 5f) ?: 0f,
                body = body,
                dateText = (r["createTime"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 }
                    ?.let { java.time.Instant.ofEpochMilli(it).toString().take(10) } ?: r.text("createTimeFormat")
            )
        }
    }

    override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String {
        val url = fixUrl(chapter.sourceUrl) ?: return ""
        return parseChapterHtml(page(url, novel.sourceUrl.ifBlank { MAIN_URL }))
    }

    private suspend fun page(url: String, referer: String): String =
        httpClient.getString(url, meta.id, meta.displayName, headers = mapOf("Referer" to referer))

    /**
     * Once a page of the site was opened, the site leaves a token on the phone and then answers 400 to
     * every data request that doesn't name it. Its own pages add it the same way.
     */
    private suspend fun data(url: String, checkUrl: String): String {
        val token = httpClient.cookie(url, "_csrfToken")
        return httpClient.getString(
            if (token == null) url else "$url&_csrfToken=${URLEncoder.encode(token, "UTF-8")}",
            meta.id, meta.displayName,
            headers = mapOf("X-Requested-With" to "XMLHttpRequest", "Referer" to checkUrl),
            checkUrl = checkUrl
        )
    }

    private class CategoryList(val items: List<NovelEntity>, val categories: List<Long>, val isLast: Boolean)

    private suspend fun categoryPage(page: Int, category: Long, finished: Boolean, order: String, maleLead: Boolean): CategoryList {
        val url = "$MAIN_URL/go/pcm/category/categoryAjax?pageIndex=$page&categoryId=$category&categoryType=1" +
            "&bookStatus=${if (finished) 2 else 0}&orderBy=$order${if (maleLead && category == 0L) "&gender=1" else ""}"
        return parseCategoryList(data(url, "$MAIN_URL/stories/novel"), finished)
    }

    private suspend fun tagPage(tag: String, page: Int): List<NovelEntity> =
        parseTagHtml(page("$MAIN_URL/tags/$tag-novel?pageIndex=$page", MAIN_URL))

    private fun stub(id: String) = NovelEntity(
        id = "wn_$id", sourceId = meta.id, externalId = id, title = "WebNovel book",
        status = "Ongoing", sourceUrl = "$MAIN_URL/book/$id"
    )

    fun parseCategoryAjaxJson(rawJson: String): List<NovelEntity> = parseCategoryList(rawJson, finished = false).items

    private fun parseCategoryList(raw: String, finished: Boolean): CategoryList {
        val data = dataOf(raw) ?: throw PlainException("WebNovel sent a list the app can't read. Try again in a moment.")
        val rows = (data["items"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .filter { it.text("bookId").isNotEmpty() && it.text("bookName").isNotEmpty() }
        val items = rows.map { b ->
            val id = b.text("bookId")
            NovelEntity(
                id = "wn_$id",
                sourceId = meta.id,
                externalId = id,
                title = b.text("bookName"),
                author = b.text("authorName").ifBlank { "Unknown Author" },
                synopsis = b.text("description").replace("\r\n", "\n"),
                coverUrl = "https://book-pic.webnovel.com/bookcover/$id?imageMogr2/thumbnail/300x&imageId=${b.text("coverUpdateTime")}",
                tagsCsv = (listOf(b.text("categoryName")) + tagNames(b["tagInfo"])).filter { it.isNotBlank() }.distinct().joinToString(","),
                status = if (finished) "Completed" else "Ongoing",
                totalChapters = b.int("chapterNum") ?: b.int("totalChapterNum") ?: 0,
                sourceUrl = "$MAIN_URL/book/$id",
                rating = (b["totalScore"] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()?.coerceIn(0f, 5f) ?: 0f
            )
        }
        return CategoryList(items, rows.map { it.text("categoryId").toLongOrNull() ?: 0L }, data.int("isLast") == 1 || items.isEmpty())
    }

    fun parseBrowseHtml(html: String): List<NovelEntity> = parseCards(html, ".j_category_wrapper li")

    fun parseSearchHtml(html: String): List<NovelEntity> = parsePhoneList(html) ?: parseCards(html, ".j_list_container li")

    fun parseTagHtml(html: String): List<NovelEntity> = parsePhoneList(html) ?: parseCards(html, "li:has(> .g_book_item)")

    /**
     * Phones are sent to m.webnovel.com, whose pages look different and carry all their facts as data.
     * Null when the page is the one computers get.
     */
    private fun phoneData(html: String): JsonObject? {
        val raw = Jsoup.parse(html).selectFirst("script#__NEXT_DATA__")?.data() ?: return null
        return runCatching {
            json.parseToJsonElement(raw).jsonObject.obj("props")?.obj("initialState")?.obj("entities")
        }.getOrNull()
    }

    private fun parsePhoneList(html: String): List<NovelEntity>? {
        val data = phoneData(html) ?: return null
        val books = data.obj("books") ?: return emptyList()
        val order = data.obj("searchResultList")?.values?.firstNotNullOfOrNull { (it as? JsonObject)?.obj("bookInfo")?.get("bookItems") as? JsonArray }
            ?: data.obj("pageTag")?.values?.firstNotNullOfOrNull { (it as? JsonObject)?.get("items") as? JsonArray }
            ?: return emptyList()
        return order.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.mapNotNull { id ->
            val b = books.obj(id) ?: return@mapNotNull null
            val title = b.text("bookName").ifEmpty { return@mapNotNull null }
            val tags = (b["tagInfo"] as? JsonArray).orEmpty().mapNotNull { t ->
                ((t as? JsonPrimitive)?.contentOrNull ?: (t as? JsonObject)?.text("tagName"))?.ifBlank { null }
            }.map(::readableTag)
            NovelEntity(
                id = "wn_$id",
                sourceId = meta.id,
                externalId = id,
                title = title,
                author = b.text("authorName").ifBlank { "Unknown Author" },
                synopsis = b.text("description").replace("\r\n", "\n"),
                coverUrl = "https://book-pic.webnovel.com/bookcover/$id?imageMogr2/thumbnail/300x",
                tagsCsv = (listOf(b.text("categoryName")) + tags).filter { it.isNotBlank() }.distinct().joinToString(","),
                status = "Ongoing",
                totalChapters = b.int("chapterNum") ?: b.int("totalChapterNum") ?: 0,
                rating = (b["totalScore"] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()?.coerceIn(0f, 5f) ?: 0f,
                sourceUrl = "$MAIN_URL/book/$id"
            )
        }.distinctBy { it.id }
    }

    private fun parsePhoneCatalog(data: JsonObject, base: NovelEntity): RemoteNovelDetails {
        val id = base.externalId
        val book = data.obj("books")?.obj(id)
        val all = data.obj("chapter")
        val rows = (data.obj("catalog")?.obj(id)?.get("volumeItems") as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            .flatMap { v -> (data.obj("volume")?.obj(v)?.get("chapterItems") as? JsonArray).orEmpty() }
            .mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.distinct()
            .mapNotNull { c -> all?.obj(c)?.let { c to it } }
        if (book == null && rows.isEmpty()) {
            throw PlainException("WebNovel sent a page the app can't read. Open the site to look at this novel there.")
        }
        // Free ones only. A chapter that doesn't say it is free counts as locked.
        val free = rows.filter { (_, c) -> c.int("isVip") == 0 && c.int("isAuth") == 1 }
        val chapters = free.mapIndexed { i, (c, row) ->
            RemoteChapterRef(index = i, title = row.text("chapterName").ifBlank { "Chapter ${i + 1}" }, sourceUrl = "$MAIN_URL/book/$id/$c")
        }
        return bookDetails(book, chapters, rows.size - free.size, base)
    }

    private fun parsePhoneChapter(data: JsonObject): String {
        val chapter = data.obj("chapter")?.values?.firstNotNullOfOrNull { c -> (c as? JsonObject)?.takeIf { it["contents"] is JsonArray } } ?: return ""
        if ((chapter.int("vipStatus") ?: 0) != 0 || chapter.int("isAuth") == 0 || (chapter.int("encryptType") ?: 0) != 0) {
            throw PlainException("This chapter is locked on WebNovel now, so the app can't show it.")
        }
        return (chapter["contents"] as JsonArray).mapNotNull { (it as? JsonObject)?.text("content")?.ifBlank { null } }.joinToString("\n") { part ->
            val body = Jsoup.parseBodyFragment(part).body()
            body.select("script, style").remove()
            if (body.selectFirst("p, div") != null) body.html() else "<p>${body.html()}</p>"
        }
    }

    private fun parseCards(html: String, rows: String): List<NovelEntity> =
        Jsoup.parse(html, MAIN_URL).select(rows).mapNotNull { li ->
            val a = li.selectFirst("a.g_thumb, h3 a, a.c_000") ?: return@mapNotNull null
            val id = BOOK_URL_ID_REGEX.find(a.attr("href"))?.groupValues?.get(1) ?: return@mapNotNull null
            val title = a.attr("title").ifBlank { li.selectFirst("h3")?.text().orEmpty() }.trim().ifBlank { return@mapNotNull null }
            val labels = li.select("a[href*=/tags/], .g_tags a").map { it.text().removePrefix("#").trim() }
                .filter { it.isNotEmpty() }.map(::readableTag).distinct()
            NovelEntity(
                id = "wn_$id",
                sourceId = meta.id,
                externalId = id,
                title = title,
                synopsis = li.selectFirst("p.ells, a._txt")?.let { if (it.hasAttr("title")) it.attr("title") else it.wholeText() }?.trim().orEmpty(),
                coverUrl = coverOf(li.selectFirst("img")),
                tagsCsv = labels.joinToString(","),
                status = "Ongoing",
                totalChapters = CHAPTERS_REGEX.find(li.text())?.groupValues?.get(1)?.filter { it.isDigit() }?.toIntOrNull() ?: 0,
                rating = li.selectFirst(".g_star_num small, p:has(svg) strong span")?.text()?.toFloatOrNull()?.coerceIn(0f, 5f) ?: 0f,
                sourceUrl = "$MAIN_URL/book/$id"
            )
        }.distinctBy { it.id }

    fun parseCatalogFreeChaptersHtml(html: String): List<RemoteChapterRef> = parseCatalogFreeChaptersHtml(Jsoup.parse(html, MAIN_URL))

    private fun parseCatalogFreeChaptersHtml(doc: org.jsoup.nodes.Document): List<RemoteChapterRef> =
        doc.select(CATALOG_ROWS).filterNot(::isLocked).mapNotNull { li ->
            val a = li.selectFirst("a[href]") ?: return@mapNotNull null
            val href = a.absUrl("href").takeIf { it.startsWith("http") } ?: return@mapNotNull null
            a.attr("title").ifBlank { li.selectFirst("strong")?.text() ?: a.text() }.replace(Regex("\\s+"), " ").trim() to href
        }.distinctBy { it.second }.mapIndexed { i, (title, href) ->
            RemoteChapterRef(index = i, title = title.ifBlank { "Chapter ${i + 1}" }, sourceUrl = href)
        }

    /** A lock picture, a locked class or a locked flag. When in doubt the chapter counts as locked. */
    private fun isLocked(li: Element): Boolean =
        li.selectFirst("svg") != null || li.hasClass("j_locked") || li.attr("data-is-locked").equals("true", ignoreCase = true)

    fun parseChapterHtml(html: String): String {
        phoneData(html)?.let { return parsePhoneChapter(it) }
        val doc = Jsoup.parse(html, MAIN_URL)
        // A page without the story text is a locked or missing chapter. Never guess at other text on it.
        val words = doc.selectFirst(".cha-words") ?: return ""
        if (doc.selectFirst(".cha-content._lock, .j_unlock_chapter, .cha-words._lock") != null) {
            throw PlainException("This chapter is locked on WebNovel now, so the app can't show it.")
        }
        val paragraphs = words.select(".cha-paragraph p, .j_paragraph p").ifEmpty { words.select("p") }
        if (paragraphs.isEmpty()) return words.clone().apply { select("script, style, i, .para-comment").remove() }.html()
        return paragraphs.filter { it.text().isNotBlank() || it.selectFirst("img") != null }.joinToString("\n") { "<p>${it.html()}</p>" }
    }

    private fun dataOf(raw: String): JsonObject? = runCatching {
        json.parseToJsonElement(raw.trim()).jsonObject["data"] as? JsonObject
    }.getOrNull()

    /** The page puts a backslash before every space and other plain signs, which JSON doesn't allow. */
    private fun bookData(html: String): JsonObject? {
        val at = html.indexOf("g_data.book=")
        val start = if (at < 0) -1 else html.indexOf('{', at)
        if (start < 0) return null
        val end = objectEnd(html, start) ?: return null
        val clean = html.substring(start, end).replace(STRAY_BACKSLASH) { if (it.groupValues[1].isNotEmpty()) it.value else "" }
        val root = runCatching { json.parseToJsonElement(clean).jsonObject }.getOrNull() ?: return null
        return root["bookInfo"] as? JsonObject ?: root
    }

    private fun objectEnd(s: String, start: Int): Int? {
        var depth = 0
        var inText = false
        var i = start
        while (i < s.length) {
            when (s[i]) {
                '\\' -> i++
                '"' -> inText = !inText
                '{' -> if (!inText) depth++
                '}' -> if (!inText && --depth == 0) return i + 1
            }
            i++
        }
        return null
    }

    private fun tagNames(el: Any?): List<String> = (el as? JsonArray).orEmpty()
        .mapNotNull { (it as? JsonObject)?.text("tagName") }.filter { it.isNotEmpty() }.map(::readableTag)

    /** The site writes WEAKTOSTRONG. People read "Weak to strong". */
    private fun readableTag(raw: String): String = READABLE[SourceTags.key(raw)]
        ?: if (raw.any { it.isLetter() } && raw == raw.uppercase()) raw.lowercase().replaceFirstChar { it.uppercase() } else raw

    private fun siteKey(tag: String): String = SourceTags.key(tag).let { RAW[it] ?: it }

    private fun coverOf(img: Element?): String? =
        fixUrl(img?.attr("data-original")?.ifBlank { img.attr("data-src") }?.ifBlank { img.attr("src") })
            ?.replace("thumbnail/150x", "thumbnail/300x")

    private fun fixUrl(raw: String?): String? {
        val s = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return when {
            s.startsWith("http://") || s.startsWith("https://") -> s
            s.startsWith("//") -> "https:$s"
            s.startsWith("/") -> "$MAIN_URL$s"
            else -> "$MAIN_URL/$s"
        }
    }

    private fun JsonObject.text(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull?.replace("\uFEFF", "")?.trim().orEmpty()

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonArray?.orEmpty() = this ?: JsonArray(emptyList())

    companion object {
        const val MAIN_URL = "https://www.webnovel.com"
        private const val FINISHED = "finished"
        private const val CATALOG_ROWS = ".volume-item li"

        /** How many of the site's pages one Discover page may read while it looks for matches. */
        private const val SITE_PAGES = 3
        val BOOK_URL_ID_REGEX = Regex("/book/(?:[^/]+_)?(\\d+)")
        private val LINK_ID_REGEX = Regex("webnovel\\.com/(?:[a-z]{2}/)?book/(?:[^/?#]*_)?(\\d+)", RegexOption.IGNORE_CASE)
        private val STRAY_BACKSLASH = Regex("""\\(["\\/bfnrtu])|\\""")
        private val CHAPTERS_REGEX = Regex("([0-9,]+) Chapters", RegexOption.IGNORE_CASE)

        private val HISTORY_CATEGORIES = setOf(70003L, 70015L)
        private val FEMALE_LEAD_CATEGORIES = setOf(70005L, 70014L, 70015L, 70016L, 70017L, 70018L, 70019L)
        private val FEMALE_LEAD_TAGS = setOf("singlefemalelead", "strongfl", "femalelead")
        private val CATEGORY_FOR = mapOf(
            "fantasy" to 70002L, "eastern" to 70009L, "urban" to 70001L, "sci fi" to 70006L, "science fiction" to 70006L,
            "games" to 70008L, "game" to 70008L, "action" to 70012L, "horror" to 70004L, "war" to 70013L,
            "history" to 70003L, "historical" to 70003L, "sports" to 70007L, "realistic" to 70010L, "teen" to 70018L
        )

        /** Tag pages seen on the site. */
        private val TAGS = (
            "abandoned academy action adventure alpha anotherworld antihero apocalypse arrangedmarriage beauty betrayal bl bloodpumping " +
                "businesswoman campus ceo cheats comedy conquer coolguy cultivation dark devil doctor dragon ecchi elves enemiestolovers " +
                "esports evolution faceslapping fastpaced fatedlove future genes genius goldenfinger harem hiddenidentities highiq " +
                "historical immortal interstellar isekai kingdombuilding levelup lightnovel litrpg mafia mage magic mecha multipleleads " +
                "mutation mystery no-harem nonhuman onlinegame ordinary overpowered poortorich powerfulcouple r18 rarebloodline rebirth " +
                "reincarnation revenge righteous romance royalfamily scary singlefemalelead sliceoflife smut strongfl summons superpowers " +
                "survival system tragedy transmigration undead unprincipled urban vampire videogame villain weaktostrong werewolf wizards " +
                "xianxia yuri"
            ).split(' ')

        private val READABLE = mapOf(
            "weaktostrong" to "Weak to strong", "levelup" to "Level up", "superpowers" to "Superpowers", "anotherworld" to "Another world",
            "faceslapping" to "Face slapping", "kingdombuilding" to "Kingdom building", "sliceoflife" to "Slice of life",
            "goldenfinger" to "Golden finger", "rarebloodline" to "Rare bloodline", "highiq" to "High IQ", "nonhuman" to "Non-human",
            "fastpaced" to "Fast paced", "multipleleads" to "Multiple leads", "singlefemalelead" to "Female lead", "strongfl" to "Strong female lead",
            "poortorich" to "Poor to rich", "royalfamily" to "Royal family", "videogame" to "Video game", "onlinegame" to "Online game",
            "lightnovel" to "Light novel", "noharem" to "No harem", "r18" to "R18", "litrpg" to "LitRPG", "bl" to "BL", "gl" to "GL",
            "ceo" to "CEO", "hiddenidentities" to "Hidden identities", "arrangedmarriage" to "Arranged marriage",
            "enemiestolovers" to "Enemies to lovers", "powerfulcouple" to "Powerful couple", "fatedlove" to "Fated love"
        )
        private val RAW = READABLE.entries.associate { SourceTags.key(it.value) to it.key }
    }
}
