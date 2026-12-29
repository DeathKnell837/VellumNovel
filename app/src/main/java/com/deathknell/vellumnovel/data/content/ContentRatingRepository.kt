package com.deathknell.vellumnovel.data.content

import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.ContentRatingEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class ContentScanState(
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val currentTitle: String = ""
)

/** The one place that knows whether a book is NSFW. Screens read [ratings]. */
class ContentRatingRepository(
    private val db: VellumDatabase,
    private val appScope: CoroutineScope
) {
    val ratings: StateFlow<Map<String, ContentRatingEntity>> = db.contentRatingDao().observeAll()
        .map { list -> list.associateBy { it.novelId } }
        .stateIn(appScope, SharingStarted.Eagerly, emptyMap())

    private val _scan = MutableStateFlow(ContentScanState())
    val scan: StateFlow<ContentScanState> = _scan.asStateFlow()

    fun effective(novelId: String): ContentRating = ratings.value[novelId]?.effective ?: ContentRating.UNCHECKED

    /** The reader's own answer. [choice] null goes back to what the app worked out. */
    suspend fun setUserChoice(novelIds: Collection<String>, choice: ContentRating?) {
        val stored = when (choice) {
            ContentRating.SAFE, ContentRating.NSFW -> choice.name
            else -> null
        }
        db.contentRatingDao().saveUserChoice(novelIds.toList(), stored)
    }

    /** Looks at library books in the background. With [onlyMissing] it skips books already checked. */
    fun startScan(onlyMissing: Boolean = true) {
        // Filled in by the sorting work.
    }

    fun cancelScan() {
        // Filled in by the sorting work.
    }

    /** For online novels: the source's own mature flag. */
    suspend fun saveSourceRating(novelId: String, mature: Boolean) {
        db.contentRatingDao().saveDetected(
            novelId = novelId,
            detected = if (mature) ContentRating.NSFW.name else ContentRating.SAFE.name,
            confidence = 95,
            reasons = if (mature) "The site marks it as mature." else "The site does not mark it as mature.",
            rulesVersion = ContentClassifier.RULES_VERSION,
            checkedAt = System.currentTimeMillis()
        )
    }

    /** Keeps the reader's choice when a book moves to another source. */
    suspend fun moveRating(fromId: String, toId: String) {
        val old = db.contentRatingDao().getById(fromId) ?: return
        if (old.userChoice != null) db.contentRatingDao().saveUserChoice(listOf(toId), old.userChoice)
        db.contentRatingDao().deleteById(fromId)
    }
}
