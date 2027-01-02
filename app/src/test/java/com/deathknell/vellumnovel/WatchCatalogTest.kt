package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.media.MediaKind
import com.deathknell.vellumnovel.data.media.RawWatchEntry
import com.deathknell.vellumnovel.data.media.WatchCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchCatalogTest {

    @Test
    fun filtersOutShortsTrailersClipsAndCharacterVideos() {
        assertFalse(WatchCatalog.isFullWatchEntry("《MARRIAGETOXIN Season 2》 - Character PV (feat. Nakagawa)", "https://www.youtube.com/shorts/HT0y5mPBvc0"))
        assertFalse(WatchCatalog.isFullWatchEntry("《A Tale of the Secret Saint》#shorts", "https://www.youtube.com/watch?v=abc"))
        assertFalse(WatchCatalog.isFullWatchEntry("Mobile Suit Gundam RG XARX-ZERO | 2nd Trailer"))
        assertFalse(WatchCatalog.isFullWatchEntry("Special interview with Takeo Otsuka"))
        assertFalse(WatchCatalog.isFullWatchEntry("EP52 Preview 预告｜Some Show"))
        assertFalse(WatchCatalog.isFullWatchEntry("[New OP] Perfect World OST Opening Theme"))
        assertFalse(WatchCatalog.isFullWatchEntry("【会员抢先看】Some Show EP06"))
        assertFalse(WatchCatalog.isFullWatchEntry("Some Movie - Official Teaser Clip"))
        assertFalse(WatchCatalog.isFullWatchEntry("Regular title", "https://www.youtube.com/shorts/xyz"))

        assertTrue(WatchCatalog.isFullWatchEntry("A Certain Scientific Railgun S - Episode 19 (S2E19) [English Sub]", "https://www.youtube.com/watch?v=2qL2lscZhwA"))
        assertTrue(WatchCatalog.isFullWatchEntry("A Great North Christmas | Full Movie", "https://www.youtube.com/watch?v=Zd6VxvuMiTE"))
        assertTrue(WatchCatalog.isFullWatchEntry("Hijack (1998) | FULL MOVIE | Action, Ernie Hudson"))
        assertTrue(WatchCatalog.isFullWatchEntry("Mobile Suit Gundam SEED DESTINY - Episode47"))
    }

    @Test
    fun cleansAnimeAndMovieTitles() {
        val railgun = WatchCatalog.cleanWatchTitle("A Certain Scientific Railgun S - Episode 19 (S2E19) [English Sub]", MediaKind.ANIME)
        assertEquals("A Certain Scientific Railgun S", railgun.showTitle)
        assertEquals(19, railgun.episodeNumber)
        assertEquals("Episode 19", railgun.episodeLabel)

        val lapis = WatchCatalog.cleanWatchTitle("Lapis Re：LiGHTs - Episode 06 [English Sub]", MediaKind.ANIME)
        assertEquals("Lapis Re:LiGHTs", lapis.showTitle)
        assertEquals(6, lapis.episodeNumber)
        assertEquals("Episode 6", lapis.episodeLabel)

        val gundam = WatchCatalog.cleanWatchTitle("【EN Dub】Mobile Suit Gundam SEED DESTINY - Episode47", MediaKind.ANIME)
        assertEquals("Mobile Suit Gundam SEED DESTINY", gundam.showTitle)
        assertEquals(47, gundam.episodeNumber)

        val tropics = WatchCatalog.cleanWatchTitle("【English Sub】《Shiny and Moony》｜Episode 07｜TROPICS ENTERTAINMENT", MediaKind.ANIME)
        assertEquals("Shiny and Moony", tropics.showTitle)
        assertEquals(7, tropics.episodeNumber)

        val shin = WatchCatalog.cleanWatchTitle("Crayon Shinchan (TV Series) - Episode 881 [English Sub]", MediaKind.ANIME)
        assertEquals("Crayon Shinchan", shin.showTitle)
        assertEquals(881, shin.episodeNumber)

        val movie = WatchCatalog.cleanWatchTitle("Hijack (1998) | FULL MOVIE | Action, Ernie Hudson", MediaKind.MOVIE)
        assertEquals("Hijack", movie.showTitle)
        assertEquals("1998", movie.year)
        assertNull(movie.episodeNumber)
    }

    @Test
    fun groupsEpisodesUnderOneShowInAscendingOrder() {
        val raw = listOf(
            RawWatchEntry("id19", "A Certain Scientific Railgun S - Episode 19 (S2E19) [English Sub]", "https://i.ytimg.com/vi/id19/hqdefault.jpg", published = "2026-12-30"),
            RawWatchEntry("idPV", "《MARRIAGETOXIN》 - Character PV", "https://i.ytimg.com/vi/idPV/hqdefault.jpg", linkUrl = "https://www.youtube.com/shorts/idPV"),
            RawWatchEntry("id17", "A Certain Scientific Railgun S - Episode 17 (S2E17) [English Sub]", "https://i.ytimg.com/vi/id17/hqdefault.jpg", published = "2026-12-28"),
            RawWatchEntry("id18", "A Certain Scientific Railgun S - Episode 18 (S2E18) [English Sub]", "https://i.ytimg.com/vi/id18/hqdefault.jpg", published = "2026-12-29")
        )
        val (items, partsMap) = WatchCatalog.groupShowEntries("muse-asia", "anime", raw)
        assertEquals(1, items.size)
        val show = items.single()
        assertEquals("A Certain Scientific Railgun S", show.title)
        assertEquals("Episode 19", show.year)
        assertTrue(show.id.startsWith("show:"))

        val parts = partsMap[show.key]!!
        assertEquals(listOf("Episode 17", "Episode 18", "Episode 19"), parts.map { it.title })
        assertEquals(listOf("id17", "id18", "id19"), parts.map { it.id })
    }
}
