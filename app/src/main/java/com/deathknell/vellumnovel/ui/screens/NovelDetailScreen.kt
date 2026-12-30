package com.deathknell.vellumnovel.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.edits.ShownTags
import com.deathknell.vellumnovel.data.edits.details
import com.deathknell.vellumnovel.data.edits.withDetails
import com.deathknell.vellumnovel.data.engine.EpubExporter
import com.deathknell.vellumnovel.data.engine.EpubParser
import com.deathknell.vellumnovel.data.engine.PosterShareGenerator
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.NsfwCoverMode
import com.deathknell.vellumnovel.data.local.shelfName
import com.deathknell.vellumnovel.data.migration.SourceMigrationEngine
import com.deathknell.vellumnovel.data.network.BrowserCheckRequiredException
import com.deathknell.vellumnovel.data.repository.BookActions
import com.deathknell.vellumnovel.data.repository.DownloadRange
import com.deathknell.vellumnovel.data.sources.SourceNames
import com.deathknell.vellumnovel.data.taste.ListedTitle
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.ConfirmDialog
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.LocalContentLook
import com.deathknell.vellumnovel.ui.components.MigrateSourceSheet
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.SourceBrowserDialog
import com.deathknell.vellumnovel.ui.components.VellumSheet
import com.deathknell.vellumnovel.ui.screens.novel.AllTags
import com.deathknell.vellumnovel.ui.screens.novel.Ask
import com.deathknell.vellumnovel.ui.screens.novel.ChapterList
import com.deathknell.vellumnovel.ui.screens.novel.EditDetailsPage
import com.deathknell.vellumnovel.ui.screens.novel.LinkFileContent
import com.deathknell.vellumnovel.ui.screens.novel.LinkStep
import com.deathknell.vellumnovel.ui.screens.novel.NotesPage
import com.deathknell.vellumnovel.ui.screens.novel.NovelMenu
import com.deathknell.vellumnovel.ui.screens.novel.NovelPage
import com.deathknell.vellumnovel.ui.screens.novel.NovelPageActions
import com.deathknell.vellumnovel.ui.screens.novel.NovelPageUi
import com.deathknell.vellumnovel.ui.screens.novel.OfflineChoices
import com.deathknell.vellumnovel.ui.screens.novel.ReviewsUi
import com.deathknell.vellumnovel.ui.screens.novel.ShelfPicker
import com.deathknell.vellumnovel.ui.screens.novel.SiteInfo
import com.deathknell.vellumnovel.ui.screens.novel.SiteState
import com.deathknell.vellumnovel.ui.screens.novel.chaptersText
import com.deathknell.vellumnovel.ui.screens.novel.linkTitle
import com.deathknell.vellumnovel.ui.screens.novel.numberText
import com.deathknell.vellumnovel.ui.theme.rememberCoverAuraColor
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Told apart from "not loaded yet", so a deleted book doesn't look like one that is loading. */
private class Found(val novel: NovelEntity?)

private enum class Sheet { MENU, SHELVES, OFFLINE, TAGS, KINDS, MOVE }

private val bookFiles = arrayOf("application/epub+zip", "text/plain", "text/html", "application/octet-stream", "*/*")
private enum class Form { NONE, EDIT, NOTES }

/** The page of one book. What is drawn lives in ui/screens/novel; this part talks to the data. */
@Composable
@Suppress("UNUSED_PARAMETER")
fun NovelDetailScreen(
    container: AppContainer,
    novelId: String,
    onBack: () -> Unit,
    onReadChapter: (Int) -> Unit,
    onLinkLocalEpub: () -> Unit,
    onSearchOpenSources: (String) -> Unit,
    onSearchTag: (sourceId: String, tag: String) -> Unit,
    onOpenSimilarNovel: (String) -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = container.database
    val edits = container.novelEdits

    val found by remember(novelId) { db.novelDao().observeById(novelId).map { Found(it) } }.collectAsStateWithLifecycle(initialValue = null)
    val chapters by remember(novelId) {
        db.chapterDao().observeChapterRows(novelId).conflate().map { ChapterList.of(it) }.flowOn(Dispatchers.Default)
    }.collectAsStateWithLifecycle(initialValue = null)
    val shelves by remember { db.categoryDao().observeAll() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val downloads by container.libraryRepository.downloads.collectAsStateWithLifecycle()
    val stats by container.libraryRepository.richStats.collectAsStateWithLifecycle()
    val jobs by BookActions.jobs.collectAsStateWithLifecycle()
    val kinds by container.nsfwKinds.kinds.collectAsStateWithLifecycle()
    val kindsOf by container.nsfwKinds.inside.collectAsStateWithLifecycle()
    val ratings by container.contentRatings.ratings.collectAsStateWithLifecycle()
    val readTitles by container.readTitles.index.collectAsStateWithLifecycle()
    val sources by container.sourceRegistry.sourcesFlow.collectAsStateWithLifecycle()
    val edit by remember(novelId) { edits.observe(novelId) }.collectAsStateWithLifecycle(initialValue = null)
    val prefs by container.preferencesStore.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferences())
    val look = LocalContentLook.current
    val listState = rememberLazyListState()

    var siteState by remember(novelId) { mutableStateOf<SiteState>(SiteState.Quiet) }
    var reviews by remember(novelId) { mutableStateOf(ReviewsUi()) }
    var reviewsPage by remember(novelId) { mutableStateOf(1) }
    var sheet by rememberSaveable { mutableStateOf<Sheet?>(null) }
    var form by rememberSaveable { mutableStateOf(Form.NONE) }
    var asking by rememberSaveable { mutableStateOf<Ask?>(null) }
    var removingSaved by rememberSaveable { mutableStateOf(false) }
    var pickedCover by rememberSaveable { mutableStateOf<String?>(null) }
    var link by remember(novelId) { mutableStateOf<LinkStep?>(null) }
    /** What was last asked to be saved, to go on with it after a site check. */
    var askedToSave by remember(novelId) { mutableStateOf<DownloadRange?>(null) }
    /** The page open in the in-app browser, with the site's name. */
    var browser by remember { mutableStateOf<Pair<String, String>?>(null) }

    val answer = found
    if (answer == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val stored = answer.novel
    if (stored == null) {
        BackPage(title = "Not here any more", onBack = onBack) {
            item { Notice("This book is no longer in the app. If its file is still on your phone, you can import it again.") }
        }
        return
    }
    // A refresh may have just written the site's words over the reader's own.
    val novel = remember(stored, edit) {
        edit?.applyTo(stored.details())
            ?.let { stored.withDetails(it) }
            ?: stored
    }

    val source = remember(sources, novel.sourceId) { container.sourceRegistry.byId(novel.sourceId) }
    val online = !SourceNames.isOnPhone(novel.sourceId)
    // The reader's own sources take a moment to load after the app starts.
    val gone by produceState(initialValue = SourceNames.isRetired(novel.sourceId), novel.sourceId, source) {
        value = when {
            !online || source != null -> false
            SourceNames.isRetired(novel.sourceId) -> true
            else -> {
                delay(1_500L)
                true
            }
        }
    }
    val site = SiteInfo(
        name = source?.meta?.displayName?.takeIf { novel.sourceId.startsWith("ext_") } ?: SourceNames.of(novel.sourceId),
        online = online,
        gone = gone,
        hasReviews = source?.meta?.supportsReviews == true
    )

    suspend fun refresh(tell: Boolean) {
        if (siteState == SiteState.Asking || source == null) return
        siteState = SiteState.Asking
        val before = db.chapterDao().countForNovel(novelId)
        val result = container.libraryRepository.syncNovelDetails(novelId)
        val problem = result.exceptionOrNull()
        siteState = when (problem) {
            null -> SiteState.Quiet
            is BrowserCheckRequiredException -> SiteState.NeedsCheck(problem.targetUrl, site.name, problem.adultQuestion)
            else -> SiteState.NoAnswer
        }
        if (tell && problem == null) {
            val more = db.chapterDao().countForNovel(novelId) - before
            onMessage(if (more > 0) "${if (more == 1) "1 new chapter" else "${numberText(more.toLong())} new chapters"}." else "No new chapters.")
        }
    }

    // The numbers and similar novels from the site are only kept while the app runs.
    LaunchedEffect(novelId, source?.meta?.id) {
        edits.reapply(db, novelId)
        if (source != null && online && (stats[novelId] == null || db.chapterDao().countForNovel(novelId) == 0)) refresh(tell = false)
    }

    fun loadReviews(again: Boolean) {
        val src = source ?: return
        if (reviews.loading) return
        val page = if (again) 1 else reviewsPage
        reviews = reviews.copy(loading = true, state = SiteState.Quiet, items = if (again) emptyList() else reviews.items)
        scope.launch {
            reviews = try {
                val more = src.loadReviews(stored, page)
                val all = (reviews.items + more).distinctBy { it.id }
                reviewsPage = page + 1
                reviews.copy(items = all, loading = false, loadedOnce = true, mayHaveMore = all.size > reviews.items.size)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (check: BrowserCheckRequiredException) {
                reviews.copy(loading = false, loadedOnce = true, state = SiteState.NeedsCheck(check.targetUrl, site.name))
            } catch (_: Exception) {
                reviews.copy(loading = false, loadedOnce = true, state = SiteState.NoAnswer)
            }
        }
    }

    /** What the reader was stopped at loads again by itself. */
    fun afterBrowser() {
        browser = null
        if (siteState is SiteState.NeedsCheck) {
            siteState = SiteState.Quiet
            scope.launch { refresh(tell = false) }
        }
        if (reviews.state is SiteState.NeedsCheck) loadReviews(reviews.items.isEmpty())
        val stopped = container.libraryRepository.downloads.value[novelId]
        if (stopped?.browserCheckUrl != null) {
            container.libraryRepository.dismissDownloadBanner(novelId)
            val range = askedToSave
            if (range != null) container.libraryRepository.startDownload(container.appScope, novelId, prefs.autoFixConfig, range)
            else sheet = Sheet.OFFLINE
        }
    }

    val fileName by produceState<String?>(null, novelId) {
        if (!online) value = withContext(Dispatchers.IO) {
            db.importLedgerDao().getAllOnce().firstOrNull { it.novelId == novelId }?.fileName
        }
    }

    // Work that should finish even when the reader leaves the page.
    fun keepGoing(work: suspend () -> String) {
        container.appScope.launch {
            val told = try {
                work()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                "That didn't work. Try it once more."
            }
            withContext(Dispatchers.Main) { onMessage(told) }
        }
    }

    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/epub+zip")) { place: Uri? ->
        if (place != null) keepGoing {
            try {
                "Saved. The file has ${chaptersText(BookActions.saveAsFile(context.applicationContext, db, novelId, place))}."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                "The file could not be written. Check that the phone has space, then try again."
            }
        }
    }
    val pickCover = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picture: Uri? ->
        if (picture != null) scope.launch {
            // A new name each time, because pictures are remembered by their name.
            val path = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(picture)?.use { it.readBytes() }
                    EpubParser.saveCoverIfPresent(bytes, context.filesDir, "${novelId}_own_${System.currentTimeMillis()}")
                }.getOrNull()
            }
            if (path != null) pickedCover = path else onMessage("That picture can't be opened. Choose another one.")
        }
    }

    // A move goes on after the reader leaves, and must not change the page they went to.
    val onScreen = remember(novelId) { AtomicBoolean(true) }
    DisposableEffect(novelId) { onDispose { onScreen.set(false) } }
    fun openInstead(id: String) {
        if (!onScreen.get()) return
        onBack()
        onOpenSimilarNovel(id)
    }

    fun join(book: NovelEntity) {
        link = LinkStep.Joining
        // Not tied to the page, so leaving it can't stop the work halfway.
        container.appScope.launch {
            val joined = SourceMigrationEngine.joinWithBook(db, novelId, book.id, edits)
            withContext(Dispatchers.Main) {
                joined.onSuccess {
                    link = null
                    onMessage("Joined. The book can be read now.")
                    openInstead(it.id)
                }.onFailure { link = LinkStep.Failed("The two could not be joined. Nothing was changed. Try again.") }
            }
        }
    }

    val pickBookFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file: Uri? ->
        if (file != null) {
            link = LinkStep.ReadingFile
            container.appScope.launch {
                val rules = db.replaceRuleDao().getActiveForNovel(novelId)
                val read = container.localBookImporter.importUriDetailed(file, prefs.autoFixConfig, rules)
                withContext(Dispatchers.Main) {
                    read.onSuccess {
                        // Same title and author: the importer already put the file into this book.
                        if (it.novel.id == novelId) {
                            link = null
                            edits.reapply(db, novelId)
                            onMessage("The file fits. The book can be read now.")
                        } else link = LinkStep.Confirm(it.novel, cameFromFile = !it.wasDuplicate && !it.upgradedTracked)
                    }.onFailure { link = LinkStep.Failed(it.message ?: "Something in the file could not be read.") }
                }
            }
        }
    }

    fun closeLink() {
        val step = link
        if (step == LinkStep.Joining) return
        link = null
        if (step is LinkStep.Confirm && step.cameFromFile) onMessage("The file is in your library as its own book.")
    }

    val ui = NovelPageUi(
        novel = novel,
        chapters = chapters,
        site = site,
        siteState = siteState,
        stats = stats[novelId],
        shelfName = shelves.firstOrNull { it.id == novel.categoryId }?.shelfName,
        rating = ratings[novelId],
        nsfwKinds = kindsOf[novelId].orEmpty().let { mine -> kinds.filter { it.id in mine }.map { it.name } },
        download = downloads[novelId],
        job = jobs[novelId],
        fileName = fileName,
        reviews = reviews
    )

    val on = NovelPageActions(
        back = onBack,
        read = { index ->
            val row = chapters?.let { list -> list.rows.getOrNull(list.positionOf(index)) }
            if (gone && row?.isDownloaded == false) onMessage("This chapter was never saved, and ${site.name} is no longer in the app.")
            else onReadChapter(index)
        },
        chooseFile = {
            scope.launch {
                val books = SourceMigrationEngine.similarOnPhone(db, novel, edit?.original?.title)
                if (books.isEmpty()) pickBookFile.launch(bookFiles) else link = LinkStep.Pick(books)
            }
        },
        move = { sheet = Sheet.MOVE },
        addToLibrary = {
            scope.launch {
                val shelf = BookActions.addToLibrary(db, novelId)
                onMessage(if (shelf != null) "Added to ${shelf.shelfName}." else "Added to your library.")
            }
        },
        openShelves = { sheet = Sheet.SHELVES },
        openOffline = { sheet = Sheet.OFFLINE },
        saveOffline = { range ->
            sheet = null
            askedToSave = range
            container.libraryRepository.startDownload(container.appScope, novelId, prefs.autoFixConfig, range)
        },
        stopSaving = {
            container.libraryRepository.cancelDownload(novelId)
            container.libraryRepository.dismissDownloadBanner(novelId)
            onMessage("Stopped. The chapters saved so far stay on your phone.")
        },
        dismissDownload = { container.libraryRepository.dismissDownloadBanner(novelId) },
        removeSaved = { ids -> keepGoing { BookActions.removeSavedText(db, novelId, ids); "The saved text of ${chaptersText(ids.size)} is removed." } },
        openMenu = { sheet = Sheet.MENU },
        openCheck = { browser = it.url to it.siteName },
        refresh = {
            sheet = null
            scope.launch { refresh(tell = true) }
        },
        searchTag = { sheet = null; onSearchTag(novel.sourceId, it) },
        openTags = { sheet = Sheet.TAGS },
        markRead = { ids, isRead -> container.appScope.launch { BookActions.markRead(db, ids, isRead) } },
        loadReviews = ::loadReviews,
        openSimilar = { other ->
            scope.launch { onOpenSimilarNovel(container.libraryRepository.cacheSearchResult(other).id) }
        },
        openNotes = { sheet = null; form = Form.NOTES },
        openEdit = { sheet = null; pickedCover = null; form = Form.EDIT },
        openSite = { sheet = null; browser = novel.sourceUrl to site.name },
        setRating = { choice -> scope.launch { container.contentRatings.setUserChoice(listOf(novelId), choice) } },
        openNsfwKinds = { sheet = Sheet.KINDS },
        setAlreadyRead = { yes ->
            scope.launch {
                if (yes) container.readTitles.add(listOf(ListedTitle(novel.title, novel.author))) else container.readTitles.removeTitle(novel.title)
            }
        },
        fixText = {
            sheet = null
            keepGoing {
                val changed = BookActions.fixText(db, novelId, prefs.autoFixConfig)
                if (changed == 0) "The text was already fine." else "Fixed the text of ${chaptersText(changed)}."
            }
        },
        saveAsFile = { sheet = null; saveFile.launch("${EpubExporter.fileNameFor(novel.title)}.epub") },
        sharePicture = {
            sheet = null
            val hideCover = novelId in look.nsfwIds && look.coverMode != NsfwCoverMode.SHOW
            scope.launch {
                try {
                    val picture = PosterShareGenerator.makePicture(context, novel, chapters?.size ?: novel.totalChapters, hideCover)
                    context.startActivity(Intent.createChooser(PosterShareGenerator.shareIntent(picture, novel), "Share this book"))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    onMessage("The picture could not be made. Try again.")
                }
            }
        },
        shareLink = {
            sheet = null
            val text = "${novel.title}\n${novel.sourceUrl}"
            runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share this book")) }
        },
        markFinished = {
            scope.launch {
                BookActions.markFinished(db, novelId, moveShelf = prefs.autoShelves)
                onMessage("Marked as finished.")
            }
        },
        markNotStarted = {
            scope.launch {
                BookActions.markNotStarted(db, novelId)
                onMessage("Marked as not started.")
            }
        },
        removeFromLibrary = {
            scope.launch {
                db.novelDao().removeFromLibrary(listOf(novelId))
                onMessage("Removed from your library.")
            }
        },
        deleteBook = {
            container.libraryRepository.cancelDownload(novelId)
            container.libraryRepository.dismissDownloadBanner(novelId)
            onBack()
            keepGoing {
                BookActions.deleteBook(context.applicationContext, db, edits, novelId)
                "Deleted ${novel.title} from the app."
            }
        },
        pickCover = { pickCover.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        saveDetails = { wanted ->
            form = Form.NONE
            pickedCover = null
            container.appScope.launch { edits.save(db, novelId, wanted) }
            onMessage("Saved.")
        },
        resetDetails = {
            form = Form.NONE
            container.appScope.launch { edits.reset(db, novelId) }
            onMessage("The original details are back.")
        },
        saveNotes = { text -> container.appScope.launch { db.novelDao().updateNotes(novelId, text) } }
    )

    when (form) {
        Form.EDIT -> EditDetailsPage(novel, pickedCover, wasEdited = edit != null, on = on, onClose = {
            form = Form.NONE
            pickedCover?.let { File(it).delete() }
            pickedCover = null
        })
        Form.NOTES -> NotesPage(novel, onClose = { form = Form.NONE }, on = on)
        Form.NONE -> {
            val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
            val cover = novel.localCoverPath?.takeIf { it.isNotBlank() }?.let(::File) ?: novel.coverUrl?.takeIf { it.isNotBlank() }
            val glow = rememberCoverAuraColor(cover, dark, prefs.coverAuraEnabled, MaterialTheme.colorScheme.primary)
            NovelPage(ui, on, listState, glow = glow.takeIf { prefs.coverAuraEnabled && cover != null })
        }
    }

    when (sheet) {
        Sheet.MENU -> VellumSheet(novel.title, onDismiss = { sheet = null }) {
            NovelMenu(ui, alreadyRead = novel.title in readTitles, ask = { sheet = null; asking = it }, on = on)
        }
        Sheet.SHELVES -> VellumSheet("Which shelf?", onDismiss = { sheet = null }) {
            ShelfPicker(
                shelves = shelves,
                currentId = novel.categoryId,
                onPick = { shelf ->
                    sheet = null
                    scope.launch { BookActions.putOnShelf(db, novelId, shelf.id) }
                },
                onNew = { name ->
                    sheet = null
                    scope.launch { BookActions.putOnShelf(db, novelId, BookActions.newShelf(db, name)) }
                },
                onRemove = { sheet = null; asking = Ask.REMOVE }
            )
        }
        Sheet.OFFLINE -> VellumSheet("Save offline", onDismiss = { sheet = null }) {
            Column(Modifier.padding(bottom = Dimens.Gap)) { OfflineChoices(ui, on, onRemoveAll = { sheet = null; removingSaved = true }) }
        }
        Sheet.KINDS -> KindPickerSheet(container, listOf(novelId), onDismiss = { sheet = null })
        Sheet.TAGS -> VellumSheet("Tags", onDismiss = { sheet = null }) { AllTags(ShownTags.of(novel.tags), on.searchTag) }
        Sheet.MOVE -> MigrateSourceSheet(
            container = container,
            currentNovel = novel,
            onMigrated = { moved ->
                sheet = null
                // The old page has nothing to show any more, so the new one takes its place.
                openInstead(moved.id)
            },
            onDismiss = { sheet = null },
            onMessage = onMessage
        )
        null -> Unit
    }

    link?.let { step ->
        VellumSheet(linkTitle(step), onDismiss = ::closeLink) {
            LinkFileContent(
                current = novel,
                step = step,
                onPick = { link = LinkStep.Confirm(it, cameFromFile = false) },
                onChooseFile = { pickBookFile.launch(bookFiles) },
                onYes = { (step as? LinkStep.Confirm)?.let { join(it.book) } },
                onNo = ::closeLink
            )
        }
    }

    asking?.let { AskDialog(it, ui, movesShelf = prefs.autoShelves, on = on, onDone = { asking = null }) }
    if (removingSaved) {
        val saved = chapters?.rows.orEmpty().filter { it.isDownloaded }.map { it.id }
        ConfirmDialog(
            title = "Remove the saved chapters?",
            text = "The text of ${chaptersText(saved.size)} is taken off this phone. They need internet to open again. Your place, read marks, bookmarks and notes stay.",
            confirmLabel = "Remove",
            danger = true,
            onConfirm = { removingSaved = false; on.removeSaved(saved) },
            onDismiss = { removingSaved = false }
        )
    }
    browser?.let { (url, name) ->
        SourceBrowserDialog(url = url, sourceName = name, onRetry = ::afterBrowser, onDismiss = ::afterBrowser)
    }
}

@Composable
internal fun AskDialog(ask: Ask, ui: NovelPageUi, movesShelf: Boolean, on: NovelPageActions, onDone: () -> Unit) {
    val saved = ui.chapters?.savedCount ?: 0
    val count = ui.chapters?.size ?: 0
    when (ask) {
        Ask.FINISHED -> ConfirmDialog(
            title = "Mark as finished?",
            text = "All ${chaptersText(count)} are marked as read and your place moves to the last one." +
                if (movesShelf && ui.novel.inLibrary) " The book goes to the Finished shelf." else "",
            confirmLabel = "Mark as finished",
            onConfirm = { onDone(); on.markFinished() },
            onDismiss = onDone
        )
        Ask.NOT_STARTED -> ConfirmDialog(
            title = "Mark as not started?",
            text = "Your place goes back to the first chapter and every chapter counts as not read. Bookmarks, highlights and notes stay.",
            confirmLabel = "Start over",
            onConfirm = { onDone(); on.markNotStarted() },
            onDismiss = onDone
        )
        Ask.REMOVE -> ConfirmDialog(
            title = "Remove from library?",
            text = "It leaves your shelves. Your place, bookmarks and notes stay in the app, and you can add it again from this page." +
                if (saved > 0) " Clearing up storage later can take away its saved text." else "",
            confirmLabel = "Remove",
            onConfirm = { onDone(); on.removeFromLibrary() },
            onDismiss = onDone
        )
        Ask.DELETE -> ConfirmDialog(
            title = "Delete this book from the app?",
            text = "This deletes its text, your place, bookmarks, highlights and notes. It can't be undone." +
                if (ui.site.online) "" else " The file on your phone is not touched.",
            confirmLabel = "Delete",
            danger = true,
            onConfirm = { onDone(); on.deleteBook() },
            onDismiss = onDone
        )
        Ask.EXPORT_PART -> ConfirmDialog(
            title = "Only part of it is saved",
            text = "The file will have the ${chaptersText(saved)} that are saved on this phone, out of ${numberText(count.toLong())}. For the whole book, save it offline first.",
            confirmLabel = "Make the file",
            onConfirm = { onDone(); on.saveAsFile() },
            onDismiss = onDone
        )
    }
}
