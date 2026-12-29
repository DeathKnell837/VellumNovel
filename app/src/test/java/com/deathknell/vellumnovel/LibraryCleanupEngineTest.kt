package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.engine.LibraryCleanupEngine
import com.deathknell.vellumnovel.data.local.NovelEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class LibraryCleanupEngineTest {

    @Test
    fun findsDuplicateNovelsByHashAndNormalizedTitle() {
        val n1 = NovelEntity(id = "a", sourceId = "local", externalId = "1", title = "Shadow Slave", totalChapters = 100, downloadedChapters = 100, contentHash = "abc123")
        val n2 = NovelEntity(id = "b", sourceId = "local", externalId = "2", title = "Shadow Slave Copy", totalChapters = 50, downloadedChapters = 50, contentHash = "abc123")
        val n3 = NovelEntity(id = "c", sourceId = "tracked", externalId = "3", title = "Lord of the Mysteries", totalChapters = 1400, lastReadChapterIndex = 900, lastReadAt = 100L)
        val n4 = NovelEntity(id = "d", sourceId = "local", externalId = "4", title = "Lord of the Mysteries!", totalChapters = 1400, downloadedChapters = 1400)

        val groups = LibraryCleanupEngine.findDuplicateNovelGroups(listOf(n1, n2, n3, n4))
        assertEquals(2, groups.size)
        val hashGroup = groups.first { it.reason.contains("SHA-256") }
        assertEquals("a", hashGroup.keep.id)
        assertEquals("b", hashGroup.duplicates[0].id)
        val titleGroup = groups.first { it.reason.contains("Same title") }
        assertEquals("d", titleGroup.keep.id)
        assertEquals("c", titleGroup.duplicates[0].id)
    }

    @Test
    fun findsDuplicateDownloadFilesAndAlreadyReadNovels() {
        val root = Files.createTempDirectory("vellum_cleanup_test").toFile()
        try {
            val epubDir = root.resolve("Download/Epub").apply { mkdirs() }
            val dlDir = root.resolve("Download").apply { mkdirs() }
            val payload = "identical-epub-bytes-12345".toByteArray()
            val fKeep = epubDir.resolve("Completed_Book.epub").apply { writeBytes(payload) }
            val fDup = dlDir.resolve("Completed_Book_copy.epub").apply { writeBytes(payload) }
            val fUnread = epubDir.resolve("Unread_Book.epub").apply { writeBytes("different-content".toByteArray()) }

            val dups = LibraryCleanupEngine.findDuplicateDownloadFiles(listOf(fKeep, fDup, fUnread))
            assertEquals(1, dups.size)
            assertEquals(fKeep.name, dups[0].keepFile.name)
            assertEquals(fDup.name, dups[0].duplicateFiles[0].name)

            val novels = listOf(
                NovelEntity(id = "done", sourceId = "local", externalId = "1", title = "Completed Book", categoryId = 3L, totalChapters = 10, downloadedChapters = 10, inLibrary = true),
                NovelEntity(id = "open", sourceId = "local", externalId = "2", title = "Unread Book", categoryId = 1L, totalChapters = 100, downloadedChapters = 100, inLibrary = true)
            )
            val readFiles = LibraryCleanupEngine.findReadDownloadFiles(listOf(fKeep, fUnread), novels, root)
            assertEquals(1, readFiles.size)
            assertEquals("Completed Book", readFiles[0].matchedTitle)
            assertTrue(readFiles[0].reason.contains("Completed"))
        } finally {
            root.deleteRecursively()
        }
    }
}
