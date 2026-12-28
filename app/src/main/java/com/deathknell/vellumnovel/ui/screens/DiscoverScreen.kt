package com.deathknell.vellumnovel.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.CustomFeedEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.sources.FederatedSearchResult
import com.deathknell.vellumnovel.data.sources.RssSerialSource
import com.deathknell.vellumnovel.ui.components.EmptyStatePanel
import com.deathknell.vellumnovel.ui.components.HealthDot
import com.deathknell.vellumnovel.ui.components.NovelCover
import com.deathknell.vellumnovel.ui.components.SourceBadge
import com.deathknell.vellumnovel.ui.components.shimmerBackground
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun DiscoverScreen(
    container: AppContainer,
    onOpenNovel: (String) -> Unit,
    onImportLocalBook: () -> Unit,
    onMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val healthList by container.database.sourceHealthDao().observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val healthMap = remember(healthList) { healthList.associateBy { it.sourceId } }

    var activeSourceId by remember { mutableStateOf(container.sessionState.discoverSourceId) }
    var federatedMode by remember { mutableStateOf(container.sessionState.discoverFederated) }
    var query by remember { mutableStateOf(container.sessionState.discoverQuery) }
    var page by remember { mutableIntStateOf(container.sessionState.discoverPage) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf(container.sessionState.discoverResults) }
    var federatedResults by remember { mutableStateOf<List<FederatedSearchResult>>(emptyList()) }
    var showAddFeedDialog by remember { mutableStateOf(false) }
    var activeJob by remember { mutableStateOf<Job?>(null) }

    fun fetchSource(targetSourceId: String, searchQ: String, targetPage: Int, federated: Boolean, append: Boolean = false) {
        activeJob?.cancel()
        activeJob = scope.launch {
            if (append) loadingMore = true else loading = true
            errorMsg = null
            try {
                if (federated && searchQ.isNotBlank()) {
                    federatedResults = container.sourceRegistry.searchAll(searchQ)
                    results = emptyList()
                    container.sessionState.discoverResults = emptyList()
                } else {
                    val src = container.sourceRegistry.byId(targetSourceId) ?: container.sourceRegistry.standardEbooks
                    val items = if (searchQ.isBlank()) src.browse(targetPage) else src.search(searchQ, targetPage)
                    val merged = (if (append) results + items else items).distinctBy { it.id }
                    results = merged
                    federatedResults = emptyList()
                    page = targetPage
                    container.sessionState.discoverResults = merged
                    container.sessionState.discoverPage = targetPage
                    if (merged.isEmpty()) errorMsg = "No books found from ${src.meta.displayName}."
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!append) errorMsg = e.message ?: "Unable to reach source"
                else onMessage("Could not load more: ${e.message}")
            } finally {
                loading = false
                loadingMore = false
            }
        }
    }

    LaunchedEffect(Unit) {
        if (federatedMode && query.isNotBlank()) {
            fetchSource(activeSourceId, query, 1, federated = true)
        } else if (results.isEmpty()) {
            fetchSource(activeSourceId, query, 1, federated = false)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .imePadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Discover", style = MaterialTheme.typography.displaySmall, maxLines = 1)
                Text(
                    "Free open libraries, audio & web serials",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = { showAddFeedDialog = true }) {
                Icon(Icons.Rounded.RssFeed, contentDescription = "Add OPDS or RSS feed")
            }
            IconButton(onClick = onImportLocalBook) {
                Icon(Icons.Rounded.FileUpload, contentDescription = "Import local file")
            }
        }

        // Link mode banner (when coming from a Tracked QuickNovel entry!)
        container.sessionState.pendingLinkTargetNovelId?.let {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Searching open sources to match your QuickNovel entry",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f),
                        maxLines = 2
                    )
                    IconButton(onClick = { container.sessionState.pendingLinkTargetNovelId = null }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it; container.sessionState.discoverQuery = it },
            placeholder = {
                Text(
                    if (federatedMode) "Search all 7 sources at once…"
                    else "Title, author, or Royal Road URL…",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            singleLine = true,
            shape = CircleShape,
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = {
                        query = ""
                        container.sessionState.discoverQuery = ""
                        if (!federatedMode) fetchSource(activeSourceId, "", 1, false)
                    }) { Icon(Icons.Rounded.Close, contentDescription = "Clear") }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                if (query.contains("royalroad.com/fiction/")) {
                    activeSourceId = "rss_serial"
                    federatedMode = false
                    container.sessionState.discoverSourceId = "rss_serial"
                    container.sessionState.discoverFederated = false
                }
                fetchSource(activeSourceId, query, 1, federatedMode)
            }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                FilterChip(
                    selected = federatedMode,
                    onClick = {
                        federatedMode = true
                        container.sessionState.discoverFederated = true
                        results = emptyList()
                        if (query.isNotBlank()) fetchSource(activeSourceId, query, 1, true)
                    },
                    label = { Text("All Sources", maxLines = 1) },
                    shape = CircleShape
                )
            }
            items(container.sourceRegistry.allSources, key = { it.meta.id }) { src ->
                val status = healthMap[src.meta.id]?.status ?: "UNKNOWN"
                FilterChip(
                    selected = !federatedMode && activeSourceId == src.meta.id,
                    onClick = {
                        federatedMode = false
                        activeSourceId = src.meta.id
                        container.sessionState.discoverFederated = false
                        container.sessionState.discoverSourceId = src.meta.id
                        fetchSource(src.meta.id, query, 1, false)
                    },
                    leadingIcon = { HealthDot(status) },
                    label = { Text(src.meta.shortName, maxLines = 1) },
                    shape = CircleShape
                )
            }
        }

        if (!federatedMode) {
            container.sourceRegistry.byId(activeSourceId)?.let { activeSrc ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(activeSrc.meta.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                SourceBadge(activeSrc.meta.id)
                            }
                            Text(activeSrc.meta.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        }
                        if (activeSrc.meta.id == "opds" || activeSrc.meta.id == "rss_serial") {
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(onClick = { showAddFeedDialog = true }) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(2.dp))
                                Text("Feed")
                            }
                        }
                    }
                }
            }
        }

        when {
            loading -> {
                // Shimmer skeleton grid (replaces plain spinner!)
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 112.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(6) {
                        Column {
                            Box(modifier = Modifier.fillMaxWidth().aspectRatio(0.67f).clip(RoundedCornerShape(12.dp)).shimmerBackground())
                            Spacer(Modifier.height(6.dp))
                            Box(modifier = Modifier.fillMaxWidth(0.85f).height(13.dp).clip(RoundedCornerShape(4.dp)).shimmerBackground())
                            Spacer(Modifier.height(4.dp))
                            Box(modifier = Modifier.fillMaxWidth(0.55f).height(11.dp).clip(RoundedCornerShape(4.dp)).shimmerBackground())
                        }
                    }
                }
            }
            federatedMode && query.isBlank() -> {
                EmptyStatePanel(
                    icon = Icons.Rounded.Search,
                    title = "Search 7 Open Catalogs",
                    subtitle = "Type any title or author above and tap Search to query Standard Ebooks, Project Gutenberg, Wikisource, Archive PD, LibriVox, RSS & OPDS in parallel.",
                    modifier = Modifier.navigationBarsPadding().padding(bottom = 84.dp)
                )
            }
            federatedMode && federatedResults.isNotEmpty() -> {
                LazyColumn(
                    contentPadding = PaddingValues(top = 8.dp, bottom = 118.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.navigationBarsPadding()
                ) {
                    items(federatedResults, key = { it.sourceId }) { group ->
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(group.sourceName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = if (group.error != null) "Offline" else "${group.novels.size} found",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (group.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (group.novels.isNotEmpty()) {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    items(group.novels.distinctBy { it.id }.take(12), key = { it.id }) { novel ->
                                        Column(
                                            modifier = Modifier
                                                .width(114.dp)
                                                .clickable {
                                                    scope.launch {
                                                        container.libraryRepository.cacheSearchResult(novel)
                                                        onOpenNovel(novel.id)
                                                    }
                                                }
                                        ) {
                                            NovelCover(novel = novel, modifier = Modifier.fillMaxWidth().aspectRatio(0.67f), cornerRadius = 11.dp)
                                            Spacer(Modifier.height(4.dp))
                                            Text(novel.title, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            Text(novel.author, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            errorMsg != null && results.isEmpty() -> {
                EmptyStatePanel(
                    icon = Icons.Rounded.Explore,
                    title = "Could not load catalog",
                    subtitle = errorMsg.orEmpty(),
                    action = { Button(onClick = { fetchSource(activeSourceId, query, 1, federatedMode) }) { Text("Retry") } },
                    modifier = Modifier.navigationBarsPadding().padding(bottom = 84.dp)
                )
            }
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 122.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.navigationBarsPadding()
                ) {
                    items(results, key = { it.id }) { novel ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        container.libraryRepository.cacheSearchResult(novel)
                                        onOpenNovel(novel.id)
                                    }
                                }
                        ) {
                            NovelCover(novel = novel, modifier = Modifier.fillMaxWidth().aspectRatio(0.67f), cornerRadius = 12.dp, showBadges = true)
                            Spacer(Modifier.height(5.dp))
                            Text(novel.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(novel.author, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(2.dp))
                            SourceBadge(novel.sourceId)
                        }
                    }
                    // Load More pagination button
                    if (results.size >= 15 && activeSourceId in setOf("gutenberg", "standard_ebooks", "internet_archive", "wikisource", "librivox")) {
                        item(span = { GridItemSpan(2) }) {
                            OutlinedButton(
                                onClick = { fetchSource(activeSourceId, query, page + 1, false, append = true) },
                                enabled = !loadingMore,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                            ) {
                                if (loadingMore) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Loading page ${page + 1}…")
                                } else {
                                    Text("Load More Results")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddFeedDialog) {
        AddCustomFeedDialog(
            onDismiss = { showAddFeedDialog = false },
            onSave = { name, url, type, user, pass ->
                val normalizedUrl = if (type == "RSS") RssSerialSource.normalizeFeedUrl(url) else url.trim()
                scope.launch {
                    container.database.customFeedDao().insert(
                        CustomFeedEntity(
                            name = name.ifBlank { if (type == "RSS") "Web Serial Feed" else "OPDS Catalog" },
                            url = normalizedUrl,
                            feedType = type,
                            username = user,
                            password = pass,
                            enabled = true
                        )
                    )
                    showAddFeedDialog = false
                    activeSourceId = if (type == "RSS") "rss_serial" else "opds"
                    federatedMode = false
                    container.sessionState.discoverSourceId = activeSourceId
                    container.sessionState.discoverFederated = false
                    onMessage("Added $type feed! Loading…")
                    fetchSource(activeSourceId, "", 1, false)
                }
            }
        )
    }
}

@Composable
fun AddCustomFeedDialog(
    initialUrl: String = "",
    initialType: String = "RSS",
    onDismiss: () -> Unit,
    onSave: (name: String, url: String, type: String, user: String, pass: String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf(initialUrl) }
    var type by remember { mutableStateOf(initialType) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add OPDS / RSS Feed") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = type == "RSS", onClick = { type = "RSS" }, label = { Text("RSS Serial") })
                    FilterChip(selected = type == "OPDS", onClick = { type = "OPDS" }, label = { Text("OPDS Catalog") })
                }
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Display Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(if (type == "RSS") "RSS or Royal Road URL" else "OPDS Feed URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (type == "OPDS") {
                    OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("Username (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password (optional)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Text(
                    if (type == "RSS") "Tip: Paste any royalroad.com/fiction/... URL and VellumNovel auto-converts it to the official syndication RSS feed."
                    else "Works with HTTPS or local-network HTTP Calibre, Kavita, Komga, and Gutenberg OPDS feeds.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (url.isNotBlank()) onSave(name.trim(), url.trim(), type, username.trim(), password) },
                enabled = url.isNotBlank()
            ) { Text("Add Feed") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
