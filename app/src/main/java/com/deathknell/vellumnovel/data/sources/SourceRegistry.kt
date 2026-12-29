package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.extensions.DynamicJsonSource
import com.deathknell.vellumnovel.data.extensions.ExtensionRepoParser
import com.deathknell.vellumnovel.data.local.CustomFeedDao
import com.deathknell.vellumnovel.data.local.InstalledExtensionDao
import com.deathknell.vellumnovel.data.local.InstalledExtensionEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class FederatedSearchResult(
    val sourceId: String,
    val sourceName: String,
    val novels: List<NovelEntity>,
    val error: String? = null
)

class SourceRegistry(
    val httpClient: ResilientHttpClient,
    private val customFeedDao: CustomFeedDao,
    private val installedExtensionDao: InstalledExtensionDao? = null,
    appScope: CoroutineScope? = null
) {
    val scribbleHub = ScribbleHubSource(httpClient)
    val royalRoad = RoyalRoadSource(httpClient)
    val webNovel = WebNovelSource(httpClient)
    val tapas = TapasFreeSource(httpClient)
    val ao3 = Ao3Source(httpClient)
    val spaceBattles = SpaceBattlesSource(httpClient)
    val inkitt = InkittSource(httpClient)
    val wattpad = WattpadSource(httpClient)
    val rssSerial = RssSerialSource(httpClient) { customFeedDao.getEnabledOnce() }
    val opds = OpdsSource(httpClient) { customFeedDao.getEnabledOnce() }

    val builtInSources: List<NovelSource> = listOf(
        scribbleHub,
        royalRoad,
        webNovel,
        tapas,
        ao3,
        spaceBattles,
        inkitt,
        wattpad,
        rssSerial,
        opds
    )

    private val _sourcesFlow = MutableStateFlow<List<NovelSource>>(builtInSources)
    val sourcesFlow: StateFlow<List<NovelSource>> = _sourcesFlow.asStateFlow()

    @Volatile
    private var disabledDynamicCache: Map<String, NovelSource> = emptyMap()

    val allSources: List<NovelSource>
        get() = _sourcesFlow.value

    init {
        if (installedExtensionDao != null && appScope != null) {
            appScope.launch(Dispatchers.IO) {
                runCatching {
                    installedExtensionDao.observeAll().collect { entities ->
                        applyExtensionEntities(entities)
                    }
                }
            }
        }
    }

    suspend fun refreshDynamicSources() {
        val dao = installedExtensionDao ?: return
        runCatching { applyExtensionEntities(dao.getAllOnce()) }
    }

    private fun applyExtensionEntities(entities: List<InstalledExtensionEntity>) {
        val enabled = mutableListOf<NovelSource>()
        val disabled = mutableMapOf<String, NovelSource>()
        for (entity in entities) {
            val spec = ExtensionRepoParser.decodeSpec(entity.specJson).getOrNull() ?: continue
            val src = DynamicJsonSource(spec, httpClient)
            if (entity.enabled) {
                enabled.add(src)
            } else {
                disabled[src.meta.id] = src
            }
        }
        disabledDynamicCache = disabled
        _sourcesFlow.value = builtInSources + enabled
    }

    fun byId(sourceId: String): NovelSource? =
        _sourcesFlow.value.firstOrNull { it.meta.id == sourceId }
            ?: disabledDynamicCache[sourceId]

    fun routeUrl(input: String): String? {
        val trimmed = input.trim()
        val lower = trimmed.lowercase()
        val builtIn = when {
            lower.contains("scribblehub.com/series/") -> "scribblehub"
            lower.contains("royalroad.com/fiction/") -> "royalroad"
            lower.contains("webnovel.com/book/") -> "webnovel"
            lower.contains("tapas.io/series/") -> "tapas"
            lower.contains("archiveofourown.org/works/") -> "ao3"
            lower.contains("forums.spacebattles.com/threads/") || lower.contains("forums.sufficientvelocity.com/threads/") -> "spacebattles"
            lower.contains("inkitt.com/stories/") -> "inkitt"
            lower.contains("wattpad.com/story/") -> "wattpad"
            lower.startsWith("http") && (lower.contains(".xml") || lower.contains("/feed") || lower.contains("/rss")) -> "rss_serial"
            else -> null
        }
        if (builtIn != null) return builtIn
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return _sourcesFlow.value
                .filterIsInstance<DynamicJsonSource>()
                .firstOrNull { it.matchesHost(trimmed) }
                ?.meta?.id
        }
        return null
    }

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

    suspend fun checkSourceHealth(source: NovelSource): Pair<Boolean, Long> =
        httpClient.headOk(source.meta.healthCheckUrl, source.meta.id, source.meta.displayName)

    suspend fun runHealthDiagnostics(): Map<String, Pair<Boolean, Long>> = coroutineScope {
        allSources.map { source ->
            async {
                val res = checkSourceHealth(source)
                source.meta.id to res
            }
        }.awaitAll().toMap()
    }
}
