package com.deathknell.vellumnovel.ui.screens

import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.RecentChapterUpdate
import com.deathknell.vellumnovel.data.local.Shelves
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Everything of one day, under one heading. */
data class DayGroup<T>(val day: LocalDate, val label: String, val items: List<T>)

/** The chapters of one novel that came in on one day and were not read yet, first chapter first. */
data class NewChapters(val novel: NovelEntity, val chapters: List<RecentChapterUpdate>) {
    val first: RecentChapterUpdate get() = chapters.first()

    val summary: String
        get() = if (chapters.size == 1) first.chapterTitle.ifBlank { "Chapter ${first.chapterIndex + 1}" }
        else "%,d new chapters".format(Locale.US, chapters.size)

    val startsAt: String?
        get() = if (chapters.size == 1) null else "From chapter %,d".format(Locale.US, first.chapterIndex + 1)
}

fun dayLabel(day: LocalDate, today: LocalDate): String {
    val ago = ChronoUnit.DAYS.between(day, today)
    return when {
        ago <= 0L -> "Today"
        ago == 1L -> "Yesterday"
        ago < 7L -> day.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH))
        day.year == today.year -> day.format(DateTimeFormatter.ofPattern("MMMM d", Locale.ENGLISH))
        else -> day.format(DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH))
    }
}

private fun <T> List<T>.byDay(now: Long, zone: ZoneId, timeOf: (T) -> Long): List<DayGroup<T>> {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return groupBy { Instant.ofEpochMilli(timeOf(it)).atZone(zone).toLocalDate() }
        .toSortedMap(compareByDescending { it })
        .map { (day, items) -> DayGroup(day, dayLabel(day, today), items) }
}

fun readLately(books: List<NovelEntity>, hidden: Set<String>, now: Long, zone: ZoneId = ZoneId.systemDefault()): List<DayGroup<NovelEntity>> =
    books.filter { it.lastReadAt > 0L && it.id !in hidden }.sortedByDescending { it.lastReadAt }.byDay(now, zone) { it.lastReadAt }

fun newChapters(updates: List<RecentChapterUpdate>, hidden: Set<String>, now: Long, zone: ZoneId = ZoneId.systemDefault()): List<DayGroup<NewChapters>> =
    updates.filter { !it.isRead && it.novelId !in hidden }
        .byDay(now, zone) { it.updatedAt }
        .map { day ->
            val novels = day.items.groupBy { it.novelId }.values.map { found ->
                val one = found.first()
                NewChapters(
                    novel = NovelEntity(
                        id = one.novelId,
                        sourceId = one.sourceId,
                        externalId = one.novelId,
                        title = one.novelTitle,
                        coverUrl = one.coverUrl,
                        localCoverPath = one.localCoverPath
                    ),
                    chapters = found.sortedBy { it.chapterIndex }
                )
            }
            DayGroup(day.day, day.label, novels)
        }

/** Where a tap leads: the reader, or the book's page when there is nothing to read yet. */
fun canGoOn(book: NovelEntity): Boolean = book.totalChapters > 0 && !book.isTrackedOnly

fun placeLine(book: NovelEntity): String = when {
    book.isTrackedOnly -> "Needs its file"
    book.totalChapters <= 0 -> "No chapters yet"
    book.categoryId == Shelves.FINISHED -> "Finished"
    else -> "Chapter %,d of %,d".format(Locale.US, (book.lastReadChapterIndex + 1).coerceAtMost(book.totalChapters), book.totalChapters)
}
