package com.deathknell.vellumnovel.data.edits

import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.PreferencesStore
import com.deathknell.vellumnovel.data.local.VellumDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/** The details of a book that a reader can type over. */
@Serializable
data class BookDetails(
    val title: String,
    val author: String,
    val synopsis: String,
    val tagsCsv: String,
    /** A picture in the app's own folder. */
    val coverPath: String? = null
)

fun NovelEntity.details() = BookDetails(title, author, synopsis, tagsCsv, localCoverPath)

fun NovelEntity.withDetails(d: BookDetails) =
    copy(title = d.title, author = d.author, synopsis = d.synopsis, tagsCsv = d.tagsCsv, localCoverPath = d.coverPath)

/** What the reader changed. A null field was left alone. [original] is what stands there without the change. */
@Serializable
data class NovelEdit(
    val title: String? = null,
    val author: String? = null,
    val synopsis: String? = null,
    val tagsCsv: String? = null,
    val coverPath: String? = null,
    val original: BookDetails
) {
    val isEmpty: Boolean
        get() = title == null && author == null && synopsis == null && tagsCsv == null && coverPath == null

    fun applyTo(d: BookDetails) = BookDetails(
        title = title ?: d.title,
        author = author ?: d.author,
        synopsis = synopsis ?: d.synopsis,
        tagsCsv = tagsCsv ?: d.tagsCsv,
        coverPath = coverPath ?: d.coverPath
    )

    /** After a refresh [now] holds the site's newest words. They become the originals to go back to. */
    fun rebase(now: BookDetails): NovelEdit = copy(
        original = BookDetails(
            title = if (now.title == title) original.title else now.title,
            author = if (now.author == author) original.author else now.author,
            synopsis = if (now.synopsis == synopsis) original.synopsis else now.synopsis,
            tagsCsv = if (now.tagsCsv == tagsCsv) original.tagsCsv else now.tagsCsv,
            coverPath = if (now.coverPath == coverPath) original.coverPath else now.coverPath
        )
    )

    companion object {
        fun between(original: BookDetails, wanted: BookDetails) = NovelEdit(
            title = wanted.title.takeIf { it != original.title },
            author = wanted.author.takeIf { it != original.author },
            synopsis = wanted.synopsis.takeIf { it != original.synopsis },
            tagsCsv = wanted.tagsCsv.takeIf { it != original.tagsCsv },
            coverPath = wanted.coverPath.takeIf { it != original.coverPath },
            original = original
        )
    }
}

/**
 * Keeps the reader's own title, author, cover, tags and description. They are written to the novels
 * table so every screen shows them, and also kept apart, because a refresh writes the site's words
 * over that table. [reapply] puts them back.
 */
class NovelEdits(private val prefs: PreferencesStore) {
    private val json = Json { ignoreUnknownKeys = true }

    fun observe(novelId: String): Flow<NovelEdit?> = prefs.novelEdit(novelId).map(::decode)

    suspend fun get(novelId: String): NovelEdit? = observe(novelId).first()

    suspend fun save(db: VellumDatabase, novelId: String, wanted: BookDetails) {
        val novel = db.novelDao().getById(novelId) ?: return
        val original = get(novelId)?.rebase(novel.details())?.original ?: novel.details()
        val edit = NovelEdit.between(original, wanted)
        prefs.setNovelEdit(novelId, if (edit.isEmpty) null else json.encodeToString(edit))
        write(db, novelId, wanted)
    }

    /** Back to the words of the file or the site. */
    suspend fun reset(db: VellumDatabase, novelId: String) {
        val novel = db.novelDao().getById(novelId) ?: return
        val edit = get(novelId)?.rebase(novel.details()) ?: return
        prefs.setNovelEdit(novelId, null)
        write(db, novelId, edit.original)
    }

    /** Call after anything that may have written a site's details over the book. */
    suspend fun reapply(db: VellumDatabase, novelId: String) {
        val edit = get(novelId) ?: return
        val now = db.novelDao().getById(novelId)?.details() ?: return
        val usable = if (edit.coverPath != null && !File(edit.coverPath).exists()) edit.copy(coverPath = null) else edit
        val wanted = usable.applyTo(now)
        if (wanted == now) return
        prefs.setNovelEdit(novelId, json.encodeToString(edit.rebase(now)))
        write(db, novelId, wanted)
    }

    /** The reader's changes will also stand on [toId], whose own words are [now]. Returns how to take that back. */
    suspend fun copyTo(fromId: String, toId: String, now: BookDetails): suspend () -> Unit {
        val edit = get(fromId) ?: return {}
        val before = prefs.novelEdit(toId).first()
        val original = decode(before)?.rebase(now)?.original ?: now
        prefs.setNovelEdit(toId, json.encodeToString(edit.copy(original = original)))
        return { prefs.setNovelEdit(toId, before) }
    }

    suspend fun forget(novelId: String) = prefs.setNovelEdit(novelId, null)

    private suspend fun write(db: VellumDatabase, novelId: String, d: BookDetails) =
        db.novelDao().updateDetails(novelId, d.title, d.author, d.synopsis, d.tagsCsv, d.coverPath)

    private fun decode(text: String?): NovelEdit? =
        text?.let { runCatching { json.decodeFromString<NovelEdit>(it) }.getOrNull() }
}
