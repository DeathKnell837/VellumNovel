package com.deathknell.vellumnovel.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.migration.MigrationEligibility
import com.deathknell.vellumnovel.data.migration.SourceMigrationCandidate
import com.deathknell.vellumnovel.data.migration.SourceMigrationEngine
import kotlinx.coroutines.launch

/**
 * Smart source migration sheet enforcing the >= chapter-count rule:
 * candidates with fewer chapters are flagged and blocked unless explicitly confirmed.
 */
@Composable
fun MigrateSourceSheet(
    container: AppContainer,
    currentNovel: NovelEntity,
    onMigrated: (NovelEntity) -> Unit,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var searching by remember { mutableStateOf(true) }
    var migratingId by remember { mutableStateOf<String?>(null) }
    var candidates by remember { mutableStateOf<List<SourceMigrationCandidate>>(emptyList()) }
    var confirmLowerCandidate by remember { mutableStateOf<SourceMigrationCandidate?>(null) }

    fun runSearch() {
        searching = true
        scope.launch {
            candidates = SourceMigrationEngine.findCandidates(currentNovel, container.sourceRegistry)
            searching = false
        }
    }

    LaunchedEffect(currentNovel.id) { runSearch() }

    fun executeMigration(candidate: SourceMigrationCandidate, allowLower: Boolean) {
        migratingId = candidate.novel.id
        scope.launch {
            val res = SourceMigrationEngine.migrateNovelSource(
                db = container.database,
                sources = container.sourceRegistry,
                oldNovelId = currentNovel.id,
                candidate = candidate,
                allowLowerChapters = allowLower
            )
            migratingId = null
            res.onSuccess { migrated ->
                onMessage("Migrated to ${candidate.sourceName} (${migrated.totalChapters} ch)")
                onMigrated(migrated)
            }.onFailure { err ->
                onMessage(err.message ?: "Migration failed")
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.SwapHoriz, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Migrate Source", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = currentNovel.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { if (!searching) runSearch() }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Rescan sources")
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close")
                }
            }

            // Rule Pill
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    Text(
                        text = if (currentNovel.totalChapters > 0) {
                            "Strict rule: only sources with ≥ ${currentNovel.totalChapters} chapters are recommended."
                        } else {
                            "Searching all legitimate web-novel sources for the best match."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            when {
                searching -> {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator()
                        Text(
                            "Checking Scribble Hub, Royal Road, WebNovel, Tapas, AO3 & SpaceBattles…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                candidates.isEmpty() -> {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("No matching sources found", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Try linking your local EPUB or pasting a direct URL (Scribble Hub, Royal Road, WebNovel, Tapas, AO3, SpaceBattles, RSS) in Discover.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(candidates, key = { "${it.novel.sourceId}_${it.novel.id}" }) { cand ->
                            val isRecommended = cand.eligibility == MigrationEligibility.RECOMMENDED
                            val deltaLabel = when {
                                cand.currentChapterCount <= 0 -> "${cand.verifiedChapterCount} ch"
                                cand.chapterDelta > 0 -> "+${cand.chapterDelta} ch"
                                cand.chapterDelta == 0 -> "Same ch"
                                else -> "${cand.chapterDelta} ch"
                            }
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(
                                    0.75.dp,
                                    if (isRecommended) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                    else MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        NovelCover(cand.novel, modifier = Modifier.width(46.dp).height(68.dp), cornerRadius = 8.dp, compactThumbnail = true)
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                                SourceBadge(cand.novel.sourceId)
                                                Surface(
                                                    color = if (isRecommended) Color(0xFF1B5E3A).copy(alpha = 0.25f)
                                                    else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                                                    shape = RoundedCornerShape(6.dp)
                                                ) {
                                                    Text(
                                                        deltaLabel,
                                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                        color = if (isRecommended) Color(0xFF68D391) else MaterialTheme.colorScheme.onErrorContainer,
                                                        fontWeight = FontWeight.Bold,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                            Text(cand.novel.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Text("${cand.verifiedChapterCount} chapters", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                if (cand.novel.rating > 0f) {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Icon(Icons.Rounded.Star, contentDescription = null, tint = Color(0xFFFFC107), modifier = Modifier.size(12.dp))
                                                        Text(" ${"%.1f".format(cand.novel.rating)}", style = MaterialTheme.typography.labelSmall)
                                                    }
                                                }
                                                Text("${(cand.titleSimilarity * 100).toInt()}% match", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }

                                    if (!isRecommended) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(14.dp))
                                            Text(
                                                "Fewer chapters than current (${cand.verifiedChapterCount} vs ${cand.currentChapterCount}). Blocked from auto-migration.",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }

                                    val busy = migratingId == cand.novel.id
                                    if (isRecommended) {
                                        Button(
                                            onClick = { executeMigration(cand, allowLower = false) },
                                            enabled = migratingId == null,
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.fillMaxWidth().height(38.dp)
                                        ) {
                                            if (busy) {
                                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                                Spacer(Modifier.width(8.dp))
                                            }
                                            Text(if (busy) "Migrating…" else "Migrate Here (Keep Progress)", maxLines = 1, softWrap = false)
                                        }
                                    } else {
                                        OutlinedButton(
                                            onClick = { confirmLowerCandidate = cand },
                                            enabled = migratingId == null,
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.fillMaxWidth().height(38.dp)
                                        ) {
                                            Text("Fewer Chapters — Override?", maxLines = 1, softWrap = false, color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    confirmLowerCandidate?.let { lower ->
        AlertDialog(
            onDismissRequest = { confirmLowerCandidate = null },
            title = { Text("Lower Chapter Count Warning") },
            text = {
                Text("${lower.sourceName} only has ${lower.verifiedChapterCount} chapters, while your current copy has ${lower.currentChapterCount}. Migrating here may clamp your reading progress. Continue anyway?")
            },
            confirmButton = {
                Button(onClick = {
                    val target = lower
                    confirmLowerCandidate = null
                    executeMigration(target, allowLower = true)
                }) { Text("Migrate Anyway") }
            },
            dismissButton = { TextButton(onClick = { confirmLowerCandidate = null }) { Text("Cancel") } }
        )
    }
}
