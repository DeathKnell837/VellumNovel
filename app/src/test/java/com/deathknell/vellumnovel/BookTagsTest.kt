package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.engine.BookTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookTagsTest {

    @Test
    fun splitsTidiesAndDropsJunk() {
        assertEquals(
            listOf("Fantasy", "Dark Fantasy", "Slice of Life", "LitRPG", "Romance"),
            BookTags.tidy(listOf("Local", "fantasy, dark_fantasy", "Slice of life/LitRPG", "FANTASY", "Fiction and Novel things that go on far too long to be a tag", "ROMANCE", "EPUB", "https://example.com", "2021", "Last Update: 2020/01/02"))
        )
    }

    @Test
    fun keepsAgeMarksAndPairings() {
        assertEquals(listOf("R-18", "18+", "M/M", "F/F"), BookTags.tidy(listOf("R-18", "18+", "m/m, F/F")))
    }

    @Test
    fun splitsShopCategories() {
        assertEquals(listOf("Fiction", "Fantasy", "Epic"), BookTags.tidy(listOf("FICTION / Fantasy / Epic", "Fiction -- Fantasy", "Fiction > Fantasy")))
    }

    @Test
    fun seriesStaysOneTag() {
        assertEquals(listOf("Horror", "Series: Doors Lamps and Keys"), BookTags.tidy(listOf("Horror", "Series: Doors, Lamps and Keys")))
        assertTrue(BookTags.tidy(listOf("Local", "EPUB", "QuickNovel", "Provider:Something")).isEmpty())
    }
}
