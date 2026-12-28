package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.engine.EpubExporter
import com.deathknell.vellumnovel.data.engine.EpubParser
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class EpubRoundTripTest {

    @Test
    fun exportAndReparseRoundTripMatchesSpec() {
        val novel = NovelEntity(
            id = "test_book_1",
            sourceId = "local",
            externalId = "test_book_1",
            title = "Chronicles of Vellum",
            author = "Ada Lovelace",
            synopsis = "A round-trip EPUB 3 verification book."
        )
        val chapters = listOf(
            ChapterEntity(
                id = "c1", novelId = novel.id, chapterIndex = 0, title = "First Dawn",
                cleanedContent = "The sun rose gently over the silent sea. Every sail caught the warm amber light.\n\nBelow deck, the navigator adjusted the brass compass."
            ),
            ChapterEntity(
                id = "c2", novelId = novel.id, chapterIndex = 1, title = "Second Horizon",
                cleanedContent = "By midday the wind shifted northward. Islands appeared like emeralds upon hammered silver."
            )
        )
        val fakeCover = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4)

        val epubBytes = EpubExporter.exportToBytes(novel, chapters, fakeCover)

        // Verify mimetype is entry #0 and STORED uncompressed per EPUB 3 spec
        ZipInputStream(ByteArrayInputStream(epubBytes)).use { zis ->
            val first = zis.nextEntry!!
            assertEquals("mimetype", first.name)
            assertEquals(ZipEntry.STORED, first.method)
            assertEquals("application/epub+zip", String(zis.readBytes(), Charsets.US_ASCII))
        }

        val parsed = EpubParser.parseBytes(epubBytes)
        assertFalse(parsed.autoHealedStructure)
        assertEquals("Chronicles of Vellum", parsed.title)
        assertEquals("Ada Lovelace", parsed.author)
        assertEquals(2, parsed.chapters.size)
        assertEquals("First Dawn", parsed.chapters[0].title)
        assertTrue(parsed.chapters[0].cleanedText.contains("brass compass"))
        assertTrue(parsed.coverBytes != null && parsed.coverBytes!!.isNotEmpty())
    }

    @Test
    fun autoHealsMalformedEpubMissingContainerAndOpf() {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("ch2.html"))
            zos.write("<html><body><h1>Part Two</h1><p>Second chapter text that has enough words to be preserved by auto heal.</p></body></html>".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("ch1.html"))
            zos.write("<html><body><h1>Part One</h1><p>First chapter text that comes first in natural numeric order.</p></body></html>".toByteArray())
            zos.closeEntry()
        }
        val parsed = EpubParser.parseBytes(baos.toByteArray(), defaultTitle = "Healed Book")
        assertTrue(parsed.autoHealedStructure)
        assertEquals(2, parsed.chapters.size)
        assertEquals("Part One", parsed.chapters[0].title)
        assertEquals("Part Two", parsed.chapters[1].title)
    }
}
