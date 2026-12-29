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
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.deathknell.vellumnovel.data.engine.LibraryBackupManager
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.migration.DirectStorageScanner
import com.deathknell.vellumnovel.ui.navigation.VellumNavGraph
import com.deathknell.vellumnovel.ui.screens.reader.VolumeKeys
import com.deathknell.vellumnovel.ui.theme.VellumNovelTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

class MainActivity : ComponentActivity() {

    private val container by lazy { (application as VellumApplication).container }
    private var prefsReady = false
    private var pendingLinkNovelId: String? = null
    private val hasAllFilesAccessState = mutableStateOf(false)
    private val sharedUrlTickState = mutableIntStateOf(0)

    private val readStorageLegacyLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasAllFilesAccessState.value = granted || DirectStorageScanner.hasAllFilesPermission(this)
    }

    private val allFilesSettingsLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        hasAllFilesAccessState.value = DirectStorageScanner.hasAllFilesPermission(this)
    }

    private val importMultiBookLauncher = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            lifecycleScope.launch {
                val prefs = container.preferencesStore.preferencesFlow.first()
                container.bulkImportCoordinator.importMultipleFiles(uris, prefs.autoFixConfig)
            }
        }
    }

    private val importFolderLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri: Uri? ->
        if (treeUri != null) {
            lifecycleScope.launch {
                val prefs = container.preferencesStore.preferencesFlow.first()
                container.bulkImportCoordinator.importFolderTree(treeUri, prefs.autoFixConfig)
            }
        }
    }

    private val importBackupLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            container.bulkImportCoordinator.importBackupUri(uri)
        }
    }

    private val pickExtensionJsonLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            lifecycleScope.launch {
                runCatching {
                    val raw = withContext(Dispatchers.IO) {
                        contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                            ?: error("Could not read file")
                    }
                    container.extensionManager.importFromTextOrUrl(raw).getOrThrow()
                }.onSuccess { count ->
                    toast("Installed $count custom source(s)!")
                }.onFailure { err ->
                    toast("Extension import failed: ${err.message}")
                }
            }
        }
    }

    private val linkLocalEpubLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val targetId = pendingLinkNovelId
        pendingLinkNovelId = null
        if (uri != null && targetId != null) {
            lifecycleScope.launch {
                val prefs = container.preferencesStore.preferencesFlow.first()
                val rules = container.database.replaceRuleDao().getActiveForNovel(targetId)
                val res = container.localBookImporter.importIntoExistingNovel(uri, targetId, prefs.autoFixConfig, rules)
                res.onSuccess { novel ->
                    toast("Linked \"${novel.title}\" (${novel.totalChapters} chapters)")
                }.onFailure {
                    toast("Link failed: ${it.message}")
                }
            }
        }
    }

    private val exportBackupLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) {
            lifecycleScope.launch {
                runCatching {
                    val json = LibraryBackupManager.exportFromDatabase(container.database)
                    withContext(Dispatchers.IO) {
                        contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                            ?: error("Could not open destination file")
                    }
                }.onSuccess {
                    toast("Library backup exported!")
                }.onFailure {
                    toast("Backup failed: ${it.message}")
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        splash.setKeepOnScreenCondition { !prefsReady }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        hasAllFilesAccessState.value = DirectStorageScanner.hasAllFilesPermission(this)

        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }

        setContent {
            val prefs by container.preferencesStore.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferences())
            val importState by container.bulkImportCoordinator.state.collectAsStateWithLifecycle()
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

            // Keep screen awake during 250-EPUB bulk imports so OS doesn't throttle IO
            LaunchedEffect(importState.isActive) {
                if (importState.isActive) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }

            VellumNovelTheme(themeMode = theme, dynamicColor = prefs.dynamicColor) {
                VellumNavGraph(
                    container = container,
                    hasAllFilesAccess = hasAllFilesAccessState.value,
                    pendingSharedUrlTick = sharedUrlTickState.intValue,
                    onRequestAllFilesAccess = { requestAllFilesAccess() },
                    onImportMultipleBooks = {
                        importMultiBookLauncher.launch(arrayOf("application/epub+zip", "text/plain", "application/json", "*/*"))
                    },
                    onImportFolder = {
                        val hintUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download/Epub")
                        } else null
                        importFolderLauncher.launch(hintUri)
                    },
                    onImportQuickNovelBackup = {
                        importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                    },
                    onPickExtensionJsonFile = {
                        pickExtensionJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                    },
                    onLinkLocalEpubToNovel = { novelId ->
                        pendingLinkNovelId = novelId
                        linkLocalEpubLauncher.launch(arrayOf("application/epub+zip", "text/plain", "*/*"))
                    },
                    onExportBackup = {
                        exportBackupLauncher.launch("vellumnovel-backup-${LocalDate.now()}.json")
                    },
                    onRestoreBackup = {
                        importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                    }
                )
            }
        }
    }

    /** The volume keys reach the reader here, before a button or a closed sheet can hold them back. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        VolumeKeys.handle(event) || super.dispatchKeyEvent(event)

    override fun onResume() {
        super.onResume()
        hasAllFilesAccessState.value = DirectStorageScanner.hasAllFilesPermission(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_VIEW -> {
                val uri = intent.data ?: return
                if (uri.scheme.equals("vellumnovel", ignoreCase = true)) {
                    val targetUrl = uri.getQueryParameter("url").orEmpty().trim()
                    when (uri.host?.lowercase()) {
                        "add-repo" -> {
                            container.sessionState.discoverShowExtensions = true
                            if (targetUrl.isNotBlank()) {
                                container.sessionState.pendingExtensionRepoUrl = targetUrl
                            }
                            sharedUrlTickState.intValue++
                            toast("Opening Extension Repo installer…")
                        }
                        "add-source" -> {
                            container.sessionState.discoverShowExtensions = true
                            if (targetUrl.isNotBlank()) {
                                container.sessionState.pendingExtensionSourceUrl = targetUrl
                            }
                            sharedUrlTickState.intValue++
                            toast("Opening Custom Source importer…")
                        }
                    }
                } else {
                    handleImportUri(uri)
                }
            }
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                val url = Regex("https?://\\S+").find(text)?.value
                if (!url.isNullOrBlank()) {
                    container.sessionState.pendingSharedUrl = url
                    sharedUrlTickState.intValue++
                    toast("Opening shared novel link…")
                }
            }
        }
    }

    private fun requestAllFilesAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                data = Uri.parse("package:$packageName")
            }
            runCatching { allFilesSettingsLauncher.launch(intent) }
                .onFailure {
                    runCatching { allFilesSettingsLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                }
        } else {
            readStorageLegacyLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    private fun handleImportUri(uri: Uri) {
        lifecycleScope.launch {
            val prefs = container.preferencesStore.preferencesFlow.first()
            val rules = container.database.replaceRuleDao().getActiveForNovel(null)
            val res = container.localBookImporter.importUri(uri, prefs.autoFixConfig, rules)
            res.onSuccess { novel ->
                toast("Imported \"${novel.title}\" (${novel.totalChapters} chapters)")
            }.onFailure {
                toast("Import failed: ${it.message}")
            }
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }
}
