package com.deathknell.vellumnovel.ui.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.media.MediaKind
import com.deathknell.vellumnovel.data.media.MediaSection
import com.deathknell.vellumnovel.data.taste.DiscoverAsk
import com.deathknell.vellumnovel.ui.components.AppUpdateDialog
import com.deathknell.vellumnovel.ui.components.BulkImportSheet
import com.deathknell.vellumnovel.ui.components.ContentLook
import com.deathknell.vellumnovel.ui.components.LocalContentLook
import com.deathknell.vellumnovel.ui.components.asksAboutUpdate
import com.deathknell.vellumnovel.ui.screens.DiscoverScreen
import com.deathknell.vellumnovel.ui.screens.LibraryScreen
import com.deathknell.vellumnovel.ui.screens.NovelDetailScreen
import com.deathknell.vellumnovel.ui.screens.ReaderScreen
import com.deathknell.vellumnovel.ui.screens.RecentScreen
import com.deathknell.vellumnovel.ui.screens.media.MediaDownloadsScreen
import com.deathknell.vellumnovel.ui.screens.media.MediaItemScreen
import com.deathknell.vellumnovel.ui.screens.media.MediaPluginListScreen
import com.deathknell.vellumnovel.ui.screens.media.MediaScreen
import com.deathknell.vellumnovel.ui.screens.media.MyMediaPluginsScreen
import com.deathknell.vellumnovel.ui.screens.media.PictureReaderScreen
import com.deathknell.vellumnovel.ui.screens.media.PlayerActivity
import com.deathknell.vellumnovel.ui.screens.media.SiteScreen
import com.deathknell.vellumnovel.ui.screens.more.AboutScreen
import com.deathknell.vellumnovel.ui.screens.more.AddPluginsScreen
import com.deathknell.vellumnovel.ui.screens.more.AlreadyReadScreen
import com.deathknell.vellumnovel.ui.screens.more.AppearanceScreen
import com.deathknell.vellumnovel.ui.screens.more.BackupScreen
import com.deathknell.vellumnovel.ui.screens.more.CleanupScreen
import com.deathknell.vellumnovel.ui.screens.more.ContentReviewScreen
import com.deathknell.vellumnovel.ui.screens.more.ContentScreen
import com.deathknell.vellumnovel.ui.screens.more.FindSourcesScreen
import com.deathknell.vellumnovel.ui.screens.more.HelpScreen
import com.deathknell.vellumnovel.ui.screens.more.MORE_IMPORT
import com.deathknell.vellumnovel.ui.screens.more.MoreScreen
import com.deathknell.vellumnovel.ui.screens.more.MyPluginsScreen
import com.deathknell.vellumnovel.ui.screens.more.NsfwKindsScreen
import com.deathknell.vellumnovel.ui.screens.more.PluginListScreen
import com.deathknell.vellumnovel.ui.screens.more.ReadingSettingsScreen
import com.deathknell.vellumnovel.ui.screens.more.SourcesScreen
import com.deathknell.vellumnovel.ui.screens.more.StatsScreen
import com.deathknell.vellumnovel.ui.screens.more.StorageScreen
import com.deathknell.vellumnovel.ui.screens.more.TasteScreen
import com.deathknell.vellumnovel.ui.screens.more.TextFixesScreen
import com.deathknell.vellumnovel.ui.screens.more.UpdateChecksScreen
import com.deathknell.vellumnovel.ui.theme.Section
import com.deathknell.vellumnovel.ui.theme.SectionTheme
import com.deathknell.vellumnovel.ui.theme.sectionBackground
import kotlinx.coroutines.launch

private data class NavTab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    NavTab(Routes.LIBRARY, "Novels", Icons.AutoMirrored.Rounded.LibraryBooks),
    NavTab(Routes.COMICS, "Comics", Icons.Rounded.AutoStories),
    NavTab(Routes.WATCH, "Watch", Icons.Rounded.PlayCircle),
    NavTab(Routes.RECENT, "Recent", Icons.Rounded.History),
    NavTab(Routes.MORE, "More", Icons.Rounded.MoreHoriz)
)

/** Pages that sit on a tab, so the bar shows under them. Browse for novels sits on the Novels tab. */
private val tabPages = tabs.map { it.route } + Routes.DISCOVER

private fun mediaSectionOf(entry: NavBackStackEntry): MediaSection? = MediaSection.entries.firstOrNull { it.name == entry.arguments?.getString("section") }

/** The tab a page belongs to. */
private fun tabOf(route: String): String = if (route == Routes.DISCOVER) Routes.LIBRARY else route

/** Which section's look a page wears. */
internal fun sectionOf(route: String?, mediaKey: String? = null, container: AppContainer? = null): Section = when (route) {
    Routes.COMICS, Routes.MEDIA_READ -> Section.COMICS
    Routes.WATCH -> Section.WATCH
    Routes.MEDIA_ITEM, Routes.MEDIA_SITE -> {
        val kind = mediaKey?.let { container?.media?.item(it)?.kind }?.let { MediaKind.of(it) }
        if (kind?.isVideo == true) Section.WATCH else Section.COMICS
    }
    else -> Section.NOVELS
}

private fun NavHostController.openTab(route: String) {
    navigate(route) {
        popUpTo(Routes.LIBRARY) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** Opens Discover itself, not a novel page that was left open on its tab, so it can show what was asked for. */
private fun NavHostController.openDiscoverPage() {
    navigate(Routes.DISCOVER) {
        popUpTo(Routes.LIBRARY)
        launchSingleTop = true
    }
}

@Composable
fun VellumNavGraph(
    container: AppContainer,
    hasAllFilesAccess: Boolean,
    pendingSharedUrlTick: Int,
    onRequestAllFilesAccess: () -> Unit,
    onImportMultipleBooks: () -> Unit,
    onImportFolder: () -> Unit,
    onImportQuickNovelBackup: () -> Unit,
    onPickExtensionJsonFile: () -> Unit,
    onLinkLocalEpubToNovel: (String) -> Unit
) {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val prefs by container.preferencesStore.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferences())
    val ratings by container.contentRatings.ratings.collectAsStateWithLifecycle()

    var showImport by remember { mutableStateOf(false) }

    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route ?: Routes.LIBRARY
    val showTabs = route in tabPages
    val section = sectionOf(route, backStack?.arguments?.getString("key"), container)

    val message: (String) -> Unit = { text ->
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(text)
        }
    }
    val back: () -> Unit = { nav.popBackStack() }
    val openNovel: (String) -> Unit = { id -> nav.navigate(Routes.detail(id)) }
    val context = LocalContext.current
    // Pictures open in the reader here, videos on the player's own full screen.
    val openMediaPart: (com.deathknell.vellumnovel.data.media.MediaItem, Int) -> Unit = { item, part ->
        container.media.remember(listOf(item))
        container.media.markOpened(item)
        if (MediaKind.of(item.kind)?.isVideo == true) PlayerActivity.open(context, item, part)
        else nav.navigate(Routes.mediaRead(item.key, part))
    }

    // What a row on the More page or an answer on the Help page opens.
    val openPage: (String) -> Unit = { target ->
        when {
            target == MORE_IMPORT -> showImport = true
            tabs.any { it.route == target } -> nav.openTab(target)
            else -> nav.navigate(target) { launchSingleTop = true }
        }
    }

    // A shared link or a vellumnovel:// link opens the page that deals with it.
    LaunchedEffect(pendingSharedUrlTick) {
        val session = container.sessionState
        val page = session.pendingRoute
        session.pendingRoute = null
        when {
            page != null && tabs.any { it.route == page } -> nav.openTab(page)
            page != null -> nav.navigate(page) { launchSingleTop = true }
            session.pendingSharedText != null -> nav.openDiscoverPage()
            !session.pendingExtensionRepoUrl.isNullOrBlank() ||
                !session.pendingExtensionSourceUrl.isNullOrBlank() ->
                nav.navigate(Routes.SOURCES) { launchSingleTop = true }
        }
    }

    val look = remember(ratings, prefs.content.coverMode) {
        ContentLook(
            nsfwIds = ratings.values.filter { it.effective == ContentRating.NSFW }.mapTo(HashSet()) { it.novelId },
            coverMode = prefs.content.coverMode
        )
    }

    CompositionLocalProvider(LocalContentLook provides look) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            // Eased between sections, so going from paper to a black page never flashes.
            color = sectionBackground(section, MaterialTheme.colorScheme.background),
            contentColor = MaterialTheme.colorScheme.onBackground
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = nav,
                        startDestination = Routes.LIBRARY,
                        enterTransition = { fadeIn(tween(220)) },
                        exitTransition = { fadeOut(tween(180)) }
                    ) {
                        composable(Routes.LIBRARY) {
                            LibraryScreen(
                                container = container,
                                onOpenNovel = openNovel,
                                onResumeReading = { id, ch -> nav.navigate(Routes.reader(id, ch)) },
                                onGoDiscover = { nav.openTab(Routes.DISCOVER) },
                                onOpenImportHub = { showImport = true },
                                onMessage = message,
                                onOpenSorting = { nav.navigate(Routes.CONTENT_REVIEW) },
                                onOpenKinds = { nav.navigate(Routes.NSFW_KINDS) },
                                onChangeSource = { nav.navigate(Routes.FIND_SOURCES) },
                                onOpenBackup = { nav.navigate(Routes.BACKUP) }
                            )
                        }
                        composable(Routes.DISCOVER) {
                            DiscoverScreen(
                                container = container,
                                onOpenNovel = openNovel,
                                onOpenTaste = { nav.navigate(Routes.TASTE) },
                                onOpenSources = { nav.navigate(Routes.SOURCES) },
                                onMessage = message,
                                onOpenLibrary = { nav.openTab(Routes.LIBRARY) }
                            )
                        }
                        composable(Routes.RECENT) {
                            RecentScreen(
                                container = container,
                                onReadChapter = { id, ch -> nav.navigate(Routes.reader(id, ch)) },
                                onOpenNovel = openNovel,
                                onMessage = message,
                                onFindNovels = { nav.openTab(Routes.DISCOVER) },
                                onOpenLibrary = { nav.openTab(Routes.LIBRARY) }
                            )
                        }
                        composable(Routes.COMICS) {
                            SectionTheme(Section.COMICS) { MediaTab(container, MediaSection.COMICS, nav, openMediaPart) }
                        }
                        composable(Routes.WATCH) {
                            SectionTheme(Section.WATCH) { MediaTab(container, MediaSection.WATCH, nav, openMediaPart) }
                        }
                        composable(Routes.MEDIA_ITEM, arguments = listOf(navArgument("key") { type = NavType.StringType })) { entry ->
                            val key = entry.arguments?.getString("key").orEmpty()
                            SectionTheme(sectionOf(Routes.MEDIA_ITEM, key, container)) {
                                MediaPage {
                                    MediaItemScreen(
                                        center = container.media,
                                        itemKey = key,
                                        onBack = back,
                                        onOpenPart = { item, part -> openMediaPart(item, part) },
                                        onOpenPage = { url -> nav.navigate(Routes.mediaSite("Page", url)) },
                                        onMessage = message
                                    )
                                }
                            }
                        }
                        composable(Routes.MEDIA_DOWNLOADS, arguments = listOf(navArgument("section") { type = NavType.StringType })) { entry ->
                            val section = mediaSectionOf(entry) ?: MediaSection.COMICS
                            SectionTheme(if (section.isVideo) Section.WATCH else Section.COMICS) {
                                MediaPage {
                                    MediaDownloadsScreen(
                                        center = container.media, start = section, onBack = back, onMessage = message,
                                        onOpenItem = { item -> container.media.remember(listOf(item)); nav.navigate(Routes.mediaItem(item.key)) }
                                    )
                                }
                            }
                        }
                        composable(
                            Routes.MEDIA_READ,
                            arguments = listOf(navArgument("key") { type = NavType.StringType }, navArgument("part") { type = NavType.IntType })
                        ) { entry ->
                            SectionTheme(Section.COMICS) {
                                MediaPage {
                                    PictureReaderScreen(
                                        center = container.media,
                                        itemKey = entry.arguments?.getString("key").orEmpty(),
                                        startPart = entry.arguments?.getInt("part") ?: 0,
                                        onBack = back,
                                        onOpenPage = { url -> nav.navigate(Routes.mediaSite("Page", url)) }
                                    )
                                }
                            }
                        }
                        composable(
                            Routes.MEDIA_SITE,
                            arguments = listOf(
                                navArgument("name") { type = NavType.StringType; defaultValue = "" },
                                navArgument("url") { type = NavType.StringType; defaultValue = "" },
                                navArgument("source") { type = NavType.StringType; defaultValue = "" }
                            )
                        ) { entry ->
                            val source = entry.arguments?.getString("source").orEmpty()
                            val video = container.media.source(source)?.mediaKind?.isVideo == true
                            SectionTheme(if (video) Section.WATCH else Section.COMICS) {
                                MediaPage {
                                    SiteScreen(entry.arguments?.getString("name").orEmpty(), entry.arguments?.getString("url").orEmpty(), onClose = back,
                                        onVisited = { url -> if (source.isNotBlank()) container.media.store.settings { it.copy(siteLast = it.siteLast + (source to url)) } })
                                }
                            }
                        }
                        composable(Routes.MORE) {
                            MoreScreen(container, onOpen = openPage)
                        }
                        composable(Routes.APPEARANCE) { AppearanceScreen(container, back) }
                        composable(Routes.READING) { ReadingSettingsScreen(container, back, message) }
                        composable(Routes.CONTENT) {
                            ContentScreen(
                                container, back, message,
                                onReview = { nav.navigate(Routes.CONTENT_REVIEW) },
                                onOpenKinds = { nav.navigate(Routes.NSFW_KINDS) },
                                onOpenNovel = openNovel
                            )
                        }
                        composable(Routes.NSFW_KINDS) { NsfwKindsScreen(container, back, message) }
                        composable(Routes.CONTENT_REVIEW) { ContentReviewScreen(container, back, message, onOpenNovel = openNovel) }
                        composable(Routes.TASTE) {
                            TasteScreen(container, back, message, onOpenAlreadyRead = { nav.navigate(Routes.ALREADY_READ) })
                        }
                        composable(Routes.ALREADY_READ) { AlreadyReadScreen(container, back, message) }
                        // One page for all sources. The routes only differ in the tab that is open first.
                        fun sourcesAt(route: String, start: (NavBackStackEntry) -> Section) = composable(route) { entry ->
                            SourcesScreen(
                                container, back, message,
                                onOpenSource = { id ->
                                    container.sessionState.discoverAsk = DiscoverAsk.Site(id)
                                    nav.openDiscoverPage()
                                },
                                onPickSourceFile = onPickExtensionJsonFile,
                                onOpenPluginList = { nav.navigate(Routes.pluginList(it)) },
                                onOpenMyPlugins = { nav.navigate(Routes.MY_PLUGINS) },
                                onOpenMediaList = { section, id -> nav.navigate(Routes.mediaPluginList(section.name, id)) },
                                onOpenMyMediaPlugins = { nav.navigate(Routes.myMediaPlugins(it.name)) },
                                start = remember { start(entry) },
                                testPicks = true
                            )
                        }
                        sourcesAt(Routes.SOURCES) { Section.NOVELS }
                        sourcesAt(Routes.OLD_MEDIA_SOURCES) { Section.COMICS }
                        sourcesAt(Routes.SOURCES_OF) { entry -> Section.entries.firstOrNull { it.name == entry.arguments?.getString("section") } ?: Section.NOVELS }
                        listOf(Routes.OLD_MEDIA_PLUGIN_LIST, Routes.MEDIA_PLUGIN_LIST).forEach { route ->
                            composable(route) { entry ->
                                MediaPluginListScreen(
                                    manager = container.mediaPlugins,
                                    listId = entry.arguments?.getString("listId").orEmpty(),
                                    section = mediaSectionOf(entry),
                                    onBack = back,
                                    onMessage = message
                                )
                            }
                        }
                        composable(Routes.MY_MEDIA_PLUGINS) { entry ->
                            MyMediaPluginsScreen(container.mediaPlugins, mediaSectionOf(entry) ?: MediaSection.COMICS, back, message)
                        }
                        composable(
                            route = Routes.PLUGIN_LIST,
                            arguments = listOf(navArgument("listId") { type = NavType.StringType })
                        ) { entry -> PluginListScreen(container, entry.arguments?.getString("listId").orEmpty(), back, message, onAddMany = { nav.navigate(Routes.addPlugins(it)) }) }
                        composable(
                            route = Routes.ADD_PLUGINS,
                            arguments = listOf(navArgument("listId") { type = NavType.StringType })
                        ) { entry -> AddPluginsScreen(container, entry.arguments?.getString("listId").orEmpty(), back, message) }
                        composable(Routes.MY_PLUGINS) {
                            MyPluginsScreen(container, back, message, onOpenSource = { id ->
                                container.sessionState.discoverAsk = DiscoverAsk.Site(id)
                                nav.openDiscoverPage()
                            })
                        }
                        composable(Routes.FIND_SOURCES) { FindSourcesScreen(container, back, openNovel, message) }
                        composable(Routes.UPDATE_CHECKS) { UpdateChecksScreen(container, back, message) }
                        composable(Routes.BACKUP) {
                            BackupScreen(container, back, message, onAllowFiles = onRequestAllFilesAccess)
                        }
                        composable(Routes.STORAGE) {
                            StorageScreen(container, back, message, onOpenCleanup = { nav.navigate(Routes.CLEANUP) }, onOpenDownloads = { nav.navigate(Routes.mediaDownloads(MediaSection.COMICS.name)) })
                        }
                        composable(Routes.CLEANUP) {
                            CleanupScreen(container, hasAllFilesAccess, onRequestAllFilesAccess, back, message)
                        }
                        composable(Routes.TEXT_FIXES) { TextFixesScreen(container, back, message) }
                        composable(Routes.STATS) { StatsScreen(container, back) }
                        composable(Routes.HELP) { HelpScreen(back, openPage) }
                        composable(Routes.ABOUT) { AboutScreen(back, message, container.care) }
                        composable(
                            route = Routes.DETAIL,
                            arguments = listOf(navArgument("novelId") { type = NavType.StringType })
                        ) { entry ->
                            val novelId = entry.arguments?.getString("novelId").orEmpty()
                            NovelDetailScreen(
                                container = container,
                                novelId = novelId,
                                onBack = back,
                                onReadChapter = { ch -> nav.navigate(Routes.reader(novelId, ch)) },
                                onLinkLocalEpub = { onLinkLocalEpubToNovel(novelId) },
                                onSearchOpenSources = { title ->
                                    container.sessionState.discoverAsk = DiscoverAsk.Search(title, linkFor = novelId)
                                    nav.openDiscoverPage()
                                },
                                onSearchTag = { _, tag ->
                                    container.sessionState.discoverAsk = DiscoverAsk.Tag(tag)
                                    nav.openDiscoverPage()
                                },
                                onOpenSimilarNovel = openNovel,
                                onMessage = message
                            )
                        }
                        composable(
                            route = Routes.READER,
                            arguments = listOf(
                                navArgument("novelId") { type = NavType.StringType },
                                navArgument("chapterIndex") { type = NavType.IntType }
                            )
                        ) { entry ->
                            val reading = entry.arguments?.getString("novelId")
                            DisposableEffect(reading) {
                                container.readingNow = reading
                                onDispose { if (container.readingNow == reading) container.readingNow = null }
                            }
                            ReaderScreen(
                                container = container,
                                novelId = entry.arguments?.getString("novelId").orEmpty(),
                                initialChapterIndex = entry.arguments?.getInt("chapterIndex") ?: 0,
                                onBack = back,
                                onMessage = message,
                                onOpenBook = {
                                    nav.navigate(Routes.detail(entry.arguments?.getString("novelId").orEmpty())) {
                                        popUpTo(entry.destination.id) { inclusive = true }
                                        launchSingleTop = true
                                    }
                                }
                            )
                        }
                    }

                    SnackbarHost(
                        hostState = snackbar,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .then(if (showTabs) Modifier else Modifier.navigationBarsPadding())
                            .imePadding()
                            .padding(12.dp)
                    )
                }
                // Sits under the page and not over it, so it never covers a row or a button.
                if (showTabs) VellumBottomBar(currentRoute = route, onSelect = { nav.openTab(it) })
            }
        }
    }

    // Asked on the four tabs only, never over a page someone is reading.
    val update by container.care.appUpdates.state.collectAsStateWithLifecycle()
    val careNotes by container.care.state.notes.collectAsStateWithLifecycle()
    if ((showTabs || update.wanted) && !showImport && asksAboutUpdate(update, careNotes.appLater)) {
        val updates = container.care.appUpdates
        AppUpdateDialog(update, onUpdate = updates::update, onLater = updates::later, onStop = updates::stop)
    }

    if (showImport) {
        BulkImportSheet(
            hasAllFilesAccess = hasAllFilesAccess,
            autoFixConfig = prefs.autoFixConfig,
            coordinator = container.bulkImportCoordinator,
            onRequestAllFilesAccess = onRequestAllFilesAccess,
            onPickSafFolder = onImportFolder,
            onPickMultiFiles = onImportMultipleBooks,
            onPickBackupFile = onImportQuickNovelBackup,
            onDismiss = { showImport = false }
        )
    }
}

/** Comics and Watch pages paint their own dark page under them, whatever the app's look is. */
@Composable
private fun MediaPage(content: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground, modifier = Modifier.fillMaxSize()) { content() }
}

@Composable
private fun MediaTab(
    container: AppContainer,
    section: MediaSection,
    nav: NavHostController,
    openMediaPart: (com.deathknell.vellumnovel.data.media.MediaItem, Int) -> Unit
) {
    MediaPage {
        MediaScreen(
            center = container.media,
            section = section,
            onOpenItem = { item -> container.media.remember(listOf(item)); nav.navigate(Routes.mediaItem(item.key)) },
            onResume = { p -> openMediaPart(p.item, p.partIndex) },
            onOpenSite = { source, url -> nav.navigate(Routes.mediaSite(source.name, url, source.id)) },
            onOpenSources = { nav.navigate(Routes.sources(section.name)) },
            onOpenDownloads = { nav.navigate(Routes.mediaDownloads(section.name)) }
        )
    }
}

/** Five tabs, each always with its name. The bar takes the colours of the section it is under. */
@Composable
internal fun VellumBottomBar(currentRoute: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val section = sectionOf(currentRoute)
    SectionTheme(section) {
        val colors = MaterialTheme.colorScheme
        val bar by animateColorAsState(colors.surfaceContainer, tween(360), label = "bar")
        val pill by animateColorAsState(colors.secondaryContainer, tween(360), label = "bar pill")
        NavigationBar(
            modifier = modifier,
            containerColor = bar,
            tonalElevation = 0.dp
        ) {
            val here = tabOf(currentRoute)
            // Keeps the mark of the first and the last tab off the edge of the screen.
            Spacer(Modifier.width(0.dp))
            tabs.forEach { tab ->
                val selected = here == tab.route
                NavigationBarItem(
                    selected = selected,
                    onClick = { if (currentRoute != tab.route) onSelect(tab.route) },
                    icon = { Icon(tab.icon, contentDescription = null) },
                    label = { Text(tab.label, style = MaterialTheme.typography.labelMedium, maxLines = 1) },
                    alwaysShowLabel = true,
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = colors.onSecondaryContainer,
                        indicatorColor = pill,
                        selectedTextColor = colors.onSurface,
                        unselectedIconColor = colors.onSurfaceVariant,
                        unselectedTextColor = colors.onSurfaceVariant
                    )
                )
            }
            Spacer(Modifier.width(0.dp))
        }
    }
}
