package com.deathknell.vellumnovel.data.taste

/**
 * A set of titles that also finds one written a little differently: "Colour" and "Color",
 * "Shadow Keep" and "Shadowkeep", or a slip of one letter in a long word. It stays careful, because
 * a wrong hit hides a novel the reader has not read: short titles, short words, numbers and the
 * first and last letters have to agree, so "The Last Hunter" and "The Lost Hunter" stay apart.
 */
class TitleIndex(titles: Collection<String> = emptyList()) {
    private val exact = HashSet<String>()
    private val folded = HashSet<String>()
    /** The title without one long word, and the words that stood there. */
    private val gaps = HashMap<String, MutableSet<String>>()

    init {
        titles.forEach { t -> ReadTitleMatcher.keysOf(t).forEach(::add) }
    }

    private fun add(key: String) {
        if (!exact.add(key)) return
        folded += fold(key)
        eachGap(key) { rest, word -> gaps.getOrPut(rest) { HashSet(2) } += word }
    }

    val isEmpty: Boolean get() = exact.isEmpty()

    operator fun contains(title: String): Boolean {
        if (isEmpty) return false
        val keys = ReadTitleMatcher.keysOf(title)
        return keys.any { it in exact } || keys.any { fold(it) in folded } || keys.any(::hasSlip)
    }

    private fun hasSlip(key: String): Boolean {
        var hit = false
        eachGap(key) { rest, word -> if (!hit) hit = gaps[rest]?.any { oneSlip(it, word) } == true }
        return hit
    }

    private inline fun eachGap(key: String, use: (rest: String, word: String) -> Unit) {
        val words = key.split(' ')
        if (words.size < 3) return
        words.forEachIndexed { i, w ->
            if (w.length >= LONG_WORD && w.none(Char::isDigit)) use(words.filterIndexed { j, _ -> j != i }.joinToString(" ") + "|" + i, w)
        }
    }

    companion object {
        private const val LONG_WORD = 7
        private val doubled = Regex("([a-z])\\1")

        /** The same key for both sides of the ocean, for doubled letters and for words written together. */
        internal fun fold(key: String): String = key.split(' ').joinToString("") { w ->
            if (w.length < 4 || w.any(Char::isDigit)) return@joinToString w
            var t = if (w == "grey") "gray" else w
            if (t.length >= 5) {
                t = t.replace(ourEnd, "or$1").replace("isation", "ization").replace(iseEnd, "iz$1").replace(yseEnd, "yz$1").replace(treEnd, "$1er")
                    .replace(enceEnd, "$1ense")
            }
            t
        }.let { if (it.length >= 8) it.replace(doubled, "$1") else it }

        private val ourEnd = Regex("(?<=[a-z]{2})our(s|ed|ing|less|ful|able)?$")
        private val iseEnd = Regex("is(e|ed|es|er|ing)$")
        private val yseEnd = Regex("ys(e|ed|er|ing)$")
        private val treEnd = Regex("(cent|theat|spect|lust|meag|sab|somb|calib|fib|lit|met)re$")
        private val enceEnd = Regex("^(def|off|lic|pret)ence$")

        /** One letter wrong, missing, extra or swapped with its neighbour, but never at either end of the word. */
        internal fun oneSlip(a: String, b: String): Boolean {
            if (a == b) return true
            if (kotlin.math.abs(a.length - b.length) > 1 || a.first() != b.first() || a.takeLast(2) != b.takeLast(2)) return false
            var i = 0
            while (i < a.length && i < b.length && a[i] == b[i]) i++
            if (a.length != b.length) {
                val (long, short) = if (a.length > b.length) a to b else b to a
                return long.regionMatches(i + 1, short, i, short.length - i)
            }
            if (a.regionMatches(i + 1, b, i + 1, a.length - i - 1)) return true
            return i + 1 < a.length && a[i] == b[i + 1] && a[i + 1] == b[i] && a.regionMatches(i + 2, b, i + 2, a.length - i - 2)
        }
    }
}
