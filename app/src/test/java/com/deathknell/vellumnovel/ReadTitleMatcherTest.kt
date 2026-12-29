package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.taste.ReadTitleMatcher
import com.deathknell.vellumnovel.data.taste.ReadingListParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadTitleMatcherTest {
    private fun same(a: String, b: String) = ReadTitleMatcher.keysOf(a).any { it in ReadTitleMatcher.keysOf(b) }

    @Test
    fun sameNovelWrittenDifferently() {
        val name = "The Warden's Cage"
        listOf(
            "Warden’s Cage", "the wardens cage", "THE WARDEN'S CAGE", "The Warden`s Cage",
            "The Warden's Cage | NovelPing", "The Warden's Cage - Novel Bin", "The Warden's Cage – Light Novel World",
            "The Warden's Cage | somesite.com", "The Warden's Cage | Royal Road", "The Warden's Cage - WebNovel",
            "The Warden's Cage (WN)", "[Completed] The Warden's Cage", "The Warden's Cage [Completed] (Web Novel)",
            "The Warden's Cage - Completed", "The_Warden's_Cage_Web_Novel.epub", "The Warden's Cage 1-1500 END.epub",
            "The Warden's Cage - Chapter 500", "The Warden's Cage (1500 chapters)", "The Warden's Cage (2021)",
            "The Warden's Cage: A LitRPG Adventure", "The Warden's Cage - A Dark Fantasy",
            "The Warden's Cage (A LitRPG Apocalypse) [Book 1]",
            "Warden Prison / The Warden's Cage", "Prison of Keepers (The Warden's Cage)", "Warden Prison a.k.a. The Warden's Cage"
        ).forEach { assertTrue(it, same(name, it)) }
        assertTrue(same("Lord of the Pale Door", "Lord of Pale Door"))
        assertTrue(same("Ash & Bone", "Ash and Bone"))
        assertTrue(same("Café Null", "Cafe Null"))
        assertTrue(same("Sixty-Nine Doors", "Sixty Nine Doors"))
        assertTrue(same("Iron Oath II", "Iron Oath 2"))
        assertTrue(same("Iron Oath: Book II", "Iron Oath: A Progression Fantasy (Book 2)"))
    }

    @Test
    fun sequelsAndOtherNovelsStayApart() {
        val name = "Iron Oath"
        listOf(
            "Iron Oath: Ragnarok", "Iron Oath 2", "Iron Oath II", "Iron Oath (Book 2)", "Iron Oath - Season 2", "Iron Oath, Vol. 3",
            "Iron Oath (Side Story)", "Iron Oath: Rebirth", "Iron Oath - Apocalypse", "Return of the Iron Oath", "Iron Oaths",
            "Iron Oath [Completed] 2", "Second Name (Sequel to Iron Oath)"
        ).forEach { assertFalse(it, same(name, it)) }
        assertFalse(same("Iron Oath 2", "Iron Oath 3"))
        assertFalse(same("Level 99 Hunter", "Level 9 Hunter"))
    }

    @Test
    fun shortAndOddTitlesKeepAKey() {
        assertEquals("86", ReadTitleMatcher.keyOf("86"))
        assertEquals("novel", ReadTitleMatcher.keyOf("Novel"))
        assertTrue(ReadTitleMatcher.keyOf("The").isNotEmpty())
        assertTrue(ReadTitleMatcher.keyOf("[Completed]").isNotEmpty())
        assertEquals("", ReadTitleMatcher.keyOf("  "))
        assertEquals(1, ReadTitleMatcher.keysOf("Plain Title").size)
    }

    @Test
    fun readsAPastedList() {
        val list = ReadingListParser.parse(
            """
            ## My list
            Finished:
            1. Glass Tower by N. Bellweather
            2) Raised by Wolves
            - Chosen by the Abyss
            * [x] "Pale Station" by quietpen
            • 3 Doors Down
            Hunted by Night by Ora Lin
            Hollow Garden - 9/10
            the glass tower
            https://example.org/list

            """.trimIndent()
        )
        assertEquals(
            listOf("Glass Tower", "Raised by Wolves", "Chosen by the Abyss", "Pale Station", "3 Doors Down", "Hunted by Night", "Hollow Garden"),
            list.map { it.title }
        )
        assertEquals("N. Bellweather", list[0].author)
        assertEquals("", list[1].author)
        assertEquals("quietpen", list[3].author)
        assertNull(ReadingListParser.parseLine("-----"))
    }
}
