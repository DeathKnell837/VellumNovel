package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder

class WikisourceSource(
    private val httpClient: ResilientHttpClient
) : NovelSource {

    override val meta = SourceMeta(
        id = "wikisource",
        displayName = "Wikisource",
        shortName = "Wikisource",
        badge = "Chapters",
        description = "Chapter-by-chapter open public-domain novels via the official MediaWiki API.",
        healthCheckUrl = "https://en.wikisource.org/w/api.php?action=query&list=categorymembers&cmtitle=Category:Novels&cmlimit=1&format=json"
    )

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun browse(page: Int): List<NovelEntity> {
        val url = "https://en.wikisource.org/w/api.php?action=query&list=categorymembers&cmtitle=Category:Novels&cmnamespace=0&cmlimit=25&format=json"
        val body = httpClient.getString(url, meta.id, meta.displayName)
        return parseCategoryMembers(body)
    }

    override suspend fun search(query: String, page: Int): List<NovelEntity> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return browse(page)
        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val offset = ((page - 1).coerceAtLeast(0)) * 20
        val url = "https://en.wikisource.org/w/api.php?action=query&list=search&srsearch=$encoded&srnamespace=0&srlimit=20&sroffset=$offset&format=json"
        val body = httpClient.getString(url, meta.id, meta.displayName)
        return parseSearchResults(body)
    }

    override suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails {
        val title = novel.externalId
        val encodedPrefix = URLEncoder.encode("$title/", "UTF-8")
        val url = "https://en.wikisource.org/w/api.php?action=query&list=prefixsearch&pssearch=$encodedPrefix&psnamespace=0&pslimit=100&format=json"
        val body = runCatching { httpClient.getString(url, meta.id, meta.displayName, maxRetries = 1) }.getOrNull()
        val rawTitles = body?.let { parsePrefixSearchTitles(it) }.orEmpty()

        val sortedChapters = rawTitles
            .sortedWith(compareBy { chapterNaturalSortKey(it) })
            .mapIndexed { idx, pageTitle ->
                val shortLabel = pageTitle.substringAfter('/', pageTitle).trim()
                RemoteChapterRef(
                    index = idx,
                    title = shortLabel.ifBlank { "Chapter ${idx + 1}" },
                    sourceUrl = "https://en.wikisource.org/wiki/${URLEncoder.encode(pageTitle.replace(' ', '_'), "UTF-8")}"
                )
            }

        val chapters = sortedChapters.ifEmpty {
            listOf(
                RemoteChapterRef(
                    index = 0,
                    title = novel.title,
                    sourceUrl = "https://en.wikisource.org/wiki/${URLEncoder.encode(title.replace(' ', '_'), "UTF-8")}"
                )
            )
        }

        val updated = novel.copy(
            totalChapters = chapters.size,
            synopsis = novel.synopsis.ifBlank { "Open collaborative edition from Wikisource (${chapters.size} chapters)." },
            sourceUrl = "https://en.wikisource.org/wiki/${URLEncoder.encode(title.replace(' ', '_'), "UTF-8")}"
        )
        return RemoteNovelDetails(updated, chapters)
    }

    override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String {
        val pageTitle = if (chapter.title == novel.title) {
            novel.externalId
        } else {
            val fromUrl = chapter.sourceUrl.substringAfter("/wiki/", "")
                .takeIf { it.isNotBlank() }
                ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
            fromUrl ?: "${novel.externalId}/${chapter.title}"
        }
        val encoded = URLEncoder.encode(pageTitle, "UTF-8")
        // Critical: redirects=1 ensures Wikisource edition redirects resolve cleanly to chapter HTML
        val url = "https://en.wikisource.org/w/api.php?action=parse&page=$encoded&prop=text&redirects=1&format=json"
        val body = httpClient.getString(url, meta.id, meta.displayName, maxRetries = 2)
        return parseChapterHtml(body)
    }

    fun parseCategoryMembers(body: String): List<NovelEntity> {
        return runCatching {
            val arr = json.parseToJsonElement(body).jsonObject["query"]?.jsonObject?.get("categorymembers")?.jsonArray
                ?: return emptyList()
            arr.mapNotNull { el ->
                val title = el.jsonObject["title"]?.jsonPrimitive?.content ?: return@mapNotNull null
                if (title.contains('/')) return@mapNotNull null
                buildNovel(title, "Featured Wikisource novel.")
            }
        }.getOrDefault(emptyList())
    }

    fun parseSearchResults(body: String): List<NovelEntity> {
        return runCatching {
            val arr = json.parseToJsonElement(body).jsonObject["query"]?.jsonObject?.get("search")?.jsonArray
                ?: return emptyList()
            arr.mapNotNull { el ->
                val obj = el.jsonObject
                val title = obj["title"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val snippet = obj["snippet"]?.jsonPrimitive?.content
                    ?.replace(Regex("<[^>]+>"), "")?.trim().orEmpty()
                buildNovel(title.substringBefore('/'), snippet)
            }.distinctBy { it.id }
        }.getOrDefault(emptyList())
    }

    fun parsePrefixSearchTitles(body: String): List<String> {
        return runCatching {
            val arr = json.parseToJsonElement(body).jsonObject["query"]?.jsonObject?.get("prefixsearch")?.jsonArray
                ?: return emptyList()
            arr.mapNotNull { it.jsonObject["title"]?.jsonPrimitive?.content }
        }.getOrDefault(emptyList())
    }

    fun parseChapterHtml(body: String): String {
        return runCatching {
            val root = json.parseToJsonElement(body).jsonObject
            root["parse"]?.jsonObject?.get("text")?.jsonObject?.get("*")?.jsonPrimitive?.content.orEmpty()
        }.getOrDefault("")
    }

    private fun buildNovel(title: String, snippet: String): NovelEntity {
        val safeId = title.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(60)
        return NovelEntity(
            id = "${meta.id}_$safeId",
            sourceId = meta.id,
            externalId = title,
            title = title,
            author = "Wikisource Edition",
            synopsis = snippet.ifBlank { "Public-domain work from Wikisource." },
            tagsCsv = "Wikisource,Public Domain",
            status = "Completed",
            sourceUrl = "https://en.wikisource.org/wiki/${URLEncoder.encode(title.replace(' ', '_'), "UTF-8")}"
        )
    }

    companion object {
        /** Fixes Wikisource's alphabetical order so Chapter 2 comes before Chapter 10. */
        fun chapterNaturalSortKey(title: String): String {
            val suffix = title.substringAfter('/', title).lowercase().trim()
            return Regex("\\d+").replace(suffix) { it.value.padStart(6, '0') }
        }
    }
}
