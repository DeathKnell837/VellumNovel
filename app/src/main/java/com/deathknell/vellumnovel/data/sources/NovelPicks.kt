package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.network.OfflineException
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.plugins.InstalledPlugin
import com.deathknell.vellumnovel.data.plugins.PluginEntry
import com.deathknell.vellumnovel.data.plugins.PluginManager
import com.deathknell.vellumnovel.data.plugins.writeWhole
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
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A site the app recommends. Only free ones where the writers put their own stories up themselves.
 * [novels] and [visits] are the sites' real numbers, looked up by hand for a version of the app.
 */
data class NovelPick(
    /** The id of a built-in source, or of a plugin in the app's own list when [plugin] is true. */
    val id: String,
    val plugin: Boolean,
    val name: String,
    val line: String,
    /** How many stories it has. */
    val novels: Long,
    /** Visits in a month. */
    val visits: Long,
    /** Stories about other people's characters. They come after original ones that do as well. */
    val fan: Boolean = false
) {
    val sourceId: String get() = if (plugin) InstalledPlugin.SOURCE_PREFIX + id else id
}

/** What a real try on this phone found. */
@Serializable
data class PickTest(
    val works: Boolean,
    /** How long one page took. */
    val pageMs: Long = 0L,
    /** When the newest chapter came out. 0 when the site doesn't say. */
    val newest: Long = 0L,
    val wantsCheck: Boolean = false,
    /** Why it failed, for a row. */
    val problem: String = "",
    val at: Long = 0L
)

object NovelPicks {
    /**
     * Story counts: Royal Road's list of fictions has 7,875 pages of 20, Archive of Our Own says so on its front page (both
     * January 2027), Scribble Hub is from 2024. Visits are Semrush's, September to November 2026.
     */
    val ALL = listOf(
        NovelPick("royalroad", false, "Royal Road", "Original web novels by their own writers", 157_000, 54_250_000),
        NovelPick("scribblehub", false, "Scribble Hub", "Original web and light novels by their own writers", 25_800, 21_220_000),
        NovelPick("archiveofourown", true, "Archive of Our Own", "Fan stories, some for adults only", 19_240_000, 499_980_000, fan = true),
        NovelPick("wanderinginn", true, "The Wandering Inn", "One very long fantasy novel, on its writer's own site", 1, 1_700_000)
    )

    const val FAST_MS = 2_000L
    const val SLOW_MS = 4_500L
    private const val DAY = 24 * 60 * 60_000L

    internal fun speed(t: PickTest?): Int = when {
        t == null -> 1
        t.pageMs < FAST_MS -> 0
        t.pageMs < SLOW_MS -> 1
        else -> 2
    }

    internal fun age(t: PickTest?, now: Long): Int = when {
        t == null || t.newest <= 0L -> 2
        now - t.newest < DAY -> 0
        now - t.newest < 7 * DAY -> 1
        now - t.newest < 30 * DAY -> 2
        else -> 3
    }

    /** The best one overall first: newest chapters, number of stories and speed count alike, and how many people use it a bit less. */
    fun inOrder(picks: List<NovelPick>, tests: Map<String, PickTest>, now: Long): List<NovelPick> {
        val bySize = picks.sortedByDescending { it.novels }.withIndex().associate { it.value.id to it.index }
        val byVisits = picks.sortedByDescending { it.visits }.withIndex().associate { it.value.id to it.index }
        fun points(p: NovelPick): Int {
            val t = tests[p.id]
            return 2 * age(t, now) + 2 * speed(t) + 2 * bySize.getValue(p.id) + byVisits.getValue(p.id) + if (p.fan) FAN else 0
        }
        fun group(p: NovelPick): Int = tests[p.id].let { t -> if (t == null || t.works) 0 else if (t.wantsCheck) 1 else 2 }
        return picks.sortedWith(compareBy({ group(it) }, { points(it) }, { it.fan }, { it.name }))
    }

    /** More than size and visitors can make up against an original site that does as well. */
    private const val FAN = 7

    /** Why it stands where it stands: "Fast, updated today". */
    fun reason(t: PickTest?, now: Long): String = when {
        t == null -> "Not tested yet"
        t.wantsCheck -> "Open it once and pass its check"
        !t.works -> "Doesn't work now: " + t.problem.replaceFirstChar { it.lowercase() }
        else -> listOfNotNull(
            when (speed(t)) { 0 -> "Fast"; 1 -> "Normal speed"; else -> "Slow" },
            if (t.newest <= 0L) null else ((now - t.newest).coerceAtLeast(0L) / DAY).let { days ->
                when {
                    days < 1 -> "updated today"
                    days < 2 -> "updated yesterday"
                    days < 60 -> "updated $days days ago"
                    else -> "updated ${days / 30} months ago"
                }
            }
        ).joinToString(", ")
    }

    /** "157,000 stories, 54 million visits a month". */
    fun numbers(p: NovelPick): String = (if (p.novels > 1) "${short(p.novels)} stories, " else "") + "${short(p.visits)} visits a month"

    internal fun short(n: Long): String = when {
        n >= 10_000_000 -> "${n / 1_000_000} million"
        n >= 1_000_000 -> "%.1f million".format(java.util.Locale.ENGLISH, n / 1_000_000.0)
        else -> "%,d".format(java.util.Locale.ENGLISH, n)
    }

    /** When the newest chapter of the novel on top of the site's "latest" list came out. */
    suspend fun newestChapter(source: NovelSource): Long {
        val first = source.latest().filter { source.isMature(it) != true }.take(2)
        return first.maxOfOrNull { novel -> source.loadDetails(novel).chapters.maxOfOrNull { it.postedAt } ?: 0L } ?: 0L
    }
}

/** Tries the recommended sites on this phone once a day and remembers how they did. Nothing is added here. */
class NovelPickTester(
    private val file: File,
    private val scope: CoroutineScope,
    private val builtIn: (String) -> NovelSource?,
    private val plugins: PluginManager,
    private val online: () -> Boolean = { ResilientHttpClient.looksOnline() != false },
    private val now: () -> Long = System::currentTimeMillis
) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val _tests = MutableStateFlow<Map<String, PickTest>>(emptyMap())
    val tests: StateFlow<Map<String, PickTest>> = _tests.asStateFlow()

    private val _running = MutableStateFlow<Set<String>>(emptySet())
    /** Ids that are being tried right now. */
    val running: StateFlow<Set<String>> = _running.asStateFlow()
    private val busy = AtomicBoolean(false)
    private val reading = scope.launch(Dispatchers.IO) {
        val saved = runCatching { json.decodeFromString<Map<String, PickTest>>(file.readText()) }.getOrDefault(emptyMap())
        _tests.update { saved + it }
    }

    fun testIfOld() {
        scope.launch {
            reading.join()
            val old = now() - AGAIN_MS
            if (NovelPicks.ALL.any { (_tests.value[it.id]?.at ?: 0L) < old }) test()
        }
    }

    fun test() {
        if (!online() || !busy.compareAndSet(false, true)) return
        _running.value = NovelPicks.ALL.mapTo(HashSet()) { it.id }
        scope.launch(Dispatchers.IO) {
            try {
                reading.join()
                val turns = Semaphore(2)
                NovelPicks.ALL.map { pick ->
                    launch {
                        try {
                            val found = turns.withPermit { one(pick) }
                            if (found != null) _tests.update { it + (pick.id to found) }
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

    /** Null when the phone lost its connection, which says nothing about the site. */
    private suspend fun one(pick: NovelPick): PickTest? {
        val start = now()
        var tried = 0L
        var newest = 0L
        suspend fun look(source: NovelSource) {
            tried = now()
            newest = withTimeoutOrNull(NEWEST_MS) {
                try { NovelPicks.newestChapter(source) } catch (e: CancellationException) { throw e } catch (e: Exception) { 0L }
            } ?: 0L
        }
        return try {
            val own = if (pick.plugin) plugins.loaded().let { plugins.source(pick.sourceId) } else builtIn(pick.id)
            val trial = if (own != null) SourceTrial.run(own).also { if (it.works) look(own) }
            else plugins.tryOut(entry(pick) ?: return null) { look(it) }
            val pageMs = ((if (tried > 0L) tried else now()) - start) / 4
            val problem = if (trial.works) "" else PlainError.blameShort(trial.error?.let(PlainError::kind) ?: PlainError.Kind.SITE_CHANGED)
            PickTest(trial.works, pageMs, newest, PlainError.siteCheck(trial.error) != null, problem, now())
        } catch (e: CancellationException) {
            throw e
        } catch (e: OfflineException) {
            null
        } catch (e: Exception) {
            if (PlainError.kind(e) == PlainError.Kind.OFFLINE) null else PickTest(false, problem = PlainError.blameShort(PlainError.kind(e)), at = now())
        }
    }

    /** The plugin in the app's own list, which is loaded first when it isn't on the phone yet. */
    suspend fun entry(pick: NovelPick): PluginEntry? {
        plugins.loaded()
        fun find() = plugins.lists.value.firstOrNull { it.id == PluginManager.OWN_LIST.id }?.entries?.firstOrNull { it.id == pick.id }
        return find() ?: run { plugins.refreshList(PluginManager.OWN_LIST.id); find() }
    }

    /** Only for pictures and tests. */
    internal fun showForTest(tests: Map<String, PickTest>, running: Set<String> = emptySet()) {
        busy.set(true)
        _tests.value = tests
        _running.value = running
    }

    private companion object {
        const val AGAIN_MS = 24 * 60 * 60_000L
        const val NEWEST_MS = 30_000L
    }
}
