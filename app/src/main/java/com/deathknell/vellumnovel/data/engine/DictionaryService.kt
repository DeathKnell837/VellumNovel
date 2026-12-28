package com.deathknell.vellumnovel.data.engine

import com.deathknell.vellumnovel.data.local.DictionaryCacheDao
import com.deathknell.vellumnovel.data.local.DictionaryCacheEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder

data class DictionaryResult(
    val word: String,
    val phonetic: String,
    val partOfSpeech: String,
    val definition: String,
    val example: String
)

class DictionaryService(
    private val cacheDao: DictionaryCacheDao,
    private val httpClient: ResilientHttpClient
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun lookup(rawWord: String): Result<DictionaryResult> {
        val clean = rawWord.lowercase().replace(Regex("[^a-z'-]"), "").trim('\'', '-')
        if (clean.length < 2) return Result.failure(IllegalArgumentException("Select a valid word"))

        cacheDao.get(clean)?.let { cached ->
            return Result.success(
                DictionaryResult(
                    word = cached.word,
                    phonetic = cached.phonetic,
                    partOfSpeech = cached.partOfSpeech,
                    definition = cached.definition,
                    example = cached.example
                )
            )
        }

        return runCatching {
            val encoded = URLEncoder.encode(clean, "UTF-8")
            val body = httpClient.getString(
                "https://api.dictionaryapi.dev/api/v2/entries/en/$encoded",
                maxRetries = 1
            )
            val root = json.parseToJsonElement(body).jsonArray
            val entry = root.firstOrNull()?.jsonObject ?: error("No definition found")
            val word = entry["word"]?.jsonPrimitive?.content ?: clean
            val phonetic = entry["phonetic"]?.jsonPrimitive?.content
                ?: entry["phonetics"]?.jsonArray
                    ?.firstNotNullOfOrNull { it.jsonObject["text"]?.jsonPrimitive?.content?.takeIf { t -> t.isNotBlank() } }
                ?: ""
            val meaning = entry["meanings"]?.jsonArray?.firstOrNull()?.jsonObject
            val partOfSpeech = meaning?.get("partOfSpeech")?.jsonPrimitive?.content.orEmpty()
            val defObj = meaning?.get("definitions")?.jsonArray?.firstOrNull()?.jsonObject
            val definition = defObj?.get("definition")?.jsonPrimitive?.content ?: "No definition available."
            val example = defObj?.get("example")?.jsonPrimitive?.content.orEmpty()

            cacheDao.upsert(
                DictionaryCacheEntity(
                    word = clean,
                    phonetic = phonetic,
                    partOfSpeech = partOfSpeech,
                    definition = definition,
                    example = example
                )
            )
            DictionaryResult(word, phonetic, partOfSpeech, definition, example)
        }
    }
}
