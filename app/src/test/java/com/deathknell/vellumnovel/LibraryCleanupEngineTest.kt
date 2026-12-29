package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.engine.ChapterLook
import com.deathknell.vellumnovel.data.engine.LibraryCleanupEngine
import com.deathknell.vellumnovel.data.local.ChapterTitleRef
import com.deathknell.vellumnovel.data.local.ImportLedgerEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.migration.DirectStorageScanner
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class LibraryCleanupEngineTest {
    private fun novel(id: String, title: String, chapters: Int = 20, saved: Int = chapters, author: String = "M. Halvorsen", hash: String? = null, source: String = "local") =
        NovelEntity(id = id, sourceId = source, externalId = id, title = title, author = author, inLibrary = true, totalChapters = chapters, downloadedChapters = saved, contentHash = hash)

    /** Each book has its own words unless [sameAs] says it holds the text of another. */
    private class Shelf(val books: List<NovelEntity>, val sameAs: Map<String, String>) : ChapterLook {
        override suspend fun titles(novelId: String) =
            (0 until books.first { it.id == novelId }.downloadedChapters).map { ChapterTitleRef(it, "Chapter ${it + 1}") }

        override suspend fun text(novelId: String, chapterIndex: Int): String {
            val who = sameAs[novelId] ?: novelId
            return (0 until 60).joinToString(" ") { "$who$chapterIndex word$it" }
        }
    }

    private fun find(books: List<NovelEntity>, sameAs: Map<String, String> = emptyMap()) =
        runBlocking { LibraryCleanupEngine.findSameBooks(books, Shelf(books, sameAs)) }

    @Test fun findsCopiesByFileAndByText() {
        val found = find(
            listOf(
                novel("a", "The Lantern Shop", hash = "h1"), novel("b", "Lantern Shop copy", hash = "h1"),
                novel("c", "The Glass Tower"), novel("d", "Glass Tower (EPUB)", chapters = 18)
            ),
            mapOf("d" to "c")
        )
        assertEquals(setOf("a" to "b", "c" to "d"), found.map { it.keep.id to it.extra.id }.toSet())
        assertTrue(found.all { it.sure })
        assertTrue(found.any { it.why == "The same file was added twice." })
        assertTrue(found.any { it.why == "Same title and the same text." })
    }

    @Test fun neverJoinsDifferentBooks() {
        assertTrue(find(listOf(novel("a", "The Glass Tower"), novel("b", "The Glass Tower"))).isEmpty()) // other text inside
        assertTrue(find(listOf(novel("a", "The Glass Tower"), novel("b", "The Glass Tower", author = "K. Takeda")), mapOf("b" to "a")).isEmpty())
        assertTrue(find(listOf(novel("a", "Glass Tower Vol. 1"), novel("b", "Glass Tower Vol. 2")), mapOf("b" to "a")).isEmpty())
    }

    @Test fun anOnlineCopyIsLeftForTheReaderToDecide() {
        val found = find(listOf(novel("a", "The Glass Tower"), novel("b", "The Glass Tower", saved = 0, source = "royalroad")))
        assertEquals(1, found.size)
        assertEquals("a", found[0].keep.id)
        assertFalse(found[0].sure)
    }

    @Test fun filesOnlyGoWhenEverythingFits() = runBlocking {
        val root = Files.createTempDirectory("vellum_cleanup_test").toFile()
        try {
            val books = File(root, "Download/Epub").apply { mkdirs() }
            val down = File(root, "Download")
            val keep = File(books, "Done_Book.epub").apply { writeText("same bytes") }
            val copy = File(down, "Done_Book (1).epub").apply { writeText("same bytes") }
            val other = File(books, "Other.epub").apply { writeText("other text") }
            val files = listOf(keep, copy, other)
            val same = LibraryCleanupEngine.findSameFiles(files) { LibraryCleanupEngine.sha256Of(it) }
            assertEquals(listOf(keep to copy), same.map { it.keep to it.extra })

            val done = novel("done", "Done Book", chapters = 10, hash = LibraryCleanupEngine.sha256Of(keep)).copy(categoryId = 3L)
            val open = novel("open", "Other", chapters = 10, hash = LibraryCleanupEngine.sha256Of(other))
            val finished = LibraryCleanupEngine.findFinishedFiles(listOf(keep, other), listOf(done, open), emptyList<ImportLedgerEntity>()) { LibraryCleanupEngine.sha256Of(it) }
            assertEquals(listOf("done"), finished.map { it.novelId })

            val folders = setOf(DirectStorageScanner.safeCanonical(books), DirectStorageScanner.safeCanonical(down))
            assertEquals(0, LibraryCleanupEngine.deleteFiles(same, finished, folders, testApp = true).count)
            assertTrue(copy.isFile && keep.isFile)
            assertEquals(1, LibraryCleanupEngine.deleteFiles(same, emptyList(), emptySet(), testApp = false).failed)
            assertEquals(1, LibraryCleanupEngine.deleteFiles(same, emptyList(), folders, testApp = false).count)
            assertFalse(copy.isFile)
            assertTrue(keep.isFile)
            // The other copy is gone now, so this one stays whatever the list says.
            assertEquals(0, LibraryCleanupEngine.deleteFiles(same.map { it.copy(keep = it.extra, extra = it.keep) }, emptyList(), folders, testApp = false).count)
            assertTrue(keep.isFile)
        } finally {
            root.deleteRecursively()
        }
    }
}
