package com.deathknell.vellumnovel.ui.navigation

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.ui.components.BulkImportSheet
import com.deathknell.vellumnovel.ui.screens.AutoFixLabScreen
import com.deathknell.vellumnovel.ui.screens.DiscoverScreen
import com.deathknell.vellumnovel.ui.screens.LibraryScreen
import com.deathknell.vellumnovel.ui.screens.NovelDetailScreen
import com.deathknell.vellumnovel.ui.screens.ReaderScreen
import com.deathknell.vellumnovel.ui.screens.SettingsScreen
import com.deathknell.vellumnovel.ui.screens.UpdatesScreen
import kotlinx.coroutines.launch

private data class NavTab(val route: String, val label: String, val icon: ImageVector)

private val bottomTabs = listOf(
    NavTab("library", "Library", Icons.AutoMirrored.Rounded.LibraryBooks),
    NavTab("discover", "Discover", Icons.Rounded.Explore),
    NavTab("updates", "Updates", Icons.Rounded.Update),
    NavTab("autofix", "Auto-Fix", Icons.Rounded.AutoFixHigh),
    NavTab("settings", "Settings", Icons.Rounded.Settings)
)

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
    onLinkLocalEpubToNovel: (String) -> Unit,
    onExportBackup: () -> Unit,
    onRestoreBackup: () -> Unit
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val prefs by container.preferencesStore.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferences())

    var showImportHub by remember { mutableStateOf(false) }

    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route ?: "library"
    val showBottomBar = currentRoute in bottomTabs.map { it.route }

    val showMessage: (String) -> Unit = { msg ->
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(msg)
        }
    }

    // Auto-route ACTION_SEND shared novel URLs & vellumnovel:// extension deep links to Discover
    LaunchedEffect(pendingSharedUrlTick) {
        if (!container.sessionState.pendingSharedUrl.isNullOrBlank() ||
            !container.sessionState.pendingExtensionRepoUrl.isNullOrBlank() ||
            !container.sessionState.pendingExtensionSourceUrl.isNullOrBlank()
        ) {
            navController.navigate("discover") {
                popUpTo("library") { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            NavHost(
                navController = navController,
                startDestination = "library",
                enterTransition = { fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) },
                exitTransition = { fadeOut(spring(stiffness = Spring.StiffnessMediumLow)) }
            ) {
                composable("library") {
                    LibraryScreen(
                        container = container,
                        onOpenNovel = { id -> navController.navigate("detail/${Uri.encode(id)}") },
                        onResumeReading = { id, ch -> navController.navigate("reader/${Uri.encode(id)}/$ch") },
                        onGoDiscover = {
                            navController.navigate("discover") {
                                popUpTo("library") { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        onOpenImportHub = { showImportHub = true },
                        onMessage = showMessage
                    )
                }
                composable("discover") {
                    DiscoverScreen(
                        container = container,
                        onOpenNovel = { id -> navController.navigate("detail/${Uri.encode(id)}") },
                        onOpenImportHub = { showImportHub = true },
                        onPickExtensionJsonFile = onPickExtensionJsonFile,
                        onMessage = showMessage
                    )
                }
                composable("updates") {
                    UpdatesScreen(
                        container = container,
                        onReadChapter = { id, ch -> navController.navigate("reader/${Uri.encode(id)}/$ch") },
                        onOpenNovel = { id -> navController.navigate("detail/${Uri.encode(id)}") },
                        onMessage = showMessage
                    )
                }
                composable("autofix") {
                    AutoFixLabScreen(
                        container = container,
                        hasAllFilesAccess = hasAllFilesAccess,
                        onRequestAllFilesAccess = onRequestAllFilesAccess,
                        onMessage = showMessage
                    )
                }
                composable("settings") {
                    SettingsScreen(
                        container = container,
                        onOpenImportHub = { showImportHub = true },
                        onImportQuickNovelBackup = onImportQuickNovelBackup,
                        onOpenExtensions = {
                            container.sessionState.discoverSourceId = ""
                            container.sessionState.discoverFederated = false
                            container.sessionState.discoverShowExtensions = true
                            navController.navigate("discover") {
                                popUpTo("library") { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        onExportBackup = onExportBackup,
                        onRestoreBackup = onRestoreBackup,
                        onMessage = showMessage
                    )
                }
                composable(
                    route = "detail/{novelId}",
                    arguments = listOf(navArgument("novelId") { type = NavType.StringType }),
                    enterTransition = { slideInHorizontally { it / 6 } + fadeIn() },
                    popExitTransition = { slideOutHorizontally { it / 6 } + fadeOut() }
                ) { entry ->
                    val novelId = Uri.decode(entry.arguments?.getString("novelId").orEmpty())
                    NovelDetailScreen(
                        container = container,
                        novelId = novelId,
                        onBack = { navController.popBackStack() },
                        onReadChapter = { ch -> navController.navigate("reader/${Uri.encode(novelId)}/$ch") },
                        onLinkLocalEpub = { onLinkLocalEpubToNovel(novelId) },
                        onSearchOpenSources = { title ->
                            container.sessionState.discoverQuery = title
                            container.sessionState.discoverFederated = true
                            container.sessionState.discoverSourceId = ""
                            container.sessionState.pendingLinkTargetNovelId = novelId
                            navController.navigate("discover") {
                                popUpTo("library") { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        onSearchTag = { sourceId, tag ->
                            val isWeb = sourceId in setOf("scribblehub", "royalroad", "webnovel", "tapas", "ao3", "spacebattles", "inkitt", "wattpad") || sourceId.startsWith("ext_")
                            container.sessionState.discoverSourceId = if (isWeb) sourceId else ""
                            container.sessionState.discoverFederated = true
                            container.sessionState.discoverQuery = tag
                            container.sessionState.discoverResults = emptyList()
                            navController.navigate("discover") {
                                popUpTo("library") { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        onOpenSimilarNovel = { simId ->
                            navController.navigate("detail/${Uri.encode(simId)}")
                        },
                        onMessage = showMessage
                    )
                }
                composable(
                    route = "reader/{novelId}/{chapterIndex}",
                    arguments = listOf(
                        navArgument("novelId") { type = NavType.StringType },
                        navArgument("chapterIndex") { type = NavType.IntType }
                    )
                ) { entry ->
                    val novelId = Uri.decode(entry.arguments?.getString("novelId").orEmpty())
                    val chapterIndex = entry.arguments?.getInt("chapterIndex") ?: 0
                    ReaderScreen(
                        container = container,
                        novelId = novelId,
                        initialChapterIndex = chapterIndex,
                        onBack = { navController.popBackStack() },
                        onMessage = showMessage
                    )
                }
            }

            // 360dp-safe Morphing Active Capsule Floating Bottom Pill
            AnimatedVisibility(
                visible = showBottomBar,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                VellumFloatingBottomBar(
                    currentRoute = currentRoute,
                    onSelectRoute = { route ->
                        navController.navigate(route) {
                            popUpTo("library") { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                )
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(bottom = if (showBottomBar) 82.dp else 18.dp, start = 12.dp, end = 12.dp)
            )
        }
    }

    if (showImportHub) {
        BulkImportSheet(
            hasAllFilesAccess = hasAllFilesAccess,
            autoFixConfig = prefs.autoFixConfig,
            coordinator = container.bulkImportCoordinator,
            onRequestAllFilesAccess = onRequestAllFilesAccess,
            onPickSafFolder = onImportFolder,
            onPickMultiFiles = onImportMultipleBooks,
            onPickBackupFile = onImportQuickNovelBackup,
            onDismiss = { showImportHub = false },
            onMessage = showMessage
        )
    }
}

@Composable
internal fun VellumFloatingBottomBar(
    currentRoute: String,
    onSelectRoute: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
        shape = CircleShape,
        tonalElevation = 6.dp,
        shadowElevation = 10.dp,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
        modifier = modifier.fillMaxWidth().height(60.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            bottomTabs.forEach { tab ->
                val isSelected = currentRoute == tab.route
                val pillColor by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                    animationSpec = spring(stiffness = Spring.StiffnessMedium),
                    label = "navPill"
                )
                val fgColor by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    label = "navFg"
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .height(44.dp)
                        .clip(CircleShape)
                        .background(pillColor)
                        .clickable {
                            if (!isSelected) onSelectRoute(tab.route)
                        }
                        .semantics {
                            role = Role.Tab
                            selected = isSelected
                        }
                        .padding(horizontal = if (isSelected) 14.dp else 12.dp)
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = if (isSelected) null else tab.label,
                        tint = fgColor,
                        modifier = Modifier.size(22.dp)
                    )
                    if (isSelected) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = tab.label,
                            color = fgColor,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}
