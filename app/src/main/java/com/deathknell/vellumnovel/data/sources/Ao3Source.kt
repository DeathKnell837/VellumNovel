package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.BrowserCheckRequiredException
import com.deathknell.vellumnovel.data.network.LockedPageException
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.network.SiteAnswerException
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URLEncoder

/**
 * Archive of Our Own. Its rules allow programs that keep to its policies, and ask them to be gentle:
 *  - only asked when the reader opens something, one page at a time, and never again by itself after "busy"
 *  - no sign-in, and none of the files under /downloads/, which it keeps from programs
 *  - its own question about adult works is answered by the reader on the site, never by the app
 */
class Ao3Source(private val httpClient: ResilientHttpClient) : NovelSource {

    override val meta = SourceMeta(
        id = "ao3",
        displayName = "Archive of Our Own",
        shortName = "AO3",
        badge = "AO3",
        description = "Fan stories and original works, run by its readers and writers",
        healthCheckUrl = "$BASE/tags/Original%20Work/works",
        accentColorHex = 0xFFE06666L,
        iconLabel = "AO3",
        webUrl = BASE,
        genreTags = listOf(
            "Original works" to "Original Work", "Fantasy" to "Fantasy", "Adventure" to "Adventure", "Slow burn" to "Slow Burn", "Fluff" to "Fluff",
            "Angst" to "Angst", "Comfort" to "Hurt/Comfort", "Humor" to "Humor", "Time travel" to "Time Travel", "Mystery" to "Mystery", "Horror" to "Horror"
        ).map { (label, value) -> SourceFilterOption(label, value) }
    )

    private val matureSeen = MatureMemory()

    private suspend fun page(url: String): Document = Jsoup.parse(httpClient.getString(url, meta.id, meta.shortName, maxRetries = 0), url)

    override suspend fun browse(page: Int): List<NovelEntity> = browseFiltered(page, null, null)

    override suspend fun browseFiltered(page: Int, orderBy: String?, tag: String?): List<NovelEntity> =
        parseList(page(tagAddress(tag?.ifBlank { null } ?: "Original Work", page)))

    override suspend fun search(query: String, page: Int): List<NovelEntity> {
        workId(query)?.let { return if (page <= 1) listOf(loadDetails(stub(it)).novel) else emptyList() }
        val words = URLEncoder.encode(query.trim(), "UTF-8")
        return parseList(page("$BASE/works/search?work_search%5Bquery%5D=$words&page=${page.coerceAtLeast(1)}"))
    }

    override suspend fun discover(query: DiscoverQuery): DiscoverPage {
        val tag = query.anyTags.firstOrNull()
        val doc = try {
            page(tagAddress(tag ?: "Original Work", query.page))
        } catch (e: SiteAnswerException) {
            // Nobody on the site uses that tag.
            if (e.code != 404 || tag == null) throw e
            return DiscoverPage(emptyList(), setOf("tags"), hasMore = false)
        }
        return DiscoverPage(parseList(doc), if (tag != null) setOf("tags") else emptySet(), hasMore = doc.selectFirst("li.next a[href]") != null)
    }

    override fun isMature(novel: NovelEntity): Boolean? = if (novel.sourceId == meta.id) matureSeen[novel.id] else null

    override suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails {
        val url = "$BASE/works/${novel.externalId}"
        val details = parseWork(page(url), novel)
        if (details.chapters.size > 1 || details.novel.totalChapters <= 1) return details
        // The page had no list to jump from, so the site's own chapter index is asked.
        return details.copy(chapters = parseIndex(page("$url/navigate")).ifEmpty { details.chapters })
    }

    override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String =
        parseChapter(page(chapter.sourceUrl.ifBlank { "$BASE/works/${novel.externalId}" }))

    fun parseList(doc: Document): List<NovelEntity> = doc.select("li.work.blurb").mapNotNull { work ->
        val link = work.selectFirst("h4.heading a[href^=/works/]") ?: return@mapNotNull null
        val id = workId(BASE + link.attr("href")) ?: return@mapNotNull null
        val rating = work.selectFirst("ul.required-tags .rating")?.text().orEmpty()
        val (posted, planned) = chapterCount(work.selectFirst("dd.chapters"))
        matureOf(rating)?.let { matureSeen.put("ao3_$id", it) }
        stub(id).copy(
            title = link.text().trim(),
            author = authorsOf(work.select("h4.heading a[rel=author]")),
            synopsis = paragraphs(work.selectFirst("blockquote.summary")),
            tagsCsv = tagsOf(rating, work.select("h5.fandoms a.tag"), work.select("ul.tags li.relationships a, ul.tags li.freeforms a")),
            status = if (posted == planned) "Completed" else "Ongoing",
            totalChapters = posted
        )
    }

    fun parseWork(doc: Document, novel: NovelEntity): RemoteNovelDetails {
        mustBeWork(doc)
        val rating = doc.selectFirst("dd.rating.tags")?.text().orEmpty()
        val (posted, planned) = chapterCount(doc.selectFirst("dl.stats dd.chapters"))
        val url = "$BASE/works/${novel.externalId}"
        val jump = doc.select("select#selected_id option[value]").filter { it.attr("value").toLongOrNull() != null }.mapIndexed { i, o ->
            RemoteChapterRef(i, chapterName(o.text(), i), "$url/chapters/${o.attr("value")}")
        }.ifEmpty {
            doc.select("#chapters > .chapter h3.title").mapIndexedNotNull { i, h ->
                val a = h.selectFirst("a[href*=/chapters/]") ?: return@mapIndexedNotNull null
                RemoteChapterRef(i, h.text().trim(), BASE + a.attr("href").removePrefix(BASE).substringBefore('?'))
            }
        }
        val mature = matureOf(rating)
        mature?.let { matureSeen.put(novel.id, it) }
        return RemoteNovelDetails(
            novel = novel.copy(
                title = doc.selectFirst("h2.title.heading")?.text()?.trim()?.ifBlank { null } ?: novel.title,
                author = authorsOf(doc.select("h3.byline a[rel=author]")),
                synopsis = paragraphs(doc.selectFirst("#workskin .preface .summary blockquote")).ifBlank { novel.synopsis },
                tagsCsv = tagsOf(rating, doc.select("dd.fandom.tags a"), doc.select("dd.relationship.tags a, dd.freeform.tags a")),
                status = if (posted == planned) "Completed" else "Ongoing",
                totalChapters = maxOf(posted, 1),
                sourceUrl = url
            ),
            chapters = jump.takeIf { it.size > 1 || posted > 1 && it.isNotEmpty() }
                ?: listOf(RemoteChapterRef(0, doc.selectFirst("h2.title.heading")?.text()?.trim().orEmpty().ifBlank { "Chapter 1" }, url)),
            mature = mature
        )
    }

    fun parseIndex(doc: Document): List<RemoteChapterRef> = doc.select("ol.chapter.index a[href*=/chapters/]").mapIndexed { i, a ->
        RemoteChapterRef(i, chapterName(a.text(), i), BASE + a.attr("href").removePrefix(BASE).substringBefore('?'))
    }

    fun parseChapter(doc: Document): String {
        mustBeWork(doc)
        val text = doc.selectFirst("#chapters .chapter div.userstuff[role=article]") ?: doc.selectFirst("#chapters > div.userstuff")
            ?: throw PlainException("AO3's page looks different now, so the app can't read it.", PlainError.Kind.SITE_CHANGED)
        text.select("h3.landmark").remove()
        return text.html().trim()
    }

    /** Works can hide behind the site's adult question, or be kept for people who are signed in. */
    private fun mustBeWork(doc: Document) {
        if (doc.selectFirst("#workskin") != null) return
        if (doc.selectFirst("p.caution") != null && doc.selectFirst("a[href*=view_adult=true]") != null) {
            throw BrowserCheckRequiredException(doc.location(), meta.shortName, adultQuestion = true)
        }
        if (doc.selectFirst("#main form[action*=/users/login], #main input[name='user[login]']") != null) {
            throw LockedPageException("The author keeps this work for people signed in to AO3.")
        }
        throw PlainException("AO3's page looks different now, so the app can't read it.", PlainError.Kind.SITE_CHANGED)
    }

    private fun stub(id: String) = NovelEntity(
        id = "ao3_$id", sourceId = meta.id, externalId = id, title = "AO3 work", author = "Anonymous", status = "Ongoing", sourceUrl = "$BASE/works/$id"
    )

    private fun chapterCount(e: Element?): Pair<Int, Int?> {
        val parts = e?.text().orEmpty().replace(",", "").split('/')
        return (parts[0].trim().toIntOrNull() ?: 1) to parts.getOrNull(1)?.trim()?.toIntOrNull()
    }

    /** The index says "3. A Name", and just "3. Chapter 3" when there is none. */
    private fun chapterName(text: String, index: Int): String {
        val name = text.trim().replace(Regex("^\\d+\\.\\s*"), "")
        return if (name.isBlank() || name.equals("Chapter ${index + 1}", ignoreCase = true)) "Chapter ${index + 1}" else "Chapter ${index + 1}: $name"
    }

    private fun authorsOf(links: List<Element>): String = links.map { it.text().trim() }.filter { it.isNotEmpty() }.distinct().joinToString(", ").ifEmpty { "Anonymous" }

    private fun paragraphs(e: Element?): String {
        if (e == null) return ""
        return e.select("p").map { it.text().trim() }.filter { it.isNotEmpty() }.joinToString("\n\n").ifEmpty { e.text().trim() }
    }

    private fun tagsOf(rating: String, fandoms: List<Element>, others: List<Element>): String =
        (fandoms.map { it.text() } + listOf(rating).filter { it == "Explicit" || it == "Mature" } + others.map { it.text() })
            // A comma parts one tag from the next in the library.
            .map { it.replace(',', ' ').trim() }.filter { it.isNotEmpty() }.distinct().take(20).joinToString(",")

    private fun matureOf(rating: String): Boolean? = when {
        rating.startsWith("Explicit") || rating.startsWith("Mature") -> true
        rating.startsWith("General") || rating.startsWith("Teen") -> false
        else -> null
    }

    companion object {
        const val BASE = "https://archiveofourown.org"
        private val WORK = Regex("(?:archiveofourown\\.org|ao3\\.org)/(?:collections/[^/]+/)?works/(\\d+)", RegexOption.IGNORE_CASE)

        fun workId(link: String): String? = WORK.find(link)?.groupValues?.get(1)

        /** The site writes some signs in a tag's address in its own way. */
        fun tagAddress(tag: String, page: Int): String {
            val name = tag.trim().replace("/", "*s*").replace("&", "*a*").replace(".", "*d*").replace("?", "*q*").replace("#", "*h*")
            return "$BASE/tags/${URLEncoder.encode(name, "UTF-8").replace("+", "%20").replace("%2A", "*")}/works" + if (page > 1) "?page=$page" else ""
        }
    }
}
