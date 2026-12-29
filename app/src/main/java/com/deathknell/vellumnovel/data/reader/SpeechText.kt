package com.deathknell.vellumnovel.data.reader

/** A sentence to read aloud and where it stands in its paragraph. */
data class Sentence(val paragraph: Int, val start: Int, val end: Int, val text: String)

object SpeechText {
    /** Speech engines refuse text over 4000 letters. Shorter also makes skipping useful. */
    private const val MAX_LENGTH = 900
    private val SHORT_FORMS = setOf(
        "mr", "mrs", "ms", "dr", "prof", "st", "sr", "jr", "vs", "etc", "no", "vol", "ch", "lv", "lvl", "sgt", "capt", "gen", "lt"
    )

    fun sentences(paragraphs: List<String>): List<Sentence> =
        paragraphs.flatMapIndexed { p, text -> sentences(p, text) }

    fun sentences(paragraph: Int, text: String): List<Sentence> {
        val out = ArrayList<Sentence>()
        var from = 0
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\n') {
                add(out, paragraph, text, from, i)
                from = i + 1
            } else if (c in ChapterText.ENDERS) {
                var end = i + 1
                while (end < text.length && (text[end] in ChapterText.ENDERS || text[end] in ChapterText.CLOSERS)) end++
                if (end < text.length && text[end].isWhitespace() && startsSentence(text, end) && !isShortForm(text, i)) {
                    add(out, paragraph, text, from, end)
                    from = end
                }
                i = end
                continue
            }
            i++
        }
        add(out, paragraph, text, from, text.length)
        return out
    }

    /** First sentence at or after a place. */
    fun indexAt(sentences: List<Sentence>, paragraph: Int, char: Int): Int {
        val i = sentences.indexOfFirst { it.paragraph > paragraph || (it.paragraph == paragraph && it.end > char) }
        return if (i < 0) sentences.lastIndex.coerceAtLeast(0) else i
    }

    private fun startsSentence(text: String, space: Int): Boolean {
        var i = space
        while (i < text.length && text[i].isWhitespace()) i++
        while (i < text.length && text[i] in "\"“‘'([«*") i++
        return i < text.length && !text[i].isLowerCase()
    }

    private fun isShortForm(text: String, dot: Int): Boolean {
        if (text[dot] != '.') return false
        var s = dot
        while (s > 0 && text[s - 1].isLetter()) s--
        val word = text.substring(s, dot).lowercase()
        return word in SHORT_FORMS || (word.length == 1 && text[s].isUpperCase() && word != "i")
    }

    private fun add(out: MutableList<Sentence>, paragraph: Int, text: String, from: Int, to: Int) {
        var a = from
        var b = to
        while (a < b && text[a].isWhitespace()) a++
        while (b > a && text[b - 1].isWhitespace()) b--
        // Lines such as "* * *" have nothing to say.
        if ((a until b).none { text[it].isLetterOrDigit() }) return
        while (b - a > MAX_LENGTH) {
            var cut = text.lastIndexOf(' ', a + MAX_LENGTH)
            if (cut <= a + MAX_LENGTH / 2) cut = a + MAX_LENGTH
            out.add(Sentence(paragraph, a, cut, text.substring(a, cut)))
            a = cut
            while (a < b && text[a].isWhitespace()) a++
        }
        if (a < b) out.add(Sentence(paragraph, a, b, text.substring(a, b)))
    }
}
