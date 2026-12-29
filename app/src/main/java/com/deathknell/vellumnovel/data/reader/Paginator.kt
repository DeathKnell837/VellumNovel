package com.deathknell.vellumnovel.data.reader

import kotlin.math.ceil

/** Line positions of a block that was laid out, in pixels from the top of the block. */
interface LineMap {
    val lineCount: Int
    fun top(line: Int): Float
    fun bottom(line: Int): Float
    fun startChar(line: Int): Int
}

/** The lines of one block that sit on one page. */
data class PagePart(
    val block: Int,
    /** First letter shown, counted from the start of the block. */
    val startChar: Int,
    /** How far the block is shifted up, and how much of it is seen. */
    val topPx: Int,
    val heightPx: Int,
    val yPx: Int
)

data class BookPage(val parts: List<PagePart>, val hasTitle: Boolean = false)

/**
 * Cuts blocks into pages at line breaks. A page draws the same laid out block shifted up, so the
 * lines on screen are the lines that were counted and nothing is ever cut in half.
 */
class Paginator(
    private val pageHeight: Int,
    private val titleHeight: Int,
    private val gapAfter: (block: Int) -> Int,
    private val lines: (block: Int) -> LineMap
) {
    /** [onPage] is called for every finished page, so the first ones can be shown early. */
    fun paginate(blockCount: Int, onPage: (BookPage) -> Unit): Int {
        var pages = 0
        var parts = ArrayList<PagePart>()
        var title = titleHeight > 0
        var used = if (title) titleHeight else 0

        fun finish() {
            onPage(BookPage(parts, title))
            pages++
            parts = ArrayList()
            title = false
            used = 0
        }

        for (b in 0 until blockCount) {
            val map = lines(b)
            var line = 0
            while (line < map.lineCount) {
                val top = map.top(line)
                val room = pageHeight - used
                var last = line - 1
                while (last + 1 < map.lineCount && map.bottom(last + 1) - top <= room) last++
                val pageStarted = parts.isNotEmpty() || title
                val left = map.lineCount - line
                // One lonely line at the foot of a page reads badly, so it goes to the next one.
                val lonely = last == line && left > 2 && pageStarted
                if ((last < line || lonely) && pageStarted) {
                    finish()
                    continue
                }
                if (last < line) last = line
                val height = ceil(map.bottom(last) - top).toInt().coerceAtLeast(1)
                parts.add(PagePart(b, map.startChar(line), top.toInt(), height, used))
                used += height
                line = last + 1
                if (line < map.lineCount) finish() else used += gapAfter(b)
            }
        }
        if (parts.isNotEmpty() || title || pages == 0) finish()
        return pages
    }

    companion object {
        /** Page that shows this place: the last one that starts at or before it. */
        fun pageOf(pages: List<BookPage>, block: Int, charInBlock: Int): Int {
            var found = 0
            for (i in pages.indices) {
                val first = pages[i].parts.firstOrNull() ?: continue
                if (first.block < block || (first.block == block && first.startChar <= charInBlock)) found = i else break
            }
            return found
        }
    }
}
