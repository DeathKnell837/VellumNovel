package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.engine.ChapterAutoSplitter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterAutoSplitterTest {

    @Test
    fun splitsStandardChapterHeadingsAndPrologue() {
        val para = "Once upon a time there was a quiet coastal town filled with old lanterns and salt winds. " +
            "Sailors returned each evening carrying stories from far beyond the reefs."
        val text = """
            *** START OF THE PROJECT GUTENBERG EBOOK TEST ***

            Prologue
            $para

            Chapter 1: The Harbor
            $para

            CHAPTER II
            $para

            Epilogue
            $para

            *** END OF THE PROJECT GUTENBERG EBOOK TEST ***
        """.trimIndent()

        val chapters = ChapterAutoSplitter.split(text)
        assertEquals(4, chapters.size)
        assertTrue(chapters[0].title.startsWith("Prologue"))
        assertTrue(chapters[1].title.startsWith("Chapter 1"))
        assertTrue(chapters[2].title.startsWith("CHAPTER II"))
        assertTrue(chapters[3].title.startsWith("Epilogue"))
    }

    @Test
    fun splitsVeryLongChapterlessTextIntoBalancedParts() {
        val paragraph = (1..120).joinToString(" ") { "word$it" }
        val longBook = (1..60).joinToString("\n\n") { paragraph } // ~7200 words
        val chapters = ChapterAutoSplitter.split(longBook, maxWordsPerChunk = 2500)
        assertTrue(chapters.size >= 3)
        assertEquals("Part 1", chapters.first().title)
    }
}
