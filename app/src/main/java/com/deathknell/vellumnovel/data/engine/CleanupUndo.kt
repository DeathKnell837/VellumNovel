package com.deathknell.vellumnovel.data.engine

import android.content.Context
import com.deathknell.vellumnovel.data.local.NovelEntity
import kotlinx.serialization.Serializable
import java.io.File

/** What one joined pair looked like before. The copy itself is only hidden until the undo runs out. */
@Serializable
data class JoinUndo(
    val keep: NovelEntity,
    val extra: NovelEntity,
    /** How [keep] looked right after joining, to see what the reader changed since. */
    val joined: NovelEntity,
    /** Chapters of [keep] that became read because they were read in the copy. */
    val newlyRead: List<Int> = emptyList(),
    val lines: List<BackupLine> = emptyList(),
    val sessionIds: List<Long> = emptyList(),
    val fingerprints: List<String> = emptyList()
)

/** Chapter ids of a book in the order they had before. */
@Serializable
data class OrderUndo(val novelId: String, val ids: List<String>)

@Serializable
data class CleanupUndo(
    val at: Long = 0L,
    val joins: List<JoinUndo> = emptyList(),
    val takenOut: List<NovelEntity> = emptyList(),
    val orders: List<OrderUndo> = emptyList()
) {
    val isEmpty: Boolean get() = joins.isEmpty() && takenOut.isEmpty() && orders.isEmpty()
    val hiddenIds: Set<String> get() = joins.mapTo(HashSet()) { it.extra.id }
}

/** Keeps the last clean up in a small file, so it can be undone after the app was closed too. */
class CleanupUndoFile(context: Context) {
    private val file = File(context.filesDir, "cleanup_undo.json")

    fun read(): CleanupUndo? = runCatching { backupJson.decodeFromString(CleanupUndo.serializer(), file.readText()) }.getOrNull()

    fun write(undo: CleanupUndo) {
        val next = File(file.path + ".new")
        next.writeText(backupJson.encodeToString(CleanupUndo.serializer(), undo))
        if (!next.renameTo(file)) next.copyTo(file, overwrite = true)
    }

    fun clear() {
        file.delete()
    }

    companion object {
        const val LASTS_MS = 24 * 3_600_000L
    }
}
