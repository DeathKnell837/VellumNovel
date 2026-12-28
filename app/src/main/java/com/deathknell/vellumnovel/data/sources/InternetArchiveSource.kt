package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder

class InternetArchiveSource(
    private val httpClient: ResilientHttpClient
) : NovelSource {

    override val meta = SourceMeta(
        id = "internet_archive",
        displayName = "Internet Archive PD",
        shortName = "Archive",
        badge = "PD EPUB",
        description = "Public-domain collections on Archive.org filtered strictly to open EPUB editions.",
        healthCheckUrl = "https://archive.org/advancedsearch.php?q=mediatype:texts+AND+collection:gutenberg+AND+format:EPUB&rows=1&output=json"
    )

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun browse(page: Int): List<NovelEntity> = queryArchive(null, page)

    override suspend fun search(query: String, page: Int): List<NovelEntity> = queryArchive(query.trim(), page)

    private suspend fun queryArchive(query: String?, page: Int): List<NovelEntity> {
        val baseFilter = "mediatype:texts AND (collection:gutenberg OR collection:standardebooks OR licenseurl:*publicdomain*) AND format:EPUB"
        val fullQuery = if (!query.isNullOrBlank()) "($baseFilter) AND ($query)" else baseFilter
        val encoded = URLEncoder.encode(fullQuery, "UTF-8")
        val url = "https://archive.org/advancedsearch.php?q=$encoded" +
            "&fl[]=identifier&fl[]=title&fl[]=creator&fl[]=description&fl[]=downloads" +
            "&sort[]=downloads+desc&rows=20&page=$page&output=json"
        val body = httpClient.getString(url, meta.id, meta.displayName)
        return parseSearchJson(body)
    }

    override suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails {
        val id = novel.externalId
        val bestFile = findBestFile(id)
        val downloadUrl = bestFile?.let { "https://archive.org/download/$id/${URLEncoder.encode(it, "UTF-8").replace("+", "%20")}" }
        val updated = novel.copy(
            epubUrl = if (bestFile?.endsWith(".epub", ignoreCase = true) == true) downloadUrl else null,
            sourceUrl = "https://archive.org/details/$id"
        )
        return RemoteNovelDetails(
            novel = updated,
            chapters = listOf(
                RemoteChapterRef(
                    index = 0,
                    title = if (bestFile?.endsWith(".epub", ignoreCase = true) == true) "Archive Public Domain EPUB" else "Archive Full Text",
                    sourceUrl = downloadUrl ?: updated.sourceUrl
                )
            )
        )
    }

    override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String {
        val id = novel.externalId
        val txtFile = findBestFile(id, preferEpub = false) ?: error("No readable text file found in Archive item $id")
        val url = "https://archive.org/download/$id/${URLEncoder.encode(txtFile, "UTF-8").replace("+", "%20")}"
        return httpClient.getString(url, meta.id, meta.displayName, maxRetries = 1)
    }

    override suspend fun downloadFullEpub(novel: NovelEntity): ByteArray? {
        val id = novel.externalId
        val epubFile = findBestFile(id, preferEpub = true)?.takeIf { it.endsWith(".epub", ignoreCase = true) }
            ?: return null
        val url = "https://archive.org/download/$id/${URLEncoder.encode(epubFile, "UTF-8").replace("+", "%20")}"
        val bytes = runCatching {
            httpClient.getBytes(url, meta.id, meta.displayName, maxRetries = 1).first
        }.getOrNull()
        return if (bytes != null && bytes.size > 200 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) bytes else null
    }

    private suspend fun findBestFile(identifier: String, preferEpub: Boolean = true): String? {
        val url = "https://archive.org/metadata/$identifier/files"
        val body = runCatching { httpClient.getString(url, meta.id, meta.displayName, maxRetries = 1) }.getOrNull()
            ?: return null
        return pickBestFilename(body, preferEpub)
    }

    fun parseSearchJson(body: String): List<NovelEntity> {
        return runCatching {
            val root = json.parseToJsonElement(body).jsonObject
            val docs = root["response"]?.jsonObject?.get("docs")?.jsonArray ?: return emptyList()
            docs.mapNotNull { el ->
                val obj = el.jsonObject
                val id = obj["identifier"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val title = obj["title"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val creator = obj["creator"]?.let { c ->
                    runCatching { c.jsonPrimitive.content }.getOrElse {
                        runCatching { c.jsonArray.firstOrNull()?.jsonPrimitive?.content }.getOrNull()
                    }
                } ?: "Public Domain"
                val desc = obj["description"]?.let { d ->
                    runCatching { d.jsonPrimitive.content }.getOrNull()
                }.orEmpty().take(350)
                NovelEntity(
                    id = "${meta.id}_$id",
                    sourceId = meta.id,
                    externalId = id,
                    title = title,
                    author = creator,
                    synopsis = desc.ifBlank { "Public domain text hosted by the Internet Archive." },
                    coverUrl = "https://archive.org/services/img/$id",
                    tagsCsv = "Internet Archive,Public Domain",
                    status = "Completed",
                    sourceUrl = "https://archive.org/details/$id"
                )
            }
        }.getOrDefault(emptyList())
    }

    fun pickBestFilename(metadataFilesJson: String, preferEpub: Boolean = true): String? {
        return runCatching {
            val arr = json.parseToJsonElement(metadataFilesJson).jsonObject["result"]?.jsonArray ?: return null
            val names = arr.mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.content }
            val epubs = names.filter { it.endsWith(".epub", ignoreCase = true) && !it.endsWith("_meta.epub", true) }
            val txts = names.filter { it.endsWith(".txt", ignoreCase = true) && !it.contains("_meta", true) && !it.contains("djvu", true) }
            if (preferEpub) {
                epubs.firstOrNull { it.contains("images", ignoreCase = true) }
                    ?: epubs.firstOrNull()
                    ?: txts.firstOrNull()
            } else {
                txts.firstOrNull() ?: epubs.firstOrNull()
            }
        }.getOrNull()
    }
}
