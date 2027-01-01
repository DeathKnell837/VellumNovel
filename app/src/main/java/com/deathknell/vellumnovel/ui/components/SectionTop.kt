package com.deathknell.vellumnovel.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * The two pages every section has, in the same place under its search: what you keep and read or watch,
 * and where you find more.
 */
@Composable
fun SectionSwitch(browsing: Boolean, onMine: () -> Unit, onBrowse: () -> Unit, modifier: Modifier = Modifier, mine: String = "Library", browse: String = "Browse") {
    Row(modifier = modifier.fillMaxWidth().padding(horizontal = Dimens.Page, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SwitchPart(mine, !browsing, onMine)
        SwitchPart(browse, browsing, onBrowse)
    }
}

@Composable
private fun SwitchPart(text: String, on: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = { if (!on) onClick() },
        shape = CircleShape,
        color = if (on) colors.onBackground else colors.surfaceContainerHigh,
        contentColor = if (on) colors.background else colors.onSurface,
        modifier = Modifier.heightIn(min = 44.dp).semantics { selected = on; role = Role.Tab }
    ) {
        Box(Modifier.padding(horizontal = 20.dp, vertical = 11.dp), contentAlignment = Alignment.Center) {
            Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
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
    modifier: Modifier = Modifier
) {
    val focus = LocalFocusManager.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = CircleShape,
        modifier = modifier.fillMaxWidth().padding(start = Dimens.Page, end = Dimens.Page, top = 12.dp, bottom = 8.dp).height(54.dp)
    ) {
        Row(modifier = Modifier.padding(start = 18.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            BasicTextField(
                value = text,
                onValueChange = onText,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); onSearch() }),
                modifier = Modifier.weight(1f).semantics { contentDescription = hint },
                decorationBox = { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (text.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        field()
                    }
                }
            )
            if (text.isNotEmpty()) IconButton(onClick = { onText("") }) { Icon(Icons.Rounded.Close, contentDescription = "Clear the search") }
            IconButton(onClick = onTune) { Icon(Icons.Rounded.Tune, contentDescription = tuneLabel) }
        }
    }
}
