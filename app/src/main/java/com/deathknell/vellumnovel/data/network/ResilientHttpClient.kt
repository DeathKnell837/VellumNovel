package com.deathknell.vellumnovel.data.network

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebSettings
import com.deathknell.vellumnovel.data.local.SourceHealthDao
import com.deathknell.vellumnovel.data.local.SourceHealthEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Credentials
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.random.Random

class BrowserCheckRequiredException(
    val targetUrl: String,
    val sourceName: String
) : IOException("$sourceName requires a quick browser verification check.")

class ResilientHttpClient(
    private val sourceHealthDao: SourceHealthDao? = null,
    val okHttpClient: OkHttpClient = defaultOkHttpClient()
) {
    suspend fun getString(
        url: String,
        sourceId: String? = null,
        sourceDisplayName: String? = null,
        basicAuthUser: String? = null,
        basicAuthPass: String? = null,
        maxRetries: Int = 2,
        headers: Map<String, String> = emptyMap()
    ): String {
        val bytes = getBytes(
            url = url,
            sourceId = sourceId,
            sourceDisplayName = sourceDisplayName,
            basicAuthUser = basicAuthUser,
            basicAuthPass = basicAuthPass,
            maxRetries = maxRetries,
            headers = headers
        )
        return decodeSmart(bytes.first, bytes.second)
    }

    suspend fun getBytes(
        url: String,
        sourceId: String? = null,
        sourceDisplayName: String? = null,
        basicAuthUser: String? = null,
        basicAuthPass: String? = null,
        maxRetries: Int = 2,
        headers: Map<String, String> = emptyMap()
    ): Pair<ByteArray, String?> = executeWithRetry(
        url = url,
        sourceId = sourceId,
        sourceDisplayName = sourceDisplayName,
        maxRetries = maxRetries,
        buildRequest = {
            Request.Builder()
                .url(url)
                .header("User-Agent", effectiveUserAgent())
                .header("Accept", DEFAULT_ACCEPT)
                .header("Accept-Language", DEFAULT_ACCEPT_LANGUAGE)
                .apply {
                    if (!basicAuthUser.isNullOrBlank()) {
                        header("Authorization", Credentials.basic(basicAuthUser, basicAuthPass.orEmpty()))
                    }
                    headers.forEach { (k, v) -> header(k, v) }
                }
                .build()
        }
    )

    suspend fun postForm(
        url: String,
        formFields: Map<String, String>,
        sourceId: String? = null,
        sourceDisplayName: String? = null,
        maxRetries: Int = 1,
        headers: Map<String, String> = emptyMap()
    ): String {
        val body = FormBody.Builder().apply {
            formFields.forEach { (k, v) -> add(k, v) }
        }.build()
        val bytes = postRaw(url, body, sourceId, sourceDisplayName, maxRetries, headers)
        return decodeSmart(bytes.first, bytes.second)
    }

    suspend fun postJson(
        url: String,
        jsonBody: String,
        sourceId: String? = null,
        sourceDisplayName: String? = null,
        maxRetries: Int = 1,
        headers: Map<String, String> = emptyMap()
    ): String {
        val body = jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType())
        val bytes = postRaw(url, body, sourceId, sourceDisplayName, maxRetries, headers)
        return decodeSmart(bytes.first, bytes.second)
    }

    private suspend fun postRaw(
        url: String,
        body: RequestBody,
        sourceId: String?,
        sourceDisplayName: String?,
        maxRetries: Int,
        headers: Map<String, String>
    ): Pair<ByteArray, String?> = executeWithRetry(
        url = url,
        sourceId = sourceId,
        sourceDisplayName = sourceDisplayName,
        maxRetries = maxRetries,
        buildRequest = {
            Request.Builder()
                .url(url)
                .post(body)
                .header("User-Agent", effectiveUserAgent())
                .header("Accept", DEFAULT_ACCEPT)
                .header("Accept-Language", DEFAULT_ACCEPT_LANGUAGE)
                .apply { headers.forEach { (k, v) -> header(k, v) } }
                .build()
        }
    )

    private suspend fun executeWithRetry(
        url: String,
        sourceId: String?,
        sourceDisplayName: String?,
        maxRetries: Int,
        buildRequest: () -> Request
    ): Pair<ByteArray, String?> = withContext(Dispatchers.IO) {
        var attempt = 0
        var lastException: Exception? = null
        val startMs = System.currentTimeMillis()

        while (attempt <= maxRetries) {
            try {
                okHttpClient.newCall(buildRequest()).execute().use { response ->
                    val code = response.code
                    if (code in 200..299) {
                        val contentType = response.header("Content-Type")
                        val bodyBytes = response.body?.bytes() ?: ByteArray(0)
                        val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                        recordHealth(sourceId, sourceDisplayName, success = true, latencyMs = latency, error = null)
                        return@withContext bodyBytes to contentType
                    }

                    // Detect browser verification challenge immediately without retrying
                    if (code == 403 || code == 503) {
                        val cfMitigated = response.header("cf-mitigated") != null
                        val bodyHead = runCatching {
                            val raw = response.body?.bytes() ?: ByteArray(0)
                            String(raw, 0, minOf(raw.size, 4096), StandardCharsets.UTF_8)
                        }.getOrDefault("")
                        if (isCloudflareChallenge(cfMitigated, bodyHead)) {
                            val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                            recordHealth(sourceId, sourceDisplayName, success = false, latencyMs = latency, error = "Browser check")
                            throw BrowserCheckRequiredException(url, sourceDisplayName ?: sourceId ?: "Source")
                        }
                    }

                    val retryable = code == 429 || code in 500..599
                    val err = IOException("HTTP $code for $url")
                    if (!retryable || attempt == maxRetries) {
                        val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                        recordHealth(sourceId, sourceDisplayName, success = false, latencyMs = latency, error = "HTTP $code")
                        throw err
                    }
                    lastException = err
                }
            } catch (b: BrowserCheckRequiredException) {
                throw b
            } catch (e: IOException) {
                lastException = e
                if (attempt == maxRetries) {
                    val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                    recordHealth(sourceId, sourceDisplayName, success = false, latencyMs = latency, error = e.message ?: "Network error")
                    throw e
                }
            }
            val backoffMs = (350L shl attempt) + Random.nextLong(50L, 250L)
            delay(backoffMs)
            attempt++
        }
        throw lastException ?: IOException("Failed to fetch $url")
    }

    suspend fun headOk(url: String, sourceId: String? = null, sourceDisplayName: String? = null): Pair<Boolean, Long> =
        withContext(Dispatchers.IO) {
            val start = System.currentTimeMillis()
            try {
                val headReq = Request.Builder()
                    .url(url)
                    .head()
                    .header("User-Agent", effectiveUserAgent())
                    .header("Accept", DEFAULT_ACCEPT)
                    .header("Accept-Language", DEFAULT_ACCEPT_LANGUAGE)
                    .build()
                var code: Int
                var ok: Boolean
                var cfChallenge = false
                okHttpClient.newCall(headReq).execute().use { response ->
                    code = response.code
                    ok = response.isSuccessful || code in 300..399
                    if (code == 403 || code == 503) {
                        cfChallenge = response.header("cf-mitigated") != null
                    }
                }
                // Many Cloudflare / XenForo hosts reject HEAD (403/405) while allowing GET
                if (code == 403 || code == 405) {
                    val getReq = Request.Builder()
                        .url(url)
                        .get()
                        .header("User-Agent", effectiveUserAgent())
                        .header("Accept", DEFAULT_ACCEPT)
                        .header("Accept-Language", DEFAULT_ACCEPT_LANGUAGE)
                        .build()
                    okHttpClient.newCall(getReq).execute().use { response ->
                        code = response.code
                        ok = response.isSuccessful || code in 300..399
                        if (code == 403 || code == 503) {
                            val cfHeader = response.header("cf-mitigated") != null
                            val headText = runCatching {
                                val buf = ByteArray(4096)
                                val stream = response.body?.byteStream()
                                val read = stream?.read(buf) ?: 0
                                if (read > 0) String(buf, 0, read, StandardCharsets.UTF_8) else ""
                            }.getOrDefault("")
                            cfChallenge = isCloudflareChallenge(cfHeader, headText)
                        }
                    }
                }
                val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                val errorLabel = when {
                    ok -> null
                    cfChallenge -> "Browser check"
                    else -> "HTTP $code"
                }
                recordHealth(sourceId, sourceDisplayName, ok, latency, errorLabel)
                ok to latency
            } catch (e: Exception) {
                val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                recordHealth(sourceId, sourceDisplayName, false, latency, e.message ?: "Unreachable")
                false to latency
            }
        }

    private fun isCloudflareChallenge(cfMitigated: Boolean, bodyHead: String): Boolean =
        cfMitigated ||
            bodyHead.contains("Just a moment", ignoreCase = true) ||
            bodyHead.contains("challenges.cloudflare.com", ignoreCase = true) ||
            bodyHead.contains("cf-browser-verification", ignoreCase = true)

    private suspend fun recordHealth(
        sourceId: String?,
        displayName: String?,
        success: Boolean,
        latencyMs: Long,
        error: String?
    ) {
        val dao = sourceHealthDao ?: return
        if (sourceId == null) return
        runCatching {
            val prev = dao.getById(sourceId)
            val newSuccess = (prev?.successCount ?: 0) + if (success) 1 else 0
            val newFail = (prev?.failureCount ?: 0) + if (success) 0 else 1
            val status = when {
                !success -> "DEGRADED"
                latencyMs > 2800L -> "SLOW"
                else -> "HEALTHY"
            }
            dao.upsert(
                SourceHealthEntity(
                    sourceId = sourceId,
                    displayName = displayName ?: prev?.displayName ?: sourceId,
                    status = status,
                    lastLatencyMs = latencyMs,
                    successCount = newSuccess,
                    failureCount = newFail,
                    lastError = error,
                    lastCheckedAt = System.currentTimeMillis()
                )
            )
        }
    }

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        private const val DEFAULT_ACCEPT =
            "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
        private const val DEFAULT_ACCEPT_LANGUAGE = "en-US,en;q=0.9"

        @Volatile
        var runtimeUserAgent: String = USER_AGENT

        fun effectiveUserAgent(): String = runtimeUserAgent.ifBlank { USER_AGENT }

        fun initFromContext(context: Context) {
            runCatching {
                val ua = WebSettings.getDefaultUserAgent(context)
                if (!ua.isNullOrBlank()) {
                    runtimeUserAgent = ua
                }
            }
        }

        private val webViewBackedCookieJar: CookieJar = object : CookieJar {
            private val fallbackMemory = ConcurrentHashMap<String, MutableList<Cookie>>()

            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                val savedViaAndroid = runCatching {
                    val cm = CookieManager.getInstance()
                    cookies.forEach { cookie ->
                        cm.setCookie(url.toString(), cookie.toString())
                    }
                    true
                }.getOrDefault(false)
                if (!savedViaAndroid) {
                    val bucket = fallbackMemory.getOrPut(url.host) { mutableListOf() }
                    synchronized(bucket) {
                        cookies.forEach { c ->
                            bucket.removeAll { it.name == c.name && it.path == c.path }
                            bucket.add(c)
                        }
                    }
                }
            }

            override fun loadForRequest(url: HttpUrl): List<Cookie> {
                val fromAndroid = runCatching {
                    val raw = CookieManager.getInstance().getCookie(url.toString()).orEmpty()
                    if (raw.isBlank()) emptyList()
                    else raw.split(';').mapNotNull { pair ->
                        val trimmed = pair.trim()
                        val eq = trimmed.indexOf('=')
                        if (eq <= 0) null
                        else {
                            val name = trimmed.substring(0, eq).trim()
                            val value = trimmed.substring(eq + 1).trim()
                            Cookie.Builder().name(name).value(value).domain(url.host).build()
                        }
                    }
                }.getOrNull()
                if (!fromAndroid.isNullOrEmpty()) return fromAndroid
                val bucket = fallbackMemory[url.host] ?: return emptyList()
                return synchronized(bucket) { bucket.toList() }
            }
        }

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .cookieJar(webViewBackedCookieJar)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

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
            }?.let { runCatching { Charset.forName(it) }.getOrNull() }
            if (headerCharset != null) {
                return String(bytes, headerCharset)
            }

            val asciiHead = String(bytes, 0, minOf(bytes.size, 1024), StandardCharsets.ISO_8859_1)
            val metaCharset = Regex("charset=[\"']?([a-zA-Z0-9._-]+)", RegexOption.IGNORE_CASE)
                .find(asciiHead)?.groupValues?.getOrNull(1)
                ?: Regex("encoding=[\"']([a-zA-Z0-9._-]+)", RegexOption.IGNORE_CASE)
                    .find(asciiHead)?.groupValues?.getOrNull(1)
            val parsedCharset = metaCharset?.let { runCatching { Charset.forName(it) }.getOrNull() }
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
