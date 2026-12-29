package com.deathknell.vellumnovel.ui.screens.more

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.AppThemeMode
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.components.SwitchRow
import com.deathknell.vellumnovel.ui.theme.colorSchemeFor
import kotlinx.coroutines.launch

/** What the theme looks like, in one word. */
fun AppThemeMode.plainName(): String = when (this) {
    AppThemeMode.OBSIDIAN_INK -> "Night"
    AppThemeMode.AMOLED_MIDNIGHT -> "Black"
    AppThemeMode.NORDIC_SLATE -> "Slate"
    AppThemeMode.VELLUM_PAPER -> "Paper"
    AppThemeMode.SEPIA_TEA -> "Sepia"
    AppThemeMode.EINK_DAYLIGHT -> "White"
}

@Composable
fun AppearanceScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val store = container.preferencesStore
    val prefs by store.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferences())
    val (dark, light) = AppThemeMode.entries.partition { it.isDark }
    val pick: (AppThemeMode) -> Unit = { scope.launch { store.updateThemeMode(it) } }
    val hasWallpaperColors = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    BackPage(title = "Appearance", onBack = onBack) {
        item(key = "dark") { ThemeRow("Dark", dark, prefs.themeMode, pick) }
        item(key = "light") { ThemeRow("Light", light, prefs.themeMode, pick) }
        item(key = "extras") {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("Color")
                GroupCard {
                    if (hasWallpaperColors) {
                        SwitchRow(
                            title = "Colors from your wallpaper",
                            subtitle = "Dark or light still follows the theme you picked",
                            checked = prefs.dynamicColor,
                            onCheckedChange = { on -> scope.launch { store.updateDynamicColor(on) } }
                        )
                        RowDivider()
                    }
                    SwitchRow(
                        title = "Color glow behind covers",
                        subtitle = "A soft light in the cover's own color on a book's page",
                        checked = prefs.coverAuraEnabled,
                        onCheckedChange = { on -> scope.launch { store.updateCoverAura(on) } }
                    )
                }
                HelpText("The size and look of the text in books is in More, Reading.", Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun ThemeRow(title: String, modes: List<AppThemeMode>, selected: AppThemeMode, onPick: (AppThemeMode) -> Unit) {
    Column {
        SectionTitle(title)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 4.dp)) {
            modes.forEach { mode -> ThemeCard(mode, mode == selected, { onPick(mode) }, Modifier.weight(1f)) }
        }
    }
}

/** A tiny library page drawn in the theme's own colors. */
@Composable
private fun ThemeCard(mode: AppThemeMode, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = colorSchemeFor(mode)
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = modifier.clip(shape).selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            color = c.background,
            shape = shape,
            border = if (selected) BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 14.dp)) {
                Text("Aa", style = MaterialTheme.typography.headlineMedium, color = c.onBackground)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(width = 24.dp, height = 36.dp).background(c.secondaryContainer, RoundedCornerShape(5.dp)))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 5.dp)) {
                        Line(1f, c.onBackground)
                        Line(0.7f, c.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Box(Modifier.fillMaxWidth().height(12.dp).background(c.primary, CircleShape))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(44.dp)) {
            if (selected) {
                Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(4.dp))
            }
            Text(
                mode.plainName(),
                style = MaterialTheme.typography.titleSmall,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun Line(share: Float, color: androidx.compose.ui.graphics.Color) {
    Box(Modifier.fillMaxWidth(share).height(5.dp).background(color, CircleShape))
}
