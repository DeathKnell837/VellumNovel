package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.local.CategoryEntity
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.LibraryContentView
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.NsfwKindEntity
import com.deathknell.vellumnovel.ui.screens.LibraryChoices
import com.deathknell.vellumnovel.ui.screens.LibrarySort
import com.deathknell.vellumnovel.ui.screens.buildLibraryPage
import com.deathknell.vellumnovel.ui.screens.continueReading
import com.deathknell.vellumnovel.ui.screens.factsLine
import com.deathknell.vellumnovel.ui.screens.kindNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryModelTest {
    private val shelves = listOf(
        CategoryEntity(1, "Reading", 0, true), CategoryEntity(2, "Plan to Read", 1, true), CategoryEntity(3, "Completed", 2, true),
        CategoryEntity(4, "On Hold", 3, true), CategoryEntity(5, "Dropped", 4, true), CategoryEntity(9, "Night reads", 6), CategoryEntity(10, "Empty", 7)
    )

    private fun book(id: String, shelf: Long = 2, source: String = "local", total: Int = 100, saved: Int = total, at: Int = 0, readAt: Long = 0, added: Long = 0) =
        NovelEntity(id = id, sourceId = source, externalId = id, title = id, categoryId = shelf, inLibrary = true, totalChapters = total,
            downloadedChapters = saved, lastReadChapterIndex = at, lastReadAt = readAt, addedAt = added)

    private val books = listOf(
        book("Ash", shelf = 1, at = 47, total = 186, readAt = 50),
        book("Birch", added = 9),
        book("Cedar", shelf = 9, source = "royalroad", saved = 3),
        book("Dune grass", shelf = 3),
        book("Elm", source = "tracked", saved = 0)
    )
    private val ratings = mapOf("Ash" to ContentRating.SAFE, "Birch" to ContentRating.NSFW, "Cedar" to ContentRating.SAFE, "Dune grass" to ContentRating.UNSURE)

    private val kinds = listOf(NsfwKindEntity(1, "Harem"), NsfwKindEntity(2, "Dark"), NsfwKindEntity(3, "Empty kind"))
    /** Cedar is not NSFW, and 9 was deleted. */
    private val kindsOf = mapOf("Ash" to setOf(2L, 1L), "Birch" to setOf(1L), "Cedar" to setOf(2L), "Elm" to setOf(9L))

    private fun page(view: LibraryContentView = LibraryContentView.ALL, choices: LibraryChoices = LibraryChoices(), search: String = "") =
        buildLibraryPage(books, { ratings[it] ?: ContentRating.UNCHECKED }, shelves, view, choices, search, kinds) { kindsOf[it].orEmpty() }

    @Test
    fun countsAreTrue() {
        val all = page()
        assertEquals(5 to 1, all.allCount to all.nsfwCount)
        assertEquals("categories only show with the NSFW books", 0, all.kinds.size)
        assertEquals(listOf("All" to 5, "Reading" to 1, "Want to read" to 2, "Finished" to 1, "Night reads" to 1), all.shelves.map { it.name to it.count })
        assertEquals(1, all.unchecked)
        assertEquals(1, all.unsure)
        assertEquals(listOf("royalroad"), all.sites)
        val safe = page(LibraryContentView.SAFE)
        assertEquals("hiding NSFW hides nothing else", listOf(4, 1, 1, 1, 1), safe.shelves.map { it.count })
        assertEquals(4, safe.allCount)
    }

    @Test
    fun nsfwCategories() {
        val rated = mapOf("Ash" to ContentRating.NSFW, "Birch" to ContentRating.NSFW, "Elm" to ContentRating.NSFW)
        fun nsfw(kind: Long = 0, search: String = "", view: LibraryContentView = LibraryContentView.NSFW) =
            buildLibraryPage(books, { rated[it] ?: ContentRating.SAFE }, shelves, view, LibraryChoices(kind = kind), search, kinds) { kindsOf[it].orEmpty() }
        assertEquals(listOf("Harem" to 2, "Dark" to 1, "Empty kind" to 0, "No category" to 1), nsfw().kinds.map { it.name to it.count })
        assertEquals(setOf("Ash", "Birch"), nsfw(1).books.map { it.id }.toSet())
        assertEquals(listOf("Elm"), nsfw(LibraryChoices.NO_KIND).books.map { it.id })
        assertEquals("a deleted category falls back to all of them", 3, nsfw(77).books.size)
        assertEquals("the choice does not touch the other books", 5, nsfw(1, view = LibraryContentView.ALL).books.size)
        assertEquals("the name can be searched", listOf("Ash"), nsfw(search = "dark", view = LibraryContentView.ALL).books.map { it.id })
        assertEquals("Harem, Dark", kindNames(kinds, kindsOf.getValue("Ash")))
    }

    @Test
    fun filtersAndSorts() {
        assertEquals(listOf("Ash", "Birch"), page().books.take(2).map { it.id })
        assertEquals(listOf("Cedar"), page(choices = LibraryChoices(site = "royalroad")).books.map { it.id })
        assertEquals(listOf("Elm"), page(choices = LibraryChoices(needsFile = true)).books.map { it.id })
        assertEquals(3, page(choices = LibraryChoices(offlineOnly = true)).books.size)
        assertEquals("Ash", page(choices = LibraryChoices(sort = LibrarySort.MOST_CHAPTERS)).books.first().id)
        assertEquals("a finished book has nothing left", "Dune grass", page(choices = LibraryChoices(sort = LibrarySort.MOST_LEFT)).books.last().id)
        assertEquals(listOf("Dune grass"), page(search = "GRASS").books.map { it.id })
        assertEquals("a shelf that was deleted falls back to All", 5, page(choices = LibraryChoices(shelf = 77)).books.size)
    }

    @Test
    fun choicesSurviveARestart() {
        val c = LibraryChoices(shelf = 9, sort = LibrarySort.AUTHOR, offlineOnly = true, needsFile = false, site = "royalroad", kind = 4)
        assertEquals(c, LibraryChoices.decode(c.encode()))
        assertEquals(LibraryChoices(), LibraryChoices.decode(""))
        assertEquals(LibraryChoices(), LibraryChoices.decode("sort=GONE;shelf=x"))
    }

    @Test
    fun factsArePlain() {
        assertEquals("Chapter 48 of 186", factsLine(books[0]))
        assertEquals("Not started · 1,457 chapters", factsLine(book("x", total = 1457)))
        assertEquals("Not started · 1 chapter", factsLine(book("x", total = 1)))
        assertEquals("Finished · 100 chapters", factsLine(books[3]))
        assertEquals("Needs its file", factsLine(books[4]))
        assertEquals("Chapter 1 of 1,457", factsLine(book("x", total = 1457, readAt = 3)))
        assertEquals("No chapters yet", factsLine(book("x", total = 0)))
    }

    @Test
    fun continueReadingSkipsFinishedAndHidden() {
        val opened = listOf(book("a", shelf = 1, readAt = 1), book("b", shelf = 3, readAt = 9), book("c", shelf = 1, readAt = 5))
        assertEquals("c", continueReading(opened, emptySet(), false)?.id)
        assertEquals("a", continueReading(opened, setOf("c"), true)?.id)
        assertNull(continueReading(listOf(book("never")), emptySet(), false))
    }
}
