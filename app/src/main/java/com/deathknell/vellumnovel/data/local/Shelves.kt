package com.deathknell.vellumnovel.data.local

/** The five shelves every library has, by their row id. */
object Shelves {
    const val READING = 1L
    const val PLAN_TO_READ = 2L
    const val FINISHED = 3L
    const val ON_HOLD = 4L
    const val DROPPED = 5L
}

/** What the reader sees. The stored names of the five main shelves stay as older versions saved them. */
val CategoryEntity.shelfName: String
    get() = when (id) {
        Shelves.READING -> "Reading"
        Shelves.PLAN_TO_READ -> "Want to read"
        Shelves.FINISHED -> "Finished"
        Shelves.ON_HOLD -> "On hold"
        Shelves.DROPPED -> "Dropped"
        else -> name
    }

/** True once the reader has opened the book, also after the history was cleared. */
val NovelEntity.wasOpened: Boolean
    get() = lastReadAt > 0L || lastReadChapterIndex > 0 || lastReadParagraphIndex > 0
