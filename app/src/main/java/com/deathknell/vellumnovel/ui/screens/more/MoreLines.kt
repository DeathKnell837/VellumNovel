package com.deathknell.vellumnovel.ui.screens.more

import com.deathknell.vellumnovel.data.content.ContentScanState
import com.deathknell.vellumnovel.data.engine.TextFixProgress
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.ReadingStats
import com.deathknell.vellumnovel.data.local.UpdateCheckInterval
import kotlin.math.roundToInt

/** What each row on the More page says about itself: how things stand, or else what the page is for. */
data class MoreLines(
    val sorting: String = "Find the NSFW books in your library",
    /** Books that wait for the reader's answer. */
    val sortingWaits: Int = 0,
    val sources: String = "Where novels, comics and shows come from",
    /** Sites that let the app in only after the reader opened them once. */
    val sourcesWait: Int = 0,
    val checks: String = "Look for new chapters by itself",
    val backup: String = "Save everything to one file, or bring it back",
    val reading: String = "Text, scrolling and page turning",
    val textFixes: String = "Repair broken text and change words",
    val stats: String = "Time, chapters and days in a row",
    val appearance: String = "Colors, library and covers",
    /** The version of the app that can be installed, or empty. */
    val newVersion: String = "",
    /** Novels nobody can go on reading until they get a source. */
    val withoutSource: Int = 0
) {
    companion object {
        fun sorting(scan: ContentScanState, nsfw: Int, unsure: Int, checked: Int): String = when {
            scan.running && scan.total > 0 -> "Sorting, book ${(scan.done + 1).coerceAtMost(scan.total)} of ${scan.total}"
            checked == 0 -> MoreLines().sorting
            unsure == 1 -> "$nsfw NSFW, 1 needs your answer"
            unsure > 1 -> "$nsfw NSFW, $unsure need your answer"
            nsfw == 0 -> "No NSFW books found"
            nsfw == 1 -> "1 NSFW book"
            else -> "$nsfw NSFW books"
        }

        fun sources(novels: Int, comics: Int, watch: Int, waiting: List<String>): String = when {
            waiting.size == 1 -> "${waiting[0]} wants you to open it once"
            waiting.size > 1 -> "${waiting.size} sites want you to open them once"
            novels + comics + watch == 0 -> "All are off"
            else -> listOf(novels to "novels", comics to "comics", watch to "shows").filter { it.first > 0 }.joinToString(", ") { (n, what) -> "$n for $what" }
        }

        fun checks(interval: UpdateCheckInterval): String =
            if (interval == UpdateCheckInterval.OFF) "Off" else interval.displayName

        /** [at] is null when nobody knows, and 0 when there never was one. */
        fun backup(at: Long?, now: Long): String = when {
            at == null -> MoreLines().backup
            at <= 0L -> "Last backup: never"
            else -> "Last backup: ${SourceStatus.ago(at, now)}"
        }

        fun reading(p: AppPreferences): String =
            "Text size ${p.fontSizeSp.roundToInt()}, ${if (p.pagedMode) "turning pages" else "scrolling"}"

        fun textFixes(run: TextFixProgress, on: Boolean, words: Int): String = when {
            run.running && run.booksTotal > 0 -> "Working, book ${(run.booksDone + 1).coerceAtMost(run.booksTotal)} of ${run.booksTotal}"
            !on -> "Off"
            words == 0 -> "On"
            words == 1 -> "On, 1 word change"
            else -> "On, $words word changes"
        }

        fun stats(week: Long, ever: Long): String = when {
            week >= 60L -> "${ReadingStats.time(week)} in the last 7 days"
            ever > 0L -> "Not much in the last 7 days"
            else -> "Nothing to count yet"
        }

        fun appearance(p: AppPreferences): String =
            if (p.followPhone) "Dark or light, like the phone" else "${p.themeMode.plainName()} theme"
    }
}
