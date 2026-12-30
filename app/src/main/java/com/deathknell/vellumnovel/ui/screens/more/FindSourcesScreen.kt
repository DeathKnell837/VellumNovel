package com.deathknell.vellumnovel.ui.screens.more

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.migration.BulkMoveState
import com.deathknell.vellumnovel.data.migration.BulkMover
import com.deathknell.vellumnovel.data.migration.MoveResult
import com.deathknell.vellumnovel.data.migration.MoveResult.End
import com.deathknell.vellumnovel.data.migration.MoveScope
import com.deathknell.vellumnovel.data.migration.MoveScope.Which
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.ChoiceRow
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.MigrateSourceSheet
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.components.SwitchRow
import com.deathknell.vellumnovel.ui.components.VellumSheet
import com.deathknell.vellumnovel.ui.screens.novel.chaptersText
import kotlinx.coroutines.flow.combine

/** Changes the source of many novels in one go: those without one, all of them, or the ones selected in Library. */
@Composable
fun FindSourcesScreen(container: AppContainer, onBack: () -> Unit, onOpenNovel: (String) -> Unit, onMessage: (String) -> Unit) {
    val state by container.bulkMover.state.collectAsStateWithLifecycle()
    val scope by container.bulkMover.chosen.collectAsStateWithLifecycle()
    val library by remember { container.database.novelDao().observeLibrary() }.collectAsStateWithLifecycle(initialValue = null)
    val registry = container.sourceRegistry
    val pins by registry.pins.collectAsStateWithLifecycle()
    val all by registry.sourcesFlow.collectAsStateWithLifecycle()
    val sources = remember(pins, all) { container.moveTargets().map { it.meta.id to it.meta.displayName } }
    val isKnown = { id: String -> registry.byId(id) != null }
    val waiting = remember(library, all, scope) { library?.filter { scope.holds(it, isKnown) } }
    val homeless = remember(library, all) { library?.count { BulkMover.hasNoSource(it, isKnown) } }
    val changeable = remember(library) { library.orEmpty().size }
    // Nothing to choose when every novel has a source: then it is about all of them.
    LaunchedEffect(homeless == 0) {
        if (homeless == 0 && scope.which == Which.NO_SOURCE && state.total == 0) container.bulkMover.choose(Which.ALL)
    }
    var picked by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var picking by remember { mutableStateOf(false) }
    var looking by remember { mutableStateOf<NovelEntity?>(null) }

    FindSourcesView(
        state, scope, waiting, homeless ?: 0, changeable, sources.size, picked.count { p -> sources.any { it.first == p } }, onBack,
        onWhich = { container.bulkMover.choose(it, scope.ids) },
        onBest = { picked = emptyList(); container.bulkMover.lookAgain() }, onPick = { picking = true },
        onStart = { container.bulkMover.start(picked.toSet()) }, onStop = container.bulkMover::stop,
        onOpenNovel = onOpenNovel, onLook = { looking = it }
    )
    if (picking) VellumSheet("Look only in these", onDismiss = { picking = false }) {
        SourcePicks(sources, picked.toSet(), { id, on -> picked = if (on) picked + id else picked - id; container.bulkMover.lookAgain() }) { picking = false }
    }
    looking?.let { novel ->
        MigrateSourceSheet(container, novel, onMigrated = { looking = null }, onDismiss = { looking = null }, onMessage = onMessage)
    }
}

internal fun waitingNovels(container: AppContainer) =
    combine(container.database.novelDao().observeLibrary(), container.sourceRegistry.sourcesFlow) { books, _ ->
        books.filter { BulkMover.needsSource(it) { id -> container.sourceRegistry.byId(id) != null } }
    }

@Composable
internal fun FindSourcesView(
    s: BulkMoveState,
    scope: MoveScope,
    /** Null until the library is read. */
    waiting: List<NovelEntity>?,
    homeless: Int,
    changeable: Int,
    sources: Int,
    picked: Int,
    onBack: () -> Unit,
    onWhich: (Which) -> Unit,
    onBest: () -> Unit,
    onPick: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onOpenNovel: (String) -> Unit,
    onLook: (NovelEntity) -> Unit
) {
    val byId = remember(waiting) { waiting.orEmpty().associateBy { it.id } }
    BackPage(title = "Change source", onBack = onBack) {
        item(key = "help") {
            HelpText("Moves many books to another source in one go. Your place, notes and shelf come along, and so does the text of books you added as files.")
        }
        if (s.running) item(key = "run") {
            ProgressCard(
                if (s.total == 0) "Getting ready" else "${s.done} of ${countText(s.total, "book", "books")}",
                "${s.moved} moved so far. You can leave the app, it goes on.",
                if (s.total == 0) null else s.done.toFloat() / s.total, onStop = onStop
            )
        } else {
            if (s.total > 0 || s.problem.isNotEmpty()) item(key = "end") {
                Notice(
                    title = if (s.total == 0) null else "${s.moved} of ${countText(s.total, "book", "books")} moved",
                    text = s.problem.ifEmpty { when {
                        s.moved == s.total -> "All of them moved."
                        s.moved + s.stay == s.total -> "The others are fine where they are."
                        else -> "The others are below. Tap one to choose for yourself."
                    } },
                    icon = if (s.problem.isEmpty()) Icons.Rounded.CheckCircle else null
                )
            }
            if (changeable > 0) item(key = "which") {
                GroupCard {
                    if (scope.which == Which.SELECTED) {
                        ChoiceRow("The ones I selected", true, {}, subtitle = countText(scope.ids.size, "book", "books"))
                        RowDivider()
                    }
                    ChoiceRow("All my books", scope.which == Which.ALL, { onWhich(Which.ALL) }, subtitle = countText(changeable, "book", "books"))
                    if (homeless > 0) {
                        RowDivider()
                        ChoiceRow("Only those without a source", scope.which == Which.NO_SOURCE, { onWhich(Which.NO_SOURCE) }, subtitle = countText(homeless, "book", "books") + ", also the ones you added as files")
                    }
                }
            }
            if (waiting != null && waiting.isEmpty()) item(key = "none") { HelpText("Nothing left to move here.") }
            if (!waiting.isNullOrEmpty()) {
                item(key = "where") {
                    GroupCard {
                        ChoiceRow("Best match", picked == 0, onBest, subtitle = "Looks in all $sources sources, your pinned ones first. A book that works moves only if another source has more chapters")
                        RowDivider()
                        ChoiceRow("Only sources I pick", picked > 0, onPick, subtitle = if (picked == 0) null else "$picked picked. Books move there when all their chapters are there")
                    }
                }
                item(key = "start") {
                    MainButton("Move ${countText(waiting.size, "book", "books")}", onStart, Modifier.fillMaxWidth(), icon = Icons.Rounded.SwapHoriz, enabled = sources > 0)
                }
            }
        }
        if (s.wantCheck.isNotEmpty() || s.noAnswer.isNotEmpty()) item(key = "sites") {
            HelpText(
                listOfNotNull(
                    s.wantCheck.takeIf { it.isNotEmpty() }?.let { "Left out until you open them once on the Sources page: ${it.joinToString(", ")}." },
                    s.noAnswer.takeIf { it.isNotEmpty() }?.let { "Did not answer: ${it.joinToString(", ")}." }
                ).joinToString(" ")
            )
        }
        // A novel that got its source some other way in the meantime is not asked about anymore.
        results("Have a look", s.results.filter { it.end != End.MOVED && it.end != End.STAYS && it.end != End.NOT_FOUND && it.novelId in byId }) { r -> byId[r.novelId]?.let(onLook) }
        results("Not found", s.results.filter { it.end == End.NOT_FOUND && it.novelId in byId }) { r -> byId[r.novelId]?.let(onLook) }
        results("Stay where they are", s.results.filter { it.end == End.STAYS }, null)
        results("Moved", s.results.filter { it.end == End.MOVED }, null)
        if (!s.running && s.total == 0 && !waiting.isNullOrEmpty()) {
            item(key = "list title") { SectionTitle(if (scope.which == Which.NO_SOURCE) "Without a source" else "These books") }
            items(waiting, key = { "w_" + it.id }, contentType = { "row" }) { n ->
                GroupCard { ListRow(n.title, subtitle = if (n.totalChapters > 0) chaptersText(n.totalChapters) else null, onClick = { onOpenNovel(n.id) }) }
            }
        }
    }
}

private fun LazyListScope.results(title: String, rows: List<MoveResult>, onClick: ((MoveResult) -> Unit)?) {
    if (rows.isEmpty()) return
    item(key = title) { SectionTitle("$title (${rows.size})") }
    items(rows, key = { title + it.novelId }, contentType = { "row" }) { r ->
        GroupCard { ListRow(r.title, subtitle = resultText(r), onClick = onClick?.let { { it(r) } }) }
    }
}

internal fun resultText(r: MoveResult): String? = when (r.end) {
    End.MOVED -> "${r.siteName}, ${chaptersText(r.chapters)}"
    End.FEWER_CHAPTERS -> "${r.siteName} has only ${chaptersText(r.chapters)}"
    End.NOT_SURE -> "Maybe on ${r.siteName}, but it could be another novel"
    End.NOT_FOUND, End.STAYS -> null
    End.BUSY -> "You were reading or saving it. Start again later"
    End.NO_ANSWER -> "No site answered. Start again to try once more"
    End.FAILED -> "Could not be moved. Nothing was changed"
}

@Composable
internal fun ColumnScope.SourcePicks(sources: List<Pair<String, String>>, picked: Set<String>, onPick: (String, Boolean) -> Unit, onDone: () -> Unit) {
    LazyColumn(modifier = Modifier.weight(1f, fill = false).padding(horizontal = Dimens.Page)) {
        items(sources, key = { it.first }) { (id, name) -> SwitchRow(name, id in picked, { onPick(id, it) }) }
    }
    MainButton("Done", onDone, Modifier.fillMaxWidth().padding(horizontal = Dimens.Page, vertical = 12.dp))
}
