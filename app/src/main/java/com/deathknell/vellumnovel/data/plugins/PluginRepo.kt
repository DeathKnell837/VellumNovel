package com.deathknell.vellumnovel.data.plugins

import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.network.SiteAnswerException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Finds the plugins behind a link the reader pastes. The app knows no list by itself: what is here is only
 * how LNReader's list looks and how a GitHub project's page leads to the list it publishes.
 */
class PluginRepo internal constructor(
    private val network: PluginNetwork,
    /** Reads what a plugin says about itself, closed in and without network. For links to a single plugin. */
    private val lookInside: suspend (code: String) -> PluginEntry
) {
    suspend fun open(link: String): PluginList {
        val pasted = link.trim().trim('<', '>', '"', '\'')
        val address = (if ("://" in pasted) pasted else "https://$pasted").toHttpUrlOrNull()
            ?.takeIf { '.' in it.host && ' ' !in pasted }
            ?: throw PlainException("That doesn't look like a link. Copy the whole address, starting with https://.")
        val project = address.takeIf { it.host == "github.com" || it.host == "www.github.com" }?.pathSegments?.filter { it.isNotEmpty() }
        if (project != null && project.size >= 2) {
            val (owner, name) = project
            val rest = project.drop(2)
            // A link to one file on GitHub shows a page around it. The file itself is at another address.
            if (rest.size >= 3 && rest[0] in setOf("blob", "raw")) return read(raw(owner, name.removeSuffix(".git"), rest.drop(1).joinToString("/")), pasted)
            return findInProject(owner, name.removeSuffix(".git"), rest.takeIf { it.size >= 2 && it[0] == "tree" }?.drop(1)?.joinToString("/"), pasted)
        }
        return read(address, pasted)
    }

    private suspend fun read(address: HttpUrl, link: String): PluginList {
        if (address.encodedPath.endsWith(".js", ignoreCase = true)) {
            val code = downloadCode(address.toString())
            val entry = lookInside(code).copy(url = address.toString())
            return PluginList(address.toString(), link, entry.name, address.toString(), listOf(entry), loadedAt = System.currentTimeMillis())
        }
        val got = network.download(address.toString(), MAX_LIST_BYTES, address.host)
        return parse(ResilientHttpClient.decodeSmart(got.body, got.contentType), address, link)
    }

    private suspend fun findInProject(owner: String, name: String, branch: String?, link: String): PluginList {
        val branches = if (branch != null) listOf(branch) else publishedBranches(owner, name) + "HEAD"
        for (b in branches) {
            for (path in LIST_PATHS) {
                val address = raw(owner, name, "$b/$path")
                try {
                    return read(address, link)
                } catch (e: SiteAnswerException) {
                    if (e.code != 404) throw e
                }
            }
        }
        throw PlainException("The app can't find a plugin list in that project. If you know the link to its plugins.min.json, paste that.", PlainError.Kind.NOT_FOUND)
    }

    /** Projects made like LNReader's publish on branches called plugins/v1.0.0 and so on. The newest first. */
    private suspend fun publishedBranches(owner: String, name: String): List<String> {
        val named = try {
            val answer = network.download("https://api.github.com/repos/$owner/$name/git/matching-refs/heads/plugins", MAX_LIST_BYTES, "GitHub")
            (Json.parseToJsonElement(String(answer.body)) as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.text("ref") }
        } catch (e: SiteAnswerException) {
            if (e.code == 404) throw PlainException("GitHub has no such project, or it is private. Check the link.", PlainError.Kind.NOT_FOUND, e)
            // GitHub counts requests per address and may say no for an hour. Git's own list of branches still opens.
            val answer = network.download("https://github.com/$owner/$name.git/info/refs?service=git-upload-pack", MAX_LIST_BYTES, "GitHub")
            Regex("refs/heads/plugins[^\\s\\u0000]*").findAll(String(answer.body)).map { it.value }.toList()
        } catch (e: kotlinx.serialization.SerializationException) {
            emptyList()
        }
        return named.map { it.removePrefix("refs/heads/") }
            .filter { it == "plugins" || it.startsWith("plugins/") }
            .distinct()
            .sortedWith { a, b -> PluginVersion.compare(b.substringAfter('/', "0"), a.substringAfter('/', "0")) }
            .take(3)
    }

    private fun raw(owner: String, name: String, path: String): HttpUrl =
        "https://raw.githubusercontent.com/$owner/$name/$path".toHttpUrlOrNull() ?: throw PlainException("That doesn't look like a link.")

    internal suspend fun downloadCode(url: String): String {
        val got = network.download(url, MAX_CODE_BYTES, "The plugin")
        val code = String(got.body, Charsets.UTF_8).removePrefix("\uFEFF")
        if (code.isBlank() || code.trimStart().startsWith("<")) {
            throw PlainException("That link doesn't lead to a plugin, but to a web page.", PlainError.Kind.SITE_CHANGED)
        }
        return code
    }

    companion object {
        private const val MAX_LIST_BYTES = 8L * 1024 * 1024
        internal const val MAX_CODE_BYTES = 2L * 1024 * 1024
        private const val MAX_ENTRIES = 5_000
        private val LIST_PATHS = listOf(".dist/plugins.min.json", ".dist/plugins.json", "plugins.min.json", "plugins.json")
        private val ID = Regex("[A-Za-z0-9_][A-Za-z0-9._-]{0,79}")
        private val UNSEEN = Regex("[\\p{Cc}\\p{Cf}]")

        internal fun isGoodId(id: String) = ID.matches(id) && ".." !in id

        /** github.com/owner/name for everything a GitHub project publishes, else the address of the list. */
        internal fun listId(address: HttpUrl): String {
            val parts = address.pathSegments.filter { it.isNotEmpty() }
            val gitHub = address.host in setOf("raw.githubusercontent.com", "github.com", "www.github.com")
            return if (gitHub && parts.size >= 2) "github.com/${parts[0]}/${parts[1].removeSuffix(".git")}".lowercase() else address.toString()
        }

        internal fun parse(text: String, address: HttpUrl, link: String): PluginList {
            val start = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
            if (start.startsWith("<")) {
                throw PlainException("That link opens a web page, not a plugin list. Look on the page for a link that ends in .json, and paste that.", PlainError.Kind.SITE_CHANGED)
            }
            val root = runCatching { Json.parseToJsonElement(start) }.getOrNull()
            val items = root as? JsonArray ?: (root as? JsonObject)?.get("plugins") as? JsonArray
                ?: throw PlainException("That link doesn't lead to a plugin list.", PlainError.Kind.SITE_CHANGED)
            val good = items.take(MAX_ENTRIES).mapNotNull { item -> (item as? JsonObject)?.let { entry(it, address) } }
            if (good.isEmpty()) {
                throw PlainException(
                    if (items.isEmpty()) "That plugin list is empty." else "The app can't read any plugin in that list. It may be made for another app.",
                    PlainError.Kind.SITE_CHANGED
                )
            }
            // Twice the same id: the newer one counts.
            val entries = LinkedHashMap<String, PluginEntry>()
            good.forEach { e -> entries.merge(e.id, e) { a, b -> if (PluginVersion.isNewer(b.version, a.version)) b else a } }
            val id = listId(address)
            val title = if (id.startsWith("github.com/")) id.removePrefix("github.com/") else address.host
            return PluginList(id, link, title, address.toString(), entries.values.toList(), items.size - good.size, System.currentTimeMillis())
        }

        private fun entry(o: JsonObject, list: HttpUrl): PluginEntry? {
            val id = o.text("id").takeIf(::isGoodId) ?: return null
            val name = o.text("name").clean(100).ifEmpty { return null }
            val site = o.text("site").takeIf { siteHost(it) != null } ?: return null
            val url = o.text("url").let { list.resolve(it) }?.takeIf { o.text("url").isNotEmpty() } ?: return null
            val version = o.text("version").clean(40).ifEmpty { "0" }
            val icon = o.text("iconUrl").ifEmpty { null }?.let { list.resolve(it) }?.toString().orEmpty()
            return PluginEntry(id, name, site, o.text("lang").clean(60), version, url.toString(), icon, o.text("customJS").isNotEmpty())
        }

        /** The host of a plugin's site, or null when it is no web address the app would open. */
        internal fun siteHost(site: String): String? = site.trim().toHttpUrlOrNull()?.takeIf(PublicAddresses::allowsUrl)?.host

        private fun JsonObject.text(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
        private fun String.clean(max: Int): String = replace(UNSEEN, "").trim().take(max)
    }
}
