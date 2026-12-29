package com.deathknell.vellumnovel.data.engine

import com.deathknell.vellumnovel.data.local.ChapterTitleRef

/**
 * Tells whether two titles, authors or chapters are the same thing. It would rather miss a pair than
 * join two different books, because joining removes one of them.
 */
object BookIdentity {
    private val siteTail = Regex("\\s*\\|\\s*[^|\\d]*$")
    private val noise = Regex("[(\\[{]\\s*(?:complete|completed|epub|ebook|quicknovel|full)\\s*[)\\]}]", RegexOption.IGNORE_CASE)
    private val apostrophes = Regex("['\\u2018\\u2019`]")
    private val notWord = Regex("[^\\p{L}\\p{N}]+")
    private val words = mapOf("volume" to "vol", "volumes" to "vol", "vols" to "vol", "v" to "vol", "bk" to "book", "pt" to "part", "chapters" to "ch", "chapter" to "ch")
    private val gluedNumber = Regex("^(vol|v|book|bk|part|pt|ch)(\\d+)$")

    /** Volume, part and other numbers stay in, so "Book (Vol. 1)" and "Book (Vol. 2)" differ. */
    fun titleKey(title: String): String {
        val tokens = title.replace(siteTail, "").replace(noise, " ").replace(apostrophes, "").lowercase()
            .split(notWord).filter { it.isNotEmpty() }
            .flatMap { t -> gluedNumber.matchEntire(t)?.let { listOf(it.groupValues[1], it.groupValues[2]) } ?: listOf(t) }
            .map { t -> words[t] ?: t.trimStart('0').ifEmpty { t } }
        val noArticle = if (tokens.size > 1 && tokens.first() in setOf("the", "a", "an")) tokens.drop(1) else tokens
        return noArticle.joinToString(" ")
    }

    /** Null when one of the two is not known. */
    fun sameAuthor(a: String, b: String): Boolean? {
        val x = authorWords(a)
        val y = authorWords(b)
        if (x.isEmpty() || y.isEmpty()) return null
        return x == y
    }

    private fun authorWords(raw: String): Set<String> =
        if (raw.trim() in BackupMerge.UNKNOWN_AUTHORS) emptySet() else raw.lowercase().split(notWord).filter { it.isNotEmpty() }.toSet()

    private val chapterNumber = Regex("\\b(?:chapter|chap|ch|episode|ep)\\.?\\s*(\\d+(?:\\.\\d+)?)", RegexOption.IGNORE_CASE)
    private val volumeNumber = Regex("\\b(?:volume|vol|v|book|part|arc)\\.?\\s*(\\d+)", RegexOption.IGNORE_CASE)
    private val bareNumber = Regex("^\\s*(\\d+(?:\\.\\d+)?)\\b")

    fun chapterNumber(title: String): Double? =
        (chapterNumber.find(title) ?: bareNumber.find(title))?.groupValues?.get(1)?.toDoubleOrNull()

    /** True for "Volume 2 Chapter 1", where the chapter number alone does not say the place. */
    fun namesVolume(title: String): Boolean {
        val at = chapterNumber.find(title)?.range?.first ?: return volumeNumber.containsMatchIn(title)
        return volumeNumber.containsMatchIn(title.take(at))
    }

    /** "Chapter 12: The Door", "Ch. 12" and "12 - The Door" are the same chapter. */
    fun chapterKey(title: String): String {
        val number = chapterNumber.find(title)?.groupValues?.get(1) ?: bareNumber.find(title)?.groupValues?.get(1)
        if (number != null) {
            val volume = volumeNumber.find(title.substringBefore(number, ""))?.groupValues?.get(1)
            return "#" + (volume?.let { "$it:" } ?: "") + number.trimStart('0').ifEmpty { "0" }
        }
        return title.lowercase().split(notWord).filter { it.isNotEmpty() }.joinToString(" ")
    }

    /** How many chapters of [other] are not in [keep]. */
    fun missingIn(keep: List<ChapterTitleRef>, other: List<ChapterTitleRef>): Int {
        val have = keep.mapTo(HashSet()) { chapterKey(it.title) }
        return other.count { chapterKey(it.title) !in have }
    }

    /**
     * Where a chapter of one copy is in the other copy. Copies often differ by a cover page or a
     * prologue, so the title goes first and the plain position is the fallback.
     */
    fun chapterMap(from: List<ChapterTitleRef>, to: List<ChapterTitleRef>): Map<Int, Int> {
        if (to.isEmpty()) return from.associate { it.chapterIndex to it.chapterIndex }
        val places = to.groupBy { chapterKey(it.title) }.filterValues { it.size == 1 }.mapValues { it.value.first().chapterIndex }
        val lastIndex = to.maxOf { it.chapterIndex }
        return from.associate { ref ->
            val key = chapterKey(ref.title)
            ref.chapterIndex to ((if (key.isEmpty()) null else places[key]) ?: ref.chapterIndex.coerceAtMost(lastIndex))
        }
    }

    /** Null when there is too little text to tell. Small differences, such as an added header, do not matter. */
    fun sameText(a: String, b: String): Boolean? {
        val x = shingles(a)
        val y = shingles(b)
        if (x.size < 12 || y.size < 12) return null
        return x.count { it in y } >= minOf(x.size, y.size) * 0.4
    }

    private fun shingles(text: String): Set<String> =
        text.take(4000).lowercase().split(notWord).filter { it.isNotEmpty() }.windowed(4) { it.joinToString(" ") }.toSet()
}
