package com.deathknell.vellumnovel.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.Tune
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.content.ContentScanState
import com.deathknell.vellumnovel.data.engine.TitleChanges
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.migration.MoveScope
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
import com.deathknell.vellumnovel.ui.components.SectionSwitch
import com.deathknell.vellumnovel.ui.components.VellumSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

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
    onOpenSorting: (() -> Unit)? = null,
    onOpenKinds: () -> Unit = {},
    onChangeSource: () -> Unit = {}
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
    val kinds by container.nsfwKinds.kinds.collectAsStateWithLifecycle()
    val kindsOf by container.nsfwKinds.inside.collectAsStateWithLifecycle()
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
    var sortingInto by remember { mutableStateOf<List<String>>(emptyList()) }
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
    LaunchedEffect(library, ratings, categories, view, choices, search, kinds, kindsOf) {
        worked = withContext(Dispatchers.Default) {
            buildLibraryPage(library, { ratings[it]?.effective ?: ContentRating.UNCHECKED }, categories, view, choices, search, kinds) { kindsOf[it].orEmpty() }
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

    // The card on top already shows that book, so the list goes on with the next one.
    val listed = remember(page.books, continueWith, onAllShelf, choices.sort, selecting) {
        val top = continueWith?.id
        if (top == null || selecting || !onAllShelf || choices.sort != LibrarySort.LAST_READ) page.books
        else page.books.filter { it.id != top }
    }

    fun choose(next: LibraryChoices) {
        scope.launch { container.preferencesStore.updateLibraryChoices(next.encode()) }
    }
    /** Leaving NSFW never brings back books the reader keeps out of sight. */
    fun showNsfw(on: Boolean) {
        scope.launch {
            container.preferencesStore.updateContent {
                it.copy(libraryView = if (on) LibraryContentView.NSFW else if (it.libraryView == LibraryContentView.SAFE) LibraryContentView.SAFE else LibraryContentView.ALL)
            }
        }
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
        onMessage(if (rating == ContentRating.NSFW) "${booksText(ids.size)} marked as 18+" else "18+ tag taken off ${booksText(ids.size)}")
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
    ) {
        if (selecting) {
            SelectionHeader(
                count = selectedIds.size,
                allSelected = page.books.isNotEmpty() && selectedIds.toHashSet().let { ids -> page.books.all { it.id in ids } },
                onSelectAll = { all -> selectedIds = if (all) (selectedIds + page.books.map { it.id }).distinct() else emptyList() },
                onClose = ::stopSelecting
            )
        }

        if (library.isEmpty()) {
            Column(modifier = Modifier.fillMaxSize()) {
                TabHeader("Novels")
                SectionSwitch(browsing = false, onMine = {}, onBrowse = onGoDiscover)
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

        if (!selecting) SearchBar(
            text = search,
            onText = { search = it },
            hint = "Search ${booksText(library.size)}",
            filterCount = choices.filterCount,
            onAdd = onOpenImportHub,
            onOpenFilters = { showFilters = true }
        )
        if (!selecting) SectionSwitch(browsing = false, onMine = {}, onBrowse = onGoDiscover)

        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = gridState,
            contentPadding = PaddingValues(start = Side, end = Side, top = 4.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(if (columns == 1) 10.dp else 16.dp),
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            fun wide(key: String, visible: Boolean = true, content: @Composable () -> Unit) = fullWidth(key, visible, content)

            wide("pills") {
                LibraryPills(
                    page = page,
                    view = view,
                    shelf = if (onAllShelf) LibraryChoices.ALL_SHELVES else choices.shelf,
                    onAll = {
                        choose(choices.copy(shelf = LibraryChoices.ALL_SHELVES, kind = LibraryChoices.ALL_KINDS))
                        showNsfw(false)
                    },
                    onNsfw = { on ->
                        choose(choices.copy(kind = LibraryChoices.ALL_KINDS))
                        showNsfw(on)
                    },
                    onShelf = { choose(choices.copy(shelf = it)) }
                )
            }
            wide("kinds", view == LibraryContentView.NSFW && !(selecting && kinds.isEmpty())) {
                KindPills(
                    kinds = page.kinds,
                    kind = choices.kind,
                    onKind = { choose(choices.copy(kind = it)) },
                    onEdit = onOpenKinds
                )
            }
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
            wide("filters", choices.filterCount > 0) {
                ActiveFilters(choices, page.books.size) { choose(choices.withoutFilters()) }
            }
            if (page.books.isEmpty()) {
                wide("nothing") {
                    NothingHere(
                        search = search.trim(),
                        shelf = page.shelves.firstOrNull { it.id == choices.shelf && !onAllShelf }?.name ?: page.kinds.firstOrNull { it.id == choices.kind }?.name,
                        view = view,
                        filtered = choices.filterCount > 0,
                        unsorted = page.unchecked > 0,
                        onShowAll = {
                            search = ""
                            choose(choices.withoutFilters().copy(shelf = LibraryChoices.ALL_SHELVES, kind = LibraryChoices.ALL_KINDS))
                            showNsfw(false)
                        }
                    )
                }
            }
            items(listed, key = { it.id }, contentType = { if (columns == 1) "row" else "cover" }) { book ->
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
                        kinds = if (view == LibraryContentView.NSFW) kindNames(kinds, kindsOf[book.id].orEmpty()) else "",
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
                onKinds = { sortingInto = selectedIds },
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
                hideNsfw = view == LibraryContentView.SAFE,
                onHideNsfw = { on -> scope.launch { container.preferencesStore.updateContent { it.copy(libraryView = if (on) LibraryContentView.SAFE else LibraryContentView.ALL) } } },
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
                onKinds = { close(); sortingInto = listOf(book.id) },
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
                anyNsfw = selectedIds.any { it in nsfwIds },
                onChangeSource = {
                    showMore = false
                    if (container.bulkMover.state.value.running) onMessage("Other books are still moving")
                    else container.bulkMover.choose(MoveScope.Which.SELECTED, selectedIds.toSet())
                    stopSelecting()
                    onChangeSource()
                },
                onNotNsfw = { showMore = false; rate(selectedIds, ContentRating.SAFE); stopSelecting() },
                onNotStarted = { showMore = false; askOrStartOver(selectedBooks()); if (pending == null) stopSelecting() },
                onSaveOffline = { showMore = false; saveOffline(selectedBooks()); stopSelecting() },
                onRemove = { showMore = false; pending = PendingStep(PendingStep.Kind.REMOVE, selectedBooks()) },
                onDeleteFiles = { showMore = false; container.bookDeleter.look(selectedIds.toList()) }
            )
        }
    }

    if (sortingInto.isNotEmpty()) {
        KindPickerSheet(
            container = container,
            novelIds = sortingInto,
            onDismiss = { sortingInto = emptyList(); stopSelecting() }
        )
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

    val deleting by container.bookDeleter.state.collectAsStateWithLifecycle()
    DeleteFilesDialog(deleting, onYes = { stopSelecting(); container.bookDeleter.delete() }, onClose = container.bookDeleter::close)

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

/** Space beside the cards. A little less than on text pages, so titles get the room. */
private val Side = 16.dp

private fun LazyGridScope.fullWidth(key: String, visible: Boolean = true, content: @Composable () -> Unit) {
    if (visible) item(key = key, span = { GridItemSpan(maxLineSpan) }, contentType = key) { content() }
}

@Composable
private fun SearchBar(text: String, onText: (String) -> Unit, hint: String, filterCount: Int, onAdd: () -> Unit, onOpenFilters: () -> Unit) {
    val focus = LocalFocusManager.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = CircleShape,
        modifier = Modifier.fillMaxWidth().padding(start = Side, end = Side, top = 12.dp, bottom = 8.dp).height(54.dp)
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
                IconButton(onClick = onAdd) { Icon(Icons.Rounded.Add, contentDescription = "Add books", tint = MaterialTheme.colorScheme.primary) }
            }
            IconButton(onClick = onOpenFilters) {
                BadgedBox(badge = { if (filterCount > 0) Badge { Text("$filterCount") } }) {
                    Icon(Icons.Rounded.Tune, contentDescription = if (filterCount > 0) "Sort and filter, $filterCount on" else "Sort and filter")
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
        else -> Surface(
            onClick = { onReview?.invoke() },
            enabled = onReview != null,
            color = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(Dimens.CardRadius),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.padding(start = 16.dp, end = 4.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (unsure == 1) "Is 1 book NSFW? Have a look" else "Are $unsure books NSFW? Have a look",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.Close, contentDescription = "Not now", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
            }
        }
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
            text = "${download.browserCheckSource ?: "The site"} asks ${if (download.adultQuestion) "if you want to see adult works. Answer there" else "if you are a person. Do the check"}, then saving \"$bookTitle\" goes on.",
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

/** A row of pills that runs to both edges of the screen, past the page margin, so it is clear that it scrolls. */
@Composable
private fun PillRow(state: LazyListState = rememberLazyListState(), content: LazyListScope.() -> Unit) = LazyRow(
    state = state,
    contentPadding = PaddingValues(horizontal = Side),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    modifier = Modifier.layout { measurable, constraints ->
        val margin = Side.roundToPx()
        val width = constraints.maxWidth + margin * 2
        val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
        layout(constraints.maxWidth, placeable.height) { placeable.place(-margin, 0) }
    },
    content = content
)

/** The reader's own categories, under the first row while NSFW is on. */
@Composable
private fun KindPills(kinds: List<ShelfPill>, kind: Long, onKind: (Long) -> Unit, onEdit: () -> Unit) {
    val row = rememberLazyListState()
    val lit = kinds.indexOfFirst { it.id == kind }
    LaunchedEffect(lit) {
        // A category that is still on from last time must not hide past the edge.
        if (lit > 0 && row.layoutInfo.visibleItemsInfo.none { it.index == lit }) row.scrollToItem(lit)
    }
    PillRow(row) {
        // Without keys on purpose: with them the row holds on to "Edit categories" while the categories
        // are still loading, and so opens at its end.
        items(kinds) { k ->
            Pill(k.name, selected = k.id == kind, onClick = { onKind(if (k.id == kind) LibraryChoices.ALL_KINDS else k.id) }, count = k.count)
        }
        item {
            Pill(if (kinds.isEmpty()) "Add a category" else "Edit categories", selected = false, onClick = onEdit, leadingIcon = if (kinds.isEmpty()) Icons.Rounded.Add else Icons.Rounded.Edit)
        }
    }
}

/** One row for both choices: NSFW or not, then which shelf. Tapping a lit one switches it off again. */
@Composable
private fun LibraryPills(
    page: LibraryPage,
    view: LibraryContentView,
    shelf: Long,
    onAll: () -> Unit,
    onNsfw: (Boolean) -> Unit,
    onShelf: (Long) -> Unit
) {
    PillRow {
        item(key = "all") {
            Pill(
                "All",
                selected = view != LibraryContentView.NSFW && shelf == LibraryChoices.ALL_SHELVES,
                onClick = onAll,
                count = page.allCount
            )
        }
        if (view != LibraryContentView.SAFE) item(key = "nsfw") {
            val on = view == LibraryContentView.NSFW
            Pill("18+", selected = on, onClick = { onNsfw(!on) }, count = page.nsfwCount)
        }
        items(page.shelves.filter { it.id != LibraryChoices.ALL_SHELVES }, key = { it.id }) { s ->
            Pill(s.name, selected = s.id == shelf, onClick = { onShelf(if (s.id == shelf) LibraryChoices.ALL_SHELVES else s.id) }, count = s.count)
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
    val shape = RoundedCornerShape(Dimens.CardRadius)
    Surface(
        onClick = onRead,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = shape,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            NovelCover(book, modifier = Modifier.width(68.dp).height(100.dp), cornerRadius = 12.dp, compactThumbnail = true)
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Continue reading", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(4.dp))
                Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(10.dp))
                ProgressLine(book.progressFraction)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
                    Text(
                        factsLine(book),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    // Looks like the button it is, while the whole card can be tapped.
                    Surface(color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary, shape = CircleShape) {
                        Row(modifier = Modifier.padding(start = 12.dp, end = 18.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Read", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BookRow(
    book: NovelEntity,
    showTag: Boolean,
    /** The names of its categories, or nothing. */
    kinds: String,
    showAuthor: Boolean,
    selecting: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMenu: () -> Unit
) {
    val shape = RoundedCornerShape(Dimens.CardRadius)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Select")
            .padding(start = 10.dp, top = 10.dp, bottom = 10.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        NovelCover(book, modifier = Modifier.width(62.dp).height(90.dp), cornerRadius = 12.dp, compactThumbnail = true)
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                book.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (showAuthor) QuietLine(authorOf(book) ?: "Author not known")
            // The tag stands beside the chapters when it fits and under them when it doesn't.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                QuietLine(rowFactsLine(book), Modifier.align(Alignment.CenterVertically))
                if (showTag) NsfwTag(book.id, Modifier.align(Alignment.CenterVertically))
            }
            if (kinds.isNotEmpty()) QuietLine(kinds)
            if (showsProgress(book)) ProgressLine(book.progressFraction, Modifier.padding(top = 2.dp, end = 8.dp))
            if (!SourceNames.isOnPhone(book.sourceId)) QuietLine(SourceNames.of(book.sourceId))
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
private fun QuietLine(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    val place = shelf ?: if (view == LibraryContentView.NSFW) "18+" else "your library"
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
                search.isNotEmpty() && view == LibraryContentView.SAFE -> "NSFW books are hidden, so they were not searched."
                search.isNotEmpty() && shelf == null && view == LibraryContentView.ALL -> "Check the spelling, or look for it in Discover."
                search.isNotEmpty() -> "Only $place was searched."
                filtered -> "No book in $place fits your filters."
                view == LibraryContentView.NSFW && unsorted -> "Some books are not sorted yet, so they only show under All."
                view == LibraryContentView.NSFW -> "Open the menu of a book, or select several, to put them here."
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
private fun SelectionBar(onMove: () -> Unit, onNsfw: () -> Unit, onKinds: () -> Unit, onFinished: () -> Unit, onMore: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
            BarAction("Shelf", Icons.AutoMirrored.Rounded.DriveFileMove, onMove, Modifier.weight(1f))
            BarAction("18+", Icons.Rounded.VisibilityOff, onNsfw, Modifier.weight(1f))
            BarAction("Category", Icons.Rounded.Category, onKinds, Modifier.weight(1f))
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
