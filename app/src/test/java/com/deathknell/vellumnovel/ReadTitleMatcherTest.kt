package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.taste.ReadTitleMatcher
import com.deathknell.vellumnovel.data.taste.ReadTitleRepository
import com.deathknell.vellumnovel.data.taste.ReadingListParser
import com.deathknell.vellumnovel.data.taste.SharedLinks
import com.deathknell.vellumnovel.data.taste.TitleIndex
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
    fun smallSpellingDifferencesAreSeenThrough() {
        for ((a, b) in listOf(
            "The Colour of Rust" to "The Color of Rust", "Grey Harbour" to "Gray Harbor", "Shadow Keep" to "Shadowkeep",
            "The Organised Dungeon" to "The Organized Dungeon", "The Jewelled Crown" to "The Jeweled Crown", "Centre of the Maze" to "Center of the Maze",
            "The Archivist of Ash" to "The Archivest of Ash", "Lord of the Mountain Gate" to "Lord of the Moutain Gate",
            "The Forgotten Warden" to "The Forgotten Warden: An Endless Tower LitRPG",
            "Reign of the Nightingale (Web Novel)" to "Reign of the Nightignale | Royal Road"
        )) {
            assertTrue("$a = $b", b in TitleIndex(listOf(a)))
            assertTrue("$b = $a", a in TitleIndex(listOf(b)))
        }
    }

    @Test
    fun aSimilarTitleOfAnotherNovelIsNotHidden() {
        for ((a, b) in listOf(
            "The Last Hunter" to "The Lost Hunter", "Dragon Rider" to "Dragon Raider", "The Hunter of Gates" to "The Hunted of Gates",
            "Level 99 Archivist Returns" to "Level 98 Archivist Returns", "Immortal King" to "Immoral King", "The Iron Door" to "The Iron Moor",
            "Return of the Mage" to "Return of the Sage", "The Quiet Kingdom Falls" to "The Quiet Kingdoms Fall",
            "Glass Tower" to "Glass Tower: Rise of the Weakest", "A Thousand Winter Nights" to "A Thousand Winter Knights",
            "The Warrior Queen" to "The Warrior", "Song of the Commander" to "Song of the Commoner"
        )) {
            assertFalse("$a is not $b", b in TitleIndex(listOf(a)))
            assertFalse("$b is not $a", a in TitleIndex(listOf(b)))
        }
        assertFalse("anything" in TitleIndex())
    }

    @Test
    fun aListIsAddedOnceWhateverTheSpelling() {
        val list = ReadingListParser.parse("Grey Harbour\nGray Harbor\nGlass Tower\nPale Station")
        assertEquals(listOf("Grey Harbour", "Pale Station"), ReadTitleRepository.newOnes(list, TitleIndex(listOf("The Glass Tower"))).map { it.title })
    }

    @Test
    fun linksAreFoundInSharedText() {
        assertEquals(listOf("https://example.org/book/12"), SharedLinks.all("Read \"Glass Tower\" (https://example.org/book/12)!"))
        assertEquals(listOf("https://www.example.org/a_(b)"), SharedLinks.all("so good www.example.org/a_(b)."))
        assertEquals(listOf("https://a.example/one", "https://b.example/two?x=1"), SharedLinks.all("https://a.example/one,\nhttps://b.example/two?x=1"))
        assertEquals(listOf("https://site.example/fiction/12"), SharedLinks.all(" site.example/fiction/12 "))
        assertEquals(emptyList<String>(), SharedLinks.all("Glass Tower and/or Pale Station"))
        assertEquals("Glass Tower", SharedLinks.words("\n \"Glass Tower\"\nby someone"))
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
