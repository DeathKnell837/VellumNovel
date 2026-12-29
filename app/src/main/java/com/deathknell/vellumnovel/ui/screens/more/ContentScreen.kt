package com.deathknell.vellumnovel.ui.screens.more

import androidx.compose.runtime.Composable
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.HelpText

@Composable
fun ContentScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    onReview: () -> Unit,
    onOpenNovel: (String) -> Unit
) {
    BackPage(title = "NSFW sorting", onBack = onBack) {
        item { HelpText("Not built yet.") }
    }
}
