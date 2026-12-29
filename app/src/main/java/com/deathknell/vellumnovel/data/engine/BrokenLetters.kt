package com.deathknell.vellumnovel.data.engine

/**
 * Repairs text that was saved in one alphabet table and read in another ("itâ€™s" for "it's"), and
 * takes out invisible characters. It undoes the mistake itself, so it needs no list of every case.
 */
internal object BrokenLetters {
    private const val CP1252_HIGH = "€\u0081‚ƒ„…†‡ˆ‰Š‹Œ\u008DŽ\u008F\u0090‘’“”•–—˜™š›œ\u009DžŸ"

    /** What each byte 0x80 to 0x9F looks like when it is read wrongly, turned around. */
    private val byteOf: Map<Char, Int> = CP1252_HIGH.mapIndexed { i, c -> c to 0x80 + i }.toMap()

    private fun byte(c: Char): Int = if (c.code in 0x80..0xFF) c.code else byteOf[c] ?: -1

    private fun byteAt(s: CharSequence, i: Int): Int = if (i < s.length) byte(s[i]) else -1

    fun fix(text: String): Pair<String, Int> {
        if (text.none(::suspicious)) return text to 0
        var out = text
        var count = 0
        // Some text went through the mistake twice or three times.
        repeat(3) {
            val (next, n) = pass(out)
            if (n == 0) return@repeat
            out = next
            count += n
        }
        val (clean, n) = leftovers(out)
        return clean to count + n
    }

    private fun suspicious(c: Char): Boolean = when (c.code) {
        0xC2, 0xC3, 0xC4, 0xC5, 0xE2, 0xE3, 0xEF, 0xF0, 0xAD, 0xFFFD, 0xFEFF, 0x2060 -> true
        in 0x80..0x9F, in 0x200B..0x200D -> true
        else -> false
    }

    private fun pass(s: String): Pair<String, Int> {
        val sb = StringBuilder(s.length)
        var count = 0
        var i = 0
        while (i < s.length) {
            val used = decodeAt(s, i, sb)
            if (used > 0) {
                count++
                i += used
            } else {
                sb.append(s[i])
                i++
            }
        }
        return (if (count == 0) s else sb.toString()) to count
    }

    /** Appends the right character and says how many wrong ones it replaces, or 0. */
    private fun decodeAt(s: String, i: Int, out: StringBuilder): Int {
        val lead = s[i].code
        val b1 = byteAt(s, i + 1)
        if (b1 !in 0x80..0xBF) return 0
        when (lead) {
            0xC2 -> if (b1 >= 0xA0) return put(out, b1, 2)
            0xC3 -> return put(out, 0xC0 + (b1 and 0x3F), 2)
            // A capital with a quote or dots after it is far more likely than a word that starts this way.
            0xC4, 0xC5 -> if (s[i + 1] !in "…‘’“”" || (i > 0 && !s[i - 1].isWhitespace() && s[i - 1] !in "“‘\"(")) return put(out, ((lead and 0x1F) shl 6) or (b1 and 0x3F), 2)
            0xE2, 0xE3, 0xEF -> {
                val b2 = byteAt(s, i + 2)
                if (b2 !in 0x80..0xBF) return 0
                val code = ((lead and 0x0F) shl 12) or ((b1 and 0x3F) shl 6) or (b2 and 0x3F)
                val plausible = when (lead) {
                    0xE2 -> code in 0x2000..0x2BFF
                    0xE3 -> code in 0x3000..0x30FF
                    else -> code == 0xFEFF || code == 0xFFFD || code in 0xFF00..0xFFEF
                }
                if (plausible) return put(out, code, 3)
            }
            0xF0 -> {
                val b2 = byteAt(s, i + 2)
                val b3 = byteAt(s, i + 3)
                if (b1 >= 0x90 && b2 in 0x80..0xBF && b3 in 0x80..0xBF) {
                    return put(out, ((b1 and 0x3F) shl 12) or ((b2 and 0x3F) shl 6) or (b3 and 0x3F), 4)
                }
            }
        }
        return 0
    }

    private fun put(out: StringBuilder, code: Int, used: Int): Int {
        out.appendCodePoint(code)
        return used
    }

    /** Bits the clean repair cannot reach because a part got lost on the way. */
    private fun leftovers(s: String): Pair<String, Int> {
        val sb = StringBuilder(s.length)
        var count = 0
        var i = 0
        while (i < s.length) {
            val c = s[i]
            val prev = if (sb.isEmpty()) ' ' else sb.last()
            val next = s.getOrNull(i + 1)
            when {
                // The closing quote most often lost its last part.
                c == 'â' && next == '€' -> {
                    sb.append('”')
                    count++
                    i += if (s.getOrNull(i + 2) == '\uFFFD') 3 else 2
                    continue
                }
                c == 'Â' && (next == null || next == ' ' || next == '\n') && !prev.isUpperCase() -> count++
                c == 'Ã' && (next == null || next == ' ' || next == '\n') && prev.isLowerCase() -> {
                    sb.append('à')
                    count++
                }
                c == '\u0085' -> {
                    sb.append('…')
                    count++
                }
                c.code in 0x80..0x9F -> {
                    val shown = CP1252_HIGH[c.code - 0x80]
                    if (shown.code !in 0x80..0x9F) sb.append(shown)
                    count++
                }
                // A joiner inside an emoji or between letters of other scripts belongs there.
                c == '\u200D' && (prev.isSurrogate() || prev == '\uFE0F' || prev.code > 0x5FF) -> sb.append(c)
                c == '\u200C' && prev.code in 0x600..0x1FFF -> sb.append(c)
                c == '\uFFFD' -> {
                    if (prev.isLetter() && next != null && next in "tsrvlmd" && isContraction(s, i + 1)) sb.append('’')
                    count++
                }
                c in '\u200B'..'\u200D' || c == '\u2060' || c == '\uFEFF' || c == '\u00AD' -> count++
                else -> sb.append(c)
            }
            i++
        }
        return (if (count == 0) s else sb.toString()) to count
    }

    private fun isContraction(s: String, at: Int): Boolean {
        var end = at
        while (end < s.length && s[end].isLetter()) end++
        return s.substring(at, end) in setOf("t", "s", "re", "ve", "ll", "m", "d")
    }
}
