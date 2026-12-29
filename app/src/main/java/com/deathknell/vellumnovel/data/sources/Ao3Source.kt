package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import org.jsoup.Jsoup
import java.io.IOException
import java.net.URLEncoder

/**
 * Archive of Our Own (AO3) — 300k+ Original Works + free web fiction with rich tags,
 * content warnings, stats (hits/kudos/bookmarks/words), reader comments & native chapters.
 * Uses verified selectors from LNReader/lnreader-plugins/plugins/english/ao3.ts.
 */
class Ao3Source(
    private val httpClient: ResilientHttpClient
) : NovelSource {

    override val meta = SourceMeta(
        id = "ao3",
        displayName = "AO3 Originals",
        shortName = "AO3",
        badge = "AO3",
        description = "Free Original Works & long-form web fiction with rich tags, warnings, stats & reader comments.",
        supportsAudio = false,
        supportsSearch = true,
        healthCheckUrl = "$MAIN_URL/works/search?work_search[fandom_names]=Original+Work",
        accentColorHex = 0xFFE05252L,
        iconLabel = "AO3",
        orderBys = listOf(
            SourceFilterOption("Most Kudos", "kudos_count"),
            SourceFilterOption("Recently Updated", "revised_at"),
            SourceFilterOption("Most Bookmarks", "bookmarks_count"),
            SourceFilterOption("Most Hits", "hits"),
            SourceFilterOption("Most Words", "word_count")
        ),
        genreTags = listOf(
            SourceFilterOption("Original Work", "Original Work"),
            SourceFilterOption("Fantasy", "Fantasy"),
            SourceFilterOption("LitRPG", "LitRPG"),
            SourceFilterOption("Isekai", "Isekai"),
            SourceFilterOption("Sci-Fi", "Science Fiction"),
            SourceFilterOption("Action/Adventure", "Action/Adventure"),
            SourceFilterOption("Progression", "Progression"),
            SourceFilterOption("Magic", "Magic"),
            SourceFilterOption("Mystery", "Mystery"),
            SourceFilterOption("Romance", "Romance"),
            SourceFilterOption("Horror", "Horror"),
            SourceFilterOption("Completed Only", "__COMPLETE__")
        ),
        supportsReviews = true,
        webUrl = MAIN_URL
    )

    private val ao3Headers = mapOf("Cookie" to "view_adult=true", "Referer" to MAIN_URL)

    override suspend fun browse(page: Int): List<NovelEntity> = browseFiltered(page, "kudos_count", "Original Work")

    override suspend fun browseFiltered(page: Int, orderBy: String?, tag: String?): List<NovelEntity> {
        val sortCol = orderBy?.takeIf { it.isNotBlank() } ?: "kudos_count"
        val url = buildString {
            append("$MAIN_URL/works/search?commit=Search&page=${page.coerceAtLeast(1)}")
            append("&work_search%5Blanguage_id%5D=en")
            append("&work_search%5Bsort_column%5D=").append(URLEncoder.encode(sortCol, "UTF-8"))
            append("&work_search%5Bsort_direction%5D=desc")
            append("&work_search%5Bfandom_names%5D=Original+Work")
            when {
                tag == "__COMPLETE__" -> append("&work_search%5Bcomplete%5D=T")
                !tag.isNullOrBlank() && tag != "Original Work" -> {
                    append("&work_search%5Bfreeform_names%5D=").append(URLEncoder.encode(tag, "UTF-8"))
                }
            }
        }
        val html = httpClient.getString(url, meta.id, meta.displayName, headers = ao3Headers)
        return parseWorkCardsHtml(html)
    }

    override suspend fun search(query: String, page: Int): List<NovelEntity> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return browse(page)

        val directId = WORK_ID_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
        if (directId != null && trimmed.contains("archiveofourown.org", ignoreCase = true)) {
            val stub = NovelEntity(
                id = "ao3_$directId",
                sourceId = meta.id,
                externalId = directId,
                title = "AO3 Work #$directId",
                sourceUrl = "$MAIN_URL/works/$directId",
                status = "Ongoing"
            )
            return listOf(loadDetails(stub).novel)
        }

        val url = buildString {
            append("$MAIN_URL/works/search?commit=Search&page=${page.coerceAtLeast(1)}")
            append("&work_search%5Blanguage_id%5D=en")
            append("&work_search%5Bquery%5D=").append(URLEncoder.encode(trimmed, "UTF-8"))
            append("&work_search%5Bsort_column%5D=kudos_count&work_search%5Bsort_direction%5D=desc")
        }
        val html = httpClient.getString(url, meta.id, meta.displayName, headers = ao3Headers)
        return parseWorkCardsHtml(html)
    }

    override suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails {
        val workId = novel.externalId.ifBlank { WORK_ID_REGEX.find(novel.sourceUrl)?.groupValues?.getOrNull(1).orEmpty() }
        val workUrl = "$MAIN_URL/works/$workId?view_adult=true"
        val navUrl = "$MAIN_URL/works/$workId/navigate?view_adult=true"

        val workHtml = httpClient.getString(workUrl, meta.id, meta.displayName, headers = ao3Headers)
        checkAo3PageOk(workHtml)
        val navHtml = runCatching {
            httpClient.getString(navUrl, meta.id, meta.displayName, headers = ao3Headers)
        }.getOrNull()

        val doc = Jsoup.parse(workHtml, MAIN_URL)
        val title = doc.selectFirst("h2.title")?.text()?.trim()?.takeIf { it.isNotBlank() } ?: novel.title
        val byline = doc.selectFirst(".byline")
        val authors = byline?.select("a[rel=author]")?.map { it.text().trim() }?.filter { it.isNotBlank() }.orEmpty()
        val author = authors.joinToString(", ").ifBlank { byline?.text()?.trim().orEmpty() }.ifBlank { "Anonymous" }

        val summaryEl = doc.selectFirst(".summary blockquote.userstuff")
        val synopsis = summaryEl?.let { el ->
            el.select("br").append("\\n")
            el.text().replace("\\n", "\n").trim()
        }?.takeIf { it.isNotBlank() } ?: novel.synopsis

        val warnings = doc.select("dd.warning.tags li a.tag").map { it.text().trim() }
            .filter { it.isNotBlank() && !it.equals("No Archive Warnings Apply", ignoreCase = true) }
        val fandoms = doc.select("dd.fandom.tags li a.tag").map { it.text().trim() }.filter { it.isNotBlank() }
        val freeforms = doc.select("dd.freeform.tags li a.tag").map { it.text().trim() }.filter { it.isNotBlank() }
        val categories = doc.select("dd.category.tags li a.tag").map { it.text().trim() }.filter { it.isNotBlank() }
        val tags = (fandoms + categories + freeforms).distinct().take(18)

        val statusDt = doc.selectFirst("dl.stats dt.status")?.text().orEmpty()
        val status = if (statusDt.contains("Updated", ignoreCase = true)) "Ongoing" else "Completed"

        val hits = doc.selectFirst("dl.stats dd.hits")?.text()?.replace(",", "")?.toLongOrNull() ?: 0L
        val kudos = doc.selectFirst("dl.stats dd.kudos")?.text()?.replace(",", "")?.toLongOrNull() ?: 0L
        val bookmarks = doc.selectFirst("dl.stats dd.bookmarks")?.text()?.replace(",", "")?.toLongOrNull() ?: 0L
        val words = doc.selectFirst("dl.stats dd.words")?.text()?.replace(",", "")?.toLongOrNull() ?: 0L

        val chapters = if (!navHtml.isNullOrBlank()) {
            parseNavigateChaptersHtml(navHtml)
        } else emptyList()
        val finalChapters = chapters.ifEmpty {
            listOf(RemoteChapterRef(index = 0, title = title, sourceUrl = "$MAIN_URL/works/$workId?view_adult=true"))
        }

        val rating = if (hits > 50 && kudos > 0) {
            (4.0f + ((kudos.toFloat() / hits.toFloat()) * 9f)).coerceIn(3.8f, 4.95f)
        } else novel.rating

        val updated = novel.copy(
            id = "ao3_$workId",
            externalId = workId,
            title = title,
            author = author,
            synopsis = synopsis,
            tagsCsv = tags.joinToString(","),
            status = status,
            totalChapters = finalChapters.size,
            sourceUrl = "$MAIN_URL/works/$workId",
            rating = rating
        )

        return RemoteNovelDetails(
            novel = updated,
            chapters = finalChapters,
            richStats = NovelRichStats(
                views = hits,
                followers = bookmarks,
                favorites = kudos,
                wordCount = words,
                contentWarnings = warnings
            )
        )
    }

    override suspend fun loadReviews(novel: NovelEntity, page: Int): List<NovelReview> {
        val workId = novel.externalId.ifBlank { WORK_ID_REGEX.find(novel.sourceUrl)?.groupValues?.getOrNull(1).orEmpty() }
        val url = "$MAIN_URL/works/$workId?show_comments=true&view_adult=true&page=${page.coerceAtLeast(1)}#comments"
        val html = httpClient.getString(url, meta.id, meta.displayName, headers = ao3Headers)
        val doc = Jsoup.parse(html, MAIN_URL)
        return doc.select("ol.thread li.comment").take(30).mapIndexedNotNull { idx, li ->
            val body = li.selectFirst("blockquote.userstuff")?.text()?.trim()?.takeIf { it.isNotBlank() } ?: return@mapIndexedNotNull null
            val author = li.selectFirst("h4.heading a")?.text()?.trim() ?: "Reader"
            val date = li.selectFirst("span.posted.datetime")?.text()?.trim().orEmpty()
            NovelReview(
                id = li.id().ifBlank { "ao3_c_$idx" },
                author = author,
                body = body,
                dateText = date
            )
        }
    }

    override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String {
        val base = if (chapter.sourceUrl.startsWith("http")) chapter.sourceUrl else "$MAIN_URL/${chapter.sourceUrl.trimStart('/')}"
        val url = if (base.contains("view_adult=true")) base else "$base${if (base.contains("?")) "&" else "?"}view_adult=true"
        val html = httpClient.getString(url, meta.id, meta.displayName, headers = ao3Headers)
        checkAo3PageOk(html)
        return parseChapterHtml(html)
    }

    internal fun parseWorkCardsHtml(html: String): List<NovelEntity> {
        val doc = Jsoup.parse(html, MAIN_URL)
        return doc.select("li.work.blurb").mapNotNull { li ->
            val titleLink = li.selectFirst("h4.heading a[href^='/works/']") ?: return@mapNotNull null
            val href = titleLink.attr("href").trim()
            val workId = WORK_ID_REGEX.find(href)?.groupValues?.getOrNull(1) ?: return@mapNotNull null
            val title = titleLink.text().trim().takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val author = li.select("h4.heading a[rel=author]").joinToString(", ") { it.text().trim() }
                .ifBlank { "Anonymous" }
            val synopsis = li.selectFirst("blockquote.summary")?.text()?.trim().orEmpty()
            val freeforms = li.select("ul.tags li.freeforms a.tag").map { it.text().trim() }
            val fandoms = li.select("h5.fandoms a.tag").map { it.text().trim() }
            val tags = (fandoms + freeforms).distinct().take(8)
            val chText = li.selectFirst("dl.stats dd.chapters")?.text()?.trim().orEmpty()
            val currentCh = chText.substringBefore('/').replace(",", "").toIntOrNull() ?: 1
            val totalStr = chText.substringAfter('/', "?")
            val status = if (totalStr != "?" && totalStr.toIntOrNull() == currentCh) "Completed" else "Ongoing"
            val hits = li.selectFirst("dl.stats dd.hits")?.text()?.replace(",", "")?.toLongOrNull() ?: 0L
            val kudos = li.selectFirst("dl.stats dd.kudos")?.text()?.replace(",", "")?.toLongOrNull() ?: 0L
            val rating = if (hits > 50 && kudos > 0) {
                (4.0f + ((kudos.toFloat() / hits.toFloat()) * 9f)).coerceIn(3.8f, 4.95f)
            } else 0f

            NovelEntity(
                id = "ao3_$workId",
                sourceId = meta.id,
                externalId = workId,
                title = title,
                author = author,
                synopsis = synopsis,
                tagsCsv = tags.joinToString(","),
                status = status,
                totalChapters = currentCh,
                sourceUrl = "$MAIN_URL/works/$workId",
                rating = rating
            )
        }
    }

    internal fun parseNavigateChaptersHtml(html: String): List<RemoteChapterRef> {
        val doc = Jsoup.parse(html, MAIN_URL)
        return doc.select("ol.index li").mapIndexedNotNull { idx, li ->
            val a = li.selectFirst("a[href]") ?: return@mapIndexedNotNull null
            val href = a.attr("href").trim().takeIf { it.isNotBlank() } ?: return@mapIndexedNotNull null
            val absUrl = if (href.startsWith("http")) href else "$MAIN_URL/${href.trimStart('/')}"
            val name = a.text().trim().ifBlank { "Chapter ${idx + 1}" }
            RemoteChapterRef(index = idx, title = name, sourceUrl = absUrl)
        }
    }

    internal fun parseChapterHtml(html: String): String {
        val doc = Jsoup.parse(html, MAIN_URL)
        doc.select("h3.landmark.heading#work, .actions, ul.chapter.navigation").remove()
        val content = doc.selectFirst("div#chapters div.userstuff, div#chapters > div, div#chapters")
            ?: return WebArticleExtractor.extract(html, MAIN_URL)
        content.select("h3.landmark").remove()
        return content.html()
    }

    private fun checkAo3PageOk(html: String) {
        if (html.contains("Retry later", ignoreCase = true) && !html.contains("id=\"chapters\"")) {
            throw IOException("AO3 is temporarily rate-limiting requests. Wait a moment and retry.")
        }
        if (!html.contains("id=\"chapters\"") && html.contains("restricted=true", ignoreCase = true)) {
            throw IOException("This AO3 work requires an account login. Tap Open Web to view it.")
        }
    }

    companion object {
        const val MAIN_URL = "https://archiveofourown.org"
        val WORK_ID_REGEX = Regex("/works/(\\d+)")
    }
}
