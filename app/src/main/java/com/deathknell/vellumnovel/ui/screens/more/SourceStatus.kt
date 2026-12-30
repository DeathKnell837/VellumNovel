package com.deathknell.vellumnovel.ui.screens.more

import com.deathknell.vellumnovel.data.local.SourceHealthEntity
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.sources.SourceTrial

/** How a source did the last time the app asked it for something, in the reader's words. */
data class SourceStatus(val mood: Mood, val text: String, val checked: String = "", val detail: String = "") {
    enum class Mood { GOOD, LIMITED, WANTS_CHECK, BAD, UNKNOWN }

    companion object {
        fun of(health: SourceHealthEntity?, on: Boolean, now: Long): SourceStatus {
            if (!on) return SourceStatus(Mood.UNKNOWN, "Off")
            if (health == null || health.lastCheckedAt <= 0L) return SourceStatus(Mood.UNKNOWN, "Not checked yet")
            val at = "Checked " + ago(health.lastCheckedAt, now)
            if (health.status == "TRIED") return SourceStatus(Mood.GOOD, "Works", at)
            if (health.status == "TRIED_SLOW") return SourceStatus(Mood.GOOD, "Works, but slow", at)
            if (health.lastError == SourceTrial.TRACKING) {
                return SourceStatus(Mood.LIMITED, "Tracking only", at, "This site only keeps track of chapters. It has none to read.")
            }
            SourceTrial.Step.entries.firstOrNull { health.lastError == SourceTrial.MARK + it.name }?.let { step ->
                val short = when (step) {
                    SourceTrial.Step.LIST -> "No novels found"
                    SourceTrial.Step.BOOK -> "Novel pages don't open"
                    SourceTrial.Step.CHAPTERS -> "No chapters found"
                    SourceTrial.Step.TEXT -> "Chapters don't open"
                }
                return SourceStatus(Mood.BAD, short, at, SourceTrial.partWords(step))
            }
            // A page of an added site loaded, which doesn't say that its chapters can be read.
            if (health.sourceId.startsWith("ext_") && health.status in setOf("HEALTHY", "SLOW")) {
                return SourceStatus(Mood.UNKNOWN, "Not tried yet", detail = "Tap Check now. The app then tries a chapter too.")
            }
            if (health.status == "HEALTHY") return SourceStatus(Mood.GOOD, "Works", at)
            if (health.status == "SLOW") return SourceStatus(Mood.GOOD, "Works, but slow", at)
            if (health.lastError == ResilientHttpClient.HEALTH_SITE_CHECK) {
                return SourceStatus(Mood.WANTS_CHECK, "Open it once", at)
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
