package com.deathknell.vellumnovel.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.NsfwKindEntity
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.VellumSheet
import androidx.compose.foundation.text.KeyboardOptions
import kotlinx.coroutines.launch

/** The names of a book's categories in the reader's order, for one quiet line. */
internal fun kindNames(kinds: List<NsfwKindEntity>, mine: Set<Long>): String = kinds.filter { it.id in mine }.joinToString(", ") { it.name }

/** Puts one or many books into NSFW categories. Every tick is saved at once. */
@Composable
internal fun KindPickerSheet(container: AppContainer, novelIds: List<String>, onDismiss: () -> Unit) {
    val repo = container.nsfwKinds
    val kinds by repo.kinds.collectAsStateWithLifecycle()
    val inside by repo.inside.collectAsStateWithLifecycle()
    var naming by remember { mutableStateOf(false) }
    // Not the scope of the sheet: a tick made just before it closes must still be saved.
    fun put(ids: List<String>, kindId: Long, isIn: Boolean) = container.appScope.launch { repo.put(ids, kindId, isIn) }

    VellumSheet(if (novelIds.size == 1) "NSFW categories" else "Categories for ${booksText(novelIds.size)}", onDismiss) {
        KindPickerBody(
            kinds = kinds,
            stateOf = { kind ->
                val n = novelIds.count { kind.id in inside[it].orEmpty() }
                if (n == 0) ToggleableState.Off else if (n == novelIds.size) ToggleableState.On else ToggleableState.Indeterminate
            },
            onPut = { kind, isIn -> put(novelIds, kind.id, isIn) },
            onNew = { naming = true },
            onDone = onDismiss
        )
    }
    if (naming) {
        KindDialog(null, kinds, onDismiss = { naming = false }) { name, words ->
            naming = false
            container.appScope.launch { repo.put(novelIds, repo.add(name, words), true) }
        }
    }
}

@Composable
internal fun ColumnScope.KindPickerBody(
    kinds: List<NsfwKindEntity>,
    stateOf: (NsfwKindEntity) -> ToggleableState,
    onPut: (NsfwKindEntity, Boolean) -> Unit,
    onNew: () -> Unit,
    onDone: () -> Unit
) {
    Column(modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
        HelpText("A book can be in several. What you tick or untick here stays that way.", Modifier.padding(horizontal = Dimens.Page).padding(bottom = 6.dp))
        kinds.forEach { kind ->
            val state = stateOf(kind)
            ListRow(
                title = kind.name,
                modifier = Modifier.triStateToggleable(state, role = Role.Checkbox) { onPut(kind, state != ToggleableState.On) },
                trailing = { TriStateCheckbox(state, onClick = null) }
            )
        }
        ListRow("New category", icon = Icons.Rounded.Add, onClick = onNew, trailing = {})
    }
    MainButton("Done", onDone, Modifier.fillMaxWidth().padding(horizontal = Dimens.Page).padding(top = 10.dp))
}

/** Makes a category, or changes [kind]. */
@Composable
internal fun KindDialog(kind: NsfwKindEntity?, all: List<NsfwKindEntity>, onDismiss: () -> Unit, onSave: (name: String, words: String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(kind?.name.orEmpty()) }
    var words by rememberSaveable { mutableStateOf(kind?.words.orEmpty()) }
    // A new category looks for its own name until the reader says otherwise.
    var ownWords by rememberSaveable { mutableStateOf(kind != null) }
    val clean = name.trim()
    val taken = all.any { it.id != kind?.id && it.name.equals(clean, ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (kind == null) "New category" else "Change category", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it.take(30)
                        if (!ownWords) words = name.trim().lowercase()
                    },
                    label = { Text("Name") },
                    singleLine = true,
                    isError = taken,
                    supportingText = if (taken) ({ Text("You already have a category with that name") }) else null,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = words,
                    onValueChange = { words = it.take(400); ownWords = true },
                    label = { Text("Words to look for") },
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                HelpText(
                    when (kind?.rule) {
                        NsfwKindEntity.FEW -> "Books with only a few explicit chapters go in here by themselves. Words are extra."
                        NsfwKindEntity.MANY -> "Books that are explicit in half of their chapters or more go in here by themselves. Words are extra."
                        else -> "Books that use these words go in here by themselves. Put commas between them, or leave it empty to pick the books yourself."
                    }
                )
            }
        },
        confirmButton = { TextButton(enabled = clean.isNotEmpty() && !taken, onClick = { onSave(clean, words) }) { Text(if (kind == null) "Make it" else "Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
