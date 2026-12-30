package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.LockedPageException
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/** One story on its author's own site: where its contents page is, and how to read it and a chapter. */
data class AuthorSerial(
    val key: String,
    val title: String,
    val author: String,
    val contents: String,
    /** Links to chapters on the contents page. */
    val links: String,
    /** What holds the text on a chapter's page. */
    val text: String,
    val about: String,
    val tags: String,
    val finished: Boolean,
    /** Chapter names start again in every book, so the heading above them goes in front. */
    val namesRestart: Boolean = false
) {
    val host: String = contents.toHttpUrlOrNull()!!.host.removePrefix("www.")
}

/**
 * Stories their authors put on their own websites, free to read. Every one has the same shape: a
 * contents page with links, and one page for each chapter. Nothing is asked of a site before the
 * reader opens its story. Where a site asks for a pause between requests, the web client keeps to it.
 */
class AuthorSitesSource(
    private val httpClient: ResilientHttpClient,
    val serials: List<AuthorSerial> = SERIALS
) : NovelSource {

    override val meta = SourceMeta(
        id = ID,
        displayName = "Authors' own sites",
        shortName = "Author sites",
        badge = "AS",
        description = "Long web stories on the websites of the people who wrote them",
        healthCheckUrl = SERIALS.first().contents,
        accentColorHex = 0xFF2F855AL,
        iconLabel = "AS",
        webUrl = SERIALS.first().contents
    )

    override suspend fun browse(page: Int): List<NovelEntity> = if (page > 1) emptyList() else serials.map(::novelOf)

    override suspend fun search(query: String, page: Int): List<NovelEntity> {
        if (page > 1) return emptyList()
        serialAt(query)?.let { return listOf(novelOf(it)) }
        val words = query.lowercase().split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return browse(page)
        return serials.filter { s -> words.all { it in "${s.title} ${s.author}".lowercase() } }.map(::novelOf)
    }

    override suspend fun discover(query: DiscoverQuery): DiscoverPage {
        val fitting = serials.filter { s ->
            val own = s.tags.lowercase().split(',')
            (!query.completedOnly || s.finished) && (query.anyTags.isEmpty() || query.anyTags.any { it in own }) && query.withoutTags.none { it in own }
        }
        return DiscoverPage(if (query.page > 1) emptyList() else fitting.map(::novelOf), setOf("completed", "tags", "withoutTags"), hasMore = false)
    }

    /** The story a link belongs to, also when it leads to one of its chapters. */
    fun serialAt(link: String): AuthorSerial? {
        val url = link.trim().toHttpUrlOrNull() ?: return null
        val here = serials.filter { it.host == url.host.removePrefix("www.") }
        return here.firstOrNull { it.contents.toHttpUrlOrNull()?.encodedPath?.trimEnd('/') == url.encodedPath.trimEnd('/') } ?: here.firstOrNull()
    }

    override suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails {
        val serial = serialOf(novel)
        val chapters = parseContents(serial, httpClient.getString(serial.contents, meta.id, serial.title, maxRetries = 1))
        if (chapters.isEmpty()) throw PlainException("The contents page of ${serial.title} looks different now, so the app can't read it.", PlainError.Kind.SITE_CHANGED)
        return RemoteNovelDetails(
            novel = novel.copy(
                title = serial.title, author = serial.author, synopsis = serial.about, tagsCsv = serial.tags,
                status = if (serial.finished) "Completed" else "Ongoing", totalChapters = chapters.size, sourceUrl = serial.contents
            ),
            chapters = chapters
        )
    }

    override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String {
        val serial = serialOf(novel)
        return parseChapter(serial, httpClient.getString(chapter.sourceUrl, meta.id, serial.title, maxRetries = 1))
    }

    fun parseContents(serial: AuthorSerial, html: String): List<RemoteChapterRef> {
        val doc = Jsoup.parse(html, serial.contents)
        doc.select(NOT_TEXT).remove()
        val links = doc.select(serial.links).toHashSet()
        val seen = HashSet<String>()
        val found = ArrayList<RemoteChapterRef>()
        var book = ""
        for (e in doc.body().allElements) {
            if (e.normalName() == "h2") book = e.text().substringBefore(':').trim()
            if (e !in links) continue
            // Some pages break the line inside the address.
            val url = (doc.baseUri().toHttpUrlOrNull() ?: continue).resolve(e.attr("href").trim()) ?: continue
            val name = e.text().trim().trim('–', '—', '-', '|').trim()
            if (name.none { it.isLetterOrDigit() } || url.host.removePrefix("www.") != serial.host) continue
            val address = url.newBuilder().scheme("https").fragment(null).build().toString()
            if (address.trimEnd('/') == serial.contents.trimEnd('/') || !seen.add(address)) continue
            found += RemoteChapterRef(found.size, if (serial.namesRestart && book.isNotEmpty()) "$book, $name" else name, address)
        }
        return found
    }

    fun parseChapter(serial: AuthorSerial, html: String): String {
        val doc = Jsoup.parse(html)
        val text = doc.selectFirst(serial.text)
        if (text == null || text.selectFirst(".post-password-form") != null) {
            if (text != null || doc.selectFirst(".patreon-protected-post") != null) {
                throw LockedPageException("Only the author's supporters can read this chapter for now.")
            }
            throw PlainException("The page of this chapter looks different now, so the app can't read it.", PlainError.Kind.SITE_CHANGED)
        }
        text.select(NOT_TEXT).remove()
        text.select("p, div").filter(::onlyLeadsOn).forEach { it.remove() }
        // The line above "Next chapter" would be left hanging at the end.
        while (text.children().lastOrNull()?.normalName() == "hr") text.children().last()!!.remove()
        return text.html().trim()
    }

    /** A line such as "Previous Chapter | Next Chapter", which the app has its own buttons for. */
    private fun onlyLeadsOn(e: Element): Boolean {
        val links = e.select("a")
        if (links.isEmpty() || e.selectFirst("img") != null) return false
        val all = e.text().filter(Char::isLetter)
        val inLinks = links.joinToString("") { it.text().filter(Char::isLetter) }
        return all == inLinks && links.map { it.text().filter(Char::isLetter).lowercase() }.filter { it.isNotEmpty() }
            .let { names -> names.isNotEmpty() && names.all { it.removeSuffix("chapter") in WAYS } }
    }

    private fun serialOf(novel: NovelEntity): AuthorSerial = serials.firstOrNull { it.key == novel.externalId }
        ?: throw PlainException("This story isn't in the app anymore. Your saved chapters still open.", PlainError.Kind.SITE_GONE)

    private fun novelOf(s: AuthorSerial) = NovelEntity(
        id = "as_${s.key}", sourceId = meta.id, externalId = s.key, title = s.title, author = s.author, synopsis = s.about,
        tagsCsv = s.tags, status = if (s.finished) "Completed" else "Ongoing", sourceUrl = s.contents
    )

    companion object {
        const val ID = "author_sites"
        private const val NOT_TEXT = "script, style, #jp-post-flair, .sharedaddy, .wpcnt"
        private val WAYS = setOf("next", "previous", "prev", "last", "first", "archive", "tableofcontents", "contents")
        private const val WP_LINKS = ".entry-content a[href]"
        private const val WP_TEXT = ".entry-content"

        /**
         * Only stories on a site of their author's own. Read the site's rules before adding one: some authors
         * ask apps to stay away, such as the author of Worm and Pale, so those are not here.
         */
        val SERIALS = listOf(
            AuthorSerial(
                "wandering_inn", "The Wandering Inn", "pirateaba", "https://wanderinginn.com/table-of-contents/",
                ".chapter-entry .body-web a[href]", "article.twi-article",
                "A young woman from our world finds an empty inn in a land of monsters, levels and classes, and starts to run it. " +
                    "The newest chapters open first for the author's supporters.",
                "Fantasy,LitRPG,Isekai,Slice of Life,Adventure", finished = false
            ),
            AuthorSerial(
                "practical_guide", "A Practical Guide to Evil", "ErraticErrata", "https://practicalguidetoevil.wordpress.com/table-of-contents/",
                ".entry-content li a[href]", WP_TEXT,
                "An orphan in a conquered land joins the villains to change it from the inside. The author sells Book 1, so the free chapters start at Book 2.",
                "Fantasy,Anti-Hero,Magic,War,Adventure", finished = true, namesRestart = true
            ),
            AuthorSerial(
                "pale_lights", "Pale Lights", "ErraticErrata", "https://palelights.com/table-of-contents/", WP_LINKS, WP_TEXT,
                "Two strangers with enemies behind them take the deadly trials of the Watch, in a world under the ground.",
                "Fantasy,Adventure,Mystery,Magic", finished = false, namesRestart = true
            ),
            AuthorSerial(
                "katalepsis", "Katalepsis", "HY", "https://katalepsis.net/table-of-contents/", WP_LINKS, WP_TEXT,
                "A student who thought she was ill learns that the things she sees are real, and that others see them too.",
                "Horror,Urban Fantasy,Romance,Mystery", finished = false
            ),
            AuthorSerial(
                "time_to_orbit", "Time to Orbit: Unknown", "Derin Edala", "https://derinstories.com/archive/", WP_LINKS, WP_TEXT,
                "A man wakes up too early on a colony ship and has to find out what happened to its crew.",
                "Sci-Fi,Mystery,Space", finished = true
            ),
            AuthorSerial(
                "void_behind", "The Void Behind", "Derin Edala", "https://derinstories.com/the-void-behind/", WP_LINKS, WP_TEXT,
                "A science fiction story from the author of Time to Orbit: Unknown.",
                "Sci-Fi,Space", finished = false
            ),
            AuthorSerial(
                "hpmor", "Harry Potter and the Methods of Rationality", "Eliezer Yudkowsky", "https://hpmor.com/",
                ".toclist a[href]", "#storycontent",
                "A fan story in which Harry grew up with science books and meets magic with questions.",
                "Fan Fiction,Fantasy,Magic,School", finished = true
            )
        )
    }
}
