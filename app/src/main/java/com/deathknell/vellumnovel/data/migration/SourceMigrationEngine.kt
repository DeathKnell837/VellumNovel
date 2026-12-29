package com.deathknell.vellumnovel.data.migration

import androidx.room.withTransaction
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.sources.SourceRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

enum class MigrationEligibility {
    RECOMMENDED,     // Verified chapter count >= current chapter count (meets strict rule)
    FEWER_CHAPTERS   // Fewer chapters than current novel — blocked from auto-migrate & warned in UI
}

data class SourceMigrationCandidate(
    val novel: NovelEntity,
    val sourceName: String,
    val titleSimilarity: Float,
    val verifiedChapterCount: Int,
    val currentChapterCount: Int,
    val chapterDelta: Int,
    val eligibility: MigrationEligibility
)

data class BatchMigrationReport(
    val totalChecked: Int,
    val autoMigrated: Int,
    val skippedLowerChapters: Int,
    val noMatchFound: Int,
    val details: List<String>
)

/**
 * Smart source migration engine enforcing the strict rule:
 * migrated target sources must have >= chapters than the current novel unless explicitly overridden.
 * Preserves reading progress, category/shelf, bookmarks, highlights, notes, and replace rules.
 */
object SourceMigrationEngine {

    val DEFAULT_MIGRATION_SOURCES = setOf(
        "scribblehub", "royalroad", "webnovel", "tapas", "ao3", "spacebattles", "inkitt", "wattpad"
    )

    fun evaluateEligibility(currentChapterCount: Int, candidateChapterCount: Int): MigrationEligibility {
        return when {
            candidateChapterCount <= 0 -> MigrationEligibility.FEWER_CHAPTERS
            currentChapterCount <= 0 -> MigrationEligibility.RECOMMENDED
            candidateChapterCount >= currentChapterCount -> MigrationEligibility.RECOMMENDED
            else -> MigrationEligibility.FEWER_CHAPTERS
        }
    }

    suspend fun findCandidates(
        currentNovel: NovelEntity,
        sources: SourceRegistry,
        enabledSourceIds: Set<String> = DEFAULT_MIGRATION_SOURCES
    ): List<SourceMigrationCandidate> = withContext(Dispatchers.IO) {
        val qSanitized = QuickNovelBackupParser.sanitizeFilename(currentNovel.title).lowercase()
        val qNormTitle = MigrationReconciler.normalizeTitle(currentNovel.title)
        val qNormAuthor = MigrationReconciler.normalizeAuthor(currentNovel.author)
        val currentCh = currentNovel.totalChapters.coerceAtLeast(0)

        val targetSources = sources.allSources.filter {
            (it.meta.id in enabledSourceIds || it.meta.id.startsWith("ext_")) && it.meta.id != currentNovel.sourceId
        }

        val perSource = coroutineScope {
            targetSources.map { src ->
                async {
                    try {
                        val rawHits = src.search(currentNovel.title, page = 1)
                        val scored = rawHits.mapNotNull { hit ->
                            val sim = MigrationReconciler.matchScore(qSanitized, qNormTitle, qNormAuthor, hit)
                            val fallbackSim = if (sim > 0f) sim else tokenOverlapScore(qNormTitle, MigrationReconciler.normalizeTitle(hit.title))
                            if (fallbackSim >= 0.72f) hit to fallbackSim else null
                        }.sortedByDescending { it.second }.take(2)

                        scored.mapNotNull { (hit, sim) ->
                            // Always verify chapter count when search result doesn't include it
                            val (resolvedNovel, chCount) = if (hit.totalChapters > 0) {
                                hit to hit.totalChapters
                            } else {
                                runCatching {
                                    val det = src.loadDetails(hit)
                                    val count = maxOf(det.chapters.size, det.novel.totalChapters)
                                    det.novel.copy(totalChapters = count) to count
                                }.getOrElse { hit to 0 }
                            }
                            if (chCount <= 0) return@mapNotNull null
                            val eligibility = evaluateEligibility(currentCh, chCount)
                            SourceMigrationCandidate(
                                novel = resolvedNovel,
                                sourceName = src.meta.displayName,
                                titleSimilarity = sim,
                                verifiedChapterCount = chCount,
                                currentChapterCount = currentCh,
                                chapterDelta = chCount - currentCh,
                                eligibility = eligibility
                            )
                        }
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            }.awaitAll().flatten()
        }

        perSource.sortedWith(
            compareBy<SourceMigrationCandidate> { it.eligibility != MigrationEligibility.RECOMMENDED }
                .thenByDescending { it.chapterDelta }
                .thenByDescending { it.titleSimilarity }
        )
    }

    suspend fun migrateNovelSource(
        db: VellumDatabase,
        sources: SourceRegistry,
        oldNovelId: String,
        candidate: SourceMigrationCandidate,
        allowLowerChapters: Boolean = false
    ): Result<NovelEntity> = withContext(Dispatchers.IO) {
        try {
            val oldNovel = db.novelDao().getById(oldNovelId)
                ?: return@withContext Result.failure(IllegalStateException("Original novel not found."))
            val currentCh = maxOf(oldNovel.totalChapters, candidate.currentChapterCount)

            if (!allowLowerChapters && evaluateEligibility(currentCh, candidate.verifiedChapterCount) == MigrationEligibility.FEWER_CHAPTERS) {
                return@withContext Result.failure(
                    IllegalStateException(
                        "Blocked: ${candidate.sourceName} only has ${candidate.verifiedChapterCount} chapters (need ≥ $currentCh)."
                    )
                )
            }

            val src = sources.byId(candidate.novel.sourceId)
                ?: return@withContext Result.failure(IllegalStateException("Source ${candidate.novel.sourceId} unavailable."))

            val details = src.loadDetails(candidate.novel)
            val actualCount = maxOf(details.chapters.size, details.novel.totalChapters)
            if (!allowLowerChapters && currentCh > 0 && actualCount < currentCh) {
                return@withContext Result.failure(
                    IllegalStateException(
                        "Blocked after verifying TOC: ${src.meta.displayName} has $actualCount chapters (need ≥ $currentCh)."
                    )
                )
            }

            val now = System.currentTimeMillis()
            val newId = details.novel.id
            val clampedLastReadIdx = if (details.chapters.isNotEmpty()) {
                oldNovel.lastReadChapterIndex.coerceIn(0, details.chapters.lastIndex)
            } else {
                oldNovel.lastReadChapterIndex.coerceAtLeast(0)
            }

            val migratedNovel = details.novel.copy(
                id = newId,
                categoryId = oldNovel.categoryId,
                inLibrary = true,
                totalChapters = actualCount,
                downloadedChapters = 0,
                lastReadChapterIndex = clampedLastReadIdx,
                lastReadParagraphIndex = oldNovel.lastReadParagraphIndex,
                lastReadAt = oldNovel.lastReadAt,
                addedAt = oldNovel.addedAt,
                updatedAt = now,
                userNotes = listOf(oldNovel.userNotes, "Migrated from ${oldNovel.sourceId} (${oldNovel.totalChapters} ch) → ${src.meta.displayName} ($actualCount ch).")
                    .filter { it.isNotBlank() }.joinToString("\n\n"),
                tagsCsv = (details.novel.tags + oldNovel.tags.filterNot { it.startsWith("Provider:") || it == "Tracked" })
                    .distinct().take(18).joinToString(",")
            )

            val chapterEntities = details.chapters.map { ref ->
                ChapterEntity(
                    id = "${newId}_ch_${ref.index}_${ref.sourceUrl.hashCode().toUInt()}",
                    novelId = newId,
                    chapterIndex = ref.index,
                    title = ref.title,
                    sourceUrl = ref.sourceUrl,
                    audioUrl = ref.audioUrl,
                    audioDurationSec = ref.audioDurationSec,
                    isDownloaded = false,
                    isRead = oldNovel.lastReadAt > 0L && ref.index <= clampedLastReadIdx,
                    updatedAt = now
                )
            }

            db.withTransaction {
                db.novelDao().upsert(migratedNovel)
                if (chapterEntities.isNotEmpty()) {
                    db.chapterDao().upsertAll(chapterEntities)
                }
                if (oldNovelId != newId) {
                    db.bookmarkDao().migrateNovelId(oldNovelId, newId)
                    db.highlightDao().migrateNovelId(oldNovelId, newId)
                    db.replaceRuleDao().migrateNovelId(oldNovelId, newId)
                    db.chapterDao().deleteByNovelId(oldNovelId)
                    db.novelDao().deleteById(oldNovelId)
                }
            }
            Result.success(migratedNovel)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun batchAutoMigrateTracked(
        db: VellumDatabase,
        sources: SourceRegistry,
        onProgress: (done: Int, total: Int, title: String) -> Unit = { _, _, _ -> }
    ): BatchMigrationReport = withContext(Dispatchers.IO) {
        val tracked = db.novelDao().getTrackedNovels()
        var migrated = 0
        var skippedLower = 0
        var noMatch = 0
        val notes = mutableListOf<String>()

        tracked.forEachIndexed { idx, novel ->
            onProgress(idx + 1, tracked.size, novel.title)
            val candidates = findCandidates(novel, sources)
            val bestQualified = candidates.firstOrNull {
                it.titleSimilarity >= 0.88f && it.eligibility == MigrationEligibility.RECOMMENDED
            }
            when {
                bestQualified != null -> {
                    val res = migrateNovelSource(db, sources, novel.id, bestQualified, allowLowerChapters = false)
                    if (res.isSuccess) {
                        migrated++
                        notes.add("✓ ${novel.title} → ${bestQualified.sourceName} (${bestQualified.verifiedChapterCount} ch)")
                    } else {
                        skippedLower++
                        notes.add("⚠ ${novel.title}: ${res.exceptionOrNull()?.message}")
                    }
                }
                candidates.any { it.titleSimilarity >= 0.88f && it.eligibility == MigrationEligibility.FEWER_CHAPTERS } -> {
                    val top = candidates.first { it.titleSimilarity >= 0.88f }
                    skippedLower++
                    notes.add("⚠ ${novel.title}: skipped ${top.sourceName} (${top.verifiedChapterCount} < ${novel.totalChapters} ch)")
                }
                else -> {
                    noMatch++
                }
            }
        }

        BatchMigrationReport(
            totalChecked = tracked.size,
            autoMigrated = migrated,
            skippedLowerChapters = skippedLower,
            noMatchFound = noMatch,
            details = notes
        )
    }

    private fun tokenOverlapScore(a: String, b: String): Float {
        if (a.isBlank() || b.isBlank()) return 0f
        if (a == b) return 1f
        val aSet = a.split(' ').filter { it.length >= 2 }.toSet()
        val bSet = b.split(' ').filter { it.length >= 2 }.toSet()
        if (aSet.size < 2 || bSet.size < 2) return 0f
        val inter = aSet.intersect(bSet).size.toFloat()
        val union = aSet.union(bSet).size.toFloat()
        return if (union > 0f) inter / union else 0f
    }
}
