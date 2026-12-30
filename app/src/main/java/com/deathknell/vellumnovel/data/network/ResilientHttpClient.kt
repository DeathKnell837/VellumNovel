package com.deathknell.vellumnovel.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.webkit.CookieManager
import android.webkit.WebSettings
import com.deathknell.vellumnovel.data.local.SourceHealthDao
import com.deathknell.vellumnovel.data.local.SourceHealthEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Credentials
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.random.Random

/**
 * Every request of the app goes through here: one user agent, one cookie store shared with the in-app
 * browser, a gentle pace for each site, and errors that [PlainError] can put into words.
 */
class ResilientHttpClient(
    private val sourceHealthDao: SourceHealthDao? = null,
    val okHttpClient: OkHttpClient = defaultOkHttpClient(),
    /** Shortest time between two requests to the same site. */
    private val minGapMs: Long = 250L,
    /** For sites that let the in-app web page in, but not the app's own requests. */
    val openedSites: OpenedSites? = null
) {
    private val nextSlot = ConcurrentHashMap<String, Long>()
    /** Hosts that turned a plain request away lately, so the next page doesn't try that again first. */
    private val turnedAway = ConcurrentHashMap<String, Long>()
    private val healthWritten = ConcurrentHashMap<String, Pair<String, Long>>()

    /**
     * [checkUrl] is the page to open when the site wants its human check. Give it whenever [url]
     * is not a page a person can look at.
     */
    suspend fun getString(
        url: String,
        sourceId: String? = null,
        sourceDisplayName: String? = null,
        basicAuthUser: String? = null,
        basicAuthPass: String? = null,
        maxRetries: Int = 2,
        headers: Map<String, String> = emptyMap(),
        checkUrl: String? = null
    ): String {
        val (bytes, type) = getBytes(url, sourceId, sourceDisplayName, basicAuthUser, basicAuthPass, maxRetries, headers, checkUrl)
        return decodeSmart(bytes, type)
    }

    /** A cookie the site left on this phone, as its own pages would read it. */
    fun cookie(url: String, name: String): String? = url.toHttpUrlOrNull()?.let { address ->
        okHttpClient.cookieJar.loadForRequest(address).lastOrNull { it.name == name }?.value?.ifBlank { null }
    }

    suspend fun getBytes(
        url: String,
        sourceId: String? = null,
        sourceDisplayName: String? = null,
        basicAuthUser: String? = null,
        basicAuthPass: String? = null,
        maxRetries: Int = 2,
        headers: Map<String, String> = emptyMap(),
        checkUrl: String? = null
    ): Pair<ByteArray, String?> = executeWithRetry(
        url, checkUrl ?: url, sourceId, sourceDisplayName, maxRetries,
        page = if (basicAuthUser.isNullOrBlank()) { at -> PageAsk(at, headers = headers) } else null
    ) {
        if (!basicAuthUser.isNullOrBlank()) {
            header("Authorization", Credentials.basic(basicAuthUser, basicAuthPass.orEmpty()))
        }
        headers.forEach { (k, v) -> header(k, v) }
    }

    suspend fun postForm(
        url: String,
        formFields: Map<String, String>,
        sourceId: String? = null,
        sourceDisplayName: String? = null,
        maxRetries: Int = 1,
        headers: Map<String, String> = emptyMap(),
        checkUrl: String? = null
    ): String {
        val body = FormBody.Builder().apply { formFields.forEach { (k, v) -> add(k, v) } }.build()
        return postRaw(url, body, sourceId, sourceDisplayName, maxRetries, headers, checkUrl) { PageAsk(it, formFields, headers) }
    }

    suspend fun postJson(
        url: String,
        jsonBody: String,
        sourceId: String? = null,
        sourceDisplayName: String? = null,
        maxRetries: Int = 1,
        headers: Map<String, String> = emptyMap(),
        checkUrl: String? = null
    ): String {
        val body = jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType())
        return postRaw(url, body, sourceId, sourceDisplayName, maxRetries, headers, checkUrl)
    }

    private suspend fun postRaw(
        url: String,
        body: RequestBody,
        sourceId: String?,
        sourceDisplayName: String?,
        maxRetries: Int,
        headers: Map<String, String>,
        checkUrl: String?,
        page: ((HttpUrl) -> PageAsk)? = null
    ): String {
        val (bytes, type) = executeWithRetry(url, checkUrl ?: url, sourceId, sourceDisplayName, maxRetries, page) {
            post(body)
            headers.forEach { (k, v) -> header(k, v) }
        }
        return decodeSmart(bytes, type)
    }

    private suspend fun executeWithRetry(
        url: String,
        checkUrl: String,
        sourceId: String?,
        sourceDisplayName: String?,
        maxRetries: Int,
        page: ((HttpUrl) -> PageAsk)?,
        build: Request.Builder.() -> Unit
    ): Pair<ByteArray, String?> = withContext(Dispatchers.IO) {
        val target = url.toHttpUrlOrNull() ?: throw PlainException("That web address doesn't look right.")
        val name = sourceDisplayName ?: sourceId ?: target.host
        var attempt = 0
        while (true) {
            waitForTurn(target.host)
            val startMs = System.currentTimeMillis()
            val throughPage = page != null && openedSites?.isOpen(target) == true &&
                startMs - (turnedAway[target.host] ?: 0L) < TURNED_AWAY_MS
            val failure: IOException = try {
                if (throughPage) {
                    val answer = openedSites!!.ask(page!!(target))
                    val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                    if (answer.humanCheck) {
                        openedSites.closed(target)
                        turnedAway.remove(target.host)
                        // Asking the reader to open it again and again would be a circle.
                        if (openedSites.justOpened(target)) throw SiteAnswerException(403, url)
                        recordHealth(sourceId, sourceDisplayName, false, latency, HEALTH_SITE_CHECK)
                        throw BrowserCheckRequiredException(checkUrl, name)
                    }
                    if (answer.code in 200..299) {
                        recordHealth(sourceId, sourceDisplayName, true, latency, null)
                        return@withContext answer.body.toByteArray() to "text/html; charset=utf-8"
                    }
                    throw SiteAnswerException(answer.code, url, answer.retryAfterSec)
                }
                val request = baseRequest(target).apply(build).build()
                okHttpClient.newCall(request).await().use { response ->
                    val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                    if (response.isSuccessful && !isChallengeHeader(response)) {
                        val bytes = response.body?.bytes() ?: ByteArray(0)
                        recordHealth(sourceId, sourceDisplayName, true, latency, null)
                        return@withContext bytes to response.header("Content-Type")
                    }
                    if (isSiteCheck(response)) {
                        if (page != null && openedSites?.isOpen(target) == true) {
                            // The reader opened this site and it showed them its pages, so ask from there.
                            turnedAway[target.host] = System.currentTimeMillis()
                            return@use null
                        }
                        recordHealth(sourceId, sourceDisplayName, false, latency, HEALTH_SITE_CHECK)
                        throw BrowserCheckRequiredException(checkUrl, name)
                    }
                    SiteAnswerException(response.code, url, response.header("Retry-After")?.trim()?.toLongOrNull() ?: 0L)
                } ?: continue
            } catch (check: BrowserCheckRequiredException) {
                throw check
            } catch (e: IOException) {
                if (looksOnline() == false) throw OfflineException(e)
                e
            }

            val retryAfter = (failure as? SiteAnswerException)?.retryAfterSec ?: 0L
            val worthRetrying = when (failure) {
                is SiteAnswerException -> (failure.code == 429 || failure.code in 500..599) && retryAfter <= MAX_WAIT_SEC
                else -> true
            }
            if (!worthRetrying || attempt >= maxRetries) {
                if (retryAfter > 0L) nextSlot[target.host] = System.currentTimeMillis() + minOf(retryAfter, 60L) * 1000L
                recordHealth(sourceId, sourceDisplayName, false, System.currentTimeMillis() - startMs, PlainError.kind(failure).name)
                throw failure
            }
            val slow = if ((failure as? SiteAnswerException)?.code == 429) 2_000L else 350L
            delay(maxOf(retryAfter * 1000L, slow shl attempt) + Random.nextLong(50L, 250L))
            attempt++
        }
        @Suppress("UNREACHABLE_CODE")
        error("unreachable")
    }

    private fun baseRequest(url: HttpUrl): Request.Builder = Request.Builder()
        .url(url)
        .header("User-Agent", effectiveUserAgent())
        .header("Accept", DEFAULT_ACCEPT)
        .header("Accept-Language", DEFAULT_ACCEPT_LANGUAGE)

    /** Requests to one site leave one after another with a small gap, also when many parts of the app ask at once. */
    private suspend fun waitForTurn(host: String) {
        if (minGapMs <= 0L) return
        // A few pages may come right away, as when a person reads. Saving many chapters then goes at the site's pace.
        val asked = ASKED_GAPS_MS[host.removePrefix("www.")] ?: 0L
        val gap = maxOf(minGapMs, asked)
        val spare = if (asked > 0L) asked * 2 else 0L
        var wait = 0L
        nextSlot.compute(host) { _, slot ->
            val now = System.currentTimeMillis()
            val mine = maxOf(now - spare, slot ?: 0L)
            wait = mine - now
            mine + gap
        }
        if (wait > 0L) delay(wait)
    }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { runCatching { cancel() } }
        enqueue(object : Callback {
            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) cont.resume(response) else response.close()
            }

            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }
        })
    }

    /** Quick look at one address. Sites that refuse HEAD get a normal request. */
    suspend fun headOk(url: String, sourceId: String? = null, sourceDisplayName: String? = null): Pair<Boolean, Long> =
        withContext(Dispatchers.IO) {
            val start = System.currentTimeMillis()
            fun took() = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            try {
                val target = url.toHttpUrlOrNull() ?: return@withContext false to 0L
                var error: String? = null
                var ok = false
                okHttpClient.newCall(baseRequest(target).head().build()).await().use { response ->
                    ok = response.isSuccessful || response.isRedirect
                    if (!ok) error = PlainError.kindOf(response.code).name
                }
                if (!ok) {
                    okHttpClient.newCall(baseRequest(target).build()).await().use { response ->
                        ok = response.isSuccessful && !isChallengeHeader(response)
                        error = when {
                            ok -> null
                            isSiteCheck(response) -> HEALTH_SITE_CHECK
                            else -> PlainError.kindOf(response.code).name
                        }
                    }
                }
                recordHealth(sourceId, sourceDisplayName, ok, took(), error)
                ok to took()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                recordHealth(sourceId, sourceDisplayName, false, took(), PlainError.kind(e).name)
                false to took()
            }
        }

    private fun isChallengeHeader(response: Response): Boolean =
        response.header("cf-mitigated").equals("challenge", ignoreCase = true)

    private fun isSiteCheck(response: Response): Boolean {
        if (isChallengeHeader(response)) return true
        if (response.code != 403 && response.code != 503 && response.code != 429) return false
        val head = runCatching { response.peekBody(16_384L).string() }.getOrDefault("")
        return SITE_CHECK_MARKS.any { head.contains(it, ignoreCase = true) }
    }

    /** Called with the result of a real check of a source, so the Sources page can show it. */
    suspend fun recordHealth(
        sourceId: String?, displayName: String?, success: Boolean, latencyMs: Long, error: String?,
        /** The source was tried down to a chapter. One page that loads proves much less than that. */
        tried: Boolean = false
    ) {
        val dao = sourceHealthDao ?: return
        if (sourceId == null || error == PlainError.Kind.OFFLINE.name) return
        val status = when {
            !success -> "DEGRADED"
            tried -> if (latencyMs > 4_000L) "TRIED_SLOW" else "TRIED"
            else -> if (latencyMs > 4_000L) "SLOW" else "HEALTHY"
        }
        val state = "$status|${error.orEmpty()}"
        val now = System.currentTimeMillis()
        val last = healthWritten[sourceId]
        // A long download would otherwise write this row for every chapter.
        if (last != null && last.first == state && now - last.second < 60_000L) return
        healthWritten[sourceId] = state to now
        runCatching {
            val prev = dao.getById(sourceId)
            // A list that loads doesn't undo what a full try found out.
            if (!tried && success && prev != null && (prev.lastError.orEmpty().startsWith("TRIAL:") || prev.status.startsWith("TRIED"))) return
            dao.upsert(
                SourceHealthEntity(
                    sourceId = sourceId,
                    displayName = displayName ?: prev?.displayName ?: sourceId,
                    status = status,
                    lastLatencyMs = latencyMs,
                    successCount = (prev?.successCount ?: 0) + if (success) 1 else 0,
                    failureCount = (prev?.failureCount ?: 0) + if (success) 0 else 1,
                    lastError = error,
                    lastCheckedAt = now
                )
            )
        }
    }

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        /** What the health table holds when a site waits for its human check. */
        const val HEALTH_SITE_CHECK = "Browser check"
        /** The pause a site asks programs to keep between two requests (its robots.txt), or needs so it doesn't turn them away. */
        private val ASKED_GAPS_MS = mapOf("wanderinginn.com" to 10_000L, "hpmor.com" to 10_000L, "archiveofourown.org" to 5_000L, "gutenberg.org" to 2_000L)
        private const val MAX_WAIT_SEC = 15L
        private const val TURNED_AWAY_MS = 30 * 60_000L
        private const val DEFAULT_ACCEPT = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
        private const val DEFAULT_ACCEPT_LANGUAGE = "en-US,en;q=0.9"
        private val SITE_CHECK_MARKS = listOf("Just a moment", "challenges.cloudflare.com", "cf-browser-verification", "cf_chl_opt")

        @Volatile
        private var appContext: Context? = null

        @Volatile
        private var knownUserAgent: String = ""

        /** The in-app browser's own user agent. A passed site check only counts for that exact one. */
        var runtimeUserAgent: String
            get() = effectiveUserAgent()
            set(value) {
                if (value.isNotBlank()) knownUserAgent = value
            }

        /** Asked for on the first request and not at app start, because it loads the browser engine. */
        fun effectiveUserAgent(): String {
            if (knownUserAgent.isNotBlank()) return knownUserAgent
            val ctx = appContext ?: return USER_AGENT
            synchronized(this) {
                if (knownUserAgent.isBlank()) {
                    knownUserAgent = runCatching { WebSettings.getDefaultUserAgent(ctx) }.getOrNull().orEmpty().ifBlank { USER_AGENT }
                }
            }
            return knownUserAgent
        }

        fun initFromContext(context: Context) {
            appContext = context.applicationContext
        }

        /** Null when the phone can't tell. */
        fun looksOnline(): Boolean? = runCatching {
            val cm = appContext?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrNull()

        private val webViewBackedCookieJar: CookieJar = object : CookieJar {
            private val fallbackMemory = ArrayList<Cookie>()

            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                val saved = runCatching {
                    val cm = CookieManager.getInstance()
                    cookies.forEach { cm.setCookie(url.toString(), it.toString()) }
                }.isSuccess
                if (saved) return
                synchronized(fallbackMemory) {
                    cookies.forEach { c ->
                        fallbackMemory.removeAll { it.name == c.name && it.path == c.path && it.domain == c.domain }
                        fallbackMemory.add(c)
                    }
                }
            }

            override fun loadForRequest(url: HttpUrl): List<Cookie> {
                val raw = runCatching { CookieManager.getInstance().getCookie(url.toString()).orEmpty() }.getOrNull()
                if (raw != null) {
                    return raw.split(';').mapNotNull { pair ->
                        val name = pair.substringBefore('=', "").trim()
                        val value = pair.substringAfter('=', "").trim()
                        if (name.isEmpty()) null
                        else runCatching { Cookie.Builder().name(name).value(value).domain(url.host).build() }.getOrNull()
                    }
                }
                val now = System.currentTimeMillis()
                return synchronized(fallbackMemory) {
                    fallbackMemory.removeAll { it.expiresAt < now }
                    fallbackMemory.filter { it.matches(url) }
                }
            }
        }

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .cookieJar(webViewBackedCookieJar)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .callTimeout(120, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        private fun charsetOf(label: String): Charset? = when (label.trim().lowercase()) {
            // Browsers read these labels as windows-1252, and pages count on it for quotes and dashes.
            "iso-8859-1", "latin1", "us-ascii", "ascii" -> runCatching { Charset.forName("windows-1252") }.getOrNull()
            else -> runCatching { Charset.forName(label.trim()) }.getOrNull()
        }

        fun decodeSmart(bytes: ByteArray, contentType: String?): String {
            if (bytes.isEmpty()) return ""
            if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
                return String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
            }
            if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
                return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE)
            }
            if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
                return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)
            }

            val headerCharset = contentType?.let {
                Regex("charset=([^;\\s]+)", RegexOption.IGNORE_CASE)
                    .find(it)?.groupValues?.getOrNull(1)?.trim('"', '\'')
            }?.let(::charsetOf)
            if (headerCharset != null) {
                return String(bytes, headerCharset)
            }

            val asciiHead = String(bytes, 0, minOf(bytes.size, 2048), StandardCharsets.ISO_8859_1)
            val metaCharset = Regex("charset=[\"']?([a-zA-Z0-9._-]+)", RegexOption.IGNORE_CASE)
                .find(asciiHead)?.groupValues?.getOrNull(1)
                ?: Regex("encoding=[\"']([a-zA-Z0-9._-]+)", RegexOption.IGNORE_CASE)
                    .find(asciiHead)?.groupValues?.getOrNull(1)
            val parsedCharset = metaCharset?.let(::charsetOf)
            if (parsedCharset != null) {
                return String(bytes, parsedCharset)
            }

            val utf8 = String(bytes, StandardCharsets.UTF_8)
            val replacements = utf8.count { it == '\uFFFD' }
            return if (replacements > 3) {
                runCatching { String(bytes, Charset.forName("windows-1252")) }.getOrDefault(utf8)
            } else {
                utf8
            }
        }
    }
}
