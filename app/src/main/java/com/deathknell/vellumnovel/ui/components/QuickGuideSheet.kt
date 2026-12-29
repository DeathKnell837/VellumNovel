package com.deathknell.vellumnovel.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private data class GuideTopic(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val steps: List<String>
)

private val guideTopics = listOf(
    GuideTopic(
        title = "Add Custom Sources (3 Easy Ways)",
        subtitle = "No coding or APK installs required",
        icon = Icons.Rounded.Extension,
        steps = listOf(
            "1. + Custom (Easiest): Open Discover -> Extensions -> + Custom. Paste any web-novel site URL and tap Detect. VellumNovel grabs the site icon, layout, and search bar automatically.",
            "2. Optional Step 2 (For Chapters & Covers): Paste 1 novel page URL from that site and tap Detect Chapters. Then tap Test Live to verify novels, covers, and chapters before tapping Save & Install.",
            "3. + Repo / JSON: Paste a VellumNovel index.json repo URL to install & update sources in 1 tap, or tap JSON on any installed source to copy & share it."
        )
    ),
    GuideTopic(
        title = "Fix '403' or Browser Check Errors",
        subtitle = "Manual verification for Cloudflare-protected sites",
        icon = Icons.Rounded.VerifiedUser,
        steps = listOf(
            "1. Some sites (like Scribble Hub or SpaceBattles) ask for a quick human check before loading.",
            "2. Go to Auto-Fix -> Sources (or tap Verify in Browser when shown) and tap Verify next to the red dot.",
            "3. Wait until the real site finishes loading inside the popup, then tap Done — Retry. VellumNovel reuses that verified cookie session automatically."
        )
    ),
    GuideTopic(
        title = "Migrate 250+ EPUBs & QuickNovel Backups",
        subtitle = "Import everything in one tap",
        icon = Icons.Rounded.FileUpload,
        steps = listOf(
            "1. Open Settings -> Auto-Scan Phone & Import All (or tap the upload icon on Discover/Library).",
            "2. Allow All Files Access once so VellumNovel finds Download/Epub/ and QN_Backup / neoQN_Backup files automatically.",
            "3. To replace tracked placeholders with live sources (never fewer chapters!), open Auto-Fix -> Cleanup -> Auto-Migrate Sources, or tap Migrate on any novel detail page."
        )
    ),
    GuideTopic(
        title = "Reader Controls & Live Preview",
        subtitle = "QuickNovel-matched defaults + smooth scrolling",
        icon = Icons.Rounded.AutoStories,
        steps = listOf(
            "1. Single tap anywhere on the page to show or hide the top & bottom menus.",
            "2. Press & hold on text in Scroll Mode to smoothly auto-scroll; lift your finger to stop instantly.",
            "3. Tap Aa to drag font size, spacing, margins, and scroll speed while watching the real chapter text behind it update live."
        )
    ),
    GuideTopic(
        title = "Auto-Fix & Storage Cleanup",
        subtitle = "Duplicates, read downloads & messy text",
        icon = Icons.Rounded.AutoFixHigh,
        steps = listOf(
            "1. Open Auto-Fix -> Cleanup and tap Scan Library & Download Folder to merge duplicate novels and delete duplicate or already-read EPUB files.",
            "2. Open Auto-Fix -> Text Fix to toggle LitRPG-safe mojibake/line-wrap repair and add custom Replace & Alias rules."
        )
    )
)

@Composable
fun QuickGuideSheet(
    onDismiss: () -> Unit
) {
    var expandedIndex by remember { mutableIntStateOf(0) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("VellumNovel Quick Guide", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Simple tips for adding sources, fixing 403 checks, migrating books, and reading comfortably.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            guideTopics.forEachIndexed { idx, topic ->
                val expanded = expandedIndex == idx
                Surface(
                    color = if (expanded) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.42f)
                    else MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { expandedIndex = if (expanded) -1 else idx }
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(topic.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(topic.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(topic.subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(
                                if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        AnimatedVisibility(visible = expanded) {
                            Column(
                                modifier = Modifier.padding(top = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                topic.steps.forEach { step ->
                                    Text(
                                        text = step,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Got It", maxLines = 1, softWrap = false)
            }
        }
    }
}
