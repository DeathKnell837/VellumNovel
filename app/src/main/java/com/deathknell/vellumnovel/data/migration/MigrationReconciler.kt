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

    /**
     * Imports a parsed QuickNovel/NeoQN backup and reconciles every entry against
     * existing local EPUB/TXT books using 4-tier ranked title/filename matching.
     * Preserves reading progress, ratings, categories, user notes, and word replacements.
     */
    suspend fun reconcileBackup(db: VellumDatabase, backup: ParsedQuickNovelBackup): ReconciliationResult {
        var categoriesCreated = 0
        var mergedCount = 0
        var trackedCount = 0
        var rulesImported = 0

        // 1. Ensure system & custom NeoQN categories exist, map qnCategoryId -> Room categoryId
        val existingCats = db.categoryDao().getAllOnce().toMutableList()
        val qnCatToRoomId = mutableMapOf<Int, Long>()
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
                else -> "Reading"
            }
        }

        val existingRules = db.replaceRuleDao().getAllOnce()
        val existingRuleKeys = existingRules.map { "${it.novelId}|${it.pattern}|${it.replacement}" }.toSet().toMutableSet()

        for (entry in backup.novels) {
            val targetCatId = qnCatToRoomId[entry.readTypeId] ?: 1L
            val bestMatch = findBestNovelMatch(entry, allNovels)

            val novelId: String
            if (bestMatch != null) {
                novelId = bestMatch.id
                val chapters = db.chapterDao().getChaptersOnce(novelId)
                // Align chapter index by title first when chapters exist, else clamp numeric index
                val alignedIdx = when {
                    chapters.isEmpty() -> entry.lastReadChapterIndex
                    !entry.lastChapterTitle.isNullOrBlank() -> {
                        val targetNorm = normalizeTitle(entry.lastChapterTitle)
                        chapters.firstOrNull { normalizeTitle(it.title) == targetNorm }?.chapterIndex
                            ?: chapters.firstOrNull { normalizeTitle(it.title).contains(targetNorm) || targetNorm.contains(normalizeTitle(it.title)) }?.chapterIndex
                            ?: entry.lastReadChapterIndex.coerceIn(0, chapters.lastIndex)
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
                        val toMark = mutableSetOf<Int>()
                        if (entry.readChapterIndices.isNotEmpty()) {
                            toMark.addAll(entry.readChapterIndices.filter { it in 0..chapters.lastIndex })
                        }
                        if (alignedIdx > 0) {
                            (0 until alignedIdx).forEach { toMark.add(it) }
                        }
                        toMark.chunked(250).forEach { chunk ->
                            db.chapterDao().markReadIndices(novelId, chunk)
                        }
                    }
                }
                val pos = allNovels.indexOfFirst { it.id == novelId }
                if (pos >= 0) allNovels[pos] = merged
                mergedCount++
            } else {
                // Preserve unsupported third-party scraping entry as a Tracked QuickNovel card
                val extId = "qn_${entry.qnId}"
                novelId = "tracked_$extId"
                val tagList = (entry.tags + listOf("QuickNovel", "Tracked", "Provider:${entry.apiName}")).distinct().take(10)
                val tracked = NovelEntity(
                    id = novelId,
                    sourceId = "tracked",
                    externalId = extId,
                    title = entry.title,
                    author = entry.author,
                    synopsis = entry.synopsis.ifBlank {
                        "Migrated from QuickNovel (${entry.apiName}). Tap Link Local EPUB, Search Open Sources, or Attach RSS Feed to continue reading."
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

            // Import NeoQN per-novel word replacement rules
            for ((find, replace) in entry.wordReplacements) {
                val k = "$novelId|$find|$replace"
                if (find.isNotBlank() && existingRuleKeys.add(k)) {
                    db.replaceRuleDao().insert(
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
                    rulesImported++
                }
            }
        }

        return ReconciliationResult(mergedCount, trackedCount, rulesImported, categoriesCreated)
    }

    /**
     * 4-tier matching:
     * 1. Exact QuickNovel sanitizeFilename match (1.00)
     * 2. Exact normalized (title, author) (0.98)
     * 3. Exact normalized title-only (0.90)
     * 4. Token Jaccard / prefix match (>= 0.88)
     */
    fun findBestNovelMatch(entry: QuickNovelEntry, candidates: List<NovelEntity>): NovelEntity? {
        // Exact same tracked ID first (idempotent re-import)
        val exactTracked = candidates.firstOrNull { it.sourceId == "tracked" && it.externalId == "qn_${entry.qnId}" }
        if (exactTracked != null) return exactTracked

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

    fun matchScore(qSanitized: String, qNormTitle: String, qNormAuthor: String, candidate: NovelEntity): Float {
        val cSanitized = QuickNovelBackupParser.sanitizeFilename(candidate.title).lowercase()
        if (qSanitized.isNotEmpty() && qSanitized == cSanitized) return 1.00f

        val cNormTitle = normalizeTitle(candidate.title)
        val cNormAuthor = normalizeAuthor(candidate.author)
        if (qNormTitle.isNotEmpty() && qNormTitle == cNormTitle) {
            return if (qNormAuthor.isNotEmpty() && qNormAuthor == cNormAuthor) 0.98f else 0.90f
        }

        // Token Jaccard for truncated FAT32/SAF light novel filenames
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
        .replace(Regex("\\[[^\\]]*]"), " ")
        .replace(Regex("\\((?:complete|completed|epub|v\\d+|vol\\.?\\s*\\d+|ch\\.?\\s*[\\d-]+|quicknovel)\\)", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("[^a-z0-9\\s]"), " ")
        .replace(Regex("^(the|a|an)\\s+"), "")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun normalizeAuthor(raw: String): String {
        val cleaned = raw.lowercase().replace(Regex("[^a-z0-9\\s]"), " ").replace(Regex("\\s+"), " ").trim()
        return if (cleaned in setOf("unknown author", "unknown", "local import", "classic author")) "" else cleaned
    }
}
