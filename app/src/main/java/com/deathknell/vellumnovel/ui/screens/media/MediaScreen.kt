package com.deathknell.vellumnovel.ui.screens.media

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.deathknell.vellumnovel.data.media.MediaCenter
import com.deathknell.vellumnovel.data.media.MediaItem
import com.deathknell.vellumnovel.data.media.MediaKind
import com.deathknell.vellumnovel.data.media.MediaProgress
import com.deathknell.vellumnovel.data.media.MediaSearchHit
import com.deathknell.vellumnovel.data.media.MediaSection
import com.deathknell.vellumnovel.data.media.MediaSourceInfo
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.Pill
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.SectionSearch
import com.deathknell.vellumnovel.ui.components.SectionSwitch
import com.deathknell.vellumnovel.ui.components.SectionTitle
import kotlinx.coroutines.launch

/**
 * Comics (manga and manhwa) or Watch (anime and films). The same layout as Novels: search on top,
 * then Library, what you keep and where you stopped, or Browse, the sources that are on.
 */
@Composable
fun MediaScreen(
    center: MediaCenter,
    section: MediaSection,
    onOpenItem: (MediaItem) -> Unit,
    onResume: (MediaProgress) -> Unit,
    onOpenSite: (MediaSourceInfo, String) -> Unit,
    onOpenSources: () -> Unit,
    startBrowsing: Boolean = false
) {
    val rows by center.sources.collectAsStateWithLifecycle()
    val state by center.store.state.collectAsStateWithLifecycle()
    val video = section.isVideo
    val inSection: (String) -> Boolean = { k -> MediaKind.of(k)?.section == section }

    var browsing by rememberSaveable(section) { mutableStateOf(startBrowsing) }
    // 0 is All, then the section's kinds in order.
    var kindIndex by rememberSaveable(section) { mutableIntStateOf(0) }
    val kind = section.kinds.getOrNull(kindIndex - 1)
    val on = rows.filter { it.on && it.info.mediaKind?.section == section && (kind == null || it.info.mediaKind == kind) }.map { it.info }
    var picked by rememberSaveable(section, kindIndex) { mutableStateOf("") }
    val source = on.firstOrNull { it.id == picked } ?: on.firstOrNull()

    var words by rememberSaveable(section) { mutableStateOf("") }
    var hits by remember(section) { mutableStateOf<List<MediaSearchHit>?>(null) }
    var searching by remember(section) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    var items by remember(source?.id) { mutableStateOf(source?.let { center.cached(it.id) }) }
    var loading by remember(source?.id) { mutableStateOf(false) }
    var failed by remember(source?.id) { mutableStateOf<String?>(null) }
    var page by remember(source?.id) { mutableIntStateOf(1) }
    var more by remember(source?.id) { mutableStateOf(true) }

    fun load(next: Int) {
        val s = source ?: return
        if (s.opensSiteOnly || loading) return
        loading = true; failed = null
        scope.launch {
            runCatching { center.browse(s, next) }
                .onSuccess { got -> more = got.size > (items?.size ?: 0); items = got; page = next }
                .onFailure { failed = it.message ?: "Could not reach ${s.name}" }
            loading = false
        }
    }
    LaunchedEffect(source?.id, browsing) { if (browsing && items == null) load(1) }

    val ratio = if (video) 16f / 9f else 2f / 3f
    val cont = state.progress.filter { inSection(it.item.kind) && center.mayShow(it.item) }.take(12)
    val saved = state.saved.filter { inSection(it.kind) && center.mayShow(it) }
    val noun = if (video) "shows and films" else "manga and manhwa"

    LazyVerticalGrid(
        columns = GridCells.Fixed(if (video) 2 else 3),
        modifier = Modifier.fillMaxSize().imePadding().statusBarsPadding(),
        contentPadding = PaddingValues(start = Dimens.Page, end = Dimens.Page, bottom = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(if (video) 12.dp else 14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        wide {
            SectionSearch(
                text = words,
                onText = { words = it; if (it.isBlank()) hits = null },
                hint = "Search $noun",
                onSearch = {
                    if (words.isNotBlank()) {
                        searching = true
                        scope.launch { hits = center.searchAll(words).filter { it.source.mediaKind?.section == section }; searching = false }
                    }
                },
                onTune = onOpenSources,
                tuneLabel = "${section.label} sources and 18+",
                modifier = Modifier.bleed()
            )
        }
        val shownHits = hits
        if (searching || shownHits != null) {
            searchResults(center, section, words, searching, shownHits.orEmpty(), rows.filter { it.on && it.info.opensSiteOnly }.map { it.info }, onOpenItem, onOpenSite)
            return@LazyVerticalGrid
        }
        wide { SectionSwitch(browsing, onMine = { browsing = false }, onBrowse = { browsing = true }, modifier = Modifier.bleed()) }

        if (!browsing) {
            libraryPage(video, ratio, cont, saved, state.progress, onResume, onOpenItem, onBrowse = { browsing = true })
            return@LazyVerticalGrid
        }

        wide {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Pill("All", selected = kindIndex == 0, onClick = { kindIndex = 0 }) }
                section.kinds.forEachIndexed { i, k -> item { Pill(k.label, selected = kindIndex == i + 1, onClick = { kindIndex = i + 1 }) } }
            }
        }
        if (on.isEmpty()) {
            wide { Notice(title = "No ${kind?.label?.lowercase() ?: section.label.lowercase()} source is on", text = "Switch one on in the sources, or add a repo by link.") }
            wide { MainButton("Open the sources", onOpenSources) }
            return@LazyVerticalGrid
        }
        wide {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(on, key = { it.id }) { s -> Pill(if (s.mature) "${s.name} · 18+" else s.name, selected = s.id == source?.id, onClick = { picked = s.id }) }
                // Your own repos are added on the sources page, so the way there sits right after the sources.
                item(key = "add repo") { Pill("+ Add by repo link", selected = false, onClick = onOpenSources) }
            }
        }
        if (source != null && source.opensSiteOnly) {
            val last = state.settings.siteLast[source.id]
            wide { SiteCard(source, video, last != null, onOpen = { onOpenSite(source, source.url) }, onGoOn = { onOpenSite(source, last ?: source.url) }) }
            return@LazyVerticalGrid
        }
        if (source != null && source.note.isNotBlank()) {
            val licence = source.licence.takeIf { it.isNotBlank() && !source.note.contains(it) }
            wide { HelpText(source.note + (licence?.let { " $it." } ?: "")) }
        }

        val list = items.orEmpty()
        items(list, key = { it.key }) { item ->
            val p = state.progress.firstOrNull { it.item.key == item.key }
            MediaTile(item, ratio, onClick = { onOpenItem(item) }, progress = p?.fraction?.takeIf { video })
        }
        when {
            loading -> wide { Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() } }
            failed != null -> wide {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Notice(title = "Could not load ${source?.name}", text = failed.orEmpty())
                    SecondButton("Try again", onClick = { load(page) })
                }
            }
            list.isEmpty() -> wide { HelpText("Nothing here yet.") }
            more -> wide { SecondButton("Show more", onClick = { load(page + 1) }) }
        }
    }
}

private fun LazyGridScope.wide(content: @Composable () -> Unit) = item(span = { GridItemSpan(maxLineSpan) }) { content() }

/** The grid keeps the page's side space; a part that brings its own is drawn that much wider. */
private fun Modifier.bleed(): Modifier = layout { m, c ->
    val side = Dimens.Page.roundToPx()
    val p = m.measure(c.copy(minWidth = c.maxWidth + 2 * side, maxWidth = c.maxWidth + 2 * side))
    layout(c.maxWidth, p.height) { p.place(-side, 0) }
}

private fun LazyGridScope.libraryPage(
    video: Boolean,
    ratio: Float,
    cont: List<MediaProgress>,
    saved: List<MediaItem>,
    progress: List<MediaProgress>,
    onResume: (MediaProgress) -> Unit,
    onOpenItem: (MediaItem) -> Unit,
    onBrowse: () -> Unit
) {
    if (cont.isEmpty() && saved.isEmpty()) {
        wide {
            Column(Modifier.fillMaxWidth().padding(top = 40.dp, start = 12.dp, end = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(if (video) Icons.Rounded.PlayArrow else Icons.Rounded.AutoStories, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(52.dp))
                Text(if (video) "Nothing watched yet" else "Nothing read yet", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    if (video) "Shows and films you start or save wait here, with where you stopped." else "Manga and manhwa you start or save wait here, with the chapter you are on.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(4.dp))
                MainButton(if (video) "Find something to watch" else "Find something to read", onBrowse)
            }
        }
        return
    }
    val first = cont.firstOrNull()
    if (video && first != null) wide { PosterHero(first, onClick = { onResume(first) }) }
    val rest = if (video) cont.drop(1) else cont
    if (rest.isNotEmpty()) {
        wide { SectionTitle(if (video) "Keep watching" else "Keep reading") }
        wide {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(rest, key = { it.item.key }) { p ->
                    MediaTile(
                        p.item, ratio, onClick = { onResume(p) }, width = if (video) 200.dp else 112.dp,
                        line = p.partTitle.takeIf { it != "Play" && it != "Watch" && it != "Read" } ?: "Go on",
                        progress = p.fraction.takeIf { video }
                    )
                }
            }
        }
    }
    if (saved.isNotEmpty()) {
        wide { SectionTitle("Saved") }
        items(saved, key = { "saved " + it.key }) { item ->
            val p = progress.firstOrNull { it.item.key == item.key }
            MediaTile(item, ratio, onClick = { onOpenItem(item) }, progress = p?.fraction?.takeIf { video })
        }
    }
}

/** The show you were last on, as a big poster with its play button. */
@Composable
private fun PosterHero(p: MediaProgress, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 10f).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = onClick)) {
        if (p.item.cover.isNotBlank()) AsyncImage(model = p.item.cover, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF0000000)), startY = 120f)))
        Column(Modifier.align(Alignment.BottomStart).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Keep watching", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            Text(p.item.title, style = MaterialTheme.typography.headlineSmall, color = Color.White, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(onClick = onClick, color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary, shape = RoundedCornerShape(12.dp)) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(p.partTitle.takeIf { it != "Play" && it != "Watch" } ?: "Play", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
                if (p.fraction > 0f) {
                    Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x55FFFFFF))) {
                        Box(Modifier.fillMaxWidth(p.fraction).height(4.dp).background(MaterialTheme.colorScheme.primary))
                    }
                }
            }
        }
    }
}

/**
 * A service that runs its own reader or player. It gets a card of its own instead of made up covers:
 * its first letter in the section's colour, what it is and how it opens.
 */
@Composable
private fun SiteCard(source: MediaSourceInfo, video: Boolean, wasThere: Boolean, onOpen: () -> Unit, onGoOn: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(colors.surfaceContainerHigh)) {
        Box(Modifier.fillMaxWidth().height(120.dp).background(Brush.linearGradient(listOf(colors.primary.copy(alpha = 0.55f), colors.surfaceContainerHighest)))) {
            Text(
                source.name.take(1).uppercase(),
                style = MaterialTheme.typography.displayLarge,
                fontWeight = FontWeight.Black,
                color = Color.White.copy(alpha = 0.9f),
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 18.dp, bottom = 6.dp)
            )
            Surface(color = Color(0x99000000), contentColor = Color.White, shape = RoundedCornerShape(8.dp), modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)) {
                Text("Opens its own site", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
            }
        }
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(source.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (source.note.isNotBlank()) Text(source.note, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            Text(
                if (video) "Its shows play in its own player inside this app, with its own free episodes and ads. Your place is kept there."
                else "Its chapters open in its own reader inside this app, with its own free chapters and ads. Your place is kept there.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant
            )
            Spacer(Modifier.height(2.dp))
            if (wasThere) {
                MainButton("Go on where you were", onGoOn, icon = Icons.Rounded.OpenInBrowser, modifier = Modifier.fillMaxWidth())
                SecondButton("Open its home page", onOpen, modifier = Modifier.fillMaxWidth())
            } else MainButton("Open ${source.name}", onOpen, icon = Icons.Rounded.OpenInBrowser, modifier = Modifier.fillMaxWidth())
        }
    }
}

private fun LazyGridScope.searchResults(
    center: MediaCenter,
    section: MediaSection,
    words: String,
    searching: Boolean,
    hits: List<MediaSearchHit>,
    sites: List<MediaSourceInfo>,
    onOpenItem: (MediaItem) -> Unit,
    onOpenSite: (MediaSourceInfo, String) -> Unit
) {
    if (searching) wide { Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() } }
    section.kinds.forEach { kind ->
        val found = hits.filter { it.source.mediaKind == kind && it.items.isNotEmpty() }
        val siteRows = sites.filter { it.mediaKind == kind && center.siteSearch(it, words) != null }
        if (found.isEmpty() && siteRows.isEmpty()) return@forEach
        wide { SectionTitle(kind.label) }
        found.forEach { hit ->
            wide { Text(hit.source.name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            wide {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(hit.items, key = { it.key }) { item ->
                        MediaTile(item, kind.coverRatio(), onClick = { onOpenItem(item) }, width = if (kind.isVideo) 200.dp else 112.dp)
                    }
                }
            }
        }
        if (siteRows.isNotEmpty()) wide {
            GroupCard {
                siteRows.forEach { s ->
                    ListRow(title = "Search on ${s.name}", subtitle = "Opens ${s.name}'s own search", icon = Icons.Rounded.OpenInBrowser,
                        onClick = { onOpenSite(s, center.siteSearch(s, words) ?: s.url) })
                }
            }
        }
    }
    val inSection = sites.filter { it.mediaKind?.section == section }
    if (!searching && hits.none { it.items.isNotEmpty() } && inSection.none { center.siteSearch(it, words) != null }) {
        wide { HelpText("Nothing found for \"$words\" on the sources that are on.") }
    }
    val failed = hits.filter { it.failed }.map { it.source.name }
    if (!searching && failed.isNotEmpty()) wide { HelpText("Could not reach: " + failed.joinToString(", ") + ".") }
}
