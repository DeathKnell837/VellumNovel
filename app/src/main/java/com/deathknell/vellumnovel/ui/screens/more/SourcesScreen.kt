package com.deathknell.vellumnovel.ui.screens.more

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.CustomFeedEntity
import com.deathknell.vellumnovel.data.local.ExtensionRepoEntity
import com.deathknell.vellumnovel.data.local.InstalledExtensionEntity
import com.deathknell.vellumnovel.data.media.MediaSection
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.sources.NovelSource
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.ExtensionIconAvatar
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.data.sources.NovelPick
import com.deathknell.vellumnovel.data.sources.NovelPicks
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.Pill
import com.deathknell.vellumnovel.ui.components.PinButton
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.components.SourceBrowserDialog
import com.deathknell.vellumnovel.ui.components.SwitchRow
import com.deathknell.vellumnovel.ui.screens.media.mediaSourceRows
import com.deathknell.vellumnovel.ui.theme.Section
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** What is open on top of the page. */
private sealed interface Open {
    data class Site(val id: String) : Open
    data class Mine(val id: String) : Open
    data class SourceList(val id: Long) : Open
    data class Feed(val id: Long) : Open
    data class AddSource(val address: String = "") : Open
    data object AddFeed : Open
    data class Plugin(val id: String) : Open
    data object AddRepository : Open
    data class Pick(val id: String) : Open
}

/** All sources on one page. Novels, Comics and Watch have the same groups in the same order. */
@Composable
fun SourcesScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    onOpenSource: (String) -> Unit,
    onPickSourceFile: () -> Unit,
    onOpenPluginList: (String) -> Unit = {},
    onOpenMyPlugins: () -> Unit = {},
    onOpenMediaList: (MediaSection, String) -> Unit = { _, _ -> },
    onOpenMyMediaPlugins: (MediaSection) -> Unit = {},
    start: Section = Section.NOVELS,
    /** Tries the recommended sites when that was long ago. */
    testPicks: Boolean = false,
    online: () -> Boolean = { ResilientHttpClient.looksOnline() != false },
    now: Long = remember { System.currentTimeMillis() }
) {
    val db = container.database
    val registry = container.sourceRegistry
    val prefs by container.preferencesStore.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferences())
    val health by db.sourceHealthDao().observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val added by container.extensionManager.observeInstalled().collectAsStateWithLifecycle(initialValue = emptyList())
    val lists by container.extensionManager.observeRepos().collectAsStateWithLifecycle(initialValue = emptyList())
    val offered by container.extensionManager.catalogByRepo.collectAsStateWithLifecycle()
    val feeds by db.customFeedDao().observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val plugins by container.plugins.installed.collectAsStateWithLifecycle()
    val pluginLists by container.plugins.lists.collectAsStateWithLifecycle()
    val waiting by container.plugins.waiting.collectAsStateWithLifecycle()
    val addingMany by container.plugins.adding.collectAsStateWithLifecycle()
    val setup by container.setup.state.collectAsStateWithLifecycle()
    val picks = container.novelPicks
    val pickTests by picks.tests.collectAsStateWithLifecycle()
    val pickRuns by picks.running.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { if (testPicks) picks.testIfOld() }
    // Known here too, so a source shows up in the moment it is added.
    val active by registry.sourcesFlow.collectAsStateWithLifecycle()

    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf<Open?>(null) }
    var browser by remember { mutableStateOf<Pair<NovelSource, String>?>(null) }
    val checker = rememberSourceChecker(registry, online, now)
    val checking = checker.checking
    val offline = checker.offline
    val clock = checker.clock
    val check = checker::check

    val healthOf = remember(health) { health.associateBy { it.sourceId } }
    fun statusOf(id: String, on: Boolean) = SourceStatus.of(healthOf[id], on, clock)

    val pinned = remember(prefs.sourcesPinned, active, added, plugins) { prefs.sourcesPinned.filterTo(HashSet()) { registry.byId(it) != null } }
    fun pin(id: String, on: Boolean) { scope.launch { container.preferencesStore.setSourcesPinned(setOf(id), on) } }

    // A vellumnovel:// link only fills in the address. The reader decides whether to add it.
    LaunchedEffect(Unit) {
        val session = container.sessionState
        val link = session.pendingExtensionRepoUrl ?: session.pendingExtensionSourceUrl
        if (!link.isNullOrBlank()) {
            session.pendingExtensionRepoUrl = null
            session.pendingExtensionSourceUrl = null
            open = Open.AddSource(link)
        }
    }

    val myActive = remember(added, active) { added.filter { it.enabled }.mapNotNull { registry.byId(it.id) } }
    val myPlugins = remember(plugins, active) { plugins.filter { it.enabled }.mapNotNull { registry.byId(it.sourceId) } }
    val inUse = registry.sites.filter { it.meta.id !in prefs.sourcesOff } + myActive + myPlugins
    val wantsCheck = inUse.firstOrNull { statusOf(it.meta.id, true).mood == SourceStatus.Mood.WANTS_CHECK }

    var tab by rememberSaveable { mutableStateOf(start) }
    val media = when (tab) {
        Section.NOVELS -> null
        Section.COMICS -> MediaSection.COMICS
        Section.WATCH -> MediaSection.WATCH
    }
    val mediaRows = media?.let { m ->
        key(m) { mediaSourceRows(container.media, m, onMessage, onOpenPluginList = { onOpenMediaList(m, it) }, onOpenMyPlugins = { onOpenMyMediaPlugins(m) }, testPicks = testPicks) }
    }

    BackPage(title = "Sources", onBack = onBack) {
        item(key = "tabs") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Section.entries.forEach { s -> Pill(s.label, tab == s, { tab = s }) }
            }
        }
        item(key = "intro") {
            HelpText(if (media == null) "Where Browse finds novels. Turn one off and your saved novels stay." else "Where ${tab.label} finds its titles. Turn one off and what you saved stays.")
        }
        setup.found?.let { found ->
            item(key = "before") { SetupOffer(found, onBringBack = { container.setup.bringBack(onMessage) }, onDismiss = container.setup::dismiss) }
        }
        if (mediaRows != null) {
            mediaRows()
            return@BackPage
        }
        if (offline) {
            item(key = "offline") {
                Notice(
                    title = "You are offline",
                    text = "Sources can't be checked now. Saved chapters still open.",
                    icon = Icons.Rounded.WifiOff,
                    actionLabel = "Try again",
                    onAction = { check(inUse) }
                )
            }
        } else if (wantsCheck != null) {
            item(key = "check") {
                Notice(
                    title = "${wantsCheck.meta.displayName} wants to check you're human",
                    text = "Open it once, then come back.",
                    icon = Icons.Rounded.VerifiedUser,
                    actionLabel = "Open site",
                    onAction = { browser = wantsCheck to registry.checkPage(wantsCheck) }
                )
            }
        }

        if (waiting > 0) item(key = "waiting") {
            SourcesComingBack(waiting, addingMany, onTryAgain = { container.appScope.launch { container.plugins.fetchWaiting() } })
        }

        item(key = "recommended") {
            fun added(pick: NovelPick) = plugins.firstOrNull { it.id == pick.id }
            fun showPick(pick: NovelPick) { open = if (!pick.plugin) Open.Site(pick.id) else if (added(pick) != null) Open.Plugin(pick.id) else Open.Pick(pick.id) }
            RecommendedNovels(
                NovelPicks.ALL, pickTests, pickRuns, clock,
                stateOf = { pick ->
                    val on = if (pick.plugin) added(pick)?.enabled else pick.id !in prefs.sourcesOff
                    when (on) { null -> PickState.ADD; true -> PickState.IN_USE; false -> PickState.OFF }
                },
                onOpen = ::showPick,
                onAct = { pick ->
                    when {
                        !pick.plugin -> scope.launch { container.preferencesStore.setSourceOn(pick.id, true) }
                        added(pick) != null -> scope.launch { container.plugins.setEnabled(pick.id, true) }
                        else -> showPick(pick)
                    }
                },
                onTest = { if (online()) picks.test() else onMessage("You are offline. Try again when you have a connection.") }
            )
        }

        item(key = "plugins") {
            Column {
                SectionTitle("Plugins")
                GroupCard {
                    if (plugins.size > FEW) {
                        val on = plugins.count { it.enabled }
                        val pins = plugins.count { it.sourceId in pinned }
                        ListRow(
                            title = "Your plugins",
                            subtitle = "${plugins.size} added, $on on" + if (pins > 0) ", $pins pinned" else "",
                            icon = Icons.Rounded.Extension,
                            onClick = onOpenMyPlugins
                        )
                        RowDivider()
                    } else plugins.forEach { plugin ->
                        registry.byId(plugin.sourceId)?.let { source ->
                            SourceRow(
                                source = source,
                                on = plugin.enabled,
                                status = statusOf(plugin.sourceId, plugin.enabled),
                                busy = plugin.sourceId in checking,
                                pinned = plugin.sourceId in pinned,
                                onPin = { pin(plugin.sourceId, it) },
                                onOpen = { open = Open.Plugin(plugin.id) },
                                onSwitch = { on -> scope.launch { container.plugins.setEnabled(plugin.id, on) } }
                            )
                            RowDivider()
                        }
                    }
                    pluginLists.forEach { list ->
                        val newer = remember(list, plugins) { container.plugins.updates(list).size }
                        ListRow(
                            title = PluginLists.title(list),
                            subtitle = when {
                                newer > 0 -> countOf(newer, "new version")
                                list.entries.isEmpty() -> "Tap to see its plugins"
                                else -> countOf(list.entries.size, "plugin") + " to pick from"
                            },
                            icon = Icons.Rounded.FormatListBulleted,
                            onClick = { onOpenPluginList(list.id) }
                        )
                        RowDivider()
                    }
                    ListRow(
                        title = "Add another repo",
                        subtitle = "By its link",
                        icon = Icons.Rounded.Add,
                        onClick = { open = Open.AddRepository }
                    )
                }
            }
        }

        item(key = "built-in") {
            Column {
                SectionTitle("Built in")
                GroupCard {
                    registry.sites.forEachIndexed { i, source ->
                        val on = source.meta.id !in prefs.sourcesOff
                        if (i > 0) RowDivider()
                        SourceRow(
                            source = source,
                            on = on,
                            status = statusOf(source.meta.id, on),
                            busy = source.meta.id in checking,
                            pinned = source.meta.id in pinned,
                            onPin = { pin(source.meta.id, it) },
                            onOpen = { open = Open.Site(source.meta.id) },
                            onSwitch = { scope.launch { container.preferencesStore.setSourceOn(source.meta.id, it) } }
                        )
                    }
                }
                Spacer(Modifier.size(12.dp))
                SecondButton(
                    text = if (checking.isEmpty()) "Check now" else "Checking",
                    enabled = checking.isEmpty() && inUse.isNotEmpty(),
                    onClick = { check(inUse) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        item(key = "added") {
            Column {
                SectionTitle("Added by you")
                GroupCard {
                    added.forEach { mine ->
                        registry.byId(mine.id)?.let { source ->
                            SourceRow(
                                source = source,
                                on = mine.enabled,
                                status = statusOf(mine.id, mine.enabled),
                                busy = mine.id in checking,
                                pinned = mine.id in pinned,
                                onPin = { pin(mine.id, it) },
                                onOpen = { open = Open.Mine(mine.id) },
                                onSwitch = { container.extensionManager.setEnabled(mine.id, it) }
                            )
                            RowDivider()
                        }
                    }
                    lists.forEach { list ->
                        ListRow(
                            title = list.name,
                            subtitle = countOf(offered[list.id]?.size ?: list.sourceCount, "source") + " to pick from",
                            icon = Icons.Rounded.FormatListBulleted,
                            onClick = { open = Open.SourceList(list.id) }
                        )
                        RowDivider()
                    }
                    ListRow(
                        title = "Add a source",
                        subtitle = "From a file or a web address",
                        icon = Icons.Rounded.Add,
                        onClick = { open = Open.AddSource() }
                    )
                }
            }
        }

        item(key = "feeds") {
            Column {
                SectionTitle("Feeds")
                GroupCard {
                    feeds.forEach { feed ->
                        ListRow(
                            title = feed.name,
                            subtitle = if (feed.isCatalog) "Book catalog" else "Story feed",
                            icon = if (feed.isCatalog) Icons.AutoMirrored.Rounded.LibraryBooks else Icons.Rounded.RssFeed,
                            onClick = { open = Open.Feed(feed.id) }
                        )
                        RowDivider()
                    }
                    ListRow(
                        title = "Add a feed",
                        subtitle = "Follow a story or a catalog",
                        icon = Icons.Rounded.Add,
                        onClick = { open = Open.AddFeed }
                    )
                }
            }
        }

        item(key = "pins") {
            val has = pinned.isNotEmpty()
            Column {
                SectionTitle("More")
                GroupCard {
                    SwitchRow(
                        title = "Pinned sources only",
                        subtitle = when {
                            !has -> "Tap the pin next to a source first"
                            registry.sites.any { it.meta.id in pinned } -> "Browse shows novels from the ones you pinned, and no others"
                            else -> "Browse shows novels from the ones you pinned. For you still uses the built-in ones"
                        },
                        checked = has && prefs.pinnedOnly,
                        enabled = has,
                        onCheckedChange = { on -> scope.launch { container.preferencesStore.setPinnedOnly(on) } }
                    )
                }
            }
        }
    }

    val close: () -> Unit = { open = null }
    when (val o = open) {
        null -> Unit
        is Open.Pick -> NovelPicks.ALL.firstOrNull { it.id == o.id }?.let { PickSheet(container, it, onMessage, close) }
        is Open.Site -> registry.byId(o.id)?.let { source ->
            val on = o.id !in prefs.sourcesOff
            SourceSheet(
                source = source,
                status = statusOf(o.id, on),
                busy = o.id in checking,
                on = on,
                onCheck = { check(listOf(source)) },
                onOpenSite = { close(); browser = source to (if (statusOf(o.id, true).mood == SourceStatus.Mood.WANTS_CHECK) registry.checkPage(source) else source.meta.webUrl) },
                onBrowse = { close(); onOpenSource(o.id) },
                onRemove = null,
                onDismiss = close
            )
        }
        is Open.Mine -> {
            val mine: InstalledExtensionEntity? = added.firstOrNull { it.id == o.id }
            val source = registry.byId(o.id)
            if (mine != null && source != null) {
                SourceSheet(
                    source = source,
                    status = statusOf(o.id, mine.enabled),
                    busy = o.id in checking,
                    on = mine.enabled,
                    onCheck = { check(listOf(source)) },
                    onOpenSite = { close(); browser = source to (if (statusOf(o.id, true).mood == SourceStatus.Mood.WANTS_CHECK) registry.checkPage(source) else source.meta.webUrl) },
                    onBrowse = { close(); onOpenSource(o.id) },
                    onRemove = {
                        close()
                        scope.launch {
                            container.extensionManager.uninstall(o.id)
                            onMessage("${mine.name} was removed")
                        }
                    },
                    sourceFile = { container.extensionManager.exportSpecJson(mine) },
                    onDismiss = close
                )
            }
        }
        is Open.Plugin -> {
            val plugin = plugins.firstOrNull { it.id == o.id }
            val source = plugin?.let { registry.byId(it.sourceId) }
            if (plugin != null && source != null) {
                SourceSheet(
                    source = source,
                    status = statusOf(plugin.sourceId, plugin.enabled),
                    busy = plugin.sourceId in checking,
                    on = plugin.enabled,
                    onCheck = { check(listOf(source)) },
                    onOpenSite = { close(); browser = source to (if (statusOf(plugin.sourceId, true).mood == SourceStatus.Mood.WANTS_CHECK) registry.checkPage(source) else source.meta.webUrl) },
                    onBrowse = { close(); onOpenSource(plugin.sourceId) },
                    onRemove = {
                        close()
                        scope.launch {
                            container.plugins.remove(plugin.id)
                            onMessage("${plugin.name} was removed")
                        }
                    },
                    onDismiss = close
                )
            }
        }
        Open.AddRepository -> AddRepositorySheet(
            onOpen = { link ->
                try {
                    Result.success(container.plugins.openLink(link).also { container.plugins.keepList(it) }.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }
            },
            onOpened = { close(); onOpenPluginList(it) },
            onDismiss = close
        )
        is Open.SourceList -> lists.firstOrNull { it.id == o.id }?.let { list: ExtensionRepoEntity ->
            SourceListSheet(
                list = list,
                offered = offered[list.id].orEmpty(),
                added = added.associateBy({ it.id }, { it.version }),
                onAdd = { container.extensionManager.installSpec(it, list.url).map { saved -> saved.name } },
                onRefresh = { container.extensionManager.refreshRepo(list).exceptionOrNull()?.let(PlainError::of) },
                onRemove = {
                    close()
                    scope.launch {
                        container.extensionManager.removeRepo(list)
                        onMessage("${list.name} was removed")
                    }
                },
                onDismiss = close
            )
        }
        is Open.Feed -> feeds.firstOrNull { it.id == o.id }?.let { feed ->
            FeedSheet(
                feed = feed,
                onBrowse = { close(); onOpenSource(if (feed.isCatalog) "opds" else "rss_serial") },
                onRemove = {
                    close()
                    scope.launch {
                        db.customFeedDao().delete(feed)
                        onMessage("${feed.name} was removed")
                    }
                },
                onDismiss = close
            )
        }
        is Open.AddSource -> AddSourceSheet(
            startAddress = o.address,
            onAdd = { address, anyway -> container.extensionManager.addFromAddress(address, anyway) },
            onPickFile = { close(); onPickSourceFile() },
            onOneAdded = { close(); onMessage("$it was added") },
            onListAdded = { open = Open.SourceList(it) },
            onDismiss = close
        )
        Open.AddFeed -> AddFeedSheet(
            onAdd = { draft -> addFeed(container, draft) },
            onAdded = { close(); onMessage("$it was added. You find it in Browse.") },
            onDismiss = close
        )
    }

    browser?.let { (source, url) ->
        val done = {
            browser = null
            check(listOf(source))
        }
        SourceBrowserDialog(url = url, sourceName = source.meta.displayName, onRetry = done, onDismiss = done)
    }
}

internal val CustomFeedEntity.isCatalog: Boolean get() = feedType.equals("OPDS", ignoreCase = true)

/** More plugins than this get a page of their own. */
private const val FEW = 6

internal fun countOf(n: Int, word: String): String = if (n == 1) "1 $word" else "$n ${word}s"

@Composable
private fun SourceRow(
    source: NovelSource,
    on: Boolean,
    status: SourceStatus,
    busy: Boolean,
    pinned: Boolean,
    onPin: (Boolean) -> Unit,
    onOpen: () -> Unit,
    onSwitch: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClickLabel = "Details", onClick = onOpen)
            .defaultMinSize(minHeight = 76.dp).padding(start = 16.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SourceIcon(source)
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(source.meta.displayName, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            StatusLine(status, busy)
        }
        PinButton(source.meta.displayName, pinned, onPin)
        Switch(
            checked = on,
            onCheckedChange = onSwitch,
            modifier = Modifier.semantics { contentDescription = "Use ${source.meta.displayName}" }
        )
    }
}

@Composable
internal fun SourceIcon(source: NovelSource) {
    ExtensionIconAvatar(
        label = source.meta.iconLabel,
        accentColor = Color(source.meta.accentColorHex),
        iconUrl = source.meta.iconUrl,
        iconGlyph = source.meta.iconGlyph,
        size = 44.dp
    )
}

@Composable
internal fun StatusLine(status: SourceStatus, busy: Boolean) {
    val colors = MaterialTheme.colorScheme
    val icon = when (status.mood) {
        SourceStatus.Mood.GOOD -> Icons.Rounded.CheckCircle to colors.primary
        SourceStatus.Mood.LIMITED -> Icons.Rounded.BookmarkBorder to colors.tertiary
        SourceStatus.Mood.WANTS_CHECK -> Icons.Rounded.VerifiedUser to colors.tertiary
        SourceStatus.Mood.BAD -> Icons.Rounded.ErrorOutline to colors.error
        SourceStatus.Mood.UNKNOWN -> null
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (busy) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            } else if (icon != null) {
                Icon(icon.first, contentDescription = null, tint = icon.second, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(if (busy) "Checking" else status.text, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
        }
        if (!busy && status.checked.isNotEmpty()) {
            Text(status.checked, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
}
