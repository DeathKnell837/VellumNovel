package com.deathknell.vellumnovel.data.extensions

import com.deathknell.vellumnovel.data.local.ExtensionRepoEntity
import com.deathknell.vellumnovel.data.local.InstalledExtensionEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.sources.SourceRegistry
import org.jsoup.Jsoup
import com.deathknell.vellumnovel.data.sources.SourceTrial
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ExtensionManager(
    private val database: VellumDatabase,
    private val httpClient: ResilientHttpClient,
    private val sourceRegistry: SourceRegistry,
    private val appScope: CoroutineScope,
    /** Keeps what each added list offers, so the lists are still there after the app was closed. */
    private val catalogDir: File? = null
) {
    private val _catalogByRepo = MutableStateFlow<Map<Long, List<VellumExtensionSpec>>>(emptyMap())
    val catalogByRepo: StateFlow<Map<Long, List<VellumExtensionSpec>>> = _catalogByRepo.asStateFlow()

    private val _syncingRepos = MutableStateFlow(false)
    val syncingRepos: StateFlow<Boolean> = _syncingRepos.asStateFlow()

    init {
        appScope.launch(Dispatchers.IO) { loadSavedCatalogs() }
    }

    private suspend fun loadSavedCatalogs() {
        val dir = catalogDir ?: return
        for (repo in database.extensionRepoDao().getAllOnce()) {
            val saved = runCatching { ExtensionRepoParser.parseRepoPayload(File(dir, "${repo.id}.json").readText()).getOrThrow() }.getOrNull()
            if (saved != null) _catalogByRepo.update { if (repo.id in it) it else it + (repo.id to saved.sources) }
        }
    }

    private fun keepCatalog(repoId: Long, index: ExtensionRepoIndex) {
        _catalogByRepo.update { it + (repoId to index.sources) }
        val dir = catalogDir ?: return
        runCatching {
            dir.mkdirs()
            // Written beside the old one first, so a crash can't leave half a file.
            val part = File(dir, "$repoId.part")
            part.writeText(ExtensionRepoParser.json.encodeToString(ExtensionRepoIndex.serializer(), index))
            part.renameTo(File(dir, "$repoId.json"))
        }
    }

    fun observeRepos(): Flow<List<ExtensionRepoEntity>> = database.extensionRepoDao().observeAll()

    fun observeInstalled(): Flow<List<InstalledExtensionEntity>> = database.installedExtensionDao().observeAll()

    fun seedCatalogForPreview(repoId: Long, specs: List<VellumExtensionSpec>) {
        _catalogByRepo.update { it + (repoId to specs) }
    }

    suspend fun addRepo(rawUrl: String): Result<ExtensionRepoEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val url = rawUrl.trim()
            if (!looksLikeAddress(url)) throw PlainException(NOT_AN_ADDRESS)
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
            keepCatalog(resolvedId, parsed)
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
            keepCatalog(repo.id, parsed)
            parsed.sources.size
        }.onFailure { err ->
            runCatching {
                database.extensionRepoDao().update(
                    repo.copy(lastError = PlainError.of(err))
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
        catalogDir?.let { File(it, "${repo.id}.json").delete() }
    }

    /** The whole source, also when a list only holds the address of its file. */
    private suspend fun resolveSpec(spec: VellumExtensionSpec): VellumExtensionSpec =
        if (spec.isPointerOnly()) {
            val raw = httpClient.getString(spec.specUrl, maxRetries = 1)
            val remote = ExtensionRepoParser.decodeSpec(raw).getOrThrow()
            remote.copy(
                id = spec.normalizedId(),
                name = remote.name.ifBlank { spec.name },
                version = maxOf(remote.version, spec.version),
                lang = remote.lang.ifBlank { spec.lang }
            )
        } else {
            spec.copy(id = spec.normalizedId(), baseUrl = spec.normalizedBaseUrl())
        }

    suspend fun installSpec(spec: VellumExtensionSpec, repoUrl: String = ""): Result<InstalledExtensionEntity> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resolved = resolveSpec(spec)
                if (resolved.name.isBlank() || resolved.baseUrl.isBlank()) throw PlainException(ExtensionRepoParser.NOT_A_SOURCE)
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
            if (trimmed.isEmpty()) throw PlainException(NOT_AN_ADDRESS)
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

    /**
     * Adds whatever is at [rawUrl]: one source, a list to pick sources from, or a novel site the app
     * can read by itself.
     */
    suspend fun addFromAddress(rawUrl: String, anyway: Boolean = false): Result<AddedSource> = withContext(Dispatchers.IO) {
        runCatching {
            val typed = rawUrl.trim()
            if ('.' !in typed || typed.any { it.isWhitespace() }) throw PlainException(NOT_AN_ADDRESS)
            val url = if (looksLikeAddress(typed)) typed else "https://$typed"
            val payload = httpClient.getString(url, sourceDisplayName = hostName(url), maxRetries = 1)
            if (payload.trimStart('\uFEFF', ' ', '\n', '\r').firstOrNull() in setOf('{', '[')) {
                val index = ExtensionRepoParser.parseRepoPayload(payload, fallbackName = hostName(url)).getOrThrow()
                if (index.sources.size == 1) tryAndAdd(resolveSpec(index.sources[0]), url, anyway)
                else addRepo(url).getOrThrow().let { AddedSource.Several(it.id, it.name, it.sourceCount) }
            } else {
                val (spec, _) = ExtensionPresets.autoDetectSpec(url, payload)
                val tracksOnly = SourceTrial.saysItOnlyTracks(Jsoup.parse(payload).body().text())
                tryAndAdd(spec, "", anyway, guessed = true, tracksOnly = tracksOnly)
            }
        }
    }

    /**
     * Reads the list, a novel, its chapters and one real chapter before a site is added. [guessed] is for a
     * site the app worked out by itself: then a novel's page may show better where its chapters are.
     */
    private suspend fun tryAndAdd(
        first: VellumExtensionSpec, listUrl: String, anyway: Boolean, guessed: Boolean = false, tracksOnly: Boolean = false
    ): AddedSource {
        var spec = first.copy(id = first.normalizedId(), baseUrl = first.normalizedBaseUrl())
        var trial = SourceTrial.run(DynamicJsonSource(spec, httpClient))
        if (guessed && !tracksOnly && !trial.trackingOnly && trial.failedAt == SourceTrial.Step.CHAPTERS) {
            val better = betterFromNovel(spec)
            if (better != null && better != spec) {
                val again = SourceTrial.run(DynamicJsonSource(better, httpClient))
                if (again.works || (again.failedAt ?: SourceTrial.Step.LIST) > SourceTrial.Step.CHAPTERS) {
                    spec = better
                    trial = again
                }
            }
        }
        if (tracksOnly && trial.failedAt != SourceTrial.Step.LIST) trial = trial.copy(failedAt = SourceTrial.Step.CHAPTERS, trackingOnly = true)
        if (trial.failedAt == SourceTrial.Step.LIST && trial.error == null) {
            throw PlainException("The app can't find any novels on that page. If someone made a source file for this site, add that instead.")
        }
        if (trial.failedAt == SourceTrial.Step.LIST) trial.error?.let { throw it }
        if (!trial.works && !anyway) return AddedSource.Doubtful(spec.name, trial)
        val saved = installSpec(spec, listUrl).getOrThrow()
        sourceRegistry.keepTrial(saved.id, saved.name, trial)
        return AddedSource.One(saved.name, trial)
    }

    private suspend fun betterFromNovel(spec: VellumExtensionSpec): VellumExtensionSpec? = try {
        DynamicJsonSource(spec, httpClient).browse(1).firstOrNull()?.sourceUrl?.let { page ->
            ExtensionPresets.autoDetectFromNovelPage(page, httpClient.getString(page, maxRetries = 1, headers = spec.headers), spec).first
        }
    } catch (e: java.io.IOException) {
        null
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
            if (spec.baseUrl.isBlank()) throw PlainException(NOT_AN_ADDRESS)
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
                message = PlainError.of(e)
            )
        }
    }

    private fun hostName(url: String): String =
        runCatching { java.net.URI(url).host.orEmpty().removePrefix("www.") }
            .getOrDefault("Custom Repo")
            .ifBlank { "Custom Repo" }

    companion object {
        private const val NOT_AN_ADDRESS = "That doesn't look like a web address. It should start with https://"

        private fun looksLikeAddress(s: String) =
            s.startsWith("http://", ignoreCase = true) || s.startsWith("https://", ignoreCase = true)
    }
}

/** What adding an address brought in. */
sealed interface AddedSource {
    data class One(val name: String, val trial: SourceTrial? = null) : AddedSource

    /** Nothing was added yet: a part of the site didn't work, and the reader decides. */
    data class Doubtful(val name: String, val trial: SourceTrial) : AddedSource
    data class Several(val listId: Long, val name: String, val count: Int) : AddedSource
}
