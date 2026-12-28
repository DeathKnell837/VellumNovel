package com.deathknell.vellumnovel.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.ui.components.EmptyStatePanel
import com.deathknell.vellumnovel.ui.components.NovelCover
import com.deathknell.vellumnovel.ui.components.SourceBadge
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun UpdatesScreen(
    container: AppContainer,
    onReadChapter: (novelId: String, chapterIndex: Int) -> Unit,
    onOpenNovel: (String) -> Unit,
    onMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val updates by container.database.chapterDao().observeRecentLibraryUpdates(80).collectAsStateWithLifecycle(initialValue = emptyList())
    var checking by remember { mutableStateOf(false) }
    val dateFormat = remember { SimpleDateFormat("MMM d · h:mm a", Locale.getDefault()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Updates", style = MaterialTheme.typography.displaySmall, maxLines = 1)
                Text(
                    "Latest chapters across your library & RSS serials",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (checking) {
                CircularProgressIndicator(modifier = Modifier.padding(10.dp).size(22.dp), strokeWidth = 2.dp)
            } else {
                IconButton(onClick = {
                    scope.launch {
                        checking = true
                        val count = container.libraryRepository.checkAllLibraryUpdates()
                        checking = false
                        onMessage(if (count > 0) "Found $count new chapters!" else "Library is up to date")
                    }
                }) { Icon(Icons.Rounded.Refresh, contentDescription = "Check updates") }
            }
        }

        if (updates.isEmpty()) {
            EmptyStatePanel(
                icon = Icons.Rounded.Update,
                title = "No recent updates yet",
                subtitle = "Follow an RSS web serial or add novels from Discover to track new chapters here.",
                action = {
                    Button(
                        enabled = !checking,
                        onClick = {
                            scope.launch {
                                checking = true
                                val count = container.libraryRepository.checkAllLibraryUpdates()
                                checking = false
                                onMessage("Checked feeds ($count new)")
                            }
                        }
                    ) { Text(if (checking) "Checking…" else "Check Now") }
                },
                modifier = Modifier.navigationBarsPadding().padding(bottom = 84.dp)
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 112.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.navigationBarsPadding()
            ) {
                items(updates, key = { it.chapterId }) { item ->
                    val stub = remember(item.novelId, item.coverUrl, item.novelTitle, item.sourceId) {
                        NovelEntity(
                            id = item.novelId,
                            sourceId = item.sourceId,
                            externalId = item.novelId,
                            title = item.novelTitle,
                            coverUrl = item.coverUrl
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (item.sourceId == "librivox") onOpenNovel(item.novelId)
                                else onReadChapter(item.novelId, item.chapterIndex)
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            NovelCover(
                                novel = stub,
                                modifier = Modifier.width(42.dp).height(60.dp).clickable { onOpenNovel(item.novelId) },
                                cornerRadius = 8.dp,
                                compactThumbnail = true
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        item.novelTitle,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    SourceBadge(item.sourceId)
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    item.chapterTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = if (item.isRead) FontWeight.Normal else FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    dateFormat.format(Date(item.updatedAt)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                            when {
                                item.sourceId == "librivox" -> Icon(Icons.Rounded.Headphones, contentDescription = "Audio", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                item.isRead -> Icon(Icons.Rounded.CheckCircle, contentDescription = "Read", tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                                item.isDownloaded -> Icon(Icons.Rounded.DownloadDone, contentDescription = "Offline", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
