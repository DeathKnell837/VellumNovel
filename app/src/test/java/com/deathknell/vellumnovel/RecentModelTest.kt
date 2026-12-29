package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.RecentChapterUpdate
import com.deathknell.vellumnovel.ui.screens.dayLabel
import com.deathknell.vellumnovel.ui.screens.newChapters
import com.deathknell.vellumnovel.ui.screens.readLately
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

class RecentModelTest {
    private fun at(day: Int, hour: Int) = LocalDateTime.of(2026, 3, day, hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private val now = at(20, 12)

    private fun book(id: String, readAt: Long) = NovelEntity(id = id, sourceId = "local", externalId = id, title = id, lastReadAt = readAt)
    private fun update(novel: String, chapter: Int, at: Long, read: Boolean = false) =
        RecentChapterUpdate("$novel$chapter", novel, novel, null, null, "royalroad", chapter, "Rain", false, read, at)

    @Test
    fun daysHavePlainNames() {
        val today = LocalDate.of(2026, 3, 20)
        assertEquals(
            listOf("Today", "Yesterday", "Saturday", "March 13", "December 31, 2025"),
            listOf(today, today.minusDays(1), today.minusDays(6), today.minusDays(7), LocalDate.of(2025, 12, 31)).map { dayLabel(it, today) }
        )
    }

    @Test
    fun booksAreGroupedByDayNewestFirst() {
        val days = readLately(listOf(book("a", at(19, 23)), book("b", at(20, 1)), book("c", at(20, 9)), book("never", 0), book("secret", now)), setOf("secret"), now, ZoneOffset.UTC)
        assertEquals(listOf("Today" to listOf("c", "b"), "Yesterday" to listOf("a")), days.map { d -> d.label to d.items.map { it.id } })
    }

    @Test
    fun newChaptersOfOneNovelAreOneRow() {
        val days = newChapters(
            listOf(update("a", 12, now), update("a", 11, now), update("a", 10, now, read = true), update("b", 3, now), update("a", 9, at(18, 5))),
            emptySet(), now, ZoneOffset.UTC
        )
        assertEquals(listOf(2, 1), days.map { it.items.size })
        assertEquals(listOf(11, 12), days[0].items[0].chapters.map { it.chapterIndex })
        assertEquals("2 new chapters, From chapter 12", days[0].items[0].run { "$summary, $startsAt" })
        assertEquals("Rain", days[0].items[1].summary)
    }
}
