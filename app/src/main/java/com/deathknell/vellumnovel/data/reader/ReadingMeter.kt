package com.deathknell.vellumnovel.data.reader

data class MeasuredReading(val seconds: Long, val words: Int, val chapters: Int)

/**
 * Counts real reading. Time runs only while the reader is in front and something moved in the last
 * few minutes. Words count when the page moves past them, once, and not when the reader jumps.
 */
class ReadingMeter(
    private val idleAfterMs: Long = 3 * 60_000L,
    private val maxStepWords: Int = 900,
    private val maxWordsPerSecond: Int = 16
) {
    private var lastEvent = -1L
    private var activeMs = 0L
    private var words = 0
    private var chapters = 0

    private var chapter = Int.MIN_VALUE
    private var at = 0
    private val furthest = HashMap<Int, Int>()
    private val finished = HashSet<Int>()

    fun resume(now: Long) {
        lastEvent = now
    }

    fun pause(now: Long) {
        touch(now)
        lastEvent = -1L
    }

    /** Any sign of the reader: a touch, a turned page. */
    fun touch(now: Long) {
        if (lastEvent < 0L) return
        activeMs += (now - lastEvent).coerceIn(0L, idleAfterMs)
        lastEvent = now
    }

    /** The reader went somewhere without reading up to it. */
    fun jump(chapter: Int, word: Int) {
        this.chapter = chapter
        at = word
    }

    fun moveTo(now: Long, chapter: Int, word: Int) {
        touch(now)
        if (chapter != this.chapter) {
            jump(chapter, if (chapter == this.chapter + 1) 0 else word)
        }
        val step = word - at
        if (step in 1..maxStepWords && lastEvent >= 0L) {
            val from = maxOf(at, furthest[chapter] ?: 0)
            if (word > from) words += word - from
        }
        if (word > (furthest[chapter] ?: 0)) furthest[chapter] = word
        at = word
    }

    /** The end of a chapter came into view. */
    fun endOf(now: Long, chapter: Int, totalWords: Int) {
        moveTo(now, chapter, totalWords)
        if (finished.add(chapter)) chapters++
    }

    /** What was read since the last call, or null when there is nothing worth keeping. */
    fun take(now: Long): MeasuredReading? {
        touch(now)
        val seconds = activeMs / 1000L
        val counted = words.toLong().coerceAtMost(seconds * maxWordsPerSecond).toInt()
        if (seconds < 5L && chapters == 0) return null
        val out = MeasuredReading(seconds, counted, chapters)
        activeMs = 0L
        words = 0
        chapters = 0
        return out
    }
}
