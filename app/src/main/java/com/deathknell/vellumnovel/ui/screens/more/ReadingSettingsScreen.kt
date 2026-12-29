package com.deathknell.vellumnovel.ui.screens.more

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.AppThemeMode
import com.deathknell.vellumnovel.data.local.PreferencesStore
import com.deathknell.vellumnovel.data.local.ReaderFontOption
import com.deathknell.vellumnovel.data.local.ReaderTextAlign
import com.deathknell.vellumnovel.data.reader.ReaderMemory
import com.deathknell.vellumnovel.ui.components.BackHeader
import com.deathknell.vellumnovel.ui.components.ConfirmDialog
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.Pill
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.components.Segments
import com.deathknell.vellumnovel.ui.components.SwitchRow
import com.deathknell.vellumnovel.ui.screens.reader.TextLook
import com.deathknell.vellumnovel.ui.theme.colorSchemeFor
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private const val SAME_AS_APP = "FOLLOW_APP"

private val SAMPLE = listOf(
    "The lift stopped between two floors, and the doors opened anyway.",
    "“That is not on the plan,” said the clerk. He held up his lamp. Behind the doors, a street ran on into the dark, wet with rain.",
    "Somebody had left the kettle on."
)

private fun ReaderFontOption.plainName(): String = when (this) {
    ReaderFontOption.SANS -> "Clean"
    ReaderFontOption.SERIF -> "Book"
    ReaderFontOption.CURSIVE -> "Slanted"
    ReaderFontOption.MONO -> "Typewriter"
    ReaderFontOption.OPEN_SPACED -> "Wide"
}

@Composable
fun ReadingSettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val store = container.preferencesStore
    val prefs by store.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferences())
    var askReset by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        BackHeader("Reading settings", onBack)
        SampleText(prefs, Modifier.padding(start = Dimens.Page, end = Dimens.Page, top = 4.dp, bottom = 8.dp))
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = Dimens.Page, end = Dimens.Page, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item(key = "text") { TextGroup(prefs, store) }
            item(key = "colors") { PageColors(prefs) { scope.launch { store.updateReaderThemeOverride(it) } } }
            item(key = "moving") { MovingGroup(prefs, store) }
            item(key = "taps") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle("Where to tap")
                    TapMap(prefs.pagedMode)
                }
            }
            item(key = "help") { ComfortGroup(prefs, store) }
            item(key = "reset") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondButton("Go back to the first settings", { askReset = true }, Modifier.fillMaxWidth())
                    HelpText("You can change all of this inside a book too.")
                }
            }
        }
        Spacer(Modifier.navigationBarsPadding())
    }

    if (askReset) {
        ConfirmDialog(
            title = "Reset reading settings?",
            text = "Text, page color, scrolling and the switches on this page go back to how they were at first. Your books and your place in them stay.",
            confirmLabel = "Reset",
            onConfirm = {
                askReset = false
                scope.launch {
                    resetReading(store)
                    onMessage("Reading settings are back to the start")
                }
            },
            onDismiss = { askReset = false }
        )
    }
}

private suspend fun resetReading(store: PreferencesStore) {
    val first = AppPreferences()
    store.updateReaderFont(first.readerFont)
    store.updateFontSize(first.fontSizeSp)
    store.updateLineHeight(first.lineHeightMultiplier)
    store.updateParagraphSpacing(first.paragraphSpacingDp)
    store.updateHorizontalMargin(first.horizontalMarginDp)
    store.updateTextAlign(first.textAlign)
    store.updateReaderThemeOverride(first.readerThemeOverride)
    store.updatePagedMode(first.pagedMode)
    store.updateHoldToScroll(first.holdToScroll)
    store.updateAutoScrollSpeed(first.autoScrollSpeed)
    store.updateVolumeKeyPaging(first.volumeKeyPaging)
    store.updateKeepScreenOn(first.keepScreenOn)
    store.updateBionicReading(first.bionicReading)
    store.updateAutoShelves(first.autoShelves)
}

/** A few made-up lines drawn the way the reader draws a chapter. Stays in view while you change things. */
@Composable
private fun SampleText(prefs: AppPreferences, modifier: Modifier = Modifier) {
    val colors = AppThemeMode.entries.firstOrNull { it.name == prefs.readerThemeOverride }?.let(::colorSchemeFor)
    val ink = colors?.onBackground ?: MaterialTheme.colorScheme.onBackground
    val justify = prefs.textAlign == ReaderTextAlign.JUSTIFY
    val style = TextStyle(
        fontFamily = when (prefs.readerFont) {
            ReaderFontOption.SERIF, ReaderFontOption.CURSIVE -> FontFamily.Serif
            ReaderFontOption.MONO -> FontFamily.Monospace
            else -> FontFamily.SansSerif
        },
        fontStyle = if (prefs.readerFont == ReaderFontOption.CURSIVE) FontStyle.Italic else FontStyle.Normal,
        fontSize = prefs.fontSizeSp.sp,
        lineHeight = (prefs.fontSizeSp * prefs.lineHeightMultiplier).sp,
        letterSpacing = if (prefs.readerFont == ReaderFontOption.OPEN_SPACED) 0.55.sp else 0.08.sp,
        color = ink,
        textAlign = if (justify) TextAlign.Justify else TextAlign.Start,
        hyphens = if (justify) Hyphens.Auto else Hyphens.None,
        lineBreak = if (justify) LineBreak.Paragraph else LineBreak.Simple
    )
    Surface(
        color = colors?.background ?: MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = RoundedCornerShape(Dimens.CardRadius),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth().height(188.dp).semantics { contentDescription = "Sample text with your settings" }
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(prefs.paragraphSpacingDp.dp),
            modifier = Modifier.clipToBounds().padding(horizontal = prefs.horizontalMarginDp.dp, vertical = 14.dp)
        ) {
            SAMPLE.forEach { line ->
                Text(if (prefs.bionicReading) remember(line) { TextLook.boldStarts(line) } else AnnotatedString(line), style = style)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TextGroup(prefs: AppPreferences, store: PreferencesStore) {
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("Text")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                ReaderFontOption.SANS, ReaderFontOption.SERIF, ReaderFontOption.OPEN_SPACED, ReaderFontOption.CURSIVE, ReaderFontOption.MONO
            ).forEach { font ->
                Pill(font.plainName(), prefs.readerFont == font, { scope.launch { store.updateReaderFont(font) } })
            }
        }
        GroupCard {
            StepRow("Text size", "${prefs.fontSizeSp.roundToInt()}", prefs.fontSizeSp, 11f, 30f, 1f) { scope.launch { store.updateFontSize(it) } }
            RowDivider()
            StepRow(
                "Line spacing", "${(prefs.lineHeightMultiplier * 100).roundToInt()}%", prefs.lineHeightMultiplier, 1.15f, 2.2f, 0.1f
            ) { scope.launch { store.updateLineHeight(it) } }
            RowDivider()
            StepRow(
                "Space between paragraphs", "${prefs.paragraphSpacingDp.roundToInt()}", prefs.paragraphSpacingDp, 2f, 32f, 2f
            ) { scope.launch { store.updateParagraphSpacing(it) } }
            RowDivider()
            StepRow(
                "Side margin", "${prefs.horizontalMarginDp.roundToInt()}", prefs.horizontalMarginDp, 6f, 42f, 4f
            ) { scope.launch { store.updateHorizontalMargin(it) } }
        }
        Segments(
            options = listOf("Even left edge", "Both edges even"),
            selectedIndex = if (prefs.textAlign == ReaderTextAlign.JUSTIFY) 1 else 0,
            onSelect = { i -> scope.launch { store.updateTextAlign(if (i == 1) ReaderTextAlign.JUSTIFY else ReaderTextAlign.LEFT) } },
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

@Composable
private fun StepRow(
    title: String,
    shown: String,
    value: Float,
    min: Float,
    max: Float,
    step: Float,
    onChange: (Float) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 18.dp, end = 10.dp, top = 4.dp, bottom = 4.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        FilledTonalIconButton(
            onClick = { onChange((value - step).coerceAtLeast(min)) },
            enabled = value > min + 0.001f,
            modifier = Modifier.size(Dimens.Touch)
        ) { Icon(Icons.Rounded.Remove, contentDescription = "$title, less") }
        Text(
            shown,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.width(54.dp)
        )
        FilledTonalIconButton(
            onClick = { onChange((value + step).coerceAtMost(max)) },
            enabled = value < max - 0.001f,
            modifier = Modifier.size(Dimens.Touch)
        ) { Icon(Icons.Rounded.Add, contentDescription = "$title, more") }
    }
}

private val PAPERS = listOf(
    AppThemeMode.VELLUM_PAPER, AppThemeMode.EINK_DAYLIGHT, AppThemeMode.SEPIA_TEA,
    AppThemeMode.OBSIDIAN_INK, AppThemeMode.NORDIC_SLATE, AppThemeMode.AMOLED_MIDNIGHT
)

@Composable
private fun PageColors(prefs: AppPreferences, onPick: (String) -> Unit) {
    val chosen = PAPERS.firstOrNull { it.name == prefs.readerThemeOverride }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionTitle("Page color")
        Row(Modifier.fillMaxWidth()) {
            PAPERS.forEach { mode ->
                val colors = colorSchemeFor(mode)
                val selected = mode == chosen
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .selectable(selected = selected, role = Role.RadioButton) { onPick(mode.name) }
                        .padding(vertical = 4.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(colors.background)
                            .border(
                                if (selected) 3.dp else 1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                CircleShape
                            )
                    ) { Text("Aa", style = MaterialTheme.typography.titleSmall, color = colors.onBackground) }
                    Text(
                        mode.plainName(),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        }
        Pill("Same as the app", chosen == null, { onPick(SAME_AS_APP) }, Modifier.padding(top = 4.dp))
    }
}

/** A small picture of the page that shows what a tap does where. */
@Composable
private fun TapMap(paged: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(Dimens.CardRadius),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth().height(112.dp).semantics(mergeDescendants = true) {}
        ) {
            Row {
                if (paged) {
                    TapZone("Left side", "Back", Modifier.weight(28f))
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                TapZone(if (paged) "Middle" else "Anywhere", "Menu", Modifier.weight(if (paged) 44f else 100f))
                if (paged) {
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    TapZone("Right side", "Next", Modifier.weight(28f))
                }
            }
        }
        HelpText("Tap twice on a paragraph to highlight it, write a note or look up a word.")
    }
}

@Composable
private fun TapZone(where: String, does: String, modifier: Modifier) {
    Column(
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.fillMaxHeight().padding(horizontal = 6.dp)
    ) {
        Text(does, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
        Text(where, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable
private fun MovingGroup(prefs: AppPreferences, store: PreferencesStore) {
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("Moving through a chapter")
        Segments(
            options = listOf("Scroll", "Turn pages"),
            selectedIndex = if (prefs.pagedMode) 1 else 0,
            onSelect = { i -> scope.launch { store.updatePagedMode(i == 1) } }
        )
        GroupCard(Modifier.padding(top = 4.dp)) {
            SwitchRow(
                title = "Hold to scroll",
                subtitle = if (prefs.pagedMode) "Works when you scroll down, not with pages" else "Keep a finger on the text and it moves by itself",
                checked = prefs.holdToScroll,
                enabled = !prefs.pagedMode,
                onCheckedChange = { on -> scope.launch { store.updateHoldToScroll(on) } }
            )
            if (prefs.holdToScroll && !prefs.pagedMode) {
                RowDivider()
                StepRow("Scroll speed", "${prefs.autoScrollSpeed.roundToInt()}", prefs.autoScrollSpeed, 15f, 220f, 10f) {
                    scope.launch { store.updateAutoScrollSpeed(it) }
                }
            }
            RowDivider()
            SwitchRow(
                title = "Volume buttons move the page",
                subtitle = "Down goes one screen on, up goes one back",
                checked = prefs.volumeKeyPaging,
                onCheckedChange = { on -> scope.launch { store.updateVolumeKeyPaging(on) } }
            )
        }
    }
}

@Composable
private fun ComfortGroup(prefs: AppPreferences, store: PreferencesStore) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val memory = remember { ReaderMemory(context) }
    var statusLine by remember { mutableStateOf(memory.statusLine) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("While you read")
        GroupCard {
            SwitchRow(
                title = "Keep the screen on",
                subtitle = "The screen does not go dark while a book is open",
                checked = prefs.keepScreenOn,
                onCheckedChange = { on -> scope.launch { store.updateKeepScreenOn(on) } }
            )
            RowDivider()
            SwitchRow(
                title = "Time and battery",
                subtitle = "A small line under the text",
                checked = statusLine,
                onCheckedChange = { on ->
                    statusLine = on
                    memory.statusLine = on
                }
            )
            RowDivider()
            SwitchRow(
                title = "Bold word starts",
                subtitle = "The first letters of each word are bold. Some people find that easier to follow",
                checked = prefs.bionicReading,
                onCheckedChange = { on -> scope.launch { store.updateBionicReading(on) } }
            )
            RowDivider()
            SwitchRow(
                title = "Move books between shelves",
                subtitle = "To Reading when you open one, to Finished after its last chapter",
                checked = prefs.autoShelves,
                onCheckedChange = { on -> scope.launch { store.updateAutoShelves(on) } }
            )
        }
    }
}
