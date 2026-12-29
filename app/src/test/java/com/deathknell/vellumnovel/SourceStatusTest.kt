package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.local.SourceHealthEntity
import com.deathknell.vellumnovel.data.network.BrowserCheckRequiredException
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.network.SiteAnswerException
import com.deathknell.vellumnovel.ui.screens.more.SourceStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

class SourceStatusTest {
    private val now = 1_798_540_800_000L
    private fun health(status: String, error: String? = null, minutesAgo: Int = 5) =
        SourceHealthEntity("x", "X", status = status, lastError = error, lastCheckedAt = now - minutesAgo * 60_000L)

    @Test
    fun saysHowASourceDidInPlainWords() {
        assertEquals("Not checked yet", SourceStatus.of(null, true, now).text)
        assertEquals("Off", SourceStatus.of(health("HEALTHY"), false, now).text)
        assertEquals("Works, checked 5 minutes ago", SourceStatus.of(health("HEALTHY"), true, now).text)
        assertEquals(SourceStatus.Mood.WANTS_CHECK, SourceStatus.of(health("DEGRADED", ResilientHttpClient.HEALTH_SITE_CHECK), true, now).mood)
        assertEquals("Couldn't be reached, checked 3 hours ago", SourceStatus.of(health("DEGRADED", "SITE_DOWN", 185), true, now).text)
        // Older versions saved raw messages. They are never shown.
        assertEquals("Didn't work, checked yesterday", SourceStatus.of(health("DEGRADED", "HTTP 418 teapot", 1500), true, now).text)
    }

    @Test
    fun neverShowsARawError() {
        val raw = IOException("java.lang.weird: HTTP 500 at okhttp3")
        assertFalse(PlainError.of(raw).contains("HTTP"))
        assertTrue(PlainError.of(SocketTimeoutException("timeout")).startsWith("The site took too long"))
        assertEquals("This page isn't on the site anymore.", PlainError.of(RuntimeException("x", SiteAnswerException(404, "https://a.example"))))
        val check = BrowserCheckRequiredException("https://a.example", "Some Site")
        assertEquals("Some Site wants to check you're human. Open it once, then come back.", PlainError.of(RuntimeException(check)))
        assertEquals(check, PlainError.siteCheck(RuntimeException(check)))
    }
}
