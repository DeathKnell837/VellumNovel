package com.deathknell.vellumnovel.data.taste

import com.deathknell.vellumnovel.data.local.ReadTitleEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

object ReadTitleMatcher {
    private val siteSuffix = Regex("\\s*[|\\u2013\\u2014-]\\s*(novel\\s?ping|novel\\s?bin|lib\\s?read|web\\s?novel|scribble\\s?hub|royal\\s?road|[a-z0-9]+\\.(com|net|org|me|io))\\s*$", RegexOption.IGNORE_CASE)
    private val brackets = Regex("[(\\[{][^)\\]}]*[)\\]}]")
    private val apostrophes = Regex("['\\u2018\\u2019`]")
    private val notWord = Regex("[^\\p{L}\\p{N}]+")

    /** "The Devil's Cage | NovelPing" and "devils cage" give the same key. */
    fun keyOf(title: String): String {
        val base = title.replace(siteSuffix, "")
            .replace(brackets, " ")
            .replace(apostrophes, "")
            .lowercase()
            .replace(notWord, " ")
            .trim()
        val noArticle = base.removePrefix("the ").removePrefix("a ").removePrefix("an ").trim()
        return noArticle.ifEmpty { base }
    }
}

/** The already-read list. Discover and search use [keys] to leave novels out. */
class ReadTitleRepository(private val db: VellumDatabase, appScope: CoroutineScope) {
    val keys: StateFlow<Set<String>> = db.readTitleDao().observeAll()
        .map { list -> list.mapTo(HashSet()) { it.titleKey } as Set<String> }
        .stateIn(appScope, SharingStarted.Eagerly, emptySet())

    fun isRead(title: String): Boolean = ReadTitleMatcher.keyOf(title) in keys.value

    suspend fun add(titles: List<String>, origin: String = "MANUAL"): Int {
        val before = db.readTitleDao().getAllOnce().mapTo(HashSet()) { it.titleKey }
        val items = titles.map { it.trim() }.filter { it.isNotEmpty() }
            .map { ReadTitleEntity(titleKey = ReadTitleMatcher.keyOf(it), title = it, origin = origin) }
            .filter { it.titleKey.isNotEmpty() && it.titleKey !in before }
            .distinctBy { it.titleKey }
        if (items.isNotEmpty()) db.readTitleDao().upsertAll(items)
        return items.size
    }

    suspend fun remove(titleKey: String) = db.readTitleDao().deleteByKey(titleKey)
}
