package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity

data class SourceMeta(
    val id: String,
    val displayName: String,
    val shortName: String,
    val badge: String,
    val description: String,
    val supportsAudio: Boolean = false,
    val supportsSearch: Boolean = true,
    val healthCheckUrl: String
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
    val chapters: List<RemoteChapterRef>
)

interface NovelSource {
    val meta: SourceMeta
    suspend fun browse(page: Int = 1): List<NovelEntity>
    suspend fun search(query: String, page: Int = 1): List<NovelEntity>
    suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails
    suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String
    suspend fun downloadFullEpub(novel: NovelEntity): ByteArray? = null
}
