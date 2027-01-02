package com.deathknell.vellumnovel

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.Settings
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.deathknell.vellumnovel.data.engine.BackupReader
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.migration.DirectStorageScanner
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.work.BackupState
import com.deathknell.vellumnovel.data.work.OpeningState
import com.deathknell.vellumnovel.data.work.UriSource
import com.deathknell.vellumnovel.data.work.WorkAlerts
import com.deathknell.vellumnovel.ui.navigation.Routes
import com.deathknell.vellumnovel.ui.navigation.VellumNavGraph
import com.deathknell.vellumnovel.ui.screens.reader.VolumeKeys
import com.deathknell.vellumnovel.ui.theme.VellumNovelTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private val container by lazy { (application as VellumApplication).container }
    private var prefsReady = false
    /** The novel a picked file belongs to. Kept over a restart, because the app may be closed while the file picker is open. */
    private var pendingLinkNovelId: String? = null
    private val hasAllFilesAccess = mutableStateOf(false)
    /** Goes up when [AppSessionState] holds something for the nav graph to open. */
    private val openTick = mutableIntStateOf(0)

    private val askStorage = registerForActivityResult(ActivityResultContracts.RequestPermission()) { refreshFileAccess() }

    private val askToNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { yes ->
        // Android threw away what was sent before the answer.
        if (yes) (application as VellumApplication).container.alerts.showAgain()
    }

    private val openFileAccessSettings = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { refreshFileAccess() }

    private val pickBooks = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isNotEmpty()) withPrefs { container.bulkImportCoordinator.importMultipleFiles(uris, it.autoFixConfig) }
    }

    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder: Uri? ->
        if (folder != null) withPrefs { container.bulkImportCoordinator.importFolderTree(folder, it.autoFixConfig) }
    }

    private val pickOtherAppBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) readOtherBackup(uri)
    }

    private val pickSourceFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) addSourcesFrom(uri)
    }

    private val pickLinkedBook = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val novelId = pendingLinkNovelId
        pendingLinkNovelId = null
        if (uri != null && novelId != null) container.care.opener.open(uri, linkTo = novelId)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        splash.setKeepOnScreenCondition { !prefsReady }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingLinkNovelId = savedInstanceState?.getString(KEY_LINK_NOVEL)
        refreshFileAccess()
        // After a restart the old intent is still here, but it was dealt with before.
        if (savedInstanceState == null) handleIntent(intent)

        setContent {
            val prefs by container.preferencesStore.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferences())
            val importing by container.bulkImportCoordinator.state.collectAsStateWithLifecycle()
            val backup by container.care.backups.state.collectAsStateWithLifecycle()
            val opening by container.care.opener.state.collectAsStateWithLifecycle()
            if (prefs.isLoaded) prefsReady = true

            val theme = prefs.themeFor(phoneIsDark = isSystemInDarkTheme())
            LaunchedEffect(theme.isDark) {
                val style = if (theme.isDark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }

            // A phone that goes to sleep slows long work down or ends it.
            val busy = importing.isActive || backup is BackupState.Working
            LaunchedEffect(busy) {
                if (busy) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }

            // The one moment to ask: something long has just begun, and a notification can say when it is done.
            val work by container.alerts.now.collectAsStateWithLifecycle()
            LaunchedEffect(work != null) {
                if (work != null && Build.VERSION.SDK_INT >= 33 && !WorkAlerts.mayNotify(this@MainActivity)) {
                    container.preferencesStore.runOnce("asked_for_work_notifications") { askToNotify.launch(Manifest.permission.POST_NOTIFICATIONS) }
                }
            }

            LaunchedEffect(opening) {
                when (val o = opening) {
                    is OpeningState.Done -> {
                        container.care.opener.handled()
                        say(o.message)
                        go(o.novelId?.let { Routes.detail(it) } ?: Routes.LIBRARY)
                    }
                    is OpeningState.Backup -> {
                        container.care.opener.handled()
                        container.care.backups.check(o.uri)
                        go(Routes.BACKUP)
                    }
                    else -> Unit
                }
            }

            VellumNovelTheme(themeMode = theme, dynamicColor = prefs.dynamicColor) {
                VellumNavGraph(
                    container = container,
                    hasAllFilesAccess = hasAllFilesAccess.value,
                    pendingSharedUrlTick = openTick.intValue,
                    onRequestAllFilesAccess = ::requestAllFilesAccess,
                    onImportMultipleBooks = { pickBooks.start(arrayOf("application/epub+zip", "text/plain", "application/json", "*/*")) },
                    onImportFolder = {
                        pickFolder.start(DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download/Epub"))
                    },
                    onImportQuickNovelBackup = { pickOtherAppBackup.start(arrayOf("application/json", "text/plain", "*/*")) },
                    onPickExtensionJsonFile = { pickSourceFile.start(arrayOf("application/json", "text/plain", "*/*")) },
                    onLinkLocalEpubToNovel = { novelId ->
                        pendingLinkNovelId = novelId
                        pickLinkedBook.start(arrayOf("application/epub+zip", "text/plain", "*/*"))
                    }
                )
                OpeningBookDialog(opening, onStop = { container.care.opener.cancel() }, onClose = { container.care.opener.handled() })
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_LINK_NOVEL, pendingLinkNovelId)
    }

    /** The volume keys reach the reader here, before a button or a closed sheet can hold them back. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        VolumeKeys.handle(event) || super.dispatchKeyEvent(event)

    override fun onResume() {
        super.onResume()
        refreshFileAccess()
        container.care.appUpdates.appOpened()
        container.appScope.launch { container.setup.refresh() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        when (intent?.action) {
            ACTION_OPEN_RECENT -> go(Routes.RECENT)
            ACTION_OPEN_LIBRARY -> go(Routes.LIBRARY)
            ACTION_OPEN_COMICS -> go(Routes.COMICS)
            ACTION_OPEN_WATCH -> go(Routes.WATCH)
            ACTION_OPEN_MOVES -> go(Routes.FIND_SOURCES)
            Intent.ACTION_VIEW -> {
                val uri = intent.data ?: return
                if (uri.scheme.equals("vellumnovel", ignoreCase = true)) openSourceLink(uri) else openBook(uri)
            }
            Intent.ACTION_SEND -> {
                val file = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                if (file != null) {
                    openBook(file)
                    return
                }
                val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                if (text.isBlank()) say("There is no link in what you shared.")
                else {
                    container.sessionState.pendingSharedText = text
                    openTick.intValue++
                }
            }
        }
    }

    private fun openBook(uri: Uri) {
        // Anyone can send an intent. A path into the app's own files is not something the reader opened.
        if (uri.scheme == "file" && uri.path.orEmpty().contains(packageName)) return
        if (container.care.opener.state.value is OpeningState.Working) say("Another book is still being added. Try again in a moment.")
        else container.care.opener.open(uri)
    }

    private fun openSourceLink(uri: Uri) {
        val address = uri.getQueryParameter("url").orEmpty().trim()
        if (address.isBlank()) return
        when (uri.host?.lowercase()) {
            "add-repo" -> container.sessionState.pendingExtensionRepoUrl = address
            "add-source" -> container.sessionState.pendingExtensionSourceUrl = address
            else -> return
        }
        openTick.intValue++
    }

    private fun go(route: String) {
        container.sessionState.pendingRoute = route
        openTick.intValue++
    }

    private fun addSourcesFrom(uri: Uri) {
        lifecycleScope.launch {
            try {
                val raw = withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)?.use { input ->
                        val bytes = input.readNBytesCompat(MAX_SOURCE_FILE + 1)
                        if (bytes.size > MAX_SOURCE_FILE) null else String(bytes, Charsets.UTF_8)
                    }
                } ?: throw PlainException("That file is not a list of sources.")
                val count = container.extensionManager.importFromTextOrUrl(raw).getOrThrow()
                say(if (count == 1) "1 source added" else "$count sources added")
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                say(PlainError.of(e))
            }
        }
    }

    /** The library's own add sheet asks for a list from another app, but readers pick our own backup there too. */
    private fun readOtherBackup(uri: Uri) {
        lifecycleScope.launch {
            val ours = withContext(Dispatchers.IO) {
                runCatching { BackupReader.kindOf(UriSource(this@MainActivity, uri)) }.getOrNull()
            }.let { it == BackupReader.FileKind.ZIP || it == BackupReader.FileKind.OLD_JSON }
            if (ours) {
                container.care.backups.check(uri)
                go(Routes.BACKUP)
            } else container.bulkImportCoordinator.importBackupUri(uri)
        }
    }

    private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (out.size() < limit) {
            val n = read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun withPrefs(block: (AppPreferences) -> Unit) {
        lifecycleScope.launch { block(container.preferencesStore.preferencesFlow.first()) }
    }

    private fun refreshFileAccess() {
        hasAllFilesAccess.value = DirectStorageScanner.hasAllFilesPermission(this)
    }

    private fun requestAllFilesAccess() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            askStorage.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
            return
        }
        val forThisApp = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", packageName, null))
        runCatching { openFileAccessSettings.launch(forThisApp) }
            .recoverCatching { openFileAccessSettings.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
            .onFailure { say("Open the phone's settings and look for \"All files access\".") }
    }

    /** A phone without a file picker must get a message, not a crash. */
    private fun <I> ActivityResultLauncher<I>.start(input: I) {
        runCatching { launch(input) }.onFailure { say("This phone has no app for picking files.") }
    }

    private fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    companion object {
        const val ACTION_OPEN_RECENT = "com.deathknell.vellumnovel.OPEN_RECENT"
        const val ACTION_OPEN_LIBRARY = "com.deathknell.vellumnovel.OPEN_LIBRARY"
        const val ACTION_OPEN_COMICS = "com.deathknell.vellumnovel.OPEN_COMICS"
        const val ACTION_OPEN_WATCH = "com.deathknell.vellumnovel.OPEN_WATCH"
        const val ACTION_OPEN_MOVES = "com.deathknell.vellumnovel.OPEN_MOVES"
        private const val KEY_LINK_NOVEL = "link_novel"
        private const val MAX_SOURCE_FILE = 4_000_000
    }
}

/** Shown while a book from another app is added, and when that did not work. */
@Composable
internal fun OpeningBookDialog(state: OpeningState, onStop: () -> Unit, onClose: () -> Unit) {
    when (state) {
        is OpeningState.Working -> AlertDialog(
            onDismissRequest = {},
            title = { Text(if (state.linking) "Adding the text" else "Adding your book", style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (state.fileName.isNotBlank()) {
                        Text(state.fileName, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("A long book can take a minute.", style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = { TextButton(onClick = onStop) { Text("Stop") } }
        )
        is OpeningState.Failed -> AlertDialog(
            onDismissRequest = onClose,
            title = { Text("This file could not be opened", style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (state.fileName.isNotBlank()) {
                        Text(state.fileName, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Text(state.message, style = MaterialTheme.typography.bodyLarge)
                }
            },
            confirmButton = { TextButton(onClick = onClose) { Text("OK") } }
        )
        else -> Unit
    }
}
