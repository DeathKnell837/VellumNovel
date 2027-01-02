package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity

data class SourceFilterOption(val label: String, val value: String)

data class NovelReview(
    val id: String,
    val author: String,
    val rating5: Float = 0f,
    val title: String = "",
    val body: String,
    val dateText: String = "",
    val containsSpoilers: Boolean = false,
    val subScores: List<Pair<String, Float>> = emptyList()
)

data class NovelRichStats(
    val views: Long = 0L,
    val followers: Long = 0L,
    val favorites: Long = 0L,
    val ratingCount: Int = 0,
    val wordCount: Long = 0L,
    val pageCount: Long = 0L,
    val contentWarnings: List<String> = emptyList(),
    val advancedScores: List<Pair<String, Float>> = emptyList(),
    val similarNovels: List<NovelEntity> = emptyList(),
    /** Chapters the site sells or keeps for later. The app never opens them. */
    val lockedChapters: Int = 0
) {
    /** One plain line for the novel page, or null when nothing is locked. */
    fun lockedNote(siteName: String): String? = when (lockedChapters) {
        0 -> null
        1 -> "1 more chapter is locked on $siteName."
        else -> "${"%,d".format(java.util.Locale.ENGLISH, lockedChapters)} more chapters are locked on $siteName."
    }
}

data class SourceMeta(
    val id: String,
    val displayName: String,
    val shortName: String,
    val badge: String,
    val description: String,
    val supportsAudio: Boolean = false,
    val supportsSearch: Boolean = true,
    val healthCheckUrl: String,
    val accentColorHex: Long = 0xFF7C6CF0L,
    val iconLabel: String = shortName.take(2).uppercase(),
    val orderBys: List<SourceFilterOption> = emptyList(),
    val genreTags: List<SourceFilterOption> = emptyList(),
    val supportsReviews: Boolean = false,
    val webUrl: String = "",
    val iconUrl: String = "",
    val iconGlyph: String = "",
    val subtitleTag: String = ""
)

data class RemoteChapterRef(
    val index: Int,
    val title: String,
    val sourceUrl: String,
    val audioUrl: String? = null,
    val audioDurationSec: Int = 0,
    /** When the site put it up. 0 when the site or the plugin doesn't say. */
    val postedAt: Long = 0L
)

data class RemoteNovelDetails(
    val novel: NovelEntity,
    val chapters: List<RemoteChapterRef>,
    val richStats: NovelRichStats? = null,
    /** The site's own mature mark. Null when the site doesn't say. */
    val mature: Boolean? = null,
    /** The site says it only keeps track of chapters and has none to read. */
    val trackingOnly: Boolean = false
)

/** What Discover asks a source for. A source does as much of it as the site allows. */
data class DiscoverQuery(
    val page: Int = 1,
    val sort: DiscoverSort = DiscoverSort.POPULAR,
    val completedOnly: Boolean = false,
    /** Lower-case tag names as people say them, such as "psychological" or "time loop". Any may match. */
    val anyTags: List<String> = emptyList(),
    val withoutTags: List<String> = emptyList(),
    val minChapters: Int = 0
)

enum class DiscoverSort(val displayName: String) {
    POPULAR("Most popular"),
    TOP_RATED("Best rated"),
    NEWEST("Newest")
}

/**
 * [applied] says which wishes the site itself took care of ("completed", "tags", "withoutTags",
 * "minChapters"), so the caller knows what is left to check from each novel's own details.
 */
data class DiscoverPage(val novels: List<NovelEntity>, val applied: Set<String> = emptySet(), val hasMore: Boolean = true)

interface NovelSource {
    val meta: SourceMeta
    suspend fun browse(page: Int = 1): List<NovelEntity>
    suspend fun browseFiltered(page: Int = 1, orderBy: String? = null, tag: String? = null): List<NovelEntity> = browse(page)
    /** The novels with the newest chapters, when the site has such a list. Otherwise what it shows first. */
    suspend fun latest(): List<NovelEntity> = browse(1)
    suspend fun search(query: String, page: Int = 1): List<NovelEntity>
    suspend fun discover(query: DiscoverQuery): DiscoverPage = DiscoverPage(browse(query.page))
    /** The site's own mature mark on a novel from a list, when the list shows it. */
    fun isMature(novel: NovelEntity): Boolean? = null
    suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails
    suspend fun loadReviews(novel: NovelEntity, page: Int = 1): List<NovelReview> = emptyList()
    suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String
    suspend fun downloadFullEpub(novel: NovelEntity): ByteArray? = null
}
