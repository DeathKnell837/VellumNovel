package com.deathknell.vellumnovel.data.media

import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.plugins.writeWhole
import com.deathknell.vellumnovel.data.sources.NovelPicks
import com.deathknell.vellumnovel.data.sources.PickTest
import com.deathknell.vellumnovel.data.sources.PostedDates
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Sources for Comics and Watch that the app recommends: the makers' own channels and sites, or works that may be shared freely. All free. */
object MediaPicks {
    private fun youtube(id: String, name: String, kind: String, at: String, channel: String, note: String) =
        MediaSourceInfo(id = id, name = name, kind = kind, type = MediaSourceInfo.TYPE_YOUTUBE, url = "https://www.youtube.com/@$at", note = note, channelId = channel)

    val ALL: List<MediaSourceInfo> = listOf(
        MediaSourceInfo(
            id = "webtoon-canvas", name = "WEBTOON CANVAS", kind = "manhwa", type = MediaSourceInfo.TYPE_SITE,
            url = "https://www.webtoons.com/en/canvas", note = "Webtoons their makers put up themselves",
            searchUrl = "https://www.webtoons.com/en/search?keyword={q}"
        ),
        MediaSourceInfo(
            id = "peppercarrot", name = "Pepper&Carrot", kind = "manga", type = MediaSourceInfo.TYPE_PEPPER,
            url = "https://www.peppercarrot.com/en/", note = "A fantasy webcomic by David Revoy. You can download it", licence = "CC BY 4.0"
        ),
        MediaSourceInfo(
            id = "comicfury", name = "ComicFury", kind = "manga", type = MediaSourceInfo.TYPE_SITE,
            url = "https://comicfury.com/", note = "Webcomics put up by their makers"
        ),
        youtube("muse-asia", "Muse Asia", "anime", "MuseAsia", "UCGbshtvS9t-8CW11W7TooQg", "Licensed anime, whole episodes with ads"),
        youtube("gundam", "Gundam Info", "anime", "GundamInfo", "UCejtUitnpnf8Be-v5NuDSLw", "The maker's own channel, whole Gundam series for set times"),
        youtube("remow", "Anime powered by REMOW", "anime", "REMOW", "UChx9ijrH3ckPxEjaENSdI5w", "REMOW's own channel of licensed anime"),
        youtube("tencent-animation", "Tencent Video Animation", "anime", "TencentVideoAnimation", "UCdpiId0eJGnnIvfhpbJIM1w", "The studio's own channel for donghua"),
        youtube("filmrise", "FilmRise Movies", "movie", "FilmRiseMovies", "UC8IHAQMuiJdY6ALuhG7iU8Q", "A film company's own channel, full films with ads"),
        MediaSourceInfo(
            id = "blender", name = "Blender open movies", kind = "movie", type = MediaSourceInfo.TYPE_COMMONS, url = "https://studio.blender.org/films/",
            note = "Short films by the Blender Studio. You can download them", query = "Blender movies", licence = "CC BY"
        ),
        MediaSourceInfo(
            id = "viddsee", name = "Viddsee", kind = "movie", type = MediaSourceInfo.TYPE_SITE, url = "https://www.viddsee.com/",
            note = "Short films by independent makers"
        )
    )

    fun of(section: MediaSection): List<MediaSourceInfo> = ALL.filter { it.mediaKind in section.kinds }

    /** The same source, also when it came from a list of the reader's own. */
    fun same(a: MediaSourceInfo, b: MediaSourceInfo): Boolean = a.id == b.id ||
        (a.type == b.type && a.type != MediaSourceInfo.TYPE_PLUGIN && a.channelId == b.channelId && a.query == b.query && a.url.trimEnd('/').equals(b.url.trimEnd('/'), ignoreCase = true))

    /** What opens in the app itself and what has something new goes first. */
    fun inOrder(picks: List<MediaSourceInfo>, tests: Map<String, PickTest>, now: Long): List<MediaSourceInfo> {
        fun points(p: MediaSourceInfo): Int {
            val t = tests[p.id]
            return 2 * NovelPicks.age(t, now) + 2 * NovelPicks.speed(t) + if (p.opensSiteOnly) 1 else 0
        }
        return picks.withIndex().sortedWith(compareBy({ tests[it.value.id]?.works == false }, { points(it.value) }, { it.index })).map { it.value }
    }
}

/** Tries the recommended sources of Comics and Watch on this phone, and remembers how they did. Nothing is added here. */
class MediaPickTester(
    private val file: File,
    private val scope: CoroutineScope,
    private val center: MediaCenter,
    private val online: () -> Boolean = { ResilientHttpClient.looksOnline() != false },
    private val now: () -> Long = System::currentTimeMillis
) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val _tests = MutableStateFlow<Map<String, PickTest>>(emptyMap())
    val tests: StateFlow<Map<String, PickTest>> = _tests.asStateFlow()
    private val _running = MutableStateFlow<Set<String>>(emptySet())
    val running: StateFlow<Set<String>> = _running.asStateFlow()
    private val busy = AtomicBoolean(false)
    private val reading = scope.launch(Dispatchers.IO) {
        val saved = runCatching { json.decodeFromString<Map<String, PickTest>>(file.readText()) }.getOrDefault(emptyMap())
        _tests.update { saved + it }
    }

    fun testIfOld(section: MediaSection) {
        scope.launch {
            reading.join()
            val old = now() - MediaCenter.DAY_MS
            if (MediaPicks.of(section).any { (_tests.value[it.id]?.at ?: 0L) < old }) test(section)
        }
    }

    fun test(section: MediaSection) {
        if (!online() || !busy.compareAndSet(false, true)) return
        val picks = MediaPicks.of(section)
        _running.value = picks.mapTo(HashSet()) { it.id }
        scope.launch(Dispatchers.IO) {
            try {
                reading.join()
                val turns = Semaphore(3)
                picks.map { pick ->
                    launch {
                        try {
                            turns.withPermit { one(pick) }?.let { found -> _tests.update { it + (pick.id to found) } }
                        } finally {
                            _running.update { it - pick.id }
                        }
                    }
                }.forEach { it.join() }
                runCatching { file.writeWhole(json.encodeToString(_tests.value).toByteArray()) }
            } finally {
                _running.value = emptySet()
                busy.set(false)
            }
        }
    }

    private suspend fun one(pick: MediaSourceInfo): PickTest? {
        val start = now()
        return try {
            withTimeout(25_000) {
                if (pick.opensSiteOnly) {
                    center.http.text(pick.url)
                    PickTest(true, now() - start, at = now())
                } else {
                    val adapter = center.adapter(pick)
                    val items = adapter?.list(1).orEmpty()
                    // A channel's shows carry the day on their episodes. Asking for those of whole playlists would cost the reader's key.
                    val days = items.map { it.year.take(10) } + items.filter { it.id.startsWith("show:") }.take(5).flatMap { adapter?.parts(it).orEmpty() }.map { it.detail }
                    val newest = days.maxOfOrNull { PostedDates.read(it, now()) } ?: 0L
                    PickTest(items.isNotEmpty(), now() - start, newest, problem = if (items.isEmpty()) "Nothing there" else "", at = now())
                }
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            PickTest(false, problem = PlainError.blameShort(PlainError.Kind.SLOW), at = now())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val kind = PlainError.kind(e)
            // These readers are the app's own, so an answer they can't read is the site's doing.
            if (kind == PlainError.Kind.OFFLINE) null
            else PickTest(false, problem = PlainError.blameShort(if (PlainError.fault(kind) == PlainError.Fault.PLUGIN) PlainError.Kind.SITE_DOWN else kind), at = now())
        }
    }

    /** Only for pictures and tests. */
    internal fun showForTest(tests: Map<String, PickTest>, running: Set<String> = emptySet()) {
        busy.set(true)
        _tests.value = tests
        _running.value = running
    }
}
