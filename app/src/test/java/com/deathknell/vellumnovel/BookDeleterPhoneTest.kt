package com.deathknell.vellumnovel

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.deathknell.vellumnovel.data.engine.LibraryCleanupEngine
import com.deathknell.vellumnovel.data.local.ImportLedgerEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.migration.DirectStorageScanner
import com.deathknell.vellumnovel.data.work.BookDeleter
import com.deathknell.vellumnovel.data.work.DeleteState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

/** Deleting books with their files, on real files in a folder of its own. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = VellumApplication::class)
class BookDeleterPhoneTest {
    private val app = ApplicationProvider.getApplicationContext<Application>() as VellumApplication
    private val db get() = app.container.database
    private val root = Files.createTempDirectory("phone").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After fun end() { scope.cancel(); root.deleteRecursively() }

    private fun file(path: String, text: String) = File(root, path).apply { parentFile!!.mkdirs(); writeText(text) }
    private fun deleter(may: Boolean = true) = BookDeleter(app, db, app.container.novelEdits, scope, {}, { may }, { root }, testApp = false)
    private suspend fun book(id: String, hash: String? = null) =
        db.novelDao().upsert(NovelEntity(id = id, sourceId = "local", externalId = id, title = id, inLibrary = true, totalChapters = 1, contentHash = hash))
    private suspend fun added(file: File, id: String) = db.importLedgerDao().upsert(
        ImportLedgerEntity("file://${DirectStorageScanner.safeCanonical(file)}|${file.length()}|${file.lastModified()}", LibraryCleanupEngine.sha256Of(file), id, file.name)
    )
    private inline fun <reified S : DeleteState> BookDeleter.await(): S {
        val end = System.currentTimeMillis() + 10_000
        while (state.value !is S && System.currentTimeMillis() < end) Thread.sleep(10)
        return state.value as S
    }

    @Test fun onlyTheFilesOfTheChosenBooksGo() = runBlocking {
        val a = file("Download/a.epub", "text of a"); val moved = file("Download/Epub/a again.epub", "text of a")
        val b = file("Download/b.epub", "text of b"); val shared = file("Books/shared.epub", "text of two")
        val stranger = file("Download/a (1).epub", "never added"); val same = file("Books/a.epub", "other text, same name")
        book("a", LibraryCleanupEngine.sha256Of(a)); book("b"); book("c", LibraryCleanupEngine.sha256Of(shared)); book("d", LibraryCleanupEngine.sha256Of(shared))
        added(a, "a"); added(b, "b")

        val d = deleter()
        d.look(listOf("a", "c"))
        val ask = d.await<DeleteState.Ask>()
        assertEquals("the file and its exact copy", setOf(a, moved).map { it.canonicalPath }.toSet(), ask.files.map { it.file.canonicalPath }.toSet())
        assertTrue("nothing goes before the yes", a.exists() && moved.exists())
        assertNotNull(db.novelDao().getById("a"))

        d.delete()
        val done = d.await<DeleteState.Done>()
        assertEquals(listOf(2, 2, 0), listOf(done.books, done.files.count, done.files.failed))
        assertFalse(a.exists() || moved.exists())
        for (f in listOf(b, shared, stranger, same)) assertTrue(f.name, f.exists())
        assertNull(db.novelDao().getById("a")); assertNull(db.novelDao().getById("c"))
        assertNotNull(db.novelDao().getById("b")); assertNotNull(db.novelDao().getById("d"))
    }

    @Test fun noMeansNoAndWithoutAccessNoFileIsNamed() = runBlocking {
        val a = file("Download/a.epub", "text of a"); book("a"); added(a, "a")
        val d = deleter()
        d.look(listOf("a")); d.await<DeleteState.Ask>(); d.close()
        d.delete()
        Thread.sleep(200)
        assertTrue(a.exists()); assertNotNull(db.novelDao().getById("a"))

        val blind = deleter(may = false)
        blind.look(listOf("a"))
        assertTrue(blind.await<DeleteState.Ask>().files.isEmpty())
    }

    @Test fun aFileThatChangedAfterTheQuestionStays() = runBlocking {
        val a = file("Download/a.epub", "text of a"); book("a"); added(a, "a")
        val d = deleter()
        d.look(listOf("a")); d.await<DeleteState.Ask>()
        a.writeText("something else was saved here")
        d.delete()
        assertEquals(1, d.await<DeleteState.Done>().files.failed)
        assertTrue(a.exists())
    }
}
