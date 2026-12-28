package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import java.net.URLEncoder

class LibriVoxSource(
    private val httpClient: ResilientHttpClient
) : NovelSource {

    override val meta = SourceMeta(
        id = "librivox",
        displayName = "LibriVox Audio",
        shortName = "LibriVox",
        badge = "Audio MP3",
        description = "Free human-narrated public-domain audiobooks paired with Project Gutenberg links.",
        supportsAudio = true,
        healthCheckUrl = "https://librivox.org/api/feed/audiobooks/?format=json&limit=1"
    )

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun browse(page: Int): List<NovelEntity> {
        val offset = (page - 1).coerceAtLeast(0) * 20
        val url = "https://librivox.org/api/feed/audiobooks/?format=json&extended=1&limit=20&offset=$offset"
        val body = httpClient.getString(url, meta.id, meta.displayName)
        return parseBooksJson(body).first
    }

    override suspend fun search(query: String, page: Int): List<NovelEntity> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return browse(page)
        val encoded = URLEncoder.encode("^$trimmed", "UTF-8")
        val url = "https://librivox.org/api/feed/audiobooks/?format=json&extended=1&title=$encoded&limit=20"
        val body = httpClient.getString(url, meta.id, meta.displayName)
        return parseBooksJson(body).first
    }

    override suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails {
        val id = novel.externalId
        val url = "https://librivox.org/api/feed/audiobooks/?format=json&extended=1&id=$id"
        val body = httpClient.getString(url, meta.id, meta.displayName)
        val (books, sectionsById) = parseBooksJson(body)
        val enriched = books.firstOrNull() ?: novel
        val chapters = sectionsById[id].orEmpty()
        return RemoteNovelDetails(
            novel = enriched.copy(totalChapters = chapters.size),
            chapters = chapters
        )
    }

    override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String {
        val durationLabel = if (chapter.audioDurationSec > 0) {
            val mins = chapter.audioDurationSec / 60
            val secs = chapter.audioDurationSec % 60
            "%d:%02d".format(mins, secs)
        } else "Streaming audio"
        return buildString {
            appendLine(chapter.title)
            appendLine()
            appendLine("This is a human-narrated LibriVox public-domain audiobook chapter ($durationLabel).")
            appendLine("Use the Audio Player bar on the Novel Detail screen to stream this chapter directly.")
            if (!novel.epubUrl.isNullOrBlank()) {
                appendLine()
                appendLine("Linked text source: ${novel.epubUrl}")
            }
        }
    }

    fun parseBooksJson(body: String): Pair<List<NovelEntity>, Map<String, List<RemoteChapterRef>>> {
        val novels = mutableListOf<NovelEntity>()
        val sectionsMap = linkedMapOf<String, List<RemoteChapterRef>>()
        runCatching {
            val arr = json.parseToJsonElement(body).jsonObject["books"]?.jsonArray ?: return emptyList<NovelEntity>() to emptyMap()
            for (el in arr) {
                val obj = el.jsonObject
                val id = obj["id"]?.jsonPrimitive?.content ?: continue
                val title = obj["title"]?.jsonPrimitive?.content?.trim() ?: continue
                val author = obj["authors"]?.jsonArray?.mapNotNull { a ->
                    val ao = a.jsonObject
                    val first = ao["first_name"]?.jsonPrimitive?.content.orEmpty()
                    val last = ao["last_name"]?.jsonPrimitive?.content.orEmpty()
                    "$first $last".trim().takeIf { it.isNotEmpty() }
                }?.joinToString(", ").orEmpty().ifBlank { "Classic Author" }
                val rawDesc = obj["description"]?.jsonPrimitive?.content.orEmpty()
                val synopsis = Jsoup.parse(rawDesc).text().trim()
                val textSource = obj["url_text_source"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                val gutenbergCover = textSource?.let {
                    Regex("gutenberg\\.org/ebooks/(\\d+)").find(it)?.groupValues?.getOrNull(1)
                }?.let { "https://www.gutenberg.org/cache/epub/$it/pg$it.cover.medium.jpg" }
                val runtime = obj["totaltime"]?.jsonPrimitive?.content.orEmpty()
                val sections = obj["sections"]?.jsonArray?.mapIndexedNotNull { idx, s ->
                    val so = s.jsonObject
                    val listenUrl = so["listen_url"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: return@mapIndexedNotNull null
                    val sTitle = so["title"]?.jsonPrimitive?.content?.trim().orEmpty().ifBlank { "Track ${idx + 1}" }
                    val playtime = so["playtime"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                    RemoteChapterRef(
                        index = idx,
                        title = sTitle,
                        sourceUrl = listenUrl,
                        audioUrl = listenUrl,
                        audioDurationSec = playtime
                    )
                }.orEmpty()

                sectionsMap[id] = sections
                novels.add(
                    NovelEntity(
                        id = "${meta.id}_$id",
                        sourceId = meta.id,
                        externalId = id,
                        title = title,
                        author = author,
                        synopsis = synopsis.ifBlank { "LibriVox public-domain audiobook." },
                        coverUrl = gutenbergCover,
                        tagsCsv = listOfNotNull("Audiobook", "LibriVox", runtime.takeIf { it.isNotBlank() }).joinToString(","),
                        status = "Audio",
                        totalChapters = sections.size,
                        sourceUrl = obj["url_librivox"]?.jsonPrimitive?.content.orEmpty(),
                        epubUrl = textSource,
                        audioFeedUrl = obj["url_rss"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                    )
                )
            }
        }
        return novels to sectionsMap
    }
}
