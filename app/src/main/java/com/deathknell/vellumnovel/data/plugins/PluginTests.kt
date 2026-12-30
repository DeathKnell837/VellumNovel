package com.deathknell.vellumnovel.data.plugins

import com.deathknell.vellumnovel.data.network.OfflineException
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.sources.SourceTrial
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/** What came out when the app tried a plugin the way a reader uses it. */
@Serializable
data class PluginTest(
    val id: String,
    /** The version its list showed. Another one has to be tested again. */
    val version: String,
    val result: Result,
    /** Which part failed, in plain words. Empty when it works. */
    val words: String = "",
    /** The page that shows the site's check for humans. */
    val checkPage: String = "",
    /** For the Sources page, see [SourceTrial.healthError]. */
    val healthError: String? = null,
    val pageMs: Long = 0L,
    val at: Long = 0L
) {
    enum class Result { WORKS, SLOW, WANTS_CHECK, FAILS }

    val works: Boolean get() = result == Result.WORKS || result == Result.SLOW
}

/** A test of many plugins that is under way, or null when there is none. */
data class TestRun(
    val listId: String,
    val total: Int,
    val done: Int = 0,
    /** Names of the ones being tried right now. */
    val now: List<String> = emptyList(),
    val phase: Phase = Phase.RUNNING
) {
    enum class Phase {
        RUNNING,

        /** The reader stopped it for now. */
        PAUSED,

        /** Goes on by itself once the phone is online. */
        OFFLINE,

        /** Nothing at all answered for a while. That is the connection, not all those sites. */
        NO_ANSWER
    }
}

/**
 * Tries many plugins one after another, before the reader decides which ones to add. Only a few at the same time,
 * each site at its own pace. It goes on while other pages are open, can be paused, and keeps what it found on the
 * phone, so nothing is tried twice. Nothing is added here, and a site's check for humans is only noted.
 */
class PluginTests(
    private val file: File,
    private val scope: CoroutineScope,
    private val tryOut: suspend (PluginEntry) -> SourceTrial,
    private val online: () -> Boolean = { ResilientHttpClient.looksOnline() != false },
    private val now: () -> Long = System::currentTimeMillis
) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val _found = MutableStateFlow<Map<String, Map<String, PluginTest>>>(emptyMap())

    /** List id to plugin id to what was found. */
    val found: StateFlow<Map<String, Map<String, PluginTest>>> = _found.asStateFlow()

    private val _run = MutableStateFlow<TestRun?>(null)
    val run: StateFlow<TestRun?> = _run.asStateFlow()

    private var job: Job? = null
    private val reading: Job = scope.launch(Dispatchers.IO) {
        val saved = runCatching { json.decodeFromString<Map<String, Map<String, PluginTest>>>(file.readText()) }.getOrDefault(emptyMap())
        _found.update { fresh -> saved + fresh }
    }

    /** Tests [entries] in that order. A run that is under way ends, and what it found stays. */
    @Synchronized
    fun start(listId: String, entries: List<PluginEntry>) {
        val before = job
        before?.cancel()
        if (entries.isEmpty()) return
        _run.value = TestRun(listId, entries.size)
        job = scope.launch(Dispatchers.IO) {
            before?.join()
            reading.join()
            _run.value = TestRun(listId, entries.size)
            try {
                work(listId, entries)
            } finally {
                if (job === coroutineContext[Job]) _run.value = null
            }
        }
    }

    /** The ones being tried right now are finished first. */
    fun pause() = _run.update { it?.copy(phase = TestRun.Phase.PAUSED) }

    fun goOn() = _run.update { it?.copy(phase = TestRun.Phase.RUNNING) }

    /** Ends the run. What was found stays. */
    @Synchronized
    fun stop() {
        job?.cancel()
        job = null
        _run.value = null
    }

    /** Forgets what is known about these, so that they count as not tested. */
    fun forget(listId: String, ids: Set<String>) {
        _found.update { all -> all + (listId to all[listId].orEmpty().filterKeys { it !in ids }) }
        scope.launch(Dispatchers.IO) { save() }
    }

    private suspend fun work(listId: String, entries: List<PluginEntry>) = coroutineScope {
        val left = ArrayDeque(entries)
        val silent = ArrayList<PluginEntry>()
        fun take(): PluginEntry? = synchronized(left) { left.removeFirstOrNull() }
        fun putBack(some: List<PluginEntry>) = synchronized(left) { some.asReversed().forEach(left::addFirst) }

        repeat(PluginManager.AT_ONCE) {
            launch {
                while (true) {
                    _run.first { it == null || it.phase == TestRun.Phase.RUNNING }
                    val entry = take() ?: break
                    _run.update { it?.copy(now = it.now + entry.name) }
                    var counts = 1
                    try {
                        val test = test(entry)
                        // One dead site is a dead site. Many in a row with nothing in between is the connection.
                        val unsure = synchronized(silent) {
                            if (test.healthError in SILENT) silent += entry else silent.clear()
                            if (silent.size >= TOO_QUIET) silent.toList().also { silent.clear() } else emptyList()
                        }
                        _found.update { all -> all + (listId to all[listId].orEmpty() + (entry.id to test)) }
                        if (unsure.isNotEmpty()) {
                            val ids = unsure.mapTo(HashSet()) { it.id }
                            _found.update { all -> all + (listId to all[listId].orEmpty().filterKeys { it !in ids }) }
                            putBack(unsure)
                            counts -= unsure.size
                            _run.update { it?.copy(phase = TestRun.Phase.NO_ANSWER) }
                        }
                        save()
                    } catch (e: OfflineException) {
                        putBack(listOf(entry))
                        counts = 0
                        waitUntilOnline()
                    } finally {
                        _run.update { it?.copy(now = it.now - entry.name, done = it.done + counts) }
                    }
                }
            }
        }
    }

    private suspend fun waitUntilOnline() {
        _run.update { r -> r?.copy(phase = if (r.phase == TestRun.Phase.PAUSED) r.phase else TestRun.Phase.OFFLINE) }
        do delay(ONLINE_LOOK_MS) while (!online())
        _run.update { r -> if (r?.phase == TestRun.Phase.OFFLINE) r.copy(phase = TestRun.Phase.RUNNING) else r }
    }

    private suspend fun test(entry: PluginEntry): PluginTest {
        if (!online()) throw OfflineException()
        val start = now()
        val trial = try {
            tryOut(entry)
        } catch (e: CancellationException) {
            throw e
        } catch (e: OfflineException) {
            throw e
        } catch (e: Exception) {
            // It didn't even start, so its site was never asked.
            return PluginTest(entry.id, entry.version, PluginTest.Result.FAILS, PlainError.of(e), healthError = PlainError.kind(e).name, at = now())
        }
        val pageMs = (now() - start) / 4
        val check = PlainError.siteCheck(trial.error)
        return PluginTest(
            id = entry.id, version = entry.version,
            result = when {
                trial.works -> if (pageMs > SLOW_PAGE_MS) PluginTest.Result.SLOW else PluginTest.Result.WORKS
                check != null -> PluginTest.Result.WANTS_CHECK
                else -> PluginTest.Result.FAILS
            },
            words = if (trial.works) "" else trial.inWords(),
            checkPage = check?.targetUrl.orEmpty(),
            healthError = trial.healthError(ResilientHttpClient.HEALTH_SITE_CHECK),
            pageMs = pageMs, at = now()
        )
    }

    @Synchronized
    private fun save() {
        runCatching { file.writeWhole(json.encodeToString(_found.value).toByteArray()) }
    }

    private companion object {
        val SILENT = setOf(PlainError.Kind.SITE_DOWN.name, PlainError.Kind.SLOW.name)
        const val TOO_QUIET = 8
        const val SLOW_PAGE_MS = 4_000L
        const val ONLINE_LOOK_MS = 3_000L
    }
}
