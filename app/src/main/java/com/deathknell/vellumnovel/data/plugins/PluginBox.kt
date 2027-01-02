package com.deathknell.vellumnovel.data.plugins

import com.deathknell.vellumnovel.data.network.BrowserCheckRequiredException
import com.deathknell.vellumnovel.data.network.LockedPageException
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.network.SiteAnswerException
import com.deathknell.vellumnovel.js.JsRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.io.IOException
import java.nio.charset.Charset
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

data class BoxLimits(
    val memoryBytes: Long = 96L * 1024 * 1024,
    val stackBytes: Long = 1024L * 1024,
    /** The longest a plugin may keep the phone busy without a pause. It is stopped for real after that. */
    val busyMs: Long = 20_000L,
    /** All of its work in one call, waiting for the site not counted. */
    val busyInAllMs: Long = 45_000L,
    /** One call from start to end, with all waiting. */
    val callMs: Long = 120_000L,
    val idleMs: Long = 60_000L,
    val resultChars: Int = 24 * 1024 * 1024
)

/** Why a plugin failed, for whoever writes plugins. The reader gets the message around it. */
class PluginScriptException(message: String) : Exception(message)

/** The helper code that comes with the app. Reads it once and shares it among all plugins. */
class PluginLibs(private val read: (name: String) -> String) {
    private var ready: ByteArray? = null

    @Synchronized
    internal fun main(js: JsRuntime): ByteArray = ready ?: js.compile(read("libs.js"), "libs.js").also { ready = it }

    private val resting = LinkedHashSet<PluginBox>()

    /**
     * A runtime stays a while for the next call, but only a few of them. A search through a hundred plugins
     * would otherwise leave a hundred in memory. Gives back the ones that have to go.
     */
    @Synchronized
    internal fun rests(box: PluginBox): List<PluginBox> {
        resting.remove(box)
        resting.add(box)
        return resting.take((resting.size - MOST_RESTING).coerceAtLeast(0)).onEach(resting::remove)
    }

    @Synchronized
    internal fun gone(box: PluginBox) { resting.remove(box) }

    internal fun extra(name: String): String? = if (name == "proto") read("proto.js") else null

    private companion object {
        const val MOST_RESTING = 4
    }
}

/**
 * Runs one plugin, closed in: its own QuickJS runtime on its own thread, with a limit on memory, stack and
 * time. The plugin can reach nothing but [Live.knock], and every rule is enforced there or behind it.
 * Calls come one after another. After some idle time the runtime is thrown away and made anew when needed.
 */
internal class PluginBox(
    private val name: String,
    private val code: () -> String,
    private val web: PluginWeb?,
    private val storage: PluginStorage,
    private val libs: PluginLibs,
    private val scope: CoroutineScope,
    private val webLimits: WebLimits = WebLimits(),
    private val limits: BoxLimits = BoxLimits()
) {
    private val turn = Mutex()
    private var live: Live? = null
    private var idle: Job? = null

    /** Closed for good. */
    @Volatile
    var gone = false
        private set

    /** With [mustFind], nothing found after a failed request counts as that failure. Plugins often hide it. */
    suspend fun call(method: String, args: JsonObject = JsonObject(emptyMap()), mustFind: Boolean = false): JsonElement = turn.withLock {
        if (gone) throw PlainException(CHANGED, PlainError.Kind.SITE_GONE)
        idle?.cancel()
        var keep = false
        val work = Work(method, args)
        try {
            val result = withTimeout(limits.callMs) { work(work) }
            keep = !work.outOfMemory
            if (mustFind && work.lastProblem != null && isNothing(result)) throw explain(Told(), work)
            result
        } catch (e: TimeoutCancellationException) {
            throw PlainException("$name took too long to answer. Try again in a moment.", PlainError.Kind.SLOW, e)
        } catch (e: PluginFailed) {
            keep = !work.outOfMemory && live?.open == true
            throw explain(e.told, work)
        } catch (e: CancellationException) {
            // Closing the runtime looks like this too, and must not end the caller without a word.
            currentCoroutineContext().ensureActive()
            throw PlainException(CHANGED, PlainError.Kind.SITE_GONE, e)
        } finally {
            withContext(NonCancellable) {
                if (!keep || gone) dropLive()
                withContext(Dispatchers.IO) { runCatching { storage.save() } }
            }
            if (live != null) idle = scope.launch {
                delay(limits.idleMs)
                // Not to be stopped halfway, or the runtime would stay in memory for good.
                turn.withLock { withContext(NonCancellable) { dropLive() } }
            }
            if (live != null) libs.rests(this).forEach { old -> scope.launch { old.restIsOver() } }
        }
    }

    /** Makes room, unless the plugin is at work again. */
    private suspend fun restIsOver() {
        if (turn.tryLock()) try {
            withContext(NonCancellable) { dropLive() }
        } finally {
            turn.unlock()
        }
    }

    /** The plugin starts from the beginning next time, for example to see a changed setting. */
    suspend fun restart() = turn.withLock { dropLive() }

    /** Stops whatever runs and never runs again. */
    suspend fun close() {
        gone = true
        live?.stop()
        turn.withLock { dropLive() }
    }

    private suspend fun dropLive() {
        val old = live ?: return
        live = null
        libs.gone(this)
        withContext(Dispatchers.IO) { old.stop() }
    }

    private suspend fun work(work: Work): JsonElement = coroutineScope {
        work.scope = this
        try {
            // Read out here, so that a damaged file is told as such and not as a mistake of the script.
            val box = live ?: withContext(Dispatchers.IO) { Live(code()) }.also { live = it }
            box.work = work
            if (!box.open) box.start(work)
            box.slice(work, "__vellum.call();''")
            while (true) {
                work.siteCheck?.let { throw it }
                work.result?.let { return@coroutineScope it }
                work.failed?.let { throw PluginFailed(it) }
                if (work.waiting <= 0) {
                    // It promised an answer and then forgot about it.
                    throw PluginFailed(Told(message = "The plugin never gave an answer"))
                }
                val event = work.inbox.receive()
                work.waiting--
                work.siteCheck?.let { throw it }
                box.slice(work, event)
            }
            @Suppress("UNREACHABLE_CODE")
            JsonNull
        } finally {
            live?.work = null
            coroutineContext.cancelChildren()
        }
    }

    /** What happened during one call. */
    private inner class Work(val method: String, val args: JsonObject) {
        lateinit var scope: CoroutineScope
        val inbox = Channel<String>(Channel.UNLIMITED)
        val answers = ConcurrentHashMap<Int, Result<WebAnswer>>()
        val jobs = ConcurrentHashMap<Int, Job>()
        val timers = ConcurrentHashMap<Int, Job>()
        val budget = WebBudget(webLimits.callRequests, webLimits.callBytes)
        val gate = Semaphore(webLimits.atOnce)
        /** Only touched between slices and on the plugin's thread, which never overlap. */
        var waiting = 0
        var result: JsonElement? = null
        var failed: Told? = null
        var busyMs = 0L
        var strays = 0
        var outOfMemory = false
        var missing: String? = null
        var needsBrowser = false

        @Volatile
        var siteCheck: IOException? = null

        @Volatile
        var lastProblem: IOException? = null
    }

    private class Told(val name: String = "", val message: String = "", val code: String = "", val status: Int = 0)
    private class PluginFailed(val told: Told) : Exception(told.message)

    private fun explain(told: Told, work: Work): PlainException {
        val cause = PluginScriptException(listOf(told.name, told.message).filter { it.isNotBlank() }.joinToString(": ").take(500))
        val problem = work.lastProblem
        return when {
            work.missing != null -> PlainException("The plugin for $name needs a helper this app doesn't have. Look for a newer version of the plugin.", cause = cause)
            work.needsBrowser -> PlainException("The plugin for $name only works inside a web page, and this app doesn't give plugins one.", cause = cause)
            work.outOfMemory -> PlainException("The plugin for $name used too much memory, so the app stopped it.", cause = cause)
            problem is PlainException -> problem
            problem is PluginBlockedException -> PlainException("The plugin for $name tried something the app doesn't allow, so the app stopped it.", cause = problem)
            problem != null -> PlainException(PlainError.of(problem), PlainError.kind(problem), problem)
            told.status >= 400 -> SiteAnswerException(told.status, "")
            told.message.contains("log in", true) || told.message.contains("logged in", true) || told.message.contains("Authentication required") ->
                LockedPageException("$name wants you to log in first. Open the site, log in, then come back.", cause)
            else -> PlainException("The plugin for $name couldn't read the page. The site may have changed. Look for a newer version of the plugin.", PlainError.Kind.SITE_CHANGED, cause)
        }
    }

    /** One runtime with its thread. */
    private inner class Live(private val script: String) : JsRuntime.Door {
        // QuickJS works on this thread's stack, so it is far larger than what a script may use.
        private val worker = Executors.newSingleThreadExecutor { Thread(null, it, "plugin", 8L * 1024 * 1024).apply { isDaemon = true } }
        private val thread = worker.asCoroutineDispatcher()
        private val js = JsRuntime(thread, limits.memoryBytes, limits.stackBytes, this)
        var open = false

        @Volatile
        var work: Work? = null

        fun stop() {
            runCatching { js.close() }
            worker.shutdown()
        }

        suspend fun start(work: Work) {
            try {
                withContext(thread) { js.run(libs.main(js), limits.busyMs) }
            } catch (e: Exception) {
                throw if (JsRuntime.isTimeUp(e)) tooBusy(e) else e
            }
            try {
                guarded(work, "__vellum.open();''")
            } catch (e: Exception) {
                if (!JsRuntime.isScriptError(e) || JsRuntime.isTimeUp(e)) throw e
                throw PluginFailed(Told(message = e.message.orEmpty()))
            }
            open = true
        }

        /** Lets the plugin run until it waits for something. A promise nobody looked after is no reason to fail. */
        suspend fun slice(work: Work, script: String) {
            var next = script
            while (true) {
                try {
                    return guarded(work, next)
                } catch (e: Exception) {
                    if (!JsRuntime.isScriptError(e) || JsRuntime.isTimeUp(e)) throw e
                    if (e.message.orEmpty().contains("out of memory")) work.outOfMemory = true
                    if (work.outOfMemory || ++work.strays > 20) throw PluginFailed(Told(message = e.message.orEmpty()))
                    next = "''"
                }
            }
        }

        private suspend fun guarded(work: Work, script: String) {
            val left = minOf(limits.busyMs, limits.busyInAllMs - work.busyMs)
            val start = System.nanoTime()
            try {
                if (left <= 0) throw tooBusy(null)
                withContext(thread) { js.run(script, "app.js", left) }
            } catch (e: Exception) {
                if (JsRuntime.isTimeUp(e)) throw tooBusy(e)
                throw e
            } finally {
                work.busyMs += (System.nanoTime() - start) / 1_000_000
            }
        }

        private fun tooBusy(e: Exception?) =
            PlainException("The plugin for $name got stuck, so the app stopped it. Look for a newer version of the plugin.", PlainError.Kind.SLOW, e)

        /** Called by the script on the plugin's thread. "=" and a value is an answer, "!" and a reason is a no. */
        override fun knock(what: String, with: String): String = try {
            answer(what, with)?.let { "=$it" }.orEmpty()
        } catch (e: IOException) {
            "!" + if (e is PluginBlockedException) e.message else "The app said no: ${e.message.orEmpty().take(80)}"
        }

        private fun answer(what: String, with: String): String? {
            when (what) {
                "code" -> return if (open) null else script
                "lib" -> return libs.extra(with)
                "get" -> return storage.get(with)
                "put" -> with.asObject().let { storage.put(it.text("key").take(200), it.text("value")) }
                "del" -> storage.remove(with)
                "keys" -> return buildJsonArray { storage.keys().forEach { add(JsonPrimitive(it)) } }.toString()
                "enc" -> return with.asObject().let { Base64.getEncoder().encodeToString(it.text("text").toByteArray(charset(it.text("charset")))) }
                "dec" -> return with.asObject().let { String(unpack(it.text("data")), charset(it.text("charset"))) }
                else -> return answer(work ?: throw PluginBlockedException("Nothing was asked"), what, with)
            }
            return ""
        }

        private fun answer(work: Work, what: String, with: String): String? {
            when (what) {
                "args" -> return buildJsonObject { put("method", work.method); put("args", work.args) }.toString()
                "fetch" -> fetch(work, with.asObject())
                "stop" -> with.toIntOrNull()?.let { if (work.jobs.remove(it)?.also(Job::cancel) != null) work.waiting-- }
                "head" -> return head(work, with.asObject().number("id"))
                "body" -> with.asObject().let { ask ->
                    val got = work.answers[ask.number("id")]?.getOrNull() ?: throw PluginBlockedException("No such answer")
                    return if (ask.text("as") == "base64") Base64.getEncoder().encodeToString(got.body)
                    else ResilientHttpClient.decodeSmart(got.body, got.contentType)
                }
                "timer" -> timer(work, with.asObject())
                "untimer" -> with.toIntOrNull()?.let { if (work.timers.remove(it)?.also(Job::cancel) != null) work.waiting-- }
                "done" -> done(work, with)
                "missing" -> work.missing = with.take(80)
                "needsBrowser" -> work.needsBrowser = true
                else -> throw PluginBlockedException("Unknown")
            }
            return ""
        }

        private fun fetch(work: Work, ask: JsonObject) {
            if (!open || web == null) throw PluginBlockedException("Not while the plugin is being set up")
            if (work.jobs.size >= 200) throw PluginBlockedException("Too many requests in one go")
            val id = ask.number("id")
            val body = ask["body"] as? JsonObject
            val what = WebAsk(
                url = ask.text("url"),
                method = ask.text("method").ifEmpty { "GET" },
                headers = (ask["headers"] as? JsonArray).orEmpty().mapNotNull { pair ->
                    val (k, v) = (pair as? JsonArray)?.takeIf { it.size == 2 } ?: return@mapNotNull null
                    ((k as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null) to ((v as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null)
                },
                body = body?.let { if ("base64" in it) unpack(it.text("base64")) else it.text("text").toByteArray() },
                stopAtRedirect = (ask["manual"] as? JsonPrimitive)?.booleanOrNull == true
            )
            begin(work, work.jobs, id) {
                val result = try {
                    Result.success(work.gate.withPermit { web.fetch(what, work.budget) })
                } catch (e: CancellationException) {
                    throw e
                } catch (check: BrowserCheckRequiredException) {
                    // Whatever the plugin makes of it, the reader has to see this one.
                    work.siteCheck = check
                    Result.failure(check)
                } catch (e: IOException) {
                    Result.failure(e)
                } catch (e: Exception) {
                    Result.failure(IOException(e))
                }
                val status = result.getOrNull()?.status ?: 0
                work.lastProblem = (result.exceptionOrNull() as? IOException) ?: if (status >= 400) SiteAnswerException(status, what.url) else null
                work.answers[id] = result
                "__vellum.arrived($id);''"
            }
        }

        /** Whoever takes the job out of [jobs] first, its end or a stop, also settles what the plugin waits for. */
        private fun begin(work: Work, jobs: MutableMap<Int, Job>, id: Int, run: suspend () -> String) {
            if (id in jobs) throw PluginBlockedException("Used twice")
            val job = work.scope.launch(Dispatchers.IO, CoroutineStart.LAZY) {
                val then = run()
                if (jobs.remove(id) != null) work.inbox.send(then)
            }
            jobs[id] = job
            work.waiting++
            job.start()
        }

        private fun head(work: Work, id: Int): String {
            val result = work.answers[id] ?: throw PluginBlockedException("No such answer")
            return buildJsonObject {
                val got = result.getOrNull()
                if (got == null) {
                    val e = result.exceptionOrNull()
                    put("error", if (e is PluginBlockedException) e.message.orEmpty() else "Network request failed")
                } else {
                    put("status", got.status)
                    put("statusText", got.statusText)
                    put("url", got.url)
                    put("redirected", got.redirected)
                    put("headers", buildJsonArray { got.headers.forEach { (k, v) -> add(buildJsonArray { add(JsonPrimitive(k)); add(JsonPrimitive(v)) }) } })
                }
            }.toString()
        }

        private fun timer(work: Work, ask: JsonObject) {
            if (work.timers.size >= 200) throw PluginBlockedException("Too many timers")
            val id = ask.number("id")
            val ms = ((ask["ms"] as? JsonPrimitive)?.doubleOrNull ?: 0.0).toLong().coerceIn(1L, limits.callMs)
            begin(work, work.timers, id) {
                delay(ms)
                "__vellum.ring($id);''"
            }
        }

        private fun done(work: Work, with: String) {
            if (work.result != null || work.failed != null) return
            if (with.length > limits.resultChars) throw PluginBlockedException("The result is too large")
            val told = with.asObject()
            val error = told["error"] as? JsonObject
            if (error == null) {
                work.result = told["value"] ?: JsonNull
                return
            }
            val what = Told(error.text("name"), error.text("message"), error.text("code"), error.number("status"))
            if ("out of memory" in what.message) work.outOfMemory = true
            work.failed = what
        }
    }

    private fun isNothing(found: JsonElement): Boolean = when (found) {
        is JsonNull -> true
        is JsonPrimitive -> found.contentOrNull.isNullOrBlank()
        is JsonArray -> found.isEmpty()
        is JsonObject -> false
    }

    private fun String.asObject(): JsonObject =
        runCatching { Json.parseToJsonElement(this) as JsonObject }.getOrNull() ?: throw PluginBlockedException("The app can't read that")

    private fun JsonObject.text(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonObject.number(key: String): Int = (this[key] as? JsonPrimitive)?.intOrNull ?: 0
    private fun unpack(text: String): ByteArray =
        runCatching { Base64.getDecoder().decode(text) }.getOrNull() ?: throw PluginBlockedException("The app can't read that")

    private fun charset(label: String): Charset = when (val l = label.trim().lowercase()) {
        "", "utf-8", "utf8" -> Charsets.UTF_8
        "latin1", "iso-8859-1", "ascii", "us-ascii" -> Charset.forName("windows-1252")
        else -> runCatching { Charset.forName(l) }.getOrNull() ?: throw PluginBlockedException("Unknown charset")
    }

    private companion object {
        const val CHANGED = "This plugin was removed or changed. Try again."
    }
}
