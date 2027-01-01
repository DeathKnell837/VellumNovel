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

    fun toggleSaved(item: MediaItem) = update { s ->
        if (s.saved.any { it.key == item.key }) s.copy(saved = s.saved.filterNot { it.key == item.key })
        else s.copy(saved = listOf(item) + s.saved)
    }

    fun record(item: MediaItem, part: MediaPart, position: Long, length: Long) = update { s ->
        val entry = MediaProgress(item, part.id, part.title, part.index, position, length, System.currentTimeMillis())
        s.copy(progress = (listOf(entry) + s.progress.filterNot { it.item.key == item.key }).take(300))
    }

    fun forget(itemKey: String) = update { s -> s.copy(progress = s.progress.filterNot { it.item.key == itemKey }) }

    fun progressOf(itemKey: String): MediaProgress? = _state.value.progress.firstOrNull { it.item.key == itemKey }
}
