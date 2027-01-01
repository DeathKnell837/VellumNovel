package com.deathknell.vellumnovel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import com.deathknell.vellumnovel.data.engine.TitleChange
import com.deathknell.vellumnovel.data.engine.TitleChanges
import com.deathknell.vellumnovel.data.local.AppThemeMode
import com.deathknell.vellumnovel.data.local.CategoryEntity
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.ChapterUpdateEntity
import com.deathknell.vellumnovel.data.local.LibraryLayoutMode
import com.deathknell.vellumnovel.data.local.Shelves
import com.deathknell.vellumnovel.data.migration.BulkImportState
import com.deathknell.vellumnovel.data.migration.DetectedBackupFile
import com.deathknell.vellumnovel.data.migration.DetectedBookFolder
import com.deathknell.vellumnovel.data.migration.DetectedFileKind
import com.deathknell.vellumnovel.data.migration.FoundFolder
import com.deathknell.vellumnovel.data.migration.FoundOnPhone
import com.deathknell.vellumnovel.data.migration.ImportFailure
import com.deathknell.vellumnovel.data.migration.ImportPhase
import com.deathknell.vellumnovel.ui.components.AddingBody
import com.deathknell.vellumnovel.ui.components.ContentLook
import com.deathknell.vellumnovel.ui.components.FoundBody
import com.deathknell.vellumnovel.ui.components.ResultBody
import com.deathknell.vellumnovel.ui.components.SheetBody
import com.deathknell.vellumnovel.ui.components.WaysBody
import com.deathknell.vellumnovel.ui.navigation.Routes
import com.deathknell.vellumnovel.ui.screens.BookMenuBody
import com.deathknell.vellumnovel.ui.screens.FilterSheetBody
import com.deathknell.vellumnovel.ui.screens.KindPickerBody
import com.deathknell.vellumnovel.ui.screens.LibraryChoices
import com.deathknell.vellumnovel.ui.screens.LibraryScreen
import com.deathknell.vellumnovel.ui.screens.RecentScreen
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h806dp-xhdpi", application = VellumApplication::class)
class LibraryPicturesTest : PictureTestBase() {

    private val nsfw = ContentLook(nsfwIds = (0 until 200).filter { it % 4 == 1 }.map { "local_demo_$it" }.toSet())

    /** 200 books as a real library holds them: most never opened, some read, a few long titles and online novels. */
    private fun fill(layout: LibraryLayoutMode, encoded: String = "") = runBlocking {
        DemoCovers.loadAtOnce(app)
        val db = container.database
        val now = System.currentTimeMillis()
        db.novelDao().upsertAll((0 until 200).map { i ->
            val book = DemoLibrary.novel(i, now)
            book.copy(
                categoryId = when { i % 27 == 0 && i > 0 -> Shelves.FINISHED; i % 9 == 0 -> Shelves.READING; else -> Shelves.PLAN_TO_READ },
                tagsCsv = "Fantasy,Mystery",
                title = if (i % 6 == 2) "${book.title} and the Unreasonably Long Road Back to the City Under the Lake, Volume ${i + 1}" else book.title,
                sourceId = if (i % 40 == 3) "royalroad" else "local",
                localCoverPath = if (i < 60 && i % 11 != 6) DemoCovers.file(File(app.cacheDir, "covers"), i, book.title) else null,
                downloadedChapters = if (i % 40 == 3) 4 else book.totalChapters
            )
        })
        db.categoryDao().insert(CategoryEntity(name = "Night reads", sortOrder = 9))
        val rated = (0 until 200).groupBy { it % 4 == 1 }
        rated.forEach { (isNsfw, ids) ->
            ids.forEach { db.contentRatingDao().saveDetected("local_demo_$it", if (isNsfw) "NSFW" else "SAFE", 90, "Made-up reason.", 1, 1L) }
        }
        container.preferencesStore.updateLibraryLayout(layout)
        container.preferencesStore.updateLibraryChoices(encoded)
    }

    private fun showLibrary(theme: AppThemeMode = AppThemeMode.OBSIDIAN_INK, fontScale: Float = 1f) {
        show(Routes.LIBRARY, nsfw, theme) {
            Scaled(fontScale) { LibraryScreen(container, {}, { _, _ -> }, {}, {}, {}, {}) }
        }
    }

    @Composable
    private fun Scaled(scale: Float, content: @Composable () -> Unit) =
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale), content = content)

    private fun showSheet(title: String, fontScale: Float = 1f, theme: AppThemeMode = AppThemeMode.OBSIDIAN_INK, body: @Composable ColumnScope.() -> Unit) {
        show(themeMode = theme, contentLook = nsfw) {
            Scaled(fontScale) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Bottom) {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainer, contentColor = MaterialTheme.colorScheme.onSurface) { SheetBody(title, body) }
                }
            }
        }
    }

    @Test
    fun grid() {
        fill(LibraryLayoutMode.GRID)
        showLibrary()
        waitForText("Continue reading")
        settle(1_500L)
        capture("library-grid")
        compose.onAllNodes(hasScrollToIndexAction())[0].performScrollToIndex(40)
        capture("library-grid-scrolled")
    }

    /** Novels in the Paper look, picked for the 2.5 redesign. */
    @Test
    fun paperLook() {
        fill(LibraryLayoutMode.GRID)
        showLibrary(AppThemeMode.VELLUM_PAPER)
        waitForText("Continue reading")
        settle(1_500L)
        capture("novels_paper")
    }

    @Test
    fun list() {
        fill(LibraryLayoutMode.LIST)
        showLibrary()
        waitForText("Continue reading")
        settle(2_000L)
        capture("library-list")
        compose.onAllNodes(hasScrollToIndexAction())[0].performScrollToIndex(6)
        settle(1_500L)
        capture("library-list-scrolled")
        compose.onAllNodes(hasScrollToIndexAction())[0].performScrollToIndex(0)
        compose.onNode(hasSetTextAction()).performTextInput("lantern")
        settle()
        capture("library-search")
        compose.onNode(hasSetTextAction()).performTextInput(" nowhere")
        waitForText("Nothing found")
        capture("library-search-nothing")
    }

    /** Tap NSFW, and the reader's categories show under it. */
    @Test
    fun nsfwCategories() {
        fill(LibraryLayoutMode.LIST)
        runBlocking {
            val kinds = container.nsfwKinds
            val ids = (0 until 200).filter { it % 4 == 1 }.map { "local_demo_$it" }
            val byName = container.database.nsfwKindDao().getKinds().associate { it.name to it.id }
            kinds.put(ids.filterIndexed { i, _ -> i % 3 == 0 }, byName.getValue("Harem"), true)
            kinds.put(ids.filterIndexed { i, _ -> i % 4 == 0 }, byName.getValue("Romance"), true)
            kinds.put(ids.filterIndexed { i, _ -> i % 7 == 1 }, byName.getValue("Dark"), true)
            kinds.put(ids.filterIndexed { i, _ -> i % 5 != 4 }, byName.getValue("A few scenes"), true)
        }
        showLibrary()
        waitForText("Continue reading")
        compose.onAllNodes(hasText("18+") and isSelectable())[0].performClick()
        settle(1_500L)
        waitForText("Harem") // the row starts at its first category
        capture("library-nsfw")
        compose.onAllNodes(hasText("Harem") and isSelectable())[0].performClick()
        settle(1_000L)
        capture("library-nsfw-harem")
        showLibrary(AppThemeMode.entries.first { !it.isDark }, fontScale = 1.3f)
        waitForText("Harem")
        settle(1_000L)
        capture("library-nsfw-light-big-letters")

        val all = runBlocking { container.database.nsfwKindDao().getKinds() }
        showSheet("Categories for 6 books") {
            KindPickerBody(all, { listOf(ToggleableState.On, ToggleableState.Off, ToggleableState.Indeterminate)[(it.id % 3).toInt()] }, { _, _ -> }, {}, {})
        }
        capture("library-nsfw-picker")
    }

    @Test
    fun listLight() {
        fill(LibraryLayoutMode.LIST)
        showLibrary(AppThemeMode.entries.first { !it.isDark })
        waitForText("Continue reading")
        settle(1_500L)
        capture("library-list-light")
    }

    @Test
    fun twoCoversLight() {
        fill(LibraryLayoutMode.BENTO, LibraryChoices(shelf = Shelves.READING).encode())
        showLibrary(AppThemeMode.entries.first { !it.isDark })
        waitForText("Continue reading")
        capture("library-two-covers-light")
    }

    @Test
    fun bigLetters() {
        fill(LibraryLayoutMode.LIST)
        showLibrary(fontScale = 1.3f)
        waitForText("Continue reading")
        settle(1_500L)
        capture("library-list-big-letters")
    }

    @Test
    fun selecting() {
        fill(LibraryLayoutMode.LIST)
        showLibrary()
        waitForText("Continue reading")
        compose.onAllNodes(hasText(DemoLibrary.title(9)) and hasClickAction())[0].performTouchInput { longClick(durationMillis = 800) }
        waitForText("1 selected")
        compose.onNode(hasText("Select all")).performClick()
        capture("library-selecting")
    }

    @Test
    fun empty() {
        runBlocking { container.database.novelDao().getLibraryOnce().map { it.id }.let { container.database.novelDao().removeFromLibrary(it) } }
        showLibrary()
        waitForText("Your library is empty")
        capture("library-empty")
    }

    @Test
    fun titlesTidied() {
        fill(LibraryLayoutMode.LIST)
        runBlocking {
            container.database.novelDao().updateTitle("local_demo_0", "The Ashen Archivist")
            TitleChanges.save(app, listOf(TitleChange("local_demo_0", "The Ashen Archivist | SomeNovelSite", "The Ashen Archivist")))
        }
        showLibrary()
        waitForText("title was tidied")
        capture("library-titles-tidied")
        compose.onNode(hasText("Put them back")).performClick()
        waitForText("SomeNovelSite")
    }

    @Test
    fun sheets() {
        showSheet("Sort and filter") {
            FilterSheetBody(LibraryChoices(offlineOnly = true), LibraryLayoutMode.GRID, listOf("royalroad", "scribblehub"), true, false, false, {}, {}, {}, {})
        }
        capture("library-filters")
        showSheet("Sort and filter", fontScale = 1.3f) {
            FilterSheetBody(LibraryChoices(), LibraryLayoutMode.LIST, listOf("royalroad"), false, false, true, {}, {}, {}, {})
        }
        capture("library-filters-big-letters")
        showSheet("The Ashen Archivist") {
            BookMenuBody(DemoLibrary.novel(0), true, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
        }
        capture("library-book-menu")
    }

    @Test
    fun recent() {
        val now = System.currentTimeMillis()
        runBlocking {
            val db = container.database
            db.novelDao().upsertAll(listOf(0, 3, 20, 30, 55, 200).mapIndexed { i, hours ->
                DemoLibrary.novel(i).copy(
                    title = if (i == 1) DemoLibrary.title(1) + " and the Unreasonably Long Road Back to the City Under the Lake" else DemoLibrary.title(i),
                    lastReadAt = now - hours * 3_600_000L, lastReadChapterIndex = 10 * i, sourceId = if (i > 3) "royalroad" else "local"
                )
            })
            for (b in 4..5) {
                val chapters = (0 until 6).map { c -> ChapterEntity("n${b}_$c", "local_demo_$b", 40 + c, "Chapter ${41 + c}: The door on the ninth floor") }
                db.chapterDao().upsertAll(chapters)
                db.chapterUpdateDao().insertAll(chapters.drop(if (b == 4) 1 else 5).map { ChapterUpdateEntity(it.id, it.novelId, now - (b - 4) * 86_400_000L) })
            }
        }
        val screen: @Composable () -> Unit = { RecentScreen(container, { _, _ -> }, {}, {}, {}, {}) }
        show(Routes.RECENT, screen = screen)
        waitForText("Today")
        capture("recent-read")
        compose.onNode(hasText("New chapters", substring = true)).performClick()
        waitForText("5 new chapters")
        capture("recent-new")
        compose.onNode(hasContentDescription("Mark all as seen")).performClick()
        waitForText("No new chapters")
        capture("recent-new-empty")
    }

    @Test
    fun recentEmpty() {
        runBlocking { container.database.novelDao().clearAllHistory() }
        show(Routes.RECENT) { RecentScreen(container, { _, _ -> }, {}, {}, {}, {}) }
        waitForText("Nothing read lately")
        capture("recent-empty")
    }

    @Test
    fun addingBooks() {
        showSheet("Add books") { WaysBody({}, {}, {}, {}) }
        capture("add-ways")

        fun files(n: Int) = List(n) { File("/demo/$it.epub") }
        fun folder(path: String, new: Int, here: Int, removed: Int = 0) =
            FoundFolder(DetectedBookFolder("/demo/$path", path, files(new + here), 1L), files(new), here, files(removed))
        val found = FoundOnPhone(
            listOf(folder("Download/Epub", 190, 3), folder("Download", 2, 0, removed = 2), folder("Documents/Books and papers from the old phone", 0, 12)),
            listOf(DetectedBackupFile(File("/demo/QN_Backup_2026_03_01.txt"), "Download/QuickNovel", DetectedFileKind.QUICKNOVEL_BACKUP, 1L))
        )
        showSheet("Books on this phone") { FoundBody(found, { _, _ -> }, {}) }
        capture("add-found")
        showSheet("Books on this phone") { FoundBody(null, { _, _ -> }, {}) }
        capture("add-looking")
        showSheet("Adding books") {
            AddingBody(BulkImportState(ImportPhase.IMPORTING, totalFiles = 195, processedFiles = 84, importedCount = 80, currentFileName = "The Hollow Lantern"), {}, {})
        }
        capture("add-progress")
        val result = BulkImportState(
            ImportPhase.COMPLETED, 195, 195, importedCount = 190, skippedCount = 3, failedCount = 2, summaryMessage = "x", canRetry = true,
            failures = listOf(
                ImportFailure("The Pale Station - a very long file name that the site made up - 0001-1450.epub", "The file is damaged or did not finish downloading. Download it again."),
                ImportFailure("The Iron Garden.epub", "It is locked by the shop it came from, so no other app can open it.")
            )
        )
        showSheet("Your books are in") { ResultBody(result, {}, {}, {}) }
        capture("add-result")
        showSheet("Your books are in", 1.3f, AppThemeMode.entries.first { !it.isDark }) { ResultBody(result, {}, {}, {}) }
        capture("add-result-light-big-letters")
    }
}
