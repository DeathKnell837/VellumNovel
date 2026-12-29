package com.deathknell.vellumnovel

import android.net.Uri
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.Density
import com.deathknell.vellumnovel.data.engine.BackupProblemKind
import com.deathknell.vellumnovel.data.engine.BackupSummary
import com.deathknell.vellumnovel.data.engine.BrokenBook
import com.deathknell.vellumnovel.data.engine.CleanupReport
import com.deathknell.vellumnovel.data.engine.CleanupUndo
import com.deathknell.vellumnovel.data.engine.DeletedFiles
import com.deathknell.vellumnovel.data.engine.FinishedFile
import com.deathknell.vellumnovel.data.engine.JumbledBook
import com.deathknell.vellumnovel.data.engine.RestoreMode
import com.deathknell.vellumnovel.data.engine.RestoreResult
import com.deathknell.vellumnovel.data.engine.SameBook
import com.deathknell.vellumnovel.data.engine.SameFile
import com.deathknell.vellumnovel.data.local.AppThemeMode
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.UpdateCheckInterval
import com.deathknell.vellumnovel.data.work.BackupState
import com.deathknell.vellumnovel.data.work.BackupStep
import com.deathknell.vellumnovel.data.work.CareNotes
import com.deathknell.vellumnovel.data.work.CheckEnd
import com.deathknell.vellumnovel.data.work.CleanupState
import com.deathknell.vellumnovel.data.work.OpeningState
import com.deathknell.vellumnovel.data.work.ScanStep
import com.deathknell.vellumnovel.data.work.StorageReport
import com.deathknell.vellumnovel.ui.navigation.Routes
import com.deathknell.vellumnovel.ui.screens.more.BackupScreen
import com.deathknell.vellumnovel.ui.screens.more.CleanupScreen
import com.deathknell.vellumnovel.ui.screens.more.StorageScreen
import com.deathknell.vellumnovel.ui.screens.more.UpdateChecksScreen
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h806dp-xhdpi", application = VellumApplication::class)
class CarePicturesTest : PictureTestBase() {
    private val now = System.currentTimeMillis()

    @Before fun covers() = DemoCovers.loadAtOnce(app)

    private fun book(i: Int, title: String = DemoLibrary.title(i)): NovelEntity =
        DemoLibrary.novel(i).copy(title = title, localCoverPath = DemoCovers.file(File(app.cacheDir, "demo_covers"), i, title))

    private fun backup(state: BackupState, notes: CareNotes = CareNotes(), themeMode: AppThemeMode = AppThemeMode.OBSIDIAN_INK) {
        container.care.state.update { notes }
        container.care.backups.showForTest(state)
        show(selectedTab = Routes.MORE, themeMode = themeMode) { BackupScreen(container, {}, {}) }
    }

    private val saved = CareNotes(
        lastBackupAt = now - 26 * 3_600_000L, lastBackupBytes = 412_000_000L, lastBackupBooks = 195,
        autoBackup = true, autoFolder = "content://x", autoFolderName = "Documents/Backups"
    )
    private val summary = BackupSummary(2, now - 26 * 3_600_000L, 195, 168_240, 37, 112, withBookText = true, hasSettings = true, textChars = 900_000_000L)

    @Test fun backupNever() {
        backup(BackupState.Idle)
        capture("care-backup-never")
    }

    @Test fun backupSavedBefore() {
        backup(BackupState.Idle, saved)
        capture("care-backup-last")
        scrollTo("Passwords for feeds")
        capture("care-backup-last-end")
    }

    @Test fun backupWorking() {
        backup(BackupState.Working(BackupStep.SAVING, 0.42f, 81, 195), saved)
        capture("care-backup-working")
    }

    @Test fun backupLight() {
        backup(BackupState.Saved(195, 412_000_000L, true), saved, AppThemeMode.VELLUM_PAPER)
        capture("care-backup-light")
    }

    @Test fun backupFailed() {
        backup(BackupState.Failed(BackupStep.CHECKING, BackupProblemKind.CUT_SHORT), saved)
        capture("care-backup-failed")
    }

    @Test fun restorePreviewAndResult() {
        backup(BackupState.Ready(Uri.EMPTY, "vellumnovel-backup.zip", summary, libraryIsEmpty = false), saved)
        capture("care-restore-preview")
        compose.onNode(hasText("Replace everything")).performClick()
        settle()
        compose.onNode(hasText("Replace my library")).performClick()
        capture("care-restore-sure")
        backup(BackupState.Restored(RestoreResult(booksAdded = 180, booksUpdated = 15, booksWaitingForFile = 4), RestoreMode.ADD), saved)
        capture("care-restore-result")
    }

    private val report: CleanupReport by lazy {
        val a = book(3)
        val long = book(8, "I Was Only the Night Clerk of the Hotel at the End of the World, but the Guests Keep Coming Back")
        CleanupReport(
            sameBooks = listOf(
                SameBook(a.copy(lastReadChapterIndex = 212, lastReadAt = 1L), a.copy(id = "x", lastReadAt = 0L, lastReadChapterIndex = 0), "Same title and the same text.", "You read this one last.", true),
                SameBook(long, long.copy(id = "y", totalChapters = 31, downloadedChapters = 31), "Same title and text, but the other one has 6 chapters this one lacks.", "It has more chapters.", false)
            ),
            brokenBooks = listOf(BrokenBook(book(5), "Its chapters are empty. The file may be locked, damaged or made of pictures.", true)),
            jumbledBooks = listOf(JumbledBook(book(11), "It goes from chapter 19 straight to chapter 2.", emptyList())),
            sameFiles = listOf(SameFile(File("/s/Epub/Glass Tower.epub"), File("/s/Download/Glass Tower (1).epub"), 2_400_000L)),
            finishedFiles = listOf(FinishedFile(File("/s/Epub/Iron Garden.epub"), 3_100_000L, "z", "The Iron Garden", "You read it to the last chapter.")),
            booksLookedAt = 195, filesLookedAt = 214, sawFiles = true
        )
    }

    private fun cleanup(state: CleanupState, undo: CleanupUndo? = null, themeMode: AppThemeMode = AppThemeMode.OBSIDIAN_INK, access: Boolean = true) {
        container.care.cleanup.showForTest(state, undo)
        show(selectedTab = Routes.MORE, themeMode = themeMode) { CleanupScreen(container, access, {}, {}, {}, filesMayGo = true) }
    }

    @Test fun cleanupFound() {
        cleanup(CleanupState.Found(report))
        capture("care-cleanup-found")
        scrollTo("It goes from chapter 19")
        capture("care-cleanup-found-2")
        scrollTo("You read it to the last chapter.")
        capture("care-cleanup-found-3")
        compose.onNode(hasText("Clean up 3, delete 1 file")).performClick()
        capture("care-cleanup-sure")
    }

    @Test fun cleanupStartAndDone() {
        val undo = CleanupUndo(now - 3_600_000L, takenOut = listOf(book(5)))
        cleanup(CleanupState.Idle, undo, access = false)
        capture("care-cleanup-start")
        cleanup(CleanupState.Scanning(ScanStep.FILES, 0.6f))
        capture("care-cleanup-scan")
        cleanup(CleanupState.Done(2, 1, 1, DeletedFiles(1, 2_400_000L)), undo, AppThemeMode.VELLUM_PAPER)
        capture("care-cleanup-done")
    }

    @Test fun storage() {
        show(selectedTab = Routes.MORE) { StorageScreen(container, {}, {}, {}) }
        waitForText("used by VellumNovel")
        container.care.storage.showForTest(
            StorageReport(
                library = 1_240_000_000L, covers = 38_000_000L, pictureCopies = 21_000_000L, temporary = 64_000_000L,
                leftoverText = 12_000_000L, leftoverNovels = 3, onlineText = 48_000_000L, onlineNovels = 6, freeOnPhone = 41_000_000_000L
            ),
            null
        )
        settle()
        capture("care-storage")
        scrollTo("Reset site checks")
        capture("care-storage-end")
        compose.onNode(hasText("Saved chapters of online novels")).performClick()
        capture("care-storage-online")
    }

    @Test fun chapterChecks() {
        container.care.state.update {
            CareNotes(lastCheckAt = now - 5_000_000L, lastCheckNovels = 3, lastCheckChapters = 11, lastCheckEnd = CheckEnd.SITE_CHECK.name, lastCheckSite = "Scribble Hub")
        }
        runBlocking { container.preferencesStore.updateUpdates { it.copy(interval = UpdateCheckInterval.DAILY) } }
        show(selectedTab = Routes.MORE) { UpdateChecksScreen(container, {}, {}) }
        waitForText("Only on Wi-Fi")
        capture("care-checks-on")
        scrollTo("Battery settings")
        capture("care-checks-on-end")
        runBlocking { container.preferencesStore.updateUpdates { it.copy(interval = UpdateCheckInterval.OFF) } }
        container.care.state.update { CareNotes() }
        show(selectedTab = Routes.MORE, themeMode = AppThemeMode.VELLUM_PAPER) { UpdateChecksScreen(container, {}, {}) }
        settle()
        capture("care-checks-off")
    }

    @Test fun bigLetters() {
        container.care.state.update { saved }
        container.care.backups.showForTest(BackupState.Idle)
        show(selectedTab = Routes.MORE) { Bigger { BackupScreen(container, {}, {}) } }
        capture("care-big-backup")
        container.care.cleanup.showForTest(CleanupState.Found(report))
        show(selectedTab = Routes.MORE) { Bigger { CleanupScreen(container, true, {}, {}, {}, filesMayGo = true) } }
        capture("care-big-cleanup")
    }

    @Test fun openingAFile() {
        show { OpeningBookDialog(OpeningState.Working("The Hollow Lantern.epub", false), {}, {}) }
        capture("care-open-working")
        show { OpeningBookDialog(OpeningState.Failed("holiday photos.zip", "VellumNovel can open EPUB, TXT, HTML and FB2 books. This file is something else."), {}, {}) }
        capture("care-open-failed")
    }

    @androidx.compose.runtime.Composable
    private fun Bigger(content: @androidx.compose.runtime.Composable () -> Unit) {
        val d = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(d.density, 1.3f), content = content)
    }

    private fun scrollTo(text: String) {
        // performScrollToNode waits for a clock that these tests hold still.
        for (i in 0..60) {
            if (runCatching { compose.onAllNodes(hasScrollToIndexAction())[0].performScrollToIndex(i) }.isFailure) break
            settle(160L)
            if (compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()) break
        }
        settle()
    }
}
