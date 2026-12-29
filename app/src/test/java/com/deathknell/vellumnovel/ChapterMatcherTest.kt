package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.migration.ChapterMatch
import com.deathknell.vellumnovel.data.migration.ChapterMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterMatcherTest {

    @Test
    fun readsNumbersFromTitles() {
        assertEquals(48, ChapterMatcher.numberIn("Chapter 48: The Door"))
        assertEquals(48, ChapterMatcher.numberIn("Volume 3 Chapter 48"))
        assertEquals(7, ChapterMatcher.numberIn("ch. 7"))
        assertEquals(12, ChapterMatcher.numberIn("12. Rain"))
        assertNull(ChapterMatcher.numberIn("Prologue"))
        assertNull(ChapterMatcher.numberIn("The 100th night"))
    }

    @Test
    fun numbersThatBeginAgainAreNotUsed() {
        assertNull(ChapterMatcher.numbersOf(listOf("Chapter 1", "Chapter 2", "Chapter 1", "Chapter 2")))
        assertEquals(listOf(null, 1, 2, 3, 4), ChapterMatcher.numbersOf(listOf("Prologue", "Chapter 1", "Chapter 2", "Chapter 3", "Chapter 4")))
    }

    @Test
    fun aPrologueShiftsEverythingByOne() {
        val old = (1..20).map { "Chapter $it" }
        val new = listOf("Prologue") + (1..25).map { "Chapter $it: Name $it" }
        val m = ChapterMatcher.align(old, new)
        assertEquals(ChapterMatch(1, true), m[0])
        assertEquals(ChapterMatch(20, true), m[19])
    }

    @Test
    fun namesWinWhenSitesCountDifferently() {
        val names = listOf("Rain", "The ledger", "Nine doors", "Low tide", "Ash and salt", "A borrowed name")
        val old = names.mapIndexed { i, n -> "Chapter ${i + 1}: $n" }
        val new = listOf("Chapter 1: Foreword") + names.mapIndexed { i, n -> "Chapter ${i + 2} - $n" }
        val m = ChapterMatcher.align(old, new)
        // "Rain" is short but its whole neighbourhood is known, so its place still comes out right.
        assertEquals(listOf(1, 2, 3, 4, 5, 6), m.map { it!!.newIndex })
        assertTrue(m[1]!!.sure)
    }

    @Test
    fun withoutNumbersOrNamesThePlaceCounts() {
        val m = ChapterMatcher.align(List(5) { "Untitled" }, List(3) { "Part" })
        assertEquals(ChapterMatch(0, false), m[0])
        assertEquals(ChapterMatch(2, false), m[2])
        assertNull(m[3])
    }

    @Test
    fun matchesNeverGoBackwards() {
        val old = listOf("Rainfall", "Low tide", "Nine doors", "The ledger")
        val new = listOf("The ledger", "Rainfall", "Low tide", "Nine doors", "Epilogue one", "Epilogue two")
        val m = ChapterMatcher.align(old, new)
        assertEquals(listOf(1, 2, 3, 4), m.map { it!!.newIndex })
    }

    @Test
    fun aLongBookIsQuick() {
        val old = (1..3000).map { "Chapter $it: Name $it" }
        val started = System.nanoTime()
        val m = ChapterMatcher.align(old, old)
        assertEquals(2999, m.last()!!.newIndex)
        assertTrue((System.nanoTime() - started) / 1_000_000 < 3_000)
    }
}
