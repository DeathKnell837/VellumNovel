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
    val similarNovels: List<NovelEntity> = emptyList()
)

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
    val audioDurationSec: Int = 0
)

data class RemoteNovelDetails(
    val novel: NovelEntity,
    val chapters: List<RemoteChapterRef>,
    val richStats: NovelRichStats? = null
)

interface NovelSource {
    val meta: SourceMeta
    suspend fun browse(page: Int = 1): List<NovelEntity>
    suspend fun browseFiltered(page: Int = 1, orderBy: String? = null, tag: String? = null): List<NovelEntity> = browse(page)
    suspend fun search(query: String, page: Int = 1): List<NovelEntity>
    suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails
    suspend fun loadReviews(novel: NovelEntity, page: Int = 1): List<NovelReview> = emptyList()
    suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String
    suspend fun downloadFullEpub(novel: NovelEntity): ByteArray? = null
}
