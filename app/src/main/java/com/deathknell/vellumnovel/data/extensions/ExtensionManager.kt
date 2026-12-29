package com.deathknell.vellumnovel.data.extensions

import com.deathknell.vellumnovel.data.local.ExtensionRepoEntity
import com.deathknell.vellumnovel.data.local.InstalledExtensionEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.sources.SourceRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ExtensionManager(
    private val database: VellumDatabase,
    private val httpClient: ResilientHttpClient,
    private val sourceRegistry: SourceRegistry,
    private val appScope: CoroutineScope
) {
    private val _catalogByRepo = MutableStateFlow<Map<Long, List<VellumExtensionSpec>>>(emptyMap())
    val catalogByRepo: StateFlow<Map<Long, List<VellumExtensionSpec>>> = _catalogByRepo.asStateFlow()

    private val _syncingRepos = MutableStateFlow(false)
    val syncingRepos: StateFlow<Boolean> = _syncingRepos.asStateFlow()

    fun observeRepos(): Flow<List<ExtensionRepoEntity>> = database.extensionRepoDao().observeAll()

    fun observeInstalled(): Flow<List<InstalledExtensionEntity>> = database.installedExtensionDao().observeAll()

    fun seedCatalogForPreview(repoId: Long, specs: List<VellumExtensionSpec>) {
        _catalogByRepo.update { it + (repoId to specs) }
    }

    suspend fun addRepo(rawUrl: String): Result<ExtensionRepoEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val url = rawUrl.trim()
            require(url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)) {
                "Enter a valid http(s) repository JSON URL."
            }
            val payload = httpClient.getString(url, maxRetries = 1)
            val parsed = ExtensionRepoParser.parseRepoPayload(payload, fallbackName = hostName(url)).getOrThrow()
            val existing = database.extensionRepoDao().getByUrl(url)
            val entity = ExtensionRepoEntity(
                id = existing?.id ?: 0L,
                name = parsed.name,
                url = url,
                description = parsed.description,
                sourceCount = parsed.sources.size,
                lastSyncedAt = System.currentTimeMillis(),
                lastError = null,
                enabled = true
            )
            val savedId = database.extensionRepoDao().upsert(entity)
            val resolvedId = if (savedId > 0L) savedId else entity.id
            val finalEntity = entity.copy(id = resolvedId)
            _catalogByRepo.update { it + (resolvedId to parsed.sources) }
            finalEntity
        }
    }

    suspend fun refreshRepo(repo: ExtensionRepoEntity): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = httpClient.getString(repo.url, maxRetries = 1)
            val parsed = ExtensionRepoParser.parseRepoPayload(payload, fallbackName = repo.name).getOrThrow()
            database.extensionRepoDao().update(
                repo.copy(
                    name = parsed.name,
                    description = parsed.description,
                    sourceCount = parsed.sources.size,
                    lastSyncedAt = System.currentTimeMillis(),
                    lastError = null
                )
            )
            _catalogByRepo.update { it + (repo.id to parsed.sources) }
            parsed.sources.size
        }.onFailure { err ->
            runCatching {
                database.extensionRepoDao().update(
                    repo.copy(lastError = err.message ?: "Sync failed")
                )
            }
        }
    }

    suspend fun refreshAllRepos(): Pair<Int, Int> = withContext(Dispatchers.IO) {
        _syncingRepos.value = true
        try {
            val repos = database.extensionRepoDao().getAllOnce().filter { it.enabled }
            var synced = 0
            var totalSources = 0
            for (repo in repos) {
                refreshRepo(repo).onSuccess { count ->
                    synced++
                    totalSources += count
                }
            }
            synced to totalSources
        } finally {
            _syncingRepos.value = false
        }
    }

    suspend fun removeRepo(repo: ExtensionRepoEntity) = withContext(Dispatchers.IO) {
        database.extensionRepoDao().delete(repo)
        _catalogByRepo.update { it - repo.id }
    }

    suspend fun installSpec(spec: VellumExtensionSpec, repoUrl: String = ""): Result<InstalledExtensionEntity> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resolved = if (spec.isPointerOnly()) {
                    val raw = httpClient.getString(spec.specUrl, maxRetries = 1)
                    val remote = ExtensionRepoParser.decodeSpec(raw).getOrThrow()
                    remote.copy(
                        id = spec.normalizedId(),
                        name = remote.name.ifBlank { spec.name },
                        version = maxOf(remote.version, spec.version),
                        lang = remote.lang.ifBlank { spec.lang }
                    )
                } else {
                    spec.copy(
                        id = spec.normalizedId(),
                        baseUrl = spec.normalizedBaseUrl()
                    )
                }
                require(resolved.name.isNotBlank() && resolved.baseUrl.isNotBlank()) {
                    "Extension must have both a name and base URL."
                }
                val now = System.currentTimeMillis()
                val existing = database.installedExtensionDao().getById(resolved.id)
                val entity = InstalledExtensionEntity(
                    id = resolved.id,
                    name = resolved.name,
                    version = resolved.version,
                    lang = resolved.lang,
                    baseUrl = resolved.baseUrl,
                    repoUrl = repoUrl.ifBlank { existing?.repoUrl.orEmpty() },
                    specJson = ExtensionRepoParser.encodeSpec(resolved),
                    enabled = existing?.enabled ?: true,
                    installedAt = existing?.installedAt ?: now,
                    updatedAt = now
                )
                database.installedExtensionDao().upsert(entity)
                sourceRegistry.refreshDynamicSources()
                entity
            }
        }

    fun setEnabled(id: String, enabled: Boolean) {
        appScope.launch(Dispatchers.IO) {
            database.installedExtensionDao().setEnabled(id, enabled)
            sourceRegistry.refreshDynamicSources()
        }
    }

    suspend fun uninstall(id: String) = withContext(Dispatchers.IO) {
        database.installedExtensionDao().deleteById(id)
        sourceRegistry.refreshDynamicSources()
    }

    suspend fun importFromTextOrUrl(input: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = input.trim()
            require(trimmed.isNotEmpty()) { "Paste JSON content or a JSON URL first." }
            val rawJson = if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                httpClient.getString(trimmed, maxRetries = 1)
            } else {
                trimmed
            }
            val parsed = ExtensionRepoParser.parseRepoPayload(rawJson, fallbackName = "Imported").getOrThrow()
            val repoUrl = if (trimmed.startsWith("http", ignoreCase = true)) trimmed else ""
            var installedCount = 0
            for (spec in parsed.sources) {
                installSpec(spec, repoUrl = repoUrl).getOrThrow()
                installedCount++
            }
            installedCount
        }
    }

    fun exportSpecJson(entity: InstalledExtensionEntity): String =
        parseEntitySpec(entity)?.let { ExtensionRepoParser.encodeSpec(it) } ?: entity.specJson

    fun parseEntitySpec(entity: InstalledExtensionEntity): VellumExtensionSpec? =
        ExtensionRepoParser.decodeSpec(entity.specJson).getOrNull()

    suspend fun autoDetectSite(siteUrl: String): Result<Pair<VellumExtensionSpec, String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = siteUrl.trim().let {
                    if (it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)) it
                    else "https://$it"
                }
                val html = httpClient.getString(url, maxRetries = 1)
                ExtensionPresets.autoDetectSpec(url, html)
            }
        }

    suspend fun autoDetectNovelPage(
        novelUrl: String,
        currentSpec: VellumExtensionSpec
    ): Result<Pair<VellumExtensionSpec, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val url = novelUrl.trim().let {
                if (it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)) it
                else "https://$it"
            }
            val html = httpClient.getString(url, maxRetries = 1, headers = currentSpec.headers)
            ExtensionPresets.autoDetectFromNovelPage(url, html, currentSpec)
        }
    }

    suspend fun testSpec(spec: VellumExtensionSpec): ExtensionTestReport = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        try {
            require(spec.baseUrl.isNotBlank()) { "Base URL is required." }
            val source = DynamicJsonSource(
                spec.copy(id = spec.normalizedId(), baseUrl = spec.normalizedBaseUrl()),
                httpClient
            )
            val items = source.browse(page = 1)
            val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            if (items.isEmpty()) {
                return@withContext ExtensionTestReport(
                    success = false,
                    browseCount = 0,
                    sampleTitles = emptyList(),
                    coversFound = 0,
                    latencyMs = latency,
                    message = "Connected in ${latency}ms, but 0 items matched the list selector. Try another preset or adjust CSS selectors."
                )
            }
            val coversFound = items.count { !it.coverUrl.isNullOrBlank() }
            val chCount = runCatching {
                source.loadDetails(items.first()).chapters.size
            }.getOrDefault(0)
            val chapterNote = if (chCount > 0) " · $chCount chapters"
            else " · Tip: paste 1 novel URL in Step 2 to detect chapters"
            ExtensionTestReport(
                success = true,
                browseCount = items.size,
                sampleTitles = items.take(3).map { it.title },
                coversFound = coversFound,
                sampleChapterCount = chCount,
                latencyMs = latency,
                message = "Found ${items.size} novels ($coversFound covers) in ${latency}ms$chapterNote"
            )
        } catch (e: Exception) {
            val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            ExtensionTestReport(
                success = false,
                browseCount = 0,
                sampleTitles = emptyList(),
                coversFound = 0,
                latencyMs = latency,
                message = e.message ?: "Unable to reach source."
            )
        }
    }

    private fun hostName(url: String): String =
        runCatching { java.net.URI(url).host.orEmpty().removePrefix("www.") }
            .getOrDefault("Custom Repo")
            .ifBlank { "Custom Repo" }

    companion object {
        const val OFFICIAL_EXAMPLE_REPO_URL =
            "https://raw.githubusercontent.com/DeathKnell837/VellumNovel/main/docs/extensions/index.json"
    }
}
