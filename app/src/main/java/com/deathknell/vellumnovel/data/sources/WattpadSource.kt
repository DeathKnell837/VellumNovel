package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

class WattpadSource(
    private val httpClient: ResilientHttpClient
) : NovelSource {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val firstPartIdCache = ConcurrentHashMap<String, String>()

    override val meta = SourceMeta(
        id = "wattpad",
        displayName = "Wattpad Free",
        shortName = "Wattpad",
        badge = "WP",
        description = "Strictly free Wattpad stories with tags, reads, votes & reader reactions (paid stories excluded)",
        supportsAudio = false,
        supportsSearch = true,
        healthCheckUrl = "https://www.wattpad.com/api/v3/categories",
        accentColorHex = 0xFFFF500AL,
        iconLabel = "W",
        supportsReviews = true,
        webUrl = "https://www.wattpad.com",
        orderBys = listOf(
            SourceFilterOption("Hot / Popular", "hot")
        ),
        genreTags = listOf(
            SourceFilterOption("Fantasy", "fantasy"),
            SourceFilterOption("Isekai", "isekai"),
            SourceFilterOption("Action", "action"),
            SourceFilterOption("Adventure", "adventure"),
            SourceFilterOption("Sci-Fi", "scifi"),
            SourceFilterOption("Paranormal", "paranormal"),
            SourceFilterOption("Romance", "romance"),
            SourceFilterOption("Mystery", "mystery"),
            SourceFilterOption("Horror", "horror"),
            SourceFilterOption("Humor", "humor")
        )
    )

    override suspend fun browse(page: Int): List<NovelEntity> =
        browseFiltered(page = page, orderBy = "hot", tag = "fantasy")

    override suspend fun browseFiltered(page: Int, orderBy: String?, tag: String?): List<NovelEntity> {
        val q = tag?.takeIf { it.isNotBlank() } ?: "fantasy"
        return search(q, page)
    }

    override suspend fun search(query: String, page: Int): List<NovelEntity> {
        val encoded = URLEncoder.encode(query.trim().ifBlank { "fantasy" }, "UTF-8")
        val offset = ((page.coerceAtLeast(1) - 1) * 20)
        val url = "$API_BASE/v4/search/stories?query=$encoded&free=1&limit=20&offset=$offset&fields=$LIST_FIELDS"
        val raw = httpClient.getString(url, meta.id, meta.displayName)
        return parseStoriesJson(raw)
    }

    override suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails {
        val url = "$API_BASE/api/v3/stories/${novel.externalId}?fields=$DETAIL_FIELDS"
        val raw = httpClient.getString(url, meta.id, meta.displayName)
        return parseDetailJson(raw, novel)
    }

    override suspend fun loadReviews(novel: NovelEntity, page: Int): List<NovelReview> {
        if (page > 1) return emptyList()
        val partId = firstPartIdCache[novel.externalId] ?: run {
            val detail = runCatching { loadDetails(novel) }.getOrNull()
            detail?.chapters?.firstOrNull()?.sourceUrl?.substringAfterLast("id=")
        } ?: return emptyList()

        val url = "$API_BASE/v5/comments/namespaces/parts/resources/$partId/comments?limit=20"
        val raw = httpClient.getString(url, meta.id, meta.displayName)
        return parseCommentsJson(raw)
    }

    override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String {
        val partId = chapter.sourceUrl.substringAfter("id=", "").substringBefore("&").ifBlank { chapter.sourceUrl.substringAfterLast('/') }
        val url = "$API_BASE/apiv2/storytext?id=$partId"
        return httpClient.getString(url, meta.id, meta.displayName)
    }

    fun parseStoriesJson(raw: String): List<NovelEntity> {
        val root = json.parseToJsonElement(raw).jsonObject
        val arr = root["stories"]?.jsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = el.jsonObject
            // Strictly exclude paywalled / paid stories
            if (obj["isPaywalled"]?.jsonPrimitive?.booleanOrNull == true) return@mapNotNull null

            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (title.isBlank()) return@mapNotNull null
            val author = obj["user"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "Wattpad Author" }
            val desc = obj["description"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val cover = obj["cover"]?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("http") }
            val tags = obj["tags"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim() }
                ?.filter { it.isNotBlank() }?.distinct().orEmpty()
            val numParts = obj["numParts"]?.jsonPrimitive?.intOrNull ?: 0
            val completed = obj["completed"]?.jsonPrimitive?.booleanOrNull == true
            val storyUrl = obj["url"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "$API_BASE/story/$id" }

            NovelEntity(
                id = "wp_$id",
                sourceId = meta.id,
                externalId = id,
                title = title,
                author = author,
                synopsis = desc,
                coverUrl = cover,
                tagsCsv = tags.take(12).joinToString(","),
                status = if (completed) "Completed" else "Ongoing",
                totalChapters = numParts,
                sourceUrl = storyUrl
            )
        }
    }

    fun parseDetailJson(raw: String, baseNovel: NovelEntity): RemoteNovelDetails {
        val obj = json.parseToJsonElement(raw).jsonObject
        if (obj["isPaywalled"]?.jsonPrimitive?.booleanOrNull == true) {
            error("This Wattpad story is paywalled and cannot be read for free.")
        }
        val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: baseNovel.externalId
        val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { baseNovel.title }
        val author = obj["user"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { baseNovel.author }
        val desc = obj["description"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { baseNovel.synopsis }
        val cover = obj["cover"]?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("http") } ?: baseNovel.coverUrl
        val tags = obj["tags"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim() }
            ?.filter { it.isNotBlank() }?.distinct().orEmpty()
        val completed = obj["completed"]?.jsonPrimitive?.booleanOrNull == true
        val mature = obj["mature"]?.jsonPrimitive?.booleanOrNull == true
        val reads = obj["readCount"]?.jsonPrimitive?.longOrNull ?: 0L
        val votes = obj["voteCount"]?.jsonPrimitive?.longOrNull ?: 0L
        val comments = obj["commentCount"]?.jsonPrimitive?.intOrNull ?: 0

        var wordCount = 0L
        val freeChapters = obj["parts"]?.jsonArray.orEmpty().mapNotNull { partEl ->
            val p = partEl.jsonObject
            if (p["isPaid"]?.jsonPrimitive?.booleanOrNull == true) return@mapNotNull null
            val partId = p["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val partTitle = p["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "Part" }
            wordCount += p["wordCount"]?.jsonPrimitive?.longOrNull ?: 0L
            RemoteChapterRef(
                index = 0,
                title = partTitle,
                sourceUrl = "$API_BASE/apiv2/storytext?id=$partId"
            )
        }.mapIndexed { idx, ref -> ref.copy(index = idx) }

        freeChapters.firstOrNull()?.sourceUrl?.substringAfter("id=", "")?.takeIf { it.isNotBlank() }?.let {
            firstPartIdCache[id] = it
        }

        val warnings = if (mature) listOf("Mature") else emptyList()
        val enriched = baseNovel.copy(
            title = title,
            author = author,
            synopsis = desc,
            coverUrl = cover,
            tagsCsv = tags.take(16).joinToString(",").ifBlank { baseNovel.tagsCsv },
            status = if (completed) "Completed" else "Ongoing",
            totalChapters = freeChapters.size,
            sourceUrl = obj["url"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { baseNovel.sourceUrl }
        )
        return RemoteNovelDetails(
            novel = enriched,
            chapters = freeChapters,
            richStats = NovelRichStats(
                views = reads,
                favorites = votes,
                ratingCount = comments,
                wordCount = wordCount,
                contentWarnings = warnings
            )
        )
    }

    fun parseCommentsJson(raw: String): List<NovelReview> {
        val root = json.parseToJsonElement(raw).jsonObject
        val arr = root["comments"]?.jsonArray ?: return emptyList()
        return arr.mapIndexedNotNull { idx, el ->
            val obj = el.jsonObject
            val text = obj["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (text.length < 3) return@mapIndexedNotNull null
            val user = obj["user"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "Reader" }
            val created = obj["created"]?.jsonPrimitive?.contentOrNull?.take(10).orEmpty()
            val id = obj["commentId"]?.jsonObject?.get("resourceId")?.jsonPrimitive?.contentOrNull ?: "wp_c_$idx"
            NovelReview(
                id = id,
                author = user,
                rating5 = 0f,
                title = "Reader Reaction",
                body = text,
                dateText = created
            )
        }
    }

    companion object {
        const val API_BASE = "https://www.wattpad.com"
        private const val LIST_FIELDS =
            "stories(id,title,description,cover,user(name),tags,numParts,readCount,voteCount,commentCount,completed,mature,isPaywalled,url)"
        private const val DETAIL_FIELDS =
            "id,title,description,cover,user(name),tags,numParts,readCount,voteCount,commentCount,completed,mature,isPaywalled,url,parts(id,title,wordCount,isPaid)"
    }
}
