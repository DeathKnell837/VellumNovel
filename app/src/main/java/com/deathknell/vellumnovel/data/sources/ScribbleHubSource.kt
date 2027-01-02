package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.BrowserCheckRequiredException
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import java.net.URLEncoder

class ScribbleHubSource(
    private val httpClient: ResilientHttpClient
) : NovelSource {

    override val meta = SourceMeta(
        id = "scribblehub",
        displayName = "Scribble Hub",
        shortName = "Scribble Hub",
        badge = "SH",
        description = "Free original web novels, many tags",
        healthCheckUrl = "$MAIN_URL/series-ranking/",
        accentColorHex = 0xFF4A9EFFL,
        iconLabel = "SH",
        supportsReviews = true,
        webUrl = MAIN_URL,
        orderBys = listOf(
            SourceFilterOption("Rising", "rising"),
            SourceFilterOption("Most popular", "popular"),
            SourceFilterOption("Best rated", "best_rated"),
            SourceFilterOption("Just updated", "latest"),
            SourceFilterOption("Finished", "completed")
        ),
        genreTags = listOf(SourceFilterOption("All", "")) +
            SourceTags.Vocabulary.parse(SiteTagLists.SCRIBBLE_HUB_GENRES)
                .map { (name, id) -> SourceFilterOption(if (name == "Sci-fi") "Sci-Fi" else name, id) }
    )

    private val genres = SourceTags.Vocabulary(SourceTags.Vocabulary.parse(SiteTagLists.SCRIBBLE_HUB_GENRES))
    private val tags = SourceTags.Vocabulary(SourceTags.Vocabulary.parse(SiteTagLists.SCRIBBLE_HUB_TAGS))
    private val turns = TurnTaker<String>()

    override suspend fun browse(page: Int): List<NovelEntity> = browseFiltered(page, "popular", null)

    override suspend fun latest(): List<NovelEntity> = browseFiltered(1, "latest", null)

    override suspend fun browseFiltered(page: Int, orderBy: String?, tag: String?): List<NovelEntity> {
        val genre = if (tag.isNullOrBlank()) "" else "&gi=$tag&mgi=and"
        val url = when {
            orderBy == "completed" -> "$FINDER$genre&cp=completed&mnnrt=$ENOUGH_RATINGS&sort=ratings&order=desc"
            orderBy == "best_rated" -> "$FINDER$genre&mnnrt=$ENOUGH_RATINGS&sort=ratings&order=desc"
            orderBy == "latest" -> "$FINDER$genre&sort=lastchpdate&order=desc"
            genre.isNotEmpty() -> "$FINDER$genre&sort=${if (orderBy == "rising") "frequency" else "pageviews"}&order=desc"
            orderBy == "rising" -> "$MAIN_URL/series-ranking/?sort=5&order=4"
            else -> "$MAIN_URL/series-ranking/?sort=1&order=4"
        }
        return parseSeriesCardsHtml(page("$url&pg=${page.coerceAtLeast(1)}"))
    }

    override suspend fun search(query: String, page: Int): List<NovelEntity> {
        val pasted = LINK_ID_REGEX.find(query)?.groupValues?.get(1)
        if (pasted != null) return if (page <= 1) listOf(loadDetails(stub(pasted)).novel) else emptyList()
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        return parseSeriesCardsHtml(page("$FINDER&sh=$q&sort=pageviews&order=desc&pg=${page.coerceAtLeast(1)}"))
    }

    override suspend fun discover(query: DiscoverQuery): DiscoverPage {
        val applied = mutableSetOf<String>()
        val base = StringBuilder(FINDER)
        if (query.completedOnly) {
            base.append("&cp=completed")
            applied += "completed"
        }
        if (query.minChapters > 0) {
            base.append("&mnc=${query.minChapters}")
            applied += "minChapters"
        }
        val noGenres = query.withoutTags.flatMap { genres.find(it) }.distinct()
        val noTags = query.withoutTags.flatMap { tags.find(it) }.distinct()
        if (noGenres.isNotEmpty()) base.append("&ge=${noGenres.joinToString(",")}")
        if (noTags.isNotEmpty()) base.append("&tge=${noTags.joinToString(",")}")
        if (query.withoutTags.isNotEmpty() && query.withoutTags.all { genres.find(it).isNotEmpty() || tags.find(it).isNotEmpty() }) {
            applied += "withoutTags"
        }
        base.append(
            when (query.sort) {
                DiscoverSort.POPULAR -> "&sort=pageviews&order=desc"
                DiscoverSort.TOP_RATED -> "&mnnrt=$ENOUGH_RATINGS&sort=ratings&order=desc"
                DiscoverSort.NEWEST -> "&sort=dateadded&order=desc"
            }
        )
        // The site wants a genre and a tag to match both at once, so the two take turns.
        val wantGenres = query.anyTags.flatMap { genres.find(it) }.distinct() - noGenres.toSet()
        val wantTags = query.anyTags.flatMap { tags.find(it) }.distinct() - noTags.toSet()
        val groups = listOfNotNull(
            wantTags.takeIf { it.isNotEmpty() }?.let { "&tgi=${it.joinToString(",")}&mtgi=or" },
            wantGenres.takeIf { it.isNotEmpty() }?.let { "&gi=${it.joinToString(",")}&mgi=or" }
        )
        if (groups.isNotEmpty()) applied += "tags"

        val key = query.copy(page = 0)
        if (query.page <= 1) turns.restart(key)
        val options = groups.ifEmpty { listOf("") }
        repeat(options.size) {
            val (group, sitePage) = turns.turn(key, options, query.page) ?: return DiscoverPage(emptyList(), applied, hasMore = false)
            val found = parseSeriesCardsHtml(page("$base$group&pg=$sitePage"))
            if (found.isNotEmpty()) return DiscoverPage(found, applied, hasMore = true)
            turns.ranOut(key, query.page)
        }
        return DiscoverPage(emptyList(), applied, hasMore = false)
    }

    override fun isMature(novel: NovelEntity): Boolean? =
        if (novel.sourceId == meta.id && novel.tags.any(::isMatureWord)) true else null

    override suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails {
        val url = novel.sourceUrl.takeIf { it.startsWith("http") } ?: "$MAIN_URL/series/${novel.externalId}/-/"
        val html = page(url)
        val doc = Jsoup.parse(html, MAIN_URL)
        val (enriched, stats) = parseSeriesDetail(doc, novel.copy(sourceUrl = url))
        if (doc.selectFirst("div.fic_title") == null) {
            throw PlainException("Scribble Hub sent a page the app can't read. Open the site to look at this novel there.")
        }
        val chapters = loadChapterList(doc, enriched, url)
        return RemoteNovelDetails(
            novel = enriched.copy(totalChapters = chapters.size.takeIf { it > 0 } ?: enriched.totalChapters),
            chapters = chapters,
            richStats = stats,
            mature = enriched.tags.any(::isMatureWord) || stats.contentWarnings.any { it.equals("Sexual Content", true) }
        )
    }

    /** The novel page only shows the newest 15 chapters. The rest comes from the list the site's own buttons load. */
    private suspend fun loadChapterList(doc: Document, novel: NovelEntity, url: String): List<RemoteChapterRef> {
        val onPage = parseToc(doc)
        val lastPage = doc.select("#pagination-mesh-toc a[href*=toc=]")
            .mapNotNull { TOC_PAGE_REGEX.find(it.attr("href"))?.groupValues?.get(1)?.toIntOrNull() }.maxOrNull() ?: 1
        if (lastPage <= 1) return onPage

        var error: IOException? = null
        val all = try {
            parseTocHtml(
                httpClient.postForm(
                    url = "$MAIN_URL/wp-admin/admin-ajax.php",
                    formFields = mapOf("action" to "wi_getreleases_pagination", "pagenum" to "-1", "mypostid" to novel.externalId),
                    sourceId = meta.id,
                    sourceDisplayName = meta.displayName,
                    headers = mapOf("X-Requested-With" to "XMLHttpRequest", "Referer" to url, "Origin" to MAIN_URL),
                    checkUrl = url
                )
            )
        } catch (e: BrowserCheckRequiredException) {
            throw e
        } catch (e: IOException) {
            error = e
            emptyList()
        }
        if (all.size > onPage.size) return all

        // Page by page. A half list would put every chapter at the wrong number, so any gap stops it.
        if (lastPage > MAX_TOC_PAGES) {
            throw error ?: PlainException("The chapter list didn't load completely. Try again in a moment.")
        }
        val refs = LinkedHashMap<String, Pair<Int, RemoteChapterRef>>()
        fun add(d: Document) = tocRows(d).forEach { (order, ref) -> refs[ref.sourceUrl] = order to ref }
        add(doc)
        val clean = url.substringBefore('?').substringBefore('#')
        for (p in 2..lastPage) add(Jsoup.parse(page("$clean?toc=$p"), MAIN_URL))
        return inOrder(refs.values.toList())
    }

    override suspend fun loadReviews(novel: NovelEntity, page: Int): List<NovelReview> {
        val base = novel.sourceUrl.takeIf { it.startsWith("http") } ?: "$MAIN_URL/series/${novel.externalId}/-/"
        val clean = base.substringBefore('?').substringBefore('#')
        val html = page(if (page <= 1) clean else "$clean?pg=$page")
        return parseReviewsHtml(html)
    }

    override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String =
        parseChapterHtml(page(chapter.sourceUrl))

    private suspend fun page(url: String): String = httpClient.getString(url, meta.id, meta.displayName)

    private fun stub(id: String) = NovelEntity(
        id = "sh_$id", sourceId = meta.id, externalId = id, title = "Scribble Hub novel",
        status = "Ongoing", sourceUrl = "$MAIN_URL/series/$id/-/"
    )

    fun parseSeriesCardsHtml(html: String): List<NovelEntity> {
        val doc = Jsoup.parse(html, MAIN_URL)
        return doc.select("div.search_main_box").mapNotNull { box ->
            val link = box.selectFirst("div.search_title > a") ?: return@mapNotNull null
            val href = link.absUrl("href")
            val id = SERIES_ID_REGEX.find(href)?.groupValues?.get(1) ?: return@mapNotNull null
            val title = link.text().trim().ifBlank { return@mapNotNull null }
            val stats = box.select(".nl_stat")
            val labels = box.select(".search_genre a, a.fic_genre").map { it.text().trim() }.filter { it.isNotEmpty() }.distinct()
            NovelEntity(
                id = "sh_$id",
                sourceId = meta.id,
                externalId = id,
                title = title,
                author = box.selectFirst(".a_un_st, [title=Author] a")?.text()?.trim().takeUnless { it.isNullOrBlank() } ?: "Unknown Author",
                synopsis = cardSynopsis(box),
                coverUrl = imageOf(box.selectFirst("div.search_img img")),
                tagsCsv = labels.filterNot { it.equals("Completed", true) }.take(12).joinToString(","),
                status = if (labels.any { it.equals("Completed", true) }) "Completed" else "Ongoing",
                totalChapters = stats.firstOrNull { it.text().trim().endsWith("Chapters", true) || it.text().startsWith("Chapters", true) }
                    ?.let { parseCompactCount(it.text()).toInt() } ?: 0,
                rating = RATING_REGEX.find(box.selectFirst(".search_ratings")?.text().orEmpty())?.groupValues?.get(1)?.toFloatOrNull()
                    ?.coerceIn(0f, 5f) ?: 0f,
                sourceUrl = href
            )
        }
    }

    private fun cardSynopsis(box: Element): String {
        val body = box.selectFirst("div.search_body")?.clone() ?: return ""
        body.select(".search_title, .search_stats, .search_genre, .morelink, .dots, script, style").remove()
        return body.text().replace(Regex("more\\s*>>.*$", RegexOption.IGNORE_CASE), "").trim()
    }

    fun parseSeriesDetailHtml(html: String, baseNovel: NovelEntity): Pair<NovelEntity, NovelRichStats> =
        parseSeriesDetail(Jsoup.parse(html, MAIN_URL), baseNovel)

    private fun parseSeriesDetail(doc: Document, base: NovelEntity): Pair<NovelEntity, NovelRichStats> {
        fun text(selector: String) = doc.selectFirst(selector)?.text()?.trim().orEmpty()
        val synopsis = doc.selectFirst("div.wi_fic_desc")?.let(::textWithBreaks).orEmpty()
        val genreNames = doc.select("span.wi_fic_genre a.fic_genre").map { it.text().trim() }
        val tagNames = doc.select("span.wi_fic_showtags a.stag").map { it.text().trim() }
        val ratingText = doc.selectFirst("span#ratefic_user")?.text().orEmpty()
        val counts = doc.select("span.st_item").associate { item ->
            item.text().substringAfterLast(' ').lowercase() to parseCompactCount(item.text())
        }
        val status = normalizeStatus(doc.selectFirst("i.status")?.closest("li")?.text())
        val similar = doc.select("div.wi_fic_similar a, ul.widget_fic_similar li a, .seriesreco a").mapNotNull { a ->
            val href = a.absUrl("href")
            val sid = SERIES_ID_REGEX.find(href)?.groupValues?.get(1) ?: return@mapNotNull null
            val name = a.text().trim()
            if (sid == base.externalId || name.isBlank()) return@mapNotNull null
            NovelEntity(
                id = "sh_$sid", sourceId = meta.id, externalId = sid, title = name,
                coverUrl = imageOf(a.selectFirst("img")), status = "Ongoing", sourceUrl = href
            )
        }.distinctBy { it.id }.take(12)

        val novel = base.copy(
            title = text("div.fic_title").ifBlank { base.title },
            author = text("span.auth_name_fic").ifBlank { base.author },
            synopsis = synopsis.ifBlank { base.synopsis },
            coverUrl = imageOf(doc.selectFirst("div.fic_image img")) ?: base.coverUrl,
            tagsCsv = (genreNames + tagNames).filter { it.isNotBlank() }.distinct().take(40).joinToString(",").ifBlank { base.tagsCsv },
            rating = RATING_REGEX.find(ratingText)?.groupValues?.get(1)?.toFloatOrNull()?.coerceIn(0f, 5f) ?: base.rating,
            status = status.ifBlank { normalizeStatus(base.status).ifBlank { "Ongoing" } },
            totalChapters = counts["chapters"]?.toInt() ?: base.totalChapters
        )
        val stats = NovelRichStats(
            views = counts["views"] ?: 0L,
            followers = counts["readers"] ?: 0L,
            favorites = counts["favorites"] ?: 0L,
            ratingCount = RATING_COUNT_REGEX.find(ratingText.replace(",", ""))?.groupValues?.get(1)?.toIntOrNull() ?: 0,
            contentWarnings = doc.select("li.mature_contains").map { it.text().trim() }.filter { it.isNotEmpty() }.distinct(),
            similarNovels = similar
        )
        return novel to stats
    }

    fun parseTocHtml(html: String): List<RemoteChapterRef> = parseToc(Jsoup.parse(html, MAIN_URL))

    private fun parseToc(doc: Document): List<RemoteChapterRef> = inOrder(tocRows(doc))

    private fun tocRows(doc: Document): List<Pair<Int, RemoteChapterRef>> =
        doc.select(".toc_w").ifEmpty { doc.select("ol.toc_ol > li") }.mapNotNull { row ->
            val a = row.selectFirst("a.toc_a") ?: row.selectFirst("a[href]") ?: return@mapNotNull null
            val href = a.absUrl("href").ifBlank { return@mapNotNull null }
            (row.attr("order").toIntOrNull() ?: -1) to RemoteChapterRef(
                0, a.text().trim(), href, postedAt = row.selectFirst(".fic_date_pub")?.let { PostedDates.read(it.attr("title").ifBlank { it.text() }) } ?: 0L
            )
        }.distinctBy { it.second.sourceUrl }

    /** The site lists newest first, and gives most rows their number in the story. */
    private fun inOrder(rows: List<Pair<Int, RemoteChapterRef>>): List<RemoteChapterRef> {
        val sorted = if (rows.all { it.first >= 0 }) rows.sortedBy { it.first } else rows.reversed()
        return sorted.mapIndexed { i, (_, ref) -> ref.copy(index = i, title = ref.title.ifBlank { "Chapter ${i + 1}" }) }
    }

    fun parseReviewsHtml(html: String): List<NovelReview> {
        val doc = Jsoup.parse(html, MAIN_URL)
        return doc.select("div.w-comments-item").mapNotNull { el ->
            val bodyEl = el.selectFirst("div.w-comments-item-text")?.clone() ?: return@mapNotNull null
            bodyEl.select(".read-more-review").remove()
            val spoiler = bodyEl.select(".sp-wrap, .sp-body, .spoiler").isNotEmpty()
            val body = textWithBreaks(bodyEl)
            if (body.length < 3) return@mapNotNull null
            val stars = el.select("i.userreview").fold(0f) { sum, star ->
                sum + when {
                    star.hasClass("fa-star") -> 1f
                    star.hasClass("fa-star-half-o") -> 0.5f
                    else -> 0f
                }
            }
            NovelReview(
                id = el.id().ifBlank { "sh_${body.hashCode()}" },
                author = el.selectFirst("a#revname, [class^=revname]")?.text()?.trim().takeUnless { it.isNullOrBlank() } ?: "Reader",
                rating5 = stars.coerceIn(0f, 5f),
                body = body,
                dateText = el.selectFirst(".pro_item_al a, .pro_item_al")?.text()?.trim().orEmpty(),
                containsSpoilers = spoiler
            )
        }
    }

    fun parseChapterHtml(html: String): String {
        val doc = Jsoup.parse(html, MAIN_URL)
        val body = doc.selectFirst("div#chp_raw, div.chp_raw") ?: doc.selectFirst("div#chp_contents") ?: return ""
        val notes = body.select("div.wi_authornotes").ifEmpty { doc.select("div.wi_authornotes") }
        val noteHtml = notes.joinToString("\n") { (it.selectFirst(".wi_authornotes_body") ?: it).html() }.trim()
        notes.remove()
        body.select("script, style, .chp_nav, .modern-footnotes-footnote__note").remove()
        return buildString {
            append(body.html())
            if (noteHtml.isNotBlank()) append("<hr/><p><strong>Author's note</strong></p>").append(noteHtml)
        }
    }

    private fun imageOf(img: Element?): String? =
        img?.let { it.absUrl("data-src").ifBlank { it.absUrl("src") } }?.takeIf { it.startsWith("http") }

    private fun parseCompactCount(raw: String): Long {
        val m = COUNT_REGEX.find(raw.replace(",", "")) ?: return 0L
        val base = m.groupValues[1].toDoubleOrNull() ?: return 0L
        return when (m.groupValues[2].lowercase()) {
            "k" -> (base * 1_000).toLong()
            "m" -> (base * 1_000_000).toLong()
            else -> base.toLong()
        }
    }

    companion object {
        const val MAIN_URL = "https://www.scribblehub.com"
        private const val FINDER = "$MAIN_URL/series-finder/?sf=1"

        /** Without this a book with one five-star vote leads every "best rated" list. */
        private const val ENOUGH_RATINGS = 20
        private const val MAX_TOC_PAGES = 60
        private val SERIES_ID_REGEX = Regex("series/(\\d+)")
        private val LINK_ID_REGEX = Regex("scribblehub\\.com/(?:series|read)/(\\d+)", RegexOption.IGNORE_CASE)
        private val TOC_PAGE_REGEX = Regex("[?&]toc=(\\d+)")
        private val RATING_REGEX = Regex("([0-5](?:\\.[0-9]+)?)")
        private val RATING_COUNT_REGEX = Regex("\\((\\d+)")
        private val COUNT_REGEX = Regex("([0-9]+(?:\\.[0-9]+)?)\\s*([KkMm])?")
    }
}

/** Site words that mean the novel is for adults. */
internal fun isMatureWord(tag: String): Boolean = SourceTags.key(tag) in MATURE_WORDS

private val MATURE_WORDS = setOf("mature", "adult", "smut", "r18", "18", "nsfw", "sexualcontent", "sexuality", "erotica", "eroticadult")

/** Text of [el] with its paragraphs and line breaks kept. */
internal fun textWithBreaks(el: Element): String {
    val copy = el.clone()
    copy.select("br").forEach { it.after("\\n") }
    copy.select("p, div, li").forEach { it.prepend("\\n\\n") }
    return copy.text().replace("\\n", "\n").lines().joinToString("\n") { it.trim() }.replace(Regex("\n{3,}"), "\n\n").trim()
}
