package com.deathknell.vellumnovel.ui.screens.more

import com.deathknell.vellumnovel.data.local.SourceHealthEntity
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.ResilientHttpClient

/** How a source did the last time the app asked it for something, in the reader's words. */
data class SourceStatus(val mood: Mood, val text: String, val checked: String = "") {
    enum class Mood { GOOD, WANTS_CHECK, BAD, UNKNOWN }

    companion object {
        fun of(health: SourceHealthEntity?, on: Boolean, now: Long): SourceStatus {
            if (!on) return SourceStatus(Mood.UNKNOWN, "Off")
            if (health == null || health.lastCheckedAt <= 0L) return SourceStatus(Mood.UNKNOWN, "Not checked yet")
            val at = "Checked " + ago(health.lastCheckedAt, now)
            if (health.status == "HEALTHY") return SourceStatus(Mood.GOOD, "Works", at)
            if (health.status == "SLOW") return SourceStatus(Mood.GOOD, "Works, but slow", at)
            if (health.lastError == ResilientHttpClient.HEALTH_SITE_CHECK) {
                return SourceStatus(Mood.WANTS_CHECK, "Needs you to open it once", at)
            }
            val what = when (PlainError.Kind.entries.firstOrNull { it.name == health.lastError }) {
                PlainError.Kind.SLOW -> "Took too long"
                PlainError.Kind.BUSY -> "Asks for a break"
                PlainError.Kind.REFUSED -> "Didn't let the app in"
                PlainError.Kind.SITE_CHANGED, PlainError.Kind.NOT_FOUND -> "The app can't read it"
                PlainError.Kind.SITE_DOWN -> "Couldn't be reached"
                else -> "Didn't work"
            }
            return SourceStatus(Mood.BAD, what, at)
        }

        fun ago(at: Long, now: Long): String {
            val minutes = (now - at).coerceAtLeast(0L) / 60_000L
            return when {
                minutes < 2 -> "just now"
                minutes < 60 -> "$minutes minutes ago"
                minutes < 120 -> "an hour ago"
                minutes < 24 * 60 -> "${minutes / 60} hours ago"
                minutes < 48 * 60 -> "yesterday"
                else -> "${minutes / (24 * 60)} days ago"
            }
        }
    }
}
