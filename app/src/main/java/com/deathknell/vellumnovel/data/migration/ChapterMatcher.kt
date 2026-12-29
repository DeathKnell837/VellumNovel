package com.deathknell.vellumnovel.data.migration

/** Where an old chapter went. [sure] is false when only its position in the book was known. */
data class ChapterMatch(val newIndex: Int, val sure: Boolean)

/** Reads chapter numbers and names out of titles, and lines two chapter lists up with each other. */
object ChapterMatcher {
    private val worded = Regex("\\b(?:chapter|chap|ch|episode|ep)\\b\\.?\\s*#?(\\d{1,5})\\b", RegexOption.IGNORE_CASE)
    private val leading = Regex("^\\s*#?(\\d{1,5})(?=\\s*[.:)\\u2013\\u2014-]|\\s*$|\\s+\\D)")
    private val volume = Regex("\\b(?:volume|vol|book|arc)\\b\\.?\\s*\\d{1,3}\\b", RegexOption.IGNORE_CASE)
    private val notWord = Regex("[^\\p{L}\\p{N}]+")

    fun numberIn(title: String): Int? =
        (worded.find(title) ?: leading.find(title))?.groupValues?.get(1)?.toIntOrNull()

    /**
     * The number each chapter carries in its own title. Null when the titles don't count up from
     * start to end, such as books that begin again at 1 in every volume.
     */
    fun numbersOf(titles: List<String>): List<Int?>? {
        if (titles.isEmpty()) return null
        val found = titles.map(::numberIn)
        var last = -1
        var seen = 0
        for (n in found) {
            if (n == null) continue
            if (n <= last) return null
            last = n
            seen++
        }
        return found.takeIf { seen * 5 >= titles.size * 4 }
    }

    /** One entry for each old chapter, in order. Null means the new list ends before it. */
    fun align(old: List<String>, new: List<String>): List<ChapterMatch?> {
        if (new.isEmpty()) return old.map { null }
        val sure = arrayOfNulls<Int>(old.size)

        fun matchBy(oldKeys: List<String?>, newKeys: List<String?>) {
            val newAt = onlyOnce(newKeys)
            for ((key, i) in onlyOnce(oldKeys)) if (sure[i] == null) sure[i] = newAt[key]
        }
        matchBy(old.map(::wholeKey), new.map(::wholeKey))
        matchBy(old.map(::nameKey), new.map(::nameKey))

        val oldNumbers = numbersOf(old)
        val newNumbers = numbersOf(new)
        if (oldNumbers != null && newNumbers != null) {
            // One site may count a prologue as chapter 1 and the other not. The names tell.
            val pairs = sure.withIndex().mapNotNull { (i, n) ->
                val a = oldNumbers[i]
                val b = n?.let { newNumbers[it] }
                if (a != null && b != null) a == b else null
            }
            if (pairs.count { it } * 5 >= pairs.size * 4) {
                matchBy(oldNumbers.map { it?.toString() }, newNumbers.map { it?.toString() })
            }
        }
        keepInOrder(sure)
        return fillGaps(sure, new.size)
    }

    private fun wholeKey(title: String): String? =
        title.lowercase().replace(notWord, " ").trim().ifEmpty { null }

    /** The title without its number: "Chapter 12: The Door" and "12. The Door" both give "the door". */
    private fun nameKey(title: String): String? =
        title.replace(volume, " ").replace(worded, " ").replace(leading, " ")
            .lowercase().replace(notWord, " ").trim().takeIf { it.length >= 4 }

    private fun onlyOnce(keys: List<String?>): Map<String, Int> {
        val at = HashMap<String, Int>()
        val twice = HashSet<String>()
        keys.forEachIndexed { i, k -> if (k != null && at.put(k, i) != null) twice.add(k) }
        return at - twice
    }

    /** Chapters don't change order between sites, so matches that jump back are dropped. */
    private fun keepInOrder(match: Array<Int?>) {
        val at = match.indices.filter { match[it] != null }
        val tails = ArrayList<Int>() // positions in [at]
        val before = IntArray(at.size) { -1 }
        for (i in at.indices) {
            val value = match[at[i]]!!
            var lo = 0
            var hi = tails.size
            while (lo < hi) {
                val mid = (lo + hi) / 2
                if (match[at[tails[mid]]]!! < value) lo = mid + 1 else hi = mid
            }
            if (lo > 0) before[i] = tails[lo - 1]
            if (lo == tails.size) tails.add(i) else tails[lo] = i
        }
        val keep = HashSet<Int>()
        var i = tails.lastOrNull() ?: return
        while (i >= 0) {
            keep.add(at[i])
            i = before[i]
        }
        for (p in at) if (p !in keep) match[p] = null
    }

    private fun fillGaps(sure: Array<Int?>, newSize: Int): List<ChapterMatch?> {
        val out = arrayOfNulls<ChapterMatch>(sure.size)
        var anchorOld = -1
        var anchorNew = -1
        val first = sure.indexOfFirst { it != null }
        // Chapters before the first sure match are counted back from it.
        for (i in 0 until first) out[i] = ChapterMatch((sure[first]!! - (first - i)).coerceAtLeast(0), sure = false)
        var nextSure = first
        for (i in maxOf(first, 0) until sure.size) {
            val hit = sure[i]
            if (hit != null) {
                anchorOld = i
                anchorNew = hit
                out[i] = ChapterMatch(hit, sure = true)
                nextSure = (i + 1 until sure.size).firstOrNull { sure[it] != null } ?: -1
            } else {
                val guess = anchorNew + (i - anchorOld)
                val limit = if (nextSure >= 0) sure[nextSure]!! - 1 else newSize - 1
                out[i] = when {
                    guess <= limit -> ChapterMatch(guess.coerceAtLeast(0), sure = false)
                    nextSure >= 0 -> ChapterMatch(limit.coerceAtLeast(0), sure = false)
                    else -> null
                }
            }
        }
        return out.toList()
    }
}
