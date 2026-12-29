package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.jsoup.Jsoup

class RoyalRoadSource(
    private val httpClient: ResilientHttpClient
) : NovelSource {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    override val meta = SourceMeta(
        id = "royalroad",
        displayName = "Royal Road",
        shortName = "RoyalRoad",
        badge = "RR",
        description = "Top LitRPG, progression fantasy, sci-fi & web serials with 4-axis ratings and reviews",
        supportsAudio = false,
        supportsSearch = true,
        healthCheckUrl = "https://www.royalroad.com/",
        accentColorHex = 0xFF5C85FFL,
        iconLabel = "RR",
        supportsReviews = true,
        webUrl = "https://www.royalroad.com",
        orderBys = listOf(
            SourceFilterOption("Best Rated", "bestrated"),
            SourceFilterOption("Rising Stars", "RisingStars"),
            SourceFilterOption("Trending", "trending"),
            SourceFilterOption("Popular Week", "PopularThisWeek"),
            SourceFilterOption("Ongoing", "Ongoing"),
            SourceFilterOption("Completed", "Completed"),
            SourceFilterOption("Latest Updates", "LatestUpdates"),
            SourceFilterOption("New Releases", "newreleases")
        ),
        genreTags = listOf(
            SourceFilterOption("All", ""),
            SourceFilterOption("LitRPG", "litrpg"),
            SourceFilterOption("Progression", "progression"),
            SourceFilterOption("Fantasy", "fantasy"),
            SourceFilterOption("Isekai", "summoned_hero"),
            SourceFilterOption("Wuxia", "wuxia"),
            SourceFilterOption("Reincarnation", "reincarnation"),
            SourceFilterOption("Action", "action"),
            SourceFilterOption("Adventure", "adventure"),
            SourceFilterOption("Magic", "magic"),
            SourceFilterOption("Sci-Fi", "sci_fi"),
            SourceFilterOption("Romance", "romance"),
            SourceFilterOption("Grimdark", "grimdark"),
            SourceFilterOption("Time Loop", "loop"),
            SourceFilterOption("Strong Lead", "strong_lead"),
            SourceFilterOption("Anti-Hero", "anti-hero_lead"),
            SourceFilterOption("Comedy", "comedy"),
            SourceFilterOption("Mystery", "mystery"),
            SourceFilterOption("Horror", "horror")
        )
    )

    override suspend fun browse(page: Int): List<NovelEntity> =
        browseFiltered(page = page, orderBy = "bestrated", tag = null)

    override suspend fun browseFiltered(page: Int, orderBy: String?, tag: String?): List<NovelEntity> {
        val safePage = page.coerceAtLeast(1)
        val type = orderBy?.ifBlank { "bestrated" } ?: "bestrated"
        val genre = tag.orEmpty()
        val url = "$API_BASE/fiction/list/$type?genre=$genre&showStubs=false&page=$safePage&perPage=20"
        val raw = httpClient.getString(url, meta.id, meta.displayName)
        return parseListJson(raw, requestedPage = safePage)
    }

    override suspend fun search(query: String, page: Int): List<NovelEntity> {
        val trimmed = query.trim()
        val pastedId = FICTION_ID_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
        if (pastedId != null) {
            val raw = httpClient.getString("$API_BASE/fiction/$pastedId", meta.id, meta.displayName)
            val detail = parseDetailJson(raw, similarJson = null, baseNovel = NovelEntity(id = "rr_$pastedId", sourceId = meta.id, externalId = pastedId, title = "Royal Road Fiction"))
            return listOf(detail.novel)
        }
        val payload = buildJsonObject {
            put("Title", trimmed)
            put("MinPages", 0)
            put("MaxPages", 20000)
            put("MinRating", 0.5)
            put("MaxRating", 5)
            put("Status", null as String?)
            put("TagsAdd", buildJsonArray {})
            put("TagsRemove", buildJsonArray {})
            put("OrderBy", "relevance")
            put("Dir", "desc")
            put("Page", (page - 1).coerceAtLeast(0))
            put("Type", "All")
            put("IncludeNotInterested", false)
            put("ExcludeFollowsFavorites", false)
            put("Advanced", true)
        }.toString()
        val raw = httpClient.postJson(
            url = "$API_BASE/fiction/search/advanced",
            jsonBody = payload,
            sourceId = meta.id,
            sourceDisplayName = meta.displayName
        )
        return parseListJson(raw)
    }

    override suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails {
        val id = novel.externalId
        val detailRaw = httpClient.getString("$API_BASE/fiction/$id", meta.id, meta.displayName)
        val similarRaw = runCatching {
            httpClient.getString("$API_BASE/fiction/$id/similar", meta.id, meta.displayName, maxRetries = 0)
        }.getOrNull()
        return parseDetailJson(detailRaw, similarRaw, novel)
    }

    override suspend fun loadReviews(novel: NovelEntity, page: Int): List<NovelReview> {
        val url = "$API_BASE/review/${novel.externalId}?page=${page.coerceAtLeast(1)}&sort=Top&dir=Descending"
        val raw = httpClient.getString(url, meta.id, meta.displayName)
        return parseReviewsJson(raw)
    }

    override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String {
        val chapterId = CHAPTER_ID_REGEX.find(chapter.sourceUrl)?.groupValues?.getOrNull(1)
            ?: chapter.sourceUrl.trimEnd('/').substringAfterLast('/')
        val raw = httpClient.getString("$API_BASE/fiction/chapters/$chapterId", meta.id, meta.displayName)
        return parseChapterJson(raw)
    }

    fun parseListJson(raw: String, requestedPage: Int? = null): List<NovelEntity> {
        val root = json.parseToJsonElement(raw).jsonObject
        if (requestedPage != null) {
            val returnedPage = root["paginate"]?.jsonObject?.get("page")?.jsonPrimitive?.intOrNull
            if (returnedPage != null && returnedPage < requestedPage) return emptyList()
        }
        val arr = root["data"]?.jsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = el.jsonObject
            parseSimilarObject(obj)
        }
    }

    fun parseDetailJson(detailRaw: String, similarJson: String?, baseNovel: NovelEntity): RemoteNovelDetails {
        val obj = json.parseToJsonElement(detailRaw).jsonObject
        val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: baseNovel.externalId
        val slug = obj["slug"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val title = obj["title"]?.jsonPrimitive?.contentOrNull ?: baseNovel.title
        val synopsisHtml = obj["description"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val synopsis = Jsoup.parse(synopsisHtml).text().trim().ifBlank { baseNovel.synopsis }
        val cover = obj["cover"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: baseNovel.coverUrl
        val status = obj["status"]?.jsonPrimitive?.contentOrNull?.replaceFirstChar { it.uppercase() } ?: baseNovel.status
        val author = obj["authorInfo"]?.jsonObject?.get("username")?.jsonPrimitive?.contentOrNull ?: baseNovel.author
        val rating = obj["averageRating"]?.jsonPrimitive?.doubleOrNull?.toFloat()?.coerceIn(0f, 5f) ?: baseNovel.rating

        val tagsArr = obj["tags"]?.jsonArray.orEmpty()
        val genres = mutableListOf<String>()
        val regularTags = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        for (t in tagsArr) {
            val tObj = t.jsonObject
            val name = tObj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val type = tObj["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (name.isBlank()) continue
            when (type) {
                "Genre" -> genres.add(name)
                "Warning" -> warnings.add(name)
                else -> regularTags.add(name)
            }
        }

        val advScores = obj["advancedScores"]?.jsonObject?.let { s ->
            buildList {
                fun norm(v: Double): Float = (if (v > 5.0) v / 2.0 else v).toFloat().coerceIn(0f, 5f)
                s["storyScore"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0 }?.let { add("Story" to norm(it)) }
                s["styleScore"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0 }?.let { add("Style" to norm(it)) }
                s["grammarScore"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0 }?.let { add("Grammar" to norm(it)) }
                s["characterScore"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0 }?.let { add("Character" to norm(it)) }
            }
        }.orEmpty()

        val statsObj = obj["advancedStats"]?.jsonObject
        val similarNovels = similarJson?.let { sj ->
            runCatching {
                json.parseToJsonElement(sj).jsonArray.mapNotNull { parseSimilarObject(it.jsonObject) }
            }.getOrDefault(emptyList())
        }.orEmpty()

        val webUrl = "$WEB_BASE/fiction/$id/${slug.ifBlank { "" }}"
        val chaptersArr = obj["chapters"]?.jsonArray.orEmpty()
        val freeChapters = chaptersArr.mapNotNull { chEl ->
            val ch = chEl.jsonObject
            val visible = ch["visible"]?.jsonPrimitive?.booleanOrNull ?: true
            val earlyAccess = ch["isEarlyAccess"]?.jsonPrimitive?.booleanOrNull ?: false
            val exclusive = ch["isExclusiveChapter"]?.jsonPrimitive?.booleanOrNull ?: false
            if (!visible || earlyAccess || exclusive) return@mapNotNull null
            val chId = ch["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val chTitle = ch["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "Chapter" }
            val order = ch["order"]?.jsonPrimitive?.intOrNull ?: 0
            order to RemoteChapterRef(
                index = 0,
                title = chTitle,
                sourceUrl = "$webUrl/chapter/$chId/"
            )
        }.sortedBy { it.first }.mapIndexed { idx, (_, ref) -> ref.copy(index = idx) }

        val enriched = baseNovel.copy(
            id = baseNovel.id.ifBlank { "rr_$id" },
            sourceId = meta.id,
            externalId = id,
            title = title,
            author = author,
            synopsis = synopsis,
            coverUrl = cover,
            tagsCsv = (genres + regularTags).distinct().take(20).joinToString(","),
            status = status,
            totalChapters = freeChapters.size,
            rating = rating,
            sourceUrl = webUrl
        )
        val rich = NovelRichStats(
            views = statsObj?.get("totalViews")?.jsonPrimitive?.longOrNull ?: 0L,
            followers = statsObj?.get("followers")?.jsonPrimitive?.longOrNull ?: 0L,
            favorites = statsObj?.get("favorites")?.jsonPrimitive?.longOrNull ?: 0L,
            ratingCount = statsObj?.get("ratings")?.jsonPrimitive?.intOrNull ?: 0,
            wordCount = statsObj?.get("wordCount")?.jsonPrimitive?.longOrNull ?: 0L,
            pageCount = statsObj?.get("pageCount")?.jsonPrimitive?.longOrNull ?: 0L,
            contentWarnings = warnings.distinct(),
            advancedScores = advScores,
            similarNovels = similarNovels
        )
        return RemoteNovelDetails(novel = enriched, chapters = freeChapters, richStats = rich)
    }

    fun parseReviewsJson(raw: String): List<NovelReview> {
        val root = json.parseToJsonElement(raw).jsonObject
        val arr = root["data"]?.jsonArray ?: return emptyList()
        return arr.mapIndexedNotNull { idx, el ->
            val obj = el.jsonObject
            val contentHtml = obj["content"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val parsed = Jsoup.parse(contentHtml)
            val hasSpoilers = parsed.getElementsByClass("spoiler-new").isNotEmpty() ||
                parsed.getElementsByClass("spoiler").isNotEmpty()
            val body = parsed.text().trim()
            if (body.isBlank()) return@mapIndexedNotNull null
            val overall10 = obj["overallScore"]?.jsonPrimitive?.doubleOrNull ?: 0.0
            val user = obj["user"]?.jsonObject?.get("userName")?.jsonPrimitive?.contentOrNull ?: "Reader"
            val subScores = obj["advancedScores"]?.jsonObject?.let { s ->
                buildList {
                    s["storyScore"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0 }?.let { add("Story" to (it / 2.0).toFloat()) }
                    s["styleScore"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0 }?.let { add("Style" to (it / 2.0).toFloat()) }
                    s["grammarScore"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0 }?.let { add("Grammar" to (it / 2.0).toFloat()) }
                    s["characterScore"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0 }?.let { add("Character" to (it / 2.0).toFloat()) }
                }
            }.orEmpty()
            NovelReview(
                id = obj["id"]?.jsonPrimitive?.contentOrNull ?: "rr_rev_$idx",
                author = user,
                rating5 = (overall10 / 2.0).toFloat().coerceIn(0f, 5f),
                title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                body = body,
                dateText = obj["reviewDate"]?.jsonPrimitive?.contentOrNull?.take(10).orEmpty(),
                containsSpoilers = hasSpoilers,
                subScores = subScores
            )
        }
    }

    fun parseChapterJson(raw: String): String {
        val obj = json.parseToJsonElement(raw).jsonObject
        val pre = obj["preAuthorsNote"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val content = obj["content"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val post = obj["postAuthorsNote"]?.jsonPrimitive?.contentOrNull.orEmpty()
        return buildString {
            if (pre.isNotBlank()) {
                append("<div><p><strong>Author's Note</strong></p>$pre<hr/></div>")
            }
            append(content)
            if (post.isNotBlank()) {
                append("<div><hr/><p><strong>Author's Note</strong></p>$post</div>")
            }
        }
    }

    private fun parseSimilarObject(obj: JsonObject): NovelEntity? {
        val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return null
        val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (title.isBlank()) return null
        val cover = obj["cover"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val descHtml = obj["description"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val synopsis = Jsoup.parse(descHtml).text().trim()
        val rating = obj["averageRating"]?.jsonPrimitive?.doubleOrNull?.toFloat()?.coerceIn(0f, 5f) ?: 0f
        val tags = obj["tags"]?.jsonArray?.mapNotNull { el ->
            val t = el.jsonObject
            val type = t["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (type == "Warning") null else t["name"]?.jsonPrimitive?.contentOrNull?.trim()
        }?.filter { it.isNotBlank() }?.distinct().orEmpty()
        val author = obj["authorInfo"]?.jsonObject?.get("username")?.jsonPrimitive?.contentOrNull ?: "Royal Road"
        val status = obj["status"]?.jsonPrimitive?.contentOrNull?.replaceFirstChar { it.uppercase() } ?: "Ongoing"
        return NovelEntity(
            id = "rr_$id",
            sourceId = meta.id,
            externalId = id,
            title = title,
            author = author,
            synopsis = synopsis,
            coverUrl = cover,
            tagsCsv = tags.take(12).joinToString(","),
            status = status,
            rating = rating,
            sourceUrl = "$WEB_BASE/fiction/$id/"
        )
    }

    companion object {
        const val API_BASE = "https://api.royalroad.com/v1"
        const val WEB_BASE = "https://www.royalroad.com"
        private val FICTION_ID_REGEX = Regex("royalroad\\.com/fiction/(\\d+)")
        private val CHAPTER_ID_REGEX = Regex("/chapter/(\\d+)")
    }
}
