package com.deathknell.vellumnovel.ui.screens.more

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.NsfwKindEntity
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.ConfirmDialog
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.screens.KindDialog
import com.deathknell.vellumnovel.ui.screens.booksText
import kotlinx.coroutines.launch

/** The reader's own NSFW categories: make, rename, reorder and delete them, and say what goes in. */
@Composable
fun NsfwKindsScreen(container: AppContainer, onBack: () -> Unit, onMessage: (String) -> Unit) {
    val repo = container.nsfwKinds
    val kinds by repo.kinds.collectAsStateWithLifecycle()
    val inside by repo.inside.collectAsStateWithLifecycle()
    val ratings by container.contentRatings.ratings.collectAsStateWithLifecycle()
    val library by remember { container.database.novelDao().observeLibrary() }.collectAsStateWithLifecycle(emptyList())
    val prefs by container.preferencesStore.preferencesFlow.collectAsStateWithLifecycle(AppPreferences())
    val scope = rememberCoroutineScope()
    var making by remember { mutableStateOf(false) }
    var changing by remember { mutableStateOf<NsfwKindEntity?>(null) }
    var deleting by remember { mutableStateOf<NsfwKindEntity?>(null) }
    val counts = remember(library, ratings, inside) {
        library.filter { ratings[it.id]?.effective == ContentRating.NSFW }.flatMap { inside[it.id].orEmpty() }.groupingBy { it }.eachCount()
    }

    BackPage(title = "NSFW categories", onBack = onBack) {
        item(key = "about") {
            HelpText("They split up your NSFW books in Library. Tap one to change its name or what goes in. The arrow moves it up.")
        }
        item(key = "new") { MainButton("New category", { making = true }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Add) }
        if (kinds.isNotEmpty()) item(key = "kinds") {
            GroupCard {
                kinds.forEachIndexed { i, kind ->
                    if (i > 0) RowDivider()
                    ListRow(
                        title = kind.name,
                        subtitle = "${booksText(counts[kind.id] ?: 0)} · ${whatGoesIn(kind)}",
                        onClick = { changing = kind },
                        trailing = {
                            Row {
                                if (i > 0) IconButton(onClick = { scope.launch { repo.move(kind.id, -1) } }) {
                                    Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Move ${kind.name} up")
                                }
                                IconButton(onClick = { deleting = kind }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete ${kind.name}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    )
                }
            }
        }
        if (kinds.any { it.fillsItself }) item(key = "again") {
            GroupCard {
                ListRow(
                    title = "Look for books again",
                    subtitle = "Books you put in or took out yourself stay as they are.",
                    onClick = {
                        scope.launch { repo.findAgain() }
                        onMessage(if (prefs.content.sortAfterImport) "Looking through your NSFW books" else "Turn on \"Sort new books by itself\" first")
                    }
                )
            }
        }
        item(key = "how") {
            HelpText("The app looks at the tags, name, description and parts of the text, on your phone only. To put books in yourself, select them in Library and tap Category.")
        }
    }

    if (making) KindDialog(null, kinds, onDismiss = { making = false }) { name, words ->
        making = false
        scope.launch { repo.add(name, words) }
        onMessage("$name is made")
    }
    changing?.let { kind ->
        KindDialog(kind, kinds, onDismiss = { changing = null }) { name, words ->
            changing = null
            scope.launch { repo.change(kind, name, words) }
        }
    }
    deleting?.let { kind ->
        val count = counts[kind.id] ?: 0
        ConfirmDialog(
            title = "Delete \"${kind.name}\"?",
            text = if (count == 0) "The category is empty." else
                "Only the category goes. ${if (count == 1) "Its book stays" else "Its $count books stay"} in your library.",
            confirmLabel = "Delete category",
            onConfirm = {
                deleting = null
                scope.launch { repo.delete(kind.id) }
            },
            onDismiss = { deleting = null },
            danger = true
        )
    }
}

private fun whatGoesIn(kind: NsfwKindEntity): String = when {
    kind.rule == NsfwKindEntity.FEW -> "a few explicit chapters"
    kind.rule == NsfwKindEntity.MANY -> "explicit in half or more"
    kind.words.isBlank() -> "filled by you"
    else -> kind.words.split(", ").let { all -> all.take(2).joinToString(", ") + if (all.size > 2) " and ${all.size - 2} more" else "" }
}
