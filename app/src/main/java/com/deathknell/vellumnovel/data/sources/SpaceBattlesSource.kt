package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import org.jsoup.Jsoup
import java.net.URLEncoder

/**
 * SpaceBattles (also supports pasted Sufficient Velocity XenForo 2 Threadmark links!) —
 * home to major free Progression Fantasy, LitRPG, superhero & sci-fi web serials.
 */
class SpaceBattlesSource(
    private val httpClient: ResilientHttpClient
) : NovelSource {

    override val meta = SourceMeta(
        id = "spacebattles",
        displayName = "SpaceBattles",
        shortName = "SpaceBattles",
        badge = "SB",
        description = "Progression fantasy, LitRPG, sci-fi & original web serials via XenForo 2 Threadmarks (also supports Sufficient Velocity links).",
        supportsAudio = false,
        supportsSearch = true,
        healthCheckUrl = "$MAIN_URL/forums/original-fiction.48/",
        accentColorHex = 0xFF60A5FAL,
        iconLabel = "SB",
        subtitleTag = "Web Serials",
        orderBys = listOf(
            SourceFilterOption("Latest Updates", "last_post_date"),
            SourceFilterOption("Most Liked", "first_post_reaction_score"),
            SourceFilterOption("Most Replies", "reply_count"),
            SourceFilterOption("Most Views", "view_count")
        ),
        genreTags = listOf(
            SourceFilterOption("Original Fiction", "original-fiction.48"),
            SourceFilterOption("Creative Writing", "creative-writing.18"),
            SourceFilterOption("Quests", "quests.240"),
            SourceFilterOption("All Fiction", "creative-writing.18")
        ),
        supportsReviews = false,
        webUrl = "$MAIN_URL/forums/original-fiction.48/"
    )

    override suspend fun browse(page: Int): List<NovelEntity> = browseFiltered(page, "last_post_date", "original-fiction.48")

    override suspend fun browseFiltered(page: Int, orderBy: String?, tag: String?): List<NovelEntity> {
        val forum = tag?.takeIf { it.isNotBlank() } ?: "original-fiction.48"
        val order = orderBy?.takeIf { it.isNotBlank() } ?: "last_post_date"
        val safePage = page.coerceAtLeast(1)
        val url = if (safePage <= 1) {
            "$MAIN_URL/forums/$forum/?order=$order&direction=desc"
        } else {
            "$MAIN_URL/forums/$forum/page-$safePage?order=$order&direction=desc"
        }
        val html = httpClient.getString(
            url = url,
            sourceId = meta.id,
            sourceDisplayName = meta.displayName,
            headers = mapOf("Referer" to MAIN_URL)
        )
        return parseForumThreadsHtml(html, MAIN_URL)
    }

    override suspend fun search(query: String, page: Int): List<NovelEntity> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return browse(page)

        val threadId = THREAD_ID_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
        if (threadId != null && (trimmed.contains("spacebattles.com", ignoreCase = true) || trimmed.contains("sufficientvelocity.com", ignoreCase = true))) {
            val base = if (trimmed.contains("sufficientvelocity.com", ignoreCase = true)) SV_URL else MAIN_URL
            val stub = NovelEntity(
                id = "sb_$threadId",
                sourceId = meta.id,
                externalId = threadId,
                title = "Thread #$threadId",
                sourceUrl = "$base/threads/$threadId/",
                status = "Ongoing"
            )
            return listOf(loadDetails(stub).novel)
        }

        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val url = "$MAIN_URL/search/search?keywords=$encoded&c[title_only]=1&c[nodes][0]=18&c[nodes][1]=48&o=relevance"
        val html = httpClient.getString(
            url = url,
            sourceId = meta.id,
            sourceDisplayName = meta.displayName,
            headers = mapOf("Referer" to MAIN_URL)
        )
        return parseSearchHtml(html, MAIN_URL)
    }

    override suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails {
        val baseHost = if (novel.sourceUrl.contains("sufficientvelocity.com", ignoreCase = true)) SV_URL else MAIN_URL
        val threadId = novel.externalId.ifBlank { THREAD_ID_REGEX.find(novel.sourceUrl)?.groupValues?.getOrNull(1).orEmpty() }
        val threadmarksUrl = "$baseHost/threads/$threadId/threadmarks"

        val html = httpClient.getString(
            url = threadmarksUrl,
            sourceId = meta.id,
            sourceDisplayName = meta.displayName,
            headers = mapOf("Referer" to baseHost)
        )
        val doc = Jsoup.parse(html, baseHost)

        val title = doc.selectFirst("h1.p-title-value")?.text()
            ?.replace(Regex("^(?:Threadmarks for|Complete|Ongoing|Original Fiction)\\s*:?\\s*", RegexOption.IGNORE_CASE), "")
            ?.trim()
            ?.takeIf { it.isNotBlank() } ?: novel.title

        val author = doc.selectFirst(".p-description a.username, a.username")?.text()?.trim()
            ?.takeIf { it.isNotBlank() } ?: novel.author

        val synopsis = doc.selectFirst(".threadmarkHeader-description, .bbWrapper")?.text()?.trim()?.take(600)
            ?.takeIf { it.isNotBlank() } ?: novel.synopsis

        val statusText = doc.selectFirst("dl.pairs:contains(Status) dd, .threadmarkListingHeader-stats")?.text().orEmpty()
        val status = if (statusText.contains("Complete", ignoreCase = true)) "Completed" else "Ongoing"

        val chapters = parseThreadmarksHtml(html, baseHost)
        val wordText = doc.selectFirst("dl.pairs:contains(Words) dd")?.text().orEmpty()
        val words = parseWordCount(wordText)

        val updated = novel.copy(
            id = "sb_$threadId",
            externalId = threadId,
            title = title,
            author = author.ifBlank { "SpaceBattles Author" },
            synopsis = synopsis,
            status = status,
            totalChapters = chapters.size,
            sourceUrl = "$baseHost/threads/$threadId/"
        )

        return RemoteNovelDetails(
            novel = updated,
            chapters = chapters,
            richStats = NovelRichStats(wordCount = words)
        )
    }

    override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String {
        val baseHost = if (chapter.sourceUrl.contains("sufficientvelocity.com", ignoreCase = true)) SV_URL else MAIN_URL
        val url = if (chapter.sourceUrl.startsWith("http")) chapter.sourceUrl else "$baseHost/${chapter.sourceUrl.trimStart('/')}"
        val postId = POST_ID_REGEX.find(url)?.groupValues?.getOrNull(1)
        val html = httpClient.getString(
            url = url,
            sourceId = meta.id,
            sourceDisplayName = meta.displayName,
            headers = mapOf("Referer" to baseHost)
        )
        return parsePostBodyHtml(html, postId)
    }

    internal fun parseForumThreadsHtml(html: String, baseHost: String = MAIN_URL): List<NovelEntity> {
        val doc = Jsoup.parse(html, baseHost)
        return doc.select(".structItem--thread").mapNotNull { row ->
            val titleEl = row.selectFirst(".structItem-title a[href*='/threads/']") ?: return@mapNotNull null
            val href = titleEl.attr("href").trim()
            val threadId = THREAD_ID_REGEX.find(href)?.groupValues?.getOrNull(1) ?: return@mapNotNull null
            val rawTitle = titleEl.text().trim().takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val author = row.selectFirst(".structItem-minor a.username")?.text()?.trim()
                ?.takeIf { it.isNotBlank() } ?: "SpaceBattles Author"
            val prefixes = row.select(".structItem-title .label").map { it.text().trim() }.filter { it.isNotBlank() }
            val tmText = row.selectFirst(".structItem-threadmark-count, a[href*='threadmarks']")?.text().orEmpty()
            val chapterCount = Regex("(\\d+)").find(tmText)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val status = if (prefixes.any { it.contains("Complete", ignoreCase = true) }) "Completed" else "Ongoing"

            NovelEntity(
                id = "sb_$threadId",
                sourceId = meta.id,
                externalId = threadId,
                title = rawTitle,
                author = author,
                tagsCsv = (prefixes + listOf("Web Serial")).distinct().take(6).joinToString(","),
                status = status,
                totalChapters = chapterCount,
                sourceUrl = "$baseHost/threads/$threadId/"
            )
        }
    }

    internal fun parseSearchHtml(html: String, baseHost: String = MAIN_URL): List<NovelEntity> {
        val doc = Jsoup.parse(html, baseHost)
        return doc.select(".contentRow, .structItem--thread").mapNotNull { row ->
            val a = row.selectFirst(".contentRow-title a[href*='/threads/'], .structItem-title a[href*='/threads/']") ?: return@mapNotNull null
            val href = a.attr("href").trim()
            val threadId = THREAD_ID_REGEX.find(href)?.groupValues?.getOrNull(1) ?: return@mapNotNull null
            val title = a.text().trim().takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val snippet = row.selectFirst(".contentRow-snippet")?.text()?.trim().orEmpty()
            val author = row.selectFirst("a.username")?.text()?.trim().takeUnless { it.isNullOrBlank() } ?: "SpaceBattles Author"
            NovelEntity(
                id = "sb_$threadId",
                sourceId = meta.id,
                externalId = threadId,
                title = title,
                author = author,
                synopsis = snippet,
                status = "Ongoing",
                sourceUrl = "$baseHost/threads/$threadId/"
            )
        }.distinctBy { it.id }
    }

    internal fun parseThreadmarksHtml(html: String, baseHost: String = MAIN_URL): List<RemoteChapterRef> {
        val doc = Jsoup.parse(html, baseHost)
        // Prefer primary Threadmarks section (avoiding Apocrypha/Omake unless absent)
        val links = doc.select(".structItemContainer .structItem--threadmark .structItem-title a[href], .threadmarkListItem a[href*='/post-']")
            .ifEmpty { doc.select("a[href*='/post-']") }
        val seen = mutableSetOf<String>()
        val out = mutableListOf<RemoteChapterRef>()
        for (a in links) {
            val href = a.attr("href").trim()
            if (href.isBlank() || href.contains("/threadmarks")) continue
            val absUrl = if (href.startsWith("http")) href else "$baseHost/${href.trimStart('/')}"
            if (!seen.add(absUrl)) continue
            val title = a.text().replace(Regex("\\s+"), " ").trim().ifBlank { "Chapter ${out.size + 1}" }
            out.add(RemoteChapterRef(index = out.size, title = title, sourceUrl = absUrl))
        }
        return out
    }

    internal fun parsePostBodyHtml(html: String, postId: String? = null): String {
        val doc = Jsoup.parse(html, MAIN_URL)
        val target = if (!postId.isNullOrBlank()) {
            doc.selectFirst("#js-post-$postId article.message-body .bbWrapper, article[data-content='post-$postId'] .bbWrapper")
        } else null
        val body = target ?: doc.selectFirst("article.message-body .bbWrapper")
            ?: return WebArticleExtractor.extract(html, MAIN_URL)
        body.select("script, style, blockquote.bbCodeBlock--quote, .js-selectToQuote").remove()
        return body.html()
    }

    private fun parseWordCount(raw: String): Long {
        if (raw.isBlank()) return 0L
        val m = Regex("([\\d,.]+)\\s*([KkMm])?").find(raw) ?: return 0L
        val n = m.groupValues[1].replace(",", "").toDoubleOrNull() ?: return 0L
        return when (m.groupValues[2].uppercase()) {
            "K" -> (n * 1_000).toLong()
            "M" -> (n * 1_000_000).toLong()
            else -> n.toLong()
        }
    }

    companion object {
        const val MAIN_URL = "https://forums.spacebattles.com"
        const val SV_URL = "https://forums.sufficientvelocity.com"
        val THREAD_ID_REGEX = Regex("/threads/(?:[^/]+\\.)?(\\d+)")
        val POST_ID_REGEX = Regex("post-(\\d+)")
    }
}
