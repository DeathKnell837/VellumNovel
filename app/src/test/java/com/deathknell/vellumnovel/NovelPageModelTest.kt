package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.edits.BookDetails
import com.deathknell.vellumnovel.data.edits.NovelEdit
import com.deathknell.vellumnovel.data.edits.ShownTags
import com.deathknell.vellumnovel.data.local.ChapterRow
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.ContentRatingEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.Shelves
import com.deathknell.vellumnovel.ui.screens.novel.ChapterList
import com.deathknell.vellumnovel.ui.screens.novel.ReadKind
import com.deathknell.vellumnovel.ui.screens.novel.SiteInfo
import com.deathknell.vellumnovel.ui.screens.novel.factsLine
import com.deathknell.vellumnovel.ui.screens.novel.ratingReason
import com.deathknell.vellumnovel.ui.screens.novel.ratingText
import com.deathknell.vellumnovel.ui.screens.novel.readButton
import com.deathknell.vellumnovel.ui.screens.novel.readingTimeText
import com.deathknell.vellumnovel.ui.screens.novel.visibleChapters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelPageModelTest {
    private val phone = SiteInfo("On this phone", online = false)
    private val site = SiteInfo("Royal Road", online = true)

    private fun novel(source: String = "local", last: Int = 0, at: Long = 0L, saved: Int = 1) =
        NovelEntity(id = "n", sourceId = source, externalId = "n", title = "T", lastReadChapterIndex = last, lastReadAt = at, downloadedChapters = saved)

    private fun chapters(count: Int, read: Int = 0, saved: Int = 0, title: (Int) -> String = { "Chapter ${it + 1}" }) =
        ChapterList.of((0 until count).map { ChapterRow("c$it", "n", it, title(it), "", it < saved, it < read, 1000, 0L) })

    @Test
    fun theMainButtonSaysWhatItDoes() {
        assertEquals("Start reading", readButton(novel(), chapters(10), phone).label)
        readButton(novel(last = 47, at = 5L), chapters(100, read = 47), phone).let {
            assertEquals("Continue, chapter 48", it.label)
            assertEquals(47, it.chapterIndex)
        }
        assertEquals("Read again", readButton(novel(last = 9, at = 5L).copy(categoryId = Shelves.FINISHED), chapters(10, read = 10), phone).label)
        assertEquals("Choose the book file", readButton(novel("tracked", saved = 0), chapters(0), phone).label)
        assertEquals(ReadKind.MOVE, readButton(novel("tapas"), chapters(0), site.copy(gone = true)).kind)
        assertEquals(ReadKind.WAIT, readButton(novel("royalroad"), chapters(0), site).kind)
    }

    @Test
    fun aReadMarkNeverMovesThePlace() {
        // 1.4.0 marked a chapter as read on opening it.
        val b = readButton(novel(last = 9, at = 5L), chapters(15, read = 10), site)
        assertEquals("Continue, chapter 10", b.label)
        assertEquals(9, b.chapterIndex)
    }

    @Test
    fun readingAgainStaysOnTheChapter() {
        assertEquals(3, readButton(novel(last = 3, at = 5L), chapters(10, read = 10), site).chapterIndex)
    }

    @Test
    fun numbersComeFromTitles() {
        val list = chapters(6) { if (it == 0) "Prologue" else "Chapter $it: Name" }
        assertNull(list.numberAt(0))
        assertEquals("Continue, chapter 4", readButton(novel(last = 4, at = 1L), list, phone).label)
        assertEquals("Continue reading", readButton(novel(last = 0, at = 1L), list, phone).label)
        assertEquals(3, list.positionOfNumber(3))
        assertEquals(5, list.positionOfNumber(900))
    }

    @Test
    fun findingChapters() {
        val list = chapters(200, read = 20)
        assertEquals(11, visibleChapters(list, false, false, "12").first())
        assertTrue(111 in visibleChapters(list, false, false, "12"))
        assertEquals(20, visibleChapters(list, true, false, "").first())
        assertEquals(199, visibleChapters(list, false, true, "").first())
        assertTrue(visibleChapters(list, false, false, "dragon").isEmpty())
    }

    @Test
    fun savedChaptersCanBeListedAlone() {
        val list = chapters(200, read = 20, saved = 25)
        assertEquals((0 until 25).toList(), visibleChapters(list, false, false, "", savedOnly = true))
        assertEquals((20 until 25).toList(), visibleChapters(list, true, false, "", savedOnly = true))
    }

    @Test
    fun theNsfwAnswerSaysWhy() {
        val seen = ContentRatingEntity("n", ContentRating.NSFW.name, 90, "The tags say Adult.\nSeveral chapters are explicit.\nThird.", null, 1, 1L)
        assertEquals("Looks NSFW", ratingText(seen))
        assertEquals("The tags say Adult. Several chapters are explicit.", ratingReason(seen))
        assertEquals("You marked this as not NSFW", ratingText(seen.copy(userChoice = ContentRating.SAFE.name)))
        assertEquals("The app hasn't checked it yet.", ratingReason(null))
    }

    @Test
    fun plainWords() {
        assertEquals("1,457 chapters\nOn this phone", factsLine(novel(), 1457, "On this phone"))
        assertEquals("Completed \u00B7 1 chapter\nRoyal Road", factsLine(novel("royalroad"), 1, "Royal Road"))
        assertEquals("About 40 minutes", readingTimeText(9_200))
        assertEquals("About 109 hours", readingTimeText(1_500_000))
        assertEquals(listOf("LitRPG", "Horror"), ShownTags.of(listOf("Local", "EPUB", "LitRPG", "litrpg", "Provider:X", "Horror", "", "Series: The Tower 2")))
    }

    @Test
    fun ownDetailsSurviveARefresh() {
        val fromSite = BookDetails("Old title", "A", "S", "x,y")
        val edit = NovelEdit.between(fromSite, fromSite.copy(title = "My title"))
        assertEquals("My title", edit.title)
        assertNull(edit.author)
        val refreshed = BookDetails("New title", "A", "Longer", "x,y,z")
        assertEquals(refreshed.copy(title = "My title"), edit.applyTo(refreshed))
        assertEquals(refreshed, edit.rebase(refreshed).original)
        // The site's words are remembered, not the reader's own, when nothing was refreshed.
        assertEquals("Old title", edit.rebase(edit.applyTo(fromSite)).original.title)
        assertTrue(NovelEdit.between(fromSite, fromSite).isEmpty)
    }
}
