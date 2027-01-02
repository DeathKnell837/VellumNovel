package com.deathknell.vellumnovel.ui.screens.more

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Spellcheck
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.ThumbUpOffAlt
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.BuildConfig
import com.deathknell.vellumnovel.data.engine.LibraryTextFixer
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.components.TabHeader
import com.deathknell.vellumnovel.ui.navigation.Routes
import java.time.LocalDate

private class MoreItem(val route: String, val title: String, val line: String, val icon: ImageVector, val waits: Int = 0)

/** Not a page: opens the sheet for adding books. */
const val MORE_IMPORT = "import"

/** Four groups, each row in the one place a reader would look for it: what you have, where it comes from, how it reads, the app. */
private fun groups(l: MoreLines): List<Pair<String, List<MoreItem>>> = listOf(
    "Library" to listOf(
        MoreItem(MORE_IMPORT, "Add books", "From this phone or another reader app", Icons.Rounded.FileDownload),
        MoreItem(Routes.CONTENT, "NSFW sorting", l.sorting, Icons.Rounded.VisibilityOff, l.sortingWaits),
        MoreItem(Routes.CLEANUP, "Clean up", "Find books and files you have twice", Icons.Rounded.CleaningServices),
        MoreItem(Routes.BACKUP, "Backup", l.backup, Icons.Rounded.Backup)
    ),
    "Sources" to listOf(
        MoreItem(Routes.SOURCES, "Novel sources", l.sources, Icons.Rounded.Public, l.sourcesWait),
        MoreItem(Routes.MEDIA_SOURCES, "Comics and Watch sources", l.mediaSources, Icons.Rounded.VideoLibrary),
        MoreItem(
            Routes.FIND_SOURCES, "Change source",
            when (l.withoutSource) { 0 -> "Move many novels at once"; 1 -> "1 novel has none"; else -> "${l.withoutSource} novels have none" },
            Icons.Rounded.SwapHoriz, l.withoutSource
        ),
        MoreItem(Routes.TASTE, "My taste", "What Browse looks for and leaves out", Icons.Rounded.ThumbUpOffAlt),
        MoreItem(Routes.UPDATE_CHECKS, "New chapter checks", l.checks, Icons.Rounded.NotificationsNone)
    ),
    "Reading" to listOf(
        MoreItem(Routes.READING, "Reading settings", l.reading, Icons.AutoMirrored.Rounded.MenuBook),
        MoreItem(Routes.TEXT_FIXES, "Text fixes", l.textFixes, Icons.Rounded.Spellcheck),
        MoreItem(Routes.STATS, "Reading stats", l.stats, Icons.Rounded.BarChart)
    ),
    "App" to listOf(
        MoreItem(Routes.APPEARANCE, "Appearance", l.appearance, Icons.Rounded.Palette),
        MoreItem(Routes.STORAGE, "Storage", "What takes up space", Icons.Rounded.Storage),
        MoreItem(Routes.HELP, "Help", "Short answers to common questions", Icons.AutoMirrored.Rounded.HelpOutline),
        if (l.newVersion.isEmpty()) MoreItem(Routes.ABOUT, "About", "Version ${BuildConfig.VERSION_NAME}, updates and what is new", Icons.Rounded.Info)
        else MoreItem(Routes.ABOUT, "About", "Version ${l.newVersion} is here", Icons.Rounded.Info, 1)
    )
)

/** [lastBackupAt] is 0 when there never was a backup, and null when nobody knows. */
@Composable
fun MoreScreen(container: AppContainer, onOpen: (String) -> Unit, lastBackupAt: Long? = null) {
    MoreList(rememberMoreLines(container, lastBackupAt), onOpen)
}

@Composable
private fun rememberMoreLines(container: AppContainer, lastBackupAt: Long?): MoreLines {
    val db = container.database
    val today = remember { LocalDate.now() }
    val prefs by container.preferencesStore.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferences())
    val ratings by container.contentRatings.ratings.collectAsStateWithLifecycle()
    val scan by container.contentRatings.scan.collectAsStateWithLifecycle()
    val books by remember { db.novelDao().observeLibrary() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val rules by remember { db.replaceRuleDao().observeAll() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val fixing by LibraryTextFixer.progress.collectAsStateWithLifecycle()
    val sources by container.sourceRegistry.sourcesFlow.collectAsStateWithLifecycle()
    val health by remember { db.sourceHealthDao().observeAll() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val week by remember { db.readingSessionDao().observeDaysSince(today.minusDays(6).toString()) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val ever by remember { db.readingSessionDao().observeTotalSeconds() }.collectAsStateWithLifecycle(initialValue = 0L)

    val homeless by remember { waitingNovels(container) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val update by container.care.appUpdates.state.collectAsStateWithLifecycle()
    val mediaRows by container.media.sources.collectAsStateWithLifecycle()
    val mediaOn = mediaRows.count { it.on }

    val rated = remember(books, ratings) { books.mapNotNull { ratings[it.id]?.effective }.groupingBy { it }.eachCount() }
    return remember(prefs, rated, scan, rules, fixing, sources, health, week, ever, lastBackupAt, update.release, homeless.size, mediaOn) {
        val now = System.currentTimeMillis()
        val unsure = rated[ContentRating.UNSURE] ?: 0
        val nsfw = rated[ContentRating.NSFW] ?: 0
        val byId = health.associateBy { it.sourceId }
        val shut = sources.filter { SourceStatus.of(byId[it.meta.id], true, now).mood == SourceStatus.Mood.WANTS_CHECK }
        val words = if (prefs.autoFixConfig.applyReplaceRules) rules.count { it.enabled } else 0
        MoreLines(
            sorting = MoreLines.sorting(scan, nsfw, unsure, nsfw + unsure + (rated[ContentRating.SAFE] ?: 0)),
            sortingWaits = if (scan.running) 0 else unsure,
            sources = MoreLines.sources(sources.size, shut.map { it.meta.displayName }),
            sourcesWait = shut.size,
            mediaSources = MoreLines.sources(mediaOn, emptyList()),
            checks = MoreLines.checks(prefs.updates.interval),
            backup = MoreLines.backup(lastBackupAt, now),
            reading = MoreLines.reading(prefs),
            textFixes = MoreLines.textFixes(fixing, prefs.autoFixConfig.autoFixEnabled, words),
            stats = MoreLines.stats(week.sumOf { it.seconds }, ever),
            appearance = MoreLines.appearance(prefs),
            newVersion = update.release?.version.orEmpty(),
            withoutSource = homeless.size
        )
    }
}

@Composable
private fun MoreList(lines: MoreLines, onOpen: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxSize()) {
        TabHeader("More")
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = Dimens.Page, end = Dimens.Page, top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            groups(lines).forEach { (name, rows) ->
                item(key = name, contentType = "group") {
                    Column {
                        SectionTitle(name)
                        GroupCard {
                            rows.forEachIndexed { i, row ->
                                if (i > 0) RowDivider()
                                ListRow(
                                    title = row.title,
                                    subtitle = row.line,
                                    icon = row.icon,
                                    onClick = { onOpen(row.route) },
                                    trailing = if (row.waits > 0) ({ Waiting(row.waits) }) else null
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** How many things wait for the reader. The line under the title says what they are. */
@Composable
private fun Waiting(count: Int) {
    Surface(color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary, shape = CircleShape) {
        Box(Modifier.defaultMinSize(28.dp, 28.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            Text("$count", style = MaterialTheme.typography.labelLarge, maxLines = 1, modifier = Modifier.clearAndSetSemantics {})
        }
    }
}
