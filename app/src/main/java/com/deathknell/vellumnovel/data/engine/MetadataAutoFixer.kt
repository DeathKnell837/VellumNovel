package com.deathknell.vellumnovel.data.engine

import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder

class MetadataAutoFixer(
    private val httpClient: ResilientHttpClient
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun enrich(novel: NovelEntity): NovelEntity {
        val query = URLEncoder.encode(novel.title.trim(), "UTF-8")
        val url = "https://openlibrary.org/search.json?q=$query&limit=3&fields=title,author_name,cover_i,subject,first_publish_year"
        val body = runCatching {
            httpClient.getString(url, maxRetries = 1)
        }.getOrNull() ?: return novel

        return runCatching {
            val root = json.parseToJsonElement(body).jsonObject
            val docs = root["docs"]?.jsonArray ?: return novel
            val best = docs.firstOrNull()?.jsonObject ?: return novel

            val coverId = best["cover_i"]?.jsonPrimitive?.intOrNull
            val newCover = if (novel.effectiveCover == null && coverId != null) {
                "https://covers.openlibrary.org/b/id/$coverId-L.jpg"
            } else {
                novel.coverUrl
            }
            val newAuthor = if (novel.author.isBlank() || novel.author == "Unknown Author" || novel.author == "Local Import") {
                best["author_name"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.content ?: novel.author
            } else {
                novel.author
            }
            val newTags = if (novel.tagsCsv.isBlank() || novel.tagsCsv.startsWith("Local")) {
                best["subject"]?.jsonArray?.take(4)?.mapNotNull { it.jsonPrimitive.content }?.joinToString(",")
                    ?.ifBlank { novel.tagsCsv } ?: novel.tagsCsv
            } else {
                novel.tagsCsv
            }
            val year = best["first_publish_year"]?.jsonPrimitive?.intOrNull
            val newSynopsis = if (novel.synopsis.isBlank() && year != null) {
                "First published in $year."
            } else {
                novel.synopsis
            }

            novel.copy(
                coverUrl = newCover,
                author = newAuthor,
                tagsCsv = newTags,
                synopsis = newSynopsis,
                autoFixApplied = true,
                updatedAt = System.currentTimeMillis()
            )
        }.getOrDefault(novel)
    }
}
