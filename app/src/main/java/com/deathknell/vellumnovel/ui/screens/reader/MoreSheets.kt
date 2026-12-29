package com.deathknell.vellumnovel.ui.screens.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowDown
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.AutoFixConfig
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import com.deathknell.vellumnovel.data.reader.Spot
import com.deathknell.vellumnovel.data.repository.SearchProgress
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.components.SwitchRow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Everything that has no button of its own on the bars. */
@Composable
internal fun MoreBody(state: ReaderState, container: AppContainer) {
    val store = container.preferencesStore
    val prefs = state.prefs
    val close = {
        state.sheet = Sheet.NONE
        state.menus = false
    }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = Dimens.Page, end = Dimens.Page, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        GroupCard {
            ListRow("Find words in this book", icon = Icons.Rounded.Search, onClick = { state.sheet = Sheet.SEARCH })
            RowDivider()
            ListRow("Highlight or write a note", subtitle = "Then tap the paragraph", icon = Icons.Rounded.Edit, onClick = {
                close()
                state.pickMode = true
            })
            if (!state.paged) {
                RowDivider()
                ListRow("Scroll by itself", subtitle = "The page runs up slowly while you read", icon = Icons.Rounded.KeyboardDoubleArrowDown, onClick = {
                    close()
                    state.autoScrolling = true
                })
            }
            RowDivider()
            ListRow("Clean up the text", subtitle = "Fix broken letters, change a name", icon = Icons.Rounded.CleaningServices, onClick = { state.sheet = Sheet.FIX_TEXT })
            if (state.here?.sourceUrl.orEmpty().startsWith("http")) {
                RowDivider()
                ListRow("Open on the website", icon = Icons.Rounded.Language, onClick = {
                    close()
                    state.siteDialog = true
                })
            }
            RowDivider()
            ListRow("How the page works", icon = Icons.Rounded.TouchApp, onClick = {
                close()
                state.showGestures = true
            })
        }
        GroupCard {
            SwitchRow("Hold to scroll", prefs.holdToScroll, { on -> container.appScope.launch { store.updateHoldToScroll(on) } }, subtitle = "Hold a finger on the page and it runs up")
            RowDivider()
            SwitchRow("Volume buttons turn pages", prefs.volumeKeyPaging, { on -> container.appScope.launch { store.updateVolumeKeyPaging(on) } }, subtitle = "They change the volume while you listen")
            RowDivider()
            SwitchRow("Keep the screen on", prefs.keepScreenOn, { on -> container.appScope.launch { store.updateKeepScreenOn(on) } })
        }
    }
}

/** Finds words in every chapter that is on the phone. */
@Composable
internal fun SearchBody(state: ReaderState, container: AppContainer, startWords: String = "") {
    var words by remember { mutableStateOf(startWords) }
    var found by remember { mutableStateOf<SearchProgress?>(null) }
    LaunchedEffect(words) {
        found = null
        if (words.trim().length < 2) return@LaunchedEffect
        delay(350)
        container.readerRepository.searchInBook(state.novelId, words).collect { found = it }
    }
    Column(Modifier.fillMaxWidth().fillMaxHeight(0.86f).imePadding()) {
        SearchField(words, { words = it }, "A name, a word, a sentence", Modifier.padding(horizontal = Dimens.Page))
        Spacer(Modifier.height(10.dp))
        val now = found
        when {
            words.trim().length < 2 -> EmptyWords("Find a spot again", "Type at least two letters. Chapters that are on your phone are searched.")
            now == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = Dimens.Page))
            now.hits.isEmpty() && now.done -> EmptyWords("Nothing found", "Check the spelling, or try one word. Chapters that are not on your phone yet can't be searched.")
            else -> {
                HelpText(
                    when {
                        !now.done -> "Searching. ${now.hits.size} so far"
                        now.cutShort -> "The first ${now.hits.size} places. Type more words to narrow it down."
                        now.hits.size == 1 -> "1 place"
                        else -> "${now.hits.size} places"
                    },
                    Modifier.padding(horizontal = Dimens.Page, vertical = 4.dp)
                )
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    itemsIndexed(now.hits, key = { _, h -> h.chapterIndex * 1_000_000L + h.paragraphIndex }, contentType = { _, _ -> "hit" }) { _, hit ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    state.sheet = Sheet.NONE
                                    state.menus = false
                                    state.jumpTo(Spot(hit.chapterIndex, hit.paragraphIndex), hit.match.ifBlank { null })
                                }
                                .padding(horizontal = Dimens.Page, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(hit.chapterTitle, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val strong = SpanStyle(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            Text(
                                buildAnnotatedString {
                                    append(hit.before)
                                    withStyle(strong) { append(hit.match) }
                                    append(hit.after)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Repairs to the text, and words the reader wants changed in this book. */
@Composable
internal fun FixTextBody(state: ReaderState, container: AppContainer, onMessage: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val config = state.prefs.autoFixConfig
    var rules by remember { mutableStateOf<List<ReplaceRuleEntity>>(emptyList()) }
    var find by remember { mutableStateOf("") }
    var put by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        container.database.replaceRuleDao().observeAll().collect { all -> rules = all.filter { it.novelId == state.novelId } }
    }
    fun set(change: (AutoFixConfig) -> AutoFixConfig) {
        container.appScope.launch { container.preferencesStore.updateAutoFixConfig(change) }
    }
    Column(
        Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(start = Dimens.Page, end = Dimens.Page, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionTitle("Change a word in this book")
        HelpText("For a name that is spelled in different ways, or a word you don't want to see. The book's file stays as it is.")
        OutlinedTextField(find, { find = it }, label = { Text("Word in the book") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(put, { put = it }, label = { Text("Show this instead") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
        MainButton("Change it", {
            val rule = ReplaceRuleEntity(novelId = state.novelId, pattern = find.trim(), replacement = put.trim(), label = find.trim())
            find = ""
            put = ""
            scope.launch {
                container.readerRepository.addRule(rule)
                if (!config.applyReplaceRules || !config.autoFixEnabled) {
                    container.preferencesStore.updateAutoFixConfig { it.copy(autoFixEnabled = true, applyReplaceRules = true) }
                }
                state.reloadText()
                onMessage("“${rule.pattern}” changed in this book")
            }
        }, Modifier.fillMaxWidth(), enabled = find.isNotBlank() && find.trim() != put.trim())
        if (rules.isNotEmpty()) {
            GroupCard {
                rules.forEachIndexed { i, rule ->
                    if (i > 0) RowDivider()
                    ListRow(rule.pattern, subtitle = if (rule.replacement.isBlank()) "Left out" else "Shown as ${rule.replacement}", trailing = {
                        IconButton({
                            scope.launch {
                                container.readerRepository.removeRule(rule)
                                state.reloadText()
                            }
                        }) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "Stop changing ${rule.pattern}") }
                    })
                }
            }
        }
        SectionTitle("Clean up, for all books")
        GroupCard {
            SwitchRow("Clean up the text", config.autoFixEnabled, { on -> set { it.copy(autoFixEnabled = on) } })
            if (config.autoFixEnabled) {
                RowDivider()
                SwitchRow("Repair broken letters", config.fixMojibake, { on -> set { it.copy(fixMojibake = on) } }, subtitle = "Odd signs where a quote or letter should be")
                RowDivider()
                SwitchRow("Leave out website lines", config.stripBoilerplate, { on -> set { it.copy(stripBoilerplate = on) } }, subtitle = "Menus and ads that came along with a chapter")
                RowDivider()
                SwitchRow("Join broken lines", config.unwrapHardLines, { on -> set { it.copy(unwrapHardLines = on) } })
                RowDivider()
                SwitchRow("Neat quotes and dots", config.polishTypography, { on -> set { it.copy(polishTypography = on) } })
                RowDivider()
                SwitchRow("Hide a repeated chapter title", config.removeDuplicateTitle, { on -> set { it.copy(removeDuplicateTitle = on) } })
            }
        }
    }
}

/** What touching the page does. Shown the first time a book is opened, and from the More sheet. */
@Composable
internal fun GesturesCard(state: ReaderState, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(24.dp), modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("How the page works", style = MaterialTheme.typography.headlineSmall)
            val lines = listOfNotNull(
                (if (state.paged) "Tap the middle" else "Tap the page") to "Shows and hides the menu",
                ("Tap the left or right side" to "Turns the page").takeIf { state.paged },
                ("Hold a finger on the page" to "The text runs up until you let go").takeIf { !state.paged && state.prefs.holdToScroll },
                "Double tap a paragraph" to "Highlight it, write a note, look up a word",
                ("Volume buttons" to "One screen on or back").takeIf { state.prefs.volumeKeyPaging }
            )
            lines.forEach { (what, does) ->
                Column {
                    Text(what, style = MaterialTheme.typography.titleMedium)
                    Text(does, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) { MainButton("Got it", onClose, Modifier.fillMaxWidth().heightIn(min = 52.dp)) }
        }
    }
}
