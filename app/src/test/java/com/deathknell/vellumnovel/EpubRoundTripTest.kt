package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.engine.EpubExporter
import com.deathknell.vellumnovel.data.engine.EpubParser
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.xml.sax.InputSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory

class EpubRoundTripTest {

    private fun export(novel: NovelEntity, chapters: List<ChapterEntity?>, cover: ByteArray? = null): ByteArray =
        ByteArrayOutputStream().also { out ->
            runBlocking { EpubExporter.export(novel, chapters.size, out, cover) { chapters[it] } }
        }.toByteArray()

    private fun entries(epub: ByteArray): Map<String, String> = buildMap {
        ZipInputStream(ByteArrayInputStream(epub)).use { zis ->
            generateSequence { zis.nextEntry }.forEach { put(it.name, String(zis.readBytes(), Charsets.UTF_8)) }
        }
    }

    private fun longText(n: Int) = "Chapter text number $n goes on for a good while, with enough words in it to count as a chapter.\n\n* * *\n\n\"Well,\" they said, \"that is new.\""

    @Test
    fun aLongBookKeepsOrderTitlesTagsAndDescription() {
        val novel = NovelEntity(
            id = "long", sourceId = "local", externalId = "long",
            title = "Salt & <Iron>", author = "A \"Q\" Writer", synopsis = "First line.\nSecond & last.",
            tagsCsv = "Local,EPUB,Dark fantasy,Time loop"
        )
        val asked = ArrayList<Int>()
        val out = ByteArrayOutputStream()
        val count = 600
        val written = runBlocking {
            EpubExporter.export(novel, count, out) { i ->
                asked.add(i)
                // Every hundredth chapter was never saved on the phone.
                ChapterEntity(id = "c$i", novelId = "long", chapterIndex = i, title = "Chapter ${i + 1}: Q&A", cleanedContent = if (i % 100 == 50) "" else longText(i))
            }
        }
        assertEquals(count - 6, written)
        assertEquals((0 until count).toList(), asked)
        val files = entries(out.toByteArray())
        val xml = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        for ((name, text) in files) {
            if (!name.endsWith("ml") && !name.endsWith("opf") && !name.endsWith("ncx")) continue
            xml.newDocumentBuilder().parse(InputSource(StringReader(text.replace("<!DOCTYPE html>", ""))))
        }
        val opf = files.getValue("OEBPS/content.opf")
        assertTrue(opf.contains("<dc:subject>Dark fantasy</dc:subject>"))
        assertFalse(opf.contains("<dc:subject>EPUB</dc:subject>"))

        val parsed = EpubParser.parseBytes(out.toByteArray())
        assertFalse(parsed.autoHealedStructure)
        assertEquals("Salt & <Iron>", parsed.title)
        assertEquals("A \"Q\" Writer", parsed.author)
        assertEquals("First line. Second & last.", parsed.synopsis)
        assertEquals(count - 6, parsed.chapters.size)
        assertEquals("Chapter 1: Q&A", parsed.chapters[0].title)
        assertEquals("Chapter 600: Q&A", parsed.chapters.last().title)
        assertTrue(parsed.chapters[7].cleanedText.contains("number 7 goes on"))
    }

    @Test
    fun oddCharactersDontBreakTheFile() {
        val novel = NovelEntity(id = "odd", sourceId = "local", externalId = "odd", title = "Odd\u0000 title")
        val epub = export(novel, listOf(ChapterEntity(id = "a", novelId = "odd", chapterIndex = 0, title = "", cleanedContent = "Bell\u0007 and \uFFFF and enough other words to make this a proper chapter for the reader.")))
        val files = entries(epub)
        val page = files.getValue("OEBPS/chapter_0001.xhtml")
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(InputSource(StringReader(page.replace("<!DOCTYPE html>", ""))))
        assertTrue(page.contains("<h1>Chapter 1</h1>"))
        assertEquals("Odd title", EpubParser.parseBytes(epub).title)
    }

    @Test
    fun theCoverIsNamedForWhatItIs() {
        val novel = NovelEntity(id = "c", sourceId = "local", externalId = "c", title = "C")
        val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 1, 2)
        val files = entries(export(novel, listOf(ChapterEntity(id = "a", novelId = "c", chapterIndex = 0, title = "One", cleanedContent = longText(1))), png))
        assertTrue("OEBPS/cover.png" in files)
        assertTrue(files.getValue("OEBPS/content.opf").contains("media-type=\"image/png\" properties=\"cover-image\""))
    }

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

        val epubBytes = export(novel, chapters, fakeCover)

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
