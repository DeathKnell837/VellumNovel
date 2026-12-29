package com.deathknell.vellumnovel.data.reader

/** A place in a book. [char] counts from the start of the paragraph, so it survives a change of text size. */
data class Spot(val chapter: Int, val paragraph: Int = 0, val char: Int = 0)

/**
 * A piece of text that is laid out on its own. A paragraph is one block unless it is very long:
 * laying out a whole chapter as one piece would freeze a slow phone.
 */
data class TextBlock(
    val paragraph: Int,
    val start: Int,
    val text: String,
    val endsParagraph: Boolean,
    /** Letters in the chapter before this block. */
    val charsBefore: Int
) {
    val end: Int get() = start + text.length
}

/** A chapter cut into paragraphs and blocks. Build it off the main thread. */
class ChapterText(text: String, maxBlock: Int = MAX_BLOCK) {
    val paragraphs: List<String> = splitParagraphs(text)
    val blocks: List<TextBlock>
    val totalChars: Int
    private val firstBlock: IntArray

    init {
        val out = ArrayList<TextBlock>(paragraphs.size)
        firstBlock = IntArray(paragraphs.size)
        var before = 0
        paragraphs.forEachIndexed { p, para ->
            firstBlock[p] = out.size
            var from = 0
            while (from < para.length) {
                val to = cutPoint(para, from, maxBlock)
                val piece = para.substring(from, to).trimEnd()
                var next = to
                while (next < para.length && para[next].isWhitespace()) next++
                out.add(TextBlock(p, from, piece, endsParagraph = next >= para.length, charsBefore = before + from))
                from = next
            }
            before += para.length
        }
        blocks = out
        totalChars = before
    }

    val isEmpty: Boolean get() = blocks.isEmpty()

    /** Index of the block that holds this place. Places past the end give the last block. */
    fun blockAt(paragraph: Int, char: Int): Int {
        if (blocks.isEmpty()) return 0
        if (paragraph >= paragraphs.size) return blocks.lastIndex
        var i = firstBlock[paragraph.coerceAtLeast(0)]
        while (i < blocks.lastIndex && blocks[i + 1].paragraph == paragraph && blocks[i + 1].start <= char) i++
        return i
    }

    fun charsBefore(paragraph: Int, char: Int): Int {
        if (blocks.isEmpty()) return 0
        if (paragraph >= paragraphs.size) return totalChars
        val p = paragraph.coerceAtLeast(0)
        return blocks[firstBlock[p]].charsBefore + char.coerceIn(0, paragraphs[p].length)
    }

    /** Paragraph and letter at a part of the chapter, 0 for the start and 1 for the end. */
    fun placeAt(fraction: Float): Pair<Int, Int> {
        if (blocks.isEmpty()) return 0 to 0
        val target = (totalChars * fraction.coerceIn(0f, 1f)).toInt()
        var lo = 0
        var hi = blocks.lastIndex
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (blocks[mid].charsBefore <= target) lo = mid else hi = mid - 1
        }
        val b = blocks[lo]
        return b.paragraph to (b.start + target - b.charsBefore).coerceIn(b.start, b.end)
    }

    /** The paragraph nearest to [near] that has [words] in it, or [near] when none does. */
    fun nearestWith(words: String, near: Int): Int {
        if (paragraphs.isEmpty()) return 0
        val from = near.coerceIn(0, paragraphs.lastIndex)
        for (step in 0..paragraphs.lastIndex) {
            for (p in intArrayOf(from + step, from - step)) {
                if (p in paragraphs.indices && paragraphs[p].contains(words, ignoreCase = true)) return p
            }
        }
        return from
    }

    companion object {
        const val MAX_BLOCK = 1400
        private val PARAGRAPH_GAP = Regex("\\n\\s*\\n+")

        fun splitParagraphs(text: String): List<String> =
            text.split(PARAGRAPH_GAP).map { it.trim() }.filter { it.isNotEmpty() }

        /** Where to end a block: after a line, else after a sentence, else after a word. */
        private fun cutPoint(s: String, from: Int, max: Int): Int {
            if (s.length - from <= max + max / 4) return s.length
            val limit = from + max
            val floor = from + max / 3
            val line = s.lastIndexOf('\n', limit)
            if (line > floor) return line
            for (i in limit downTo floor) {
                if (s[i].isWhitespace() && isSentenceEnd(s, i)) return i
            }
            for (i in limit downTo floor) if (s[i].isWhitespace()) return i
            return if (s[limit].isLowSurrogate()) limit - 1 else limit
        }

        private fun isSentenceEnd(s: String, space: Int): Boolean {
            var i = space - 1
            while (i > 0 && s[i] in CLOSERS) i--
            return i >= 0 && s[i] in ENDERS
        }

        internal const val ENDERS = ".!?…。！？"
        internal const val CLOSERS = "\"”’')]»"
    }
}

object ReadingMath {
    /**
     * How far through a chapter the screen is. 0 with the first line on top, 1 with the last line in
     * view, so a chapter really reaches 100% and a short one doesn't start at 60%.
     */
    fun fraction(topChar: Int, bottomChar: Int, total: Int): Float {
        if (total <= 0) return 1f
        val hidden = total - (bottomChar - topChar).coerceAtLeast(0)
        if (hidden <= 0) return 1f
        return (topChar.toFloat() / hidden).coerceIn(0f, 1f)
    }

    /**
     * Which place to open a chapter at. [exact] was kept on the phone down to the letter, [saved] is
     * the paragraph in the library. A newer entry in the library wins, for example after a backup
     * was put back or the book was moved to another source.
     */
    fun openAt(chapter: Int, exact: Spot?, exactAt: Long, saved: Spot?, savedAt: Long): Spot {
        val savedHere = saved != null && saved.chapter == chapter && savedAt > 0L
        val exactHere = exact != null && exact.chapter == chapter
        return when {
            savedHere && exactHere && exactAt + CLOCK_SLACK >= savedAt -> exact!!
            savedHere -> saved!!
            else -> Spot(chapter)
        }
    }

    private const val CLOCK_SLACK = 4_000L
}
