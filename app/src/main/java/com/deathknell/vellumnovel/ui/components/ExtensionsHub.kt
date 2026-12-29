package com.deathknell.vellumnovel.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deathknell.vellumnovel.data.extensions.ExtensionManager
import com.deathknell.vellumnovel.data.extensions.ExtensionPresets
import com.deathknell.vellumnovel.data.extensions.ExtensionTestReport
import com.deathknell.vellumnovel.data.extensions.VellumExtensionSpec
import com.deathknell.vellumnovel.data.local.ExtensionRepoEntity
import com.deathknell.vellumnovel.data.local.InstalledExtensionEntity
import kotlinx.coroutines.launch

private val accentSwatches = listOf(
    "#8B5CF6", "#3B82F6", "#10B981", "#F59E0B", "#EF4444", "#06B6D4", "#EC4899"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExtensionsHubContent(
    repos: List<ExtensionRepoEntity>,
    installed: List<InstalledExtensionEntity>,
    catalogByRepo: Map<Long, List<VellumExtensionSpec>>,
    isSyncing: Boolean,
    onAddRepoClick: () -> Unit,
    onAddExampleRepo: () -> Unit,
    onRefreshAllRepos: () -> Unit,
    onRefreshRepo: (ExtensionRepoEntity) -> Unit,
    onRemoveRepo: (ExtensionRepoEntity) -> Unit,
    onCreateCustomClick: () -> Unit,
    onImportJsonClick: () -> Unit,
    onInstallSpec: (VellumExtensionSpec, String) -> Unit,
    onToggleInstalled: (InstalledExtensionEntity, Boolean) -> Unit,
    onEditInstalled: (InstalledExtensionEntity) -> Unit,
    onTestInstalled: (InstalledExtensionEntity) -> Unit,
    onDeleteInstalled: (InstalledExtensionEntity) -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    var filterQuery by remember { mutableStateOf("") }
    var extToDelete by remember { mutableStateOf<InstalledExtensionEntity?>(null) }

    val installedById = remember(installed) { installed.associateBy { it.id } }

    // Flatten repo catalogs with repo URL
    val allCatalogEntries = remember(repos, catalogByRepo) {
        repos.flatMap { repo ->
            catalogByRepo[repo.id].orEmpty().map { spec -> spec to repo.url }
        }.distinctBy { it.first.normalizedId() }
    }

    val updatesAvailable = remember(allCatalogEntries, installedById) {
        allCatalogEntries.filter { (spec, _) ->
            val cur = installedById[spec.normalizedId()]
            cur != null && spec.version > cur.version
        }
    }

    val availableToInstall = remember(allCatalogEntries, installedById, filterQuery) {
        val q = filterQuery.trim().lowercase()
        allCatalogEntries.filter { (spec, _) ->
            val notInstalled = !installedById.containsKey(spec.normalizedId())
            val matches = q.isEmpty() ||
                spec.name.lowercase().contains(q) ||
                spec.baseUrl.lowercase().contains(q) ||
                spec.description.lowercase().contains(q)
            notInstalled && matches
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier.fillMaxSize().navigationBarsPadding()
    ) {
        // 360dp-safe 3-button action bar
        item(key = "ext_actions") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilledTonalButton(
                    onClick = onAddRepoClick,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(40.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Repo", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelMedium)
                }
                FilledTonalButton(
                    onClick = onCreateCustomClick,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(40.dp)
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Custom", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = onImportJsonClick,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(40.dp)
                ) {
                    Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("JSON", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        // Repositories Header
        item(key = "repos_header") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Repositories (${repos.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                if (repos.isNotEmpty()) {
                    TextButton(
                        onClick = onRefreshAllRepos,
                        enabled = !isSyncing,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        if (isSyncing) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        Spacer(Modifier.width(4.dp))
                        Text("Sync All", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        if (repos.isEmpty()) {
            item(key = "repos_empty") {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.38f),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Extension, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            Text(
                                "Tachiyomi-style JSON Repos",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Text(
                            "Paste any VellumNovel JSON repo URL (or tap a vellumnovel://add-repo link) to install & update sources in one tap — zero APK installs needed.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Button(
                            onClick = onAddExampleRepo,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add Example Repo", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        } else {
            items(repos, key = { "repo_${it.id}" }) { repo ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                repo.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${repo.sourceCount} sources · ${repo.url}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!repo.lastError.isNullOrBlank()) {
                                Text(
                                    repo.lastError,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        IconButton(onClick = { onRefreshRepo(repo) }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Sync repo", modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { onRemoveRepo(repo) }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Remove repo", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        // Updates Available
        if (updatesAvailable.isNotEmpty()) {
            item(key = "updates_header") {
                Text(
                    "Updates Available (${updatesAvailable.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            items(updatesAvailable, key = { "upd_${it.first.normalizedId()}" }) { (spec, repoUrl) ->
                val curVer = installedById[spec.normalizedId()]?.version ?: 1
                CatalogSourceRow(
                    spec = spec,
                    buttonLabel = "Update",
                    subtitle = "v$curVer → v${spec.version} · ${spec.lang.uppercase()}",
                    isUpdate = true,
                    onClick = { onInstallSpec(spec, repoUrl) }
                )
            }
        }

        // Installed Extensions
        item(key = "installed_header") {
            Text(
                "Installed (${installed.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
        if (installed.isEmpty()) {
            item(key = "installed_empty") {
                Text(
                    "No custom extensions installed yet. Add a repo, tap + Custom for Auto-Detect, or import JSON.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        } else {
            items(installed, key = { "inst_${it.id}" }) { ext ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        ext.name.take(2).uppercase(),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    ext.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "v${ext.version} · ${ext.lang.uppercase()} · ${ext.baseUrl.removePrefix("https://").removePrefix("http://")}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Switch(
                                checked = ext.enabled,
                                onCheckedChange = { onToggleInstalled(ext, it) }
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = { onTestInstalled(ext) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("Test", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall)
                            }
                            TextButton(
                                onClick = { onEditInstalled(ext) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("Edit", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall)
                            }
                            TextButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(ext.specJson))
                                    onMessage("Copied ${ext.name} JSON")
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("JSON", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall)
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = { extToDelete = ext }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Uninstall", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }

        // Available in Repos
        if (allCatalogEntries.isNotEmpty()) {
            item(key = "catalog_header") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                    Text(
                        "Available in Repos (${availableToInstall.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (allCatalogEntries.size > 3) {
                        OutlinedTextField(
                            value = filterQuery,
                            onValueChange = { filterQuery = it },
                            placeholder = { Text("Filter repo sources…") },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            trailingIcon = {
                                if (filterQuery.isNotEmpty()) {
                                    IconButton(onClick = { filterQuery = "" }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Clear", modifier = Modifier.size(16.dp))
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
            items(availableToInstall, key = { "cat_${it.first.normalizedId()}" }) { (spec, repoUrl) ->
                CatalogSourceRow(
                    spec = spec,
                    buttonLabel = "Install",
                    subtitle = "v${spec.version} · ${spec.lang.uppercase()} · ${spec.description.ifBlank { spec.normalizedBaseUrl() }}",
                    isUpdate = false,
                    onClick = { onInstallSpec(spec, repoUrl) }
                )
            }
        }
    }

    extToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { extToDelete = null },
            title = { Text("Uninstall ${target.name}?") },
            text = { Text("This removes the source from Discover. Books already saved in your Library stay intact.") },
            confirmButton = {
                Button(onClick = {
                    onDeleteInstalled(target)
                    extToDelete = null
                }) { Text("Uninstall") }
            },
            dismissButton = {
                TextButton(onClick = { extToDelete = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun CatalogSourceRow(
    spec: VellumExtensionSpec,
    buttonLabel: String,
    subtitle: String,
    isUpdate: Boolean,
    onClick: () -> Unit
) {
    val accent = Color(spec.accentColorLong())
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                color = accent.copy(alpha = 0.22f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        spec.resolvedIconLabel(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    spec.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            FilledTonalButton(
                onClick = onClick,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.height(34.dp)
            ) {
                Icon(
                    if (isUpdate) Icons.Rounded.SystemUpdateAlt else Icons.Rounded.Download,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(buttonLabel, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
fun AddExtensionRepoDialog(
    initialUrl: String = "",
    onDismiss: () -> Unit,
    onAdd: (String) -> Unit
) {
    var url by remember(initialUrl) { mutableStateOf(initialUrl) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Extension Repo") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Paste a VellumNovel JSON repository URL (index.json). Sources install & update in one tap.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Repository JSON URL") },
                    placeholder = { Text("https://…/index.json") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(
                    onClick = { url = ExtensionManager.OFFICIAL_EXAMPLE_REPO_URL },
                    contentPadding = PaddingValues(horizontal = 0.dp)
                ) {
                    Text("Use Official Example Repo URL", style = MaterialTheme.typography.labelSmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onAdd(url.trim()) },
                enabled = url.trim().startsWith("http", ignoreCase = true)
            ) { Text("Add Repo") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun ImportExtensionJsonDialog(
    initialInput: String = "",
    onDismiss: () -> Unit,
    onPickFile: () -> Unit,
    onImport: (String) -> Unit
) {
    var input by remember(initialInput) { mutableStateOf(initialInput) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import Source JSON") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Paste a VellumNovel source JSON spec, a repo array, or a direct raw JSON URL — or pick a .json file from storage.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onPickFile()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Pick .json File", maxLines = 1, softWrap = false)
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("JSON or Raw URL") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onImport(input.trim()) },
                enabled = input.isNotBlank()
            ) { Text("Import") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomSourceBuilderSheet(
    extensionManager: ExtensionManager,
    initialSpec: VellumExtensionSpec? = null,
    onDismiss: () -> Unit,
    onSaved: (VellumExtensionSpec) -> Unit
) {
    val scope = rememberCoroutineScope()

    var siteUrl by remember { mutableStateOf(initialSpec?.baseUrl.orEmpty()) }
    var name by remember { mutableStateOf(initialSpec?.name.orEmpty()) }
    var preset by remember { mutableStateOf(if (initialSpec != null) "Custom" else "Madara") }
    var accentHex by remember { mutableStateOf(initialSpec?.accentColor ?: "#8B5CF6") }
    var browseUrl by remember { mutableStateOf(initialSpec?.browseUrl.orEmpty()) }
    var searchUrl by remember { mutableStateOf(initialSpec?.searchUrl.orEmpty()) }
    var listItemSel by remember { mutableStateOf(initialSpec?.listItemSelector.orEmpty()) }
    var listTitleSel by remember { mutableStateOf(initialSpec?.listTitleSelector ?: "a") }
    var chapterItemSel by remember { mutableStateOf(initialSpec?.chapterItemSelector.orEmpty()) }
    var contentSel by remember { mutableStateOf(initialSpec?.contentSelector.orEmpty()) }
    var reverseCh by remember { mutableStateOf(initialSpec?.reverseChapters ?: false) }

    var workingSpec by remember { mutableStateOf(initialSpec) }
    var showAdvanced by remember { mutableStateOf(initialSpec != null) }
    var detecting by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var detectLabel by remember { mutableStateOf<String?>(null) }
    var testReport by remember { mutableStateOf<ExtensionTestReport?>(null) }

    fun applyPreset(kind: String) {
        preset = kind
        val base = siteUrl.trim().let {
            if (it.startsWith("http", ignoreCase = true)) it else if (it.isNotBlank()) "https://$it" else "https://example.com"
        }
        val gen = when (kind) {
            "Madara" -> ExtensionPresets.madaraPreset(name, base)
            "Catalog" -> ExtensionPresets.novelCatalogPreset(name, base)
            "Blog" -> ExtensionPresets.blogSerialPreset(name, base)
            else -> return
        }
        workingSpec = gen
        if (name.isBlank()) name = gen.name
        browseUrl = gen.browseUrl
        searchUrl = gen.searchUrl
        listItemSel = gen.listItemSelector
        listTitleSel = gen.listTitleSelector
        chapterItemSel = gen.chapterItemSelector
        contentSel = gen.contentSelector
        reverseCh = gen.reverseChapters
        accentHex = gen.accentColor
    }

    fun buildCurrentSpec(): VellumExtensionSpec {
        val base = siteUrl.trim().trimEnd('/').let {
            if (it.startsWith("http", ignoreCase = true)) it else "https://$it"
        }
        val seed = workingSpec ?: ExtensionPresets.novelCatalogPreset(name, base)
        val resolvedName = name.trim().ifBlank { seed.name }
        val resolvedId = initialSpec?.normalizedId() ?: ExtensionPresets.slugId(resolvedName, base)
        return seed.copy(
            id = resolvedId,
            name = resolvedName,
            baseUrl = base,
            accentColor = accentHex,
            browseUrl = browseUrl.trim().ifBlank { base },
            searchUrl = searchUrl.trim(),
            listItemSelector = listItemSel.trim(),
            listTitleSelector = listTitleSel.trim().ifBlank { "a" },
            chapterItemSelector = chapterItemSel.trim(),
            contentSelector = contentSel.trim(),
            reverseChapters = reverseCh,
            version = (initialSpec?.version ?: 0) + if (initialSpec != null) 1 else 1
        )
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(start = 18.dp, end = 18.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                if (initialSpec != null) "Edit Custom Source" else "Add Custom Source",
                style = MaterialTheme.typography.headlineSmall
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = siteUrl,
                    onValueChange = { siteUrl = it },
                    label = { Text("Site URL") },
                    placeholder = { Text("https://example.com") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                FilledTonalButton(
                    onClick = {
                        detecting = true
                        detectLabel = null
                        testReport = null
                        scope.launch {
                            extensionManager.autoDetectSite(siteUrl).onSuccess { (detected, label) ->
                                workingSpec = detected
                                name = detected.name
                                siteUrl = detected.baseUrl
                                browseUrl = detected.browseUrl
                                searchUrl = detected.searchUrl
                                listItemSel = detected.listItemSelector
                                listTitleSel = detected.listTitleSelector
                                chapterItemSel = detected.chapterItemSelector
                                contentSel = detected.contentSelector
                                reverseCh = detected.reverseChapters
                                accentHex = detected.accentColor
                                preset = when {
                                    label.contains("Madara") -> "Madara"
                                    label.contains("Blog") -> "Blog"
                                    else -> "Catalog"
                                }
                                detectLabel = "Detected: $label"
                            }.onFailure { err ->
                                detectLabel = "Auto-detect failed: ${err.message}"
                            }
                            detecting = false
                        }
                    },
                    enabled = siteUrl.isNotBlank() && !detecting,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    if (detecting) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Detect", maxLines = 1, softWrap = false)
                    }
                }
            }
            if (detectLabel != null) {
                Text(
                    detectLabel!!,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (detectLabel!!.startsWith("Detected")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Source Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Text("Template Preset", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Madara", "Catalog", "Blog", "Custom").forEach { kind ->
                    FilterChip(
                        selected = preset == kind,
                        onClick = { applyPreset(kind) },
                        label = { Text(kind, maxLines = 1, softWrap = false) }
                    )
                }
            }

            Text("Badge Color", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                accentSwatches.forEach { hex ->
                    val color = Color(hex.removePrefix("#").toLong(16) or 0xFF000000L)
                    val selected = accentHex.equals(hex, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(color)
                            .border(
                                width = if (selected) 2.5.dp else 0.dp,
                                color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                shape = CircleShape
                            )
                            .clickable { accentHex = hex }
                    )
                }
            }

            // Collapsible Advanced Selectors
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { showAdvanced = !showAdvanced }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("Advanced URLs & CSS Selectors", style = MaterialTheme.typography.labelLarge)
                    }
                    Icon(if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null)
                }
            }

            AnimatedVisibility(visible = showAdvanced) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = browseUrl, onValueChange = { browseUrl = it }, label = { Text("Browse URL ({baseUrl}, {page}, {sort})") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = searchUrl, onValueChange = { searchUrl = it }, label = { Text("Search URL ({baseUrl}, {query}, {page})") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = listItemSel, onValueChange = { listItemSel = it }, label = { Text("List Item Selector") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = listTitleSel, onValueChange = { listTitleSel = it }, label = { Text("Title Selector") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = chapterItemSel, onValueChange = { chapterItemSel = it }, label = { Text("Chapter Item Selector") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = contentSel, onValueChange = { contentSel = it }, label = { Text("Content Selector (blank = smart extract)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Reverse chapter list order", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = reverseCh, onCheckedChange = { reverseCh = it })
                    }
                }
            }

            testReport?.let { rep ->
                Surface(
                    color = if (rep.success) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(
                                if (rep.success) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = if (rep.success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                rep.message,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (rep.success) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        if (rep.sampleTitles.isNotEmpty()) {
                            Text(
                                "Sample: " + rep.sampleTitles.joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        testing = true
                        testReport = null
                        scope.launch {
                            testReport = extensionManager.testSpec(buildCurrentSpec())
                            testing = false
                        }
                    },
                    enabled = siteUrl.isNotBlank() && !testing,
                    modifier = Modifier.weight(1f)
                ) {
                    if (testing) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Test Live", maxLines = 1, softWrap = false)
                    }
                }
                Button(
                    onClick = { onSaved(buildCurrentSpec()) },
                    enabled = siteUrl.isNotBlank() && name.isNotBlank(),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Save & Install", maxLines = 1, softWrap = false)
                }
            }
        }
    }
}
