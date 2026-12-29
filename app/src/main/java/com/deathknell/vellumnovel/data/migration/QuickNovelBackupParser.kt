package com.deathknell.vellumnovel.data.migration

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.util.Base64

enum class DetectedFileKind {
    QUICKNOVEL_BACKUP,
    VELLUM_BACKUP,
    PLAIN_BOOK
}

data class QuickNovelCategory(
    val id: Int,
    val name: String,
    val isSystem: Boolean
)

data class QuickNovelEntry(
    val qnId: Int,
    val title: String,
    val author: String,
    val apiName: String,
    val sourceUrl: String,
    val coverUrl: String?,
    val synopsis: String,
    val tags: List<String>,
    val rating5: Float,
    val totalChapters: Int,
    val downloadedCount: Int,
    val readTypeId: Int, // 1=Plan, 2=Dropped, 3=Completed, 4=OnHold, 5=Reading, 11+=Custom
    val lastReadChapterIndex: Int,
    val lastChapterTitle: String?,
    val lastReadAtMs: Long,
    val readChapterIndices: Set<Int>,
    val userNote: String,
    val wordReplacements: Map<String, String>,
    val localFilePath: String? = null
)

data class ParsedQuickNovelBackup(
    val flavor: String, // "QuickNovel", "QuickNovel 3.9+", "NeoQN"
    val categories: List<QuickNovelCategory>,
    val novels: List<QuickNovelEntry>
)

/**
 * Verified parser for LagradOst/QuickNovel (legacy & v3.9.x QN_Backup_*.txt)
 * and Shadyteal2/QuickNovel-Enhanced (neoQN_Backup_*.json).
 */
object QuickNovelBackupParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private const val RESERVED_CHARS = "|\\?*<\":>+[]/'"

    private val SYSTEM_CATEGORIES = listOf(
        QuickNovelCategory(5, "Reading", true),
        QuickNovelCategory(1, "Plan to Read", true),
        QuickNovelCategory(3, "Completed", true),
        QuickNovelCategory(4, "On Hold", true),
        QuickNovelCategory(2, "Dropped", true)
    )

    fun detectFileKind(headText: String): DetectedFileKind {
        val trimmed = headText.trimStart('\uFEFF').trimStart()
        if (!trimmed.startsWith("{")) return DetectedFileKind.PLAIN_BOOK
        return when {
            trimmed.contains("\"datastore\"") && (
                trimmed.contains("\"_String\"") ||
                    trimmed.contains("\"_Int\"") ||
                    trimmed.contains("\"_Bool\"") ||
                    trimmed.contains("\"_Long\"") ||
                    trimmed.contains("\"_Float\"")
                ) -> DetectedFileKind.QUICKNOVEL_BACKUP
            trimmed.contains("\"novels\"") && trimmed.contains("\"version\"") ->
                DetectedFileKind.VELLUM_BACKUP
            trimmed.contains("\"novels\"") && trimmed.contains("\"bookmarkType\"") ->
                DetectedFileKind.QUICKNOVEL_BACKUP
            else -> DetectedFileKind.PLAIN_BOOK
        }
    }

    fun sanitizeFilename(name: String): String {
        var temp = name
        for (c in RESERVED_CHARS) temp = temp.replace(c, ' ')
        return temp.replace(Regex("\\s+"), " ").trim()
    }

    fun normalizeRating(raw: Int?): Float = when {
        raw == null || raw <= 0 -> 0f
        raw <= 5 -> raw.toFloat()
        raw <= 10 -> raw / 2f
        raw <= 100 -> (raw / 20f).coerceIn(0f, 5f)
        else -> (raw / 200f).coerceIn(0f, 5f)
    }

    fun parse(rawJson: String): ParsedQuickNovelBackup {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val dsStrings = root["datastore"]?.jsonObject?.get("_String")?.let { it as? JsonObject }?.entries
            ?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.content?.let { k to it } }
            ?.toMap() ?: emptyMap()
        val neoNovelsArray = root["novels"] as? JsonArray

        val flavor = when {
            neoNovelsArray != null || dsStrings.containsKey("BOOKMARK_ROOM_MIGRATION_DONE") ||
                dsStrings.containsKey("download_settings/CUSTOM_CATEGORIES") -> "NeoQN"
            dsStrings.keys.any { it.startsWith("reader_epub_visual_position/") || it.startsWith("reader_epub_read_biset/") } ->
                "QuickNovel 3.9+"
            else -> "QuickNovel"
        }

        // Categories (5 system + NeoQN triple-encoded custom categories)
        val categoriesById = linkedMapOf<Int, QuickNovelCategory>()
        SYSTEM_CATEGORIES.forEach { categoriesById[it.id] = it }
        dsStrings["download_settings/CUSTOM_CATEGORIES"]?.let { raw ->
            parseUnwrappedJsonElement(raw, maxDepth = 3)?.let { it as? JsonArray }?.forEach { el ->
                val obj = el as? JsonObject ?: return@forEach
                val id = (obj["id"] as? JsonPrimitive)?.intOrNull ?: return@forEach
                val name = obj["name"]?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotEmpty() } ?: return@forEach
                if (!categoriesById.containsKey(id)) {
                    categoriesById[id] = QuickNovelCategory(id, name, isSystem = false)
                }
            }
        }

        // Pre-index read timestamps keyed by raw title (handles "/" inside titles via lastIndexOf!)
        val readIndicesByTitle = mutableMapOf<String, MutableSet<Int>>()
        val lastReadMsByTitle = mutableMapOf<String, Long>()
        for ((key, rawVal) in dsStrings) {
            if (key.startsWith("reader_epub_position_read/")) {
                val rest = key.removePrefix("reader_epub_position_read/")
                val slash = rest.lastIndexOf('/')
                if (slash > 0) {
                    val title = rest.substring(0, slash)
                    val chIdx = rest.substring(slash + 1).toIntOrNull()
                    val ts = parseUnwrappedLong(rawVal) ?: 0L
                    if (chIdx != null && chIdx >= 0) {
                        readIndicesByTitle.getOrPut(title) { mutableSetOf() }.add(chIdx)
                    }
                    if (ts > (lastReadMsByTitle[title] ?: 0L)) {
                        lastReadMsByTitle[title] = ts
                    }
                }
            }
        }

        data class MutableNovel(
            val qnId: Int,
            var title: String = "",
            var author: String = "",
            var apiName: String = "QuickNovel",
            var sourceUrl: String = "",
            var coverUrl: String? = null,
            var synopsis: String = "",
            var tags: MutableList<String> = mutableListOf(),
            var rating5: Float = 0f,
            var totalChapters: Int = 0,
            var downloadedCount: Int = 0,
            var readTypeId: Int = 0,
            var cachedTimeMs: Long = 0L,
            /** The other app never said which shelf, it only had the book downloaded. */
            var shelfGuessed: Boolean = false,
            var localFilePath: String? = null
        )

        val byId = linkedMapOf<Int, MutableNovel>()

        // Step 1: SharedPrefs bookmarked states (result_bookmarked_state/<id> with trailing slash!)
        for ((key, rawVal) in dsStrings) {
            if (key.startsWith("result_bookmarked_state/")) {
                val id = key.removePrefix("result_bookmarked_state/").toIntOrNull() ?: continue
                val stateId = parseUnwrappedInt(rawVal) ?: 0
                if (stateId <= 0) continue
                val item = byId.getOrPut(id) { MutableNovel(id) }
                item.readTypeId = stateId
            }
        }

        // Step 2: SharedPrefs ResultCached metadata (result_bookmarked/<id>)
        for ((key, rawVal) in dsStrings) {
            if (key.startsWith("result_bookmarked/")) {
                val id = key.removePrefix("result_bookmarked/").toIntOrNull() ?: continue
                val obj = parseUnwrappedJsonElement(rawVal)?.let { it as? JsonObject } ?: continue
                val item = byId.getOrPut(id) { MutableNovel(id) }
                item.title = obj.text("name").ifBlank { item.title }
                item.author = obj.text("author").ifBlank { item.author }
                item.apiName = obj.text("apiName").ifBlank { item.apiName }
                item.sourceUrl = obj.text("source").ifBlank { item.sourceUrl }
                item.coverUrl = obj.text("poster").takeIf { it.isNotBlank() } ?: item.coverUrl
                item.synopsis = obj.text("synopsis").ifBlank { item.synopsis }
                val ratingRaw = (obj["rating"] as? JsonPrimitive)?.intOrNull
                if (ratingRaw != null && ratingRaw > 0) item.rating5 = normalizeRating(ratingRaw)
                val total = (obj["totalChapters"] as? JsonPrimitive)?.intOrNull ?: 0
                if (total > item.totalChapters) item.totalChapters = total
                val cachedMs = (obj["cachedTime"] as? JsonPrimitive)?.longOrNull ?: 0L
                if (cachedMs > item.cachedTimeMs) item.cachedTimeMs = cachedMs
                (obj["tags"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }?.let {
                    if (it.isNotEmpty()) item.tags = it.toMutableList()
                }
                if (item.readTypeId == 0) item.readTypeId = 1 // Default Plan to Read if bookmark exists without state
            }
        }

        // Step 3: DownloadData enrichment (standard QuickNovel downloads_data/<id>)
        for ((key, rawVal) in dsStrings) {
            if (key.startsWith("downloads_data/")) {
                val id = key.removePrefix("downloads_data/").toIntOrNull() ?: continue
                val obj = parseUnwrappedJsonElement(rawVal)?.let { it as? JsonObject } ?: continue
                val item = byId.getOrPut(id) { MutableNovel(id) }
                if (item.title.isBlank()) item.title = obj.text("name")
                if (item.author.isBlank()) item.author = obj.text("author")
                if (item.apiName == "QuickNovel") item.apiName = obj.text("apiName").ifBlank { "QuickNovel" }
                if (item.sourceUrl.isBlank()) item.sourceUrl = obj.text("source")
                if (item.coverUrl.isNullOrBlank()) item.coverUrl = obj.text("posterUrl").takeIf { it.isNotBlank() }
                if (item.synopsis.isBlank()) item.synopsis = obj.text("synopsis")
                if (item.rating5 == 0f) item.rating5 = normalizeRating((obj["rating"] as? JsonPrimitive)?.intOrNull)
                if (item.tags.isEmpty()) {
                    (obj["tags"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }?.let {
                        item.tags.addAll(it)
                    }
                }
                val lastDl = (obj["lastDownloaded"] as? JsonPrimitive)?.longOrNull ?: 0L
                val lastUp = (obj["lastUpdated"] as? JsonPrimitive)?.longOrNull ?: 0L
                item.cachedTimeMs = maxOf(item.cachedTimeMs, lastDl, lastUp)
                if (item.readTypeId == 0) {
                    item.readTypeId = 5
                    item.shelfGuessed = true
                }
            } else if (key.startsWith("downloads_total/")) {
                val id = key.removePrefix("downloads_total/").toIntOrNull() ?: continue
                val total = parseUnwrappedInt(rawVal) ?: 0
                byId[id]?.let { if (total > it.totalChapters) it.totalChapters = total }
            } else if (key.startsWith("downloads_size/")) {
                val id = key.removePrefix("downloads_size/").toIntOrNull() ?: continue
                val dl = parseUnwrappedInt(rawVal) ?: 0
                byId[id]?.let { if (dl > it.downloadedCount) it.downloadedCount = dl }
            } else if (key.startsWith("downloads_epub_last_access/")) {
                val id = key.removePrefix("downloads_epub_last_access/").toIntOrNull() ?: continue
                val ts = parseUnwrappedLong(rawVal) ?: 0L
                byId[id]?.let { if (ts > it.cachedTimeMs) it.cachedTimeMs = ts }
            }
        }

        // Step 4: NeoQN authoritative Room DB "novels" array
        neoNovelsArray?.forEach { el ->
            val obj = el as? JsonObject ?: return@forEach
            val bookmarkType = (obj["bookmarkType"] as? JsonPrimitive)?.intOrNull ?: 0
            if (bookmarkType <= 0) return@forEach
            val id = (obj["id"] as? JsonPrimitive)?.intOrNull ?: return@forEach
            val item = byId.getOrPut(id) { MutableNovel(id) }
            item.readTypeId = bookmarkType
            obj.text("name").takeIf { it.isNotBlank() }?.let { item.title = it }
            obj.text("author").takeIf { it.isNotBlank() }?.let { item.author = it }
            obj.text("apiName").takeIf { it.isNotBlank() }?.let { item.apiName = it }
            obj.text("source").takeIf { it.isNotBlank() }?.let { item.sourceUrl = it }
            obj.text("posterUrl").takeIf { it.isNotBlank() }?.let { item.coverUrl = it }
            obj.text("synopsis").takeIf { it.isNotBlank() }?.let { item.synopsis = it }
            obj.text("filePath").takeIf { it.isNotBlank() }?.let { item.localFilePath = it }
            val ratingRaw = (obj["rating"] as? JsonPrimitive)?.intOrNull
            if (ratingRaw != null && ratingRaw > 0) item.rating5 = normalizeRating(ratingRaw)
            val dlTotal = (obj["downloadTotal"] as? JsonPrimitive)?.intOrNull ?: 0
            if (dlTotal > item.totalChapters) item.totalChapters = dlTotal
            val dlProg = (obj["downloadProgress"] as? JsonPrimitive)?.longOrNull?.toInt() ?: 0
            if (dlProg > item.downloadedCount) item.downloadedCount = dlProg
            (obj["tags"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }?.let {
                if (it.isNotEmpty()) item.tags = it.toMutableList()
            }
            val lastDl = (obj["lastDownloaded"] as? JsonPrimitive)?.longOrNull ?: 0L
            if (lastDl > item.cachedTimeMs) item.cachedTimeMs = lastDl
        }

        // Step 5: Assemble final entries with reading progress, BitSet read chapters, notes & replace rules
        val entries = byId.values.filter { it.title.isNotBlank() }.map { n ->
            val readSet = mutableSetOf<Int>()
            // Decode QuickNovel 3.9.x reader_epub_read_biset (upstream spelling without 't')
            dsStrings["reader_epub_read_biset/${n.qnId}"]?.let(::parseUnwrappedString)?.let { b64 ->
                readSet.addAll(decodeBitSetBase64(b64))
            }
            readIndicesByTitle[n.title]?.let { readSet.addAll(it) }

            val offset = dsStrings["downloads_offset/${n.qnId}"]?.let(::parseUnwrappedInt) ?: 0
            val visualPos = dsStrings["reader_epub_visual_position/${n.qnId}"]?.let(::parseUnwrappedInt)
            val titlePos = dsStrings["reader_epub_position/${n.title}"]?.let(::parseUnwrappedInt)
            val maxRead = readSet.maxOrNull()
            val lastReadChapterIndex = when {
                visualPos != null && visualPos > 0 -> visualPos
                titlePos != null && (titlePos + offset) > 0 -> titlePos + offset
                maxRead != null && maxRead > 0 -> maxRead
                else -> (visualPos ?: titlePos?.let { it + offset } ?: 0)
            }.coerceAtLeast(0)
            val lastChapterTitle = dsStrings["reader_epub_position_chapter/${n.title}"]?.let(::parseUnwrappedString)

            val lastReadAtMs = maxOf(lastReadMsByTitle[n.title] ?: 0L, if (lastReadChapterIndex > 0 || readSet.isNotEmpty()) n.cachedTimeMs else 0L)

            val userNote = dsStrings["RESULT_USER_NOTE/${n.qnId}"]?.let { raw ->
                parseUnwrappedJsonElement(raw)?.let { it as? JsonObject }?.get("note")?.jsonPrimitive?.content.orEmpty()
            }.orEmpty()

            val replacements = dsStrings["novel_replacements/${n.qnId}"]?.let { raw ->
                parseUnwrappedJsonElement(raw)?.let { it as? JsonObject }?.entries
                    ?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.content?.let { k to it } }
                    ?.toMap()
            } ?: emptyMap()

            QuickNovelEntry(
                qnId = n.qnId,
                title = n.title.trim(),
                author = n.author.trim().ifBlank { "Unknown Author" },
                apiName = n.apiName,
                sourceUrl = n.sourceUrl,
                coverUrl = n.coverUrl,
                synopsis = n.synopsis.trim(),
                tags = n.tags.distinct().take(8),
                rating5 = n.rating5,
                totalChapters = maxOf(n.totalChapters, n.downloadedCount, lastReadChapterIndex + 1),
                downloadedCount = n.downloadedCount,
                readTypeId = when {
                    n.readTypeId <= 0 -> 1
                    n.shelfGuessed && lastReadChapterIndex == 0 && readSet.isEmpty() -> 1
                    else -> n.readTypeId
                },
                lastReadChapterIndex = lastReadChapterIndex,
                lastChapterTitle = lastChapterTitle,
                lastReadAtMs = lastReadAtMs,
                readChapterIndices = readSet,
                userNote = userNote,
                wordReplacements = replacements,
                localFilePath = n.localFilePath
            )
        }

        return ParsedQuickNovelBackup(
            flavor = flavor,
            categories = categoriesById.values.toList(),
            novels = entries
        )
    }

    /** JSON null counts as empty. Reading it as text would give the word "null". */
    private fun JsonObject.text(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    fun decodeBitSetBase64(base64: String): Set<Int> {
        return runCatching {
            // MimeDecoder handles embedded \n/\r inserted by Android Base64.DEFAULT every 76 chars (>456 chapters!)
            val bytes = Base64.getMimeDecoder().decode(base64.trim())
            val out = mutableSetOf<Int>()
            for (byteIdx in bytes.indices) {
                val b = bytes[byteIdx].toInt() and 0xFF
                for (bit in 0..7) {
                    if ((b and (1 shl bit)) != 0) {
                        out.add(byteIdx * 8 + bit)
                    }
                }
            }
            out
        }.getOrDefault(emptySet())
    }

    private fun parseUnwrappedJsonElement(raw: String, maxDepth: Int = 2): JsonElement? {
        var current: String = raw.trim()
        var depth = 0
        while (depth < maxDepth) {
            val parsed = runCatching { json.parseToJsonElement(current) }.getOrNull() ?: return null
            if (parsed is JsonPrimitive && parsed.isString) {
                val inner = parsed.content.trim()
                if (inner.startsWith("{") || inner.startsWith("[")) {
                    current = inner
                    depth++
                    continue
                }
            }
            return parsed
        }
        return runCatching { json.parseToJsonElement(current) }.getOrNull()
    }

    private fun parseUnwrappedInt(raw: String): Int? =
        raw.trim().trim('"').toIntOrNull()
            ?: runCatching { json.parseToJsonElement(raw).jsonPrimitive.intOrNull }.getOrNull()

    private fun parseUnwrappedLong(raw: String): Long? =
        raw.trim().trim('"').toLongOrNull()
            ?: runCatching { json.parseToJsonElement(raw).jsonPrimitive.longOrNull }.getOrNull()

    private fun parseUnwrappedString(raw: String): String? = runCatching {
        val el = json.parseToJsonElement(raw)
        if (el is JsonPrimitive) el.content else raw.trim('"')
    }.getOrDefault(raw.trim('"')).takeIf { it.isNotBlank() }
}
