package com.deathknell.vellumnovel.ui.screens.more

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.material.icons.rounded.ThumbUpOffAlt
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.components.TabHeader
import com.deathknell.vellumnovel.ui.navigation.Routes

private data class MoreItem(val route: String, val title: String, val subtitle: String, val icon: ImageVector)

const val MORE_IMPORT = "import"

private val groups: List<Pair<String, List<MoreItem>>> = listOf(
    "Your books" to listOf(
        MoreItem(MORE_IMPORT, "Add books", "From this phone or another reader app", Icons.Rounded.FileDownload),
        MoreItem(Routes.CONTENT, "NSFW sorting", "Sort books and choose how covers show", Icons.Rounded.VisibilityOff),
        MoreItem(Routes.CLEANUP, "Clean up", "Find duplicates and files you no longer need", Icons.Rounded.CleaningServices),
        MoreItem(Routes.BACKUP, "Backup", "Save everything to one file, or bring it back", Icons.Rounded.Backup)
    ),
    "Finding novels" to listOf(
        MoreItem(Routes.TASTE, "My taste", "What Discover looks for and leaves out", Icons.Rounded.ThumbUpOffAlt),
        MoreItem(Routes.SOURCES, "Sources", "The sites novels come from", Icons.Rounded.Public),
        MoreItem(Routes.UPDATE_CHECKS, "New chapter checks", "Look for new chapters by itself", Icons.Rounded.NotificationsNone)
    ),
    "Reading" to listOf(
        MoreItem(Routes.READING, "Reading", "Text, scrolling and page turning", Icons.AutoMirrored.Rounded.MenuBook),
        MoreItem(Routes.TEXT_FIXES, "Text fixes", "Repair broken text and swap words", Icons.Rounded.Spellcheck),
        MoreItem(Routes.STATS, "Reading stats", "Time, words and days in a row", Icons.Rounded.BarChart)
    ),
    "App" to listOf(
        MoreItem(Routes.APPEARANCE, "Appearance", "Colors and light or dark", Icons.Rounded.Palette),
        MoreItem(Routes.STORAGE, "Storage", "What takes up space", Icons.Rounded.Storage),
        MoreItem(Routes.HELP, "Help", "Short answers to common questions", Icons.AutoMirrored.Rounded.HelpOutline),
        MoreItem(Routes.ABOUT, "About", "Version and what is new", Icons.Rounded.Info)
    )
)

@Composable
fun MoreScreen(onOpen: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxSize()) {
        TabHeader("More")
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = Dimens.Page, end = Dimens.Page, top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            groups.forEach { (name, rows) ->
                item(key = name) {
                    Column {
                        SectionTitle(name)
                        GroupCard {
                            rows.forEachIndexed { i, row ->
                                if (i > 0) RowDivider()
                                ListRow(title = row.title, subtitle = row.subtitle, icon = row.icon, onClick = { onOpen(row.route) })
                            }
                        }
                    }
                }
            }
        }
    }
}
