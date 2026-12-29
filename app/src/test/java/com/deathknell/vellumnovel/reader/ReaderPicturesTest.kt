package com.deathknell.vellumnovel.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.DemoLibrary
import com.deathknell.vellumnovel.PictureTestBase
import com.deathknell.vellumnovel.VellumApplication
import com.deathknell.vellumnovel.audio.ListenProblem
import com.deathknell.vellumnovel.audio.ListenStatus
import com.deathknell.vellumnovel.audio.TtsState
import com.deathknell.vellumnovel.audio.VoiceChoice
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.AppThemeMode
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.HighlightNoteEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.reader.AutoShelf
import com.deathknell.vellumnovel.data.reader.ReaderMemory
import com.deathknell.vellumnovel.data.reader.SpeechText
import com.deathknell.vellumnovel.data.reader.Spot
import com.deathknell.vellumnovel.ui.components.SheetBody
import com.deathknell.vellumnovel.ui.screens.ReaderScreen
import com.deathknell.vellumnovel.ui.screens.reader.ContentsBody
import com.deathknell.vellumnovel.ui.screens.reader.FixTextBody
import com.deathknell.vellumnovel.ui.screens.reader.MoreBody
import com.deathknell.vellumnovel.ui.screens.reader.Panel
import com.deathknell.vellumnovel.ui.screens.reader.ParagraphBody
import com.deathknell.vellumnovel.ui.screens.reader.PickedParagraph
import com.deathknell.vellumnovel.ui.screens.reader.ReaderState
import com.deathknell.vellumnovel.ui.screens.reader.SearchBody
import com.deathknell.vellumnovel.ui.screens.reader.VoicesBody
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h806dp-xhdpi", application = VellumApplication::class)
class ReaderPicturesTest : PictureTestBase() {

    private lateinit var state: ReaderState
    private val db get() = container.database
    private val book = "local_reader"

    private val sentences = listOf(
        "The lift stopped between two floors, and the doors opened anyway.",
        "Behind them a street ran on into the dark, wet with rain.",
        "The clerk held up his lamp and counted the houses twice.",
        "There was one more the second time.",
        "He wrote the number down, because writing things down was his job.",
        "Somebody had left the kettle on.",
        "The sound came from the house that had not been there.",
        "A door stood open, and the light inside was the yellow of old paper.",
        "He thought of the ledger upstairs and of the name on its last page.",
        "It was his own, in a hand he did not know."
    )
    private val talk = listOf("“That is not on the plan,” he said.", "“Nothing here is,” said the voice.", "“Then who pays for the light?”")

    private fun chapterText(c: Int, paragraphs: Int = 24) = (0 until paragraphs).joinToString("\n\n") { p ->
        if (p % 4 == 2) talk[(p + c) % talk.size]
        else (0 until 2 + (p + c) % 4).joinToString(" ") { sentences[(p * 3 + it + c) % sentences.size] }
    }

    private fun seed(chapters: Int = 30, shelf: Long = AutoShelf.PLAN, source: String = "local", title: String = "The Hollow Archivist", missingFrom: Int = 999) = runBlocking {
        db.novelDao().upsertAll(listOf(DemoLibrary.novel(1).copy(
            id = book, sourceId = source, title = title, categoryId = shelf, totalChapters = chapters, lastReadChapterIndex = 0, lastReadAt = 0L,
            status = "Completed", contentHash = "reader"
        )))
        val names = listOf("Rain", "The Extra House", "A Kettle", "What the Ledger Said", "Lamps")
        db.chapterDao().upsertAll((0 until chapters).map { c ->
            ChapterEntity(
                id = "${book}_$c", novelId = book, chapterIndex = c, title = "Chapter ${c + 1}: ${names[c % names.size]}",
                cleanedContent = if (c >= missingFrom) "" else chapterText(c), isDownloaded = c < missingFrom, wordCount = 900
            )
        })
        ReaderMemory(app).gesturesShown = true
        container.preferencesStore.updatePagedMode(false)
        container.preferencesStore.updateReaderThemeOverride("FOLLOW_APP")
    }

    private fun open(
        chapter: Int = 0,
        theme: AppThemeMode = AppThemeMode.OBSIDIAN_INK,
        fontScale: Float = 1f,
        waitFor: String? = "Chapter ",
        kept: SaveableStateRegistry? = null
    ) {
        show(themeMode = theme) {
            val scope = rememberCoroutineScope()
            val s = remember { ReaderState(book, container, ReaderMemory(app), scope) {}.also { state = it } }
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale), LocalSaveableStateRegistry provides (kept ?: LocalSaveableStateRegistry.current)) {
                ReaderScreen(s, container, chapter, {}, {}, {})
            }
        }
        if (waitFor != null) waitForText(waitFor)
        settle()
    }

    private fun onUi(what: () -> Unit) {
        compose.runOnUiThread(what)
        settle()
    }

    private fun sheet(title: String, theme: AppThemeMode = AppThemeMode.OBSIDIAN_INK, body: @Composable ColumnScope.() -> Unit) = show(themeMode = theme) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
                Column { SheetBody(title, body) }
            }
        }
    }

    private fun novel(): NovelEntity = runBlocking { db.novelDao().getById(book)!! }

    private fun waitUntil(what: String, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 25_000L
        while (System.currentTimeMillis() < end) {
            settle(80L)
            if (done()) return
        }
        error("Never happened: $what")
    }

    @Test
    fun pageAndMenus() {
        seed()
        open()
        capture("reader_page")
        onUi { state.menus = true }
        capture("reader_menus")
        onUi { state.menus = false; state.panel = Panel.TEXT }
        capture("reader_text_look")
        onUi { state.panel = Panel.NONE; state.showGestures = true }
        capture("reader_first_help")
    }

    @Test
    fun paperColors() {
        seed()
        runBlocking { container.preferencesStore.updateReaderThemeOverride("SEPIA_TEA") }
        open()
        onUi { state.menus = true }
        capture("reader_sepia")
        runBlocking { container.preferencesStore.updateReaderThemeOverride("EINK_DAYLIGHT") }
        waitUntil("white page") { state.prefs.readerThemeOverride == "EINK_DAYLIGHT" }
        onUi { state.menus = false; state.panel = Panel.TEXT }
        capture("reader_light_text_look")
        runBlocking { container.preferencesStore.updateReaderThemeOverride("FOLLOW_APP") }
    }

    @Test
    fun largeLetters() {
        seed(title = "The Clerk Who Counted One House Too Many and Stayed for the Winter")
        open(fontScale = 1.3f)
        onUi { state.menus = true }
        capture("reader_large_menus")
        onUi { state.menus = false; state.panel = Panel.TEXT }
        capture("reader_large_text_look")
    }

    @Test
    fun pages() {
        seed()
        runBlocking { container.preferencesStore.updatePagedMode(true) }
        open()
        waitUntil("pages") { state.leaves.size > 3 && state.pageCount > 2 }
        onUi { state.changeStatusLine(true) }
        waitUntil("page count") { state.pageCount > 2 }
        capture("reader_pages")
        compose.runOnUiThread { state.turn(forward = true) }
        settle(1500)
        assertEquals(2, state.pageNumber)
        onUi { state.menus = true }
        capture("reader_pages_menus")
        onUi { state.changeStatusLine(false) }
        val before = state.place
        runBlocking { container.preferencesStore.updatePagedMode(false) }
        waitUntil("scrolling again") { !state.paged }
        settle(800)
        assertEquals("the place stays when the way of reading changes", before?.paragraph, state.place?.paragraph)
    }

    @Test
    fun listening() {
        seed()
        open()
        val sentence = SpeechText.sentences(chapterText(0).split("\n\n"))[4]
        onUi {
            state.listening = TtsState(ListenStatus.PLAYING, novelId = book, chapterIndex = 0, chapterTitle = "Chapter 1", sentence = sentence, sleepMinutesLeft = 20)
        }
        capture("reader_listen")
        onUi { state.listening = TtsState(ListenStatus.FAILED, ListenProblem.NO_VOICE, novelId = book) }
        capture("reader_listen_no_voice")
        onUi {
            state.listening = TtsState(
                ListenStatus.PAUSED, novelId = book, sleepMinutesLeft = 20, voiceId = "b",
                voices = listOf(VoiceChoice("a", "United Kingdom, voice 1"), VoiceChoice("b", "United Kingdom, voice 2"), VoiceChoice("c", "United States", true))
            )
        }
        sheet("Reading aloud") { VoicesBody(state, container) }
        capture("reader_voices")
    }

    @Test
    fun marksAndSheets() {
        seed()
        val text = chapterText(0).split("\n\n")
        runBlocking {
            db.highlightDao().insert(HighlightNoteEntity(novelId = book, chapterIndex = 0, paragraphIndex = 1, quoteText = text[1], noteText = "He lies about the houses.", colorHex = "#E8B86D"))
            db.highlightDao().insert(HighlightNoteEntity(novelId = book, chapterIndex = 0, paragraphIndex = 3, quoteText = text[3].take(text[3].indexOf('.')), colorHex = "#7EC8A7"))
            container.readerRepository.addBookmark(book, Spot(2, 4), "Chapter 3: A Kettle", chapterText(2).split("\n\n")[4])
            db.chapterDao().markRead("${book}_0", true)
        }
        open()
        waitUntil("marks") { state.highlightList.size == 2 && state.bookmarks.size == 1 }
        capture("reader_highlights")
        val s = state
        sheet("The Hollow Archivist") { ContentsBody(s, container, {}) }
        waitForText("You are here")
        capture("reader_contents")
        sheet("The Hollow Archivist") { ContentsBody(s, container, {}, startTab = 2) }
        capture("reader_contents_highlights")
        sheet("This paragraph") { ParagraphBody(s, container, PickedParagraph(Spot(0, 3), "Chapter 1: Rain", text[3]), {}, {}) }
        capture("reader_paragraph")
        sheet("More") { MoreBody(s, container) }
        capture("reader_more")
        sheet("Find words", AppThemeMode.VELLUM_PAPER) { SearchBody(s, container, "kettle") }
        waitForText("places")
        capture("reader_search")
        sheet("Clean up the text") { FixTextBody(s, container) {} }
        capture("reader_fix_text")
    }

    @Test
    fun problems() {
        seed(source = "tapas", missingFrom = 1)
        open(1, waitFor = "no longer reads")
        capture("reader_problem_source_gone")
        assertFalse("a chapter that did not open is not read", runBlocking { db.chapterDao().getChapter(book, 1)!!.isRead })
    }

    @Test
    fun nextChapterKeepsThePlaceAtOnce() {
        seed()
        open()
        waitUntil("the next chapter is ready") { state.rows.any { it.chapter.index == 1 } }
        assertTrue("only neighbours are held", state.rows.map { it.chapter.index }.distinct().size <= 3)
        assertFalse("opening is not reading", runBlocking { db.chapterDao().getChapter(book, 0)!!.isRead })
        assertEquals(AutoShelf.READING, novel().categoryId)
        // The app is closed in the same moment, so nothing that waits may be needed.
        compose.runOnUiThread {
            state.goNext()
            assertEquals(1, state.chapterToKeep)
            assertEquals(1, ReaderMemory(app).spot(book)!!.first.chapter)
        }
        waitUntil("the library knows too") { novel().lastReadChapterIndex == 1 }
        assertTrue("leaving a chapter with Next marks it read", runBlocking { db.chapterDao().getChapter(book, 0)!!.isRead })
        assertFalse(runBlocking { db.chapterDao().getChapter(book, 1)!!.isRead })
    }

    @Test
    fun androidClosedTheAppInTheBackground() {
        seed()
        val kept = SaveableStateRegistry(mapOf("reader_chapter" to listOf(3))) { true }
        open(0, waitFor = null, kept = kept)
        waitUntil("the chapter that was open") { state.chapterIndex == 3 }
        compose.runOnUiThread {
            state.goNext()
            assertEquals(listOf(4), kept.performSave()["reader_chapter"])
        }
    }

    @Test
    fun touches() {
        seed()
        open()
        fun touch(what: androidx.compose.ui.test.TouchInjectionScope.() -> Unit) {
            compose.onRoot().performTouchInput(what)
            settle(500)
        }
        touch { click(center) }
        assertTrue("a tap shows the menu", state.menus)
        touch { click(center) }
        assertFalse(state.menus)
        val top = state.list.firstVisibleItemIndex
        touch { down(center) }
        assertTrue("holding runs the text", state.holdScrolling)
        settle(2_500)
        assertTrue(state.list.firstVisibleItemIndex > top)
        touch { up() }
        assertFalse(state.holdScrolling)
        assertFalse(state.menus)
        onUi { state.autoScrolling = true }
        capture("reader_scroll_by_itself")
        touch { click(center) }
        assertFalse("a tap stops it", state.autoScrolling)
        touch {
            click(center)
            advanceEventTime(90)
            click(center)
        }
        assertTrue("two taps pick the paragraph", state.picked != null)
        onUi { state.picked = null }
        runBlocking { container.preferencesStore.updatePagedMode(true) }
        waitUntil("pages") { state.paged && state.pageCount > 2 }
        val page = state.pageNumber
        touch { click(Offset(width * 0.9f, centerY)) }
        settle(900)
        assertEquals("a tap on the right turns the page", page + 1, state.pageNumber)
        touch { click(Offset(width * 0.1f, centerY)) }
        settle(900)
        assertEquals(page, state.pageNumber)
        runBlocking { container.preferencesStore.updatePagedMode(false) }
    }

    @Test
    fun comesBackToTheSameLine() {
        seed()
        open()
        compose.runOnUiThread { state.jumpTo(Spot(0, 9, 30)) }
        settle(1200)
        val left = state.place!!
        assertEquals(9, left.paragraph)
        compose.runOnUiThread { state.leftFront() }
        open(waitFor = null)
        waitUntil("the text is back") { state.hasBook }
        settle(800)
        assertEquals(left, state.place)
        // Other letters, the same place.
        compose.runOnUiThread { state.changeText(state.text.copy(size = 22f), done = true) }
        settle(1200)
        assertEquals(9, state.place!!.paragraph)
        runBlocking { container.preferencesStore.updateFontSize(AppPreferences().fontSizeSp) }
    }

    @Test
    fun theLastChapterFinishesTheBook() {
        seed(chapters = 2, shelf = AutoShelf.READING)
        open(1)
        compose.runOnUiThread { state.jumpTo(Spot(1, 23, 10_000)) }
        waitUntil("the end is noticed") { novel().categoryId == AutoShelf.COMPLETED }
        assertTrue(runBlocking { db.chapterDao().getChapter(book, 1)!!.isRead })
        capture("reader_the_end")
    }
}
