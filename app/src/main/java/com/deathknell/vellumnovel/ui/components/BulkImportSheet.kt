package com.deathknell.vellumnovel.ui.components

import android.os.Environment
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.HistoryEdu
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.data.local.AutoFixConfig
import com.deathknell.vellumnovel.data.migration.BrowserDirEntry
import com.deathknell.vellumnovel.data.migration.BulkImportCoordinator
import com.deathknell.vellumnovel.data.migration.DirectStorageScanner
import com.deathknell.vellumnovel.data.migration.StorageScanResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Unified one-tap Bulk Migration & Import Hub:
 * 1. Auto-Scan Phone & Import All (pre-checks Download/Epub + QuickNovel/NeoQN backups)
 * 2. In-App Folder Browser with 1-tap "Import Everything in This Folder"
 * 3. SAF fallback (Pick Folder / Pick Files / QN Backup)
 */
@Composable
fun BulkImportSheet(
    hasAllFilesAccess: Boolean,
    autoFixConfig: AutoFixConfig,
    coordinator: BulkImportCoordinator,
    onRequestAllFilesAccess: () -> Unit,
    onPickSafFolder: () -> Unit,
    onPickMultiFiles: () -> Unit,
    onPickBackupFile: () -> Unit,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        BulkImportSheetContent(
            hasAllFilesAccess = hasAllFilesAccess,
            autoFixConfig = autoFixConfig,
            coordinator = coordinator,
            onRequestAllFilesAccess = onRequestAllFilesAccess,
            onPickSafFolder = onPickSafFolder,
            onPickMultiFiles = onPickMultiFiles,
            onPickBackupFile = onPickBackupFile,
            onDismiss = onDismiss,
            onMessage = onMessage
        )
    }
}

@Composable
internal fun BulkImportSheetContent(
    hasAllFilesAccess: Boolean,
    autoFixConfig: AutoFixConfig,
    coordinator: BulkImportCoordinator,
    onRequestAllFilesAccess: () -> Unit,
    onPickSafFolder: () -> Unit,
    onPickMultiFiles: () -> Unit,
    onPickBackupFile: () -> Unit,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit,
    initialScanResult: StorageScanResult? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val effectiveAccess = hasAllFilesAccess || DirectStorageScanner.hasAllFilesPermission(context)

    var scanning by remember { mutableStateOf(false) }
    var scanResult by remember(initialScanResult) { mutableStateOf(initialScanResult) }
    var selectedFolderPaths by remember(initialScanResult) {
        mutableStateOf(
            initialScanResult?.folders?.filter {
                it.displayPath.contains("epub", ignoreCase = true) || it.displayPath.equals("Download", ignoreCase = true)
            }?.map { it.dirPath }?.toSet()
                ?.ifEmpty { initialScanResult.folders.map { it.dirPath }.toSet() }
                ?: emptySet()
        )
    }
    var selectedBackupPaths by remember(initialScanResult) {
        mutableStateOf(initialScanResult?.backups?.map { it.file.absolutePath }?.toSet() ?: emptySet())
    }

    var showBrowser by remember { mutableStateOf(false) }
    var browserDir by remember { mutableStateOf(DirectStorageScanner.defaultBrowseStartDir()) }
    var browserEntries by remember { mutableStateOf<List<BrowserDirEntry>>(emptyList()) }
    var loadingBrowser by remember { mutableStateOf(false) }

    fun triggerScan() {
        if (!effectiveAccess || scanning) return
        scanning = true
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                DirectStorageScanner.scanStorage(Environment.getExternalStorageDirectory())
            }
            scanResult = res
            selectedFolderPaths = res.folders.filter {
                it.displayPath.contains("epub", ignoreCase = true) || it.displayPath.equals("Download", ignoreCase = true)
            }.map { it.dirPath }.toSet().ifEmpty { res.folders.map { it.dirPath }.toSet() }
            selectedBackupPaths = res.backups.map { it.file.absolutePath }.toSet()
            scanning = false
        }
    }

    LaunchedEffect(effectiveAccess) {
        if (effectiveAccess && scanResult == null) triggerScan()
    }

    LaunchedEffect(showBrowser, browserDir, effectiveAccess) {
        if (showBrowser && effectiveAccess) {
            loadingBrowser = true
            browserEntries = withContext(Dispatchers.IO) {
                DirectStorageScanner.listBrowserEntries(browserDir)
            }
            loadingBrowser = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(start = 18.dp, end = 18.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Bulk Import & Migrate", style = MaterialTheme.typography.headlineSmall, maxLines = 1)
                    Text(
                        "Import 250+ EPUBs & QuickNovel backups in one tap",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close")
                }
            }

            // Card 1: Auto-Scan Phone & Import All
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Auto-Scan Phone & Import All", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        if (effectiveAccess && !scanning) {
                            IconButton(onClick = { triggerScan() }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Rescan", modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    if (!effectiveAccess) {
                        Text(
                            "Grant All Files Access once to auto-detect Download/Epub/ and QuickNovel/NeoQN backups directly — zero picking one-by-one.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Button(onClick = onRequestAllFilesAccess, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                            Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Grant Access & Auto-Scan", maxLines = 1, softWrap = false)
                        }
                    } else if (scanning) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text("Scanning Download, Epub, QuickNovel & Documents…", style = MaterialTheme.typography.bodySmall)
                        }
                    } else {
                        val res = scanResult
                        if (res == null || (res.folders.isEmpty() && res.backups.isEmpty())) {
                            Text(
                                "No EPUB/TXT/FB2 books or QuickNovel backups found in standard folders. Use the folder browser or SAF picker below.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            if (res.folders.isNotEmpty()) {
                                Text("Detected Book Folders", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                res.folders.forEach { folder ->
                                    val path = folder.dirPath
                                    val checked = path in selectedFolderPaths
                                    val mb = "%.1f MB".format(folder.totalBytes / (1024f * 1024f))
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                selectedFolderPaths = if (checked) selectedFolderPaths - path else selectedFolderPaths + path
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Checkbox(
                                                checked = checked,
                                                onCheckedChange = { c ->
                                                    selectedFolderPaths = if (c) selectedFolderPaths + path else selectedFolderPaths - path
                                                }
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(folder.displayPath, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text("${folder.files.size} books · $mb", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }
                                }
                            }

                            if (res.backups.isNotEmpty()) {
                                Text("Detected QuickNovel / NeoQN Backups", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                res.backups.forEach { backup ->
                                    val path = backup.file.absolutePath
                                    val checked = path in selectedBackupPaths
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                selectedBackupPaths = if (checked) selectedBackupPaths - path else selectedBackupPaths + path
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Checkbox(
                                                checked = checked,
                                                onCheckedChange = { c ->
                                                    selectedBackupPaths = if (c) selectedBackupPaths + path else selectedBackupPaths - path
                                                }
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(backup.file.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(backup.displayPath, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }

                            val chosenBooks = res.folders
                                .filter { it.dirPath in selectedFolderPaths }
                                .flatMap { it.files }
                                .distinctBy { DirectStorageScanner.safeCanonical(it) }
                            val chosenBackups = res.backups
                                .filter { it.file.absolutePath in selectedBackupPaths }
                                .map { it.file }

                            Button(
                                onClick = {
                                    coordinator.importDirectFiles(chosenBooks, chosenBackups, autoFixConfig)
                                    onMessage("Starting bulk import (${chosenBooks.size} books, ${chosenBackups.size} backups)…")
                                    onDismiss()
                                },
                                enabled = chosenBooks.isNotEmpty() || chosenBackups.isNotEmpty(),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                val label = buildString {
                                    append("Import All (${chosenBooks.size} books")
                                    if (chosenBackups.isNotEmpty()) append(" + ${chosenBackups.size} backup")
                                    append(")")
                                }
                                Text(label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            // Card 2: In-App Folder Browser
            if (effectiveAccess) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { showBrowser = !showBrowser },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text("Browse Storage Folders", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            }
                            TextButton(onClick = { showBrowser = !showBrowser }) {
                                Text(if (showBrowser) "Hide" else "Browse")
                            }
                        }

                        if (showBrowser) {
                            val rootPath = Environment.getExternalStorageDirectory().absolutePath
                            val rel = browserDir.absolutePath.removePrefix(rootPath).ifBlank { "/" }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                IconButton(
                                    onClick = {
                                        val parent = browserDir.parentFile
                                        if (parent != null && parent.absolutePath.startsWith(rootPath)) browserDir = parent
                                    },
                                    enabled = browserDir.absolutePath != rootPath,
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Up folder", modifier = Modifier.size(18.dp))
                                }
                                Text(rel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            }

                            if (loadingBrowser) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp).align(Alignment.CenterHorizontally), strokeWidth = 2.dp)
                            } else {
                                LazyColumn(
                                    modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    items(browserEntries, key = { it.dir.absolutePath }) { entry ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { browserDir = entry.dir }
                                                .padding(horizontal = 8.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Rounded.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text(entry.name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                            if (entry.recursiveBookCount > 0) {
                                                Text("${entry.recursiveBookCount} books", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                            }
                                        }
                                    }
                                }
                            }

                            Button(
                                onClick = {
                                    coordinator.importDirectFolder(browserDir, autoFixConfig)
                                    onMessage("Importing all books from ${browserDir.name}…")
                                    onDismiss()
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Import Everything in ${browserDir.name}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            // Card 3: System File Picker (SAF) Fallback
            Text("Manual Picker (SAF)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onDismiss(); onPickSafFolder() },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Folder", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = { onDismiss(); onPickMultiFiles() },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Files", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = { onDismiss(); onPickBackupFile() },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.HistoryEdu, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Backup", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelMedium)
                }
            }
            Spacer(Modifier.height(4.dp))
    }
}
