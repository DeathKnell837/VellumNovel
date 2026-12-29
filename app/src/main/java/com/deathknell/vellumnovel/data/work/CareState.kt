package com.deathknell.vellumnovel.data.work

import android.content.Context
import com.deathknell.vellumnovel.data.engine.backupJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

/** What the app remembers about backups and chapter checks on this phone. It is never part of a backup. */
@Serializable
data class CareNotes(
    val lastBackupAt: Long = 0L,
    val lastBackupBytes: Long = 0L,
    val lastBackupBooks: Int = 0,
    val autoBackup: Boolean = false,
    val autoWithText: Boolean = false,
    val autoFolder: String = "",
    val autoFolderName: String = "",
    /** Why the last automatic backup did not work, or empty. */
    val autoProblem: String = "",
    val lastCheckAt: Long = 0L,
    val lastCheckNovels: Int = 0,
    val lastCheckChapters: Int = 0,
    /** How the last check ended, see [CheckEnd]. */
    val lastCheckEnd: String = "",
    /** The site that asked for its check, when one did. */
    val lastCheckSite: String = "",
    /** Novels that could not be looked at, and why, ready to show. */
    val lastCheckLeft: Int = 0,
    val lastCheckProblem: String = ""
)

enum class CheckEnd { DONE, NOTHING_TO_CHECK, STOPPED_EARLY, SITE_CHECK, SOME_LEFT }

class CareState(context: Context) {
    private val prefs = context.getSharedPreferences("care", Context.MODE_PRIVATE)
    private val _notes = MutableStateFlow(load())
    val notes: StateFlow<CareNotes> = _notes.asStateFlow()

    private fun load(): CareNotes = prefs.getString(KEY, null)
        ?.let { runCatching { backupJson.decodeFromString(CareNotes.serializer(), it) }.getOrNull() }
        ?: CareNotes()

    @Synchronized
    fun update(change: (CareNotes) -> CareNotes) {
        val next = change(_notes.value)
        _notes.value = next
        prefs.edit().putString(KEY, backupJson.encodeToString(CareNotes.serializer(), next)).apply()
    }

    private companion object {
        const val KEY = "notes"
    }
}
