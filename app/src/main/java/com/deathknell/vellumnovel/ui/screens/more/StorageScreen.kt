package com.deathknell.vellumnovel.ui.screens.more

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.work.StorageJob
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.ConfirmDialog
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SectionTitle

private enum class Ask { ONLINE, LEFTOVER, SITES, SHRINK }

@Composable
fun StorageScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    onOpenCleanup: () -> Unit,
    onOpenDownloads: () -> Unit = {}
) {
    val storage = container.care.storage
    val report by storage.report.collectAsStateWithLifecycle()
    val job by storage.job.collectAsStateWithLifecycle()
    var ask by rememberSaveable { mutableStateOf<Ask?>(null) }
    LaunchedEffect(Unit) { storage.refresh() }
    val freed: (Long) -> Unit = { onMessage(if (it > 0L) "Freed ${sizeText(it)}." else "There was nothing left to free.") }

    BackPage(title = "Storage", onBack = onBack) {
        val r = report
        if (r == null) {
            item(key = "measuring") { ProgressCard("Measuring", "", null) }
            return@BackPage
        }
        item(key = "total") {
            Column(Modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(sizeText(r.total), style = MaterialTheme.typography.displaySmall)
                HelpText("used by VellumNovel. The phone has ${sizeText(r.freeOnPhone)} free.")
            }
        }
        item(key = "parts") {
            GroupCard {
                SizeRow("Book text and your reading", "The text of your books, with places, bookmarks and notes.", r.library)
                RowDivider()
                SizeRow("Covers", "Covers that came with your books.", r.covers)
                if (r.media > 0L) {
                    RowDivider()
                    ListRow(
                        title = "Comics, shows and films", subtitle = "What you downloaded. Tap to see or delete it.", onClick = onOpenDownloads,
                        trailing = { Text(sizeText(r.media), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    )
                }
                RowDivider()
                SizeRow("Picture copies", "Covers from sites, kept so they show quickly.", r.pictureCopies)
                RowDivider()
                SizeRow("Temporary files", "Left over from sharing and adding books.", r.temporary)
            }
        }
        if (job == StorageJob.CLEARING || job == StorageJob.SHRINKING) {
            item(key = "job") {
                ProgressCard(if (job == StorageJob.SHRINKING) "Shrinking the library file" else "Freeing up space", "This can take a minute. Keep the app open.", null)
            }
        } else {
            val quick = r.pictureCopies + r.temporary
            item(key = "free") {
                MainButton(
                    if (quick >= 1_000_000L) "Free up ${sizeText(quick)}" else "Nothing to free up",
                    onClick = { storage.clearPicturesAndTemporary(freed) },
                    enabled = quick >= 1_000_000L && job == null,
                    icon = Icons.Rounded.DeleteOutline,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item(key = "free help") {
                HelpText("Removes picture copies and temporary files. Your books and covers stay, and pictures from sites load again when you see them.")
            }
        }

        item(key = "more title") { SectionTitle("More ways to free space") }
        item(key = "more") {
            GroupCard {
                ListRow(
                    title = "Clean up",
                    subtitle = "Books you have twice, broken books, and files you no longer need.",
                    icon = Icons.Rounded.CleaningServices,
                    onClick = onOpenCleanup
                )
                if (r.onlineText >= 1_000_000L) {
                    RowDivider()
                    ListRow(
                        title = "Saved chapters of online novels",
                        subtitle = "${countText(r.onlineNovels, "novel", "novels")}, ${sizeText(r.onlineText)}. They can load again.",
                        icon = Icons.Rounded.CloudDownload,
                        onClick = { ask = Ask.ONLINE }
                    )
                }
                if (r.leftoverText >= 1_000_000L) {
                    RowDivider()
                    ListRow(
                        title = "Text of removed novels",
                        subtitle = "${countText(r.leftoverNovels, "novel", "novels")} no longer in your library, ${sizeText(r.leftoverText)}.",
                        icon = Icons.Rounded.Notes,
                        onClick = { ask = Ask.LEFTOVER }
                    )
                }
                if (r.shrinkable > 0L) {
                    RowDivider()
                    ListRow(
                        title = "Shrink the library file",
                        subtitle = "Gives back ${sizeText(r.shrinkable)} of empty room inside it.",
                        icon = Icons.Rounded.Compress,
                        onClick = { ask = Ask.SHRINK }
                    )
                }
            }
        }
        item(key = "why") {
            HelpText("The app also keeps the untouched text of each chapter. That is what lets you switch text fixes on and off, so it is not offered here.")
        }

        item(key = "sites title") { SectionTitle("Sites") }
        item(key = "sites") {
            GroupCard {
                ListRow(
                    title = "Reset site checks",
                    subtitle = "For when a site keeps asking for a check you already passed.",
                    icon = Icons.Rounded.Cookie,
                    onClick = { ask = Ask.SITES }
                )
            }
        }
    }

    when (ask) {
        Ask.ONLINE -> ConfirmDialog(
            title = "Remove saved chapters?",
            text = "Goes: the saved text of ${countText(report?.onlineNovels ?: 0, "online novel", "online novels")}. You need the internet to read them until you save them again.\n\n" +
                "Stays: the novels, your place, bookmarks and notes, and every book you added from a file.",
            confirmLabel = "Remove",
            danger = true,
            onConfirm = {
                ask = null
                storage.clearOnlineText(freed)
            },
            onDismiss = { ask = null }
        )
        Ask.LEFTOVER -> ConfirmDialog(
            title = "Remove this text?",
            text = "Goes: the text of ${countText(report?.leftoverNovels ?: 0, "novel", "novels")} you took out of your library.\n\n" +
                "Stays: every book in your library. Online novels can load again. A book from a file has to be added again, and starts from the first chapter.",
            confirmLabel = "Remove",
            danger = true,
            onConfirm = {
                ask = null
                storage.clearLeftoverText(freed)
            },
            onDismiss = { ask = null }
        )
        Ask.SITES -> ConfirmDialog(
            title = "Reset site checks?",
            text = "Sites will treat the app like a new visitor. You may have to pass their check again, and you are signed out of sites you signed in to inside the app.",
            confirmLabel = "Reset",
            onConfirm = {
                ask = null
                storage.resetSiteChecks { onMessage("Done. Sites start fresh now.") }
            },
            onDismiss = { ask = null }
        )
        Ask.SHRINK -> ConfirmDialog(
            title = "Shrink the library file?",
            text = "Nothing is removed. It takes a minute or two and can't be stopped half way, so keep the app open.",
            confirmLabel = "Shrink",
            onConfirm = {
                ask = null
                storage.shrink(freed)
            },
            onDismiss = { ask = null }
        )
        null -> Unit
    }
}

@Composable
private fun SizeRow(title: String, subtitle: String, bytes: Long) {
    ListRow(
        title = title,
        subtitle = subtitle,
        trailing = { Text(sizeText(bytes), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    )
}
