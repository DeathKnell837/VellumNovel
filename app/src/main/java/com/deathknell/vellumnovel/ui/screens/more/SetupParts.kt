package com.deathknell.vellumnovel.ui.screens.more

import android.os.Build
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.deathknell.vellumnovel.data.plugins.PluginManager
import com.deathknell.vellumnovel.data.work.SetupKeeper
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SwitchRow

/** "132 sources and 2 repos" */
internal fun foundText(found: SetupKeeper.Found): String = listOfNotNull(
    countOf(found.sources, "source").takeIf { found.sources > 0 },
    countOf(found.repos, "repo").takeIf { found.repos > 0 }
).joinToString(" and ")

/** Shown once after the app was put back: what was here before, and one button to get it again. */
@Composable
internal fun SetupOffer(found: SetupKeeper.Found, onBringBack: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) = Notice(
    title = "Your sources from before",
    text = "${foundText(found)}, with your pins and settings, are still on this phone. Put them back?",
    icon = Icons.Rounded.Restore,
    actionLabel = "Bring them back",
    onAction = onBringBack,
    onDismiss = onDismiss,
    modifier = modifier
)

/** Plugins of a backup that are on their way. */
@Composable
internal fun SourcesComingBack(waiting: Int, adding: PluginManager.Adding?, onTryAgain: () -> Unit, modifier: Modifier = Modifier) {
    if (adding != null) Notice(text = "Getting your sources back, ${adding.done} of ${adding.total}.", icon = Icons.Rounded.Restore, modifier = modifier)
    else Notice(
        text = if (waiting == 1) "1 source from before could not be fetched yet." else "$waiting sources from before could not be fetched yet.",
        icon = Icons.Rounded.Restore, actionLabel = "Try again", onAction = onTryAgain, modifier = modifier
    )
}

/** On the Backup page: the small copy that outlives the app. */
@Composable
internal fun SetupCopyCard(state: SetupKeeper.State, onSwitch: (Boolean) -> Unit, onAllowFiles: () -> Unit) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    GroupCard {
        SwitchRow(
            title = "Keep my sources and settings",
            subtitle = "A small copy in Documents, VellumNovel. If you remove the app and put it back, it finds your repos, sources and pins there. Your books are not in it.",
            checked = state.on,
            onCheckedChange = onSwitch
        )
        if (state.on) {
            RowDivider()
            if (state.canUseFiles) ListRow(
                title = "Last copy",
                subtitle = if (state.keptAt > 0L) whenText(state.keptAt) else "Made as soon as you add a source",
                icon = Icons.Rounded.Folder
            ) else ListRow(
                title = "Allow file access",
                subtitle = "Without it the app can't write the copy, or find it again later.",
                icon = Icons.Rounded.Folder,
                onClick = onAllowFiles
            )
        }
    }
}
