package com.deathknell.vellumnovel.ui.screens.reader

import android.os.SystemClock
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.audio.LibraryReadAloudBook
import com.deathknell.vellumnovel.audio.TtsState
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.BookmarkEntity
import com.deathknell.vellumnovel.data.local.ChapterTitleRef
import com.deathknell.vellumnovel.data.local.HighlightNoteEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.reader.AutoShelf
import com.deathknell.vellumnovel.data.reader.BookPage
import com.deathknell.vellumnovel.data.reader.Paginator
import com.deathknell.vellumnovel.data.reader.ReaderMemory
import com.deathknell.vellumnovel.data.reader.ReaderProblem
import com.deathknell.vellumnovel.data.reader.ReadingMath
import com.deathknell.vellumnovel.data.reader.ReadingMeter
import com.deathknell.vellumnovel.data.reader.Spot
import com.deathknell.vellumnovel.data.repository.LoadedChapter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class RowKind { PREVIOUS, TITLE, TEXT, END }

/** One row of the scrolling text. Keys stay the same when chapters are added above or below. */
internal class ReadRow(val kind: RowKind, val chapter: LoadedChapter, val block: Int = -1) {
    val key: Long = chapter.index * 1_000_000L + when (kind) {
        RowKind.PREVIOUS -> 0L
        RowKind.TITLE -> 1L
        RowKind.TEXT -> 10L + block
        RowKind.END -> 999_999L
    }
}

/** One page to turn to. [page] is null for the card at the end of a chapter. */
internal class PageLeaf(
    val chapter: LoadedChapter,
    val page: BookPage?,
    val number: Int,
    val count: Int,
    val complete: Boolean,
    /** The look the page was cut with. A page drawn with another one would show half lines. */
    val look: TextLook
) {
    val key: Long = chapter.index * 100_000L + if (page == null) 99_999L else number.toLong()
}

internal enum class Panel { NONE, TEXT }

internal enum class Sheet { NONE, CONTENTS, MORE, SEARCH, FIX_TEXT, VOICES }

/** The paragraph the reader wants to do something with. */
internal data class PickedParagraph(val spot: Spot, val chapterTitle: String, val text: String)

/**
 * What the reader is showing and where it is. Up to three chapters are held at once, the one being
 * read and its neighbours, so reading runs on without a break. All calls come from the main thread.
 */
@Stable
internal class ReaderState(
    val novelId: String,
    private val container: AppContainer,
    val memory: ReaderMemory,
    private val scope: CoroutineScope,
    private val say: (String) -> Unit
) {
    private val repository = container.readerRepository
    private val voice get() = container.ttsController
    private val meter = ReadingMeter()

    val list = LazyListState()

    var prefs by mutableStateOf(AppPreferences())
        private set
    var text by mutableStateOf(TextSettings())
        private set
    var novel by mutableStateOf<NovelEntity?>(null)
        private set
    var titles by mutableStateOf<List<ChapterTitleRef>>(emptyList())
        private set

    var look by mutableStateOf<TextLook?>(null)
        private set
    private var window by mutableStateOf<List<LoadedChapter>>(emptyList())
    var rows by mutableStateOf<List<ReadRow>>(emptyList())
        private set
    var leaves by mutableStateOf<List<PageLeaf>>(emptyList())
        private set

    val pager = PagerState { leaves.size }

    var loading by mutableStateOf(false)
        private set
    var problem by mutableStateOf<ReaderProblem?>(null)
        private set

    /** The chapter that was asked for when [problem] came up. */
    var problemChapter by mutableIntStateOf(-1)
        private set

    var chapterIndex by mutableIntStateOf(-1)
        private set
    var chapterTitle by mutableStateOf("")
        private set
    var percent by mutableIntStateOf(0)
        private set
    var fraction by mutableFloatStateOf(0f)
        private set
    var pageNumber by mutableIntStateOf(0)
        private set
    var pageCount by mutableIntStateOf(0)
        private set

    var menus by mutableStateOf(false)
    var panel by mutableStateOf(Panel.NONE)
    var sheet by mutableStateOf(Sheet.NONE)
    var picked by mutableStateOf<PickedParagraph?>(null)
    var pickMode by mutableStateOf(false)
    var siteDialog by mutableStateOf(false)
    var showGestures by mutableStateOf(false)
    var holdScrolling by mutableStateOf(false)
    var autoScrolling by mutableStateOf(false)
    var fingerDown by mutableStateOf(false)
    var scrollSpeed by mutableFloatStateOf(64f)
    var statusLine by mutableStateOf(memory.statusLine)
        private set
    var brightness by mutableStateOf(memory.brightness)
        private set

    /** Where the reader was before a jump, to come back to. */
    var returnSpot by mutableStateOf<Spot?>(null)

    var highlights by mutableStateOf<Map<Long, List<HighlightNoteEntity>>>(emptyMap())
        private set
    var highlightList by mutableStateOf<List<HighlightNoteEntity>>(emptyList())
        private set
    var bookmarks by mutableStateOf<List<BookmarkEntity>>(emptyList())
        private set
    var bookmarkHere by mutableStateOf<BookmarkEntity?>(null)
        private set

    /** What the voice does with this book. Set from [watchVoice]. */
    var listening by mutableStateOf(TtsState())
        internal set
    var followVoice by mutableStateOf(true)

    val paged: Boolean by derivedStateOf { prefs.pagedMode }
    val hasBook: Boolean by derivedStateOf { rows.isNotEmpty() }

    /** The place that is kept when anything around the text changes, and the one that is saved. */
    private var anchor: Spot? = null
    private var visible = 0..0
    private var moved = false
    private val readToEnd = HashSet<String>()
    private var previousMissing = false

    private var opening: Int? = null
    private var openJob: Job? = null
    private var windowJob: Job? = null
    private var endJob: Job? = null
    private var turnJob: Job? = null
    private var draggingText = false

    val place: Spot? get() = anchor

    /** The chapter to open again after Android closed the app. It may still be loading. */
    val chapterToKeep: Int get() = opening ?: chapterIndex

    val here: LoadedChapter? get() = window.firstOrNull { it.index == chapterIndex }

    /** Share of the whole book that lies behind the reader. */
    val bookPart: Float get() = if (titles.isEmpty()) 0f else ((numberOf(chapterIndex) - 1 + fraction) / titles.size).coerceIn(0f, 1f)

    // ---- Settings -------------------------------------------------------------------------------

    fun usePreferences(new: AppPreferences) {
        if (!new.isLoaded) return
        val old = prefs
        prefs = new
        if (!draggingText) text = TextSettings.of(new)
        if (!fingerDown) scrollSpeed = new.autoScrollSpeed
        if (old.isLoaded && old.autoFixConfig != new.autoFixConfig) reloadText()
        if (old.isLoaded && old.pagedMode != new.pagedMode) {
            autoScrolling = false
            if (!new.pagedMode) anchor?.let(::showInList)
        }
    }

    /** Shows a text setting at once. It is saved when [done], so dragging a slider writes nothing. */
    fun changeText(new: TextSettings, done: Boolean) {
        draggingText = !done
        text = new
        if (done) save(new)
    }

    private fun save(t: TextSettings) {
        val store = container.preferencesStore
        container.appScope.launch {
            val p = prefs
            if (p.readerFont != t.font) store.updateReaderFont(t.font)
            if (p.fontSizeSp != t.size) store.updateFontSize(t.size)
            if (p.lineHeightMultiplier != t.lineHeight) store.updateLineHeight(t.lineHeight)
            if (p.paragraphSpacingDp != t.paragraphGap) store.updateParagraphSpacing(t.paragraphGap)
            if (p.horizontalMarginDp != t.margin) store.updateHorizontalMargin(t.margin)
            if (p.textAlign != t.align) store.updateTextAlign(t.align)
            if (p.bionicReading != t.boldStarts) store.updateBionicReading(t.boldStarts)
        }
    }

    fun changeStatusLine(on: Boolean) {
        statusLine = on
        memory.statusLine = on
    }

    fun changeBrightness(value: Float?) {
        brightness = value
        memory.brightness = value
    }

    /** Called before the new text is measured, so the line being read stays where it is. */
    fun useLook(new: TextLook) {
        if (look === new) return
        val first = look == null
        look = new
        if (!first && !paged) anchor?.let(::showInList)
    }

    // ---- Opening chapters -----------------------------------------------------------------------

    fun begin(chapter: Int) {
        if (openJob != null || hasBook) return
        scope.launch {
            novel = repository.novel(novelId)
            titles = repository.titles(novelId)
        }
        open(chapter) { loaded ->
            val saved = repository.novel(novelId)
            val exact = memory.spot(novelId)
            ReadingMath.openAt(
                chapter = loaded.index,
                exact = exact?.first,
                exactAt = exact?.second ?: 0L,
                saved = saved?.let { Spot(it.lastReadChapterIndex, it.lastReadParagraphIndex) },
                savedAt = saved?.lastReadAt ?: 0L
            )
        }
    }

    private fun open(chapter: Int, placeIn: suspend (LoadedChapter) -> Spot) {
        openJob?.cancel()
        windowJob?.cancel()
        problem = null
        opening = chapter
        openJob = scope.launch {
            // Text that is on the phone is there in a blink, so a spinner would only flicker.
            val spinner = launch {
                delay(160)
                loading = true
            }
            val config = snapshotFlow { prefs }.first { it.isLoaded }.autoFixConfig
            val result = repository.loadChapter(novelId, chapter, config)
            snapshotFlow { look }.filterNotNull().first()
            result.onSuccess { loaded ->
                if (titles.isEmpty()) titles = repository.titles(novelId)
                val spot = placeIn(loaded)
                spinner.cancel()
                show(loaded, spot)
            }.onFailure {
                spinner.cancel()
                problem = it as? ReaderProblem ?: ReaderProblem(ReaderProblem.Kind.UNKNOWN)
                problemChapter = chapter
                loading = false
            }
        }
    }

    private fun show(chapter: LoadedChapter, spot: Spot) {
        val firstOfBook = !hasBook
        previousMissing = false
        window = listOf(chapter)
        rows = rowsOf(window)
        leaves = emptyList()
        loading = false
        problem = null
        opening = null
        moved = false
        arriveAt(chapter, spot)
        if (firstOfBook) {
            container.appScope.launch {
                if (repository.bookOpened(novelId, prefs.autoShelves) != null) tell("Moved to Reading")
            }
        }
        saveSpot()
        fillWindow()
    }

    /** Sets the place without counting what lies between as read. */
    private fun arriveAt(chapter: LoadedChapter, spot: Spot) {
        val p = spot.paragraph.coerceIn(0, chapter.text.paragraphs.lastIndex.coerceAtLeast(0))
        val safe = Spot(chapter.index, p, spot.char.coerceIn(0, chapter.text.paragraphs.getOrElse(p) { "" }.length))
        endJob?.cancel()
        endJob = null
        anchor = safe
        chapterIndex = chapter.index
        chapterTitle = chapter.title
        meter.jump(chapter.index, wordsBefore(chapter, safe))
        if (paged) publishLeaves() else showInList(safe)
    }

    fun retry() {
        val c = problemChapter.takeIf { it >= 0 } ?: return
        openAgain(c)
    }

    private fun openAgain(chapter: Int) = open(chapter) { startOf(it) }

    private suspend fun startOf(chapter: LoadedChapter): Spot {
        val exact = memory.spot(novelId)?.first
        return if (!hasBook && exact?.chapter == chapter.index) exact else Spot(chapter.index)
    }

    /** Leaves a problem page for the chapter that was open before it. */
    fun dismissProblem() {
        openJob?.cancel()
        opening = null
        problem = null
        loading = false
    }

    /** Text fixes or word changes were switched: the same place, with the text cleaned again. */
    fun reloadText() {
        val at = anchor ?: return
        open(at.chapter) { at }
    }

    fun jumpTo(spot: Spot, words: String? = null, remember: Boolean = true) {
        voice.takeIf { listening.isActive && listening.novelId == novelId }?.let { followVoice = false }
        autoScrolling = false
        if (remember) returnSpot = anchor
        val near: (LoadedChapter) -> Spot = {
            if (words == null) spot else Spot(it.index, it.text.nearestWith(words, spot.paragraph))
        }
        val there = window.firstOrNull { it.index == spot.chapter }
        if (there != null && problem == null) {
            openJob?.cancel()
            opening = null
            loading = false
            moved = true
            arriveAt(there, near(there))
            fillWindow()
            saveSpot()
        } else {
            open(spot.chapter) { near(it) }
        }
    }

    fun goBackToSpot() {
        val spot = returnSpot ?: return
        returnSpot = null
        jumpTo(spot, remember = false)
    }

    /** Moves inside the chapter, for the slider. */
    fun slideTo(part: Float) {
        val c = window.firstOrNull { it.index == chapterIndex } ?: return
        val (p, ch) = c.text.placeAt(part)
        returnSpot = anchor
        if (listening.isActive) followVoice = false
        arriveAt(c, Spot(c.index, p, ch))
        saveSpot()
    }

    fun nextChapter(after: Int = chapterIndex): ChapterTitleRef? = titles.firstOrNull { it.chapterIndex > after }

    fun previousChapter(before: Int = chapterIndex): ChapterTitleRef? = titles.lastOrNull { it.chapterIndex < before }

    fun numberOf(chapter: Int): Int = titles.binarySearchBy(chapter) { it.chapterIndex }.let { if (it >= 0) it + 1 else chapter + 1 }

    fun goNext() {
        val here = window.firstOrNull { it.index == chapterIndex }
        val next = nextChapter(if (problem != null) problemChapter else chapterIndex) ?: return
        if (here != null && problem == null) markRead(here, reachedEnd = false)
        returnSpot = null
        jumpTo(Spot(next.chapterIndex), remember = false)
    }

    fun goPrevious() {
        val previous = previousChapter(if (problem != null) problemChapter else chapterIndex) ?: return
        returnSpot = null
        jumpTo(Spot(previous.chapterIndex), remember = false)
    }

    // ---- The chapters around the one being read -------------------------------------------------

    private fun rowsOf(chapters: List<LoadedChapter>): List<ReadRow> = buildList {
        val first = chapters.firstOrNull() ?: return@buildList
        if (previousMissing && previousChapter(first.index) != null) add(ReadRow(RowKind.PREVIOUS, first))
        for (c in chapters) {
            add(ReadRow(RowKind.TITLE, c))
            for (b in c.text.blocks.indices) add(ReadRow(RowKind.TEXT, c, b))
            add(ReadRow(RowKind.END, c))
        }
    }

    /**
     * Loads the next chapter ahead, and the one before when it is on the phone. Chapters further
     * away are let go. Rows above the screen change only while nothing moves.
     */
    private fun fillWindow() {
        windowJob?.cancel()
        windowJob = scope.launch {
            val here = window.firstOrNull { it.index == chapterIndex } ?: return@launch
            val config = prefs.autoFixConfig
            val nextRef = nextChapter(here.index)
            val next = window.firstOrNull { it.index == nextRef?.chapterIndex }
                ?: nextRef?.let { repository.loadChapter(novelId, it.chapterIndex, config).getOrNull() }
            if (next != null && window.none { it.index == next.index } && window.lastOrNull()?.index == here.index) {
                window = window + next
                rows = rowsOf(window)
            }
            val previousRef = previousChapter(here.index)
            val previous = window.firstOrNull { it.index == previousRef?.chapterIndex }
                ?: previousRef?.let { repository.loadChapter(novelId, it.chapterIndex, config, onPhoneOnly = true).getOrNull() }
            snapshotFlow { list.isScrollInProgress || pager.isScrollInProgress || holdScrolling || autoScrolling }.first { !it }
            // Let the frame that is under way finish, so the rows and what was laid out agree.
            withFrameNanos { }
            previousMissing = previousRef != null && previous == null
            holdChapters(listOfNotNull(previous, here, next))
        }
    }

    private fun holdChapters(chapters: List<LoadedChapter>) {
        val newRows = rowsOf(chapters)
        if (!paged && rows.isNotEmpty()) {
            val places = HashMap<Long, Int>(newRows.size * 2)
            newRows.forEachIndexed { i, r -> places[r.key] = i }
            val stays = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index >= list.firstVisibleItemIndex && places.containsKey(it.key as Long) }
            // The list finds its place again by key only for small shifts, and a whole chapter isn't one.
            if (stays != null) list.requestScrollToItem(places.getValue(stays.key as Long), -stays.offset)
        }
        window = chapters
        rows = newRows
    }

    private fun showInList(spot: Spot) {
        val target = look ?: return
        val chapter = window.firstOrNull { it.index == spot.chapter } ?: return
        val (row, offset) = when {
            spot.paragraph == 0 && spot.char == 0 -> rowIndex(RowKind.TITLE, chapter) to 0
            isEnd(chapter, spot) -> rowIndex(RowKind.END, chapter) to 0
            else -> {
                val b = chapter.text.blockAt(spot.paragraph, spot.char)
                val block = chapter.text.blocks[b]
                rowIndex(RowKind.TITLE, chapter) + 1 + b to target.lineTop(block, spot.char - block.start)
            }
        }
        if (row >= 0) list.requestScrollToItem(row, offset)
    }

    private fun rowIndex(kind: RowKind, chapter: LoadedChapter): Int = rows.indexOfFirst { it.kind == kind && it.chapter.index == chapter.index }

    private fun isEnd(chapter: LoadedChapter, spot: Spot): Boolean =
        spot.paragraph >= chapter.text.paragraphs.lastIndex && spot.char >= (chapter.text.paragraphs.lastOrNull()?.length ?: 0)

    // ---- Pages ----------------------------------------------------------------------------------

    private class Pages(val look: TextLook, val chapter: LoadedChapter, val pages: List<BookPage>, val complete: Boolean)

    private val cut = HashMap<Int, Pages>()

    /** Cuts the chapters in the window into pages, the one being read first. */
    suspend fun keepPagesReady() {
        snapshotFlow { if (paged) look to window else null }.collectLatest { now ->
            val (useLook, chapters) = now ?: run {
                leaves = emptyList()
                cut.clear()
                return@collectLatest
            }
            if (useLook == null) return@collectLatest
            cut.keys.retainAll(chapters.mapTo(HashSet()) { it.index })
            // The chapter may have been cut just before the last round was called off, and then nobody showed it.
            if (leaves.none { it.chapter.index == chapterIndex }) publishLeaves()
            for (c in chapters.sortedBy { if (it.index == chapterIndex) -1 else it.index }) {
                val have = cut[c.index]
                if (have != null && have.look === useLook && have.chapter === c && have.complete) continue
                val wanted = anchor?.takeIf { it.chapter == c.index }?.let { c.text.blockAt(it.paragraph, it.char) } ?: 0
                val all = useLook.pages(c, wanted) { some ->
                    if (c.index == chapterIndex) scope.launch {
                        if (look === useLook && cut[c.index]?.let { it.look === useLook && it.chapter === c } != true) {
                            cut[c.index] = Pages(useLook, c, some, complete = false)
                            publishLeaves()
                        }
                    }
                }
                cut[c.index] = Pages(useLook, c, all, complete = true)
                snapshotFlow { pager.isScrollInProgress }.first { !it }
                // The last turn of a page may not have been noted yet.
                readPage()
                publishLeaves()
            }
        }
    }

    private fun publishLeaves() {
        val now = look ?: return
        val here = window.indexOfFirst { it.index == chapterIndex }
        fun ready(c: LoadedChapter?): Pages? = c?.let { cut[it.index] }?.takeIf { it.look === now && it.chapter === c }
        val middle = ready(window.getOrNull(here)) ?: return
        val shown = ArrayList<Pages>()
        ready(window.getOrNull(here - 1))?.takeIf { it.complete }?.let(shown::add)
        shown.add(middle)
        if (middle.complete) ready(window.getOrNull(here + 1))?.takeIf { it.complete }?.let(shown::add)
        val new = shown.flatMap { p ->
            p.pages.mapIndexed { i, page -> PageLeaf(p.chapter, page, i + 1, p.pages.size, p.complete, now) } +
                if (p.complete) listOf(PageLeaf(p.chapter, null, p.pages.size + 1, p.pages.size, true, now)) else emptyList()
        }
        leaves = new
        val spot = anchor ?: return
        val target = leafOf(new, middle, spot)
        if (target >= 0 && target != pager.currentPage) pager.requestScrollToPage(target)
    }

    private fun leafOf(leaves: List<PageLeaf>, pages: Pages, spot: Spot): Int {
        val start = leaves.indexOfFirst { it.chapter.index == pages.chapter.index }
        val text = pages.chapter.text
        if (spot.chapter != pages.chapter.index || start < 0) return -1
        if (isEnd(pages.chapter, spot) && pages.complete) return start + pages.pages.size
        val b = text.blockAt(spot.paragraph, spot.char)
        val block = text.blocks.getOrNull(b) ?: return start
        return start + Paginator.pageOf(pages.pages, b, spot.char - block.start)
    }

    private fun startOf(leaf: PageLeaf): Spot {
        val part = leaf.page?.parts?.firstOrNull()
        val c = leaf.chapter
        return when {
            leaf.page == null -> Spot(c.index, c.text.paragraphs.lastIndex, c.text.paragraphs.last().length)
            leaf.page.hasTitle || part == null -> Spot(c.index)
            else -> c.text.blocks[part.block].let { Spot(c.index, it.paragraph, it.start + part.startChar) }
        }
    }

    // ---- Where the reader is --------------------------------------------------------------------

    /** Follows the text as it moves. Ten times a second is enough for a percentage. */
    suspend fun followPosition() {
        snapshotFlow { if (paged) pager.currentPage to leaves else list.layoutInfo to rows }
            .conflate()
            .collect {
                if (paged) readPage() else readList()
                delay(100)
            }
    }

    private fun readList() {
        val info = list.layoutInfo
        val first = info.visibleItemsInfo.firstOrNull { it.index == list.firstVisibleItemIndex } ?: return
        val row = rows.getOrNull(first.index)?.takeIf { it.key == first.key } ?: return
        val now = look ?: return
        val c = row.chapter
        val offset = list.firstVisibleItemScrollOffset
        val kept = anchor
        val top: Spot = when (row.kind) {
            RowKind.PREVIOUS, RowKind.TITLE -> Spot(c.index)
            RowKind.END -> Spot(c.index, c.text.paragraphs.lastIndex, c.text.paragraphs.last().length)
            RowKind.TEXT -> {
                val block = c.text.blocks[row.block]
                val line = now.lineAt(block, offset)
                val held = kept != null && kept.chapter == c.index && kept.paragraph == block.paragraph && kept.char - block.start in line
                if (held) kept!! else Spot(c.index, block.paragraph, block.start + line.first)
            }
        }
        var endInView = false
        var bottomChar = 0
        var lastParagraph = top.paragraph
        for (item in info.visibleItemsInfo) {
            val r = rows.getOrNull(item.index) ?: continue
            if (r.chapter.index != c.index) continue
            if (r.kind == RowKind.END) endInView = true
            if (r.kind == RowKind.TEXT) {
                val b = c.text.blocks[r.block]
                val part = ((info.viewportEndOffset - item.offset).toFloat() / item.size.coerceAtLeast(1)).coerceIn(0f, 1f)
                bottomChar = maxOf(bottomChar, b.charsBefore + (b.text.length * part).toInt())
                lastParagraph = b.paragraph
            }
        }
        if (endInView || row.kind == RowKind.END) bottomChar = c.text.totalChars
        val topChar = c.text.charsBefore(top.paragraph, top.char)
        at(c, top, ReadingMath.fraction(topChar, bottomChar, c.text.totalChars), endInView || row.kind == RowKind.END, top.paragraph..lastParagraph)
    }

    private fun readPage() {
        val leaf = leaves.getOrNull(pager.currentPage) ?: return
        val c = leaf.chapter
        val start = startOf(leaf)
        val after = leaves.getOrNull(pager.currentPage + 1)?.takeIf { it.chapter.index == c.index }?.let(::startOf)
        val kept = anchor
        val held = kept != null && kept.chapter == c.index && !before(kept, start) && (after == null || before(kept, after)) && leaf.page != null
        val part = when {
            leaf.page == null || leaf.count <= 1 -> 1f
            else -> (leaf.number - 1f) / (leaf.count - 1f)
        }
        pageNumber = leaf.number.coerceAtMost(leaf.count)
        pageCount = if (leaf.complete) leaf.count else 0
        at(c, if (held) kept!! else start, part, leaf.complete && leaf.number >= leaf.count, start.paragraph..(after?.paragraph ?: c.text.paragraphs.lastIndex))
    }

    private fun before(a: Spot, b: Spot) = a.paragraph < b.paragraph || (a.paragraph == b.paragraph && a.char < b.char)

    private fun at(c: LoadedChapter, top: Spot, part: Float, endInView: Boolean, paragraphs: IntRange) {
        val now = SystemClock.elapsedRealtime()
        if (c.index != chapterIndex) {
            // Reading ran on over the end of a chapter.
            val passed = window.firstOrNull { it.index == chapterIndex }
            if (passed != null && nextChapter(passed.index)?.chapterIndex == c.index) markRead(passed, reachedEnd = true)
            endJob?.cancel()
            endJob = null
            chapterIndex = c.index
            chapterTitle = c.title
            returnSpot = null
            moved = true
            visible = IntRange.EMPTY
            fillWindow()
        }
        val newChapter = anchor?.chapter != c.index
        if (top != anchor) moved = true
        anchor = top
        // The app may be closed right after a chapter ends, so this doesn't wait for the next save.
        if (newChapter) saveSpot()
        fraction = part
        percent = (part * 100f).toInt()
        if (visible != paragraphs) {
            visible = paragraphs
            findBookmark()
        }
        if (!listening.isPlaying) meter.moveTo(now, c.index, wordsBefore(c, top))
        watchEnd(c, endInView)
    }

    /** A chapter counts as read when its end stays in view for a moment. */
    private fun watchEnd(c: LoadedChapter, endInView: Boolean) {
        if (!endInView) {
            endJob?.cancel()
            endJob = null
            return
        }
        if (endJob != null || c.id in readToEnd) return
        endJob = scope.launch {
            // A chapter so short that it opens with its end in view needs time to be read first.
            delay(if (moved) 900L else (c.wordCount * 60L).coerceIn(1_500L, 20_000L))
            markRead(c, reachedEnd = true)
        }
    }

    private fun markRead(c: LoadedChapter, reachedEnd: Boolean) {
        if (reachedEnd) meter.endOf(SystemClock.elapsedRealtime(), c.index, c.wordCount)
        if (!readToEnd.add(c.id)) return
        val last = nextChapter(c.index) == null
        container.appScope.launch {
            when (repository.chapterRead(novelId, c.id, last && reachedEnd, prefs.autoShelves)) {
                AutoShelf.COMPLETED -> tell("Finished. Moved to Completed")
                AutoShelf.READING -> tell("Moved to Reading")
                else -> Unit
            }
        }
    }

    private suspend fun tell(message: String) = withContext(Dispatchers.Main) { say(message) }

    private fun wordsBefore(c: LoadedChapter, spot: Spot): Int {
        val total = c.text.totalChars.coerceAtLeast(1)
        return (c.wordCount.toLong() * c.text.charsBefore(spot.paragraph, spot.char) / total).toInt()
    }

    /** Saves the place while reading, about once a second, and once more when it comes to rest. */
    suspend fun keepPlaceSaved() {
        snapshotFlow { Triple(percent, list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset, pager.currentPage) }
            .conflate()
            .collect {
                delay(700)
                saveSpot()
            }
    }

    private var savedSpot: Spot? = null

    fun saveSpot() {
        val spot = anchor ?: return
        // While the voice reads, the place is where the voice is.
        if (spot == savedSpot || (listening.isPlaying && listening.novelId == novelId)) return
        val paragraphChanged = savedSpot?.chapter != spot.chapter || savedSpot?.paragraph != spot.paragraph
        savedSpot = spot
        memory.saveSpot(novelId, spot)
        if (paragraphChanged) container.appScope.launch { repository.saveProgress(novelId, spot) }
    }

    // ---- Time spent -----------------------------------------------------------------------------

    fun touched() = meter.touch(SystemClock.elapsedRealtime())

    fun inFront() = meter.resume(SystemClock.elapsedRealtime())

    fun leftFront() {
        saveSpot()
        meter.pause(SystemClock.elapsedRealtime())
        val read = meter.take(SystemClock.elapsedRealtime()) ?: return
        container.appScope.launch { repository.logReading(novelId, read) }
    }

    // ---- Marks ----------------------------------------------------------------------------------

    suspend fun watchMarks() = coroutineScope {
        launch {
            container.database.bookmarkDao().observeByNovel(novelId).collect {
                bookmarks = it
                findBookmark()
            }
        }
        launch {
            container.database.highlightDao().observeByNovel(novelId).collect { all ->
                highlightList = all
                highlights = all.groupBy { markKey(it.chapterIndex, it.paragraphIndex) }
            }
        }
    }

    fun markKey(chapter: Int, paragraph: Int): Long = chapter * 1_000_000L + paragraph

    fun highlightsAt(spot: Spot): List<HighlightNoteEntity> = highlights[markKey(spot.chapter, spot.paragraph)].orEmpty()

    fun bookmarkAt(spot: Spot): BookmarkEntity? = bookmarks.firstOrNull { it.chapterIndex == spot.chapter && it.paragraphIndex == spot.paragraph }

    private fun findBookmark() {
        bookmarkHere = bookmarks.firstOrNull { it.chapterIndex == chapterIndex && it.paragraphIndex in visible }
    }

    fun toggleBookmark(at: Spot? = null) {
        val old = if (at == null) bookmarkHere else bookmarkAt(at)
        val spot = at ?: anchor ?: return
        val c = window.firstOrNull { it.index == spot.chapter } ?: return
        scope.launch {
            if (old != null) {
                repository.removeBookmark(old)
                say("Bookmark removed")
            } else {
                repository.addBookmark(novelId, spot, c.title, c.text.paragraphs.getOrElse(spot.paragraph) { c.title })
                say("Bookmark saved")
            }
        }
    }

    fun removeBookmark(bookmark: BookmarkEntity) {
        scope.launch { repository.removeBookmark(bookmark) }
    }

    fun saveHighlight(highlight: HighlightNoteEntity) {
        scope.launch { repository.saveHighlight(highlight) }
    }

    fun removeHighlight(highlight: HighlightNoteEntity) {
        scope.launch { repository.removeHighlight(highlight) }
    }

    /** Opens the paragraph a highlight sits in, also when it is far from here. */
    fun openHighlight(highlight: HighlightNoteEntity) {
        scope.launch {
            val c = repository.loadChapter(novelId, highlight.chapterIndex, prefs.autoFixConfig, onPhoneOnly = true).getOrNull()
            val p = c?.text?.nearestWith(highlight.quoteText.take(60), highlight.paragraphIndex)
            picked = PickedParagraph(
                Spot(highlight.chapterIndex, highlight.paragraphIndex), c?.title.orEmpty(),
                p?.let { c.text.paragraphs.getOrNull(it) } ?: highlight.quoteText
            )
        }
    }

    // ---- Finding text on the screen -------------------------------------------------------------

    fun pick(y: Float) {
        val (c, block) = blockAt(y) ?: return
        val p = c.text.blocks[block].paragraph
        pickMode = false
        menus = false
        picked = PickedParagraph(Spot(c.index, p, c.text.blocks[block].start), c.title, c.text.paragraphs[p])
    }

    private fun blockAt(y: Float): Pair<LoadedChapter, Int>? {
        if (paged) {
            val leaf = leaves.getOrNull(pager.currentPage) ?: return null
            val parts = leaf.page?.parts.orEmpty()
            val part = parts.lastOrNull { it.yPx <= y } ?: parts.firstOrNull() ?: return null
            return leaf.chapter to part.block
        }
        val info = list.layoutInfo
        val inList = y + info.viewportStartOffset
        val texts = info.visibleItemsInfo.filter { rows.getOrNull(it.index)?.kind == RowKind.TEXT }
        val hit = texts.firstOrNull { inList >= it.offset && inList < it.offset + it.size } ?: return null
        val row = rows[hit.index]
        return row.chapter to row.block
    }

    // ---- Turning and scrolling ------------------------------------------------------------------

    /** One page on or back. In the scrolling text that is a screen less a little, to keep the thread. */
    fun turn(forward: Boolean, repeated: Boolean = false) {
        if (repeated && turnJob?.isActive == true) return
        touched()
        returnSpot = null
        turnJob?.cancel()
        turnJob = scope.launch {
            if (paged) {
                val to = (pager.currentPage + if (forward) 1 else -1).coerceIn(0, (leaves.size - 1).coerceAtLeast(0))
                pager.animateScrollToPage(to)
            } else {
                val info = list.layoutInfo
                val step = (info.viewportEndOffset - info.viewportStartOffset) * 0.86f
                list.animateScrollBy(if (forward) step else -step)
            }
        }
    }

    /** Runs the text up at an even pace until it is cancelled or the book ends. */
    suspend fun runText(pixelsPerSecond: () -> Float) {
        list.scroll(MutatePriority.UserInput) {
            var last = withFrameNanos { it }
            var rest = 0f
            while (true) {
                val now = withFrameNanos { it }
                rest += pixelsPerSecond() * ((now - last) / 1_000_000_000f).coerceAtMost(0.05f)
                last = now
                val step = rest
                val used = scrollBy(step)
                rest = 0f
                if (used == 0f && step > 0.5f && !list.canScrollForward) break
                touched()
            }
        }
        autoScrolling = false
        holdScrolling = false
    }

    fun changeScrollSpeed(speed: Float, done: Boolean) {
        scrollSpeed = speed.coerceIn(15f, 220f)
        if (done) container.appScope.launch { container.preferencesStore.updateAutoScrollSpeed(speed) }
    }

    // ---- Listening ------------------------------------------------------------------------------

    fun listenFrom(spot: Spot? = null) {
        val from = spot ?: anchor ?: return
        val p = prefs
        autoScrolling = false
        followVoice = true
        voice.setSpeed(p.ttsSpeed)
        voice.setPitch(p.ttsPitch)
        voice.setVoice(p.ttsVoiceName)
        voice.start(
            LibraryReadAloudBook(novelId, novel?.title.orEmpty(), repository, memory, container.appScope) {
                container.preferencesStore.preferencesFlow.first()
            },
            from.chapter, from.paragraph, from.char
        )
    }

    suspend fun watchVoice() {
        voice.state.collect { new ->
            val old = listening
            listening = if (new.novelId == novelId) new else TtsState()
            if (old.isPlaying && !listening.isPlaying) savedSpot = null
            if (listening.isPlaying) touched()
            if (listening.sentence != old.sentence || !old.isActive) followSentence()
        }
    }

    /** The reader took over, so the page stops running after the voice. */
    fun movedByHand() {
        if (listening.isActive) followVoice = false
    }

    fun followAgain() {
        followVoice = true
        scope.launch { followSentence() }
    }

    val spokenSpot: Spot? get() = listening.sentence?.let { Spot(listening.chapterIndex, it.paragraph, it.start) }

    private suspend fun followSentence() {
        val spot = spokenSpot ?: return
        if (!followVoice || fingerDown || !listening.isPlaying) return
        val c = window.firstOrNull { it.index == spot.chapter }
        if (c == null) {
            if (openJob?.isActive != true) open(spot.chapter) { spot }
            return
        }
        val now = look ?: return
        val b = c.text.blockAt(spot.paragraph, spot.char)
        val block = c.text.blocks.getOrNull(b) ?: return
        if (paged) {
            val pages = cut[c.index]?.takeIf { it.look === now } ?: return
            val to = leafOf(leaves, pages, spot)
            if (to >= 0 && to != pager.currentPage) scope.launch { pager.animateScrollToPage(to) }
            return
        }
        val row = rowIndex(RowKind.TITLE, c) + 1 + b
        val line = now.lineTop(block, spot.char - block.start)
        val info = list.layoutInfo
        val height = info.viewportEndOffset - info.viewportStartOffset
        val shown = info.visibleItemsInfo.firstOrNull { it.index == row }
        val y = shown?.let { it.offset + line }
        if (y != null && y >= height * 0.08f && y <= height * 0.62f) return
        scope.launch { list.animateScrollToItem(row, line - (height * 0.2f).toInt()) }
    }
}
