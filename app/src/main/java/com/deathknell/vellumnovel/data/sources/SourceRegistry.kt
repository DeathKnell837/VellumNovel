package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.extensions.DynamicJsonSource
import com.deathknell.vellumnovel.data.extensions.ExtensionRepoParser
import com.deathknell.vellumnovel.data.local.CustomFeedDao
import com.deathknell.vellumnovel.data.local.InstalledExtensionDao
import com.deathknell.vellumnovel.data.local.InstalledExtensionEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.BrowserCheckRequiredException
import com.deathknell.vellumnovel.data.network.OfflineException
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.plugins.PluginManager
import com.deathknell.vellumnovel.data.plugins.PluginSource
import com.deathknell.vellumnovel.data.plugins.PluginTest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** The reader's favourite sources, and whether results come from those only. */
data class Pins(val ids: Set<String> = emptySet(), val only: Boolean = false) {
    /** Pinned ones first. With [only] nothing else, unless none of [sources] is pinned: an empty page helps nobody. */
    fun choose(sources: List<NovelSource>): List<NovelSource> {
        val (pinned, rest) = sources.partition { it.meta.id in ids }
        return if (only && pinned.isNotEmpty()) pinned else pinned + rest
    }
}

data class FederatedSearchResult(
    val sourceId: String,
    val sourceName: String,
    val novels: List<NovelEntity>,
    val error: String? = null,
    val siteCheck: BrowserCheckRequiredException? = null
)

class SourceRegistry(
    val httpClient: ResilientHttpClient,
    private val customFeedDao: CustomFeedDao,
    private val installedExtensionDao: InstalledExtensionDao? = null,
    appScope: CoroutineScope? = null,
    /** Built-in sources the reader switched off. */
    switchedOff: Flow<Set<String>> = flowOf(emptySet()),
    private val plugins: PluginManager? = null,
    pinned: Flow<Pins> = flowOf(Pins())
) {
    val scribbleHub = ScribbleHubSource(httpClient)
    val royalRoad = RoyalRoadSource(httpClient)
    /** Kept only so older tests and checks can still reach it. Not offered: WebNovel sells chapters. */
    val webNovel = WebNovelSource(httpClient)
    val rssSerial = RssSerialSource(httpClient) { customFeedDao.getEnabledOnce() }
    val opds = OpdsSource(httpClient) { customFeedDao.getEnabledOnce() }

    val gutenberg: GutenbergSource? = GutenbergSource.CONTACT.ifBlank { null }?.let { GutenbergSource(httpClient, it) }

    /** The sites the app reads by itself. */
    val sites: List<NovelSource> = listOfNotNull(royalRoad, scribbleHub, gutenberg)

    /** The sites plus the two kinds of feeds, which only show something once the reader added one. */
    val builtInSources: List<NovelSource> = sites + listOf(rssSerial, opds)

    private val _sourcesFlow = MutableStateFlow(sites)
    /** The sources that are switched on: what Discover and search look through. */
    val sourcesFlow: StateFlow<List<NovelSource>> = _sourcesFlow.asStateFlow()

    val allSources: List<NovelSource>
        get() = _sourcesFlow.value

    private val _pins = MutableStateFlow(Pins())
    val pins: StateFlow<Pins> = _pins.asStateFlow()

    /** Every source the reader added, also switched-off ones, so saved novels keep working. */
    @Volatile
    private var added: Map<String, NovelSource> = emptyMap()

    @Volatile
    private var off: Set<String> = emptySet()

    @Volatile
    private var feedKinds: Set<String> = emptySet()

    init {
        appScope?.launch(Dispatchers.IO) { pinned.collect { _pins.value = it } }
        appScope?.launch(Dispatchers.IO) {
            val extensions = installedExtensionDao?.observeAll() ?: flowOf(emptyList())
            val pluginSources = plugins?.sources ?: flowOf(emptyList<PluginSource>())
            combine(extensions, customFeedDao.observeAll(), switchedOff, pluginSources) { entities, feeds, hidden, _ ->
                off = hidden
                feedKinds = feeds.filter { it.enabled }.mapTo(HashSet()) { it.feedType.uppercase() }
                apply(entities)
            }.collect {}
        }
    }

    suspend fun refreshDynamicSources() {
        plugins?.loaded()
        apply(installedExtensionDao?.getAllOnce().orEmpty())
    }

    @Synchronized
    private fun apply(entities: List<InstalledExtensionEntity>) {
        val mine = entities.mapNotNull { e -> ExtensionRepoParser.decodeSpec(e.specJson).getOrNull()?.let { e to DynamicJsonSource(it, httpClient) } }
        // Always the newest ones, whoever called.
        val fromPlugins = plugins?.sources?.value.orEmpty()
        added = mine.associate { (_, source) -> source.meta.id to source } + fromPlugins.associateBy { it.meta.id }
        _sourcesFlow.value = sites.filter { it.meta.id !in off } +
            listOfNotNull(rssSerial.takeIf { "RSS" in feedKinds }, opds.takeIf { "OPDS" in feedKinds }) +
            mine.filter { (e, _) -> e.enabled }.map { it.second } + fromPlugins.filter { it.plugin.enabled }
    }

    /** Finds a source by id, switched on or off. Null for books on the phone and for sources that are gone. */
    fun byId(sourceId: String): NovelSource? =
        builtInSources.firstOrNull { it.meta.id == sourceId } ?: added[sourceId]

    /** The source behind a saved novel, or an error that says kindly why there is none. */
    fun requireOnline(sourceId: String): NovelSource = byId(sourceId) ?: throw PlainException(
        when {
            SourceNames.isOnPhone(sourceId) -> "This book is already on your phone."
            SourceNames.isRetired(sourceId) ->
                "The app doesn't get new chapters from ${SourceNames.of(sourceId)} anymore. Your saved chapters still open. " +
                    "To get the rest, move this novel to another source."
            else -> "The source of this novel isn't in the app anymore. Your saved chapters still open. " +
                "Add the source again, or move this novel to another one."
        },
        PlainError.Kind.SITE_GONE
    )

    /** Like [requireOnline], but right after the app starts it first waits for the added sources to be known. */
    suspend fun awaitOnline(sourceId: String): NovelSource {
        if (byId(sourceId) == null) refreshDynamicSources()
        return requireOnline(sourceId)
    }

    fun routeUrl(input: String): String? {
        val trimmed = input.trim()
        val lower = trimmed.lowercase()
        val builtIn = when {
            lower.contains("scribblehub.com/series/") || lower.contains("scribblehub.com/read/") -> "scribblehub"
            lower.contains("royalroad.com/fiction/") -> "royalroad"
            gutenberg != null && GutenbergSource.PAGE.containsMatchIn(trimmed) -> gutenberg.meta.id
            lower.startsWith("http") && (lower.contains(".xml") || lower.contains("/feed") || lower.contains("/rss")) -> "rss_serial"
            else -> null
        }
        if (builtIn != null) return builtIn
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return added.values
                .firstOrNull { (it is DynamicJsonSource && it.matchesHost(trimmed)) || (it is PluginSource && it.matchesHost(trimmed)) }
                ?.meta?.id
        }
        return null
    }

    suspend fun searchAll(query: String): List<FederatedSearchResult> = coroutineScope {
        allSources.map { source ->
            async {
                try {
                    FederatedSearchResult(source.meta.id, source.meta.displayName, source.search(query, page = 1))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    FederatedSearchResult(source.meta.id, source.meta.displayName, emptyList(), PlainError.of(e), PlainError.siteCheck(e))
                }
            }
        }.awaitAll()
    }

    suspend fun checkSourceHealth(source: NovelSource): Pair<Boolean, Long> =
        httpClient.headOk(source.meta.healthCheckUrl, source.meta.id, source.meta.displayName)

    /** The page that showed each source's human check last. Another page of the site may well have none. */
    private val checkPages = ConcurrentHashMap<String, String>()

    fun checkPage(source: NovelSource): String = checkPages[source.meta.id]
        ?: if (source is DynamicJsonSource) source.meta.webUrl else source.meta.healthCheckUrl.ifBlank { source.meta.webUrl }

    /**
     * Tries a source as a reader would, down to the text of a chapter. The answer is saved, so the
     * Sources page still shows it later. Being offline says nothing about the site and is thrown.
     */
    suspend fun check(source: NovelSource): SourceTrial {
        if (ResilientHttpClient.looksOnline() == false) throw OfflineException()
        val start = System.currentTimeMillis()
        val trial = SourceTrial.run(source)
        // Every page counts for how fast the site is, so four steps are not called slow.
        keepTrial(source.meta.id, source.meta.displayName, trial, (System.currentTimeMillis() - start) / 4)
        return trial
    }

    suspend fun keepTrial(id: String, name: String, trial: SourceTrial, latencyMs: Long = 0L) {
        val page = PlainError.siteCheck(trial.error)?.targetUrl
        if (page != null) checkPages[id] = page else checkPages.remove(id)
        httpClient.recordHealth(
            id, name, trial.works, latencyMs, trial.healthError(ResilientHttpClient.HEALTH_SITE_CHECK), tried = true
        )
    }

    /** What a test before adding found, so the Sources page knows it from the start. */
    suspend fun keepTest(sourceId: String, name: String, test: PluginTest) {
        if (test.checkPage.isNotEmpty()) checkPages[sourceId] = test.checkPage
        httpClient.recordHealth(sourceId, name, test.works, test.pageMs, test.healthError, tried = true)
    }

    suspend fun runHealthDiagnostics(): Map<String, Pair<Boolean, Long>> = coroutineScope {
        allSources.map { source -> async { source.meta.id to checkSourceHealth(source) } }.awaitAll().toMap()
    }
}
