package com.deathknell.vellumnovel.data.content

/**
 * Adds up what [ChapterScanner] found, chapter by chapter, for one book. It keeps a handful of
 * numbers and no text, so a book of 3000 chapters takes no more memory than one of 3.
 */
class ContentTally(val totalChapters: Int) {
    private val scanner = ChapterScanner()

    var read = 0; private set
    var words = 0L; private set
    /** Chapters with a sustained explicit scene. */
    var explicit = 0; private set
    /** Chapters where only a line or two reads as explicit. */
    var brief = 0; private set
    /** Chapters with something suggestive. */
    var soft = 0; private set
    /** Parts looked at. A very long chapter counts as several. */
    var parts = 0; private set
    /** Whole chapters among [read] that have a sustained scene. For what the reader is told. */
    var explicitChapters = 0; private set
    private var explicitBefore = 0
    private var english = 0L
    private var otherLetters = 0L

    /** Looks at one chapter. */
    fun add(text: String) {
        addPieces(text)
        endChapter()
    }

    /**
     * Very long texts, such as a whole book in one file, are judged in parts. A chapter may also
     * arrive in several calls: then call [endChapter] once at its end.
     */
    fun addPieces(text: String) {
        if (text.length <= LONG_CHAPTER) return addPart(text)
        var from = 0
        while (from < text.length) {
            var to = minOf(from + PART, text.length)
            if (to < text.length) text.lastIndexOf('\n', to).let { if (it > from + PART / 2) to = it }
            addPart(text.substring(from, to))
            from = to
        }
    }

    private fun addPart(text: String) {
        val f = scanner.scan(text)
        if (f.words == 0 && f.otherLetters == 0) return
        parts++
        words += f.words
        english += f.englishWords
        otherLetters += f.otherLetters
        when {
            f.explicitBlocks >= SCENE_BLOCKS -> explicit++
            f.explicitBlocks > 0 -> brief++
            f.softBlocks > 0 -> soft++
        }
    }

    fun endChapter() {
        read++
        if (explicit > explicitBefore) explicitChapters++
        explicitBefore = explicit
    }

    /** Explicit chapters, with the short ones counted for a third. */
    val weight: Float get() = explicit + brief / 3f
    val share: Float get() = if (parts == 0) 0f else weight / parts
    val readAll: Boolean get() = read >= totalChapters

    /** True when reading on would not change the answer any more. */
    val settled: Boolean get() = read >= 12 && explicit >= 4

    /** True when the chapters read so far are plainly clean, so a first look may stop there. */
    val quiet: Boolean get() = explicit == 0 && brief == 0 && soft <= read / 20

    val otherLanguage: Boolean
        get() = otherLetters > words * 3 + 200 || words >= 300 && english < words * MIN_ENGLISH
    val tooLittle: Boolean get() = words < MIN_WORDS

    companion object {
        private const val LONG_CHAPTER = 30_000
        const val PART = 15_000
        private const val SCENE_BLOCKS = 3
        private const val MIN_ENGLISH = 0.14
        const val MIN_WORDS = 400
    }
}

/** Which chapters to read, and in what order. */
object ChapterOrder {
    /**
     * Chapters whose names stand out come first, then the rest in jumps that spread over the whole
     * book. Many web novels start clean and change later, so wherever the reading stops, the
     * beginning, middle and end have been looked at alike.
     */
    fun of(count: Int, first: List<Int> = emptyList()): IntArray {
        val out = IntArray(count)
        val seen = BooleanArray(count)
        var n = 0
        for (i in first) if (i in 0 until count && !seen[i]) { seen[i] = true; out[n++] = i }
        if (count == 0) return out
        var step = (count * 0.618).toInt().coerceAtLeast(1)
        while (gcd(step, count) != 1) step++
        var at = count / 2
        repeat(count) {
            if (!seen[at]) { seen[at] = true; out[n++] = at }
            at = (at + step) % count
        }
        return out
    }

    private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
}
