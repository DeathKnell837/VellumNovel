package com.deathknell.vellumnovel.ui.screens.more

import androidx.compose.runtime.Composable
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.HelpText

@Composable
fun BackupScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    onExportBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
    onImportOtherApp: () -> Unit
) {
    BackPage(title = "Backup", onBack = onBack) {
        item { HelpText("Not built yet.") }
    }
}
