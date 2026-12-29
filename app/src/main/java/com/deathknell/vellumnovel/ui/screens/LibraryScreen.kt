package com.deathknell.vellumnovel.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.content.ContentScanState
import com.deathknell.vellumnovel.data.engine.TitleChanges
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.LibraryContentView
import com.deathknell.vellumnovel.data.local.LibraryLayoutMode
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.Shelves
import com.deathknell.vellumnovel.data.local.shelfName
import com.deathknell.vellumnovel.data.local.wasOpened
import com.deathknell.vellumnovel.data.migration.BulkImportState
import com.deathknell.vellumnovel.data.repository.DownloadProgress
import com.deathknell.vellumnovel.data.sources.SourceNames
import com.deathknell.vellumnovel.ui.components.ConfirmDialog
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.EmptyStatePanel
import com.deathknell.vellumnovel.ui.components.LocalContentLook
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.NovelCover
import com.deathknell.vellumnovel.ui.components.NsfwTag
import com.deathknell.vellumnovel.ui.components.Pill
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.SourceBrowserDialog
import com.deathknell.vellumnovel.ui.components.TabHeader
import com.deathknell.vellumnovel.ui.components.VellumSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

/** Actions that ask first, with the books they are about. */
private data class PendingStep(val kind: Kind, val books: List<NovelEntity>) {
    enum class Kind { NOT_STARTED, REMOVE }
}

@Composable
fun LibraryScreen(
    container: AppContainer,
    onOpenNovel: (String) -> Unit,
    onResumeReading: (String, Int) -> Unit,
    onGoDiscover: () -> Unit,
    onOpenImportHub: () -> Unit,
    onMessage: (String) -> Unit,
    onOpenSorting: (() -> Unit)? = null
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val libraryFlow = remember(container) { container.database.novelDao().observeLibrary() }
    val shelvesFlow = remember(container) { container.database.categoryDao().observeAll() }
    // Null until the first answer, so an empty library is never shown for a moment by mistake.
    val loadedBooks by libraryFlow.collectAsStateWithLifecycle(initialValue = null)
    val categories by shelvesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val prefs by container.preferencesStore.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferences())
    val ratings by container.contentRatings.ratings.collectAsStateWithLifecycle()
    val sorting by container.contentRatings.scan.collectAsStateWithLifecycle()
    val importState by container.bulkImportCoordinator.state.collectAsStateWithLifecycle()
    val newTitles by TitleChanges.toShow.collectAsStateWithLifecycle()
    val downloads by container.libraryRepository.downloads.collectAsStateWithLifecycle()

    var search by rememberSaveable { mutableStateOf("") }
    var selectedIds by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var sortNoticeClosed by rememberSaveable { mutableStateOf(false) }
    var showFilters by remember { mutableStateOf(false) }
    var showShelves by remember { mutableStateOf(false) }
    var menuBookId by remember { mutableStateOf<String?>(null) }
    var moving by remember { mutableStateOf<List<String>>(emptyList()) }
    var showMore by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<PendingStep?>(null) }
    var siteCheck by remember { mutableStateOf<DownloadProgress?>(null) }

    val library = loadedBooks
    if (library == null || !prefs.isLoaded) {
        Box(Modifier.fillMaxSize()) { TabHeader("Library") }
        return
    }

    val choices = remember(prefs.libraryChoices) { LibraryChoices.decode(prefs.libraryChoices) }
    val view = prefs.content.libraryView
    var worked by remember { mutableStateOf<LibraryPage?>(null) }
    LaunchedEffect(library, ratings, categories, view, choices, search) {
        worked = withContext(Dispatchers.Default) {
            buildLibraryPage(library, { ratings[it]?.effective ?: ContentRating.UNCHECKED }, categories, view, choices, search)
        }
    }
    val page = worked
    if (page == null) {
        Box(Modifier.fillMaxSize()) { TabHeader("Library") }
        return
    }
    val nsfwIds = LocalContentLook.current.nsfwIds
    val columns = when (prefs.libraryLayout) {
        LibraryLayoutMode.LIST -> 1
        LibraryLayoutMode.BENTO -> 2
        else -> 3
    }
    val searchingOrFiltering = search.isNotBlank() || choices.filterCount > 0
    val onAllShelf = page.shelves.none { it.id == choices.shelf } || choices.shelf == LibraryChoices.ALL_SHELVES
    val continueWith = remember(library, nsfwIds, prefs.content.hideNsfwInRecent, view, searchingOrFiltering) {
        if (searchingOrFiltering) null
        else continueReading(library, nsfwIds, prefs.content.hideNsfwInRecent || view == LibraryContentView.SAFE)
    }

    fun choose(next: LibraryChoices) {
        scope.launch { container.preferencesStore.updateLibraryChoices(next.encode()) }
    }
    fun stopSelecting() {
        selecting = false
        selectedIds = emptyList()
    }
    fun toggle(id: String) {
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
        if (selectedIds.isEmpty()) selecting = false
    }
    fun selectedBooks() = selectedIds.toHashSet().let { ids -> library.filter { it.id in ids } }

    fun rate(ids: List<String>, rating: ContentRating) = scope.launch {
        container.contentRatings.setUserChoice(ids, rating)
        onMessage("${booksText(ids.size)} marked as ${if (rating == ContentRating.NSFW) "NSFW" else "not NSFW"}")
    }
    fun finish(books: List<NovelEntity>) = scope.launch {
        for (book in books) container.database.chapterDao().markAll(book.id, true)
        books.map { it.id }.chunked(500).forEach { container.database.novelDao().moveNovelsToCategory(it, Shelves.FINISHED) }
        onMessage(if (books.size == 1) "Marked as finished" else "${booksText(books.size)} marked as finished")
    }
    fun startOver(books: List<NovelEntity>) = scope.launch {
        for (book in books) {
            container.database.novelDao().updateReadProgress(book.id, 0, 0, 0L)
            container.database.chapterDao().markAll(book.id, false)
        }
        books.map { it.id }.chunked(500).forEach { container.database.novelDao().moveNovelsToCategory(it, Shelves.PLAN_TO_READ) }
        onMessage(if (books.size == 1) "Marked as not started" else "${booksText(books.size)} marked as not started")
    }
    fun askOrStartOver(books: List<NovelEntity>) {
        if (books.any { it.wasOpened || it.categoryId == Shelves.FINISHED }) pending = PendingStep(PendingStep.Kind.NOT_STARTED, books) else startOver(books)
    }
    fun remove(books: List<NovelEntity>) = scope.launch {
        books.map { it.id }.chunked(500).forEach { container.database.novelDao().removeFromLibrary(it) }
        onMessage("${booksText(books.size)} removed from the library")
    }
    fun saveOffline(books: List<NovelEntity>) {
        val online = books.filter(::canSaveOffline)
        online.forEach { container.libraryRepository.startDownload(container.appScope, it.id, prefs.autoFixConfig) }
        onMessage(if (online.isEmpty()) "Those books are already on this phone" else "Saving ${booksText(online.size)} for offline reading")
    }

    BackHandler(enabled = selecting || search.isNotEmpty()) { if (selecting) stopSelecting() else search = "" }

    val gridState = rememberLazyGridState()
    val title = remember { CollapsingTitle() }
    // A new order or shelf starts at its top. Without this the list would stay with the book that was on top.
    var shownFor by rememberSaveable { mutableStateOf("") }
    val showing = "${view.name};${choices.encode()};$columns"
    LaunchedEffect(showing) {
        if (shownFor.isNotEmpty() && shownFor != showing) gridState.scrollToItem(0)
        shownFor = showing
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .statusBarsPadding()
            .nestedScroll(title)
    ) {
        if (selecting) {
            SelectionHeader(
                count = selectedIds.size,
                allSelected = page.books.isNotEmpty() && selectedIds.toHashSet().let { ids -> page.books.all { it.id in ids } },
                onSelectAll = { all -> selectedIds = if (all) (selectedIds + page.books.map { it.id }).distinct() else emptyList() },
                onClose = ::stopSelecting
            )
        } else {
            Box(modifier = Modifier.collapsing(title)) {
                TabHeader("Library") {
                    TextButton(onClick = onOpenImportHub, modifier = Modifier.heightIn(min = Dimens.Touch)) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add books")
                    }
                }
            }
        }

        if (library.isEmpty()) {
            Column(modifier = Modifier.fillMaxSize()) {
                Column(modifier = Modifier.padding(horizontal = Dimens.Page)) { ImportCard(importState, container, onOpenImportHub) }
                EmptyStatePanel(
                    icon = Icons.AutoMirrored.Rounded.MenuBook,
                    title = "Your library is empty",
                    subtitle = "Add the books that are already on this phone, or find new ones online.",
                    action = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            MainButton("Add books", onClick = onOpenImportHub, icon = Icons.Rounded.Add)
                            TextButton(onClick = onGoDiscover, modifier = Modifier.heightIn(min = Dimens.Touch)) { Text("Find novels online") }
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
            return@Column
        }

        SearchRow(
            text = search,
            onText = { search = it },
            hint = "Search ${booksText(library.size)}",
            filterCount = choices.filterCount,
            onOpenFilters = { showFilters = true }
        )

        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = gridState,
            contentPadding = PaddingValues(start = Dimens.Page, end = Dimens.Page, top = 6.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(if (columns == 1) 0.dp else 16.dp),
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            // The cover view already has space between its lines.
            fun wide(key: String, visible: Boolean = true, content: @Composable () -> Unit) = fullWidth(key, if (columns == 1) 12.dp else 0.dp, visible, content)

            wide("import", importState.isActive || importState.summaryMessage != null) {
                ImportCard(importState, container, onOpenImportHub)
            }
            val download = downloads.values.firstOrNull { it.isActive } ?: downloads.values.firstOrNull { it.error != null }
            wide("download", download != null) {
                download?.let {
                    DownloadCard(
                        download = it,
                        bookTitle = library.firstOrNull { b -> b.id == it.novelId }?.title ?: "a novel",
                        waiting = downloads.values.count { d -> d.isActive } - 1,
                        onStop = { container.libraryRepository.cancelDownload(it.novelId) },
                        onRetry = { container.libraryRepository.startDownload(container.appScope, it.novelId, prefs.autoFixConfig) },
                        onSiteCheck = { siteCheck = it },
                        onDismiss = { container.libraryRepository.dismissDownloadBanner(it.novelId) }
                    )
                }
            }
            wide("continue", continueWith != null && !selecting) {
                continueWith?.let { ContinueCard(it) { onResumeReading(it.id, it.lastReadChapterIndex) } }
            }
            wide("titles", newTitles.isNotEmpty() && !selecting) {
                Notice(
                    title = if (newTitles.size == 1) "1 title was tidied" else "%,d titles were tidied".format(Locale.US, newTitles.size),
                    text = "Website names were taken off. \"${newTitles.first().before}\" is now \"${newTitles.first().after}\".",
                    actionLabel = "Put them back",
                    onAction = {
                        scope.launch {
                            val count = TitleChanges.putBack(context, container.database)
                            onMessage(if (count == 1) "1 title put back" else "$count titles put back")
                        }
                    },
                    onDismiss = { scope.launch { TitleChanges.markSeen(context) } }
                )
            }
            wide("views") {
                ViewSwitch(view, page.viewCounts) { next ->
                    scope.launch { container.preferencesStore.updateContent { it.copy(libraryView = next) } }
                }
            }
            wide("sorting", !selecting && (sorting.running || (!sortNoticeClosed && page.unchecked + page.unsure > 0))) {
                SortingNotice(
                    scan = sorting,
                    unchecked = page.unchecked,
                    unsure = page.unsure,
                    onSort = { container.contentRatings.startScan() },
                    onStop = { container.contentRatings.cancelScan() },
                    onReview = onOpenSorting,
                    onClose = { sortNoticeClosed = true }
                )
            }
            wide("shelves") {
                ShelfPills(page.shelves, if (onAllShelf) LibraryChoices.ALL_SHELVES else choices.shelf) { choose(choices.copy(shelf = it)) }
            }
            wide("filters", choices.filterCount > 0) {
                ActiveFilters(choices, page.books.size) { choose(choices.withoutFilters()) }
            }
            if (page.books.isEmpty()) {
                wide("nothing") {
                    NothingHere(
                        search = search.trim(),
                        shelf = page.shelves.firstOrNull { it.id == choices.shelf && !onAllShelf }?.name,
                        view = view,
                        filtered = choices.filterCount > 0,
                        unsorted = page.unchecked > 0,
                        onShowAll = {
                            search = ""
                            choose(choices.withoutFilters().copy(shelf = LibraryChoices.ALL_SHELVES))
                            scope.launch { container.preferencesStore.updateContent { it.copy(libraryView = LibraryContentView.ALL) } }
                        }
                    )
                }
            }
            items(page.books, key = { it.id }, contentType = { if (columns == 1) "row" else "cover" }) { book ->
                val selected = selecting && book.id in selectedIds
                val onClick = { if (selecting) toggle(book.id) else onOpenNovel(book.id) }
                val onLongClick = {
                    selecting = true
                    if (book.id !in selectedIds) selectedIds = selectedIds + book.id
                }
                if (columns == 1) {
                    BookRow(
                        book = book,
                        showTag = view == LibraryContentView.ALL,
                        showAuthor = choices.sort == LibrarySort.AUTHOR,
                        selecting = selecting,
                        selected = selected,
                        onClick = onClick,
                        onLongClick = onLongClick,
                        onMenu = { menuBookId = book.id }
                    )
                } else {
                    BookCover(
                        book = book,
                        showTag = view == LibraryContentView.ALL,
                        withMenu = columns == 2,
                        selecting = selecting,
                        selected = selected,
                        onClick = onClick,
                        onLongClick = onLongClick,
                        onMenu = { menuBookId = book.id }
                    )
                }
            }
        }

        if (selecting) {
            SelectionBar(
                onMove = { moving = selectedIds },
                onNsfw = { rate(selectedIds, ContentRating.NSFW); stopSelecting() },
                onNotNsfw = { rate(selectedIds, ContentRating.SAFE); stopSelecting() },
                onFinished = { finish(selectedBooks()); stopSelecting() },
                onMore = { showMore = true }
            )
        }
    }

    if (showFilters) {
        VellumSheet("Sort and filter", onDismiss = { showFilters = false }) {
            FilterSheetBody(
                choices = choices,
                layout = prefs.libraryLayout,
                sites = page.sites,
                hasNeedsFile = page.hasNeedsFile,
                allOffline = page.allOffline,
                onChange = ::choose,
                onLayout = { scope.launch { container.preferencesStore.updateLibraryLayout(it) } },
                onEditShelves = { showFilters = false; showShelves = true }
            )
        }
    }

    library.firstOrNull { it.id == menuBookId }?.let { book ->
        val close = { menuBookId = null }
        VellumSheet(book.title, onDismiss = close) {
            BookMenuBody(
                book = book,
                isNsfw = book.id in nsfwIds,
                onRead = { close(); onResumeReading(book.id, book.lastReadChapterIndex) },
                onOpen = { close(); onOpenNovel(book.id) },
                onMove = { close(); moving = listOf(book.id) },
                onFinished = { close(); finish(listOf(book)) },
                onNotStarted = { close(); askOrStartOver(listOf(book)) },
                onRate = { close(); rate(listOf(book.id), it) },
                onSaveOffline = { close(); saveOffline(listOf(book)) },
                onSelect = { close(); selecting = true; selectedIds = listOf(book.id) },
                onRemove = { close(); pending = PendingStep(PendingStep.Kind.REMOVE, listOf(book)) }
            )
        }
    }

    if (showMore) {
        VellumSheet("${selectedIds.size} selected", onDismiss = { showMore = false }) {
            SelectionMoreBody(
                canSaveOffline = selectedBooks().any(::canSaveOffline),
                onNotStarted = { showMore = false; askOrStartOver(selectedBooks()); if (pending == null) stopSelecting() },
                onSaveOffline = { showMore = false; saveOffline(selectedBooks()); stopSelecting() },
                onRemove = { showMore = false; pending = PendingStep(PendingStep.Kind.REMOVE, selectedBooks()) }
            )
        }
    }

    if (moving.isNotEmpty()) {
        MoveToShelfSheet(
            shelves = categories,
            currentShelf = moving.singleOrNull()?.let { id -> library.firstOrNull { it.id == id }?.categoryId },
            title = if (moving.size == 1) "Move to a shelf" else "Move ${booksText(moving.size)}",
            onNewShelf = { name -> container.database.categoryDao().insert(newShelf(name, categories)) },
            onPick = { shelfId, name ->
                val ids = moving
                moving = emptyList()
                stopSelecting()
                scope.launch {
                    ids.chunked(500).forEach { container.database.novelDao().moveNovelsToCategory(it, shelfId) }
                    onMessage("Moved to $name")
                }
            },
            onDismiss = { moving = emptyList() }
        )
    }

    if (showShelves) {
        EditShelvesSheet(
            shelves = categories,
            counts = remember(library) { library.groupingBy { it.categoryId }.eachCount() },
            onAdd = { name -> scope.launch { container.database.categoryDao().insert(newShelf(name, categories)) } },
            onRename = { shelf, name -> scope.launch { container.database.categoryDao().update(shelf.copy(name = name)) } },
            onDelete = { shelf ->
                scope.launch {
                    val (opened, untouched) = library.filter { it.categoryId == shelf.id }.partition { it.wasOpened }
                    opened.map { it.id }.chunked(500).forEach { container.database.novelDao().moveNovelsToCategory(it, Shelves.READING) }
                    untouched.map { it.id }.chunked(500).forEach { container.database.novelDao().moveNovelsToCategory(it, Shelves.PLAN_TO_READ) }
                    container.database.novelDao().reassignCategory(shelf.id, Shelves.PLAN_TO_READ)
                    container.database.categoryDao().delete(shelf)
                    onMessage("${shelf.shelfName} deleted")
                }
            },
            onDismiss = { showShelves = false }
        )
    }

    pending?.let { step ->
        val one = step.books.singleOrNull()
        val confirm = { action: (List<NovelEntity>) -> Unit ->
            pending = null
            stopSelecting()
            action(step.books)
        }
        when (step.kind) {
            PendingStep.Kind.REMOVE -> ConfirmDialog(
                title = if (one != null) "Remove this book?" else "Remove ${booksText(step.books.size)}?",
                text = (if (one != null) "\"${one.title}\" leaves" else "They leave") +
                    " your library. The files on your phone stay, and so do your place, bookmarks and notes if you add " +
                    (if (one != null) "it" else "them") + " again.",
                confirmLabel = "Remove",
                onConfirm = { confirm { remove(it) } },
                onDismiss = { pending = null },
                danger = true
            )
            PendingStep.Kind.NOT_STARTED -> ConfirmDialog(
                title = if (one != null) "Start this book over?" else "Start ${booksText(step.books.size)} over?",
                text = "Your place and the read marks go. Bookmarks, highlights and notes stay.",
                confirmLabel = "Start over",
                onConfirm = { confirm { startOver(it) } },
                onDismiss = { pending = null },
                danger = true
            )
        }
    }

    siteCheck?.let { check ->
        SourceBrowserDialog(
            url = check.browserCheckUrl.orEmpty(),
            sourceName = check.browserCheckSource ?: "the site",
            onRetry = {
                siteCheck = null
                container.libraryRepository.startDownload(container.appScope, check.novelId, prefs.autoFixConfig)
            },
            onDismiss = { siteCheck = null }
        )
    }
}

internal fun canSaveOffline(book: NovelEntity) = !SourceNames.isOnPhone(book.sourceId) &&
    !SourceNames.isRetired(book.sourceId) && !isSavedOffline(book)

private fun LazyGridScope.fullWidth(key: String, below: Dp, visible: Boolean = true, content: @Composable () -> Unit) {
    if (visible) item(key = key, span = { GridItemSpan(maxLineSpan) }, contentType = key) {
        Box(modifier = Modifier.padding(bottom = below)) { content() }
    }
}

/** Slides the page title away while the list scrolls down and back at the first move up. */
private class CollapsingTitle : NestedScrollConnection {
    var height by mutableIntStateOf(0)
    var offset by mutableFloatStateOf(0f)

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        val before = offset
        offset = (before + available.y).coerceIn(-height.toFloat(), 0f)
        return Offset(0f, offset - before)
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        val target = if (offset < -height / 2f) -height.toFloat() else 0f
        if (offset != target) animate(offset, target) { value, _ -> offset = value }
        return Velocity.Zero
    }
}

private fun Modifier.collapsing(title: CollapsingTitle): Modifier = clipToBounds().layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    title.height = placeable.height
    val shift = title.offset.roundToInt()
    layout(placeable.width, (placeable.height + shift).coerceAtLeast(0)) { placeable.place(0, shift) }
}

@Composable
private fun SearchRow(text: String, onText: (String) -> Unit, hint: String, filterCount: Int, onOpenFilters: () -> Unit) {
    val focus = LocalFocusManager.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = Dimens.Page, end = 10.dp, top = 4.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = CircleShape,
            modifier = Modifier.weight(1f).height(Dimens.Touch)
        ) {
            Row(modifier = Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                BasicTextField(
                    value = text,
                    onValueChange = onText,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    modifier = Modifier.weight(1f).semantics { contentDescription = "Search your library" },
                    decorationBox = { field ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (text.isEmpty()) {
                                Text(
                                    hint,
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
                if (text.isNotEmpty()) {
                    IconButton(onClick = { onText("") }) { Icon(Icons.Rounded.Close, contentDescription = "Clear the search") }
                } else {
                    Spacer(Modifier.width(16.dp))
                }
            }
        }
        Spacer(Modifier.width(4.dp))
        IconButton(onClick = onOpenFilters) {
            BadgedBox(badge = { if (filterCount > 0) Badge { Text("$filterCount") } }) {
                Icon(Icons.Rounded.Tune, contentDescription = if (filterCount > 0) "Sort and filter, $filterCount on" else "Sort and filter")
            }
        }
    }
}

/** Like the kit's Segments, with the number of books under each name. */
@Composable
private fun ViewSwitch(selected: LibraryContentView, counts: Map<LibraryContentView, Int>, onSelect: (LibraryContentView) -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(Dimens.CardRadius),
        modifier = Modifier.fillMaxWidth().height(60.dp)
    ) {
        Row(modifier = Modifier.padding(4.dp)) {
            LibraryContentView.entries.forEach { view ->
                val on = view == selected
                Column(
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(14.dp))
                        .then(if (on) Modifier.background(MaterialTheme.colorScheme.secondaryContainer) else Modifier)
                        .selectable(selected = on, role = Role.Tab) { onSelect(view) }
                ) {
                    val color = if (on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                    Text(view.displayName, style = MaterialTheme.typography.labelLarge, color = color, maxLines = 1, softWrap = false)
                    Text("%,d".format(Locale.US, counts[view] ?: 0), style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun SortingNotice(
    scan: ContentScanState,
    unchecked: Int,
    unsure: Int,
    onSort: () -> Unit,
    onStop: () -> Unit,
    onReview: (() -> Unit)?,
    onClose: () -> Unit
) {
    when {
        scan.running -> WorkCard(
            title = "Sorting your books",
            text = "${scan.done} of ${scan.total}",
            done = scan.done,
            total = scan.total,
            actionLabel = "Stop",
            onAction = onStop
        )
        unchecked > 0 -> Notice(
            title = "Keep NSFW books apart",
            text = (if (unchecked == 1) "1 book is" else "%,d books are".format(Locale.US, unchecked)) +
                " not sorted yet. The app looks at titles, tags and a little of the text. Nothing leaves this phone.",
            actionLabel = "Sort my books",
            onAction = onSort,
            onDismiss = onClose
        )
        else -> Notice(
            title = if (unsure == 1) "1 book needs a look" else "$unsure books need a look",
            text = "The app could not tell if ${if (unsure == 1) "it is" else "they are"} NSFW. You decide.",
            actionLabel = if (onReview != null) "Look at ${if (unsure == 1) "it" else "them"}" else null,
            onAction = { onReview?.invoke() },
            onDismiss = onClose
        )
    }
}

/** Something that is running, with a bar, a real count and a way to stop it. */
@Composable
private fun WorkCard(title: String, text: String, done: Int, total: Int, actionLabel: String, onAction: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(Dimens.CardRadius),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(onClick = onAction, modifier = Modifier.heightIn(min = Dimens.Touch)) { Text(actionLabel) }
            }
            Spacer(Modifier.height(8.dp))
            ProgressLine(if (total > 0) done.toFloat() / total else 0f, Modifier.padding(end = 10.dp), height = 6.dp)
        }
    }
}

@Composable
internal fun ProgressLine(fraction: Float, modifier: Modifier = Modifier, height: Dp = 4.dp) {
    LinearProgressIndicator(
        progress = { fraction.coerceIn(0f, 1f) },
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        gapSize = 0.dp,
        drawStopIndicator = {},
        modifier = modifier.fillMaxWidth().height(height).clip(CircleShape)
    )
}

@Composable
private fun ImportCard(state: BulkImportState, container: AppContainer, onDetails: () -> Unit) {
    val summary = state.summaryMessage
    when {
        state.isActive -> WorkCard(
            title = "Adding books",
            text = if (state.totalFiles > 0) "${state.processedFiles} of ${state.totalFiles}" else state.currentFileName,
            done = state.processedFiles,
            total = state.totalFiles,
            actionLabel = "Stop",
            onAction = { container.bulkImportCoordinator.cancelImport() }
        )
        summary != null -> Notice(
            text = summary,
            isError = state.failedCount > 0 && state.importedCount == 0,
            actionLabel = if (state.failures.isNotEmpty()) "See which" else null,
            onAction = onDetails,
            onDismiss = { container.bulkImportCoordinator.dismissBanner() }
        )
    }
}

@Composable
private fun DownloadCard(
    download: DownloadProgress,
    bookTitle: String,
    waiting: Int,
    onStop: () -> Unit,
    onRetry: () -> Unit,
    onSiteCheck: () -> Unit,
    onDismiss: () -> Unit
) {
    when {
        download.isActive -> WorkCard(
            title = "Saving for offline reading",
            text = bookTitle + if (waiting > 0) " and ${booksText(waiting)} more" else "",
            done = download.completed,
            total = download.total,
            actionLabel = "Stop",
            onAction = onStop
        )
        download.browserCheckUrl != null -> Notice(
            title = "The site wants a check",
            text = "${download.browserCheckSource ?: "The site"} asks if you are a person. Do the check, then saving \"$bookTitle\" goes on.",
            actionLabel = "Open the check",
            onAction = onSiteCheck,
            onDismiss = onDismiss
        )
        else -> Notice(
            title = "Saving stopped",
            text = "\"$bookTitle\" is not fully saved." +
                (if (download.completed > 0) " ${chaptersText(download.completed)} came in." else "") + " Check your connection and try again.",
            actionLabel = "Try again",
            onAction = onRetry,
            onDismiss = onDismiss
        )
    }
}

@Composable
private fun ShelfPills(shelves: List<ShelfPill>, selected: Long, onSelect: (Long) -> Unit) {
    // Runs to both edges of the screen, past the page margin, so it is clear that it scrolls.
    LazyRow(
        contentPadding = PaddingValues(horizontal = Dimens.Page),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.layout { measurable, constraints ->
            val margin = Dimens.Page.roundToPx()
            val width = constraints.maxWidth + margin * 2
            val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
            layout(constraints.maxWidth, placeable.height) { placeable.place(-margin, 0) }
        }
    ) {
        items(shelves, key = { it.id }) { shelf ->
            // The number of all books already stands right above.
            val all = shelf.id == LibraryChoices.ALL_SHELVES
            Pill(if (all) "All shelves" else shelf.name, selected = shelf.id == selected, onClick = { onSelect(shelf.id) }, count = if (all) null else shelf.count)
        }
    }
}

@Composable
private fun ActiveFilters(choices: LibraryChoices, count: Int, onClear: () -> Unit) {
    val names = buildList {
        if (choices.notStarted) add("not started")
        if (choices.offlineOnly) add("saved offline")
        if (choices.needsFile) add("needs a file")
        if (choices.site.isNotEmpty()) add(SourceNames.of(choices.site))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Only ${names.joinToString(" and ")}: ${booksText(count)}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onClear, modifier = Modifier.heightIn(min = Dimens.Touch)) { Text("Clear") }
    }
}

@Composable
private fun ContinueCard(book: NovelEntity, onRead: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(Dimens.CardRadius),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Dimens.CardRadius)).clickable(onClickLabel = "Continue reading", onClick = onRead)
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            NovelCover(book, modifier = Modifier.width(52.dp).height(78.dp), cornerRadius = 10.dp, compactThumbnail = true)
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("Continue reading", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(factsLine(book), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                ProgressLine(book.progressFraction, Modifier.padding(top = 3.dp))
            }
            Spacer(Modifier.width(12.dp))
            Surface(color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary, shape = CircleShape, modifier = Modifier.size(44.dp)) {
                Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(26.dp)) }
            }
        }
    }
}

@Composable
private fun BookRow(
    book: NovelEntity,
    showTag: Boolean,
    showAuthor: Boolean,
    selecting: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMenu: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .then(if (selected) Modifier.background(MaterialTheme.colorScheme.secondaryContainer) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Select")
            .padding(vertical = 10.dp, horizontal = if (selecting) 8.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        NovelCover(book, modifier = Modifier.width(68.dp).height(102.dp), cornerRadius = 10.dp, compactThumbnail = true)
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                book.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (showAuthor) QuietLine(authorOf(book) ?: "Author not known")
            QuietLine(factsLine(book))
            if (showsProgress(book)) ProgressLine(book.progressFraction, Modifier.padding(top = 2.dp, end = 8.dp))
            val isNsfw = showTag && book.id in LocalContentLook.current.nsfwIds
            val online = !SourceNames.isOnPhone(book.sourceId)
            if (isNsfw || online) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isNsfw) NsfwTag(book.id)
                    if (online) QuietLine(SourceNames.of(book.sourceId))
                }
            }
        }
        if (selecting) {
            SelectMark(selected, Modifier.padding(horizontal = 12.dp))
        } else {
            IconButton(onClick = onMenu) {
                Icon(Icons.Rounded.MoreVert, contentDescription = "Menu for ${book.title}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun QuietLine(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun SelectMark(selected: Boolean, modifier: Modifier = Modifier) {
    Icon(
        if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
        contentDescription = if (selected) "Selected" else "Not selected",
        tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.size(26.dp)
    )
}

@Composable
private fun BookCover(
    book: NovelEntity,
    showTag: Boolean,
    withMenu: Boolean,
    selecting: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMenu: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .then(if (selected) Modifier.background(MaterialTheme.colorScheme.secondaryContainer) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Select")
    ) {
        Box {
            NovelCover(book, modifier = Modifier.fillMaxWidth().aspectRatio(0.67f), cornerRadius = 14.dp, compactThumbnail = true)
            if (showTag && book.id in LocalContentLook.current.nsfwIds) {
                Surface(color = MaterialTheme.colorScheme.background, shape = RoundedCornerShape(8.dp), modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
                    NsfwTag(book.id)
                }
            }
            if (selecting) {
                Surface(color = MaterialTheme.colorScheme.background, shape = CircleShape, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                    SelectMark(selected, Modifier.padding(2.dp))
                }
            }
        }
        Row(verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f).padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    book.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    shortFactsLine(book),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (showsProgress(book)) ProgressLine(book.progressFraction)
            }
            if (withMenu && !selecting) {
                IconButton(onClick = onMenu, modifier = Modifier.width(40.dp)) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Menu for ${book.title}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun NothingHere(
    search: String,
    shelf: String?,
    view: LibraryContentView,
    filtered: Boolean,
    unsorted: Boolean,
    onShowAll: () -> Unit
) {
    val place = shelf ?: if (view == LibraryContentView.ALL) "your library" else view.displayName
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(Icons.Rounded.SearchOff, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(36.dp))
        Text(
            if (search.isNotEmpty()) "Nothing found for \"$search\"" else "No books here",
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center
        )
        Text(
            when {
                search.isNotEmpty() && shelf == null && view == LibraryContentView.ALL -> "Check the spelling, or look for it in Discover."
                search.isNotEmpty() -> "Only $place was searched."
                filtered -> "No book in $place fits your filters."
                view != LibraryContentView.ALL && unsorted -> "Some books are not sorted yet, so they only show under All."
                else -> "Books you move to $place show up here."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(4.dp))
        SecondButton("Show all books", onClick = onShowAll)
    }
}

@Composable
private fun SelectionHeader(count: Int, allSelected: Boolean, onSelectAll: (Boolean) -> Unit, onClose: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 12.dp, bottom = 8.dp).heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, contentDescription = "Stop selecting") }
        Spacer(Modifier.width(4.dp))
        Text("$count selected", style = MaterialTheme.typography.headlineMedium, maxLines = 1, modifier = Modifier.weight(1f).semantics { heading() })
        TextButton(onClick = { onSelectAll(!allSelected) }, modifier = Modifier.heightIn(min = Dimens.Touch)) {
            Text(if (allSelected) "Select none" else "Select all")
        }
    }
}

@Composable
private fun SelectionBar(onMove: () -> Unit, onNsfw: () -> Unit, onNotNsfw: () -> Unit, onFinished: () -> Unit, onMore: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
            BarAction("Move", Icons.AutoMirrored.Rounded.DriveFileMove, onMove, Modifier.weight(1f))
            BarAction("NSFW", Icons.Rounded.VisibilityOff, onNsfw, Modifier.weight(1f))
            BarAction("Not NSFW", Icons.Rounded.Visibility, onNotNsfw, Modifier.weight(1f))
            BarAction("Finished", Icons.Rounded.TaskAlt, onFinished, Modifier.weight(1f))
            BarAction("More", Icons.Rounded.MoreHoriz, onMore, Modifier.weight(1f))
        }
    }
}

@Composable
private fun BarAction(label: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 60.dp)
            .padding(vertical = 8.dp)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
        Text(label, style = MaterialTheme.typography.labelMedium.copy(letterSpacing = MaterialTheme.typography.bodyMedium.letterSpacing), maxLines = 1, softWrap = false)
    }
}
