package com.deathknell.vellumnovel.data.reader

/**
 * Moves a book between the app's own shelves by itself. Dropped and shelves the reader made are
 * never touched. A book On hold comes back to Reading only when a chapter was read to its end:
 * opening it for a look says little, finishing a chapter says the reader is back in it.
 */
object AutoShelf {
    const val READING = 1L
    const val PLAN = 2L
    const val COMPLETED = 3L
    const val ON_HOLD = 4L

    /** New shelf when the book is opened to read, or null to leave it. */
    fun onOpen(shelf: Long): Long? = if (shelf == PLAN) READING else null

    /** New shelf when a chapter was read to its end, or null to leave it. */
    fun onChapterEnd(shelf: Long, isLastChapter: Boolean, bookIsWhole: Boolean): Long? = when {
        shelf != READING && shelf != PLAN && shelf != ON_HOLD -> null
        isLastChapter && bookIsWhole -> COMPLETED
        shelf == READING -> null
        else -> READING
    }

    /** True when no more chapters are to be expected. */
    fun isWhole(sourceId: String, status: String): Boolean =
        sourceId == "local" || status.contains("complete", ignoreCase = true) || status.contains("finished", ignoreCase = true)
}
