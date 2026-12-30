package com.deathknell.vellumnovel.ui.screens.novel

import com.deathknell.vellumnovel.data.local.ChapterRow
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.ContentRatingEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.Shelves
import com.deathknell.vellumnovel.data.migration.ChapterMatcher
import com.deathknell.vellumnovel.data.repository.BookJob
import com.deathknell.vellumnovel.data.repository.DownloadProgress
import com.deathknell.vellumnovel.data.sources.NovelReview
import com.deathknell.vellumnovel.data.sources.NovelRichStats
import java.text.NumberFormat
import java.util.Locale

/** The chapters of one book, without their text, and the number each one goes by. */
class ChapterList(val rows: List<ChapterRow>, private val ownNumbers: List<Int?>?) {
    val size: Int get() = rows.size
    val readCount: Int = rows.count { it.isRead }
    val savedCount: Int = rows.count { it.isDownloaded }
    val words: Long = rows.sumOf { it.wordCount.toLong() }

    /** The number in the title, or the place in the list when titles don't count up. Null for a prologue. */
    fun numberAt(position: Int): Int? = if (ownNumbers != null) ownNumbers[position] else position + 1

    fun positionOf(chapterIndex: Int): Int {
        if (rows.getOrNull(chapterIndex)?.chapterIndex == chapterIndex) return chapterIndex
        return rows.indexOfFirst { it.chapterIndex == chapterIndex }
    }

    /** The chapter with this number, or the last one before it. */
    fun positionOfNumber(number: Int): Int {
        var best = 0
        for (i in rows.indices) {
            val n = numberAt(i) ?: continue
            if (n > number) break
            best = i
        }
        return best
    }

    val lastNumber: Int get() = rows.indices.reversed().firstNotNullOfOrNull { numberAt(it) } ?: size

    companion object {
        fun of(rows: List<ChapterRow>) = ChapterList(rows, ChapterMatcher.numbersOf(rows.map { it.title }))
    }
}

data class SiteInfo(
    val name: String,
    /** Chapters come from a site and can be fetched again. */
    val online: Boolean,
    /** The site or the reader's own source is no longer in the app. */
    val gone: Boolean = false,
    val hasReviews: Boolean = false
)

/** How the last talk with the site went. */
sealed interface SiteState {
    data object Quiet : SiteState
    data object Asking : SiteState
    data class NeedsCheck(val url: String, val siteName: String, val adultQuestion: Boolean = false) : SiteState
    data object NoAnswer : SiteState
}

data class ReviewsUi(
    val items: List<NovelReview> = emptyList(),
    val loading: Boolean = false,
    val loadedOnce: Boolean = false,
    val mayHaveMore: Boolean = false,
    val state: SiteState = SiteState.Quiet
)

data class NovelPageUi(
    val novel: NovelEntity,
    /** Null until the database has answered. */
    val chapters: ChapterList?,
    val site: SiteInfo,
    val siteState: SiteState = SiteState.Quiet,
    val stats: NovelRichStats? = null,
    val shelfName: String? = null,
    val rating: ContentRatingEntity? = null,
    /** Names of its NSFW categories. */
    val nsfwKinds: List<String> = emptyList(),
    val download: DownloadProgress? = null,
    val job: BookJob? = null,
    val fileName: String? = null,
    val reviews: ReviewsUi = ReviewsUi()
) {
    val canSaveOffline: Boolean get() = site.online && !site.gone
}

enum class ReadKind { START, CONTINUE, AGAIN, CHOOSE_FILE, MOVE, WAIT }

/** The one main button. [chapterIndex] is the chapter it opens. */
data class ReadButton(val label: String, val kind: ReadKind, val chapterIndex: Int = 0)

fun isStarted(novel: NovelEntity): Boolean = novel.lastReadAt > 0L || novel.lastReadChapterIndex > 0

fun readButton(novel: NovelEntity, chapters: ChapterList?, site: SiteInfo): ReadButton {
    if (novel.isTrackedOnly) return ReadButton("Choose the book file", ReadKind.CHOOSE_FILE)
    if (chapters == null) return ReadButton(if (isStarted(novel)) "Continue" else "Start reading", ReadKind.WAIT)
    if (chapters.size == 0) return when {
        !site.online -> ReadButton("Choose the book file", ReadKind.CHOOSE_FILE)
        site.gone -> ReadButton("Move to another source", ReadKind.MOVE)
        else -> ReadButton("No chapters yet", ReadKind.WAIT)
    }
    if (!isStarted(novel)) return ReadButton("Start reading", ReadKind.START, chapters.rows.first().chapterIndex)
    var at = chapters.positionOf(novel.lastReadChapterIndex)
    if (at < 0) at = novel.lastReadChapterIndex.coerceIn(0, chapters.size - 1)
    // Always the exact place. A read mark does not say that the end was reached: 1.4.0 set it on opening a chapter.
    if (at == chapters.size - 1 && chapters.rows[at].isRead && novel.categoryId == Shelves.FINISHED) {
        return ReadButton("Read again", ReadKind.AGAIN, chapters.rows.first().chapterIndex)
    }
    val number = chapters.numberAt(at)
    return ReadButton(
        label = if (number != null) "Continue, chapter $number" else "Continue reading",
        kind = ReadKind.CONTINUE,
        chapterIndex = chapters.rows[at].chapterIndex
    )
}

/** Positions in [list] to show, in the order they are shown. */
fun visibleChapters(list: ChapterList, unreadOnly: Boolean, newestFirst: Boolean, query: String, savedOnly: Boolean = false): List<Int> {
    val q = query.trim()
    val number = q.toIntOrNull()
    val found = list.rows.indices.filter { i ->
        val row = list.rows[i]
        (!unreadOnly || !row.isRead) && (!savedOnly || row.isDownloaded) &&
            (q.isEmpty() || (number != null && list.numberAt(i) == number) || row.title.contains(q, ignoreCase = true))
    }
    val ordered = if (newestFirst) found.asReversed() else found
    if (number == null) return ordered
    // "12" also stands in "Chapter 112". The chapter that is meant comes first.
    val (exact, rest) = ordered.partition { list.numberAt(it) == number }
    return exact + rest
}

private val knownStatuses = mapOf(
    "completed" to "Completed", "complete" to "Completed", "finished" to "Completed",
    "ongoing" to "Ongoing", "hiatus" to "On a break", "on hiatus" to "On a break",
    "dropped" to "Stopped by the author", "cancelled" to "Stopped by the author", "stub" to "Shortened by the author"
)

fun factsLine(novel: NovelEntity, chapterCount: Int, siteName: String): String = listOfNotNull(
    knownStatuses[novel.status.trim().lowercase()].takeIf { novel.sourceId != "local" && novel.sourceId != "tracked" },
    chapterCount.takeIf { it > 0 }?.let(::chaptersText)
).joinToString(" \u00B7 ").let { if (it.isEmpty()) siteName else "$it\n$siteName" }

fun authorText(author: String): String =
    author.trim().takeIf { it.isNotEmpty() && it !in setOf("Unknown Author", "Local Import", "Unknown") } ?: "Author not known"

fun numberText(n: Long): String = NumberFormat.getIntegerInstance(Locale.ENGLISH).format(n)

fun chaptersText(n: Int): String = if (n == 1) "1 chapter" else "${numberText(n.toLong())} chapters"

private const val WORDS_A_MINUTE = 230L

fun readingTimeText(words: Long): String {
    val minutes = words / WORDS_A_MINUTE
    return when {
        minutes < 1L -> "Under a minute"
        minutes < 90L -> "About $minutes minutes"
        else -> "About ${numberText((minutes + 30L) / 60L)} hours"
    }
}

/** The NSFW answer in one short line. */
fun ratingText(rating: ContentRatingEntity?): String {
    val detected = ContentRating.of(rating?.detected) ?: ContentRating.UNCHECKED
    return when {
        rating?.userChoice == ContentRating.NSFW.name -> "You marked this as NSFW"
        rating?.userChoice == ContentRating.SAFE.name -> "You took the NSFW tag off"
        detected == ContentRating.NSFW -> "Looks NSFW"
        detected == ContentRating.SAFE -> "No NSFW tag"
        detected == ContentRating.UNSURE -> "Is this NSFW?"
        else -> "Is this NSFW?"
    }
}

/** Why the app answered as it did. */
fun ratingReason(rating: ContentRatingEntity?): String = when {
    rating?.userChoice != null -> "The app keeps to your answer."
    rating == null || rating.reasons.isBlank() -> "The app hasn't checked it yet."
    // Two short sentences say enough here.
    else -> rating.reasons.lines().filter { it.isNotBlank() }.take(2).joinToString(" ")
}
