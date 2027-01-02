package com.deathknell.vellumnovel

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.deathknell.vellumnovel.audio.TtsController
import com.deathknell.vellumnovel.data.content.ContentRatingRepository
import com.deathknell.vellumnovel.data.content.NsfwKinds
import com.deathknell.vellumnovel.data.edits.NovelEdits
import com.deathknell.vellumnovel.data.engine.DictionaryService
import com.deathknell.vellumnovel.data.engine.LibraryTidy
import com.deathknell.vellumnovel.data.engine.LocalBookImporter
import com.deathknell.vellumnovel.data.engine.MetadataAutoFixer
import com.deathknell.vellumnovel.data.engine.SampleLibrarySeeder
import com.deathknell.vellumnovel.data.extensions.ExtensionManager
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.PreferencesStore
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.migration.BulkImportCoordinator
import com.deathknell.vellumnovel.data.migration.BulkMover
import com.deathknell.vellumnovel.data.migration.SourceMigrationEngine
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.network.WebPageSites
import com.deathknell.vellumnovel.data.plugins.PluginManager
import com.deathknell.vellumnovel.data.plugins.PluginPictures
import com.deathknell.vellumnovel.data.plugins.PluginTests
import com.deathknell.vellumnovel.data.repository.LibraryRepository
import com.deathknell.vellumnovel.data.repository.ReaderRepository
import com.deathknell.vellumnovel.data.sources.NovelSource
import com.deathknell.vellumnovel.data.sources.Pins
import com.deathknell.vellumnovel.data.sources.SourceRegistry
import com.deathknell.vellumnovel.data.taste.DiscoverAsk
import com.deathknell.vellumnovel.data.taste.DiscoverRepository
import com.deathknell.vellumnovel.data.taste.ReadTitleRepository
import com.deathknell.vellumnovel.data.work.BookDeleter
import com.deathknell.vellumnovel.data.work.CareCenter
import com.deathknell.vellumnovel.data.work.DeleteState
import com.deathknell.vellumnovel.data.work.PluginSetup
import com.deathknell.vellumnovel.data.work.SetupKeeper
import com.deathknell.vellumnovel.data.work.WorkAlerts
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Retains UI filter/scroll/search state across bottom-tab switches without ViewModel boilerplate. */
class AppSessionState {
    var selectedShelfKey: String = "ALL" // "ALL", "DOWNLOADS", "NEEDS_EPUB", or "CAT:<id>"
    /** Text shared from another app. Observable, so Discover also notices it while it is already open. */
    var pendingSharedText: String? by mutableStateOf(null)
    /** What another page wants Discover to show. */
    var discoverAsk: DiscoverAsk? by mutableStateOf(null)
    var pendingExtensionRepoUrl: String? = null
    var pendingExtensionSourceUrl: String? = null
    /** A page MainActivity wants opened, see [com.deathknell.vellumnovel.ui.navigation.Routes]. */
    var pendingRoute: String? = null
}

class AppContainer(application: Application) {
    val appScope: CoroutineScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> }
    )
    val sessionState: AppSessionState = AppSessionState()
    val database: VellumDatabase = VellumDatabase.getInstance(application)
    val preferencesStore: PreferencesStore = PreferencesStore(application)
    val httpClient: ResilientHttpClient = ResilientHttpClient(
        database.sourceHealthDao(), openedSites = WebPageSites(application)
    )
    val pluginLibs: com.deathknell.vellumnovel.data.plugins.PluginLibs = com.deathknell.vellumnovel.data.plugins.PluginLibs { name ->
        application.assets.open("plugin-libs/$name").bufferedReader().use { it.readText() }
    }
    val plugins: PluginManager = PluginManager.create(application, httpClient, appScope, pluginLibs)
    val sourceRegistry: SourceRegistry = SourceRegistry(
        httpClient = httpClient,
        customFeedDao = database.customFeedDao(),
        installedExtensionDao = database.installedExtensionDao(),
        appScope = appScope,
        switchedOff = preferencesStore.preferencesFlow.map { it.sourcesOff }.distinctUntilChanged(),
        plugins = plugins,
        pinned = preferencesStore.preferencesFlow.map { Pins(it.sourcesPinned, it.pinnedOnly) }.distinctUntilChanged()
    )
    val pluginTests: PluginTests = PluginTests(application.filesDir.resolve("added_plugins/tests.json"), appScope, { plugins.tryOut(it) })
    /** The sites the app recommends, tried on this phone. */
    val novelPicks: com.deathknell.vellumnovel.data.sources.NovelPickTester by lazy {
        com.deathknell.vellumnovel.data.sources.NovelPickTester(
            application.filesDir.resolve("added_plugins/picks.json"), appScope, { sourceRegistry.byId(it) }, plugins
        )
    }
    val extensionManager: ExtensionManager = ExtensionManager(
        database, httpClient, sourceRegistry, appScope, application.filesDir.resolve("source_lists")
    )
    val metadataAutoFixer: MetadataAutoFixer = MetadataAutoFixer(httpClient)
    val dictionaryService: DictionaryService = DictionaryService(database.dictionaryCacheDao(), httpClient)
    val localBookImporter: LocalBookImporter = LocalBookImporter(application, database)
    val libraryRepository: LibraryRepository = LibraryRepository(application, database, sourceRegistry, metadataAutoFixer)
    val readerRepository: ReaderRepository = ReaderRepository(database, sourceRegistry)
    val bulkImportCoordinator: BulkImportCoordinator = BulkImportCoordinator(application, database, localBookImporter, appScope)
    val ttsController: TtsController by lazy { TtsController(application) }
    val contentRatings: ContentRatingRepository = ContentRatingRepository(database, appScope)
        .also { libraryRepository.onSourceMature = it::saveSourceRating }
    val nsfwKinds: NsfwKinds = NsfwKinds(database, contentRatings, appScope)
    val novelEdits: NovelEdits = NovelEdits(preferencesStore).also { own -> libraryRepository.onDetailsWritten = { own.reapply(database, it) } }
    val readTitles: ReadTitleRepository = ReadTitleRepository(database, appScope)
    /** The novel that is open in the reader. */
    @Volatile var readingNow: String? = null

    val bulkMover: BulkMover = BulkMover(
        appScope,
        library = { database.novelDao().getLibraryOnce() },
        sources = { sourceRegistry.refreshDynamicSources(); moveTargets() },
        isKnown = { sourceRegistry.byId(it) != null },
        byLink = { url -> sourceRegistry.routeUrl(url)?.let { site -> (discover.openLink(site, url) as? DiscoverRepository.LinkAnswer.Novel)?.found?.novel } },
        move = { novel, to -> SourceMigrationEngine.migrateNovelSource(database, sourceRegistry, novel.id, to, edits = novelEdits).isSuccess },
        isOffline = { ResilientHttpClient.looksOnline() == false },
        isBusy = { id -> id == readingNow || libraryRepository.downloads.value[id]?.isActive == true || ttsController.state.value.let { it.isActive && it.novelId == id } }
    )
    val bookDeleter: BookDeleter = BookDeleter(application, database, novelEdits, appScope, beforeBook = { id ->
        libraryRepository.cancelDownload(id)
        libraryRepository.dismissDownloadBanner(id)
    })
    private val mediaWork = kotlinx.coroutines.flow.MutableStateFlow<com.deathknell.vellumnovel.data.work.WorkText?>(null)
    val alerts: WorkAlerts = WorkAlerts(
        application, appScope, libraryRepository.downloads, bulkMover.state,
        titleOf = { id ->
            val hide = preferencesStore.preferencesFlow.first().content.hideNsfwInRecent && contentRatings.ratings.value[id]?.effective == ContentRating.NSFW
            database.novelDao().getById(id)?.title?.takeUnless { hide } ?: "a novel"
        },
        stopAll = { libraryRepository.cancelAllDownloads(); bulkMover.stop(); if (mediaWork.value != null) media.downloads.pauseAll() },
        media = mediaWork
    ).also { libraryRepository.onDownloadEnded = it::downloadEnded }

    /** Where a novel can be moved to: the sources that are on, pinned ones first. Feeds have nothing to search. */
    fun moveTargets(): List<NovelSource> = sourceRegistry.pins.value.choose(
        sourceRegistry.allSources.filter { it.meta.id in SourceMigrationEngine.DEFAULT_MIGRATION_SOURCES || it.meta.id.startsWith("ext_") }
    )

    val mediaPlugins: com.deathknell.vellumnovel.data.media.MediaPluginManager by lazy {
        com.deathknell.vellumnovel.data.media.MediaPluginManager.create(application, pluginLibs, plugins.network, appScope)
    }
    /** Manga, manhwa, anime and films. Its own small file, apart from the novel library. */
    val media: com.deathknell.vellumnovel.data.media.MediaCenter by lazy {
        com.deathknell.vellumnovel.data.media.MediaCenter(
            application, appScope, mediaPlugins = mediaPlugins, onWork = { mediaWork.value = it }, onDownloadsEnded = { alerts.mediaEnded(it) }
        )
    }
    val care: CareCenter = CareCenter(
        application, database, preferencesStore, libraryRepository, localBookImporter, bulkImportCoordinator, appScope,
        pluginIds = { plugins.installed.value.mapTo(HashSet()) { it.sourceId } },
        isMoving = { bulkMover.state.value.running || bookDeleter.state.value is DeleteState.Deleting },
        onCheckMedia = {
            media.newlyFound().map { (item, count) ->
                com.deathknell.vellumnovel.data.work.NewChapters(
                    item.key, item.title, count, isNsfw = media.isMature(item), isMedia = true, isVideo = com.deathknell.vellumnovel.data.media.MediaKind.of(item.kind)?.isVideo == true
                )
            }
        },
        mediaBytes = { media.downloads.list.value.sumOf { it.bytes } },
        pluginsNow = { PluginSetup.of(plugins, mediaPlugins) },
        bringBackPlugins = { setup.restore(it) }
    )
    /** Keeps sources, repos and settings where they outlive the app. */
    val setup: SetupKeeper by lazy {
        SetupKeeper(application, database, preferencesStore, plugins, mediaPlugins, media.store, appScope)
    }
    val discover: DiscoverRepository by lazy {
        DiscoverRepository({ sourceRegistry.allSources }, application.cacheDir.resolve("discover"), appScope, sourceRegistry::byId, pins = { sourceRegistry.pins.value })
    }
}

class VellumApplication : Application(), ImageLoaderFactory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        ResilientHttpClient.initFromContext(this)
        container = AppContainer(this)
        // Waits for an import to end: both together make the import take much longer.
        val maySort = combine(container.preferencesStore.preferencesFlow, container.bulkImportCoordinator.state) { p, adding ->
            p.content.sortAfterImport && !adding.isActive
        }.distinctUntilChanged()
        container.contentRatings.keepSorted(maySort)
        container.nsfwKinds.keepFilled(maySort)
        container.appScope.launch {
            SampleLibrarySeeder.seedIfNeeded(container.database)
            LibraryTidy.run(this@VellumApplication, container.database, container.preferencesStore) { container.contentRatings.startScan() }
        }
        container.care.start()
        container.appScope.launch { container.setup.start() }
        container.alerts.start()
    }

    override fun onTerminate() {
        super.onTerminate()
        VellumDatabase.closeInstance()
    }

    override fun newImageLoader(): ImageLoader = createImageLoader(allowHardware = true)

    internal fun createImageLoader(allowHardware: Boolean = true): ImageLoader {
        val coverOkHttp = container.httpClient.okHttpClient.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val original = chain.request()
                val host = original.url.host
                val req = original.newBuilder()
                    .header("User-Agent", com.deathknell.vellumnovel.data.media.MediaCoverStore.coverUserAgent(host))
                    .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
                    .apply {
                        if (original.header("Referer") == null) {
                            com.deathknell.vellumnovel.data.media.MediaCoverStore.coverReferer(host)?.let { header("Referer", it) }
                        }
                    }
                    .build()
                chain.proceed(req)
            }
            .build()

        return ImageLoader.Builder(this)
            .callFactory(PluginPictures.loader(coverOkHttp, container.plugins, container.mediaPlugins))
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.22)
                    .strongReferencesEnabled(true)
                    .weakReferencesEnabled(true)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("coil_cover_cache"))
                    .maxSizeBytes(80L * 1024 * 1024)
                    .build()
            }
            .respectCacheHeaders(false)
            .allowHardware(allowHardware)
            .allowRgb565(true)
            .bitmapFactoryMaxParallelism(4)
            .build()
    }
}
