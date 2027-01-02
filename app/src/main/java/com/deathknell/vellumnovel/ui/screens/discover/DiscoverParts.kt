package com.deathknell.vellumnovel.ui.screens.discover

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilledIconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.data.taste.DiscoverRepository.Touch
import com.deathknell.vellumnovel.data.taste.JudgedNovel
import com.deathknell.vellumnovel.data.taste.ProblemKind
import com.deathknell.vellumnovel.data.taste.SiteProblem
import com.deathknell.vellumnovel.data.taste.TagWords
import com.deathknell.vellumnovel.data.taste.TasteEngine
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.NovelCover
import com.deathknell.vellumnovel.ui.components.NsfwTag
import com.deathknell.vellumnovel.ui.components.Pill
import com.deathknell.vellumnovel.ui.components.PinButton
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.SectionTop
import com.deathknell.vellumnovel.ui.components.SmallTag

/** Cards stand a little wider than other pages, the same as in the library. */
internal val Side: Dp = 16.dp

/** One field for words and for links. Given [onBack] it is showing a search, and leads back out of it. */
@Composable
internal fun DiscoverSearchBar(text: String, tasteIsSet: Boolean, onSubmit: (String) -> Unit, onTaste: () -> Unit, onBack: (() -> Unit)?, switch: (@Composable () -> Unit)? = null) {
    var typed by rememberSaveable(text) { mutableStateOf(text) }
    val focus = LocalFocusManager.current
    // Words that were not looked for yet. A pasted title does nothing by itself, so then the button to look for it lights up.
    val isNew = typed.isNotBlank() && typed.trim() != text.trim()
    val submit = {
        if (typed.isNotBlank()) {
            focus.clearFocus()
            onSubmit(typed)
        }
    }
    SectionTop(typing = typed.isNotEmpty(), switch = switch.takeIf { onBack == null }, side = Side) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = CircleShape,
            modifier = Modifier.weight(1f).height(54.dp)
        ) {
            Row(modifier = Modifier.padding(start = if (onBack == null) 16.dp else 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onBack == null && !isNew) {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                } else if (onBack != null) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to Browse") }
                }
                BasicTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submit() }),
                    modifier = Modifier.weight(1f).semantics { contentDescription = "Search novels or paste a link" },
                    decorationBox = { field ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (typed.isEmpty()) {
                                Text(
                                    "Title or link",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            field()
                        }
                    }
                )
                if (typed.isNotEmpty()) {
                    IconButton(onClick = { typed = "" }) { Icon(Icons.Rounded.Close, contentDescription = "Clear the search") }
                }
                if (isNew) {
                    FilledIconButton(onClick = submit, modifier = Modifier.size(46.dp)) { Icon(Icons.Rounded.Search, contentDescription = "Search", modifier = Modifier.size(24.dp)) }
                } else if (onBack == null) {
                    IconButton(onClick = onTaste) {
                        Icon(Icons.Rounded.Tune, contentDescription = "My taste", tint = if (tasteIsSet) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
    }
}

private fun factsLine(j: JudgedNovel): String = listOfNotNull(
    when (j.found.completed) {
        true -> "Finished"
        false -> when (j.novel.status.trim().lowercase()) {
            "hiatus", "on hiatus" -> "On a break"
            "dropped", "stub" -> "Stopped"
            else -> "Ongoing"
        }
        null -> null
    },
    j.novel.totalChapters.takeIf { it > 0 }?.let { if (it == 1) "1 chapter" else "%,d chapters".format(java.util.Locale.ENGLISH, it) }
).joinToString(" · ")

/** Why it is here: what the reader likes in it, else the site's own first tags. */
internal fun reasonLine(j: JudgedNovel): String = TasteEngine.why(j.verdict).ifEmpty {
    (listOfNotNull(j.verdict.leadText) + shownTags(j)).mapIndexed { i, t -> if (i == 0) t.replaceFirstChar(Char::uppercase) else if (t == "LitRPG") t else t.lowercase() }
        .joinToString(", ")
}

/** Up to three of the site's own tags. */
internal fun shownTags(j: JudgedNovel): List<String> = j.novel.tags.filterNot(TagWords::isPlainFact)
    .distinctBy { TagWords.compact(it) }
    .take(3)
    .map(TagWords::display)

/** One novel, as one wide card. The first of For you stands out with [label] and a gold edge. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NovelCard(
    j: JudgedNovel,
    site: String,
    touch: Touch?,
    onOpen: () -> Unit,
    onAdd: () -> Unit,
    onMore: () -> Unit,
    onUndo: () -> Unit,
    label: String? = null
) {
    if (touch == Touch.READ || touch == Touch.HIDDEN) {
        UndoRow(j.novel.title, if (touch == Touch.READ) "On your already-read list" else "You won't see it here again", onUndo)
        return
    }
    val colors = MaterialTheme.colorScheme
    val saved = touch == Touch.SAVED || j.inLibrary
    Card(isMain = label != null, onClick = onOpen, onLongClick = onMore) {
        Row(modifier = Modifier.padding(start = 10.dp, top = 10.dp, bottom = 10.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            NovelCover(j.novel, modifier = Modifier.width(68.dp).height(100.dp), cornerRadius = 12.dp, compactThumbnail = true)
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    if (label != null) "$label · $site" else site,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (label != null) colors.primary else colors.onSurfaceVariant
                )
                Text(j.novel.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                factsLine(j).takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant) }
                reasonLine(j).takeIf { it.isNotEmpty() }?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                TasteEngine.doubts(j.verdict)?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (saved || j.alreadyRead || j.nsfw) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 2.dp)) {
                        if (saved) SmallTag("In your library", color = colors.primary) else if (j.alreadyRead) SmallTag("Already read", color = colors.primary)
                        NsfwTag(j.novel.id)
                    }
                }
            }
            Column {
                IconButton(onClick = onAdd, enabled = !j.inLibrary || touch == Touch.SAVED) {
                    if (saved) Icon(Icons.Rounded.BookmarkAdded, contentDescription = "${j.novel.title} is in your library", tint = colors.primary)
                    else Icon(Icons.Rounded.BookmarkAdd, contentDescription = "Add ${j.novel.title} to Want to read", tint = colors.onSurface)
                }
                IconButton(onClick = onMore) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "More choices for ${j.novel.title}", tint = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
internal fun Card(isMain: Boolean = false, onClick: (() -> Unit)? = null, onLongClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(Dimens.CardRadius)
    Surface(
        color = if (isMain) colors.surfaceContainerHigh else colors.surfaceContainer,
        contentColor = colors.onSurface,
        shape = shape,
        border = BorderStroke(1.dp, if (isMain) colors.primary.copy(alpha = 0.45f) else colors.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth().clip(shape).then(
            if (onClick == null) Modifier else Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "More choices")
        ),
        content = content
    )
}

/** What is left of a row after it was taken off a list, with the way back. */
@Composable
internal fun UndoRow(title: String, text: String, onUndo: () -> Unit) {
    Card {
        Row(modifier = Modifier.padding(start = 18.dp, end = 8.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onUndo, modifier = Modifier.heightIn(min = Dimens.Touch)) { Text("Undo") }
        }
    }
}

/** The gold-edged card a new person sees first: what to do, and one button. */
@Composable
internal fun StartCard(title: String, text: String, button: String, onClick: () -> Unit) {
    Card(isMain = true) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            MainButton(button, onClick, Modifier.padding(top = 4.dp))
        }
    }
}

/** A still stand-in while the first answers are on their way. Nothing moves, to spare a slow phone. */
@Composable
internal fun WaitingCard() {
    val color = MaterialTheme.colorScheme.surfaceContainerHigh
    Card {
        Row(modifier = Modifier.padding(10.dp)) {
            Surface(color = color, shape = RoundedCornerShape(12.dp), modifier = Modifier.width(68.dp).height(100.dp)) {}
            Spacer(Modifier.width(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 12.dp)) {
                Surface(color = color, shape = CircleShape, modifier = Modifier.width(180.dp).height(16.dp)) {}
                Surface(color = color, shape = CircleShape, modifier = Modifier.width(130.dp).height(13.dp)) {}
                Surface(color = color, shape = CircleShape, modifier = Modifier.width(100.dp).height(13.dp)) {}
            }
        }
    }
}

/** An empty or failed page: what happened, and one next step. */
@Composable
internal fun PlainState(title: String, text: String, actionLabel: String?, onAction: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 40.dp),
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

internal fun isOffline(problems: List<SiteProblem>, sitesAsked: Int) =
    problems.isNotEmpty() && problems.count { it.kind == ProblemKind.OFFLINE } >= sitesAsked

/** At most one message for each kind of trouble, however many sites have it. */
internal fun problemTexts(problems: List<SiteProblem>, sitesAsked: Int): List<ProblemText> = buildList {
    if (isOffline(problems, sitesAsked)) {
        add(ProblemText("No connection", "These are from last time. Check your internet, then try again.", "Try again"))
        return@buildList
    }
    val checks = problems.filter { it.kind == ProblemKind.CHECK }
    checks.firstOrNull()?.let { first ->
        val who = if (checks.size == 1) "It asks" else joinNames(checks.map { it.siteName }) + " ask"
        add(
            ProblemText(
                if (checks.size == 1) "${first.siteName} wants a quick check" else "${checks.size} sites want a quick check",
                "$who if you are a person. Do the check on the site, then tap Done at the top.",
                "Open ${first.siteName}", first
            )
        )
    }
    val rest = problems.filter { it.kind != ProblemKind.CHECK }
    if (rest.isNotEmpty()) add(ProblemText(joinNames(rest.map { it.siteName }) + " did not answer", "It may be busy or down right now.", "Try again"))
}

internal fun joinNames(names: List<String>): String = when (names.size) {
    0 -> ""
    1 -> names[0]
    in 6..Int.MAX_VALUE -> names.take(3).joinToString(", ") + " and ${names.size - 3} more"
    else -> names.dropLast(1).joinToString(", ") + " and " + names.last()
}

@Composable
internal fun ProblemNotice(p: ProblemText, onOpenSite: (SiteProblem) -> Unit, onRetry: () -> Unit) {
    Notice(
        title = p.title,
        text = p.text,
        icon = if (p.check != null) Icons.Rounded.Public else Icons.Rounded.CloudOff,
        actionLabel = p.action,
        onAction = { if (p.check != null) onOpenSite(p.check) else onRetry() }
    )
}

/** Every site with a pin to tap. Search and lists can then come from the pinned ones only. */
@Composable
internal fun ColumnScope.PinPicker(sites: List<Pair<String, String>>, pinned: Set<String>, onPin: (String, Boolean) -> Unit, onDone: () -> Unit) {
    Column(modifier = Modifier.weight(1f, fill = false)) {
        HelpText(
            "Tap the pins of the sites you like best. You find them again under More, Novel sources.", Modifier.padding(horizontal = Dimens.Page)
        )
        LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
            items(sites, key = { it.first }) { (id, name) ->
                val on = id in pinned
                ListRow(name, onClick = { onPin(id, !on) }, trailing = { PinButton(name, on) { onPin(id, it) } })
            }
        }
        MainButton(
            "Show only these", onDone, enabled = sites.any { it.first in pinned },
            modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.Page, vertical = 12.dp)
        )
    }
}

/** Tags to tap, with a field for any other one. [selected] ones are lit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.TagPicker(first: List<String>, selected: Set<String>, onPick: (String) -> Unit) {
    var typed by rememberSaveable { mutableStateOf("") }
    val key = TagWords.compact(typed)
    val all = (first + TagWords.suggestions).distinctBy(TagWords::compact)
    val shown = if (key.isEmpty()) all else all.filter { key in TagWords.compact(it) || TagWords.same(it, typed) }
    val own = typed.trim().lowercase().take(40)
    PlainField(typed, { typed = it }, "Find or type a tag", Modifier.padding(horizontal = Dimens.Page), onDone = { if (own.isNotEmpty()) onPick(own) })
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = Dimens.Page, vertical = 14.dp)
    ) {
        shown.forEach { tag -> Pill(TagWords.display(tag), selected = tag in selected, onClick = { onPick(tag) }) }
        if (key.isNotEmpty() && shown.none { TagWords.compact(it) == key }) Pill("Use \"$own\"", selected = own in selected, onClick = { onPick(own) })
    }
}

@Composable
internal fun PlainField(
    text: String,
    onText: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    lines: Int = 1,
    onDone: () -> Unit = {}
) {
    val focus = LocalFocusManager.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(if (lines == 1) 27.dp else Dimens.CardRadius),
        modifier = modifier.fillMaxWidth()
    ) {
        BasicTextField(
            value = text,
            onValueChange = onText,
            singleLine = lines == 1,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = if (lines == 1) ImeAction.Done else ImeAction.Default),
            keyboardActions = KeyboardActions(onDone = {
                focus.clearFocus()
                onDone()
            }),
            minLines = lines,
            maxLines = if (lines == 1) 1 else lines + 2,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
            decorationBox = { field ->
                Box(modifier = Modifier.heightIn(min = 54.dp).padding(horizontal = 18.dp, vertical = 14.dp), contentAlignment = if (lines == 1) Alignment.CenterStart else Alignment.TopStart) {
                    if (text.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    field()
                }
            }
        )
    }
}
