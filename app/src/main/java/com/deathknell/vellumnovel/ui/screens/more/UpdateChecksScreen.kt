package com.deathknell.vellumnovel.ui.screens.more

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.UpdateCheckInterval
import com.deathknell.vellumnovel.data.work.CareNotes
import com.deathknell.vellumnovel.data.work.ChapterChecks
import com.deathknell.vellumnovel.data.work.CheckEnd
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.ChoiceRow
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.components.SwitchRow
import kotlinx.coroutines.launch

@Composable
fun UpdateChecksScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs by container.preferencesStore.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferences())
    val notes by container.care.state.notes.collectAsStateWithLifecycle()
    val running by container.libraryRepository.updateCheckRunning.collectAsStateWithLifecycle()
    val updates = prefs.updates
    val on = updates.interval != UpdateCheckInterval.OFF

    // Read again on every return, because the reader may come back from the phone's settings.
    var allowed by remember { mutableStateOf(ChapterChecks.mayNotify(context)) }
    LifecycleResumeEffect(Unit) {
        allowed = ChapterChecks.mayNotify(context)
        onPauseOrDispose { }
    }
    val progress by container.libraryRepository.updateCheck.collectAsStateWithLifecycle()
    var refused by rememberSaveable { mutableStateOf(false) }

    val askToNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = ChapterChecks.mayNotify(context)
        refused = !allowed
        if (granted) scope.launch { container.preferencesStore.updateUpdates { it.copy(notify = true) } }
    }

    BackPage(title = "New chapter checks", onBack = onBack) {
        item(key = "help") {
            HelpText("The app can look by itself for new chapters of your online novels, and of what you saved in Comics and Watch. Books you added from files are not checked.")
        }
        item(key = "often title") { SectionTitle("How often") }
        item(key = "often") {
            GroupCard {
                UpdateCheckInterval.entries.forEachIndexed { i, interval ->
                    if (i > 0) RowDivider()
                    ChoiceRow(
                        title = interval.displayName,
                        selected = updates.interval == interval,
                        onClick = {
                            // The one moment to ask: the reader has just asked for something that can tell them things.
                            if (!on && interval != UpdateCheckInterval.OFF && updates.notify && !allowed && Build.VERSION.SDK_INT >= 33) {
                                askToNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            scope.launch { container.preferencesStore.updateUpdates { it.copy(interval = interval) } }
                        }
                    )
                }
            }
        }
        if (on) {
            item(key = "options") {
                GroupCard {
                    SwitchRow(
                        title = "Only on Wi-Fi",
                        subtitle = "Saves your mobile data.",
                        checked = updates.wifiOnly,
                        onCheckedChange = { v -> scope.launch { container.preferencesStore.updateUpdates { it.copy(wifiOnly = v) } } }
                    )
                    RowDivider()
                    SwitchRow(
                        title = "Only while charging",
                        subtitle = "Saves your battery.",
                        checked = updates.chargingOnly,
                        onCheckedChange = { v -> scope.launch { container.preferencesStore.updateUpdates { it.copy(chargingOnly = v) } } }
                    )
                    RowDivider()
                    SwitchRow(
                        title = "Tell me",
                        subtitle = "One quiet notification when there are new chapters or episodes.",
                        checked = updates.notify && allowed,
                        onCheckedChange = { v ->
                            refused = false
                            when {
                                !v -> scope.launch { container.preferencesStore.updateUpdates { it.copy(notify = false) } }
                                allowed -> scope.launch { container.preferencesStore.updateUpdates { it.copy(notify = true) } }
                                Build.VERSION.SDK_INT >= 33 -> askToNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
                                else -> refused = true
                            }
                        }
                    )
                }
            }
            if (refused) item(key = "refused") {
                Notice(
                    title = "Notifications are off for this app",
                    text = "Checks still run, and new chapters show up under Recent. To be told about them, allow notifications in the phone's settings.",
                    icon = Icons.Rounded.NotificationsOff,
                    actionLabel = "Open settings",
                    onAction = { if (!openNotificationSettings(context)) onMessage("Open the phone's settings and look for VellumNovel.") },
                    onDismiss = { refused = false }
                )
            }
        }

        item(key = "last title") { SectionTitle("Last check") }
        item(key = "last") {
            if (running) ProgressCard(
                "Checking now",
                (if (progress.total > 0) "${progress.done} of ${countText(progress.total, "novel", "novels")}. " else "") + "You can leave this page.",
                if (progress.total > 0) progress.done.toFloat() / progress.total else null
            )
            else GroupCard {
                ListRow(
                    title = if (notes.lastCheckAt > 0L) whenText(notes.lastCheckAt) else "Not checked yet",
                    subtitle = checkText(notes),
                    icon = Icons.Rounded.History
                )
            }
        }
        item(key = "now") {
            MainButton(
                "Check now",
                onClick = { container.care.checks.checkNow() },
                enabled = !running,
                icon = Icons.Rounded.Refresh,
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (on) {
            item(key = "battery title") { SectionTitle("If checks don't happen") }
            item(key = "battery") {
                GroupCard {
                    ListRow(
                        title = "Battery settings",
                        subtitle = "Some phones stop apps that work in the background. Allow it for VellumNovel here.",
                        icon = Icons.Rounded.BatteryStd,
                        onClick = { if (!openBatterySettings(context)) onMessage("Open the phone's settings and look for VellumNovel under Battery.") }
                    )
                }
            }
        }
    }
}

private fun checkText(n: CareNotes): String {
    val found = if (n.lastCheckChapters == 0) "No new chapters." else
        "${countText(n.lastCheckChapters, "new chapter", "new chapters")} in ${countText(n.lastCheckNovels, "title", "titles")}. New ones of novels are under Recent, the others in Comics and Watch."
    return when (n.lastCheckEnd) {
        CheckEnd.DONE.name -> found
        CheckEnd.NOTHING_TO_CHECK.name -> "There are no online novels in your library, so there was nothing to check."
        CheckEnd.STOPPED_EARLY.name -> "$found The phone gave it too little time to look at every novel."
        CheckEnd.SITE_CHECK.name -> "$found ${n.lastCheckSite.ifBlank { "A site" }} wants to check you are human first. Open one of its novels, pass the check, then check again."
        CheckEnd.SOME_LEFT.name -> {
            val left = if (n.lastCheckLeft > 0) "${countText(n.lastCheckLeft, "novel", "novels")} could not be checked. " else ""
            (if (n.lastCheckChapters > 0) "$found " else "") + left + n.lastCheckProblem
        }
        else -> "Press Check now to look for new chapters."
    }
}

private fun openNotificationSettings(context: Context): Boolean =
    context.open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) || context.openAppPage()

/** The app's own battery page where the phone has one, or the app's page, which has a Battery row. */
private fun openBatterySettings(context: Context): Boolean =
    context.open(Intent("android.settings.VIEW_ADVANCED_POWER_USAGE_DETAIL", Uri.fromParts("package", context.packageName, null))) || context.openAppPage()

private fun Context.openAppPage(): Boolean =
    open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

private fun Context.open(intent: Intent): Boolean =
    runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
