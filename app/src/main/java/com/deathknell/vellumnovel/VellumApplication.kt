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
import com.deathknell.vellumnovel.data.engine.DictionaryService
import com.deathknell.vellumnovel.data.engine.LibraryTidy
import com.deathknell.vellumnovel.data.engine.LocalBookImporter
import com.deathknell.vellumnovel.data.engine.MetadataAutoFixer
import com.deathknell.vellumnovel.data.engine.SampleLibrarySeeder
import com.deathknell.vellumnovel.data.extensions.ExtensionManager
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.PreferencesStore
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.migration.BulkImportCoordinator
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.content.ContentRatingRepository
import com.deathknell.vellumnovel.data.repository.LibraryRepository
import com.deathknell.vellumnovel.data.repository.ReaderRepository
import com.deathknell.vellumnovel.data.sources.SourceRegistry
import com.deathknell.vellumnovel.data.taste.DiscoverRepository
import com.deathknell.vellumnovel.data.taste.ReadTitleRepository
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/** Retains UI filter/scroll/search state across bottom-tab switches without ViewModel boilerplate. */
class AppSessionState {
    var selectedShelfKey: String = "ALL" // "ALL", "DOWNLOADS", "NEEDS_EPUB", or "CAT:<id>"
    var librarySearchQuery: String = ""
    var librarySortIndex: Int = 0

    var discoverSourceId: String = "" // "" = QuickNovel-style Source Hub Grid
    var discoverFederated: Boolean = false
    var discoverShowExtensions: Boolean = false
    var discoverQuery: String = ""
    var discoverOrderBy: String? = null
    var discoverTag: String? = null
    var discoverListView: Boolean = true
    var discoverResults: List<NovelEntity> = emptyList()
    var discoverPage: Int = 1
    var pendingLinkTargetNovelId: String? = null
    /** Observable, so Discover also notices a shared link while it is already open. */
    var pendingSharedUrl: String? by mutableStateOf(null)
    var pendingExtensionRepoUrl: String? = null
    var pendingExtensionSourceUrl: String? = null
}

class AppContainer(application: Application) {
    val appScope: CoroutineScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> }
    )
    val sessionState: AppSessionState = AppSessionState()
    val database: VellumDatabase = VellumDatabase.getInstance(application)
    val preferencesStore: PreferencesStore = PreferencesStore(application)
    val httpClient: ResilientHttpClient = ResilientHttpClient(database.sourceHealthDao())
    val sourceRegistry: SourceRegistry = SourceRegistry(
        httpClient = httpClient,
        customFeedDao = database.customFeedDao(),
        installedExtensionDao = database.installedExtensionDao(),
        appScope = appScope,
        switchedOff = preferencesStore.preferencesFlow.map { it.sourcesOff }.distinctUntilChanged()
    )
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
    val readTitles: ReadTitleRepository = ReadTitleRepository(database, appScope)
    val discover: DiscoverRepository by lazy {
        DiscoverRepository({ sourceRegistry.allSources }, application.cacheDir.resolve("discover"), appScope)
    }
}

class VellumApplication : Application(), ImageLoaderFactory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        ResilientHttpClient.initFromContext(this)
        container = AppContainer(this)
        container.contentRatings.keepSorted(container.preferencesStore.preferencesFlow.map { it.content.sortAfterImport })
        container.appScope.launch {
            SampleLibrarySeeder.seedIfNeeded(container.database)
            LibraryTidy.run(this@VellumApplication, container.database, container.preferencesStore) { container.contentRatings.startScan() }
        }
    }

    override fun onTerminate() {
        super.onTerminate()
        VellumDatabase.closeInstance()
    }

    override fun newImageLoader(): ImageLoader {
        val coverOkHttp = container.httpClient.okHttpClient.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val original = chain.request()
                val req = original.newBuilder()
                    .header("User-Agent", ResilientHttpClient.effectiveUserAgent())
                    .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
                    .apply {
                        if (original.header("Referer") == null) {
                            header("Referer", "${original.url.scheme}://${original.url.host}/")
                        }
                    }
                    .build()
                chain.proceed(req)
            }
            .build()

        return ImageLoader.Builder(this)
            .okHttpClient { coverOkHttp }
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
            .allowHardware(true)
            .allowRgb565(true)
            .bitmapFactoryMaxParallelism(4)
            .crossfade(160)
            .build()
    }
}
