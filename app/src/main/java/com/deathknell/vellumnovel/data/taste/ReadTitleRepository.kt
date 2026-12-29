package com.deathknell.vellumnovel.data.taste

import com.deathknell.vellumnovel.data.local.ReadTitleEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

/** The already-read list. Discover uses [index] to leave novels out. */
class ReadTitleRepository(private val db: VellumDatabase, appScope: CoroutineScope) {
    val items: Flow<List<ReadTitleEntity>> = db.readTitleDao().observeAll()

    val index: StateFlow<TitleIndex> = items.map(::indexOf).flowOn(Dispatchers.Default)
        .stateIn(appScope, SharingStarted.Eagerly, TitleIndex())

    /** Adds titles with their authors, empty when not known. Returns how many were new: another spelling is not added twice. */
    suspend fun add(titles: List<ListedTitle>, origin: String = MANUAL): Int = withContext(Dispatchers.Default) {
        val new = newOnes(titles, indexOf(db.readTitleDao().getAllOnce()))
            .map { ReadTitleEntity(titleKey = ReadTitleMatcher.keyOf(it.title), title = it.title, author = it.author, origin = origin) }
        if (new.isNotEmpty()) db.readTitleDao().upsertAll(new)
        new.size
    }

    suspend fun remove(titleKey: String) = db.readTitleDao().deleteByKey(titleKey)

    /** Takes a novel off the list by any of its names. */
    suspend fun removeTitle(title: String) {
        val names = TitleIndex(listOf(title))
        db.readTitleDao().getAllOnce()
            .filter { it.title in names }
            .forEach { db.readTitleDao().deleteByKey(it.titleKey) }
    }

    suspend fun putBack(item: ReadTitleEntity) = db.readTitleDao().upsertAll(listOf(item))

    companion object {
        const val MANUAL = "MANUAL"
        const val LIBRARY = "LIBRARY"
        const val IMPORT = "IMPORT"
        /** Not read, but the reader does not want to see it again. */
        const val HIDDEN = "HIDDEN"

        private fun indexOf(list: List<ReadTitleEntity>) = TitleIndex(list.map { it.title })

        /** The titles that are not on the list yet, each once. */
        fun newOnes(titles: List<ListedTitle>, known: TitleIndex): List<ListedTitle> = titles
            .map { ListedTitle(it.title.trim(), it.author.trim()) }
            .filter { ReadTitleMatcher.keyOf(it.title).isNotEmpty() && it.title !in known }
            .distinctBy { TitleIndex.fold(ReadTitleMatcher.keyOf(it.title)) }
    }
}
