package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.CustomFeedDao
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

data class FederatedSearchResult(
    val sourceId: String,
    val sourceName: String,
    val novels: List<NovelEntity>,
    val error: String? = null
)

class SourceRegistry(
    val httpClient: ResilientHttpClient,
    private val customFeedDao: CustomFeedDao
) {
    val gutenberg = GutenbergSource(httpClient)
    val standardEbooks = StandardEbooksSource(httpClient)
    val internetArchive = InternetArchiveSource(httpClient)
    val wikisource = WikisourceSource(httpClient)
    val librivox = LibriVoxSource(httpClient)
    val opds = OpdsSource(httpClient) { customFeedDao.getEnabledOnce() }
    val rssSerial = RssSerialSource(httpClient) { customFeedDao.getEnabledOnce() }

    val allSources: List<NovelSource> = listOf(
        standardEbooks,
        gutenberg,
        wikisource,
        internetArchive,
        librivox,
        rssSerial,
        opds
    )

    fun byId(sourceId: String): NovelSource? = allSources.firstOrNull { it.meta.id == sourceId }

    suspend fun searchAll(query: String): List<FederatedSearchResult> = coroutineScope {
        allSources.map { source ->
            async {
                try {
                    val items = source.search(query, page = 1)
                    FederatedSearchResult(source.meta.id, source.meta.displayName, items, null)
                } catch (e: Exception) {
                    FederatedSearchResult(source.meta.id, source.meta.displayName, emptyList(), e.message ?: "Error")
                }
            }
        }.awaitAll()
    }

    suspend fun runHealthDiagnostics(): Map<String, Pair<Boolean, Long>> = coroutineScope {
        allSources.map { source ->
            async {
                val res = httpClient.headOk(source.meta.healthCheckUrl, source.meta.id, source.meta.displayName)
                source.meta.id to res
            }
        }.awaitAll().toMap()
    }
}
