package com.deathknell.vellumnovel.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.CustomFeedEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.BrowserCheckRequiredException
import com.deathknell.vellumnovel.data.sources.FederatedSearchResult
import com.deathknell.vellumnovel.data.sources.NovelSource
import com.deathknell.vellumnovel.data.sources.RssSerialSource
import com.deathknell.vellumnovel.ui.components.EmptyStatePanel
import com.deathknell.vellumnovel.ui.components.HealthDot
import com.deathknell.vellumnovel.ui.components.NovelCover
import com.deathknell.vellumnovel.ui.components.SourceBadge
import com.deathknell.vellumnovel.ui.components.SourceBrowserDialog
import com.deathknell.vellumnovel.ui.components.shimmerBackground
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private val popularGenres = listOf(
    "LitRPG", "Isekai", "Fantasy", "Cultivation", "Romance",
    "Progression", "Sci-Fi", "Action", "Mystery", "Horror"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiscoverScreen(
    container: AppContainer,
    onOpenNovel: (String) -> Unit,
    onOpenImportHub: () -> Unit,
    onMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val healthList by container.database.sourceHealthDao().observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val healthMap = remember(healthList) { healthList.associateBy { it.sourceId } }

    var activeSourceId by remember { mutableStateOf(container.sessionState.discoverSourceId) }
    var federatedMode by remember { mutableStateOf(container.sessionState.discoverFederated) }
    var query by remember { mutableStateOf(container.sessionState.discoverQuery) }
    var selectedOrderBy by remember { mutableStateOf(container.sessionState.discoverOrderBy) }
    var selectedTag by remember { mutableStateOf(container.sessionState.discoverTag) }
    var listView by remember { mutableStateOf(container.sessionState.discoverListView) }
    var page by remember { mutableIntStateOf(container.sessionState.discoverPage) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var canLoadMore by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var browserCheckTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showBrowserDialog by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf(container.sessionState.discoverResults) }
    var federatedResults by remember { mutableStateOf<List<FederatedSearchResult>>(emptyList()) }
    var showAddFeedDialog by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var activeJob by remember { mutableStateOf<Job?>(null) }

    val inSourceHub = activeSourceId.isEmpty() && !federatedMode
    val activeSource = remember(activeSourceId) { container.sourceRegistry.byId(activeSourceId) }

    BackHandler(enabled = !inSourceHub) {
        activeJob?.cancel()
        activeSourceId = ""
        federatedMode = false
        results = emptyList()
        federatedResults = emptyList()
        errorMsg = null
        browserCheckTarget = null
        container.sessionState.discoverSourceId = ""
        container.sessionState.discoverFederated = false
        container.sessionState.discoverResults = emptyList()
    }

    fun fetchSource(
        targetSourceId: String,
        searchQ: String,
        targetPage: Int,
        federated: Boolean,
        orderBy: String? = selectedOrderBy,
        tag: String? = selectedTag,
        append: Boolean = false
    ) {
        activeJob?.cancel()
        activeJob = scope.launch {
            if (append) loadingMore = true else loading = true
            errorMsg = null
            browserCheckTarget = null
            try {
                if (federated && searchQ.isNotBlank()) {
                    federatedResults = container.sourceRegistry.searchAll(searchQ)
                    results = emptyList()
                    canLoadMore = false
                    container.sessionState.discoverResults = emptyList()
                } else {
                    val src = container.sourceRegistry.byId(targetSourceId) ?: container.sourceRegistry.scribbleHub
                    val items = if (searchQ.isBlank()) {
                        src.browseFiltered(targetPage, orderBy, tag)
                    } else {
                        src.search(searchQ, targetPage)
                    }
                    val merged = (if (append) results + items else items).distinctBy { it.id }
                    results = merged
                    federatedResults = emptyList()
                    page = targetPage
                    canLoadMore = items.size >= 8 && targetSourceId in setOf("scribblehub", "royalroad", "webnovel", "tapas", "ao3", "spacebattles", "inkitt", "wattpad")
                    container.sessionState.discoverResults = merged
                    container.sessionState.discoverPage = targetPage
                    if (merged.isEmpty() && !append) {
                        errorMsg = "No novels found on ${src.meta.displayName}."
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (bce: BrowserCheckRequiredException) {
                browserCheckTarget = bce.targetUrl to bce.sourceName
                if (!append) errorMsg = bce.message
                else onMessage("Browser check required for ${bce.sourceName}")
            } catch (e: Exception) {
                if (!append) errorMsg = e.message ?: "Unable to reach source"
                else onMessage("Could not load more: ${e.message}")
            } finally {
                loading = false
                loadingMore = false
            }
        }
    }

    fun submitQuery(rawInput: String, forceFederatedIfEmpty: Boolean = false) {
        val trimmed = rawInput.trim()
        query = trimmed
        container.sessionState.discoverQuery = trimmed
        val routedSource = routeUrlToSource(trimmed)
        if (routedSource != null) {
            activeSourceId = routedSource
            federatedMode = false
            selectedOrderBy = null
            selectedTag = null
            container.sessionState.discoverSourceId = routedSource
            container.sessionState.discoverFederated = false
            container.sessionState.discoverOrderBy = null
            container.sessionState.discoverTag = null
            fetchSource(routedSource, trimmed, 1, federated = false, orderBy = null, tag = null)
        } else if (trimmed.isNotBlank() && (inSourceHub || federatedMode || forceFederatedIfEmpty)) {
            federatedMode = true
            activeSourceId = ""
            container.sessionState.discoverFederated = true
            container.sessionState.discoverSourceId = ""
            fetchSource("", trimmed, 1, federated = true)
        } else if (!inSourceHub) {
            fetchSource(activeSourceId, trimmed, 1, federated = false)
        }
    }

    LaunchedEffect(Unit) {
        val shared = container.sessionState.pendingSharedUrl
        if (!shared.isNullOrBlank()) {
            container.sessionState.pendingSharedUrl = null
            submitQuery(shared, forceFederatedIfEmpty = true)
            return@LaunchedEffect
        }
        // Pick up navigation requests from Detail tag tap or QuickNovel link search
        val sessionSrc = container.sessionState.discoverSourceId
        val sessionFed = container.sessionState.discoverFederated
        val sessionQ = container.sessionState.discoverQuery
        val sessionTag = container.sessionState.discoverTag
        val sessionOrder = container.sessionState.discoverOrderBy
        activeSourceId = sessionSrc
        federatedMode = sessionFed
        query = sessionQ
        selectedTag = sessionTag
        selectedOrderBy = sessionOrder
        if (sessionFed && sessionQ.isNotBlank()) {
            fetchSource("", sessionQ, 1, federated = true)
        } else if (sessionSrc.isNotEmpty() && results.isEmpty()) {
            fetchSource(sessionSrc, sessionQ, 1, federated = false, orderBy = sessionOrder, tag = sessionTag)
        }
    }

    val openNovelAndCache: (NovelEntity) -> Unit = { item ->
        scope.launch {
            val targetLinkId = container.sessionState.pendingLinkTargetNovelId
            if (targetLinkId != null) {
                val tracked = container.database.novelDao().getById(targetLinkId)
                if (tracked != null) {
                    val merged = item.copy(
                        categoryId = tracked.categoryId,
                        inLibrary = true,
                        lastReadChapterIndex = tracked.lastReadChapterIndex,
                        lastReadParagraphIndex = tracked.lastReadParagraphIndex,
                        lastReadAt = tracked.lastReadAt,
                        rating = if (item.rating > 0f) item.rating else tracked.rating,
                        userNotes = tracked.userNotes
                    )
                    container.database.novelDao().upsert(merged)
                    container.database.novelDao().deleteById(targetLinkId)
                    container.sessionState.pendingLinkTargetNovelId = null
                    onMessage("Linked \"${item.title}\" from ${item.sourceId}")
                    onOpenNovel(merged.id)
                    return@launch
                }
                container.sessionState.pendingLinkTargetNovelId = null
            }
            val saved = container.libraryRepository.cacheSearchResult(item)
            onOpenNovel(saved.id)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .imePadding()
    ) {
        // Top Header + Compact Search Capsule
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (!inSourceHub) {
                IconButton(
                    onClick = {
                        activeJob?.cancel()
                        activeSourceId = ""
                        federatedMode = false
                        results = emptyList()
                        federatedResults = emptyList()
                        errorMsg = null
                        browserCheckTarget = null
                        container.sessionState.discoverSourceId = ""
                        container.sessionState.discoverFederated = false
                        container.sessionState.discoverResults = emptyList()
                    },
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to sources")
                }
            }
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = CircleShape,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.weight(1f).height(46.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                text = when {
                                    inSourceHub -> "Search all or paste URL…"
                                    federatedMode -> "Search all 6 sources…"
                                    else -> "Search ${activeSource?.meta?.shortName ?: "source"}…"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = {
                                query = it
                                container.sessionState.discoverQuery = it
                            },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { submitQuery(query) }),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (query.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                query = ""
                                container.sessionState.discoverQuery = ""
                                if (!inSourceHub && !federatedMode) fetchSource(activeSourceId, "", 1, false)
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
            if (inSourceHub) {
                IconButton(onClick = { showAddFeedDialog = true }, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Rounded.RssFeed, contentDescription = "Add feed", modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = onOpenImportHub, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Rounded.FileUpload, contentDescription = "Bulk import", modifier = Modifier.size(20.dp))
                }
            } else {
                IconButton(
                    onClick = {
                        listView = !listView
                        container.sessionState.discoverListView = listView
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        if (listView) Icons.Rounded.GridView else Icons.AutoMirrored.Rounded.ViewList,
                        contentDescription = "Toggle layout",
                        modifier = Modifier.size(20.dp)
                    )
                }
                if (activeSource != null && activeSource.meta.webUrl.isNotBlank()) {
                    IconButton(
                        onClick = {
                            browserCheckTarget = activeSource.meta.webUrl to activeSource.meta.displayName
                            showBrowserDialog = true
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(Icons.Rounded.OpenInBrowser, contentDescription = "Open web", modifier = Modifier.size(20.dp))
                    }
                }
            }
        }

        // Link mode banner
        container.sessionState.pendingLinkTargetNovelId?.let {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Pick a match to link your QuickNovel entry",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    IconButton(onClick = { container.sessionState.pendingLinkTargetNovelId = null }, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        if (inSourceHub) {
            // QUICKNOVEL-STYLE 3-COLUMN SOURCE HUB GRID (tuned for 360dp!)
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 112.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize().navigationBarsPadding()
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Sources", style = MaterialTheme.typography.headlineSmall, maxLines = 1)
                            Text(
                                "Legitimate web-novel platforms with tags & reviews",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(onClick = { showAddFeedDialog = true }) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(2.dp))
                            Text("Feed", maxLines = 1, softWrap = false)
                        }
                    }
                }

                items(container.sourceRegistry.allSources, key = { it.meta.id }) { src ->
                    val status = healthMap[src.meta.id]?.status ?: "UNKNOWN"
                    val accent = Color(src.meta.accentColorHex)
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .height(98.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                activeSourceId = src.meta.id
                                federatedMode = false
                                query = ""
                                selectedOrderBy = src.meta.orderBys.firstOrNull()?.value
                                selectedTag = null
                                results = emptyList()
                                container.sessionState.discoverSourceId = src.meta.id
                                container.sessionState.discoverFederated = false
                                container.sessionState.discoverQuery = ""
                                container.sessionState.discoverOrderBy = selectedOrderBy
                                container.sessionState.discoverTag = null
                                fetchSource(src.meta.id, "", 1, federated = false, orderBy = selectedOrderBy, tag = null)
                            }
                    ) {
                        Box(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                            HealthDot(status, modifier = Modifier.align(Alignment.TopEnd))
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Surface(
                                    color = accent.copy(alpha = 0.22f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.size(42.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = src.meta.iconLabel,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = accent,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = src.meta.shortName,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (src.meta.supportsReviews) "Reviews · Tags" else "Feeds · EPUB",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }

                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(modifier = Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Popular Genres", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            popularGenres.forEach { genre ->
                                FilterChip(
                                    selected = false,
                                    onClick = { submitQuery(genre, forceFederatedIfEmpty = true) },
                                    label = { Text(genre, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelMedium) },
                                    shape = CircleShape,
                                    modifier = Modifier.height(32.dp)
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // INSIDE A SOURCE OR FEDERATED SEARCH
            if (!federatedMode && activeSource != null) {
                val meta = activeSource.meta
                val currentSortLabel = meta.orderBys.firstOrNull { it.value == selectedOrderBy }?.label
                    ?: meta.orderBys.firstOrNull()?.label ?: "Sort"

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (meta.orderBys.isNotEmpty()) {
                        item {
                            Box {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .height(32.dp)
                                        .clip(CircleShape)
                                        .clickable { sortMenuExpanded = true }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                        Spacer(Modifier.width(4.dp))
                                        Text(currentSortLabel, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 1, softWrap = false)
                                    }
                                }
                                DropdownMenu(expanded = sortMenuExpanded, onDismissRequest = { sortMenuExpanded = false }) {
                                    meta.orderBys.forEach { opt ->
                                        DropdownMenuItem(
                                            text = { Text(opt.label) },
                                            onClick = {
                                                sortMenuExpanded = false
                                                selectedOrderBy = opt.value
                                                container.sessionState.discoverOrderBy = opt.value
                                                query = ""
                                                container.sessionState.discoverQuery = ""
                                                fetchSource(activeSourceId, "", 1, false, orderBy = opt.value, tag = selectedTag)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (meta.genreTags.size > 1) {
                        item {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .clickable { showFilterSheet = true }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Tune, contentDescription = "More filters", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                        items(meta.genreTags, key = { it.value.ifBlank { "all" } }) { g ->
                            val isSel = (selectedTag.orEmpty() == g.value)
                            FilterChip(
                                selected = isSel,
                                onClick = {
                                    val newTag = g.value.ifBlank { null }
                                    selectedTag = newTag
                                    container.sessionState.discoverTag = newTag
                                    query = ""
                                    container.sessionState.discoverQuery = ""
                                    fetchSource(activeSourceId, "", 1, false, orderBy = selectedOrderBy, tag = newTag)
                                },
                                label = { Text(g.label, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall) },
                                shape = CircleShape,
                                modifier = Modifier.height(32.dp)
                            )
                        }
                    }
                }
            }

            when {
                loading -> {
                    LazyColumn(
                        contentPadding = PaddingValues(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(6) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(118.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .shimmerBackground()
                            )
                        }
                    }
                }
                errorMsg != null && results.isEmpty() && federatedResults.isEmpty() -> {
                    EmptyStatePanel(
                        icon = Icons.Rounded.Explore,
                        title = if (browserCheckTarget != null) "Browser Check Required" else "No Results",
                        subtitle = errorMsg!!,
                        action = {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { fetchSource(activeSourceId, query, 1, federatedMode) }) {
                                    Text("Retry")
                                }
                                if (browserCheckTarget != null) {
                                    Button(onClick = { showBrowserDialog = true }) {
                                        Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Verify in Browser")
                                    }
                                }
                            }
                        },
                        modifier = Modifier.navigationBarsPadding().padding(bottom = 84.dp)
                    )
                }
                federatedMode -> {
                    var hiddenFedSources by remember(query) { mutableStateOf(setOf<String>()) }
                    val visibleGroups = federatedResults.filter { it.sourceId !in hiddenFedSources }
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (federatedResults.size > 1) {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(federatedResults, key = { "flt_${it.sourceId}" }) { group ->
                                    val selected = group.sourceId !in hiddenFedSources
                                    FilterChip(
                                        selected = selected,
                                        onClick = {
                                            hiddenFedSources = if (selected) hiddenFedSources + group.sourceId
                                            else hiddenFedSources - group.sourceId
                                        },
                                        label = {
                                            Text(
                                                "${container.sourceRegistry.byId(group.sourceId)?.meta?.shortName ?: group.sourceId} (${group.novels.size})",
                                                maxLines = 1,
                                                softWrap = false,
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        },
                                        shape = CircleShape,
                                        modifier = Modifier.height(30.dp)
                                    )
                                }
                            }
                        }
                        LazyColumn(
                            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 112.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f).fillMaxWidth().navigationBarsPadding()
                        ) {
                            visibleGroups.forEach { group ->
                                item(key = "hdr_${group.sourceId}") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        SourceBadge(group.sourceId)
                                        Text("${group.novels.size} results", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (group.error != null) {
                                        Text(
                                            group.error.take(28),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.error,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                            items(group.novels.take(6), key = { it.id }) { item ->
                                DiscoverListCard(item, onClick = { openNovelAndCache(item) })
                            }
                        }
                    }
                    }
                }
                listView -> {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 112.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize().navigationBarsPadding()
                    ) {
                        items(results, key = { it.id }) { item ->
                            DiscoverListCard(item, onClick = { openNovelAndCache(item) })
                        }
                        if (canLoadMore && results.isNotEmpty()) {
                            item(key = "load_more") {
                                OutlinedButton(
                                    onClick = { fetchSource(activeSourceId, query, page + 1, false, append = true) },
                                    enabled = !loadingMore,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (loadingMore) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    else Text("Load More (Page ${page + 1})")
                                }
                            }
                        }
                    }
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 112.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize().navigationBarsPadding()
                    ) {
                        items(results, key = { it.id }) { item ->
                            DiscoverGridCard(item, onClick = { openNovelAndCache(item) })
                        }
                        if (canLoadMore && results.isNotEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "load_more_grid") {
                                OutlinedButton(
                                    onClick = { fetchSource(activeSourceId, query, page + 1, false, append = true) },
                                    enabled = !loadingMore,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (loadingMore) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    else Text("Load More (Page ${page + 1})")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFilterSheet && activeSource != null) {
        ModalBottomSheet(onDismissRequest = { showFilterSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(start = 18.dp, end = 18.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("${activeSource.meta.displayName} Filters", style = MaterialTheme.typography.headlineSmall)
                Text("Ranking / Sort", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    activeSource.meta.orderBys.forEach { opt ->
                        FilterChip(
                            selected = selectedOrderBy == opt.value,
                            onClick = { selectedOrderBy = opt.value },
                            label = { Text(opt.label, maxLines = 1, softWrap = false) }
                        )
                    }
                }
                Text("Genre / Tag", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    activeSource.meta.genreTags.forEach { opt ->
                        FilterChip(
                            selected = selectedTag.orEmpty() == opt.value,
                            onClick = { selectedTag = opt.value.ifBlank { null } },
                            label = { Text(opt.label, maxLines = 1, softWrap = false) }
                        )
                    }
                }
                Button(
                    onClick = {
                        showFilterSheet = false
                        container.sessionState.discoverOrderBy = selectedOrderBy
                        container.sessionState.discoverTag = selectedTag
                        fetchSource(activeSourceId, "", 1, false, orderBy = selectedOrderBy, tag = selectedTag)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Apply Filters") }
            }
        }
    }

    if (showBrowserDialog && browserCheckTarget != null) {
        val (url, name) = browserCheckTarget!!
        SourceBrowserDialog(
            url = url,
            sourceName = name,
            onRetry = {
                showBrowserDialog = false
                if (!inSourceHub) fetchSource(activeSourceId, query, 1, federatedMode)
            },
            onDismiss = { showBrowserDialog = false }
        )
    }

    if (showAddFeedDialog) {
        AddCustomFeedDialog(
            onDismiss = { showAddFeedDialog = false },
            onSave = { name, url, type, user, pass ->
                val normalized = if (type == "RSS") RssSerialSource.normalizeFeedUrl(url) else url.trim()
                scope.launch {
                    container.database.customFeedDao().insert(
                        CustomFeedEntity(name = name.ifBlank { type }, url = normalized, feedType = type, username = user, password = pass)
                    )
                    showAddFeedDialog = false
                    onMessage("Added $type feed")
                }
            }
        )
    }
}

@Composable
private fun DiscoverListCard(novel: NovelEntity, onClick: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            NovelCover(
                novel = novel,
                modifier = Modifier.width(74.dp).height(111.dp),
                cornerRadius = 10.dp,
                compactThumbnail = true
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = novel.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (novel.status.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                novel.status,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = novel.author,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (novel.rating > 0f) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Star, contentDescription = null, tint = Color(0xFFFFC107), modifier = Modifier.size(12.dp))
                            Text(
                                "%.1f".format(novel.rating),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    if (novel.totalChapters > 0) {
                        Text(
                            "${novel.totalChapters} ch",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                if (novel.synopsis.isNotBlank()) {
                    Text(
                        text = novel.synopsis,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                // Greedy single-line 30-char budget for 3-4 tags + "+N" overflow pill
                val tags = novel.tags
                if (tags.isNotEmpty()) {
                    val shown = mutableListOf<String>()
                    var budget = 30
                    for (t in tags) {
                        if (shown.size >= 4) break
                        if (t.length + 2 <= budget || shown.isEmpty()) {
                            shown.add(t)
                            budget -= (t.length + 2)
                        } else break
                    }
                    val extra = tags.size - shown.size
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        shown.forEach { tag ->
                            Surface(color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f), shape = RoundedCornerShape(5.dp)) {
                                Text(
                                    tag,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                        if (extra > 0) {
                            Text("+$extra", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoverGridCard(novel: NovelEntity, onClick: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
                NovelCover(novel = novel, modifier = Modifier.fillMaxSize(), cornerRadius = 10.dp)
                if (novel.rating > 0f) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                    ) {
                        Row(modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Star, contentDescription = null, tint = Color(0xFFFFC107), modifier = Modifier.size(11.dp))
                            Spacer(Modifier.width(2.dp))
                            Text("%.1f".format(novel.rating), style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = Color.White, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
            Text(
                novel.title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val shortTags = novel.tags.take(2)
            if (shortTags.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    shortTags.forEach { tag ->
                        Surface(color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f), shape = RoundedCornerShape(5.dp)) {
                            Text(
                                tag.take(12),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun routeUrlToSource(input: String): String? {
    val lower = input.lowercase()
    return when {
        lower.contains("scribblehub.com/series/") -> "scribblehub"
        lower.contains("royalroad.com/fiction/") -> "royalroad"
        lower.contains("webnovel.com/book/") -> "webnovel"
        lower.contains("tapas.io/series/") -> "tapas"
        lower.contains("archiveofourown.org/works/") -> "ao3"
        lower.contains("forums.spacebattles.com/threads/") || lower.contains("forums.sufficientvelocity.com/threads/") -> "spacebattles"
        lower.contains("inkitt.com/stories/") -> "inkitt"
        lower.contains("wattpad.com/story/") -> "wattpad"
        lower.startsWith("http") && (lower.contains(".xml") || lower.contains("/feed") || lower.contains("/rss")) -> "rss_serial"
        else -> null
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddCustomFeedDialog(
    onDismiss: () -> Unit,
    onSave: (name: String, url: String, type: String, user: String, pass: String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("OPDS") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add OPDS / RSS Feed") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = type == "OPDS", onClick = { type = "OPDS" }, label = { Text("OPDS Catalog") })
                    FilterChip(selected = type == "RSS", onClick = { type = "RSS" }, label = { Text("RSS Web Serial") })
                }
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Label") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(if (type == "RSS") "Feed or Royal Road URL" else "OPDS 1.2 / 2.0 URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (type == "OPDS") {
                    OutlinedTextField(value = user, onValueChange = { user = it }, label = { Text("Username (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        value = pass,
                        onValueChange = { pass = it },
                        label = { Text("Password (optional)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Text(
                    if (type == "RSS") "Paste any RSS/Atom web serial feed URL. Summary-only feeds auto-fetch full chapters."
                    else "Supports OPDS 2.0 JSON & OPDS 1.2 XML (Calibre, Kavita, Komga).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(onClick = { if (url.isNotBlank()) onSave(name.trim(), url.trim(), type, user.trim(), pass) }, enabled = url.isNotBlank()) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
