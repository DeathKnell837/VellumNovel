package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.local.ChapterRow
import com.deathknell.vellumnovel.data.repository.ChapterMerge
import com.deathknell.vellumnovel.data.repository.DownloadRange
import com.deathknell.vellumnovel.data.sources.RemoteChapterRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterMergeTest {
    private fun url(n: Int, words: String = "x") = "https://www.royalroad.com/fiction/1/$words/chapter/$n/"
    private fun row(i: Int, n: Int, saved: Boolean = false, read: Boolean = false, url: String = url(n)) =
        ChapterRow(id = "c$n", novelId = "rr_1", chapterIndex = i, title = "Part $n", sourceUrl = url, isDownloaded = saved, isRead = read, wordCount = 0, updatedAt = 0L)
    private fun site(vararg n: Int, words: String = "x") = n.mapIndexed { i, x -> RemoteChapterRef(i, "Part $x", url(x, words)) }

    @Test
    fun newChaptersAtTheEndLeaveTheRestAlone() {
        val plan = ChapterMerge.plan("royalroad", listOf(row(0, 11), row(1, 12)), site(11, 12, 13))
        assertFalse(plan.placesMoved)
        assertEquals(listOf(2), plan.added.map { it.index })
    }

    @Test
    fun aChapterPutInTheMiddleMovesTheOnesAfterIt() {
        val plan = ChapterMerge.plan("royalroad", listOf(row(0, 11), row(1, 12), row(2, 13)), site(11, 99, 12, 13))
        assertTrue(plan.placesMoved)
        assertEquals(mapOf(0 to 0, 1 to 2, 2 to 3), plan.newIndexOf)
    }

    @Test
    fun aRenamedStoryKeepsItsChapters() {
        val plan = ChapterMerge.plan("royalroad", listOf(row(0, 11), row(1, 12)), site(11, 12, words = "new-name"))
        assertTrue(plan.added.isEmpty())
        assertEquals(url(12, "new-name"), plan.slots[1].sourceUrl)
    }

    @Test
    fun changedAddressesFallBackToPlaceAndTitle() {
        val old = listOf(row(0, 1, url = "https://old.example/a"), row(1, 2, url = "https://old.example/b"))
        val fresh = listOf(RemoteChapterRef(0, "Part 1", "https://new.example/1"), RemoteChapterRef(1, "Another name", "https://new.example/2"))
        val plan = ChapterMerge.plan("ext_x", old, fresh)
        assertEquals("c1", plan.slots[0].existing?.id)
        assertEquals(listOf("c2"), plan.removed)
    }

    @Test
    fun savedAndMarkedChaptersNeverDisappear() {
        val rows = listOf(row(0, 11), row(1, 12, saved = true), row(2, 13), row(3, 14))
        val plan = ChapterMerge.plan("royalroad", rows, site(11, 14), keep = setOf(2))
        assertEquals(listOf("c11", "c12", "c13", "c14"), plan.slots.map { it.existing?.id })
        assertTrue(plan.removed.isEmpty())
    }

    @Test
    fun aHalfAnswerDeletesNothing() {
        val rows = (0 until 40).map { row(it, 100 + it) }
        assertTrue(ChapterMerge.plan("royalroad", rows, site(100, 101)).removed.isEmpty())
    }

    @Test
    fun aStoryFeedKeepsChaptersThatScrolledOff() {
        val rows = (0 until 5).map { row(it, it, url = "https://writer.example/p$it") }
        val feed = (3 until 7).mapIndexed { i, n -> RemoteChapterRef(i, "Part $n", "https://writer.example/p$n") }
        val plan = ChapterMerge.plan("rss_serial", rows, feed)
        assertEquals((0 until 7).map { "https://writer.example/p$it" }, plan.slots.map { it.sourceUrl })
    }

    @Test
    fun rangesPickOnlyWhatIsMissing() {
        val rows = (0 until 10).map { row(it, it, saved = it == 4, read = it < 3) }
        assertEquals(9, DownloadRange.All.pick(rows, 0).size)
        assertEquals(listOf(3, 5, 6, 7, 8, 9), DownloadRange.Unread.pick(rows, 0).map { it.chapterIndex })
        assertEquals(listOf(3, 5), DownloadRange.Next(3).pick(rows, 3).map { it.chapterIndex })
        assertEquals(listOf(9), DownloadRange.Only(setOf("c4", "c9")).pick(rows, 0).map { it.chapterIndex })
    }
}
