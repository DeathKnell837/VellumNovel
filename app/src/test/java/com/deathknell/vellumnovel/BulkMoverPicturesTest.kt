package com.deathknell.vellumnovel

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.migration.BulkMoveState
import com.deathknell.vellumnovel.data.migration.BulkMover
import com.deathknell.vellumnovel.data.migration.MoveResult
import com.deathknell.vellumnovel.data.migration.MoveResult.End
import com.deathknell.vellumnovel.data.migration.MoveScope
import com.deathknell.vellumnovel.data.migration.SourceMigrationEngine
import com.deathknell.vellumnovel.data.network.BrowserCheckRequiredException
import com.deathknell.vellumnovel.data.repository.DownloadProgress
import com.deathknell.vellumnovel.data.sources.NovelSource
import com.deathknell.vellumnovel.data.sources.RemoteChapterRef
import com.deathknell.vellumnovel.data.sources.RemoteNovelDetails
import com.deathknell.vellumnovel.data.sources.SourceMeta
import com.deathknell.vellumnovel.data.engine.FinishedFile
import com.deathknell.vellumnovel.data.work.DeleteState
import com.deathknell.vellumnovel.data.work.WorkAlerts
import com.deathknell.vellumnovel.ui.screens.DeleteFilesDialog
import com.deathknell.vellumnovel.data.work.WorkService
import com.deathknell.vellumnovel.data.work.WorkTexts
import com.deathknell.vellumnovel.ui.navigation.Routes
import com.deathknell.vellumnovel.ui.screens.LibraryScreen
import com.deathknell.vellumnovel.ui.screens.more.FindSourcesScreen
import com.deathknell.vellumnovel.ui.screens.more.FindSourcesView
import com.deathknell.vellumnovel.ui.screens.more.MoreScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/** Finding a source for many novels, with made-up sites and a real database. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h806dp-xhdpi", application = VellumApplication::class)
class BulkMoverPicturesTest : PictureTestBase() {
    private val db get() = container.database
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** [books] maps a title to its author and how many chapters the site has. */
    private class Site(id: String, val books: Map<String, Pair<String, Int>> = emptyMap(), val fail: (() -> Exception)? = null, val hangs: Boolean = false) : NovelSource {
        val asked = AtomicInteger()
        override val meta = SourceMeta(id = id, displayName = id.removePrefix("ext_"), shortName = id, badge = "", description = "", healthCheckUrl = "")
        private fun novel(title: String) = NovelEntity(id = "${meta.id}_$title", sourceId = meta.id, externalId = title, title = title, author = books.getValue(title).first, sourceUrl = "https://${meta.id}.example/$title")
        override suspend fun browse(page: Int) = emptyList<NovelEntity>()
        override suspend fun search(query: String, page: Int): List<NovelEntity> {
            asked.incrementAndGet()
            fail?.let { throw it() }
            if (hangs) awaitCancellation()
            return books.keys.filter { it.contains(query, ignoreCase = true) }.map(::novel)
        }
        override suspend fun loadDetails(novel: NovelEntity) = RemoteNovelDetails(
            novel(novel.title), (0 until books.getValue(novel.title).second).map { RemoteChapterRef(it, "Chapter ${it + 1}", "https://x/$it") }
        )
        override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity) = ""
    }

    @Before fun empty() = runBlocking { db.novelDao().getLibraryOnce().forEach { db.novelDao().deleteById(it.id) } }

    @After fun end() = scope.cancel()

    private fun restored(title: String, author: String = "Mo", chapters: Int = 100, at: Int = 10, source: String = "tracked") = NovelEntity(
        id = "old_$title", sourceId = source, externalId = title, title = title, author = author, inLibrary = true,
        totalChapters = chapters, lastReadChapterIndex = at, lastReadAt = 1_000L, userNotes = "mine"
    )

    private fun mover(vararg sites: NovelSource, offline: () -> Boolean = { false }, busy: (String) -> Boolean = { false }) = BulkMover(
        scope, { db.novelDao().getLibraryOnce() }, { sites.toList() }, { id -> sites.any { it.meta.id == id } }, { null },
        { n, to -> SourceMigrationEngine.migrateNovelSource(db, container.sourceRegistry, n.id, to, edits = container.novelEdits).isSuccess }, offline, busy
    )

    private fun BulkMover.finish(only: Set<String> = emptySet()): BulkMoveState {
        start(only)
        val end = System.currentTimeMillis() + 20_000
        while (state.value.running && System.currentTimeMillis() < end) Thread.sleep(10)
        assertFalse("it ends", state.value.running)
        return state.value
    }

    private fun save(vararg n: NovelEntity) = runBlocking { n.forEach { db.novelDao().upsert(it) } }
    private fun BulkMoveState.of(title: String) = results.single { it.title == title }

    @Test fun onlySureMatchesAreMoved() = runBlocking {
        save(
            restored("Quiet Rain"), restored("The Iron Gate"), restored("Paper Moon"), restored("Rebirth", author = ""), restored("Nowhere Else"),
            restored("Gone Site", source = "ext_gone"), restored("On This Phone", source = "local"), restored("Has One", source = "ext_a")
        )
        val a = Site("ext_a", mapOf("Quiet Rain" to ("Mo" to 120), "The Iron Gate" to ("Mo" to 40), "Paper Moon" to ("Somebody Else" to 300), "Rebirth" to ("Li" to 500), "Gone Site" to ("Mo" to 100)))
        val s = mover(a).finish()
        assertEquals("the one that works is not touched", 7, s.total)
        assertEquals(7, s.done)
        assertEquals(End.MOVED, s.of("Quiet Rain").end)
        assertEquals(End.MOVED, s.of("Gone Site").end)
        assertEquals(End.FEWER_CHAPTERS, s.of("The Iron Gate").end)
        assertEquals("another author", End.NOT_SURE, s.of("Paper Moon").end)
        assertEquals("one word and no author", End.NOT_SURE, s.of("Rebirth").end)
        assertEquals(End.NOT_FOUND, s.of("Nowhere Else").end)

        val moved = db.novelDao().getById("ext_a_Quiet Rain")!!
        assertEquals(listOf(10, 120), listOf(moved.lastReadChapterIndex, moved.totalChapters))
        assertEquals("mine", moved.userNotes)
        assertNull(db.novelDao().getById("old_Quiet Rain"))
        for (t in listOf("The Iron Gate", "Paper Moon", "Rebirth", "Nowhere Else", "On This Phone", "Has One")) assertNotNull(t, db.novelDao().getById("old_$t"))
    }

    @Test fun theFirstGoodSiteIsEnoughAndChosenSitesAreTheOnlyOnesAsked() {
        save(restored("Quiet Rain"))
        val good = Site("ext_a", mapOf("Quiet Rain" to ("Mo" to 120)))
        val fill = (1..4).map { Site("ext_f$it") }
        val far = Site("ext_z", mapOf("Quiet Rain" to ("Mo" to 900)))
        assertEquals("a", mover(good, *fill.toTypedArray(), far).finish().results.single().siteName)
        assertEquals("sites further down are left in peace", 0, far.asked.get())

        save(restored("Quiet Rain"))
        assertEquals("z", mover(good, far).finish(only = setOf("ext_z")).results.single().siteName)
        assertEquals(1, good.asked.get())
    }

    @Test fun booksThatWorkMoveOnlyForAReason() = runBlocking {
        fun library() = save(
            restored("Quiet Rain", source = "ext_a"), restored("The Iron Gate", source = "ext_a"),
            restored("Paper Moon", source = "ext_a"), restored("From A File", source = "local"), restored("Not Chosen", source = "ext_a")
        )
        val a = Site("ext_a")
        val b = Site("ext_b", mapOf("Quiet Rain" to ("Mo" to 140), "The Iron Gate" to ("Mo" to 100), "Paper Moon" to ("Mo" to 60), "From A File" to ("Mo" to 900), "Not Chosen" to ("Mo" to 900)))
        val ids = setOf("old_Quiet Rain", "old_The Iron Gate", "old_Paper Moon", "old_From A File")

        library()
        val best = mover(a, b)
        best.choose(MoveScope.Which.SELECTED, ids)
        var s = best.finish()
        assertEquals(4, s.total)
        assertEquals("a file has no source yet", End.MOVED, s.of("From A File").end)
        assertEquals(listOf("mine", "10"), db.novelDao().getById("ext_b_From A File")!!.let { listOf(it.userNotes, "${it.lastReadChapterIndex}") })
        assertEquals("it has more chapters", End.MOVED, s.of("Quiet Rain").end)
        assertEquals("no more than here", End.STAYS, s.of("The Iron Gate").end)
        assertEquals(End.STAYS, s.of("Paper Moon").end)
        assertEquals(10, db.novelDao().getById("ext_b_Quiet Rain")!!.lastReadChapterIndex)
        assertNotNull(db.novelDao().getById("old_Not Chosen"))
        assertEquals("nothing is looked at twice", 0, best.finish().total)

        empty(); library()
        val picked = mover(a, b)
        picked.choose(MoveScope.Which.SELECTED, ids)
        s = picked.finish(only = setOf("ext_b"))
        assertEquals("the reader wants it there", End.MOVED, s.of("The Iron Gate").end)
        assertEquals("not at the cost of chapters", End.FEWER_CHAPTERS, s.of("Paper Moon").end)
        assertNotNull(db.novelDao().getById("old_Paper Moon"))

        empty(); library()
        val all = mover(a, b, busy = { it == "old_Quiet Rain" })
        all.choose(MoveScope.Which.ALL)
        s = all.finish()
        assertEquals(5, s.total)
        assertEquals("it is open in the reader", End.BUSY, s.of("Quiet Rain").end)
        assertNotNull(db.novelDao().getById("old_Quiet Rain"))
        val there = mover(a, b)
        there.choose(MoveScope.Which.ALL)
        assertTrue("already on the picked one", there.finish(only = setOf("ext_a")).results.filter { it.title !in listOf("From A File", "Not Chosen") }.all { it.end == End.STAYS })
    }

    @Test fun anImportedFileKeepsItsText() = runBlocking {
        save(restored("Quiet Rain", chapters = 3, at = 1, source = "local"))
        db.chapterDao().upsertAll((0..2).map {
            ChapterEntity(id = "c$it", novelId = "old_Quiet Rain", chapterIndex = it, title = "Chapter ${it + 1}", sourceUrl = "", cleanedContent = "Own text $it", rawContent = "", isDownloaded = true)
        })
        val m = mover(Site("ext_b", mapOf("Quiet Rain" to ("Mo" to 5))))
        assertEquals("files count as without a source", End.MOVED, m.finish().of("Quiet Rain").end)
        val now = db.chapterDao().getChaptersOnce("ext_b_Quiet Rain")
        assertEquals(listOf("Own text 0", "Own text 1", "Own text 2"), now.take(3).map { it.cleanedContent })
        assertEquals("and the new ones are there", 5, now.size)
    }

    @Test fun fromTheLibraryMenu() {
        save(restored("Quiet Rain", source = "royalroad"), restored("The Iron Gate", source = "royalroad"))
        var opened = false
        show(Routes.LIBRARY) { LibraryScreen(container, {}, { _, _ -> }, {}, {}, {}, onChangeSource = { opened = true }) }
        waitForText("The Iron Gate")
        waitForText("Have a look") // it comes a moment later and moves the books down
        settle(500L)
        // Either book can be the one on the Continue card, which has nothing to hold.
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick) and (hasText("The Iron Gate", substring = true) or hasText("Quiet Rain", substring = true)))[0].performTouchInput { longClick() }
        waitForText("Select all")
        compose.onNode(hasText("Select all")).performClick()
        settle()
        compose.onNode(hasText("More") and hasClickAction() and !isSelectable()).performClick()
        waitForText("Change source")
        capture("change-source-menu")
        compose.onNode(hasText("Change source")).performClick()
        settle()
        assertTrue(opened)
        assertEquals(setOf("old_Quiet Rain", "old_The Iron Gate"), container.bulkMover.chosen.value.ids)
        show { FindSourcesScreen(container, {}, {}, {}) }
        waitForText("Move 2 books")
        capture("change-source-page")
    }

    @Test fun deleteQuestionPicture() {
        val f = (1..173).map { FinishedFile(java.io.File("/x/$it"), 7_000_000L, "$it", "", "") }
        show(Routes.LIBRARY) { DeleteFilesDialog(DeleteState.Ask((1..194).map { "$it" }, f, emptySet(), true), {}, {}) }
        waitForText("Delete 194 books and 173 files?")
        capture("delete-files-ask")
    }

    @Test fun aSiteThatIsShutOrSilentIsLeftOut() {
        save(*(1..9).map { restored("Long Story $it") }.toTypedArray())
        val shut = Site("ext_shut", fail = { BrowserCheckRequiredException("https://shut.example", "shut") })
        val silent = Site("ext_silent", fail = { IOException("no") })
        val ok = Site("ext_ok")
        val s = mover(shut, silent, ok).finish()
        assertEquals(listOf("shut"), s.wantCheck)
        assertEquals(listOf("silent"), s.noAnswer)
        assertEquals(9, ok.asked.get())
        assertTrue(shut.asked.get() <= 3 && silent.asked.get() <= 5)
    }

    @Test fun nothingIsCalledMissingWhenNoSiteLooked() {
        save(*(1..6).map { restored("Long Story $it") }.toTypedArray())
        val shut = mover(Site("ext_shut", fail = { BrowserCheckRequiredException("https://shut.example", "shut") })).finish()
        assertTrue(shut.problem.startsWith("No site is left"))
        assertTrue(shut.results.isEmpty())
        val silent = mover(Site("ext_silent", fail = { IOException("no") })).finish()
        assertTrue(silent.results.none { it.end == End.NOT_FOUND })
        assertEquals(6, runBlocking { db.novelDao().getLibraryOnce() }.size)
    }

    @Test fun withoutInternetOrWhenStoppedNothingIsLost() {
        save(restored("Quiet Rain"), restored("The Iron Gate"))
        val s = mover(Site("ext_a", fail = { IOException("no") }), offline = { true }).finish()
        assertTrue(s.problem.startsWith("The internet is gone"))
        assertTrue("not called missing", s.results.isEmpty())

        val m = mover(Site("ext_a", hangs = true))
        m.start()
        Thread.sleep(200)
        m.stop()
        val end = System.currentTimeMillis() + 5_000
        while (m.state.value.running && System.currentTimeMillis() < end) Thread.sleep(10)
        assertTrue(m.state.value.problem.startsWith("You stopped it"))
        assertEquals(2, runBlocking { db.novelDao().getLibraryOnce() }.size)
    }

    @Test fun whatNotificationsSay() {
        val t = { id: String -> "Book $id" }
        val idle = BulkMoveState()
        fun p(id: String, done: Int, total: Int, active: Boolean = false, wait: Boolean = false, error: String? = null) =
            DownloadProgress(id, "", done, total, active, error = error, isWaiting = wait)
        val now = WorkTexts.running(listOf(p("b", 0, 1, active = true, wait = true), p("a", 12, 40, active = true)), idle, t)!!
        assertEquals("Saving Book a" to "12 of 40 chapters, 1 novel waiting", now.title to now.text)
        assertNull(WorkTexts.running(listOf(p("a", 40, 40)), idle, t))
        assertEquals("30 of 200 novels, 0 moved", WorkTexts.running(emptyList(), BulkMoveState(running = true, done = 30, total = 200), t)!!.text)
        assertEquals("Book a, 40 chapters", WorkTexts.saved(listOf(p("a", 40, 40)), t)!!.text)
        assertEquals("2 novels saved for offline reading", WorkTexts.saved(listOf(p("a", 40, 40), p("b", 2, 2)), t)!!.title)
        assertEquals("Not everything was saved", WorkTexts.saved(listOf(p("a", 40, 40), p("b", 2, 9, error = "x")), t)!!.title)
        assertNull("it was all there already", WorkTexts.saved(listOf(p("a", 0, 0)), t))
    }

    @Test fun notificationsComeAndGo() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val shown = shadowOf(app.getSystemService(NotificationManager::class.java))
        val downloads = MutableStateFlow(emptyMap<String, DownloadProgress>())
        val moves = MutableStateFlow(BulkMoveState())
        val alerts = WorkAlerts(app, scope, downloads, moves, { "Quiet Rain" }, {})
        fun await(what: String, ok: () -> Boolean) {
            val end = System.currentTimeMillis() + 10_000
            var yes = ok()
            while (!yes && System.currentTimeMillis() < end) { Thread.sleep(10); yes = ok() }
            assertTrue(what, yes)
        }
        fun titles() = shown.allNotifications.map { it.extras.getString(Notification.EXTRA_TITLE) }
        while (shadowOf(app).nextStartedService != null) Unit
        alerts.start()
        Thread.sleep(100)
        downloads.value = mapOf("a" to DownloadProgress("a", "", 3, 40, true))
        await("the app is kept alive") { shadowOf(app).nextStartedService?.component?.className == WorkService::class.java.name }
        assertEquals("Saving Quiet Rain", alerts.now.value!!.title)
        alerts.showAgain()
        assertEquals("sent again once it is allowed", WorkService::class.java.name, shadowOf(app).nextStartedService?.component?.className)
        val done = DownloadProgress("a", "", 40, 40, false)
        alerts.downloadEnded(done)
        downloads.value = mapOf("a" to done)
        await("told when saved") { "Saved for offline reading" in titles() }

        moves.value = BulkMoveState(running = true, total = 2)
        await("running") { alerts.now.value?.title == "Finding sources" }
        Thread.sleep(100)
        moves.value = BulkMoveState(done = 2, total = 2)
        await("told when moved") { "Finding sources is done" in titles() }

        // With nothing to do the service shows itself, as Android asks, and leaves again.
        val service = Robolectric.buildService(WorkService::class.java).create().startCommand(0, 1).get()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(shadowOf(service).isStoppedBySelf)
    }

    private val books get() = (0..7).map { DemoLibrary.novel(it).copy(id = "w$it", sourceId = "tracked", downloadedChapters = 0) }

    private fun page(s: BulkMoveState, waiting: List<NovelEntity> = books, picked: Int = 0, scope: MoveScope = MoveScope()) =
        show { FindSourcesView(s, scope, waiting, 8, 194, 104, picked, {}, {}, {}, {}, {}, {}, {}, {}) }

    @Test fun pictures() {
        page(BulkMoveState()); capture("find-sources-start")
        page(BulkMoveState(running = true, done = 64, total = 212, title = "x", results = (0..50).map { MoveResult("m$it", DemoLibrary.title(it % 8), End.MOVED, "Royal Road", 312) }))
        capture("find-sources-running")
        page(
            BulkMoveState(
                done = 8, total = 8, wantCheck = listOf("WebNovel"),
                results = listOf(
                    MoveResult("w0", books[0].title, End.FEWER_CHAPTERS, "Scribble Hub", 88), MoveResult("w1", books[1].title, End.NOT_SURE, "Royal Road", 40),
                    MoveResult("w2", books[2].title, End.NOT_FOUND)
                ) + (3..7).map { MoveResult("m$it", books[it].title, End.MOVED, "Royal Road", 312) }
            ), waiting = books.take(3)
        )
        capture("find-sources-done")
        save(restored("Quiet Rain"), restored("The Iron Gate"))
        show(Routes.MORE) { MoreScreen(container, onOpen = {}) }
        waitForText("2 novels have none")
        capture("find-sources-more")
    }
}
