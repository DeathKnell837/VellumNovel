package com.deathknell.vellumnovel.data.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.plugins.PluginPictures
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Persistent resized cover cache for Comics and Watch (`filesDir/media/covers`).
 * Reads an in-memory index so [localFile] never touches disk on the main thread during scrolling.
 */
class MediaCoverStore(
    private val dir: File,
    private val scope: CoroutineScope
) {
    private val indexFile = File(dir, "index.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val map = ConcurrentHashMap<String, File>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val writeLock = Mutex()

    init {
        scope.launch(Dispatchers.IO) {
            runCatching {
                if (!indexFile.exists()) return@runCatching
                val entries = json.decodeFromString<Map<String, String>>(indexFile.readText())
                var dirty = false
                entries.forEach { (key, name) ->
                    val file = File(dir, name)
                    if (file.isFile && file.length() > 0L) map[key] = file else dirty = true
                }
                if (dirty) saveIndex()
            }
        }
    }

    /** O(1) memory lookup. Safe to call directly from Compose. */
    fun localFile(itemKey: String): File? = map[itemKey]

    /** Saves a scaled copy of [bitmap] asynchronously if not already stored. */
    fun saveFromBitmap(itemKey: String, bitmap: Bitmap) {
        if (itemKey.isBlank() || map.containsKey(itemKey) || !inFlight.add(itemKey)) return
        // Copy safely on caller if needed before handing to IO; if recycled or empty, skip.
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            inFlight.remove(itemKey)
            return
        }
        val copy = runCatching {
            val soft = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.config == Bitmap.Config.HARDWARE) {
                bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return@runCatching null
            } else {
                bitmap
            }
            val targetW = MAX_WIDTH
            if (soft.width > targetW) {
                val targetH = (soft.height.toFloat() * targetW / soft.width).toInt().coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(soft, targetW, targetH, true)
                if (soft !== bitmap && soft !== scaled && !soft.isRecycled) soft.recycle()
                scaled
            } else if (soft === bitmap) {
                bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: bitmap
            } else {
                soft
            }
        }.getOrNull()
        if (copy == null) {
            inFlight.remove(itemKey)
            return
        }
        scope.launch(Dispatchers.IO) {
            try {
                writeBitmap(itemKey, copy)
            } finally {
                if (copy !== bitmap && !copy.isRecycled) copy.recycle()
                inFlight.remove(itemKey)
            }
        }
    }

    /** Downloads and stores a cover for a saved/in-progress item so it opens fast next time. */
    fun prefetch(item: MediaItem, callFactory: Call.Factory) {
        val url = item.cover
        if (url.isBlank() || url.startsWith("/") || map.containsKey(item.key) || !inFlight.add(item.key)) return
        scope.launch(Dispatchers.IO) {
            try {
                val parsed = url.toHttpUrlOrNull() ?: return@launch
                val req = Request.Builder().url(parsed).apply {
                    header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
                    if (PluginPictures.pluginOf(parsed) == null) {
                        header("User-Agent", coverUserAgent(parsed.host))
                        coverReferer(parsed.host)?.let { header("Referer", it) }
                    }
                }.build()
                val bytes = runCatching {
                    callFactory.newCall(req).execute().use { r ->
                        if (!r.isSuccessful) return@use null
                        r.body?.bytes()
                    }
                }.getOrNull() ?: return@launch
                if (bytes.isEmpty() || bytes.size > MAX_RAW_BYTES) return@launch
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@launch
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= MAX_WIDTH) sample *= 2
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                    ?: return@launch
                try {
                    val scaled = if (bmp.width > MAX_WIDTH) {
                        val h = (bmp.height.toFloat() * MAX_WIDTH / bmp.width).toInt().coerceAtLeast(1)
                        Bitmap.createScaledBitmap(bmp, MAX_WIDTH, h, true)
                    } else bmp
                    try {
                        writeBitmap(item.key, scaled)
                    } finally {
                        if (scaled !== bmp && !scaled.isRecycled) scaled.recycle()
                    }
                } finally {
                    if (!bmp.isRecycled) bmp.recycle()
                }
            } finally {
                inFlight.remove(item.key)
            }
        }
    }

    /** Caps non-saved cached covers so disk usage stays small on the phone. */
    fun prune(keepKeys: Set<String>, maxExtra: Int = 200) {
        scope.launch(Dispatchers.IO) {
            writeLock.withLock {
                val extra = map.entries
                    .filter { it.key !in keepKeys }
                    .sortedByDescending { it.value.lastModified() }
                if (extra.size <= maxExtra) return@withLock
                extra.drop(maxExtra).forEach { (key, file) ->
                    map.remove(key)
                    runCatching { file.delete() }
                }
                writeIndexLocked()
            }
        }
    }

    private suspend fun writeBitmap(itemKey: String, bitmap: Bitmap) {
        if (map.containsKey(itemKey)) return
        val useWebp = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        val ext = if (useWebp) "webp" else "jpg"
        val fileName = "${sha256(itemKey).take(32)}.$ext"
        val target = File(dir, fileName)
        val tmp = File(dir, "$fileName.tmp")
        val ok = runCatching {
            dir.mkdirs()
            FileOutputStream(tmp).use { out ->
                val format = if (useWebp) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.JPEG
                bitmap.compress(format, 82, out)
            }
            tmp.length() > 0L && (tmp.renameTo(target) || (target.delete() && tmp.renameTo(target)))
        }.getOrDefault(false)
        if (!ok) {
            runCatching { tmp.delete() }
            return
        }
        map[itemKey] = target
        saveIndex()
    }

    private suspend fun saveIndex() = writeLock.withLock { writeIndexLocked() }

    private fun writeIndexLocked() {
        runCatching {
            dir.mkdirs()
            val payload = map.entries.associate { (k, f) -> k to f.name }
            val tmp = File(dir, "index.json.tmp")
            tmp.writeText(json.encodeToString(payload))
            if (!tmp.renameTo(indexFile)) {
                indexFile.delete()
                tmp.renameTo(indexFile)
            }
        }
    }

    companion object {
        private const val MAX_WIDTH = 480
        private const val MAX_RAW_BYTES = 8 * 1024 * 1024

        /** Hosts that require an app-identifying User-Agent (e.g., Wikimedia returns 403 for generic okhttp). */
        fun needsAppUserAgent(host: String): Boolean {
            val h = host.lowercase()
            return h.endsWith("wikimedia.org") || h.endsWith("wikipedia.org") ||
                h.endsWith("archive.org") || h.endsWith("peppercarrot.com")
        }

        fun coverUserAgent(host: String): String =
            if (needsAppUserAgent(host)) MEDIA_USER_AGENT else ResilientHttpClient.effectiveUserAgent()

        fun coverReferer(host: String): String? {
            val h = host.lowercase()
            return when {
                h.endsWith("wikimedia.org") || h.endsWith("wikipedia.org") || h.endsWith("archive.org") -> null
                h.endsWith("peppercarrot.com") -> "https://www.peppercarrot.com/"
                else -> "https://$h/"
            }
        }

        /** Drops tracking query params on Wikimedia thumbnails so repeat loads always hit disk cache. */
        fun stableCacheKey(url: String): String {
            val parsed = url.toHttpUrlOrNull() ?: return url
            val host = parsed.host.lowercase()
            if (host.endsWith("wikimedia.org") && parsed.encodedPath.contains("/thumb/")) {
                return parsed.newBuilder().query(null).fragment(null).build().toString()
            }
            return url
        }

        private fun sha256(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
