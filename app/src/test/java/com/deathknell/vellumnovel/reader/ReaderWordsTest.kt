package com.deathknell.vellumnovel.reader

import com.deathknell.vellumnovel.data.local.ChapterRow
import com.deathknell.vellumnovel.data.reader.QuoteRange
import com.deathknell.vellumnovel.data.reader.ReaderProblem
import com.deathknell.vellumnovel.ui.screens.reader.NextStep
import com.deathknell.vellumnovel.ui.screens.reader.bookShare
import com.deathknell.vellumnovel.ui.screens.reader.chaptersMatching
import com.deathknell.vellumnovel.ui.screens.reader.wordsFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderWordsTest {
    private val line = "The clerk's lamp went out. \"Well,\" he said."

    private fun words(r: IntRange?) = r?.let { line.substring(it.first, it.last + 1) }

    @Test
    fun tapsPickAWordThenAStretch() {
        val lamp = line.indexOf("lamp")
        val one = QuoteRange.afterTap(line, null, lamp + 1)
        assertEquals("lamp", words(one))
        assertTrue(QuoteRange.isOneWord(line, one!!))
        val more = QuoteRange.afterTap(line, one, line.indexOf("clerk"))
        assertEquals("clerk's lamp", words(more))
        assertFalse(QuoteRange.isOneWord(line, more!!))
        assertEquals("a third tap starts again", "said", words(QuoteRange.afterTap(line, more, line.indexOf("said"))))
        assertNull("the same word again lets go", QuoteRange.afterTap(line, one, lamp))
        assertEquals("a tap in the quote marks keeps what was picked", one, QuoteRange.afterTap(line, one, line.indexOf('"')))
        assertNull(QuoteRange.wordAt("", 0))
    }

    @Test
    fun oldHighlightsCoverTheWholeParagraph() {
        assertTrue(QuoteRange.isWhole(line, QuoteRange.of(line, line)))
        assertTrue("words that were cleaned away", QuoteRange.isWhole(line, QuoteRange.of(line, "not in the text")))
        assertTrue(QuoteRange.isWhole(line, QuoteRange.of(line, "")))
        assertEquals("lamp went", words(QuoteRange.of(line, " lamp went ")))
        assertFalse(QuoteRange.isWhole(line, QuoteRange.of(line, "lamp went")))
    }

    @Test
    fun everyProblemHasPlainWordsAndOneStep() {
        val banned = Regex("http|cloudflare|cache|parse|error|exception|\\d{3}|!|—", RegexOption.IGNORE_CASE)
        for (kind in ReaderProblem.Kind.entries) for (url in listOf("", "https://example.org/1")) {
            val w = wordsFor(ReaderProblem(kind, "Example", url))
            assertFalse("$kind: ${w.title} ${w.text}", banned.containsMatchIn(w.title + w.text))
            if (url.isEmpty() && kind != ReaderProblem.Kind.SITE_CHECK) assertTrue("$kind has no page to open", w.step != NextStep.OPEN_SITE)
        }
        assertEquals(NextStep.TRY_AGAIN, wordsFor(ReaderProblem(ReaderProblem.Kind.OFFLINE)).step)
        assertEquals(NextStep.OPEN_SITE, wordsFor(ReaderProblem(ReaderProblem.Kind.SITE_CHECK, "Example", "https://example.org")).step)
    }

    @Test
    fun chaptersAreFoundByNumberAndName() {
        val rows = (0 until 30).map { ChapterRow("c$it", "n", it, "Chapter ${it + 1}: ${if (it == 20) "The 3 doors" else "Rain"}", "", true, false, 10, 0L) }
        assertEquals(30, chaptersMatching(rows, " ").size)
        assertEquals("the chapter with that number comes first", listOf(2, 12, 20, 22), chaptersMatching(rows, "3").map { it.index }.filter { it != 29 })
        assertEquals(listOf(20), chaptersMatching(rows, "DOORS").map { it.index })
    }

    @Test
    fun bookShareIsReadable() {
        assertEquals("At the start of the book", bookShare(0f))
        assertEquals("0.4% of the book", bookShare(0.004f))
        assertEquals("47% of the book", bookShare(0.479f))
        assertEquals("All of the book read", bookShare(1f))
    }
}
