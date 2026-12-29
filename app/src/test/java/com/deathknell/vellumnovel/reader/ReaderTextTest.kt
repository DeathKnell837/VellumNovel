package com.deathknell.vellumnovel.reader

import com.deathknell.vellumnovel.data.reader.AutoShelf
import com.deathknell.vellumnovel.data.reader.BookPage
import com.deathknell.vellumnovel.data.reader.ChapterText
import com.deathknell.vellumnovel.data.reader.LineMap
import com.deathknell.vellumnovel.data.reader.Paginator
import com.deathknell.vellumnovel.data.reader.ReadingMath
import com.deathknell.vellumnovel.data.reader.ReadingMeter
import com.deathknell.vellumnovel.data.reader.SpeechText
import com.deathknell.vellumnovel.data.reader.Spot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderTextTest {

    @Test
    fun paragraphsKeepTheirNumbersWhenALongOneIsCut() {
        val long = (1..400).joinToString(" ") { "Sentence number $it ends here." }
        val t = ChapterText("First.\n\n$long\n\n\n  Last one.  ")
        assertEquals(3, t.paragraphs.size)
        assertTrue("long paragraph is cut", t.blocks.size > 5)
        assertTrue(t.blocks.all { it.text.length <= ChapterText.MAX_BLOCK * 5 / 4 })
        assertEquals("Last one.", t.blocks.last().text)
        assertEquals(2, t.blocks.last().paragraph)
        // Every block says truly where it stands in its paragraph.
        for (b in t.blocks) assertEquals(b.text, t.paragraphs[b.paragraph].substring(b.start, b.end))
        // Cuts fall after a sentence.
        for (b in t.blocks.filter { it.paragraph == 1 }) assertTrue(b.text.endsWith("."))
        assertEquals(1, t.blocks.count { it.paragraph == 1 && it.endsParagraph })
    }

    @Test
    fun blockAndFractionFindTheSamePlace() {
        val t = ChapterText((1..50).joinToString("\n\n") { "Paragraph $it " + "word ".repeat(it) })
        for (f in listOf(0f, 0.13f, 0.5f, 0.77f, 1f)) {
            val (p, c) = t.placeAt(f)
            assertEquals(f, t.charsBefore(p, c).toFloat() / t.totalChars, 0.01f)
            val b = t.blocks[t.blockAt(p, c)]
            assertEquals(p, b.paragraph)
        }
        assertEquals(t.blocks.lastIndex, t.blockAt(999, 0))
        assertEquals(0, ChapterText("").blockAt(4, 2))
    }

    @Test
    fun aWallOfTextWithoutBreaksIsStillCut() {
        val t = ChapterText("x".repeat(9_000))
        assertTrue(t.blocks.size >= 6)
        assertEquals(9_000, t.blocks.sumOf { it.text.length })
    }

    @Test
    fun nearestParagraphWithWords() {
        val t = ChapterText("The lamp.\n\nNothing.\n\nNothing.\n\nA lamp again.\n\nNothing.")
        assertEquals(3, t.nearestWith("LAMP", 4))
        assertEquals(0, t.nearestWith("lamp", 1))
        assertEquals(2, t.nearestWith("ghost", 2))
    }

    @Test
    fun progressReachesBothEnds() {
        assertEquals(0f, ReadingMath.fraction(0, 300, 3000), 0f)
        assertEquals(1f, ReadingMath.fraction(2700, 3000, 3000), 0f)
        assertEquals(1f, ReadingMath.fraction(0, 200, 200), 0f)
        assertEquals(0.5f, ReadingMath.fraction(1350, 1650, 3000), 0.001f)
    }

    @Test
    fun opensAtTheExactLetterUnlessTheLibraryKnowsBetter() {
        val exact = Spot(4, 12, 87)
        assertEquals(exact, ReadingMath.openAt(4, exact, 10_000, Spot(4, 12), 10_300))
        assertEquals("a restored backup is newer", Spot(4, 30), ReadingMath.openAt(4, exact, 10_000, Spot(4, 30), 90_000))
        assertEquals("another chapter starts at its top", Spot(5), ReadingMath.openAt(5, exact, 10_000, Spot(4, 12), 10_300))
        assertEquals("nothing was read yet", Spot(0), ReadingMath.openAt(0, null, 0, Spot(0, 0), 0))
    }

    private class Lines(override val lineCount: Int, private val h: Float) : LineMap {
        override fun top(line: Int) = line * h
        override fun bottom(line: Int) = (line + 1) * h
        override fun startChar(line: Int) = line * 10
    }

    private fun pages(counts: List<Int>, height: Int = 100, title: Int = 0, gap: Int = 5): List<BookPage> {
        val out = ArrayList<BookPage>()
        Paginator(height, title, { gap }, { Lines(counts[it], 10f) }).paginate(counts.size, out::add)
        return out
    }

    @Test
    fun pagesHoldEveryLineOnceAndNeverOverflow() {
        val counts = listOf(3, 25, 1, 1, 9, 40, 2)
        val p = pages(counts, title = 30)
        assertTrue(p.first().hasTitle)
        assertEquals(1, p.count { it.hasTitle })
        for (page in p) assertTrue(page.parts.all { it.yPx + it.heightPx <= 100 })
        counts.forEachIndexed { b, n ->
            val shown = p.flatMap { it.parts }.filter { it.block == b }
            assertEquals("block $b", n * 10, shown.sumOf { it.heightPx })
            var next = 0
            for (s in shown) {
                assertEquals(next, s.topPx)
                next += s.heightPx
            }
        }
    }

    @Test
    fun aLineTallerThanThePageStillGetsAPage() {
        val p = pages(listOf(2), height = 6)
        assertEquals(2, p.size)
    }

    @Test
    fun noLonelyFirstLineAtTheFoot() {
        // Nine lines leave room for one more, which would stand alone.
        val p = pages(listOf(9, 6), gap = 0)
        assertEquals(1, p[0].parts.size)
        assertEquals(6 * 10, p[1].parts.single().heightPx)
    }

    @Test
    fun anEmptyChapterIsOnePage() = assertEquals(1, pages(emptyList()).size)

    @Test
    fun pageOfAPlace() {
        val p = pages(listOf(25, 5))
        assertEquals(0, Paginator.pageOf(p, 0, 0))
        assertEquals(0, Paginator.pageOf(p, 0, 99))
        assertEquals(1, Paginator.pageOf(p, 0, 100))
        assertEquals(2, Paginator.pageOf(p, 1, 0))
    }

    @Test
    fun timeCountsOnlyWhileSomethingMoves() {
        val m = ReadingMeter(idleAfterMs = 60_000)
        m.resume(0)
        m.moveTo(0, 1, 0)
        m.moveTo(50_000, 1, 200)
        m.pause(1_000_000) // fell asleep: one idle limit counts, not a quarter of an hour
        m.touch(1_200_000) // not in front
        val r = m.take(1_200_000)!!
        assertEquals(110, r.seconds)
        assertEquals(200, r.words)
        assertNull(m.take(1_300_000))
    }

    @Test
    fun wordsCountOnceAndNotForJumps() {
        val m = ReadingMeter()
        m.resume(0)
        m.moveTo(0, 0, 0)
        m.moveTo(60_000, 0, 300)
        m.moveTo(61_000, 0, 100) // back up
        m.moveTo(90_000, 0, 350) // down again: only 50 are new
        m.jump(0, 5_000)
        m.moveTo(120_000, 0, 5_100)
        m.moveTo(121_000, 0, 9_000) // too far in one go to have been read
        assertEquals(450, m.take(150_000)!!.words)
    }

    @Test
    fun flickingThroughPagesIsNotReading() {
        val m = ReadingMeter()
        m.resume(0)
        m.moveTo(0, 0, 0)
        for (i in 1..20) m.moveTo(i * 300L, 0, i * 500)
        assertEquals(6 * 16, m.take(6_000)!!.words)
    }

    @Test
    fun aChapterFinishesOnce() {
        val m = ReadingMeter()
        m.resume(0)
        m.moveTo(0, 3, 0)
        m.moveTo(60_000, 3, 600)
        m.endOf(120_000, 3, 900)
        m.moveTo(121_000, 4, 40)
        m.endOf(122_000, 3, 900)
        val r = m.take(123_000)!!
        assertEquals(1, r.chapters)
        assertEquals(940, r.words)
    }

    @Test
    fun shelves() {
        assertEquals(AutoShelf.READING, AutoShelf.onOpen(AutoShelf.PLAN))
        for (s in listOf(1L, 3L, 4L, 5L, 77L)) assertNull(AutoShelf.onOpen(s))
        assertEquals(AutoShelf.COMPLETED, AutoShelf.onChapterEnd(1L, isLastChapter = true, bookIsWhole = true))
        assertNull(AutoShelf.onChapterEnd(1L, isLastChapter = true, bookIsWhole = false))
        assertEquals(AutoShelf.READING, AutoShelf.onChapterEnd(AutoShelf.ON_HOLD, isLastChapter = false, bookIsWhole = true))
        assertEquals(AutoShelf.COMPLETED, AutoShelf.onChapterEnd(AutoShelf.ON_HOLD, isLastChapter = true, bookIsWhole = true))
        for (s in listOf(3L, 5L, 77L)) assertNull(AutoShelf.onChapterEnd(s, isLastChapter = true, bookIsWhole = true))
        assertTrue(AutoShelf.isWhole("royalroad", "Completed"))
        assertTrue(AutoShelf.isWhole("local", "Local"))
        assertTrue(!AutoShelf.isWhole("royalroad", "Ongoing"))
    }

    @Test
    fun sentencesKnowTheirPlace() {
        val para = "\"Mr. Vane left,\" she said. \"Did he?\" It cost 3.5 marks! wait... No.\nNew line"
        val s = SpeechText.sentences(7, para)
        assertEquals(listOf("\"Mr. Vane left,\" she said.", "\"Did he?\"", "It cost 3.5 marks! wait...", "No.", "New line"), s.map { it.text })
        for (x in s) assertEquals(x.text, para.substring(x.start, x.end))
        assertTrue(s.all { it.paragraph == 7 })
        assertTrue(SpeechText.sentences(listOf("* * *", "Go.")).single().paragraph == 1)
        val list = SpeechText.sentences(listOf("One. Two. Three.", "Four."))
        assertEquals(1, SpeechText.indexAt(list, 0, 5))
        assertEquals(3, SpeechText.indexAt(list, 1, 0))
        assertEquals(3, SpeechText.indexAt(list, 9, 0))
    }

    @Test
    fun endlessSentencesAreCut() {
        val s = SpeechText.sentences(0, "word ".repeat(2_000))
        assertTrue(s.size > 8 && s.all { it.text.length <= 900 })
    }
}
