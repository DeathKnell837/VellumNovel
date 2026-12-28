package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.CustomFeedEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.security.MessageDigest

class RssSerialSource(
    private val httpClient: ResilientHttpClient,
    private val getFeeds: suspend () -> List<CustomFeedEntity>
) : NovelSource {

    override val meta = SourceMeta(
        id = "rss_serial",
        displayName = "Web Serial RSS",
        shortName = "RSS Serial",
        badge = "RSS / RR",
        description = "Subscribe to open RSS/Atom web-fiction feeds including Royal Road syndication URLs.",
        healthCheckUrl = "https://www.royalroad.com/fiction/syndication/21220"
    )

    override suspend fun browse(page: Int): List<NovelEntity> {
        val feeds = getFeeds().filter { it.enabled && it.feedType.equals("RSS", ignoreCase = true) }
        return feeds.mapNotNull { feed ->
            runCatching {
                val normalized = normalizeFeedUrl(feed.url)
                val xml = httpClient.getString(normalized, meta.id, feed.name)
                val (novel, chapters) = parseSerialFeed(xml, normalized, feed.name)
                novel.copy(totalChapters = chapters.size)
            }.getOrNull()
        }
    }

    override suspend fun search(query: String, page: Int): List<NovelEntity> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return browse(page)
        // If user pastes a Royal Road or RSS URL directly into Search, fetch it live!
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            val normalized = normalizeFeedUrl(trimmed)
            return runCatching {
                val xml = httpClient.getString(normalized, meta.id, meta.displayName)
                val (novel, chapters) = parseSerialFeed(xml, normalized, "Web Serial")
                listOf(novel.copy(totalChapters = chapters.size))
            }.getOrDefault(emptyList())
        }
        val q = trimmed.lowercase()
        return browse(page).filter { it.title.lowercase().contains(q) || it.synopsis.lowercase().contains(q) }
    }

    override suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails {
        val feedUrl = normalizeFeedUrl(novel.sourceUrl)
        val xml = httpClient.getString(feedUrl, meta.id, meta.displayName)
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
        val xml = httpClient.getString(feedUrl, meta.id, meta.displayName, maxRetries = 1)
        val bodies = extractItemBodies(xml)
        return bodies[chapter.sourceUrl]
            ?: bodies.entries.firstOrNull { it.key.contains(chapter.title.take(18), ignoreCase = true) }?.value
            ?: bodies.values.elementAtOrNull(chapter.chapterIndex)
            ?: error("Chapter content not present in RSS feed.")
    }

    fun parseSerialFeed(xml: String, feedUrl: String, fallbackName: String): Pair<NovelEntity, List<Pair<String, String>>> {
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        val isAtom = doc.select("entry").isNotEmpty() && doc.select("item").isEmpty()

        val title = (if (isAtom) doc.selectFirst("feed > title") else doc.selectFirst("channel > title"))
            ?.text()?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackName
        val desc = (if (isAtom) doc.selectFirst("feed > subtitle") else doc.selectFirst("channel > description"))
            ?.text()?.let { Jsoup.parse(it).text().trim() }.orEmpty()
        val cover = doc.selectFirst("channel > image > url")?.text()?.trim()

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
            author = if (feedUrl.contains("royalroad.com")) "Royal Road Author" else "RSS Serial",
            synopsis = desc.ifBlank { "Subscribed open web-serial RSS feed." },
            coverUrl = cover,
            tagsCsv = if (feedUrl.contains("royalroad.com")) "Web Serial,Royal Road,RSS" else "Web Serial,RSS",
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

    companion object {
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
