package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.engine.BookImportException
import com.deathknell.vellumnovel.data.engine.ChapterStage
import com.deathknell.vellumnovel.data.engine.EpubParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EpubReadingTest {

    private fun <T> withBook(book: DemoEpub, block: (File) -> T): T {
        val file = File.createTempFile("demo", ".epub")
        return try {
            book.writeTo(file)
            block(file)
        } finally {
            file.delete()
        }
    }

    @Test
    fun readsTagsAndSeries() = withBook(
        DemoEpub(
            subjects = listOf("Fantasy, Dark fantasy", "Local", "Horror/Mystery"),
            extraMeta = """<meta name="calibre:series" content="Nine Doors"/>"""
        )
    ) { file ->
        val expected = listOf("Fantasy", "Dark Fantasy", "Horror", "Mystery", "Series: Nine Doors")
        assertEquals(expected.map { it.lowercase() }, EpubParser.parseFile(file).tags.map { it.lowercase() })
        assertEquals(expected.map { it.lowercase() }, EpubParser.readTags(file).map { it.lowercase() })
    }

    @Test
    fun followsTheSpineAndNotTheFileOrder() = withBook(DemoEpub(chapters = 12, reverseFiles = true)) { file ->
        val titles = EpubParser.parseFile(file).chapters.map { it.title }
        assertEquals((1..12).map { "Chapter $it" }, titles)
    }

    @Test
    fun takesTheCoverFromTheCoverPage() = withBook(DemoEpub(chapters = 5, coverPageOnly = true)) { file ->
        val book = EpubParser.parseFile(file)
        assertArrayEquals(DemoEpub.IMAGE, book.coverBytes)
        assertEquals("the cover page is not a chapter", 5, book.chapters.size)
    }

    @Test
    fun saysWhenABookIsLocked() = withBook(DemoEpub(lockedPages = true)) { file ->
        val error = runCatching { EpubParser.parseFile(file) }.exceptionOrNull()
        assertEquals(BookImportException.LOCKED, error?.message)
    }

    @Test
    fun aWholeBookOnOnePageBecomesChapters() = withBook(DemoEpub(chapters = 1, wordsEach = 24_000, headingsInside = 8)) { file ->
        val chapters = EpubParser.parseFile(file).chapters
        assertEquals(8, chapters.size)
        assertTrue(chapters[3].title.startsWith("Chapter 4"))
    }

    @Test
    fun fiveThousandChaptersStayOutOfMemory() = withBook(DemoEpub(chapters = 5_000, wordsEach = 1_500)) { file ->
        val stageFile = File.createTempFile("stage", ".bin")
        var peak = 0L
        fun used(): Long = Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
        System.gc()
        val before = used()
        ChapterStage(stageFile).use { stage ->
            EpubParser.readBook(file) { chapter ->
                stage.add(chapter)
                if (stage.count % 500 == 0) {
                    System.gc()
                    peak = maxOf(peak, used() - before)
                }
            }
            assertEquals(5_000, stage.count)
            assertEquals("Chapter 1", stage.firstTitle)
            assertEquals("Chapter 5000", stage.lastTitle)
            var next = 0
            runBlocking {
                stage.forEachBatch { start, batch ->
                    assertEquals(next, start)
                    batch.forEachIndexed { i, ch -> assertEquals("Chapter ${start + i + 1}", ch.title) }
                    next += batch.size
                }
            }
            assertEquals(5_000, next)
        }
        // The text alone is about 45 MB. Held memory has to stay far below that.
        assertTrue("held ${peak / 1_000_000} MB", peak < 25_000_000L)
        assertTrue(!stageFile.exists())
    }
}
