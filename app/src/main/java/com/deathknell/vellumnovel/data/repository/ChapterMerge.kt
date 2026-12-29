package com.deathknell.vellumnovel.data.repository

import com.deathknell.vellumnovel.data.local.ChapterRow
import com.deathknell.vellumnovel.data.sources.RemoteChapterRef
import com.deathknell.vellumnovel.data.sources.chapterKey

/**
 * Lines up a site's chapter list with the chapters already saved. Chapters are recognised by their
 * address, so saved text, read marks and the reading place stay with the right chapter when the site
 * adds or removes one in the middle.
 */
internal object ChapterMerge {
    class Slot(val index: Int, val existing: ChapterRow?, val title: String, val sourceUrl: String, val ref: RemoteChapterRef?)

    class Plan(val slots: List<Slot>, val removed: List<String>, val newIndexOf: Map<Int, Int>) {
        val placesMoved: Boolean get() = slots.any { it.existing != null && it.existing.chapterIndex != it.index }
        val added: List<Slot> get() = slots.filter { it.existing == null }
    }

    /** [keep] holds chapter numbers that may not disappear: bookmarks, highlights and the reading place. */
    fun plan(sourceId: String, saved: List<ChapterRow>, fromSite: List<RemoteChapterRef>, keep: Set<Int> = emptySet()): Plan {
        val byKey = HashMap<String, ChapterRow>(saved.size * 2)
        for (row in saved) chapterKey(sourceId, row.sourceUrl).takeIf { it.isNotEmpty() }?.let { byKey.putIfAbsent(it, row) }
        val byIndex = saved.associateBy { it.chapterIndex }
        val used = HashSet<String>()

        val matches = fromSite.map { ref -> byKey[chapterKey(sourceId, ref.sourceUrl)]?.takeIf { used.add(it.id) } }.toMutableList()
        // A site that moved to new addresses: the same place with the same title is the same chapter.
        fromSite.forEachIndexed { i, ref ->
            if (matches[i] != null) return@forEachIndexed
            val row = byIndex[ref.index] ?: return@forEachIndexed
            if (row.id !in used && (row.sourceUrl.isBlank() || sameTitle(row.title, ref.title))) {
                used.add(row.id)
                matches[i] = row
            }
        }

        // A list that lost most of its chapters is more likely a bad answer than a real change.
        // A story feed only ever holds the newest few, so there the older ones always stay.
        val looksBroken = sourceId == "rss_serial" || (saved.size >= 10 && fromSite.size < saved.size / 2)
        val left = saved.filter { it.id !in used }
        val stay = left.filter { looksBroken || it.isDownloaded || it.chapterIndex in keep }
        val removed = left.map { it.id } - stay.map { it.id }.toSet()

        // Chapters only the phone still has go right after the chapter they used to follow.
        val placeInSite = HashMap<String, Int>()
        matches.forEachIndexed { i, row -> if (row != null) placeInSite[row.id] = i }
        val after = HashMap<Int, MutableList<ChapterRow>>()
        var lastPlace = -1
        val stayIds = stay.mapTo(HashSet()) { it.id }
        for (row in saved.sortedBy { it.chapterIndex }) {
            if (row.id in stayIds) after.getOrPut(lastPlace) { ArrayList() }.add(row)
            else placeInSite[row.id]?.let { lastPlace = it }
        }

        val slots = ArrayList<Slot>(fromSite.size + stay.size)
        fun addKept(place: Int) = after[place].orEmpty().forEach { slots.add(Slot(slots.size, it, it.title, it.sourceUrl, null)) }
        addKept(-1)
        fromSite.forEachIndexed { i, ref ->
            val row = matches[i]
            slots.add(Slot(slots.size, row, ref.title.ifBlank { row?.title.orEmpty() }, ref.sourceUrl.ifBlank { row?.sourceUrl.orEmpty() }, ref))
            addKept(i)
        }
        return Plan(slots, removed, slots.mapNotNull { s -> s.existing?.let { it.chapterIndex to s.index } }.toMap())
    }

    private fun sameTitle(a: String, b: String): Boolean {
        fun plain(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
        return plain(a).isNotEmpty() && plain(a) == plain(b)
    }
}

/** Which chapters to save on the phone. */
sealed interface DownloadRange {
    /** Every chapter that isn't saved yet. */
    data object All : DownloadRange

    /** Chapters not marked as read. */
    data object Unread : DownloadRange

    /** The next [count] chapters from the reading place on. */
    data class Next(val count: Int) : DownloadRange

    /** Hand-picked chapters. */
    data class Only(val chapterIds: Set<String>) : DownloadRange

    fun pick(rows: List<ChapterRow>, readingAt: Int): List<ChapterRow> {
        val missing = rows.filter { !it.isDownloaded }
        return when (this) {
            All -> missing
            Unread -> missing.filter { !it.isRead }
            is Next -> rows.filter { it.chapterIndex >= readingAt }.take(count).filter { !it.isDownloaded }
            is Only -> missing.filter { it.id in chapterIds }
        }
    }
}
