package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.engine.TitleCleaner
import org.junit.Assert.assertEquals
import org.junit.Test

/** The titles are made up. Only the way sites add themselves to a title is real. */
class TitleCleanerTest {

    @Test
    fun takesSiteNamesOff() {
        val cases = mapOf(
            "The Lantern Keeper | NovelPing" to "The Lantern Keeper",
            "The Lantern Keeper |NovelPing" to "The Lantern Keeper",
            "The Lantern Keeper - NovelPing" to "The Lantern Keeper",
            "The Lantern Keeper – FreshNovelHub" to "The Lantern Keeper",
            "The Lantern Keeper | Royal Road" to "The Lantern Keeper",
            "The Lantern Keeper - Scribble Hub" to "The Lantern Keeper",
            "The Lantern Keeper — RoyalRoad" to "The Lantern Keeper",
            "The Lantern Keeper - WebNovel" to "The Lantern Keeper",
            "The Lantern Keeper | example.com" to "The Lantern Keeper",
            "The Lantern Keeper - www.example.net" to "The Lantern Keeper",
            "The Lantern Keeper (example.org)" to "The Lantern Keeper",
            "The Lantern Keeper [NovelPing]" to "The Lantern Keeper",
            "[example.com] The Lantern Keeper" to "The Lantern Keeper",
            "The Lantern Keeper downloaded from example.com" to "The Lantern Keeper",
            "The Lantern Keeper | Light Novel World" to "The Lantern Keeper",
            "The Lantern Keeper | Read Novels Online Free" to "The Lantern Keeper",
            "The Lantern Keeper - Read The Lantern Keeper Novel Online For Free - NovelPing" to "The Lantern Keeper",
            "Read The Lantern Keeper Novel Online Free" to "The Lantern Keeper",
            "Read The Lantern Keeper Light Novel Online" to "The Lantern Keeper",
            "The Lantern Keeper Novel Read Online Free" to "The Lantern Keeper",
            "The Lantern Keeper | Quiet Moon Translations" to "The Lantern Keeper",
            "The Lantern Keeper [Quiet Moon Translations]" to "The Lantern Keeper",
            "The Lantern Keeper.epub" to "The Lantern Keeper",
            "The Lantern Keeper (EPUB)" to "The Lantern Keeper",
            "  The   Lantern Keeper  | NovelPing " to "The Lantern Keeper",
            "Ash - The Second Door | NovelPing" to "Ash - The Second Door",
            "灯台の守り人 | NovelPing" to "灯台の守り人",
            "9 Doors | NovelPing" to "9 Doors"
        )
        for ((raw, clean) in cases) assertEquals(raw, clean, TitleCleaner.clean(raw))
    }

    @Test
    fun leavesRealTitlesAlone() {
        val titles = listOf(
            "The Lantern Keeper",
            "Ash - The Second Door",
            "Ash – Volume 2",
            "Iron Tower: A LitRPG Adventure",
            "The Tower | A Tale of Nine Doors",
            "The Novelist's Last Page",
            "Notes on Fire - Novelist",
            "Trapped in a Webnovel as a Side Character",
            "My Online Life Is Free",
            "Read the Room",
            "Reading Stones - Book One",
            "The Lantern Keeper (Web Novel)",
            "The Lantern Keeper (Light Novel)",
            "The Lantern Keeper [Complete]",
            "The Lantern Keeper (1-540)",
            "Half-Blood Archivist",
            "S-Rank Clerk - Season 2",
            "Dr. Moss and Mr. Vane",
            "World of Free Books",
            "Library - The Novel",
            "Vol.2 Ash",
            "NovelPing",
            "| NovelPing",
            "3 - 1 = 2",
            "???",
            ""
        )
        for (title in titles) assertEquals(title, TitleCleaner.clean(title))
    }

    @Test
    fun cleaningTwiceChangesNothingMore() {
        for (raw in listOf("The Lantern Keeper | NovelPing", "Ash - The Second Door", "Read X Yard Novel Online Free - example.com")) {
            val once = TitleCleaner.clean(raw)
            assertEquals(once, TitleCleaner.clean(once))
        }
    }
}
