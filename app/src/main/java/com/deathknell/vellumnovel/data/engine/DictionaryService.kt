package com.deathknell.vellumnovel.data.engine

import com.deathknell.vellumnovel.data.local.DictionaryCacheDao
import com.deathknell.vellumnovel.data.local.DictionaryCacheEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder

data class DictionaryResult(
    val word: String,
    val phonetic: String,
    val partOfSpeech: String,
    /** Up to three meanings, one a line. */
    val definition: String,
    val example: String
)

sealed interface LookUp {
    data class Found(val result: DictionaryResult) : LookUp
    data class NotFound(val word: String) : LookUp

    /** The word isn't kept on the phone and the dictionary can't be reached. */
    data object Offline : LookUp
    data object NotAWord : LookUp
}

/** English meanings. Every word that was looked up once stays on the phone. */
class DictionaryService(
    private val cacheDao: DictionaryCacheDao,
    private val httpClient: ResilientHttpClient
) {
    suspend fun lookUp(rawWord: String): LookUp {
        val word = normalize(rawWord)
        if (word.length < 2) return LookUp.NotAWord
        cacheDao.get(word)?.let {
            return LookUp.Found(DictionaryResult(it.word, it.phonetic, it.partOfSpeech, it.definition, it.example))
        }
        return try {
            val body = httpClient.getString(ADDRESS + URLEncoder.encode(word, "UTF-8"), maxRetries = 1)
            val found = parse(word, body) ?: return LookUp.NotFound(word)
            cacheDao.upsert(DictionaryCacheEntity(word, found.phonetic, found.partOfSpeech, found.definition, found.example))
            LookUp.Found(found)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e.message.orEmpty().startsWith("HTTP 404")) LookUp.NotFound(word) else LookUp.Offline
        }
    }

    companion object {
        private const val ADDRESS = "https://api.dictionaryapi.dev/api/v2/entries/en/"
        private val json = Json { ignoreUnknownKeys = true }
        private val NOT_IN_A_WORD = Regex("[^a-z'-]")

        fun normalize(raw: String): String = raw.lowercase()
            .replace('’', '\'')
            .replace(NOT_IN_A_WORD, "")
            .trim('\'', '-')
            .removeSuffix("'s")

        fun parse(word: String, body: String): DictionaryResult? {
            val entry = json.parseToJsonElement(body).jsonArray.firstOrNull()?.jsonObject ?: return null
            val meanings = entry["meanings"]?.jsonArray.orEmpty().map { it.jsonObject }
            val definitions = meanings.flatMap { m -> m["definitions"]?.jsonArray.orEmpty().map { it.jsonObject } }
            val texts = definitions.mapNotNull { it.text("definition") }.take(3)
            if (texts.isEmpty()) return null
            return DictionaryResult(
                word = entry.text("word") ?: word,
                phonetic = entry.text("phonetic")
                    ?: entry["phonetics"]?.jsonArray.orEmpty().firstNotNullOfOrNull { it.jsonObject.text("text") }.orEmpty(),
                partOfSpeech = meanings.firstOrNull()?.text("partOfSpeech").orEmpty(),
                definition = texts.joinToString("\n"),
                example = definitions.firstNotNullOfOrNull { it.text("example") }.orEmpty()
            )
        }

        private fun JsonObject.text(key: String): String? =
            this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    }
}
