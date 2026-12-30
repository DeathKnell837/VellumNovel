package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.parser.Parser
import java.net.URLEncoder

/**
 * Project Gutenberg, through the catalog it offers to reading apps (OPDS). Its terms ask an app to name
 * itself with an address where its makers can be reached, and to ask for no more than a person would:
 * one page of a list at a time, and a book's own page only when it is opened.
 */
class GutenbergSource(
    private val httpClient: ResilientHttpClient,
    /** Web page or e-mail address that Project Gutenberg can write to. Everyone who looks can see it. */
    contact: String
) : NovelSource {

    private val names = mapOf("User-Agent" to "VellumNovel (+$contact)")

    override val meta = SourceMeta(
        id = ID,
        displayName = "Project Gutenberg",
        shortName = "Gutenberg",
        badge = "PG",
        description = "Classic books that are free in the United States. Elsewhere, check your own country's rules.",
        healthCheckUrl = LIST,
        accentColorHex = 0xFF0E7490L,
        iconLabel = "PG",
        webUrl = BASE,
        orderBys = listOf(
            SourceFilterOption("Most popular", "downloads"), SourceFilterOption("Newest", "release_date"), SourceFilterOption("Surprise me", "random")
        )
    )

    private suspend fun feed(url: String): Document =
        Jsoup.parse(httpClient.getString(url, meta.id, meta.displayName, maxRetries = 0, headers = names), url, Parser.xmlParser())

    override suspend fun browse(page: Int): List<NovelEntity> = browseFiltered(page, "downloads", null)

    override suspend fun browseFiltered(page: Int, orderBy: String?, tag: String?): List<NovelEntity> =
        parseList(feed("$LIST?sort_order=${orderBy?.ifBlank { null } ?: "downloads"}${from(page)}"))

    override suspend fun search(query: String, page: Int): List<NovelEntity> {
        val pasted = PAGE.find(query)?.groupValues?.get(1)
        if (pasted != null) return if (page <= 1) listOf(loadDetails(stub(pasted)).novel) else emptyList()
        return parseList(feed("$LIST?query=${URLEncoder.encode(query.trim(), "UTF-8")}${from(page)}"))
    }

    override suspend fun discover(query: DiscoverQuery): DiscoverPage {
        // Subjects here are library words, which don't match the tags people pick.
        if (query.anyTags.isNotEmpty()) return DiscoverPage(emptyList(), hasMore = false)
        val doc = feed("$LIST?sort_order=${if (query.sort == DiscoverSort.NEWEST) "release_date" else "downloads"}${from(query.page)}")
        return DiscoverPage(parseList(doc), setOf("completed"), hasMore = doc.selectFirst("feed > link[rel=next]") != null)
    }

    override suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails {
        val book = parseBook(feed("$BASE/ebooks/${novel.externalId}.opds"), novel)
        return RemoteNovelDetails(book, listOf(RemoteChapterRef(0, "Whole book", book.epubUrl.orEmpty())))
    }

    override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String =
        throw PlainException("This is a whole book. Save it on your phone first, then open it.")

    override suspend fun downloadFullEpub(novel: NovelEntity): ByteArray? {
        val url = novel.epubUrl ?: return null
        val bytes = httpClient.getBytes(url, meta.id, meta.displayName, maxRetries = 0, headers = names).first
        return bytes.takeIf { it.size > 200 && it[0] == 'P'.code.toByte() && it[1] == 'K'.code.toByte() }
    }

    fun parseList(doc: Document): List<NovelEntity> = doc.select("feed > entry").mapNotNull { entry ->
        // The feed also holds links to authors, subjects and the site's own news.
        val id = BOOK.find(entry.selectFirst("id")?.text().orEmpty())?.groupValues?.get(1) ?: return@mapNotNull null
        val by = entry.selectFirst("content")?.text()?.trim().orEmpty()
        stub(id).copy(
            title = entry.selectFirst("title")?.text()?.trim().orEmpty(),
            author = if (by.isEmpty() || by.endsWith(" downloads")) "Unknown Author" else by
        )
    }

    fun parseBook(doc: Document, novel: NovelEntity): NovelEntity {
        val entries = doc.select("feed > entry")
        // The same book comes twice, without pictures first.
        val entry = entries.lastOrNull { it.selectFirst(EPUB) != null } ?: throw PlainException("Project Gutenberg has no book file for this one that the app can open.")
        val file = entry.select(EPUB).let { all -> all.firstOrNull { it.attr("href").endsWith(".epub3.images") } ?: all.first()!! }
        val about = entry.select("content p").map { it.text().trim() }.firstOrNull { it.startsWith("Summary:") }?.removePrefix("Summary:")?.trim()
        return novel.copy(
            title = entry.selectFirst("title")?.text()?.trim()?.ifBlank { null } ?: novel.title,
            author = entry.select("author > name").map { nameOf(it.text()) }.distinct().joinToString(", ").ifBlank { novel.author },
            synopsis = about ?: novel.synopsis,
            tagsCsv = entry.select("category[scheme$=LCSH]").map { it.attr("term").substringBefore(" -- ").replace(',', ' ').replace("  ", " ").trim() }
                .filter { it.isNotEmpty() }.distinct().take(8).joinToString(","),
            status = "Completed",
            epubUrl = file.absUrl("href").ifBlank { file.attr("href") }
        )
    }

    /** "Doyle, Arthur Conan" is how a library writes it. */
    private fun nameOf(text: String): String {
        val parts = text.split(", ")
        return if (parts.size == 2) "${parts[1].trim()} ${parts[0].trim()}" else text.trim()
    }

    private fun from(page: Int) = if (page > 1) "&start_index=${(page - 1) * 25 + 1}" else ""

    private fun stub(id: String) = NovelEntity(
        id = "pg_$id", sourceId = meta.id, externalId = id, title = "Book $id", status = "Completed", totalChapters = 1,
        coverUrl = "$BASE/cache/epub/$id/pg$id.cover.medium.jpg", sourceUrl = "$BASE/ebooks/$id"
    )

    companion object {
        const val ID = "gutenberg"
        const val BASE = "https://www.gutenberg.org"
        private const val LIST = "$BASE/ebooks/search.opds/"
        private const val EPUB = "link[type=application/epub+zip]"
        private val BOOK = Regex("/ebooks/(\\d+)\\.opds$")
        val PAGE = Regex("gutenberg\\.org/(?:ebooks|cache/epub|files)/(\\d+)", RegexOption.IGNORE_CASE)

        /** Empty until its owner chose the address to give. Without one the site's terms don't allow the app, so the source stays out. */
        const val CONTACT = ""
    }
}
