package com.deathknell.vellumnovel.data.engine

/**
 * Puts broken lines back together and gives every paragraph its own place. Stat windows, tables,
 * verse and scene breaks keep their lines.
 */
internal object ParagraphBuilder {
    /** Lines of verse are shorter than this, so longer ones that stop mid-sentence were cut by a program. */
    private const val SURELY_PROSE = 60
    private const val SCENE_MARKS = "*#=~—–-•·_+◇◆○●□■☆★♦♢※✦⋆⁂⚜❖✧."
    private const val BULLETS = "•●►○▪◦■◆▶-–*"
    private const val CLOSERS = "\"”’')]}»」』*_"
    private const val SENTENCE_ENDS = ".!?…:;—~"

    /** First halves of words that usually keep their hyphen. */
    private val HYPHEN_WORDS = setOf(
        "well", "self", "half", "ex", "all", "high", "low", "long", "short", "old", "new", "ill", "non", "one", "two", "three", "four", "five",
        "six", "seven", "eight", "nine", "ten", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety",
        "blood", "ice", "so", "semi", "anti", "pre", "post", "mid", "cross", "hard", "soft", "far", "near", "deep", "good", "bad"
    )

    fun isSceneBreak(line: String): Boolean {
        var marks = 0
        for (c in line) {
            if (c.isWhitespace()) continue
            if (c !in SCENE_MARKS) return false
            marks++
        }
        return marks >= 3 && line.any { it != '.' && !it.isWhitespace() } || line.trim() == "⁂"
    }

    /** Lines of a status window, table or list. */
    fun isBoxLine(line: String): Boolean {
        val t = line.trim()
        if (t.length < 2) return false
        if (t.contains(" | ") || t[0] == '|') return true
        val close = when (t[0]) {
            '[' -> ']'
            '【' -> '】'
            '<' -> '>'
            '《' -> '》'
            '{' -> '}'
            else -> 0.toChar()
        }
        if (close != 0.toChar()) {
            val end = t.lastIndexOf(close)
            return end < 0 || end >= t.length - 2 || (t.length <= 60 && t.contains(':'))
        }
        return t.length <= 120 && t[0] in BULLETS && t[1] == ' ' && t.length > 2 && !isSceneBreak(t)
    }

    /** "Strength: 14". Counts only next to another line like it or a box line. */
    private fun isValueLine(t: String): Boolean {
        val colon = t.indexOfFirst { it == ':' || it == '：' }
        if (colon !in 1..28 || t.length > 64 || t.any { it in "\"“”" }) return false
        val value = t.substring(colon + 1).trim()
        return value.isNotEmpty() && value.length <= 40 && t[0].isLetterOrDigit() && t.substring(0, colon).count { it == ' ' } <= 3
    }

    fun rebuild(text: String): Pair<String, Int> {
        val out = ArrayList<String>()
        var joined = 0
        val block = ArrayList<String>()
        fun close() {
            if (block.isEmpty()) return
            joined += addBlock(block, out, text)
            block.clear()
        }
        for (line in text.split('\n')) if (line.isBlank()) close() else block += line.trimEnd()
        close()

        // A sentence cut in two by a page break: "He walked to the" / "door and knocked."
        val whole = ArrayList<String>(out.size)
        for (p in out) {
            val prev = whole.lastOrNull()
            if (prev != null && isCut(prev.substringAfterLast('\n'), p) && !p.contains('\n') && !prev.contains('\n')) {
                whole[whole.lastIndex] = glue(prev, p, text)
                joined++
            } else {
                whole += p
            }
        }
        return whole.joinToString("\n\n") to joined
    }

    private fun ended(line: String): Boolean {
        val last = line.trimEnd { it in CLOSERS || it.isWhitespace() }.lastOrNull() ?: return true
        return last in SENTENCE_ENDS || last in "。！？" || line.last() in "\"”"
    }

    private fun isCut(prev: String, next: String): Boolean =
        prev.length >= SURELY_PROSE && !ended(prev) && next.trimStart().firstOrNull()?.isLowerCase() == true && !isBoxLine(prev) && !isBoxLine(next)

    private fun addBlock(lines: List<String>, out: MutableList<String>, all: String): Int {
        if (lines.size == 1) {
            out += lines[0].trim()
            return 0
        }
        val box = BooleanArray(lines.size) { isBoxLine(lines[it]) }
        markOpenBoxes(lines, box)
        val value = BooleanArray(lines.size) { !box[it] && isValueLine(lines[it].trim()) }
        for (i in lines.indices) {
            if (value[i] && ((i > 0 && (box[i - 1] || value[i - 1])) || (i < lines.lastIndex && (box[i + 1] || value[i + 1])))) box[i] = true
        }

        // A short heading on top of a box, like "Status" or "Skills:".
        for (i in 0 until lines.lastIndex) {
            val t = lines[i].trim()
            if (!box[i] && box[i + 1] && t.length <= 32 && (t.endsWith(':') || !ended(t)) && (i == 0 || box[i - 1])) box[i] = true
        }

        var joined = 0
        var i = 0
        while (i < lines.size) {
            var end = i + 1
            if (isSceneBreak(lines[i])) {
                out += lines[i].trim()
            } else if (box[i]) {
                while (end < lines.size && box[end] && !isSceneBreak(lines[end])) end++
                out += lines.subList(i, end).joinToString("\n") { it.trim() }
            } else {
                while (end < lines.size && !box[end] && !isSceneBreak(lines[end])) end++
                joined += addProse(lines.subList(i, end), out, all)
            }
            i = end
        }
        return joined
    }

    /** "[Name: Ada" ... "Level: 3]" is one box, also in the middle. */
    private fun markOpenBoxes(lines: List<String>, box: BooleanArray) {
        var i = 0
        while (i < lines.size) {
            val t = lines[i].trim()
            val close = if (t.startsWith("[")) ']' else if (t.startsWith("【")) '】' else null
            if (close != null && close !in t) {
                val end = (i + 1..minOf(i + 40, lines.lastIndex)).firstOrNull { close in lines[it] }
                if (end != null) {
                    for (k in i..end) box[k] = true
                    i = end
                } else {
                    box[i] = false
                }
            }
            i++
        }
    }

    private fun addProse(lines: List<String>, out: MutableList<String>, all: String): Int {
        val n = lines.size
        if (n == 1) {
            out += lines[0].trim()
            return 0
        }
        val text = lines.map { it.trim() }
        val width = text.maxOf { it.length }
        var cut = 0
        var full = 0
        var ends = 0
        var paused = 0
        for (i in 0 until n) {
            if (ended(text[i])) ends++
            if (i == n - 1) break
            if (ended(text[i]) || text[i].endsWith(',')) paused++
            if (!ended(text[i]) && text[i + 1][0].isLowerCase()) cut++
            // In wrapped text a line stops because the next word had no room left.
            val nextWord = text[i + 1].indexOf(' ').let { if (it < 0) text[i + 1].length else it }
            if (text[i].length + 1 + nextWord > width) full++
        }
        val breaks = n - 1
        val wrapped = width in 36..130 && cut * 10 >= breaks * 4 && full * 2 >= breaks &&
            (paused * 10 < breaks * 6 || width > SURELY_PROSE)
        val separate = !wrapped && ends * 10 >= n * 8 &&
            if (n == 2) text.all { it.length >= 60 } else n >= 12 || text.sumOf { it.length } / n >= 40

        var joined = 0
        val current = StringBuilder(text[0])
        for (i in 1 until n) {
            val prev = text[i - 1]
            val indented = lines[i].startsWith("  ") || lines[i].startsWith("\t")
            val paragraphEnd = ended(prev) && (prev.length < width * 3 / 4 || indented)
            if ((wrapped && !paragraphEnd) || isCut(prev, text[i])) {
                val whole = glue(current.toString(), text[i], all)
                current.setLength(0)
                current.append(whole)
                joined++
            } else if (wrapped || separate) {
                out += current.toString()
                current.setLength(0)
                current.append(text[i])
            } else {
                current.append('\n').append(text[i])
            }
        }
        out += current.toString()
        return joined
    }

    /** Joins two parts of a sentence. A word cut with a hyphen becomes one word again. */
    private fun glue(a: String, b: String, all: String): String {
        val cutWord = a.length >= 2 && a.last() == '-' && a[a.length - 2].isLetter() && b.firstOrNull()?.isLowerCase() == true
        if (!cutWord) return "$a $b"
        val first = a.dropLast(1).takeLastWhile { it.isLetter() }
        val second = b.takeWhile { it.isLetter() }
        val keep = first.lowercase() in HYPHEN_WORDS || (first.length > 1 && all.contains("$first-$second", ignoreCase = true))
        return if (keep) a + b else a.dropLast(1) + b
    }
}
