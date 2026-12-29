package com.deathknell.vellumnovel.ui.screens.more

import androidx.compose.runtime.Composable
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.HelpText

@Composable
fun TasteScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    onOpenAlreadyRead: () -> Unit
) {
    BackPage(title = "My taste", onBack = onBack) {
        item { HelpText("Not built yet.") }
    }
}
