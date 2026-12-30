package com.deathknell.vellumnovel.ui.screens.more

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.content.ContentScanState
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.ContentPrefs
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.ContentRatingEntity
import com.deathknell.vellumnovel.data.local.LibraryContentView
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.NsfwCoverMode
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.components.Segments
import com.deathknell.vellumnovel.ui.components.SwitchRow
import com.deathknell.vellumnovel.ui.components.label
import com.deathknell.vellumnovel.ui.screens.booksText
import kotlinx.coroutines.launch

@Composable
fun ContentScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    onReview: () -> Unit,
    onOpenKinds: () -> Unit,
    onOpenNovel: (String) -> Unit
) {
    val repo = container.contentRatings
    val books by remember { container.database.novelDao().observeLibrary() }.collectAsStateWithLifecycle(null)
    val ratings by repo.ratings.collectAsStateWithLifecycle()
    val kinds by container.nsfwKinds.kinds.collectAsStateWithLifecycle()
    val scan by repo.scan.collectAsStateWithLifecycle()
    val waiting by repo.waiting.collectAsStateWithLifecycle(0)
    val prefs by container.preferencesStore.preferencesFlow.collectAsStateWithLifecycle(AppPreferences())
    val scope = rememberCoroutineScope()
    val counts = remember(books, ratings) { countRatings(books.orEmpty(), ratings) }
    fun change(edit: (ContentPrefs) -> ContentPrefs) {
        scope.launch { container.preferencesStore.updateContent(edit) }
    }

    BackPage(title = "NSFW sorting", onBack = onBack) {
        item(key = "about") {
            HelpText("Looks through the books on this phone and finds the ones with explicit sexual content. Nothing leaves your phone.")
        }
        if (books?.isEmpty() == true) {
            item(key = "empty") { HelpText("Your library is empty. Import or add a book first, then it is sorted here.") }
        } else if (books != null) {
            item(key = "progress") {
                if (scan.running) Progress(scan, onStop = repo::cancelScan)
                else if (waiting > 0) Waiting(waiting, started = counts.unchecked < counts.all, onStart = { repo.startScan() })
            }
            if (counts.unchecked < counts.all) item(key = "counts") {
                Counts(counts, showUnchecked = scan.running) {
                    repo.reviewStart = it
                    onReview()
                }
            }
            if (counts.unsure > 0) item(key = "check") {
                val text = if (counts.unsure == 1) "Check this 1 book" else "Check these ${counts.unsure}"
                val open = {
                    repo.reviewStart = ContentRating.UNSURE
                    onReview()
                }
                // Only one filled button on the page.
                if (!scan.running && waiting > 0) SecondButton(text, open, Modifier.fillMaxWidth())
                else MainButton(text, open, Modifier.fillMaxWidth())
            }
        }
        item(key = "kinds") {
            GroupCard {
                ListRow(
                    title = "NSFW categories",
                    subtitle = kinds.joinToString(", ") { it.name }.ifEmpty { "Split up your NSFW books your own way." },
                    onClick = onOpenKinds
                )
            }
        }
        settings(prefs.content, ::change)
        if (books?.isNotEmpty() == true) item(key = "again") {
            GroupCard {
                if (counts.safe > 0) {
                    ListRow(
                        title = "Find NSFW books it missed",
                        subtitle = "The ${booksText(counts.safe)} without the tag, the least sure first.",
                        onClick = {
                            repo.reviewStart = ContentRating.SAFE
                            onReview()
                        }
                    )
                    RowDivider()
                }
                ListRow(
                    title = "Check all books again",
                    subtitle = "Your own answers stay as they are.",
                    onClick = if (scan.running) null else ({
                        repo.startScan(onlyMissing = false)
                        onMessage("Checking all books again")
                    })
                )
            }
        }
        item(key = "limits") {
            HelpText("The app goes by the words in a book, so it can be wrong, mostly with translated books and slang it does not know. Your own answer always counts.")
        }
    }
}

private fun LazyListScope.settings(prefs: ContentPrefs, change: ((ContentPrefs) -> ContentPrefs) -> Unit) {
    item(key = "covers") {
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle("Covers of NSFW books")
            Segments(
                options = NsfwCoverMode.entries.map { it.displayName },
                selectedIndex = prefs.coverMode.ordinal,
                onSelect = { i -> change { it.copy(coverMode = NsfwCoverMode.entries[i]) } }
            )
            HelpText(
                when (prefs.coverMode) {
                    NsfwCoverMode.SHOW -> "Covers show as they are."
                    NsfwCoverMode.BLUR -> "Covers are blurred everywhere in the app."
                    NsfwCoverMode.HIDE -> "A plain cover with the title takes their place."
                }
            )
        }
    }
    item(key = "places") {
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle("Keep NSFW books out of")
            GroupCard {
                SwitchRow(
                    title = "Library",
                    subtitle = "They stay on your phone. Turn this off to see them again.",
                    checked = prefs.libraryView == LibraryContentView.SAFE,
                    onCheckedChange = { on -> change { it.copy(libraryView = if (on) LibraryContentView.SAFE else LibraryContentView.ALL) } }
                )
                RowDivider()
                SwitchRow(
                    title = "Recent",
                    subtitle = "Reading history and new chapters.",
                    checked = prefs.hideNsfwInRecent,
                    onCheckedChange = { on -> change { it.copy(hideNsfwInRecent = on) } }
                )
                RowDivider()
                SwitchRow(
                    title = "Discover",
                    checked = prefs.hideNsfwInDiscover,
                    onCheckedChange = { on -> change { it.copy(hideNsfwInDiscover = on) } }
                )
            }
        }
    }
    item(key = "auto") {
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle("Sorting")
            GroupCard {
                SwitchRow(
                    title = "Sort new books by itself",
                    subtitle = "Runs quietly after you import or add books.",
                    checked = prefs.sortAfterImport,
                    onCheckedChange = { on -> change { it.copy(sortAfterImport = on) } }
                )
            }
        }
    }
}

@Composable
private fun Progress(scan: ContentScanState, onStop: () -> Unit) {
    GroupCard {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (scan.closer) "Taking a closer look" else "Looking through your books", style = MaterialTheme.typography.titleMedium)
            LinearProgressIndicator(
                progress = { if (scan.total == 0) 0f else scan.done.toFloat() / scan.total },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                gapSize = 0.dp,
                drawStopIndicator = {}
            )
            Text(
                "Book ${scan.done + 1} of ${scan.total}",
                style = MaterialTheme.typography.bodyLarge
            )
            Text(
                scan.currentTitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            HelpText(
                if (scan.closer) "The first answers are in. Now it reads the books that looked clean from start to end. You can keep reading."
                else "First some chapters of every book. You can keep reading, or close the app and go on later."
            )
            SecondButton("Stop", onStop, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Waiting(count: Int, started: Boolean, onStart: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MainButton(if (started) "Go on sorting" else "Sort my books", onStart, Modifier.fillMaxWidth())
        HelpText(
            if (!started) "You can keep reading while it runs."
            else if (count == 1) "1 book is not fully checked yet."
            else "$count books are not fully checked yet."
        )
    }
}

@Composable
private fun Counts(counts: RatingCounts, showUnchecked: Boolean, onOpen: (ContentRating) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Count(counts.nsfw, ContentRating.NSFW, Modifier.weight(1f), onOpen)
            Count(counts.unsure, ContentRating.UNSURE, Modifier.weight(1f), onOpen)
        }
        if (showUnchecked && counts.unchecked > 0) HelpText("${counts.unchecked} not checked yet.")
    }
}

@Composable
private fun Count(count: Int, rating: ContentRating, modifier: Modifier, onOpen: (ContentRating) -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(Dimens.CardRadius),
        modifier = modifier
            .clip(RoundedCornerShape(Dimens.CardRadius))
            .clickable(role = Role.Button, onClickLabel = "Show these books") { onOpen(rating) }
    ) {
        Column(Modifier.heightIn(min = 84.dp).padding(horizontal = 14.dp, vertical = 14.dp)) {
            Text("$count", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(2.dp))
            Text(rating.label(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

internal data class RatingCounts(val nsfw: Int, val safe: Int, val unsure: Int, val unchecked: Int) {
    val all: Int get() = nsfw + safe + unsure + unchecked
}

internal fun countRatings(books: List<NovelEntity>, ratings: Map<String, ContentRatingEntity>): RatingCounts {
    val n = IntArray(ContentRating.entries.size)
    for (b in books) n[(ratings[b.id]?.effective ?: ContentRating.UNCHECKED).ordinal]++
    return RatingCounts(n[ContentRating.NSFW.ordinal], n[ContentRating.SAFE.ordinal], n[ContentRating.UNSURE.ordinal], n[ContentRating.UNCHECKED.ordinal])
}
