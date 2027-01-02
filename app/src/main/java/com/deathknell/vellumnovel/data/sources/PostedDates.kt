package com.deathknell.vellumnovel.data.sources

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Reads the many ways sites write when a chapter came out. */
object PostedDates {
    private val AGO = Regex("(\\d+|an?)\\s+(second|sec|minute|min|hour|hr|day|week|month|year)s?\\s+ago", RegexOption.IGNORE_CASE)
    private val ENGLISH = Regex("([A-Za-z]{3})[a-z]*\\.?\\s+(\\d{1,2})(?:st|nd|rd|th)?,?\\s+(\\d{4})(?:,?\\s+(\\d{1,2}):(\\d{2})\\s*(AM|PM))?", RegexOption.IGNORE_CASE)
    private val DAY = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val STEPS = mapOf(
        "second" to 1_000L, "sec" to 1_000L, "minute" to 60_000L, "min" to 60_000L, "hour" to 3_600_000L, "hr" to 3_600_000L,
        "day" to 86_400_000L, "week" to 7 * 86_400_000L, "month" to 30 * 86_400_000L, "year" to 365 * 86_400_000L
    )

    /** Milliseconds, or 0 when it can't be read or lies in the future. */
    fun read(raw: String?, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): Long {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text.length > 60) return 0L
        val at = iso(text) ?: ago(text, now) ?: english(text, zone) ?: return 0L
        // A site in another time zone may be some hours ahead. More than a day is a mistake.
        return if (at > now + 86_400_000L || at <= 0L) 0L else minOf(at, now)
    }

    private fun iso(text: String): Long? = when {
        DAY.matches(text) -> runCatching { LocalDate.parse(text).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrNull()
        'T' !in text -> null
        else -> runCatching { Instant.parse(text).toEpochMilli() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { LocalDateTime.parse(text).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()
    }

    private fun ago(text: String, now: Long): Long? {
        val m = AGO.find(text) ?: return null
        val n = m.groupValues[1].toLongOrNull() ?: 1L
        return now - n * (STEPS[m.groupValues[2].lowercase()] ?: return null)
    }

    private fun english(text: String, zone: ZoneId): Long? {
        val m = ENGLISH.find(text) ?: return null
        val month = MONTHS.indexOf(m.groupValues[1].lowercase()).takeIf { it >= 0 } ?: return null
        val hour = (m.groupValues[4].toIntOrNull() ?: 0) % 12 + if (m.groupValues[6].equals("PM", ignoreCase = true)) 12 else 0
        return runCatching {
            LocalDateTime.of(m.groupValues[3].toInt(), month + 1, m.groupValues[2].toInt(), hour, m.groupValues[5].toIntOrNull() ?: 0)
                .atZone(zone).toInstant().toEpochMilli()
        }.getOrNull()
    }
}
