package com.deathknell.vellumnovel.data.engine

import com.deathknell.vellumnovel.data.local.ChapterRow

/**
 * Finds books whose numbered chapters are in the wrong order, such as 1, 10, 100, 2. It gives up on
 * anything that is not plain, because side stories, new volumes and typing mistakes look jumbled too.
 */
object ChapterOrder {
    private val opening = Regex("^\\s*(?:prologue|cover|title page|introduction|foreword|preface)\\b", RegexOption.IGNORE_CASE)

    /** The places of [titles] in the order they should have, or null when the order is fine or not clear. */
    fun fix(titles: List<String>): List<Int>? {
        if (titles.size < 4) return null
        val numbers = titles.map { BookIdentity.chapterNumber(it) }
        val numbered = numbers.indices.filter { numbers[it] != null }
        if (numbered.size < titles.size * 0.8) return null
        val inOrder = numbered.map { numbers[it]!! }
        if (inOrder.zipWithNext().all { (a, b) -> a <= b }) return null
        // A number that comes back means volumes that start again at 1, or a typing mistake.
        if (inOrder.toSet().size != inOrder.size || numbered.any { BookIdentity.namesVolume(titles[it]) }) return null
        // "Chapter 1232" for 232 leaves a hole and jumps ahead. Then nothing is moved.
        val whole = inOrder.map { it.toInt() }.distinct()
        val missing = whole.max() - whole.min() + 1 - whole.size
        if (missing > maxOf(2, whole.size / 50)) return null

        val first = numbered.first()
        val last = numbered.last()
        val front = ArrayList<Int>()
        val back = ArrayList<Int>()
        // An unnumbered chapter in the middle, such as an extra scene, stays behind the one it follows.
        val followers = HashMap<Int, MutableList<Int>>()
        var leader = first
        for (i in titles.indices) when {
            numbers[i] != null -> leader = i
            i < first || opening.containsMatchIn(titles[i]) -> front += i
            i > last -> back += i
            else -> followers.getOrPut(leader) { ArrayList() } += i
        }
        return front + numbered.sortedBy { numbers[it] }.flatMap { listOf(it) + followers[it].orEmpty() } + back
    }

    /** The ids of [rows] in the right order, or null when nothing has to move. */
    fun idsInOrder(rows: List<ChapterRow>): List<String>? = fix(rows.map { it.title })?.map { rows[it].id }

    /** "It goes from chapter 10 to chapter 2." */
    fun describe(titles: List<String>): String {
        val numbers = titles.mapNotNull { BookIdentity.chapterNumber(it) }
        val (a, b) = numbers.zipWithNext().firstOrNull { (a, b) -> a > b } ?: return ""
        return "It goes from chapter ${plain(a)} straight to chapter ${plain(b)}."
    }

    private fun plain(n: Double): String = if (n == n.toLong().toDouble()) n.toLong().toString() else n.toString()
}
