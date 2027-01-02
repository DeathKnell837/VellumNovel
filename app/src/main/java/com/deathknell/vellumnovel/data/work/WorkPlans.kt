package com.deathknell.vellumnovel.data.work

import com.deathknell.vellumnovel.data.local.UpdateCheckInterval
import com.deathknell.vellumnovel.data.local.UpdatePrefs
import java.time.LocalDate

/** What to schedule, worked out without Android so it can be tested. */
data class RepeatPlan(val everyHours: Long, val wifiOnly: Boolean, val chargingOnly: Boolean = false)

object WorkPlans {
    /** Null means: nothing may run by itself. */
    fun chapterChecks(prefs: UpdatePrefs): RepeatPlan? =
        if (prefs.interval == UpdateCheckInterval.OFF) null else RepeatPlan(prefs.interval.hours, prefs.wifiOnly, prefs.chargingOnly)

    fun autoBackup(notes: CareNotes): RepeatPlan? =
        if (notes.autoBackup && notes.autoFolder.isNotBlank()) RepeatPlan(everyHours = 168L, wifiOnly = false) else null
}

/** New chapters of one novel, as found by a check. */
data class NewChapters(val novelId: String, val title: String, val count: Int, val isNsfw: Boolean, val isMedia: Boolean = false, val isVideo: Boolean = false)

/** The words of the one notification. */
data class ChapterNotice(val title: String, val text: String, val lines: List<String>)

object ChapterNotices {
    const val MAX_LINES = 6

    /**
     * Null when there is nothing to say. With [hideNsfw] NSFW novels are left out completely, the count
     * included, because the Recent page the notification opens leaves them out too.
     */
    fun compose(found: List<NewChapters>, hideNsfw: Boolean): ChapterNotice? {
        val shown = found.filter { it.count > 0 && !(hideNsfw && it.isNsfw) }
            .sortedWith(compareByDescending<NewChapters> { it.count }.thenBy { it.title.lowercase() })
        if (shown.isEmpty()) return null
        if (shown.size == 1) {
            val one = shown.first()
            val text = if (one.isVideo) episodes(one.count) else chapters(one.count)
            return ChapterNotice(one.title, text, listOf(text))
        }
        val lines = shown.take(MAX_LINES).map { "${it.title}: ${it.count}" } +
            if (shown.size > MAX_LINES) listOf("and ${shown.size - MAX_LINES} more") else emptyList()
        return ChapterNotice(
            title = when {
                shown.none { it.isMedia } -> "${shown.size} novels have new chapters"
                shown.all { it.isVideo } -> "${shown.size} shows have new episodes"
                shown.none { it.isVideo } -> "${shown.size} titles have new chapters"
                else -> "${shown.size} titles have something new"
            },
            text = shown.take(3).joinToString(", ") { it.title } + if (shown.size > 3) " and more" else "",
            lines = lines
        )
    }

    fun episodes(n: Int): String = if (n == 1) "1 new episode" else "$n new episodes"

    fun chapters(n: Int): String = if (n == 1) "1 new chapter" else "$n new chapters"
}

/** Names of automatic backup files and which of them may go. */
object AutoBackupFiles {
    const val KEEP = 3

    fun prefix(testApp: Boolean): String = if (testApp) "vellumnovel-test-auto-" else "vellumnovel-auto-"

    fun name(day: LocalDate, testApp: Boolean): String = "${prefix(testApp)}$day.zip"

    /**
     * Files to delete out of [names] so the newest [keep] stay. Only names this app gives to its own
     * automatic backups count. Anything else in the folder, a hand-made backup too, is never touched.
     */
    fun toDelete(names: List<String>, testApp: Boolean, keep: Int = KEEP): List<String> {
        // Android writes "name (1).zip" when the name is taken.
        val own = Regex(Regex.escape(prefix(testApp)) + "(\\d{4}-\\d{2}-\\d{2})(?: ?\\((\\d+)\\))?\\.zip")
        return names.mapNotNull { n -> own.matchEntire(n)?.let { m -> Triple(n, m.groupValues[1], m.groupValues[2].toIntOrNull() ?: 0) } }
            .sortedWith(compareByDescending<Triple<String, String, Int>> { it.second }.thenByDescending { it.third })
            .drop(keep)
            .map { it.first }
    }
}
