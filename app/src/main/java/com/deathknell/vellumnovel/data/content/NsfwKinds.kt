package com.deathknell.vellumnovel.data.content

import androidx.room.withTransaction
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.NsfwKindEntity
import com.deathknell.vellumnovel.data.local.NsfwKindMarkEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The reader's own categories for NSFW books. A book can be in several. The app fills the ones that
 * have words to look for, and never changes an answer the reader gave.
 */
class NsfwKinds(
    private val db: VellumDatabase,
    private val ratings: ContentRatingRepository,
    private val appScope: CoroutineScope
) {
    private val dao = db.nsfwKindDao()

    val kinds: StateFlow<List<NsfwKindEntity>> = dao.observeKinds().stateIn(appScope, SharingStarted.Eagerly, emptyList())

    /** Book id to the ids of its categories. Also holds books that are not NSFW any more, so nothing is lost when that is undone. */
    val inside: StateFlow<Map<String, Set<Long>>> = dao.observeInside()
        .map { marks -> marks.groupBy({ it.novelId }, { it.kindId }).mapValues { it.value.toSet() } }
        .stateIn(appScope, SharingStarted.Eagerly, emptyMap())

    private val again = MutableStateFlow(0)

    /** Puts books into a category or takes them out. Going in makes a book NSFW, because these are NSFW categories. */
    suspend fun put(novelIds: Collection<String>, kindId: Long, isIn: Boolean) {
        val state = if (isIn) NsfwKindMarkEntity.YES else NsfwKindMarkEntity.NO
        novelIds.chunked(400).forEach { part -> dao.saveMarks(part.map { NsfwKindMarkEntity(kindId, it, state) }) }
        if (!isIn) return
        val plain = novelIds.filter { ratings.effectiveNow(it) != ContentRating.NSFW }
        if (plain.isNotEmpty()) ratings.setUserChoice(plain, ContentRating.NSFW)
    }

    /** Returns the id, or the id of the category that already has this name. A new one goes first, where the reader sees it. */
    suspend fun add(name: String, words: String = ""): Long = db.withTransaction {
        val all = dao.getKinds()
        all.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }?.id ?: dao.insertKind(
            NsfwKindEntity(name = name.trim(), words = tidy(words), sortOrder = (all.minOfOrNull { it.sortOrder } ?: 1) - 1)
        )
    }

    suspend fun change(kind: NsfwKindEntity, name: String, words: String) {
        val new = kind.copy(name = name.trim(), words = tidy(words))
        if (new == kind) return
        db.withTransaction {
            dao.updateKinds(listOf(new))
            if (new.words != kind.words) dao.forgetFound(kind.id)
        }
        again.value++
    }

    /** One place up or down in every list. */
    suspend fun move(kindId: Long, by: Int) = db.withTransaction {
        val all = dao.getKinds().toMutableList()
        val from = all.indexOfFirst { it.id == kindId }
        val to = from + by
        if (from < 0 || to !in all.indices) return@withTransaction
        all.add(to, all.removeAt(from))
        dao.updateKinds(all.mapIndexed { i, kind -> kind.copy(sortOrder = i) })
    }

    suspend fun delete(kindId: Long) = dao.deleteKind(kindId)

    /** Looks at every NSFW book again. The reader's own answers stay. */
    suspend fun findAgain() {
        dao.forgetFound(0L)
        again.value++
    }

    /** Call once when the app starts. Fills the categories whenever there is a new NSFW book, category or word. */
    fun keepFilled(enabled: Flow<Boolean>) {
        appScope.launch {
            combine(enabled, dao.observeNsfwBooks().distinctUntilChanged(), dao.observeKinds().distinctUntilChanged(), again) { on, books, kinds, _ ->
                if (on && kinds.any { it.fillsItself }) books else emptyList()
            }.collectLatest { books ->
                if (books.isEmpty()) return@collectLatest
                delay(SETTLE_MS)
                fill(books)
            }
        }
    }

    internal suspend fun fill(books: List<String>) = withContext(ContentRatingRepository.quietThread) {
        val kinds = dao.getKinds().filter { it.fillsItself }
        val seen = dao.getMarks().mapTo(HashSet()) { it.kindId to it.novelId }
        for (id in books) {
            val open = kinds.filter { (it.id to id) !in seen }
            if (open.isEmpty()) continue
            try {
                val book = look(db.novelDao().getById(id) ?: continue)
                dao.addMarks(open.map { NsfwKindMarkEntity(it.id, id, if (KindFinder.fits(it, book)) NsfwKindMarkEntity.APP else NsfwKindMarkEntity.MISS) })
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // One damaged book must not stop the others.
            }
            delay(REST_MS) // leaves room for scrolling and page turns
        }
    }

    private suspend fun look(novel: NovelEntity): KindInput {
        val rows = db.chapterDao().getChapterRowsOnce(novel.id).filter { it.isDownloaded || it.wordCount > 0 }
        val tally = ContentTally(rows.size)
        val pieces = ArrayList<String>()
        for (i in spread(rows.size, PIECES)) {
            val text = db.chapterDao().getTextPiece(rows[i].id, 1, PIECE)?.takeIf { it.isNotBlank() } ?: continue
            pieces += text
            tally.add(text)
        }
        val share = if (tally.parts == 0 || tally.otherLanguage || tally.tooLittle) null else tally.explicit.toFloat() / tally.parts
        return KindInput(novel.title, novel.synopsis, novel.tags, pieces, share)
    }

    companion object {
        private const val PIECES = 30
        private const val PIECE = 12_000
        private const val SETTLE_MS = 1_500L
        private const val REST_MS = 25L

        private fun tidy(words: String) = KindFinder.wordsOf(words).joinToString(", ")

        /** At most [most] numbers below [count], evenly spread. */
        internal fun spread(count: Int, most: Int): List<Int> =
            if (count <= most) (0 until count).toList() else (0 until most).map { (it * (count - 1L) / (most - 1)).toInt() }
    }
}
