package com.deathknell.vellumnovel.data.reader

/** Where highlighted words sit in their paragraph, and which words a tap picks. */
object QuoteRange {
    /**
     * Letters a highlight covers. Highlights from older versions hold the whole paragraph. When the
     * words can't be found, because the text was cleaned in another way, the whole paragraph is marked.
     */
    fun of(paragraph: String, quote: String): IntRange {
        val at = if (quote.isBlank()) -1 else paragraph.indexOf(quote.trim())
        return if (at < 0) paragraph.indices else at until at + quote.trim().length
    }

    fun isWhole(paragraph: String, range: IntRange): Boolean = range.first <= 0 && range.last >= paragraph.trimEnd().lastIndex

    /** The word at a letter, without the marks around it, or null between words. */
    fun wordAt(text: String, at: Int): IntRange? {
        if (text.isEmpty()) return null
        var i = at.coerceIn(0, text.lastIndex)
        if (!inWord(text, i)) {
            // A tap on the edge of a word lands on the space after it.
            if (i > 0 && inWord(text, i - 1)) i-- else return null
        }
        var from = i
        var to = i
        while (from > 0 && inWord(text, from - 1)) from--
        while (to < text.lastIndex && inWord(text, to + 1)) to++
        return from..to
    }

    /** The first tap picks a word, the second stretches to another one, the third starts again. */
    fun afterTap(text: String, picked: IntRange?, at: Int): IntRange? {
        val word = wordAt(text, at) ?: return picked
        if (picked == null || isWhole(text, picked) || !isOneWord(text, picked)) return word
        if (word == picked) return null
        return minOf(picked.first, word.first)..maxOf(picked.last, word.last)
    }

    fun isOneWord(text: String, range: IntRange): Boolean = !range.isEmpty() && wordAt(text, range.first) == range

    fun overlap(a: IntRange, b: IntRange): Boolean = a.first <= b.last && b.first <= a.last

    private fun inWord(text: String, i: Int): Boolean {
        val c = text[i]
        if (c.isLetterOrDigit()) return true
        // An apostrophe or hyphen counts only inside a word.
        return c in "'’-" && i > 0 && i < text.lastIndex && text[i - 1].isLetterOrDigit() && text[i + 1].isLetterOrDigit()
    }
}
