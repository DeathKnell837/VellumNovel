package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.engine.ChapterAutoSplitter
import com.deathknell.vellumnovel.data.engine.LibraryTidy
import com.deathknell.vellumnovel.data.local.ImportLedgerEntity
import com.deathknell.vellumnovel.data.migration.BulkImportState
import com.deathknell.vellumnovel.data.migration.FileMark
import com.deathknell.vellumnovel.data.migration.ImportMatcher
import com.deathknell.vellumnovel.data.migration.ImportPhase
import com.deathknell.vellumnovel.data.migration.KnownState
import com.deathknell.vellumnovel.data.migration.QuickNovelBackupParser
import com.deathknell.vellumnovel.data.migration.importSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Files

class ImportLogicTest {

    @Test
    fun summaryReadsLikeASentence() {
        assertEquals("188 added, 5 were already here, 2 could not be read.", importSummary(BulkImportState(importedCount = 188, skippedCount = 5, failedCount = 2)))
        assertEquals("1 added, 1 was already here.", importSummary(BulkImportState(importedCount = 1, skippedCount = 1)))
        assertEquals("Your place came back in 3 books, 1 book still needs its file.", importSummary(BulkImportState(mergedCount = 3, trackedCount = 1)))
        assertEquals("No books were found there.", importSummary(BulkImportState()))
        assertEquals("Nothing was added.", importSummary(BulkImportState(phase = ImportPhase.IMPORTING)))
    }

    @Test
    fun knowsFilesByAddressOrByNameAndSize() {
        val ledger = listOf(
            ImportLedgerEntity("file:///books/a.epub|100|5", novelId = "a", fileName = "a.epub"),
            ImportLedgerEntity("content://tree/x%7Cb.epub|200|5", novelId = "b", fileName = "b.epub"),
            ImportLedgerEntity("file:///books/c.epub|300|5", novelId = "gone", fileName = "c.epub"),
            ImportLedgerEntity("file:///books/d.epub|400|5", fileName = "d.epub", status = "FAILED")
        )
        val matcher = ImportMatcher(ledger, mapOf("a" to true, "b" to false))
        assertEquals(KnownState.IN_LIBRARY, matcher.state("file:///books/a.epub|100|5", "a.epub", 100))
        assertEquals("moved to another folder", KnownState.IN_LIBRARY, matcher.state("file:///other/a.epub|100|9", "A.epub", 100))
        assertEquals("another file with that name", KnownState.NEW, matcher.state("file:///other/a.epub|101|9", "a.epub", 101))
        assertEquals(KnownState.REMOVED, matcher.state("file:///books/b.epub|200|7", "b.epub", 200))
        assertEquals(KnownState.NEW, matcher.state("file:///books/c.epub|300|5", "c.epub", 300))
        assertEquals(KnownState.NEW, matcher.state("file:///books/d.epub|400|5", "d.epub", 400))
    }

    @Test
    fun fileMarkSurvivesOddNames() {
        val mark = FileMark.parse("file:///books/a|b.epub|12|34")!!
        assertEquals("/books/a|b.epub", mark.path)
        assertEquals(12L, mark.size)
        assertEquals("file:///books/a|b.epub|12|34", mark.fingerprint)
        assertNull(FileMark.parse("nonsense"))
    }

    @Test
    fun findsTheOriginalFileAgain() {
        val dir = Files.createTempDirectory("tidy").toFile()
        try {
            val here = dir.resolve("a.epub").apply { writeText("one") }
            val moved = dir.resolve("b.epub").apply { writeText("other") }
            val row = ImportLedgerEntity(FileMark.of(here).fingerprint, novelId = "a", fileName = "a.epub")
            assertEquals(here, LibraryTidy.locate(listOf(row), null) { emptyList() })
            val old = ImportLedgerEntity("file:///old/b.epub|5|1", novelId = "b", fileName = "b.epub")
            assertEquals(moved, LibraryTidy.locate(listOf(old), null) { listOf(moved) })
            val changed = ImportLedgerEntity("file:///old/b.epub|999|1", novelId = "b", fileName = "b.epub", contentSha256 = "00")
            assertNull(LibraryTidy.locate(listOf(changed), null) { listOf(moved) })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun otherAppsEmptyFieldsDoNotBecomeTheWordNull() {
        val backup = """{"datastore":{"_String":{
            "result_bookmarked/7":"{\"source\":null,\"name\":\"The Hollow Clerk\",\"author\":null,\"poster\":null,\"apiName\":\"X\",\"id\":7,\"tags\":[null,\"Horror\"]}",
            "downloads_data/8":"{\"name\":\"The Pale Station\",\"author\":\"A. Sato\",\"apiName\":\"X\"}",
            "downloads_data/9":"{\"name\":\"The Iron Garden\",\"author\":\"A. Sato\",\"apiName\":\"X\"}",
            "reader_epub_position/The Iron Garden":"12"
        }},"settings":{}}"""
        val books = QuickNovelBackupParser.parse(backup).novels.associateBy { it.title }
        val clerk = books.getValue("The Hollow Clerk")
        assertEquals("Unknown Author", clerk.author)
        assertNull(clerk.coverUrl)
        assertEquals("", clerk.sourceUrl)
        assertEquals(listOf("Horror"), clerk.tags)
        assertEquals("downloaded but never opened", 1, books.getValue("The Pale Station").readTypeId)
        assertEquals("downloaded and started", 5, books.getValue("The Iron Garden").readTypeId)
    }

    @Test
    fun ordinarySentencesAreNotChapters() {
        val para = (1..30).joinToString(" ") { "word$it" }
        val text = "Chapter One\n$para\n\nPart of him wanted to run\nChi walked on\n$para\n\nCh. 2\n$para\n\nAct like nothing happened\n$para\n\nChapter 3 - Doors\n$para"
        assertEquals(listOf("Chapter One", "Ch. 2", "Chapter 3 - Doors"), ChapterAutoSplitter.split(text).map { it.title })
    }
}
