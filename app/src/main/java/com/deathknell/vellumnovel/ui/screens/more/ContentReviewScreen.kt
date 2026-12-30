package com.deathknell.vellumnovel.ui.screens.more

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.ContentRatingEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.ui.components.BackHeader
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.NovelCover
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.label
import kotlinx.coroutines.launch

private class Answered(val answer: String, val books: String, val before: Map<String, String?>)

private val GROUPS = listOf(ContentRating.UNSURE, ContentRating.NSFW, ContentRating.SAFE)

@Composable
fun ContentReviewScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    onOpenNovel: (String) -> Unit
) {
    val repo = container.contentRatings
    val library by remember { container.database.novelDao().observeLibrary() }.collectAsStateWithLifecycle(null)
    val ratings by repo.ratings.collectAsStateWithLifecycle()
    val scan by repo.scan.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var group by rememberSaveable { mutableStateOf(repo.reviewStart) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var answered by remember { mutableStateOf<Answered?>(null) }

    val books = library
    val counts = remember(books, ratings) { countRatings(books.orEmpty(), ratings) }
    val shown = remember(books, ratings, group) { reviewList(books.orEmpty(), ratings, group) }
    val listState = rememberLazyListState()
    LaunchedEffect(group) { listState.scrollToItem(0) }

    fun leaveSelecting() {
        selecting = false
        selected = emptySet()
    }

    fun answer(ids: Set<String>, choice: ContentRating?) {
        if (ids.isEmpty()) return
        val name = if (ids.size == 1) books?.firstOrNull { it.id in ids }?.title.orEmpty() else "${ids.size} books"
        scope.launch {
            val before = repo.setUserChoice(ids, choice)
            answered = Answered(if (choice == null) "Back to the app's answer" else if (choice == ContentRating.NSFW) "Marked as NSFW" else "No NSFW tag", name, before)
        }
        leaveSelecting()
    }

    BackHandler(enabled = selecting) { leaveSelecting() }

    Column(Modifier.fillMaxSize()) {
        BackHeader(
            title = if (selecting) "${selected.size} selected" else "Check your books",
            onBack = { if (selecting) leaveSelecting() else onBack() },
            actions = {
                if (selecting) {
                    val all = shown.size == selected.size
                    TextButton(onClick = { selected = if (all) emptySet() else shown.mapTo(HashSet()) { it.id } }) {
                        Text(if (all) "Clear" else "Select all")
                    }
                } else if (shown.size > 1) {
                    TextButton(onClick = { selecting = true }) { Text("Select") }
                }
            }
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.Page, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GROUPS.forEach { g ->
                val count = when (g) {
                    ContentRating.UNSURE -> counts.unsure
                    ContentRating.NSFW -> counts.nsfw
                    else -> counts.safe
                }
                GroupTab(g.label(), count, g == group, Modifier.weight(1f)) {
                    group = g
                    leaveSelecting()
                }
            }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(start = Dimens.Page, end = Dimens.Page, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(Dimens.Gap)
        ) {
            if (books != null) item(key = "help", contentType = "help") {
                HelpText(
                    when {
                        shown.isEmpty() -> emptyText(group, scan.running || counts.unchecked > 0)
                        selecting -> "Tap the books that belong together, then choose below."
                        group == ContentRating.UNSURE -> "The app could not decide about these. Your answer counts and is kept."
                        else -> "The least sure ones come first. Tap the other button to correct one."
                    }
                )
            }
            items(shown, key = { it.id }, contentType = { "book" }) { novel ->
                val rating = ratings[novel.id]
                ReviewCard(
                    novel = novel,
                    rating = rating,
                    selecting = selecting,
                    checked = novel.id in selected,
                    onTap = {
                        if (selecting) selected = if (novel.id in selected) selected - novel.id else selected + novel.id
                        else onOpenNovel(novel.id)
                    },
                    onHold = {
                        selecting = true
                        selected = selected + novel.id
                    },
                    onAnswer = { answer(setOf(novel.id), it) },
                    modifier = Modifier.animateItem()
                )
            }
        }
        if (selecting) {
            BottomPanel {
                AnswerButtons(current = null, enabled = selected.isNotEmpty(), onAnswer = { answer(selected, it) })
            }
        } else answered?.let { last ->
            BottomPanel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                        Text(last.answer, style = MaterialTheme.typography.titleMedium)
                        Text(
                            last.books,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(
                        onClick = {
                            scope.launch { repo.undoChoices(last.before) }
                            answered = null
                        },
                        modifier = Modifier.heightIn(min = Dimens.Touch)
                    ) { Text("Undo") }
                }
            }
        }
    }
}

@Composable
private fun GroupTab(label: String, count: Int, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Surface(
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
        shape = shape,
        modifier = modifier.clip(shape).selectable(selected = selected, role = Role.Tab, onClick = onClick)
    ) {
        Column(Modifier.heightIn(min = 60.dp).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$count", style = MaterialTheme.typography.titleMedium)
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReviewCard(
    novel: NovelEntity,
    rating: ContentRatingEntity?,
    selecting: Boolean,
    checked: Boolean,
    onTap: () -> Unit,
    onHold: () -> Unit,
    onAnswer: (ContentRating?) -> Unit,
    modifier: Modifier = Modifier
) {
    val own = rating?.userChoice != null
    Surface(
        color = if (checked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        contentColor = if (checked) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(Dimens.CardRadius),
        modifier = modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = onTap,
                        onLongClick = onHold,
                        onClickLabel = if (selecting) "Select" else "Open the book",
                        onLongClickLabel = "Select several"
                    )
                    .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = if (selecting) 14.dp else 12.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                NovelCover(novel, Modifier.size(width = 76.dp, height = 114.dp), cornerRadius = 10.dp, compactThumbnail = true)
                // The same height for most books, so the buttons of the next one arrive under the same thumb.
                Column(Modifier.weight(1f).heightIn(min = 114.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(novel.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        text = if (own) "This is your own answer." else rating?.reasons?.replace('\n', ' ').orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!own && rating != null) {
                        Text(howSure(rating), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
                if (selecting) Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(top = 4.dp))
            }
            if (!selecting) {
                AnswerButtons(
                    current = rating?.effective,
                    onAnswer = onAnswer,
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = if (own) 0.dp else 14.dp)
                )
                if (own) TextButton(onClick = { onAnswer(null) }, modifier = Modifier.padding(start = 6.dp).heightIn(min = Dimens.Touch)) {
                    Text("Go back to the app's answer")
                }
            }
        }
    }
}

@Composable
private fun AnswerButtons(
    current: ContentRating?,
    onAnswer: (ContentRating) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (r in listOf(ContentRating.NSFW, ContentRating.SAFE)) {
            if (r == current) Button(
                onClick = { onAnswer(r) },
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(horizontal = 12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                ),
                modifier = Modifier.weight(1f).heightIn(min = 52.dp)
            ) {
                Icon(Icons.Rounded.Check, contentDescription = "Now", modifier = Modifier.size(20.dp))
                Text(answerText(r), style = MaterialTheme.typography.labelLarge, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
            } else SecondButton(answerText(r), { onAnswer(r) }, Modifier.weight(1f), enabled = enabled)
        }
    }
}

private fun answerText(r: ContentRating) = if (r == ContentRating.NSFW) "NSFW" else "No tag"

@Composable
internal fun BottomPanel(content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = Dimens.CardRadius, topEnd = Dimens.CardRadius),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = Dimens.Page, vertical = 12.dp)) { content() }
    }
}

private fun emptyText(group: ContentRating, moreToCome: Boolean): String = when {
    moreToCome -> "Nothing here so far. Books are still being checked."
    group == ContentRating.UNSURE -> "Nothing left to check. Every book has an answer."
    group == ContentRating.NSFW -> "No NSFW books in your library."
    else -> "No books here yet."
}

internal fun howSure(r: ContentRatingEntity): String = when {
    r.effective == ContentRating.UNSURE -> if (r.confidence == 0) "Cannot tell" else "Could go either way"
    r.confidence >= 85 -> "Quite sure"
    r.confidence >= 65 -> "Fairly sure"
    else -> "Not very sure"
}

/**
 * The books of one group. Unsure ones stay in the order they were found, so nothing moves under the
 * reader's thumb while the app is still looking. In the others the doubtful ones come first.
 */
internal fun reviewList(books: List<NovelEntity>, ratings: Map<String, ContentRatingEntity>, group: ContentRating): List<NovelEntity> {
    val mine = books.filter { (ratings[it.id]?.effective ?: ContentRating.UNCHECKED) == group }
    return if (group == ContentRating.UNSURE) mine.sortedWith(compareBy({ ratings[it.id]?.checkedAt ?: 0L }, { it.title }))
    else mine.sortedWith(compareBy({ ratings[it.id]?.userChoice != null }, { ratings[it.id]?.confidence ?: 0 }, { it.title.lowercase() }))
}
