package com.deathknell.vellumnovel

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.deathknell.vellumnovel.data.engine.LibraryBackupManager
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.ui.navigation.VellumNavGraph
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

    private val importSingleBookLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) handleImportUri(uri)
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

        if (savedInstanceState == null && intent?.action == Intent.ACTION_VIEW) {
            intent.data?.let { handleImportUri(it) }
        }

        setContent {
            val prefs by container.preferencesStore.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferences())
            if (prefs.isLoaded) prefsReady = true

            // Keep status & 3-button navigation bar icons high-contrast for BOTH dark and light/sepia/e-ink themes!
            LaunchedEffect(prefs.themeMode.isDark) {
                val style = if (prefs.themeMode.isDark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }

            VellumNovelTheme(themeMode = prefs.themeMode, dynamicColor = prefs.dynamicColor) {
                VellumNavGraph(
                    container = container,
                    onImportSingleBook = {
                        importSingleBookLauncher.launch(arrayOf("application/epub+zip", "text/plain", "text/html", "text/markdown", "*/*"))
                    },
                    onImportMultipleBooks = {
                        importMultiBookLauncher.launch(arrayOf("application/epub+zip", "text/plain", "application/json", "*/*"))
                    },
                    onImportFolder = {
                        importFolderLauncher.launch(null)
                    },
                    onImportQuickNovelBackup = {
                        importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_VIEW) {
            intent.data?.let { handleImportUri(it) }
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
