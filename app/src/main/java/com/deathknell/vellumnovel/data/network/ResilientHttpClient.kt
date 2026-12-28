package com.deathknell.vellumnovel.data.network

import com.deathknell.vellumnovel.data.local.SourceHealthDao
import com.deathknell.vellumnovel.data.local.SourceHealthEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import kotlin.random.Random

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
    ): Pair<ByteArray, String?> = withContext(Dispatchers.IO) {
        var attempt = 0
        var lastException: Exception? = null
        val startMs = System.currentTimeMillis()

        while (attempt <= maxRetries) {
            try {
                val requestBuilder = Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "*/*")
                if (!basicAuthUser.isNullOrBlank()) {
                    requestBuilder.header("Authorization", Credentials.basic(basicAuthUser, basicAuthPass.orEmpty()))
                }
                headers.forEach { (k, v) -> requestBuilder.header(k, v) }

                okHttpClient.newCall(requestBuilder.build()).execute().use { response ->
                    val code = response.code
                    if (code in 200..299) {
                        val contentType = response.header("Content-Type")
                        val bodyBytes = response.body?.bytes() ?: ByteArray(0)
                        val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                        recordHealth(sourceId, sourceDisplayName, success = true, latencyMs = latency, error = null)
                        return@withContext bodyBytes to contentType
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
                val request = Request.Builder()
                    .url(url)
                    .head()
                    .header("User-Agent", USER_AGENT)
                    .build()
                okHttpClient.newCall(request).execute().use { response ->
                    val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                    val ok = response.isSuccessful || response.code in 300..399
                    recordHealth(sourceId, sourceDisplayName, ok, latency, if (ok) null else "HTTP ${response.code}")
                    ok to latency
                }
            } catch (e: Exception) {
                val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                recordHealth(sourceId, sourceDisplayName, false, latency, e.message ?: "Unreachable")
                false to latency
            }
        }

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
        const val USER_AGENT = "VellumNovel/1.0 (Android; Open-Source Public Domain Reader)"

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        fun decodeSmart(bytes: ByteArray, contentType: String?): String {
            if (bytes.isEmpty()) return ""
            // Detect UTF-8 / UTF-16 BOM
            if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
                return String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
            }
            if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
                return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE)
            }
            if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
                return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)
            }

            // Try HTTP Content-Type charset
            val headerCharset = contentType?.let {
                Regex("charset=([^;\\s]+)", RegexOption.IGNORE_CASE)
                    .find(it)?.groupValues?.getOrNull(1)?.trim('"', '\'')
            }?.let { runCatching { Charset.forName(it) }.getOrNull() }
            if (headerCharset != null) {
                return String(bytes, headerCharset)
            }

            // Peek HTML/XML meta charset in first 1KB
            val asciiHead = String(bytes, 0, minOf(bytes.size, 1024), StandardCharsets.ISO_8859_1)
            val metaCharset = Regex("charset=[\"']?([a-zA-Z0-9._-]+)", RegexOption.IGNORE_CASE)
                .find(asciiHead)?.groupValues?.getOrNull(1)
                ?: Regex("encoding=[\"']([a-zA-Z0-9._-]+)", RegexOption.IGNORE_CASE)
                    .find(asciiHead)?.groupValues?.getOrNull(1)
            val parsedCharset = metaCharset?.let { runCatching { Charset.forName(it) }.getOrNull() }
            if (parsedCharset != null) {
                return String(bytes, parsedCharset)
            }

            // Default to UTF-8, falling back to Windows-1252 if replacement chars appear heavily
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
