package com.deathknell.vellumnovel.data.local

import java.time.LocalDate

data class DayReading(
    val dateIso: String,
    val seconds: Long,
    val words: Long,
    val chapters: Long
)

data class BookReading(
    val novelId: String,
    val title: String,
    val coverUrl: String?,
    val localCoverPath: String?,
    val seconds: Long
)

object ReadingStats {
    /** [count] days ending today, oldest first, with zeros for days without reading. */
    fun lastDays(days: List<DayReading>, today: LocalDate, count: Int): List<DayReading> {
        val byDate = days.associateBy { it.dateIso }
        return (count - 1 downTo 0).map { back ->
            val date = today.minusDays(back.toLong()).toString()
            byDate[date] ?: DayReading(date, 0L, 0L, 0L)
        }
    }

    /** Days with reading without a gap. A day that has only just begun does not break the row. */
    fun daysInARow(dates: Collection<String>, today: LocalDate): Int {
        val read = dates.toHashSet()
        var day = if (today.toString() in read) today else today.minusDays(1)
        var count = 0
        while (day.toString() in read) {
            count++
            day = day.minusDays(1)
        }
        return count
    }

    /** "45 min", "2 h 5 min", "less than a minute". */
    fun time(seconds: Long): String {
        val minutes = seconds / 60
        return when {
            seconds <= 0 -> "0 min"
            minutes < 1 -> "Less than a minute"
            minutes < 60 -> "$minutes min"
            minutes % 60 == 0L || minutes >= 6000 -> "${"%,d".format(minutes / 60)} h"
            else -> "${minutes / 60} h ${minutes % 60} min"
        }
    }
}
