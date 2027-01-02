package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.content.ContentScanState
import com.deathknell.vellumnovel.data.engine.TextFixProgress
import com.deathknell.vellumnovel.data.engine.WordSwaps
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.AppThemeMode
import com.deathknell.vellumnovel.data.local.DayReading
import com.deathknell.vellumnovel.data.local.ReadingStats
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import com.deathknell.vellumnovel.ui.screens.more.MoreLines
import com.deathknell.vellumnovel.ui.screens.more.WordChange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The sums and words behind the pages that More opens. */
class PagesTest {
    private val today = LocalDate.of(2026, 3, 2)

    @Test
    fun aWeekHasSevenDaysAlsoOverTheEndOfAMonth() {
        val week = ReadingStats.lastDays(listOf(DayReading("2026-02-28", 600, 2000, 1), DayReading("2025-01-01", 9, 9, 9)), today, 7)
        assertEquals("2026-02-24", week.first().dateIso)
        assertEquals("2026-03-02", week.last().dateIso)
        assertEquals(listOf(0L, 0L, 0L, 0L, 600L, 0L, 0L), week.map { it.seconds })
    }

    @Test
    fun countsDaysInARowAndForgivesAMorningWithoutReading() {
        val days = listOf("2026-03-01", "2026-02-28", "2026-02-27", "2026-02-20")
        assertEquals(3, ReadingStats.daysInARow(days, today))
        assertEquals(4, ReadingStats.daysInARow(days + "2026-03-02", today))
        assertEquals(0, ReadingStats.daysInARow(days, today.plusDays(1)))
        assertEquals(0, ReadingStats.daysInARow(emptyList(), today))
    }

    @Test
    fun writesTimeTheWayPeopleSayIt() {
        assertEquals("0 min", ReadingStats.time(0))
        assertEquals("Less than a minute", ReadingStats.time(59))
        assertEquals("45 min", ReadingStats.time(45 * 60 + 30))
        assertEquals("2 h", ReadingStats.time(7200))
        assertEquals("2 h 5 min", ReadingStats.time(7500))
    }

    @Test
    fun aWordChangeSurvivesTheDatabaseAndBack() {
        val changes = listOf(
            WordChange(id = 3, find = "Lin", put = "Lynn"),
            WordChange(id = 4, find = "Lin", put = "", novelId = "b1", insideWords = true, sameCase = true, enabled = false),
            WordChange(id = 5, find = "Lv\\.? (\\d+)", put = "Level $1", isPattern = true),
            WordChange(id = 6, find = "\\(.*?\\)", isPattern = true, label = "Notes in brackets")
        )
        for (c in changes) assertEquals(c, WordChange.of(c.toRule()))
        val (text, n) = WordSwaps.apply("Lin saw Linen. lin left.", listOf(changes[0].toRule()))
        assertEquals("Lynn saw Linen. Lynn left.", text)
        assertEquals(2, n)
    }

    @Test
    fun aWordChangeThatDoesNothingOrCannotWorkIsNotSaved() {
        assertFalse(WordChange(find = "  ").canSave)
        assertFalse(WordChange(find = "same ", put = "same").canSave)
        assertTrue(WordChange(find = "gone").canSave)
        assertNull(WordChange(find = "(open").problem)
        assertNotNull(WordChange(find = "(open", isPattern = true).problem)
        assertFalse(WordChange(find = "(a+)+b", isPattern = true).canSave)
    }

    @Test
    fun hidesTheExamplesOfOlderVersionsUntilSomeoneUsedThem() {
        val example = ReplaceRuleEntity(pattern = "`", replacement = "’", enabled = false)
        val mine = ReplaceRuleEntity(pattern = "Lin", replacement = "Lynn", enabled = false)
        assertEquals(listOf(mine), WordChange.own(listOf(example, mine)))
        assertEquals(1, WordChange.own(listOf(example.copy(enabled = true))).size)
    }

    @Test
    fun saysWhereAWordChangeWorks() {
        fun line(put: String, id: String?) = WordChange.line(ReplaceRuleEntity(novelId = id, pattern = "Lin", replacement = put)) { if (it == "b1") "The Tower" else null }
        assertEquals("Shown as Lynn\nIn every book", line("Lynn", null))
        assertEquals("Left out\nOnly in The Tower", line("", "b1"))
        assertEquals("Shown as Lynn\nOnly in a book you removed", line("Lynn", "b2"))
    }

    @Test
    fun theMorePageSaysHowThingsStand() {
        val idle = ContentScanState()
        assertEquals("Find the NSFW books in your library", MoreLines.sorting(idle, 0, 0, 0))
        assertEquals("No NSFW books found", MoreLines.sorting(idle, 0, 0, 195))
        assertEquals("49 NSFW, 1 needs your answer", MoreLines.sorting(idle, 49, 1, 195))
        assertEquals("Sorting, book 12 of 195", MoreLines.sorting(ContentScanState(running = true, done = 11, total = 195), 3, 1, 11))
        assertEquals("Scribble Hub wants you to open it once", MoreLines.sources(3, 0, 0, listOf("Scribble Hub")))
        assertEquals("All are off", MoreLines.sources(0, 0, 0, emptyList()))
        assertEquals("12 for novels, 3 for shows", MoreLines.sources(12, 0, 3, emptyList()))
        assertEquals("Last backup: never", MoreLines.backup(0, 1_000_000_000L))
        assertEquals("Last backup: 3 days ago", MoreLines.backup(1L, 3 * 86_400_000L + 2))
        assertFalse("never" in MoreLines.backup(null, 1L))
        assertEquals("On, 2 word changes", MoreLines.textFixes(TextFixProgress(), true, 2))
        assertEquals("Off", MoreLines.textFixes(TextFixProgress(), false, 2))
        assertEquals("Nothing to count yet", MoreLines.stats(0, 0))
    }

    @Test
    fun theThemeFollowsThePhoneOnlyWhenAsked() {
        val p = AppPreferences(themeMode = AppThemeMode.SEPIA_TEA, darkTheme = AppThemeMode.AMOLED_MIDNIGHT, lightTheme = AppThemeMode.SEPIA_TEA)
        assertEquals(AppThemeMode.SEPIA_TEA, p.themeFor(phoneIsDark = true))
        assertEquals(AppThemeMode.AMOLED_MIDNIGHT, p.copy(followPhone = true).themeFor(phoneIsDark = true))
        assertEquals(AppThemeMode.SEPIA_TEA, p.copy(followPhone = true).themeFor(phoneIsDark = false))
    }
}
