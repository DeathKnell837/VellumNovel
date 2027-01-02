package com.deathknell.vellumnovel.ui.screens.discover

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.data.taste.DiscoverPicker
import com.deathknell.vellumnovel.data.taste.ProblemKind
import com.deathknell.vellumnovel.data.taste.SiteProblem
import com.deathknell.vellumnovel.data.taste.Way
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.SecondButton

/** "34 of 120 sites checked" */
internal fun progressTitle(ui: DiscoverUi): String {
    val all = ui.round.size
    val checked = all - ui.stillOut.size
    fun sites(n: Int) = if (n == 1) "1 site" else "$n sites"
    return when {
        ui.stillOut.isNotEmpty() && ui.nextPage -> "More novels: $checked of ${sites(all)} checked"
        ui.stillOut.isNotEmpty() -> "$checked of ${sites(all)} checked"
        else -> {
            val age = DiscoverPicker.ageText(ui.savedAt, ui.now).takeIf { ui.savedAt > 0L && it != "just now" }
            val failed = ui.sites.count { (id, _) -> ui.problems.any { it.sourceId == id } }
            val answered = when {
                ui.sites.size == 1 -> if (failed == 0) "1 site checked" else "The site did not answer"
                failed == 0 -> "All ${ui.sites.size} sites checked"
                else -> "${ui.sites.size - failed} of ${ui.sites.size} sites answered"
            }
            listOfNotNull(answered, age).joinToString(", ")
        }
    }
}

internal fun progressDetail(ui: DiscoverUi): String {
    val hidden = ui.list.leftOutByTaste
    return listOfNotNull(
        (if (ui.way == Way.SEARCH) "Still searching" else "Still looking").takeIf { ui.stillOut.isNotEmpty() && ui.problems.isEmpty() },
        ui.problems.count { it.kind != ProblemKind.CHECK }.takeIf { it > 0 }?.let { "$it did not answer" },
        ui.problems.count { it.kind == ProblemKind.CHECK }.takeIf { it > 0 }?.let { if (it == 1) "1 wants a check" else "$it want a check" },
        (if (ui.way == Way.SEARCH) "$hidden hidden by Never show" else "$hidden left out by My taste").takeIf { hidden > 0 }
    ).joinToString(" · ").ifEmpty { "Tap to see each site" }
}

/** How far the sites are. It keeps its height from the first moment to the last, so the list below never moves. */
@Composable
internal fun ProgressStrip(ui: DiscoverUi, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val busy = ui.stillOut.isNotEmpty()
    Surface(
        color = colors.surfaceContainer,
        contentColor = colors.onSurface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(start = Side, end = Side, top = 10.dp).clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClickLabel = "See each site", onClick = onClick)
    ) {
        Column {
            Row(
                modifier = Modifier.heightIn(min = 53.dp).padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (busy) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp)
                else Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(progressTitle(ui), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(progressDetail(ui), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(24.dp))
            }
            if (busy) LinearProgressIndicator(
                progress = { (ui.round.size - ui.stillOut.size).toFloat() / ui.round.size.coerceAtLeast(1) },
                modifier = Modifier.fillMaxWidth().height(3.dp), gapSize = 0.dp, drawStopIndicator = {}
            ) else Spacer(Modifier.height(3.dp))
        }
    }
}

/** Every site of the open list: which are being asked, which wait, which failed and what the others found. */
@Composable
internal fun ColumnScope.SitesBody(ui: DiscoverUi, onOnlySite: (String) -> Unit, onOpenSite: (SiteProblem) -> Unit, onRetry: () -> Unit, onAgain: () -> Unit, onShowHidden: () -> Unit) {
    val searching = ui.way == Way.SEARCH
    val failed = ui.problems.associateBy { it.sourceId }
    val now = ui.sites.filter { it.first in ui.asking }
    val waiting = ui.sites.filter { it.first in ui.stillOut && it.first !in ui.asking }
    val answered = ui.sites.filter { it.first !in ui.stillOut && it.first !in failed }
    fun hits(id: String) = ui.list.perSite[id] ?: 0
    val (found, nothing) = answered.partition { !searching || hits(it.first) > 0 }
    val hidden = ui.list.leftOutByTaste

    LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
        val fewer = when (ui.way) {
            Way.FINISHED -> "Only these sites can tell which novels are finished, so the others are not asked here."
            Way.TAG -> "Sites that don't list this tag are not asked here."
            else -> null
        }
        if (fewer != null) item(key = "fewer") { HelpText(fewer, Modifier.padding(horizontal = 18.dp, vertical = 6.dp)) }
        if (searching && hidden > 0) item(key = "hidden") {
            ListRow(
                if (hidden == 1) "1 novel is hidden" else "$hidden novels are hidden", subtitle = "By the tags under Never show in My taste",
                trailing = { TextButton(onClick = onShowHidden, modifier = Modifier.heightIn(min = Dimens.Touch)) { Text("Show") } }
            )
        }
        group("Checking now", now) { (_, name) ->
            ListRow(name, trailing = { CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp) })
        }
        val (toCheck, silent) = ui.sites.filter { it.first in failed }.partition { failed.getValue(it.first).kind == ProblemKind.CHECK }
        group("Want a quick check", toCheck) { (id, name) ->
            ListRow(name, subtitle = "Asks if you are a person. Tap to do the check", onClick = { onOpenSite(failed.getValue(id)) })
        }
        group("Did not answer", silent) { (id, name) ->
            val p = failed.getValue(id)
            ListRow(name, subtitle = if (p.kind == ProblemKind.OFFLINE) "No connection" else p.why.ifBlank { "Busy, down or too slow" })
        }
        group(if (searching) "Found novels" else "Answered", if (searching) found.sortedByDescending { hits(it.first) } else found) { (id, name) ->
            if (!searching) ListRow(name, subtitle = "See only its novels", onClick = { onOnlySite(id) })
            else ListRow(name, subtitle = if (hits(id) == 1) "1 novel" else "${hits(id)} novels", onClick = { onOnlySite(id) })
        }
        group("Waiting for their turn", waiting) { (_, name) -> ListRow(name) }
        group("Nothing to show", nothing) { (_, name) -> ListRow(name) }
    }
    val bottom = Modifier.fillMaxWidth().padding(horizontal = Dimens.Page, vertical = 12.dp)
    if (ui.stillOut.isEmpty()) {
        if (failed.isNotEmpty()) MainButton(if (failed.size == 1) "Ask that site again" else "Ask those ${failed.size} again", onRetry, bottom)
        else SecondButton(if (searching) "Search again" else "Look again", onAgain, bottom)
    }
}

private fun LazyListScope.group(title: String, sites: List<Pair<String, String>>, row: @Composable (Pair<String, String>) -> Unit) {
    if (sites.isEmpty()) return
    item(key = "group_$title") {
        Text(
            "$title (${sites.size})", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 2.dp)
        )
    }
    items(sites, key = { it.first }) { row(it) }
}
