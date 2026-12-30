package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.extensions.DynamicJsonSource
import com.deathknell.vellumnovel.data.extensions.ExtensionPresets
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.sources.Ao3Source
import com.deathknell.vellumnovel.data.sources.AuthorSitesSource
import com.deathknell.vellumnovel.data.sources.NovelSource
import com.deathknell.vellumnovel.data.sources.RoyalRoadSource
import com.deathknell.vellumnovel.data.sources.ScribbleHubSource
import com.deathknell.vellumnovel.data.sources.SourceTrial
import com.deathknell.vellumnovel.data.sources.WebNovelSource
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Asks the real sites, a handful of pages each. Never part of the normal tests: run it by hand with
 * -Dvellum.live=true --tests '*LiveSitesCheck*' and read what it prints.
 */
class LiveSitesCheck {
    private val client = ResilientHttpClient(minGapMs = 1_200L)

    private fun look(source: NovelSource) = runBlocking {
        assumeTrue(System.getProperty("vellum.live") == "true")
        val t = SourceTrial.run(source)
        val check = PlainError.siteCheck(t.error)
        println("LIVE ${source.meta.displayName}: novels=${t.novels} chapters=${t.chapters} works=${t.works} trackingOnly=${t.trackingOnly} failedAt=${t.failedAt} check=${check?.targetUrl} | ${t.inWords()}")
    }

    @Test fun royalRoad() = look(RoyalRoadSource(client))
    @Test fun scribbleHub() = look(ScribbleHubSource(client))
    @Test fun webNovel() = look(WebNovelSource(client))

    @Test fun ao3() = look(Ao3Source(client))

    /** Contents and one chapter of every story. Each has its own site, so none is asked twice in a row without its pause. */
    @Test
    fun authorSites() = AuthorSitesSource(client).serials.forEach { look(AuthorSitesSource(client, listOf(it))) }

    @Test
    fun novelCodex() {
        assumeTrue(System.getProperty("vellum.live") == "true")
        val url = "https://www.novelcodex.com"
        val front = runBlocking { client.getString(url) }
        println("LIVE NovelCodex says it only tracks: ${SourceTrial.saysItOnlyTracks(org.jsoup.Jsoup.parse(front).body().text())}")
        look(DynamicJsonSource(ExtensionPresets.autoDetectSpec(url, front).first, client))
    }
}
