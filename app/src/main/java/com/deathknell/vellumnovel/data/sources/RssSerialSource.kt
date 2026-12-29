package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.CustomFeedEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

class RssSerialSource(
    private val httpClient: ResilientHttpClient,
    private val getFeeds: suspend () -> List<CustomFeedEntity>
) : NovelSource {

    private val feedCache = ConcurrentHashMap<String, Pair<Long, String>>()

    override val meta = SourceMeta(
        id = "rss_serial",
        displayName = "Story feeds",
        shortName = "Story feed",
        badge = "SF",
        description = "Stories you follow by their feed address",
        healthCheckUrl = "",
        accentColorHex = 0xFFBE185DL,
        iconLabel = "SF"
    )

    override suspend fun browse(page: Int): List<NovelEntity> {
        val feeds = getFeeds().filter { it.enabled && it.feedType.equals("RSS", ignoreCase = true) }
        if (page > 1) return emptyList()
        return everyFeed(feeds) { feed ->
            val normalized = normalizeFeedUrl(feed.url)
            val (novel, chapters) = parseSerialFeed(fetchFeedXmlCached(normalized, feed.name), normalized, feed.name)
            listOf(novel.copy(totalChapters = chapters.size))
        }
    }

    override suspend fun search(query: String, page: Int): List<NovelEntity> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return browse(page)
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            val normalized = normalizeFeedUrl(trimmed)
            val xml = fetchFeedXmlCached(normalized, meta.displayName, forceRefresh = true)
            val (novel, chapters) = parseSerialFeed(xml, normalized, SourceNames.of(meta.id))
            return if (chapters.isEmpty()) emptyList() else listOf(novel.copy(totalChapters = chapters.size))
        }
        val q = trimmed.lowercase()
        return browse(page).filter {
            it.title.lowercase().contains(q) || it.synopsis.lowercase().contains(q) || it.tagsCsv.lowercase().contains(q)
        }
    }

    override suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails {
        val feedUrl = normalizeFeedUrl(novel.sourceUrl)
        val xml = fetchFeedXmlCached(feedUrl, meta.displayName, forceRefresh = true)
        val (parsedNovel, chapters) = parseSerialFeed(xml, feedUrl, novel.title)
        return RemoteNovelDetails(
            novel = parsedNovel.copy(
                id = novel.id,
                inLibrary = novel.inLibrary,
                categoryId = novel.categoryId,
                lastReadChapterIndex = novel.lastReadChapterIndex,
                lastReadParagraphIndex = novel.lastReadParagraphIndex,
                lastReadAt = novel.lastReadAt,
                totalChapters = chapters.size
            ),
            chapters = chapters.mapIndexed { idx, pair ->
                RemoteChapterRef(
                    index = idx,
                    title = pair.first,
                    sourceUrl = pair.second
                )
            }
        )
    }

    override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String {
        val feedUrl = normalizeFeedUrl(novel.sourceUrl)
        val xml = runCatching { fetchFeedXmlCached(feedUrl, meta.displayName) }.getOrNull()
        val inlineBody = xml?.let {
            val bodies = extractItemBodies(it)
            val normTarget = normalizeItemLink(chapter.sourceUrl)
            bodies.entries.firstOrNull { (k, _) -> normalizeItemLink(k) == normTarget }?.value
                ?: bodies.entries.firstOrNull { it.key.contains(chapter.title.take(18), ignoreCase = true) }?.value
        }.orEmpty()

        val inlineText = if (inlineBody.isNotBlank()) Jsoup.parse(inlineBody).text().trim() else ""
        val inlineWords = if (inlineText.isEmpty()) 0 else inlineText.split(Regex("\\s+")).size
        val looksTruncated = inlineWords < 220 ||
            TRUNCATION_MARKERS.any { inlineText.contains(it, ignoreCase = true) } ||
            (inlineWords < 600 && inlineText.trimEnd().endsWith("..."))

        if (!looksTruncated && inlineBody.isNotBlank()) return inlineBody

        // Auto-fetch the full linked article when RSS is summary-only or chapter scrolled off a rolling feed
        val articleUrl = chapter.sourceUrl.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        if (articleUrl != null) {
            val extracted = try {
                val pageHtml = httpClient.getString(articleUrl, meta.id, meta.displayName, maxRetries = 1)
                WebArticleExtractor.extract(pageHtml, articleUrl)
            } catch (e: IOException) {
                // The short text from the feed is better than nothing.
                if (inlineBody.isBlank()) throw e
                ""
            }
            if (extracted.isNotBlank()) {
                val extractedWords = Jsoup.parse(extracted).text().trim().split(Regex("\\s+")).size
                if (inlineBody.isBlank() || extractedWords >= maxOf(150, (inlineWords * 1.5).toInt())) {
                    return extracted
                }
            }
        }
        if (inlineBody.isNotBlank()) return inlineBody
        throw PlainException("This chapter is no longer in the feed, and it has no page of its own.")
    }

    private suspend fun fetchFeedXmlCached(url: String, label: String, forceRefresh: Boolean = false): String {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            val cached = feedCache[url]
            if (cached != null && now - cached.first < CACHE_TTL_MS) {
                return cached.second
            }
        }
        val xml = httpClient.getString(url, meta.id, label, maxRetries = 1)
        feedCache[url] = now to xml
        return xml
    }

    fun parseSerialFeed(xml: String, feedUrl: String, fallbackName: String): Pair<NovelEntity, List<Pair<String, String>>> {
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        val isAtom = doc.select("entry").isNotEmpty() && doc.select("item").isEmpty()

        val title = (if (isAtom) doc.selectFirst("feed > title") else doc.selectFirst("channel > title"))
            ?.text()?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackName
        val desc = (if (isAtom) doc.selectFirst("feed > subtitle") else doc.selectFirst("channel > description"))
            ?.text()?.let { Jsoup.parse(it).text().trim() }.orEmpty()
        val cover = doc.selectFirst("channel > image > url")?.text()?.trim()?.takeIf { it.startsWith("http") }
            ?: doc.selectFirst("feed > logo")?.text()?.trim()?.takeIf { it.startsWith("http") }
            ?: doc.selectFirst("media|thumbnail, media\\:thumbnail")?.attr("url")?.trim()?.takeIf { it.startsWith("http") }
        val author = (if (isAtom) {
            doc.selectFirst("feed > author > name")?.text()
                ?: doc.selectFirst("entry > author > name")?.text()
        } else {
            doc.selectFirst("item > dc|creator, item > dc\\:creator")?.text()
                ?: doc.selectFirst("channel > managingEditor")?.text()
                ?: doc.selectFirst("item > author")?.text()
        })?.trim()?.takeIf { it.isNotBlank() }
            ?: "Unknown Author"

        val items = if (isAtom) {
            doc.select("entry").mapIndexed { idx, e ->
                val chTitle = e.selectFirst("title")?.text()?.trim().orEmpty().ifBlank { "Entry ${idx + 1}" }
                val link = e.selectFirst("link[rel=alternate]")?.attr("href")
                    ?: e.selectFirst("link")?.attr("href")
                    ?: e.selectFirst("id")?.text()
                    ?: "$feedUrl#$idx"
                chTitle to link
            }
        } else {
            doc.select("item").mapIndexed { idx, item ->
                val chTitle = item.selectFirst("title")?.text()?.trim().orEmpty().ifBlank { "Chapter ${idx + 1}" }
                val link = item.selectFirst("link")?.text()?.trim()
                    ?: item.selectFirst("guid")?.text()?.trim()
                    ?: "$feedUrl#$idx"
                chTitle to link
            }
        }

        val orderedItems = items.reversed()
        val key = sha1Short(feedUrl)
        val novel = NovelEntity(
            id = "${meta.id}_$key",
            sourceId = meta.id,
            externalId = key,
            title = title,
            author = author,
            synopsis = desc,
            coverUrl = cover,
            tagsCsv = "",
            status = "Ongoing",
            totalChapters = orderedItems.size,
            sourceUrl = feedUrl
        )
        return novel to orderedItems
    }

    fun extractItemBodies(xml: String): Map<String, String> {
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        val map = linkedMapOf<String, String>()
        val rssItems = doc.select("item").reversed()
        for (item in rssItems) {
            val link = item.selectFirst("link")?.text()?.trim()
                ?: item.selectFirst("guid")?.text()?.trim() ?: continue
            val content = item.selectFirst("content|encoded, content\\:encoded")?.text()
                ?: item.selectFirst("description")?.text().orEmpty()
            map[link] = content
        }
        if (map.isEmpty()) {
            for (entry in doc.select("entry").reversed()) {
                val link = entry.selectFirst("link[rel=alternate]")?.attr("href")
                    ?: entry.selectFirst("link")?.attr("href")
                    ?: entry.selectFirst("id")?.text() ?: continue
                val content = entry.selectFirst("content")?.text()
                    ?: entry.selectFirst("summary")?.text().orEmpty()
                map[link] = content
            }
        }
        return map
    }

    private fun normalizeItemLink(url: String): String =
        url.trim().substringBefore('#').trimEnd('/').lowercase()

    companion object {
        private const val CACHE_TTL_MS = 60_000L
        private val TRUNCATION_MARKERS = listOf("[…]", "[...]", "continue reading", "read more", "appeared first on")

        /** Auto-normalizes Royal Road fiction pages to their official syndication RSS URL. */
        fun normalizeFeedUrl(raw: String): String {
            val trimmed = raw.trim()
            val rrMatch = Regex("royalroad\\.com/fiction/(\\d+)", RegexOption.IGNORE_CASE).find(trimmed)
            if (rrMatch != null && !trimmed.contains("/syndication/")) {
                return "https://www.royalroad.com/fiction/syndication/${rrMatch.groupValues[1]}"
            }
            return trimmed
        }

        private fun sha1Short(input: String): String {
            val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray())
            return digest.take(8).joinToString("") { "%02x".format(it) }
        }
    }
}

/** Reads each feed the reader added. One broken feed doesn't hide the others, but when all fail the reader hears why. */
internal suspend fun everyFeed(feeds: List<CustomFeedEntity>, read: suspend (CustomFeedEntity) -> List<NovelEntity>): List<NovelEntity> {
    var error: IOException? = null
    val all = feeds.flatMap { feed ->
        try {
            read(feed)
        } catch (e: IOException) {
            error = error ?: e
            emptyList()
        }
    }
    if (all.isEmpty()) error?.let { throw it }
    return all
}
