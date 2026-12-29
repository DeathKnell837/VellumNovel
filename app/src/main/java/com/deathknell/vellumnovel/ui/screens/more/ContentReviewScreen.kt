package com.deathknell.vellumnovel.ui.screens.more

import androidx.compose.runtime.Composable
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.HelpText

@Composable
fun ContentReviewScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    onOpenNovel: (String) -> Unit
) {
    BackPage(title = "Check these books", onBack = onBack) {
        item { HelpText("Not built yet.") }
    }
}
