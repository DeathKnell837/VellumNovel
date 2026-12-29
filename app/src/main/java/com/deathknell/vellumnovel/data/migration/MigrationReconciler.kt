package com.deathknell.vellumnovel.data.migration

import androidx.room.withTransaction
import com.deathknell.vellumnovel.data.local.CategoryEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase

data class ReconciliationResult(
    val mergedLocalCount: Int,
    val createdTrackedCount: Int,
    val rulesImported: Int,
    val categoriesCreated: Int
)

object MigrationReconciler {

    private val BRACKET_TAG_REGEX = Regex("\\[[^\\]]*]")
    private val PAREN_TAG_REGEX = Regex("\\((?:complete|completed|epub|v\\d+|vol\\.?\\s*\\d+|ch\\.?\\s*[\\d-]+|quicknovel)\\)", RegexOption.IGNORE_CASE)
    private val NON_LETTER_DIGIT_REGEX = Regex("[^\\p{L}\\p{N}\\s]")
    private val LEADING_ARTICLE_REGEX = Regex("^(the|a|an)\\s+")
    private val WHITESPACE_REGEX = Regex("\\s+")

    suspend fun reconcileBackup(db: VellumDatabase, backup: ParsedQuickNovelBackup): ReconciliationResult {
        var categoriesCreated = 0
        var mergedCount = 0
        var trackedCount = 0
        val newRules = mutableListOf<ReplaceRuleEntity>()

        val existingCats = db.categoryDao().getAllOnce().toMutableList()
        val qnCatToRoomId = mutableMapOf<Int, Long>()
        val qnCatNames = backup.categories.associate { it.id to it.name }
        for (qCat in backup.categories) {
            val match = existingCats.firstOrNull { it.name.equals(qCat.name, ignoreCase = true) }
                ?: existingCats.firstOrNull { it.name.replace('-', ' ').equals(qCat.name.replace('-', ' '), ignoreCase = true) }
            if (match != null) {
                qnCatToRoomId[qCat.id] = match.id
            } else {
                val newId = db.categoryDao().insert(
                    CategoryEntity(name = qCat.name, sortOrder = existingCats.size + 1, isSystem = qCat.isSystem)
                )
                existingCats.add(CategoryEntity(id = newId, name = qCat.name, sortOrder = existingCats.size + 1, isSystem = qCat.isSystem))
                qnCatToRoomId[qCat.id] = newId
                categoriesCreated++
            }
        }

        val allNovels = db.novelDao().getAllOnce().toMutableList()
        val statusLabelForType: (Int) -> String = { readTypeId ->
            when (readTypeId) {
                5 -> "Reading"
                1 -> "Plan to Read"
                3 -> "Completed"
                4 -> "On Hold"
                2 -> "Dropped"
                else -> qnCatNames[readTypeId]?.takeIf { it.isNotBlank() } ?: "Reading"
            }
        }

        val existingRules = db.replaceRuleDao().getAllOnce()
        val existingRuleKeys = existingRules.map { "${it.novelId}|${it.pattern}|${it.replacement}" }.toMutableSet()

        for (entry in backup.novels) {
            val targetCatId = qnCatToRoomId[entry.readTypeId] ?: 1L
            val bestMatch = findBestNovelMatch(entry, allNovels)

            val novelId: String
            if (bestMatch != null) {
                novelId = bestMatch.id
                // Lightweight projection: avoids loading megabytes of chapter content blobs!
                val chapters = db.chapterDao().getChapterTitlesOnce(novelId)
                val alignedIdx = when {
                    chapters.isEmpty() -> entry.lastReadChapterIndex
                    !entry.lastChapterTitle.isNullOrBlank() -> {
                        val targetNorm = normalizeTitle(entry.lastChapterTitle)
                        val exact = chapters.firstOrNull { targetNorm.isNotEmpty() && normalizeTitle(it.title) == targetNorm }?.chapterIndex
                        val substr = if (exact == null && targetNorm.length >= 4) {
                            chapters.firstOrNull { ch ->
                                val cNorm = normalizeTitle(ch.title)
                                cNorm.length >= 4 && (cNorm == targetNorm || cNorm.startsWith("$targetNorm ") || targetNorm.startsWith("$cNorm "))
                            }?.chapterIndex
                        } else null
                        exact ?: substr ?: entry.lastReadChapterIndex.coerceIn(0, chapters.lastIndex)
                    }
                    else -> entry.lastReadChapterIndex.coerceIn(0, chapters.lastIndex)
                }

                val merged = bestMatch.copy(
                    author = if (bestMatch.author.isBlank() || bestMatch.author == "Unknown Author" || bestMatch.author == "Local Import") entry.author else bestMatch.author,
                    synopsis = if (entry.synopsis.length > bestMatch.synopsis.length) entry.synopsis else bestMatch.synopsis,
                    coverUrl = bestMatch.coverUrl?.takeIf { it.isNotBlank() } ?: entry.coverUrl,
                    tagsCsv = (bestMatch.tags + entry.tags + listOf("QuickNovel")).distinct().take(10).joinToString(","),
                    categoryId = targetCatId,
                    status = statusLabelForType(entry.readTypeId),
                    inLibrary = true,
                    totalChapters = maxOf(bestMatch.totalChapters, entry.totalChapters),
                    lastReadChapterIndex = maxOf(bestMatch.lastReadChapterIndex, alignedIdx),
                    lastReadAt = maxOf(bestMatch.lastReadAt, entry.lastReadAtMs),
                    rating = if (entry.rating5 > 0f) entry.rating5 else bestMatch.rating,
                    userNotes = when {
                        bestMatch.userNotes.isBlank() -> entry.userNote
                        entry.userNote.isBlank() -> bestMatch.userNotes
                        bestMatch.userNotes.contains(entry.userNote) -> bestMatch.userNotes
                        else -> "${bestMatch.userNotes}\n\n${entry.userNote}"
                    },
                    updatedAt = System.currentTimeMillis()
                )
                db.withTransaction {
                    db.novelDao().upsert(merged)
                    if (chapters.isNotEmpty()) {
                        if (entry.lastReadAtMs > 0L || alignedIdx > 0) {
                            db.chapterDao().markReadUpTo(novelId, alignedIdx)
                        }
                        if (entry.readChapterIndices.isNotEmpty()) {
                            val sparse = entry.readChapterIndices.filter { it in 0..chapters.lastIndex && it > alignedIdx }
                            sparse.chunked(250).forEach { chunk ->
                                db.chapterDao().markReadIndices(novelId, chunk)
                            }
                        }
                    }
                }
                val pos = allNovels.indexOfFirst { it.id == novelId }
                if (pos >= 0) allNovels[pos] = merged
                mergedCount++
            } else {
                val direct = resolveDirectSource(entry.apiName, entry.sourceUrl)
                val extId = direct?.second ?: "qn_${entry.qnId}"
                val targetSourceId = direct?.first ?: "tracked"
                novelId = when (direct?.first) {
                    "royalroad" -> "rr_$extId"
                    "scribblehub" -> "sh_$extId"
                    "webnovel" -> "wn_$extId"
                    "wattpad" -> "wp_$extId"
                    "tapas" -> "tp_$extId"
                    "ao3" -> "ao3_$extId"
                    "spacebattles" -> "sb_$extId"
                    else -> "tracked_$extId"
                }
                val tagList = buildList {
                    addAll(entry.tags)
                    add("QuickNovel")
                    if (direct == null) {
                        add("Tracked")
                        add("Provider:${entry.apiName}")
                    }
                }.distinct().take(10)
                val tracked = NovelEntity(
                    id = novelId,
                    sourceId = targetSourceId,
                    externalId = extId,
                    title = entry.title,
                    author = entry.author,
                    synopsis = entry.synopsis.ifBlank {
                        if (direct != null) {
                            "Migrated directly from QuickNovel to ${entry.apiName}. Open to sync chapters & continue reading."
                        } else {
                            "Migrated from QuickNovel (${entry.apiName}). Tap Migrate Source (≥ ${entry.totalChapters} ch) or Link Local EPUB to continue reading."
                        }
                    },
                    coverUrl = entry.coverUrl,
                    tagsCsv = tagList.joinToString(","),
                    status = statusLabelForType(entry.readTypeId),
                    categoryId = targetCatId,
                    inLibrary = true,
                    totalChapters = entry.totalChapters,
                    downloadedChapters = 0,
                    lastReadChapterIndex = entry.lastReadChapterIndex,
                    lastReadParagraphIndex = 0,
                    lastReadAt = entry.lastReadAtMs,
                    addedAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis(),
                    sourceUrl = entry.sourceUrl,
                    userNotes = entry.userNote,
                    rating = entry.rating5
                )
                db.novelDao().upsert(tracked)
                allNovels.add(tracked)
                trackedCount++
            }

            for ((find, replace) in entry.wordReplacements) {
                val k = "$novelId|$find|$replace"
                if (find.isNotBlank() && existingRuleKeys.add(k)) {
                    newRules.add(
                        ReplaceRuleEntity(
                            novelId = novelId,
                            pattern = find,
                            replacement = replace,
                            isRegex = false,
                            ignoreCase = true,
                            enabled = true,
                            label = "QN: $find"
                        )
                    )
                }
            }
        }

        if (newRules.isNotEmpty()) {
            db.replaceRuleDao().insertAll(newRules)
        }
        return ReconciliationResult(mergedCount, trackedCount, newRules.size, categoriesCreated)
    }

    /**
     * Maps QuickNovel backup entries directly to live VellumNovel sources when supported,
     * so migrated novels keep syncing chapters, updates, tags, and ratings immediately.
     */
    fun resolveDirectSource(apiName: String, sourceUrl: String): Pair<String, String>? {
        val url = sourceUrl.trim()
        val api = apiName.trim().lowercase()
        val rrId = Regex("royalroad\\.com/fiction/(\\d+)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.getOrNull(1)
        if (rrId != null || api.contains("royalroad")) {
            if (rrId != null) return "royalroad" to rrId
        }
        val shId = Regex("scribblehub\\.com/series/(\\d+)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.getOrNull(1)
        if (shId != null || api.contains("scribblehub")) {
            if (shId != null) return "scribblehub" to shId
        }
        val wnId = Regex("webnovel\\.com/book/(?:[^/]+_)?(\\d+)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.getOrNull(1)
        if (wnId != null || api == "webnovel") {
            if (wnId != null) return "webnovel" to wnId
        }
        val wpId = Regex("wattpad\\.com/story/(\\d+)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.getOrNull(1)
        if (wpId != null || api.contains("wattpad")) {
            if (wpId != null) return "wattpad" to wpId
        }
        val tpId = Regex("tapas\\.io/series/(\\d+)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.getOrNull(1)
        if (tpId != null || api.contains("tapas")) {
            if (tpId != null) return "tapas" to tpId
        }
        val ao3Id = Regex("archiveofourown\\.org/works/(\\d+)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.getOrNull(1)
        if (ao3Id != null || api.contains("ao3") || api.contains("archiveofourown")) {
            if (ao3Id != null) return "ao3" to ao3Id
        }
        val sbId = Regex("(?:spacebattles|sufficientvelocity)\\.com/threads/(?:[^/]+\\.)?(\\d+)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.getOrNull(1)
        if (sbId != null || api.contains("spacebattles") || api.contains("sufficientvelocity")) {
            if (sbId != null) return "spacebattles" to sbId
        }
        return null
    }

    fun findBestNovelMatch(entry: QuickNovelEntry, candidates: List<NovelEntity>): NovelEntity? {
        val exactId = candidates.firstOrNull { it.externalId == "qn_${entry.qnId}" }
        if (exactId != null) return exactId

        val qSanitized = QuickNovelBackupParser.sanitizeFilename(entry.title).lowercase()
        val qNormTitle = normalizeTitle(entry.title)
        val qNormAuthor = normalizeAuthor(entry.author)

        var best: NovelEntity? = null
        var bestScore = 0f

        for (c in candidates) {
            val score = matchScore(qSanitized, qNormTitle, qNormAuthor, c)
            if (score > bestScore) {
                bestScore = score
                best = c
            }
        }
        return if (bestScore >= 0.88f) best else null
    }

    fun findMatchingTrackedNovel(
        title: String,
        author: String,
        fileName: String,
        trackedNovels: List<NovelEntity>
    ): NovelEntity? {
        if (trackedNovels.isEmpty()) return null
        val fileBase = fileName.substringBeforeLast('.')
        val candidatesToCheck = listOf(title, fileBase).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val normAuthor = normalizeAuthor(author)

        var best: NovelEntity? = null
        var bestScore = 0f
        for (queryTitle in candidatesToCheck) {
            val qSanitized = QuickNovelBackupParser.sanitizeFilename(queryTitle).lowercase()
            val qNormTitle = normalizeTitle(queryTitle)
            for (tracked in trackedNovels) {
                val score = matchScore(qSanitized, qNormTitle, normAuthor, tracked)
                if (score > bestScore) {
                    bestScore = score
                    best = tracked
                }
            }
        }
        return if (bestScore >= 0.88f) best else null
    }

    fun matchScore(qSanitized: String, qNormTitle: String, qNormAuthor: String, candidate: NovelEntity): Float {
        val cSanitized = QuickNovelBackupParser.sanitizeFilename(candidate.title).lowercase()
        if (qSanitized.length >= 2 && qSanitized == cSanitized) return 1.00f

        val cNormTitle = normalizeTitle(candidate.title)
        val cNormAuthor = normalizeAuthor(candidate.author)
        if (qNormTitle.length >= 2 && qNormTitle == cNormTitle) {
            return if (qNormAuthor.isNotEmpty() && qNormAuthor == cNormAuthor) 0.98f else 0.90f
        }

        val qTokens = qNormTitle.split(' ').filter { it.length >= 2 }.toSet()
        val cTokens = cNormTitle.split(' ').filter { it.length >= 2 }.toSet()
        if (qTokens.size >= 2 && cTokens.size >= 2) {
            val inter = qTokens.intersect(cTokens).size.toFloat()
            val union = qTokens.union(cTokens).size.toFloat()
            val jaccard = if (union > 0f) inter / union else 0f
            if (jaccard >= 0.88f) return jaccard
        }
        return 0f
    }

    fun normalizeTitle(raw: String): String = raw.lowercase()
        .replace(BRACKET_TAG_REGEX, " ")
        .replace(PAREN_TAG_REGEX, " ")
        .replace(NON_LETTER_DIGIT_REGEX, " ")
        .replace(LEADING_ARTICLE_REGEX, "")
        .replace(WHITESPACE_REGEX, " ")
        .trim()

    fun normalizeAuthor(raw: String): String {
        val cleaned = raw.lowercase().replace(NON_LETTER_DIGIT_REGEX, " ").replace(WHITESPACE_REGEX, " ").trim()
        return if (cleaned in setOf("unknown author", "unknown", "local import", "classic author")) "" else cleaned
    }
}
