package com.deathknell.vellumnovel.data.engine

import android.content.Context
import com.deathknell.vellumnovel.data.local.VellumDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class TitleChange(val novelId: String, val before: String, val after: String)

/**
 * The titles [LibraryTidy] changed and what they were before, kept in a small file so they can be put
 * back. [toShow] holds them until the reader has seen the note about it.
 */
object TitleChanges {
    @Serializable
    private data class Saved(val changes: List<TitleChange> = emptyList(), val seen: Boolean = false)

    private val _toShow = MutableStateFlow<List<TitleChange>>(emptyList())
    val toShow: StateFlow<List<TitleChange>> = _toShow.asStateFlow()

    /** The one-off tidy and a tap on "Put them back" can meet, and both rewrite the same file. */
    private val turns = Mutex()

    private fun file(context: Context) = File(context.filesDir, "title_changes.json")

    private fun read(file: File): Saved = runCatching { Json.decodeFromString<Saved>(file.readText()) }.getOrDefault(Saved())

    private fun write(file: File, saved: Saved) {
        // Written beside the old one first, so a stop halfway loses nothing.
        val next = File(file.path + ".new")
        next.writeText(Json.encodeToString(saved))
        if (!next.renameTo(file)) next.copyTo(file, overwrite = true)
    }

    suspend fun load(context: Context) = withContext(Dispatchers.IO) {
        _toShow.value = read(file(context)).let { if (it.seen) emptyList() else it.changes }
    }

    suspend fun save(context: Context, changes: List<TitleChange>) = withContext(Dispatchers.IO) {
        turns.withLock {
            val known = read(file(context)).changes
            write(file(context), Saved(known + changes.filter { new -> known.none { it.novelId == new.novelId } }))
        }
        load(context)
    }

    suspend fun markSeen(context: Context) = withContext(Dispatchers.IO) {
        turns.withLock { write(file(context), read(file(context)).copy(seen = true)) }
        _toShow.value = emptyList()
    }

    /** Puts the old titles back, except where the title was changed again since. Returns how many. */
    suspend fun putBack(context: Context, db: VellumDatabase): Int = withContext(Dispatchers.IO) {
        var count = 0
        for (change in read(file(context)).changes) {
            if (db.novelDao().getById(change.novelId)?.title == change.after) {
                db.novelDao().updateTitle(change.novelId, change.before)
                count++
            }
        }
        markSeen(context)
        count
    }
}
