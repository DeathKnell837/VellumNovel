package com.deathknell.vellumnovel.ui.screens.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.AppThemeMode
import com.deathknell.vellumnovel.data.local.ReaderFontOption
import com.deathknell.vellumnovel.data.local.ReaderTextAlign
import com.deathknell.vellumnovel.ui.components.ConfirmDialog
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.Pill
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.components.Segments
import com.deathknell.vellumnovel.ui.components.SwitchRow
import com.deathknell.vellumnovel.ui.theme.colorSchemeFor
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal const val SAME_AS_APP = "FOLLOW_APP"

private val Papers = listOf(
    AppThemeMode.VELLUM_PAPER to "Light",
    AppThemeMode.EINK_DAYLIGHT to "White",
    AppThemeMode.SEPIA_TEA to "Sepia",
    AppThemeMode.OBSIDIAN_INK to "Dark",
    AppThemeMode.NORDIC_SLATE to "Slate",
    AppThemeMode.AMOLED_MIDNIGHT to "Black"
)

private val Fonts = listOf(
    ReaderFontOption.SANS to "Clean",
    ReaderFontOption.SERIF to "Book",
    ReaderFontOption.OPEN_SPACED to "Wide",
    ReaderFontOption.CURSIVE to "Slanted",
    ReaderFontOption.MONO to "Typewriter"
)

/**
 * The look of the text. It covers only the lower part of the page: the book itself, above it, is
 * the sample and changes at once.
 */
@Composable
internal fun TextPanel(state: ReaderState, container: AppContainer, maxHeight: Dp, modifier: Modifier = Modifier) {
    val store = container.preferencesStore
    val t = state.text
    val prefs = state.prefs
    var askReset by remember { mutableStateOf(false) }
    val change: (TextSettings) -> Unit = { state.changeText(it, done = true) }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        shadowElevation = 3.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(Modifier.navigationBarsPadding().heightIn(max = maxHeight)) {
            Row(Modifier.fillMaxWidth().padding(start = Dimens.Page, end = 8.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Text and page", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f).semantics { heading() })
                TextButton({ state.panel = Panel.NONE }, Modifier.heightIn(min = 48.dp)) { Text("Done", style = MaterialTheme.typography.titleMedium) }
            }
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(start = Dimens.Page, end = Dimens.Page, top = 6.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                GroupCard {
                    StepRow("Text size", "${t.size.roundToInt()}", t.size, 11f, 30f, 1f) { change(t.copy(size = it)) }
                }
                PageColors(prefs) { key -> container.appScope.launch { store.updateReaderThemeOverride(key) } }
                Brightness(state)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SectionTitle("Letters")
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Fonts.forEach { (font, name) -> Pill(name, t.font == font, { change(t.copy(font = font)) }) }
                    }
                }
                GroupCard {
                    StepRow("Line spacing", "${(t.lineHeight * 100).roundToInt()}%", t.lineHeight, 1.15f, 2.2f, 0.1f) { change(t.copy(lineHeight = it)) }
                    RowDivider()
                    StepRow("Space between paragraphs", "${t.paragraphGap.roundToInt()}", t.paragraphGap, 2f, 32f, 2f) { change(t.copy(paragraphGap = it)) }
                    RowDivider()
                    StepRow("Side margin", "${t.margin.roundToInt()}", t.margin, 6f, 42f, 4f) { change(t.copy(margin = it)) }
                }
                Segments(
                    listOf("Even left edge", "Both edges even"),
                    if (t.align == ReaderTextAlign.JUSTIFY) 1 else 0,
                    { change(t.copy(align = if (it == 1) ReaderTextAlign.JUSTIFY else ReaderTextAlign.LEFT)) }
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SectionTitle("Moving through a chapter")
                    Segments(listOf("Scroll", "Turn pages"), if (prefs.pagedMode) 1 else 0, { i ->
                        container.appScope.launch { store.updatePagedMode(i == 1) }
                    })
                }
                GroupCard {
                    SwitchRow("Bold word starts", t.boldStarts, { change(t.copy(boldStarts = it)) }, subtitle = "The first letters of each word are bold")
                    RowDivider()
                    SwitchRow("Time and battery", state.statusLine, state::changeStatusLine, subtitle = "A small line under the text")
                }
                SecondButton("Reset text and page", { askReset = true }, Modifier.fillMaxWidth())
            }
        }
    }
    if (askReset) {
        ConfirmDialog(
            title = "Reset text and page?",
            text = "Size, letters, spacing, margins, page color and brightness go back to how they were at first. Your books and your place stay.",
            confirmLabel = "Reset",
            onConfirm = {
                askReset = false
                change(TextSettings.of(AppPreferences()))
                state.changeBrightness(null)
                container.appScope.launch { store.updateReaderThemeOverride(SAME_AS_APP) }
            },
            onDismiss = { askReset = false }
        )
    }
}

@Composable
private fun PageColors(prefs: AppPreferences, onPick: (String) -> Unit) {
    val chosen = Papers.firstOrNull { it.first.name == prefs.readerThemeOverride }?.first
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionTitle("Page color")
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Papers.forEach { (mode, name) ->
                val scheme = colorSchemeFor(mode)
                val selected = mode == chosen
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .selectable(selected = selected, role = Role.RadioButton) { onPick(mode.name) }
                        .padding(4.dp)
                        .width(54.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(scheme.background)
                            .border(
                                if (selected) 3.dp else 1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                CircleShape
                            )
                    ) { Text("Aa", style = MaterialTheme.typography.titleSmall, color = scheme.onBackground) }
                    Text(
                        name,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Pill("Same as the app", chosen == null, { onPick(SAME_AS_APP) }, Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun Brightness(state: ReaderState) {
    val own = state.brightness
    GroupCard {
        SwitchRow("Follow the phone's brightness", own == null, { on -> state.changeBrightness(if (on) null else 0.4f) })
        if (own != null) {
            Row(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.LightMode, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(14.dp))
                Slider(
                    value = own,
                    onValueChange = { state.changeBrightness(it) },
                    valueRange = -0.7f..1f,
                    modifier = Modifier.weight(1f).semantics { contentDescription = "Brightness of the page" }
                )
            }
        }
    }
}
