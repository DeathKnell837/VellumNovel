package com.deathknell.vellumnovel.data.taste

import com.deathknell.vellumnovel.data.local.ReadTitleEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** The already-read list. Discover and search use [keys] to leave novels out. */
class ReadTitleRepository(private val db: VellumDatabase, appScope: CoroutineScope) {
    val items: Flow<List<ReadTitleEntity>> = db.readTitleDao().observeAll()

    val keys: StateFlow<Set<String>> = items.map(::allKeys).stateIn(appScope, SharingStarted.Eagerly, emptySet())

    fun isRead(title: String): Boolean = ReadTitleMatcher.keysOf(title).any { it in keys.value }

    /** Returns how many were new. A title that is already there under another spelling is not added twice. */
    suspend fun add(titles: List<String>, origin: String = MANUAL): Int = addAll(titles.map { it to "" }, origin)

    /** Titles with their authors, empty when not known. */
    suspend fun addAll(titles: List<Pair<String, String>>, origin: String = MANUAL): Int {
        val known = HashSet(allKeys(db.readTitleDao().getAllOnce()))
        val new = titles.mapNotNull { (rawTitle, author) ->
            val title = rawTitle.trim()
            val names = ReadTitleMatcher.keysOf(title)
            if (names.isEmpty() || names.any { it in known }) return@mapNotNull null
            known += names
            ReadTitleEntity(titleKey = ReadTitleMatcher.keyOf(title), title = title, author = author.trim(), origin = origin)
        }
        if (new.isNotEmpty()) db.readTitleDao().upsertAll(new)
        return new.size
    }

    suspend fun remove(titleKey: String) = db.readTitleDao().deleteByKey(titleKey)

    /** Takes a novel off the list by any of its names. */
    suspend fun removeTitle(title: String) {
        val names = ReadTitleMatcher.keysOf(title)
        db.readTitleDao().getAllOnce()
            .filter { it.titleKey in names || ReadTitleMatcher.keysOf(it.title).any(names::contains) }
            .forEach { db.readTitleDao().deleteByKey(it.titleKey) }
    }

    suspend fun putBack(item: ReadTitleEntity) = db.readTitleDao().upsertAll(listOf(item))

    companion object {
        const val MANUAL = "MANUAL"
        const val LIBRARY = "LIBRARY"
        const val IMPORT = "IMPORT"
        /** Not read, but the reader does not want to see it again. */
        const val HIDDEN = "HIDDEN"

        private fun allKeys(list: List<ReadTitleEntity>): Set<String> =
            list.flatMapTo(HashSet()) { ReadTitleMatcher.keysOf(it.title) + it.titleKey }
    }
}
