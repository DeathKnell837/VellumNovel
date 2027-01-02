package com.deathknell.vellumnovel.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The line on top of a section: two icons for its two pages, and the search beside them. While the reader types, the
 * icons make room, so a long title stays in sight.
 */
@Composable
fun SectionTop(typing: Boolean, switch: (@Composable () -> Unit)?, modifier: Modifier = Modifier, side: Dp = Dimens.Page, search: @Composable RowScope.() -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val room = typing || (focused && WindowInsets.isImeVisible)
    Row(
        modifier = modifier.fillMaxWidth().padding(start = side, end = side, top = 12.dp, bottom = 10.dp).onFocusChanged { focused = it.hasFocus },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (switch != null && !room) switch()
        search()
    }
}

/** What you keep, and where you find more: the two pages every section has. Holding an icon shows its name. */
@Composable
fun SectionSwitch(browsing: Boolean, onMine: () -> Unit, onBrowse: () -> Unit, modifier: Modifier = Modifier, mineIcon: ImageVector = Icons.Rounded.CollectionsBookmark, browseFirst: Boolean = false) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = CircleShape, modifier = modifier.height(BarHeight).selectableGroup()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (browseFirst) SwitchPart(Icons.Rounded.Explore, "Browse", browsing, onBrowse)
            SwitchPart(mineIcon, "Library", !browsing, onMine)
            if (!browseFirst) SwitchPart(Icons.Rounded.Explore, "Browse", browsing, onBrowse)
        }
    }
}

private val BarHeight = 54.dp

@Composable
private fun SwitchPart(icon: ImageVector, name: String, on: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(name) } },
        state = rememberTooltipState()
    ) {
        Box(
            modifier = Modifier.size(width = 50.dp, height = BarHeight).clip(CircleShape).selectable(selected = on, role = Role.Tab) { if (!on) onClick() },
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.size(42.dp).background(if (on) colors.onBackground else Color.Transparent, CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = name, tint = if (on) colors.background else colors.onSurfaceVariant, modifier = Modifier.size(23.dp))
            }
        }
    }
}

/** The search at the top of a section, with the button for its filters and sources at the end. */
@Composable
fun SectionSearch(
    text: String,
    onText: (String) -> Unit,
    hint: String,
    onSearch: () -> Unit,
    onTune: () -> Unit,
    tuneLabel: String,
    modifier: Modifier = Modifier,
    switch: (@Composable () -> Unit)? = null,
    /** Longer than [hint], for who has the screen read out. */
    label: String = hint,
    /** More buttons before the last one, shown while nothing is typed. */
    actions: @Composable () -> Unit = {},
    tuneIcon: @Composable () -> Unit = { Icon(Icons.Rounded.Tune, contentDescription = tuneLabel) },
    side: Dp = Dimens.Page
) = SectionTop(typing = text.isNotEmpty(), switch = switch, modifier = modifier, side = side) {
    val focus = LocalFocusManager.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = CircleShape,
        modifier = Modifier.weight(1f).height(BarHeight)
    ) {
        Row(modifier = Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = text,
                onValueChange = onText,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); onSearch() }),
                modifier = Modifier.weight(1f).semantics { contentDescription = label },
                decorationBox = { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (text.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        field()
                    }
                }
            )
            if (text.isNotEmpty()) IconButton(onClick = { onText("") }) { Icon(Icons.Rounded.Close, contentDescription = "Clear the search") } else actions()
            IconButton(onClick = onTune) { tuneIcon() }
        }
    }
}
