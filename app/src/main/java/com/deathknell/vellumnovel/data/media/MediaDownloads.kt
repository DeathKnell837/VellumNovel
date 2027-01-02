package com.deathknell.vellumnovel.data.media

import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.plugins.writeWhole
import com.deathknell.vellumnovel.data.work.WorkText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** One chapter, episode or film that is kept on the phone, or on its way. */
@Serializable
data class MediaDownload(
    val item: MediaItem,
    val part: MediaPart,
    val state: State = State.WAITING,
    /** Pages for pictures, bytes for video. [total] is 0 until it is known. */
    val done: Long = 0L,
    val total: Long = 0L,
    val bytes: Long = 0L,
    /** What went wrong, ready to show. */
    val problem: String = "",
    val at: Long = 0L,
    /** The video file, or the folder with the pages. */
    val path: String = ""
) {
    enum class State { WAITING, RUNNING, PAUSED, FAILED, DONE }

    val key: String get() = keyOf(item.key, part.id)
    val isVideo: Boolean get() = MediaKind.of(item.kind)?.isVideo == true
    val isOpen: Boolean get() = state == State.WAITING || state == State.RUNNING
    val fraction: Float? get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null

    companion object {
        fun keyOf(itemKey: String, partId: String) = "$itemKey|$partId"
    }
}

@Serializable
internal data class MediaDownloadFile(
    val list: List<MediaDownload> = emptyList(),
    /** All chapters of each title that has something here, so its page opens without a connection too. */
    val parts: Map<String, List<MediaPart>> = emptyMap()
)

/**
 * Keeps chapters, episodes and films on the phone, one after another. Only what its source marks as free to keep:
 * see [MediaCenter.mayKeep]. It can be paused, goes on where it stopped, and the files open without a connection.
 */
class MediaDownloads(
    private val file: File,
    /** Where the pictures and videos go. */
    private val folder: () -> File,
    private val scope: CoroutineScope,
    /** Asks the source itself, never the copy on the phone. */
    private val open: suspend (MediaItem, MediaPart) -> Playable,
    private val pictures: () -> Call.Factory,
    private val videos: (MediaItem) -> Call.Factory,
    private val onWork: (WorkText?) -> Unit = {},
    private val onEnded: (List<MediaDownload>) -> Unit = {},
    /** What a notification calls it. Anyone may see the lock screen. */
    private val nameOf: (MediaItem) -> String = { it.title },
    private val online: () -> Boolean = { ResilientHttpClient.looksOnline() != false },
    private val now: () -> Long = System::currentTimeMillis
) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val _list = MutableStateFlow<List<MediaDownload>>(emptyList())
    val list: StateFlow<List<MediaDownload>> = _list.asStateFlow()

    @Volatile private var parts: Map<String, List<MediaPart>> = emptyMap()
    private val first = CompletableDeferred<Unit>()
    private var worker: Job? = null
    private var current: Pair<String, Job>? = null
    private val ended = ArrayList<MediaDownload>()

    init {
        scope.launch(Dispatchers.IO) {
            val saved = runCatching { json.decodeFromString<MediaDownloadFile>(file.readText()) }.getOrDefault(MediaDownloadFile())
            parts = saved.parts + parts
            // What was running when the app was closed goes on. Files that are gone are not promised any more.
            val list = saved.list.filter { it.state != MediaDownload.State.DONE || File(it.path).exists() }
                .map { if (it.state == MediaDownload.State.RUNNING) it.copy(state = MediaDownload.State.WAITING) else it }
            _list.update { fresh -> fresh + list.filter { old -> fresh.none { it.key == old.key } } }
            first.complete(Unit)
            work()
        }
    }

    suspend fun loaded() = first.await()

    fun of(itemKey: String, partId: String): MediaDownload? = MediaDownload.keyOf(itemKey, partId).let { k -> _list.value.firstOrNull { it.key == k } }

    /** What was kept of this title, as the source listed it. */
    fun partsOf(itemKey: String): List<MediaPart> = parts[itemKey].orEmpty()

    fun itemOf(itemKey: String): MediaItem? = _list.value.firstOrNull { it.item.key == itemKey }?.item

    /** The finished copy, ready to open, or null. */
    fun copyOf(item: MediaItem, part: MediaPart): Playable? {
        val d = of(item.key, part.id)?.takeIf { it.state == MediaDownload.State.DONE } ?: return null
        val at = File(d.path)
        if (d.isVideo) return if (at.isFile) Playable.Video(android.net.Uri.fromFile(at).toString()) else null
        val pages = at.listFiles().orEmpty().filter { it.isFile && !it.name.endsWith(PART) }.sortedBy { it.name }
        return if (pages.isEmpty() || pages.size < d.total) null else Playable.Pages(pages.map { android.net.Uri.fromFile(it).toString() })
    }

    fun add(item: MediaItem, wanted: List<MediaPart>, all: List<MediaPart>) {
        if (wanted.isEmpty()) return
        parts = parts + (item.key to all.ifEmpty { wanted })
        _list.update { old ->
            val have = old.associateBy { it.key }
            val new = wanted.map { MediaDownload(item, it, at = now()) }.filter { have[it.key]?.let { h -> h.state == MediaDownload.State.DONE || h.isOpen } != true }
            old.filter { o -> new.none { it.key == o.key } } + new
        }
        save(); work()
    }

    fun pause(key: String) {
        set(key) { if (it.isOpen) it.copy(state = MediaDownload.State.PAUSED) else it }
        synchronized(this) { current?.takeIf { it.first == key }?.second?.cancel() }
        save()
    }

    fun pauseAll(among: (MediaDownload) -> Boolean = { true }) = _list.value.filter { it.isOpen && among(it) }.forEach { pause(it.key) }

    /** Goes on with a paused one, or tries a failed one again. */
    fun goOn(key: String) {
        set(key) { if (it.state == MediaDownload.State.PAUSED || it.state == MediaDownload.State.FAILED) it.copy(state = MediaDownload.State.WAITING, problem = "") else it }
        save(); work()
    }

    fun goOnAll(among: (MediaDownload) -> Boolean = { true }) = _list.value
        .filter { (it.state == MediaDownload.State.PAUSED || it.state == MediaDownload.State.FAILED) && among(it) }.forEach { goOn(it.key) }

    /** Takes them off the phone. */
    fun remove(keys: Set<String>) {
        val gone = _list.value.filter { it.key in keys }
        _list.update { l -> l.filter { it.key !in keys } }
        synchronized(this) { current?.takeIf { it.first in keys }?.second?.cancel() }
        val left = _list.value.mapTo(HashSet()) { it.item.key }
        parts = parts.filterKeys { it in left }
        save()
        scope.launch(Dispatchers.IO) {
            gone.forEach { d ->
                placeOf(d).deleteRecursively()
                // Videos from before the app had this list lie somewhere else.
                if (d.path.isNotEmpty()) File(d.path).deleteRecursively()
            }
        }
    }

    /** A file that is already here, from an earlier way of downloading. */
    fun adopt(item: MediaItem, part: MediaPart, video: File) {
        if (of(item.key, part.id) != null) return
        _list.update { it + MediaDownload(item, part, MediaDownload.State.DONE, video.length(), video.length(), video.length(), at = video.lastModified(), path = video.path) }
        parts = if (item.key in parts) parts else parts + (item.key to listOf(part))
        save()
    }

    private fun placeOf(d: MediaDownload): File =
        File(folder(), MessageDigest.getInstance("SHA-256").digest(d.key.toByteArray()).take(12).joinToString("") { "%02x".format(it) })

    private fun set(key: String, how: (MediaDownload) -> MediaDownload) = _list.update { l -> l.map { if (it.key == key) how(it) else it } }

    private val writing = Any()
    private fun save() {
        scope.launch(Dispatchers.IO) {
            first.await()
            synchronized(writing) { runCatching { file.writeWhole(json.encodeToString(MediaDownloadFile(_list.value, parts)).toByteArray()) } }
        }
    }

    @Synchronized
    private fun work() {
        if (!first.isCompleted || worker?.isActive == true) return
        if (_list.value.none { it.state == MediaDownload.State.WAITING }) return
        worker = scope.launch(Dispatchers.IO) {
            while (true) {
                val next = synchronized(this@MediaDownloads) {
                    _list.value.firstOrNull { it.state == MediaDownload.State.WAITING } ?: run { worker = null; null }
                } ?: break
                val job = launch { one(next) }
                synchronized(this@MediaDownloads) { current = next.key to job }
                job.join()
                synchronized(this@MediaDownloads) { current = null }
            }
            onWork(null)
            val all = synchronized(ended) { ended.toList().also { ended.clear() } }
            if (all.isNotEmpty()) onEnded(all.map { it.copy(item = it.item.copy(title = nameOf(it.item))) })
        }
    }

    private fun tell(d: MediaDownload) {
        val waiting = _list.value.count { it.state == MediaDownload.State.WAITING }
        val how = when {
            d.total <= 0L -> "Getting ready"
            d.isVideo -> "${d.done * 100 / d.total}%"
            else -> "${d.done} of ${d.total} pages"
        }
        onWork(WorkText("Saving ${nameOf(d.item)}", listOfNotNull(d.part.title.takeIf { it !in PLAIN }, how, if (waiting > 0) "$waiting waiting" else null).joinToString(", "),
            if (d.total > 0) (d.done * 100 / d.total).toInt() else 0, if (d.total > 0) 100 else 0))
    }

    private suspend fun one(d: MediaDownload) {
        set(d.key) { it.copy(state = MediaDownload.State.RUNNING, problem = "") }
        tell(d)
        try {
            var waited = 0
            while (!online()) {
                if (waited++ >= LONGEST_WAIT) throw PlainException("You are offline. It goes on when you tap Try again.", PlainError.Kind.OFFLINE)
                delay(ONLINE_LOOK_MS)
            }
            when (val p = open(d.item, d.part)) {
                is Playable.Pages -> if (!p.downloadable) notAllowed() else keepPages(d, p.urls)
                is Playable.Video -> if (!p.downloadable || p.url.contains(".m3u8", ignoreCase = true)) notAllowed() else keepVideo(d, p)
                else -> notAllowed()
            }
            _list.value.firstOrNull { it.key == d.key }?.let { synchronized(ended) { ended += it } }
        } catch (e: CancellationException) {
            // Paused or taken out. Whoever did that has already said so in the list.
            withContext(NonCancellable) { set(d.key) { if (it.state == MediaDownload.State.RUNNING) it.copy(state = MediaDownload.State.PAUSED) else it } }
            throw e
        } catch (e: Exception) {
            set(d.key) { it.copy(state = MediaDownload.State.FAILED, problem = PlainError.of(e)) }
            _list.value.firstOrNull { it.key == d.key }?.let { synchronized(ended) { ended += it } }
        } finally {
            save()
        }
    }

    private fun notAllowed(): Nothing = throw PlainException("This source doesn't let you keep a copy.", PlainError.Kind.REFUSED)

    private suspend fun keepPages(d: MediaDownload, urls: List<String>) {
        if (urls.isEmpty()) throw PlainException("This chapter has no pages.")
        val place = placeOf(d).also { it.mkdirs() }
        // A chapter that changed on the site since must not keep old pages in between.
        place.listFiles().orEmpty().filter { f -> (f.nameWithoutExtension.toIntOrNull() ?: Int.MAX_VALUE) > urls.size }.forEach { it.delete() }
        var bytes = 0L
        urls.forEachIndexed { i, url ->
            currentCoroutineContext().ensureActive()
            val to = File(place, "%04d.img".format(i + 1))
            if (!to.isFile || to.length() == 0L) fetch(to, url, pictures())
            bytes += to.length()
            set(d.key) { it.copy(done = i + 1L, total = urls.size.toLong(), bytes = bytes, path = place.path) }
            _list.value.firstOrNull { it.key == d.key }?.let(::tell)
            if (i % 10 == 9) save()
        }
        set(d.key) { it.copy(state = MediaDownload.State.DONE, at = now()) }
    }

    /** A few tries for each picture: one that fails would spoil the whole chapter. */
    private suspend fun fetch(to: File, url: String, by: Call.Factory) {
        for (again in 0..2) {
            try {
                by.newCall(request(url).build()).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("The site answered ${r.code}")
                    val body = r.body ?: throw IOException("Empty answer")
                    roomFor(body.contentLength())
                    val part = File(to.path + PART)
                    part.outputStream().use { body.byteStream().copyTo(it) }
                    if (part.length() == 0L) throw IOException("Empty answer")
                    if (!part.renameTo(to)) throw IOException("Could not keep the file")
                }
                return
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                if (again == 2) throw e
                delay(1_000L * (again + 1))
            }
        }
    }

    private suspend fun keepVideo(d: MediaDownload, video: Playable.Video) {
        val place = placeOf(d).also { it.mkdirs() }
        val name = video.fileName.ifBlank { video.url.substringBefore('?').substringAfterLast('/') }.replace(Regex("[^A-Za-z0-9._-]"), "_").takeLast(80).ifBlank { "video" }
        val to = File(place, name)
        val part = File(place, name + PART)
        var tries = 0
        while (!to.isFile) {
            try {
                val have = part.length()
                val ask = request(video.url).apply { video.headers.forEach { (k, v) -> header(k, v) } }
                if (have > 0L) ask.header("Range", "bytes=$have-")
                videos(d.item).newCall(ask.build()).execute().use { r ->
                    if (r.code == 416) { part.delete(); throw IOException("The file changed") }
                    if (!r.isSuccessful) throw IOException("The site answered ${r.code}")
                    val body = r.body ?: throw IOException("Empty answer")
                    val goesOn = r.code == 206 && have > 0L
                    val start = if (goesOn) have else 0L
                    val total = if (body.contentLength() > 0) start + body.contentLength() else 0L
                    roomFor(body.contentLength())
                    var got = start
                    var said = 0L
                    java.io.FileOutputStream(part, goesOn).use { out ->
                        val buffer = ByteArray(64 * 1024)
                        val from = body.byteStream()
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = from.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            got += n
                            if (now() - said > 700L) {
                                said = now()
                                set(d.key) { it.copy(done = got, total = total, bytes = got, path = to.path) }
                                _list.value.firstOrNull { it.key == d.key }?.let(::tell)
                            }
                        }
                    }
                    if (total > 0L && got < total) throw IOException("It stopped halfway")
                }
                if (!part.renameTo(to)) throw IOException("Could not keep the file")
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                if (++tries > 3) throw e
                delay(2_000L * tries)
            }
        }
        set(d.key) { it.copy(state = MediaDownload.State.DONE, done = to.length(), total = to.length(), bytes = to.length(), path = to.path, at = now()) }
    }

    private fun request(url: String) = Request.Builder().url(url).header("User-Agent", MEDIA_USER_AGENT)

    private fun roomFor(length: Long) {
        if (folder().usableSpace < length.coerceAtLeast(0L) + KEEP_FREE) {
            throw PlainException("Your phone is out of space. Free some up, then try again.", PlainError.Kind.PHONE_FULL)
        }
    }

    /** Only for pictures and tests. */
    internal fun showForTest(all: List<MediaDownload>) { _list.value = all }

    private companion object {
        const val PART = ".part"
        const val KEEP_FREE = 100L * 1024 * 1024
        const val ONLINE_LOOK_MS = 5_000L

        /** Ten minutes. */
        const val LONGEST_WAIT = 120
        val PLAIN = setOf("Play", "Read", "Watch")
    }
}
