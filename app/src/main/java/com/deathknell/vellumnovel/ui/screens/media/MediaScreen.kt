package com.deathknell.vellumnovel.ui.screens.media

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.data.media.MediaCenter
import com.deathknell.vellumnovel.data.media.MediaItem
import com.deathknell.vellumnovel.data.media.MediaKind
import com.deathknell.vellumnovel.data.media.MediaProgress
import com.deathknell.vellumnovel.data.media.MediaSearchHit
import com.deathknell.vellumnovel.data.media.MediaSourceInfo
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.Pill
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.components.Segments
import com.deathknell.vellumnovel.ui.components.TabHeader
import kotlinx.coroutines.launch

/** The Media tab: manga, manhwa, anime and films from the sources that are on. */
@Composable
fun MediaScreen(
    center: MediaCenter,
    onOpenItem: (MediaItem) -> Unit,
    onResume: (MediaProgress) -> Unit,
    onOpenSite: (MediaSourceInfo, String) -> Unit,
    onOpenSources: () -> Unit
) {
    val rows by center.sources.collectAsStateWithLifecycle()
    val state by center.store.state.collectAsStateWithLifecycle()
    var kindIndex by rememberSaveable { mutableIntStateOf(0) }
    val kind = MediaKind.entries[kindIndex]
    val on = rows.filter { it.on && it.info.mediaKind == kind }.map { it.info }
    var picked by rememberSaveable(kind) { mutableStateOf("") }
    val source = on.firstOrNull { it.id == picked } ?: on.firstOrNull()

    var words by rememberSaveable { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<MediaSearchHit>?>(null) }
    var searching by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current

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
    LaunchedEffect(source?.id) { if (items == null) load(1) }

    val ratio = kind.coverRatio()
    val columns = if (kind.isVideo) 2 else 3
    val cont = state.progress.filter { it.item.kind == kind.key }.take(12)
    val saved = state.saved.filter { it.kind == kind.key }

    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = Dimens.Page, end = Dimens.Page, bottom = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        full {
            // The grid already keeps the page's side space, so the header is drawn that much wider.
            TabHeader("Media", subtitle = "Manga, manhwa, anime and films", modifier = Modifier.layout { m, c ->
                val side = Dimens.Page.roundToPx()
                val p = m.measure(c.copy(minWidth = c.maxWidth + 2 * side, maxWidth = c.maxWidth + 2 * side))
                layout(c.maxWidth, p.height) { p.place(-side, 0) }
            }) {
                IconButton(onClick = onOpenSources) { Icon(Icons.Rounded.Tune, contentDescription = "Media sources") }
            }
        }
        full {
            OutlinedTextField(
                value = words,
                onValueChange = { words = it; if (it.isBlank()) hits = null },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("Search all kinds") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (words.isNotEmpty()) IconButton(onClick = { words = ""; hits = null }) { Icon(Icons.Rounded.Close, contentDescription = "Clear") }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    if (words.isNotBlank()) {
                        focus.clearFocus(); searching = true
                        scope.launch { hits = center.searchAll(words); searching = false }
                    }
                }),
                shape = MaterialTheme.shapes.extraLarge
            )
        }

        val shownHits = hits
        if (searching || shownHits != null) {
            searchResults(center, words, searching, shownHits.orEmpty(), rows.filter { it.on && it.info.opensSiteOnly }.map { it.info }, onOpenItem, onOpenSite)
            return@LazyVerticalGrid
        }

        full { Segments(MediaKind.entries.map { it.label }, kindIndex, { kindIndex = it }) }

        if (cont.isNotEmpty()) {
            full { SectionTitle("Continue") }
            full {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(cont, key = { it.item.key }) { p ->
                        MediaTile(
                            p.item, ratio, onClick = { onResume(p) }, width = if (kind.isVideo) 200.dp else 112.dp,
                            line = p.partTitle.takeIf { it != "Play" && it != "Watch" && it != "Read" } ?: "Go on",
                            progress = p.fraction.takeIf { kind.isVideo }
                        )
                    }
                }
            }
        }
        if (saved.isNotEmpty()) {
            full { SectionTitle("Saved") }
            full {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(saved, key = { it.key }) { item -> MediaTile(item, ratio, onClick = { onOpenItem(item) }, width = if (kind.isVideo) 200.dp else 112.dp) }
                }
            }
        }

        if (on.isEmpty()) {
            full {
                Notice(
                    title = "No ${kind.label.lowercase()} source is on",
                    text = "Switch one on in Media sources, or add a repo by link."
                )
            }
            full { MainButton("Open Media sources", onOpenSources) }
            return@LazyVerticalGrid
        }

        full {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(on, key = { it.id }) { s -> Pill(s.name, selected = s.id == source?.id, onClick = { picked = s.id }) }
            }
        }

        if (source != null && source.opensSiteOnly) {
            val last = state.settings.siteLast[source.id]
            full { SiteCard(source, last != null, onOpen = { onOpenSite(source, source.url) }, onGoOn = { onOpenSite(source, last ?: source.url) }) }
            return@LazyVerticalGrid
        }
        if (source != null && source.note.isNotBlank()) full { HelpText(source.note + if (source.licence.isNotBlank()) " " + source.licence + "." else "") }

        val list = items.orEmpty()
        items(list, key = { it.key }) { item ->
            val p = state.progress.firstOrNull { it.item.key == item.key }
            MediaTile(item, ratio, onClick = { onOpenItem(item) }, progress = p?.fraction?.takeIf { kind.isVideo })
        }
        when {
            loading -> full { Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() } }
            failed != null -> full {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Notice(title = "Could not load ${source?.name}", text = failed.orEmpty())
                    SecondButton("Try again", onClick = { load(page) })
                }
            }
            list.isEmpty() -> full { HelpText("Nothing here yet.") }
            more -> full { SecondButton("Show more", onClick = { load(page + 1) }) }
        }
    }
}

private fun LazyGridScope.full(content: @Composable () -> Unit) = item(span = { GridItemSpan(maxLineSpan) }) { content() }

@Composable
private fun SiteCard(source: MediaSourceInfo, wasThere: Boolean, onOpen: () -> Unit, onGoOn: () -> Unit) {
    GroupCard {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(source.name, style = MaterialTheme.typography.titleLarge)
            if (source.note.isNotBlank()) Text(source.note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "It opens in its own reader or player inside this app, with its own free chapters, episodes and ads.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            if (wasThere) {
                MainButton("Go on where you were", onGoOn, icon = Icons.Rounded.OpenInBrowser)
                SecondButton("Open its home page", onOpen)
            } else MainButton("Open ${source.name}", onOpen, icon = Icons.Rounded.OpenInBrowser)
        }
    }
}

private fun LazyGridScope.searchResults(
    center: MediaCenter,
    words: String,
    searching: Boolean,
    hits: List<MediaSearchHit>,
    sites: List<MediaSourceInfo>,
    onOpenItem: (MediaItem) -> Unit,
    onOpenSite: (MediaSourceInfo, String) -> Unit
) {
    if (searching) full { Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() } }
    MediaKind.entries.forEach { kind ->
        val found = hits.filter { it.source.mediaKind == kind && it.items.isNotEmpty() }
        val siteRows = sites.filter { it.mediaKind == kind && center.siteSearch(it, words) != null }
        if (found.isEmpty() && siteRows.isEmpty()) return@forEach
        full { SectionTitle(kind.label) }
        found.forEach { hit ->
            full { Text(hit.source.name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            full {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(hit.items, key = { it.key }) { item ->
                        MediaTile(item, kind.coverRatio(), onClick = { onOpenItem(item) }, width = if (kind.isVideo) 200.dp else 112.dp)
                    }
                }
            }
        }
        if (siteRows.isNotEmpty()) full {
            GroupCard {
                siteRows.forEach { s ->
                    ListRow(title = "Search on ${s.name}", subtitle = "Opens ${s.name}'s own search", icon = Icons.Rounded.OpenInBrowser,
                        onClick = { onOpenSite(s, center.siteSearch(s, words) ?: s.url) })
                }
            }
        }
    }
    if (!searching && hits.none { it.items.isNotEmpty() } && sites.none { center.siteSearch(it, words) != null }) {
        full { HelpText("Nothing found for \"$words\" on the sources that are on.") }
    }
    val failed = hits.filter { it.failed }.map { it.source.name }
    if (!searching && failed.isNotEmpty()) full { HelpText("Could not reach: " + failed.joinToString(", ") + ".") }
}
