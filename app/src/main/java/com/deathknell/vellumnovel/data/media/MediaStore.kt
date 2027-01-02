package com.deathknell.vellumnovel.data.media

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Saved series, where you stopped and the media settings, in one small file of its own.
 * It never touches the novel library's database.
 */
class MediaStore(private val file: File, private val scope: CoroutineScope) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val lock = Mutex()
    private val _state = MutableStateFlow(read())
    val state: StateFlow<MediaState> = _state.asStateFlow()

    private fun read(): MediaState = runCatching {
        if (file.exists()) json.decodeFromString(MediaState.serializer(), file.readText()) else MediaState()
    }.getOrElse { MediaState() }

    fun update(change: (MediaState) -> MediaState) {
        val next = change(_state.value)
        _state.value = next
        scope.launch {
            lock.withLock {
                runCatching {
                    file.parentFile?.mkdirs()
                    val tmp = File(file.path + ".tmp")
                    tmp.writeText(json.encodeToString(MediaState.serializer(), _state.value))
                    if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
                }
            }
        }
    }

    fun settings(change: (MediaSettings) -> MediaSettings) = update { it.copy(settings = change(it.settings)) }

    fun toggleSaved(item: MediaItem, knownPartIds: Set<String> = emptySet(), now: Long = System.currentTimeMillis()) = update { s ->
        if (s.saved.any { it.key == item.key }) {
            s.copy(saved = s.saved.filterNot { it.key == item.key }, updates = s.updates - item.key)
        } else {
            val nextUpdates = if (knownPartIds.isNotEmpty()) {
                s.updates + (item.key to MediaUpdateMark(seenPartIds = knownPartIds, newCount = 0, totalParts = knownPartIds.size, checkedAt = now))
            } else s.updates
            s.copy(saved = listOf(item) + s.saved, updates = nextUpdates)
        }
    }

    fun recordPartsSeen(itemKey: String, partIds: List<String>, now: Long = System.currentTimeMillis()) = update { s ->
        val prev = s.updates[itemKey]
        val next = MediaUpdateMark(
            seenPartIds = (prev?.seenPartIds.orEmpty() + partIds),
            newCount = 0,
            totalParts = partIds.size,
            checkedAt = now
        )
        s.copy(updates = s.updates + (itemKey to next))
    }

    fun clearNewMark(itemKey: String) = update { s ->
        val prev = s.updates[itemKey] ?: return@update s
        if (prev.newCount == 0) return@update s
        s.copy(updates = s.updates + (itemKey to prev.copy(newCount = 0)))
    }

    fun recordPartsChecked(itemKey: String, partIds: List<String>, now: Long = System.currentTimeMillis()): Int {
        var foundNew = 0
        update { s ->
            val prev = s.updates[itemKey]
            val mark = if (prev == null || prev.seenPartIds.isEmpty()) {
                foundNew = 0
                MediaUpdateMark(seenPartIds = partIds.toSet(), newCount = 0, totalParts = partIds.size, checkedAt = now)
            } else {
                val fresh = partIds.count { it !in prev.seenPartIds }
                foundNew = fresh
                prev.copy(newCount = fresh, totalParts = partIds.size, checkedAt = now)
            }
            s.copy(updates = s.updates + (itemKey to mark))
        }
        return foundNew
    }

    fun record(item: MediaItem, part: MediaPart, position: Long, length: Long) = update { s ->
        val entry = MediaProgress(item, part.id, part.title, part.index, position, length, System.currentTimeMillis())
        val atEnd = length > 0 && if (MediaKind.of(item.kind)?.isVideo == true) position >= length * 92 / 100 else position >= length - 1
        s.copy(
            progress = (listOf(entry) + s.progress.filterNot { it.item.key == item.key }).take(300),
            finished = if (atEnd) s.finished.with(item.key, setOf(part.id)) else s.finished
        )
    }

    /** Marks chapters or episodes as finished, or takes the mark away. */
    fun finish(itemKey: String, partIds: Set<String>, done: Boolean) = update { s ->
        if (done) s.copy(finished = s.finished.with(itemKey, partIds))
        else {
            val left = s.finished[itemKey].orEmpty() - partIds
            s.copy(
                finished = if (left.isEmpty()) s.finished - itemKey else s.finished + (itemKey to left),
                // Without this the place at its end would mark it again.
                progress = s.progress.map { if (it.item.key == itemKey && it.partId in partIds) it.copy(position = 0) else it }
            )
        }
    }

    private fun Map<String, Set<String>>.with(itemKey: String, ids: Set<String>): Map<String, Set<String>> =
        if (this[itemKey].orEmpty().containsAll(ids)) this else this + (itemKey to (this[itemKey].orEmpty() + ids))

    fun forget(itemKey: String) = update { s -> s.copy(progress = s.progress.filterNot { it.item.key == itemKey }) }

    fun progressOf(itemKey: String): MediaProgress? = _state.value.progress.firstOrNull { it.item.key == itemKey }

    init { open = this }

    companion object {
        /** The key the media part of a library backup goes under, next to the app's settings. */
        const val BACKUP_KEY = "media.state"

        @Volatile private var open: MediaStore? = null
        private val codec = Json { ignoreUnknownKeys = true; encodeDefaults = false }

        private fun fileOf(filesDir: File) = filesDir.resolve("media/state.json")

        /**
         * What a backup keeps: Saved, where you stopped, the switches and the repos added by link.
         * Not the YouTube key, since the file may end up in a shared folder, and not the downloaded files.
         */
        fun exportFor(filesDir: File): String? {
            val s = open?.state?.value ?: runCatching {
                fileOf(filesDir).takeIf { it.exists() }?.let { codec.decodeFromString(MediaState.serializer(), it.readText()) }
            }.getOrNull() ?: return null
            if (s.saved.isEmpty() && s.progress.isEmpty() && s.settings == MediaSettings() && s.updates.isEmpty() && s.finished.isEmpty()) return null
            return codec.encodeToString(MediaState.serializer(), s.copy(settings = s.settings.copy(youtubeKey = ""), downloads = emptyMap()))
        }

        /** Only the switches and the repos added by link, for a copy that names no title. Null when nothing was changed. */
        fun settingsFor(s: MediaState): String? {
            val plain = s.settings.copy(youtubeKey = "", siteLast = emptyMap())
            return if (plain == MediaSettings()) null else codec.encodeToString(MediaState.serializer(), MediaState(settings = plain))
        }

        /** The links of the repos in what [exportFor] or [settingsFor] wrote. */
        fun reposIn(raw: String?): List<String> = raw?.let { runCatching { codec.decodeFromString(MediaState.serializer(), it) }.getOrNull() }
            ?.settings?.repos.orEmpty().map { it.url }

        /** Adds a backup's media to what is here. The newest place wins for each title; settings only come back if asked. */
        fun importFrom(filesDir: File, raw: String, withSettings: Boolean) {
            val incoming = runCatching { codec.decodeFromString(MediaState.serializer(), raw) }.getOrNull() ?: return
            val merge: (MediaState) -> MediaState = { here ->
                val places = (here.progress + incoming.progress).groupBy { it.item.key }.map { (_, list) -> list.maxBy { it.updatedAt } }
                val mergedUpdates = incoming.updates + here.updates
                here.copy(
                    saved = (here.saved + incoming.saved).distinctBy { it.key },
                    progress = places.sortedByDescending { it.updatedAt }.take(300),
                    settings = if (withSettings) incoming.settings.copy(youtubeKey = here.settings.youtubeKey) else here.settings,
                    updates = mergedUpdates,
                    finished = (here.finished.keys + incoming.finished.keys).associateWith { here.finished[it].orEmpty() + incoming.finished[it].orEmpty() }
                )
            }
            val store = open
            if (store != null) { store.update(merge); return }
            runCatching {
                val file = fileOf(filesDir)
                val here = if (file.exists()) codec.decodeFromString(MediaState.serializer(), file.readText()) else MediaState()
                file.parentFile?.mkdirs()
                file.writeText(codec.encodeToString(MediaState.serializer(), merge(here)))
            }
        }
    }
}
