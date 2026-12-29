package com.deathknell.vellumnovel.ui.screens.discover

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.data.sources.SourceNames
import com.deathknell.vellumnovel.data.taste.DiscoverRepository.Touch
import com.deathknell.vellumnovel.data.taste.JudgedNovel
import com.deathknell.vellumnovel.data.taste.ProblemKind
import com.deathknell.vellumnovel.data.taste.SiteProblem
import com.deathknell.vellumnovel.data.taste.TagWords
import com.deathknell.vellumnovel.data.taste.TasteEngine
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.NovelCover
import com.deathknell.vellumnovel.ui.components.NsfwTag
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.SmallTag
import java.util.Locale

/** One field for words and for links. [initial] starts the text again when another list opens. */
@Composable
internal fun DiscoverSearchField(initial: String, onSubmit: (String) -> Unit, modifier: Modifier = Modifier) {
    var text by rememberSaveable(initial) { mutableStateOf(initial) }
    val focus = LocalFocusManager.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = CircleShape,
        modifier = modifier.fillMaxWidth().height(54.dp)
    ) {
        Row(modifier = Modifier.padding(start = 18.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(12.dp))
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (text.isEmpty()) {
                    Text(
                        "Search novels or paste a link",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        if (text.isNotBlank()) {
                            focus.clearFocus()
                            onSubmit(text)
                        }
                    }),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Search novels or paste a link" }
                )
            }
            if (text.isNotEmpty()) {
                IconButton(onClick = { text = "" }) { Icon(Icons.Rounded.Close, contentDescription = "Clear the search field") }
            } else {
                Spacer(Modifier.width(14.dp))
            }
        }
    }
}

internal fun siteName(j: JudgedNovel, names: Map<String, String>): String =
    names[j.novel.sourceId] ?: SourceNames.of(j.novel.sourceId)

private fun ratingText(rating: Float) = if (rating > 0f) "rated " + String.format(Locale.ENGLISH, "%.1f", rating) else null

/**
 * One novel in a list. On the front page [showWhy] tells why it is there. In a list the facts and
 * tags stand by themselves.
 */
@Composable
internal fun NovelResultRow(
    j: JudgedNovel,
    site: String,
    showWhy: Boolean,
    touch: Touch?,
    onOpen: () -> Unit,
    onMore: () -> Unit,
    onUndo: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (touch == Touch.READ || touch == Touch.HIDDEN) {
        UndoRow(
            title = j.novel.title,
            text = if (touch == Touch.READ) "On your already-read list" else "You will not see it here again",
            onUndo = onUndo,
            modifier = modifier.padding(horizontal = Dimens.Page, vertical = 8.dp)
        )
        return
    }
    val facts = if (showWhy) listOfNotNull(site, ratingText(j.novel.rating)) else listOfNotNull(
        site,
        when (j.found.completed) { true -> "completed"; false -> j.novel.status.lowercase(); null -> null },
        j.novel.totalChapters.takeIf { it > 0 }?.let(TasteEngine::chaptersText),
        ratingText(j.novel.rating)
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onOpen, onLongClick = onMore, onLongClickLabel = "More choices")
            .padding(start = Dimens.Page, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.Top
    ) {
        NovelCover(j.novel, modifier = Modifier.width(80.dp).height(118.dp), compactThumbnail = true)
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f).padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(j.novel.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (showWhy) {
                Text(
                    j.why.ifBlank { "Has a tag you like" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                facts.joinToString(", "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val state = when {
                touch == Touch.SAVED || j.inLibrary -> "In your library"
                j.alreadyRead -> "Already read"
                else -> null
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                maxLines = if (state != null) 2 else 1
            ) {
                if (state != null) SmallTag(state, color = MaterialTheme.colorScheme.primary)
                NsfwTag(j.novel.id)
                if (!showWhy) shownTags(j).forEach { SmallTag(it) }
            }
            if (j.verdict.notes.isNotEmpty()) {
                Text(
                    j.verdict.notes.joinToString(". "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        IconButton(onClick = onMore) {
            Icon(Icons.Rounded.MoreVert, contentDescription = "More choices for ${j.novel.title}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Up to three of the site's own tags, the ones the reader likes first. */
internal fun shownTags(j: JudgedNovel): List<String> {
    val liked = j.verdict.matched.map { TagWords.meaningsOf(it) }
    return j.novel.tags.filterNot(TagWords::isPlainFact)
        .distinctBy { TagWords.compact(it) }
        .sortedByDescending { t -> TagWords.meaningsOf(t).let { m -> liked.any { l -> m.containsAll(l) || l.containsAll(m) } } }
        .take(3)
        .map(TagWords::display)
}

/** What is left of a row after it was taken off a list, with the way back. */
@Composable
internal fun UndoRow(title: String, text: String, onUndo: () -> Unit, modifier: Modifier = Modifier) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(Dimens.CardRadius), modifier = modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(start = 18.dp, end = 8.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onUndo, modifier = Modifier.heightIn(min = Dimens.Touch)) { Text("Undo") }
        }
    }
}

/** A still stand-in while the first answers are on their way. Nothing moves, to spare a slow phone. */
@Composable
internal fun WaitingRow(modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.surfaceContainerHigh
    Row(modifier = modifier.fillMaxWidth().padding(horizontal = Dimens.Page, vertical = 10.dp)) {
        Surface(color = color, shape = RoundedCornerShape(12.dp), modifier = Modifier.width(80.dp).height(118.dp)) {}
        Spacer(Modifier.width(16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 6.dp)) {
            Surface(color = color, shape = CircleShape, modifier = Modifier.width(200.dp).height(16.dp)) {}
            Surface(color = color, shape = CircleShape, modifier = Modifier.width(150.dp).height(13.dp)) {}
            Surface(color = color, shape = CircleShape, modifier = Modifier.width(110.dp).height(13.dp)) {}
        }
    }
}

/** An empty or failed page: what happened, and one next step. */
@Composable
internal fun PlainState(title: String, text: String, actionLabel: String?, onAction: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (actionLabel != null) {
            Spacer(Modifier.height(8.dp))
            SecondButton(actionLabel, onAction)
        }
    }
}

internal data class ProblemText(val title: String, val text: String, val action: String, val check: SiteProblem? = null)

/** At most one message for each kind of trouble, however many sites have it. */
internal fun problemTexts(problems: List<SiteProblem>, sitesAsked: Int, hasNovels: Boolean): List<ProblemText> = buildList {
    val offline = problems.filter { it.kind == ProblemKind.OFFLINE }
    if (offline.isNotEmpty() && offline.size >= sitesAsked) {
        add(
            ProblemText(
                "No connection",
                "Check your internet, then try again." + if (hasNovels) " Below is what was found last time." else "",
                "Try again"
            )
        )
        return@buildList
    }
    val checks = problems.filter { it.kind == ProblemKind.CHECK }
    checks.firstOrNull()?.let { first ->
        val others = if (hasNovels) " Everything else still works." else ""
        add(
            if (checks.size == 1) ProblemText(
                "${first.siteName} wants a quick check",
                "It asks if you are a person. Open the site, do the check, then tap Done at the top.$others",
                "Open ${first.siteName}", first
            ) else ProblemText(
                "${checks.size} sites want a quick check",
                joinNames(checks.map { it.siteName }) + " ask if you are a person. Open one, do the check, then tap Done at the top.",
                "Open ${first.siteName}", first
            )
        )
    }
    val rest = problems.filter { it.kind != ProblemKind.CHECK }
    if (rest.isNotEmpty()) {
        add(ProblemText("No answer from " + joinNames(rest.map { it.siteName }), "It may be busy or down. Try again in a few minutes.", "Try again"))
    }
}

internal fun joinNames(names: List<String>): String = when (names.size) {
    0 -> ""
    1 -> names[0]
    else -> names.dropLast(1).joinToString(", ") + " and " + names.last()
}

@Composable
internal fun ProblemNotice(p: ProblemText, onOpenSite: (SiteProblem) -> Unit, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Notice(
        title = p.title,
        text = p.text,
        icon = if (p.check != null) Icons.Rounded.Public else Icons.Rounded.CloudOff,
        actionLabel = p.action,
        onAction = { if (p.check != null) onOpenSite(p.check) else onRetry() },
        modifier = modifier
    )
}
