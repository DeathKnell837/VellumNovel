package com.deathknell.vellumnovel.data.engine

import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.net.URLEncoder

/** Looks up a missing cover or author of an imported book at Open Library. Only a sure match is used. */
class MetadataAutoFixer(
    private val httpClient: ResilientHttpClient
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun enrich(novel: NovelEntity): NovelEntity {
        val needsAuthor = novel.author.lowercase() in NO_AUTHOR
        if (novel.effectiveCover != null && !needsAuthor) return novel
        val query = URLEncoder.encode(novel.title.trim(), "UTF-8")
        val body = try {
            httpClient.getString("https://openlibrary.org/search.json?title=$query&limit=5&fields=title,author_name,cover_i", maxRetries = 1)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return novel
        }
        return pick(novel, body)
    }

    fun pick(novel: NovelEntity, body: String): NovelEntity {
        val needsAuthor = novel.author.lowercase() in NO_AUTHOR
        val docs = runCatching { json.parseToJsonElement(body).jsonObject["docs"] as? JsonArray }.getOrNull() ?: return novel
        val matches = docs.mapNotNull { it as? JsonObject }.filter { plain((it["title"] as? JsonPrimitive)?.contentOrNull) == plain(novel.title) }
        fun authors(o: JsonObject) = (o["author_name"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        // Many books share a title. Without a known author the title has to be a long one to count.
        val best = matches.firstOrNull { o ->
            if (needsAuthor) plain(novel.title).length >= 14 else authors(o).any { plain(it) == plain(novel.author) }
        } ?: return novel
        val cover = (best["cover_i"] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 }
        return novel.copy(
            coverUrl = if (novel.effectiveCover == null && cover != null) "https://covers.openlibrary.org/b/id/$cover-L.jpg" else novel.coverUrl,
            author = if (needsAuthor) authors(best).firstOrNull() ?: novel.author else novel.author
        )
    }

    private fun JsonArray?.orEmpty() = this ?: JsonArray(emptyList())
    private fun plain(s: String?) = s.orEmpty().lowercase().filter { it.isLetterOrDigit() }

    private companion object {
        val NO_AUTHOR = setOf("", "unknown author", "unknown", "local import")
    }
}
