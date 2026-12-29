package com.deathknell.vellumnovel.ui.screens.more

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.engine.AutoFixEngine
import com.deathknell.vellumnovel.data.engine.LibraryTextFixer
import com.deathknell.vellumnovel.data.engine.TextFixProgress
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.AutoFixConfig
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.ConfirmDialog
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.components.Segments
import com.deathknell.vellumnovel.ui.components.SwitchRow
import com.deathknell.vellumnovel.ui.components.VellumSheet
import kotlinx.coroutines.launch

private const val RULES_AT_FIRST = 6

@Composable
fun TextFixesScreen(container: AppContainer, onBack: () -> Unit, onMessage: (String) -> Unit) {
    val db = container.database
    val prefs by container.preferencesStore.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferences())
    val allRules by remember { db.replaceRuleDao().observeAll() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val rules = remember(allRules) { WordChange.own(allRules) }
    val books by remember { db.novelDao().observeLibrary() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val run by LibraryTextFixer.progress.collectAsStateWithLifecycle()
    val titles = remember(books) { books.associate { it.id to it.title } }
    val config = prefs.autoFixConfig

    var editing by remember { mutableStateOf<WordChange?>(null) }
    var askRestore by remember { mutableStateOf(false) }
    var showAllRules by remember { mutableStateOf(false) }

    fun set(change: (AutoFixConfig) -> AutoFixConfig) {
        container.appScope.launch { container.preferencesStore.updateAutoFixConfig(change) }
    }

    BackPage(title = "Text fixes", onBack = onBack) {
        item(key = "main") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GroupCard {
                    SwitchRow(
                        title = "Fix the text while I read",
                        subtitle = "The original text is always kept. Turn this off to see it",
                        checked = config.autoFixEnabled,
                        onCheckedChange = { on -> set { it.copy(autoFixEnabled = on) } }
                    )
                }
                Example(config)
            }
        }
        if (config.autoFixEnabled) {
            item(key = "kinds") {
                Column(Modifier.padding(top = 8.dp)) {
                    SectionTitle("What gets fixed")
                    FixKinds(config, ::set)
                }
            }
        }
        item(key = "words") {
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("Your word changes")
                if (rules.isEmpty()) {
                    HelpText("For a name that is spelled in different ways, or a word you don't want to see. Works in one book or in all of them.")
                } else {
                    val shown = if (showAllRules || rules.size <= RULES_AT_FIRST + 1) rules else rules.take(RULES_AT_FIRST)
                    GroupCard {
                        shown.forEachIndexed { i, rule ->
                            if (i > 0) RowDivider()
                            RuleRow(
                                rule = rule,
                                line = WordChange.line(rule) { titles[it] },
                                onOpen = { editing = WordChange.of(rule) },
                                onSwitch = { on -> container.appScope.launch { db.replaceRuleDao().update(rule.copy(enabled = on)) } }
                            )
                        }
                    }
                    if (shown.size < rules.size) {
                        TextButton({ showAllRules = true }, Modifier.heightIn(min = Dimens.Touch)) { Text("Show all ${rules.size}") }
                    }
                    if (!config.autoFixEnabled || !config.applyReplaceRules) {
                        Notice(
                            text = "Your word changes are off right now.",
                            actionLabel = "Turn on",
                            onAction = { set { it.copy(autoFixEnabled = true, applyReplaceRules = true) } }
                        )
                    }
                }
                SecondButton("Add a word change", { editing = WordChange() }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Add)
            }
        }
        item(key = "library") {
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionTitle("All your books at once")
                WholeLibrary(
                    run = run,
                    canFix = config.autoFixEnabled && books.any { it.downloadedChapters > 0 },
                    onStart = { LibraryTextFixer.start(db, container.appScope, config) },
                    onStop = { LibraryTextFixer.stop() },
                    onRestore = { askRestore = true }
                )
            }
        }
    }

    editing?.let { change ->
        WordChangeSheet(
            start = change,
            books = books,
            onDismiss = { editing = null },
            onDelete = {
                editing = null
                container.appScope.launch { db.replaceRuleDao().delete(change.toRule()) }
                onMessage("Word change removed")
            },
            onSave = { saved ->
                editing = null
                container.appScope.launch { db.replaceRuleDao().insert(saved.toRule()) }
                if (saved.id == 0L) set { it.copy(autoFixEnabled = true, applyReplaceRules = true) }
                onMessage(if (saved.id == 0L) "Word change added" else "Word change saved")
            }
        )
    }
    if (askRestore) {
        ConfirmDialog(
            title = "Go back to the original text?",
            text = "Every book shows its text the way it came, with broken letters and ads if it had them. Fixing while you read is turned off.\n\nYour word changes, place, bookmarks and notes stay. You can turn the fixes on again at any time.",
            confirmLabel = "Go back",
            onConfirm = {
                askRestore = false
                val off = config.copy(autoFixEnabled = false)
                set { it.copy(autoFixEnabled = false) }
                LibraryTextFixer.start(db, container.appScope, off)
            },
            onDismiss = { askRestore = false }
        )
    }
}

/** Made-up text with one of every flaw, so each switch below can be seen at work. */
@Composable
private fun Example(config: AutoFixConfig) {
    var side by remember { mutableIntStateOf(1) }
    val after = remember(config) {
        AutoFixEngine.cleanChapter(AutoFixEngine.DEMO_BROKEN_SAMPLE, AutoFixEngine.DEMO_BROKEN_TITLE, config).cleanedText
    }
    GroupCard {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Segments(listOf("Before", "After"), side, { side = it })
            Text(
                if (side == 0) AutoFixEngine.DEMO_BROKEN_SAMPLE else after,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}

@Composable
private fun FixKinds(config: AutoFixConfig, set: ((AutoFixConfig) -> AutoFixConfig) -> Unit) {
    GroupCard {
        SwitchRow("Repair broken letters", config.fixMojibake, { on -> set { it.copy(fixMojibake = on) } }, subtitle = "Itâ€™s turns into It’s")
        RowDivider()
        SwitchRow("Leave out website lines", config.stripBoilerplate, { on -> set { it.copy(stripBoilerplate = on) } }, subtitle = "“Next Chapter”, ads and “read it at” lines go")
        RowDivider()
        SwitchRow("Join broken lines", config.unwrapHardLines, { on -> set { it.copy(unwrapHardLines = on) } }, subtitle = "A sentence cut in the middle is one line again")
        RowDivider()
        SwitchRow("Neat quotes and dots", config.polishTypography, { on -> set { it.copy(polishTypography = on) } }, subtitle = "Clara.She turns into Clara. She")
        RowDivider()
        SwitchRow("Hide a repeated chapter title", config.removeDuplicateTitle, { on -> set { it.copy(removeDuplicateTitle = on) } }, subtitle = "The app shows the title itself")
        RowDivider()
        SwitchRow("Use my word changes", config.applyReplaceRules, { on -> set { it.copy(applyReplaceRules = on) } }, subtitle = "The words you set below")
        RowDivider()
        SwitchRow("Find chapters in long files", config.autoSplitFlatBooks, { on -> set { it.copy(autoSplitFlatBooks = on) } }, subtitle = "When you add a text file that is all one piece")
    }
}

@Composable
private fun RuleRow(rule: ReplaceRuleEntity, line: String, onOpen: () -> Unit, onSwitch: (Boolean) -> Unit) {
    val word = WordChange.of(rule).name
    ListRow(
        title = word,
        subtitle = line,
        onClick = onOpen,
        trailing = {
            Switch(checked = rule.enabled, onCheckedChange = onSwitch, modifier = Modifier.semantics { contentDescription = "Change $word" })
        }
    )
}

@Composable
private fun WholeLibrary(run: TextFixProgress, canFix: Boolean, onStart: () -> Unit, onStop: () -> Unit, onRestore: () -> Unit) {
    if (run.running) {
        GroupCard {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (run.restoring) "Putting the original text back" else "Fixing your books", style = MaterialTheme.typography.titleMedium)
                LinearProgressIndicator(
                    progress = { if (run.booksTotal == 0) 0f else run.booksDone.toFloat() / run.booksTotal },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    if (run.booksTotal == 0) "Getting ready" else "Book ${(run.booksDone + 1).coerceAtMost(run.booksTotal)} of ${run.booksTotal}. ${run.currentTitle}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                SecondButton("Stop", onStop, Modifier.fillMaxWidth())
            }
        }
        HelpText("You can leave this page and keep reading. If the app is closed on the way, start it again later and books that are done go by quickly.")
        return
    }
    when (run.end) {
        TextFixProgress.End.DONE -> Notice(
            title = "All done",
            text = when {
                run.restoring -> "Your books show their original text."
                run.chaptersChanged == 0 -> "Every chapter was fine already."
                run.chaptersChanged == 1 -> "1 chapter changed."
                else -> "%,d chapters changed.".format(run.chaptersChanged)
            },
            onDismiss = LibraryTextFixer::forgetEnd
        )
        TextFixProgress.End.STOPPED -> Notice(title = "Stopped", text = "What was done is saved. Start again to go on.", onDismiss = LibraryTextFixer::forgetEnd)
        TextFixProgress.End.FAILED -> Notice(
            title = "It did not finish",
            text = "What was done is saved. See if the phone has free space, then start again.",
            isError = true,
            onDismiss = LibraryTextFixer::forgetEnd
        )
        null -> Unit
    }
    HelpText("Chapters are fixed when you open them, so you don't need this to read. It makes search and the length of each chapter right in books you have not opened.")
    MainButton("Fix all my books", onStart, Modifier.fillMaxWidth(), enabled = canFix)
    SecondButton("Go back to the original text", onRestore, Modifier.fillMaxWidth())
}

@Composable
private fun WordChangeSheet(
    start: WordChange,
    books: List<NovelEntity>,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onSave: (WordChange) -> Unit
) {
    var picking by remember { mutableStateOf(false) }
    var change by remember { mutableStateOf(start) }
    val title = when {
        picking -> "Choose a book"
        start.id == 0L -> "Add a word change"
        else -> "Word change"
    }
    VellumSheet(title, onDismiss) {
        BackHandler(enabled = picking) { picking = false }
        if (picking) {
            BookPicker(books) { change = change.copy(novelId = it); picking = false }
        } else {
            WordChangeForm(change, books.firstOrNull { it.id == change.novelId }?.title, { change = it }, { picking = true }, onDelete, { onSave(change) })
        }
    }
}

@Composable
internal fun WordChangeForm(
    change: WordChange,
    bookTitle: String?,
    onChange: (WordChange) -> Unit,
    onPickBook: () -> Unit,
    onDelete: () -> Unit,
    onSave: () -> Unit
) {
    var askDelete by remember { mutableStateOf(false) }
    val problem = change.problem
    Column(
        Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(start = Dimens.Page, end = Dimens.Page, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        OutlinedTextField(
            value = change.find,
            onValueChange = { onChange(change.copy(find = it)) },
            label = { Text(if (change.isPattern) "Pattern to look for" else "Word in the book") },
            singleLine = true,
            isError = problem != null,
            supportingText = problem?.let { { Text(it) } },
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = change.put,
            onValueChange = { onChange(change.copy(put = it)) },
            label = { Text("Show this instead") },
            supportingText = { Text("Leave it empty to take the word out") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Segments(
            options = listOf("Every book", "One book"),
            selectedIndex = if (change.novelId == null) 0 else 1,
            onSelect = { i -> if (i == 0) onChange(change.copy(novelId = null)) else onPickBook() }
        )
        GroupCard {
            if (change.novelId != null) {
                ListRow(bookTitle ?: "A book you removed", subtitle = "Tap to choose another book", onClick = onPickBook)
                RowDivider()
            }
            SwitchRow(
                "Capitals must match", change.sameCase, { onChange(change.copy(sameCase = it)) },
                subtitle = if (change.sameCase) "Rose stays apart from rose" else "Rose and rose both change"
            )
            if (!change.isPattern) {
                RowDivider()
                SwitchRow(
                    "Also inside longer words", change.insideWords, { onChange(change.copy(insideWords = it)) },
                    subtitle = if (change.insideWords) "Rose also changes in Rosewood" else "Rosewood stays as it is"
                )
            }
            RowDivider()
            SwitchRow(
                "Use a search pattern", change.isPattern, { onChange(change.copy(isPattern = it, insideWords = false)) },
                subtitle = "Only if you know how to write one"
            )
        }
        MainButton("Save", onSave, Modifier.fillMaxWidth(), enabled = change.canSave)
        if (change.id != 0L) SecondButton("Remove this change", { askDelete = true }, Modifier.fillMaxWidth(), danger = true)
    }
    if (askDelete) {
        ConfirmDialog(
            title = "Remove this word change?",
            text = "“${change.name}” shows as it is in the book again. The books themselves stay as they are.",
            confirmLabel = "Remove",
            onConfirm = onDelete,
            onDismiss = { askDelete = false },
            danger = true
        )
    }
}

@Composable
private fun BookPicker(books: List<NovelEntity>, onPick: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    val shown = remember(books, query) {
        books.filter { query.isBlank() || it.title.contains(query.trim(), ignoreCase = true) }.sortedBy { it.title.lowercase() }
    }
    Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = Dimens.Page), horizontalAlignment = Alignment.Start) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Find a book") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )
        if (shown.isEmpty()) {
            HelpText(if (books.isEmpty()) "Your library is empty." else "No book with that name.", Modifier.padding(vertical = 20.dp))
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp).padding(top = 8.dp)) {
            items(shown, key = { it.id }, contentType = { "book" }) { book ->
                ListRow(book.title, onClick = { onPick(book.id) }, trailing = {})
            }
        }
    }
}
