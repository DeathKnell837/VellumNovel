package com.deathknell.vellumnovel.data.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import com.deathknell.vellumnovel.data.local.AutoFixConfig
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.parser.Parser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** Everything about a book except its chapters. */
data class EpubInfo(
    val title: String,
    val author: String,
    val synopsis: String,
    val language: String,
    /** Clean tags from the file, with "Series: Name" last when the file names one. */
    val tags: List<String>,
    val coverBytes: ByteArray?,
    val chapterCount: Int,
    val autoHealedStructure: Boolean = false
)

data class ParsedEpub(
    val title: String,
    val author: String,
    val synopsis: String,
    val language: String,
    val coverBytes: ByteArray?,
    val chapters: List<ParsedEpubChapter>,
    val autoHealedStructure: Boolean = false,
    val tags: List<String> = emptyList()
)

data class ParsedEpubChapter(
    val title: String,
    val rawHtml: String,
    val cleanedText: String,
    val autoFixCount: Int,
    val wordCount: Int
)

object EpubParser {

    private const val MAX_CHAPTER_BYTES = 8 * 1024 * 1024
    private const val MAX_COVER_BYTES = 16 * 1024 * 1024
    private const val MAX_OPF_BYTES = 8 * 1024 * 1024

    /** Above this the source HTML is not kept beside the clean text, to save space. */
    private const val KEEP_HTML_UP_TO_CHAPTERS = 400
    private const val KEEP_HTML_UP_TO_CHARS = 200_000

    /** A "chapter" this long is a whole book in one page. */
    private const val SPLIT_OVER_WORDS = 20_000

    /** Android cannot read a database row over 2 MB, so no chapter may come near that. */
    private const val MAX_ROW_CHARS = 400_000

    /** The zip behind one small set of questions. Names with ".." are left out. */
    private class Archive(private val zip: ZipFile) {
        private val exact = linkedMapOf<String, ZipEntry>()
        private val lower = HashMap<String, ZipEntry>()

        init {
            for (entry in zip.entries()) {
                if (entry.isDirectory) continue
                val name = entry.name.replace('\\', '/').trimStart('/')
                if (name.split('/').any { it == ".." }) continue
                exact[name] = entry
                lower.putIfAbsent(name.lowercase(), entry)
            }
        }

        val names: Set<String> get() = exact.keys
        fun has(path: String) = find(path) != null
        fun size(path: String): Long = find(path)?.size ?: 0L
        fun bytes(path: String, max: Int): ByteArray? = find(path)?.let { e -> zip.getInputStream(e).use { readCapped(it, max) } }
        fun text(path: String, max: Int): String? = bytes(path, max)?.let { ResilientHttpClient.decodeSmart(it, null) }
        private fun find(path: String): ZipEntry? = exact[path] ?: lower[path.lowercase()]
    }

    private class Item(val href: String, val mediaType: String, val properties: String, val id: String) {
        val isImage = mediaType.startsWith("image/", ignoreCase = true)
        val isPage = mediaType.contains("html", ignoreCase = true) || isPageName(href)
    }

    /**
     * Reads a book one chapter at a time and gives each to [onChapter], so a book with thousands of
     * chapters never sits in memory as a whole.
     */
    fun readBook(
        epubFile: File,
        defaultTitle: String = "Untitled Book",
        config: AutoFixConfig = AutoFixConfig(),
        rules: List<ReplaceRuleEntity> = emptyList(),
        onChapter: (ParsedEpubChapter) -> Unit
    ): EpubInfo = ZipFile(epubFile).use { zip -> read(Archive(zip), defaultTitle, config, rules, onChapter) }

    /** Only the tags. It opens one small file inside the book, so it is quick. */
    fun readTags(epubFile: File): List<String> = ZipFile(epubFile).use { zip ->
        val archive = Archive(zip)
        val path = opfPath(archive) ?: return emptyList()
        val opf = archive.text(path, MAX_OPF_BYTES) ?: return emptyList()
        tagsOf(xml(opf))
    }

    /** Keeps every chapter in memory. For small books and tests. */
    fun parseFile(
        epubFile: File,
        defaultTitle: String = "Untitled Book",
        config: AutoFixConfig = AutoFixConfig(),
        rules: List<ReplaceRuleEntity> = emptyList()
    ): ParsedEpub {
        val chapters = mutableListOf<ParsedEpubChapter>()
        val info = readBook(epubFile, defaultTitle, config, rules) { chapters.add(it) }
        return ParsedEpub(
            info.title, info.author, info.synopsis, info.language, info.coverBytes, chapters, info.autoHealedStructure, info.tags
        )
    }

    fun parseBytes(
        bytes: ByteArray,
        defaultTitle: String = "Untitled Book",
        config: AutoFixConfig = AutoFixConfig(),
        rules: List<ReplaceRuleEntity> = emptyList()
    ): ParsedEpub {
        val tmp = File.createTempFile("vellum_epub_b_", ".epub")
        return try {
            tmp.writeBytes(bytes)
            parseFile(tmp, defaultTitle, config, rules)
        } finally {
            tmp.delete()
        }
    }

    /** Saves a small copy of the cover, at most 480x720, under filesDir/covers. */
    fun saveCoverIfPresent(coverBytes: ByteArray?, filesDir: File, novelId: String): String? {
        if (coverBytes == null || coverBytes.isEmpty()) return null
        return runCatching {
            val coversDir = File(filesDir, "covers").apply { mkdirs() }
            val safeName = novelId.replace(Regex("[^a-zA-Z0-9_-]"), "_")

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(coverBytes, 0, coverBytes.size, bounds)

            if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, 480, 720)
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                val decoded = BitmapFactory.decodeByteArray(coverBytes, 0, coverBytes.size, opts)
                if (decoded != null) {
                    val scale = minOf(480f / decoded.width.coerceAtLeast(1), 720f / decoded.height.coerceAtLeast(1), 1f)
                    val target = if (scale < 0.99f) {
                        val w = (decoded.width * scale).toInt().coerceAtLeast(1)
                        val h = (decoded.height * scale).toInt().coerceAtLeast(1)
                        Bitmap.createScaledBitmap(decoded, w, h, true).also { if (it !== decoded) decoded.recycle() }
                    } else {
                        decoded
                    }
                    val outFile = File(coversDir, "$safeName.webp")
                    val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        Bitmap.CompressFormat.WEBP_LOSSY
                    } else {
                        @Suppress("DEPRECATION")
                        Bitmap.CompressFormat.WEBP
                    }
                    FileOutputStream(outFile).use { target.compress(format, 82, it) }
                    target.recycle()
                    return@runCatching outFile.absolutePath
                }
            }

            // An image kind this phone's decoder does not know. Keep the bytes as they are.
            val asIs = File(coversDir, "$safeName.jpg")
            asIs.writeBytes(coverBytes)
            asIs.absolutePath
        }.getOrNull()
    }

    private fun sampleSize(width: Int, height: Int, reqW: Int, reqH: Int): Int {
        var size = 1
        if (height > reqH || width > reqW) {
            while ((height / 2 / size) >= reqH && (width / 2 / size) >= reqW) size *= 2
        }
        return size
    }

    private fun readCapped(stream: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (total < maxBytes) {
            val read = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (read == -1) break
            out.write(buf, 0, read)
            total += read
        }
        return out.toByteArray()
    }

    private fun xml(text: String): Document = Jsoup.parse(text, "", Parser.xmlParser())

    private fun opfPath(archive: Archive): String? =
        archive.text("META-INF/container.xml", 256 * 1024)
            ?.let { xml(it).selectFirst("rootfile")?.attr("full-path") }
            ?.let { decodeHref(it).replace('\\', '/').trimStart('/') }
            ?.takeIf { archive.has(it) }
            ?: archive.names.firstOrNull { it.endsWith(".opf", ignoreCase = true) }

    private fun tagsOf(opf: Document): List<String> {
        val subjects = opf.select("metadata > dc|subject, dc\\:subject, metadata > subject").map { it.text() }
        val series = (
            opf.selectFirst("meta[name=calibre:series]")?.attr("content")
                ?: opf.selectFirst("meta[property=belongs-to-collection]")?.text()
            )?.trim()?.takeIf { it.isNotEmpty() && it.length <= 80 }
        return BookTags.tidy(subjects + listOfNotNull(series?.let { BookTags.SERIES_PREFIX + it }))
    }

    private fun read(
        archive: Archive,
        defaultTitle: String,
        config: AutoFixConfig,
        rules: List<ReplaceRuleEntity>,
        onChapter: (ParsedEpubChapter) -> Unit
    ): EpubInfo {
        if (isLocked(archive)) throw BookImportException(BookImportException.LOCKED)

        val opfPath = opfPath(archive)
        val opf = opfPath?.let { archive.text(it, MAX_OPF_BYTES) }?.let(::xml)
        if (opfPath == null || opf == null) {
            return readWithoutIndex(archive, EpubInfo(defaultTitle, UNKNOWN_AUTHOR, "", "en", emptyList(), null, 0), config, rules, onChapter)
        }
        val opfDir = dirOf(opfPath)

        val title = opf.selectFirst("metadata > dc|title, dc\\:title, metadata > title")?.text()?.trim()
            ?.takeUnless { it.isEmpty() || it.lowercase() in EMPTY_TITLES } ?: defaultTitle
        val author = opf.select("metadata > dc|creator, dc\\:creator, metadata > creator")
            .map { it.text().trim() }.filter { it.isNotEmpty() }.distinct().joinToString(", ")
            .ifBlank { UNKNOWN_AUTHOR }
        val synopsis = opf.selectFirst("metadata > dc|description, dc\\:description, metadata > description")
            ?.text()?.let { AutoFixEngine.extractHtmlToText(it) }.orEmpty()
        val language = opf.selectFirst("metadata > dc|language, dc\\:language, metadata > language")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() } ?: "en"

        val manifest = linkedMapOf<String, Item>()
        for (item in opf.select("manifest > item")) {
            val id = item.attr("id")
            manifest[id] = Item(resolvePath(opfDir, decodeHref(item.attr("href"))), item.attr("media-type"), item.attr("properties"), id)
        }
        val spine = opf.select("spine > itemref").mapNotNull { manifest[it.attr("idref")] }.filter { it.isPage }
        val cover = findCover(archive, opf, opfDir, manifest, spine)
        val info = EpubInfo(title, author, synopsis, language, tagsOf(opf), cover, 0)

        val names = contentsTitles(archive, manifest.values)
        val contentsPage = opf.selectFirst("guide > reference[type=toc]")?.attr("href")
            ?.let { resolvePath(opfDir, decodeHref(it).substringBefore('#')) }

        val keepHtml = spine.size <= KEEP_HTML_UP_TO_CHAPTERS
        var count = 0
        for (item in spine) {
            if (spine.size > 3 && (item.href == contentsPage || item.properties.contains("nav"))) continue
            val html = archive.text(item.href, MAX_CHAPTER_BYTES) ?: continue
            val chapterTitle = names[item.href] ?: headingOf(html, title) ?: "Chapter ${count + 1}"
            val cleaned = AutoFixEngine.cleanChapter(html, chapterTitle, config, rules)
            // Cover pages, title pages and other near-empty pages are not chapters.
            if (cleaned.wordCount < 15 && spine.size > 3) continue
            count += emit(chapterTitle, html, cleaned, keepHtml, config, onChapter)
        }
        return if (count == 0) readWithoutIndex(archive, info, config, rules, onChapter) else info.copy(chapterCount = count)
    }

    /** For files whose index is missing or wrong: takes every page, in the order of the numbers in the names. */
    private fun readWithoutIndex(
        archive: Archive,
        known: EpubInfo,
        config: AutoFixConfig,
        rules: List<ReplaceRuleEntity>,
        onChapter: (ParsedEpubChapter) -> Unit
    ): EpubInfo {
        val pages = archive.names
            .filter { isPageName(it) && !it.lowercase().contains("nav.") && !it.lowercase().contains("toc.") }
            .sortedBy { naturalSortKey(it) }
        val keepHtml = pages.size <= KEEP_HTML_UP_TO_CHAPTERS
        var count = 0
        for (name in pages) {
            val html = archive.text(name, MAX_CHAPTER_BYTES) ?: continue
            val heading = headingOf(html, null)
                ?: name.substringAfterLast('/').substringBeforeLast('.').replace('_', ' ').ifBlank { "Chapter ${count + 1}" }
            val cleaned = AutoFixEngine.cleanChapter(html, heading, config, rules)
            if (cleaned.wordCount < 5 && pages.size > 1) continue
            count += emit(heading, html, cleaned, keepHtml, config, onChapter)
        }
        val cover = known.coverBytes ?: archive.names.filter { isImageName(it) }
            .maxByOrNull { archive.size(it) }
            ?.let { archive.bytes(it, MAX_COVER_BYTES) }
        return known.copy(coverBytes = cover, chapterCount = count, autoHealedStructure = true)
    }

    /** Gives one page on as a chapter, or as several when it holds a whole book. Returns how many. */
    private fun emit(
        title: String,
        html: String,
        cleaned: AutoFixResult,
        keepHtml: Boolean,
        config: AutoFixConfig,
        onChapter: (ParsedEpubChapter) -> Unit
    ): Int {
        val text = cleaned.cleanedText
        val tooLong = text.length > MAX_ROW_CHARS
        if (!tooLong && !(config.autoSplitFlatBooks && cleaned.wordCount > SPLIT_OVER_WORDS)) {
            val raw = if (keepHtml && html.length <= KEEP_HTML_UP_TO_CHARS) html else ""
            onChapter(ParsedEpubChapter(title, raw, text, cleaned.report.totalFixes, cleaned.wordCount))
            return 1
        }
        var count = 0
        for (part in ChapterAutoSplitter.split(text, title)) {
            val name = if (part.title.startsWith("Part ")) "$title, ${part.title.lowercase()}" else part.title
            for (piece in part.rawContent.chunked(MAX_ROW_CHARS)) {
                onChapter(ParsedEpubChapter(name, "", piece, 0, AutoFixEngine.countWords(piece)))
                count++
            }
        }
        return count
    }

    private fun headingOf(html: String, bookTitle: String?): String? {
        val doc = Jsoup.parse(html)
        return doc.selectFirst("h1, h2, h3")?.text()?.trim()?.takeIf { it.isNotEmpty() && it.length < 90 }
            ?: bookTitle?.let { book -> doc.title().trim().takeIf { it.isNotEmpty() && it.length < 90 && !it.equals(book, ignoreCase = true) } }
    }

    private fun contentsTitles(archive: Archive, items: Collection<Item>): Map<String, String> {
        val titles = HashMap<String, String>()
        items.firstOrNull { it.properties.contains("nav", ignoreCase = true) }?.let { nav ->
            val doc = archive.text(nav.href, MAX_OPF_BYTES)?.let { Jsoup.parse(it) } ?: return@let
            for (a in doc.select("nav a[href]")) {
                val target = resolvePath(dirOf(nav.href), decodeHref(a.attr("href")).substringBefore('#'))
                a.text().trim().takeIf { it.isNotEmpty() }?.let { titles.putIfAbsent(target, it) }
            }
        }
        items.firstOrNull { it.mediaType.contains("dtbncx", ignoreCase = true) || it.href.endsWith(".ncx", ignoreCase = true) }?.let { ncx ->
            val doc = archive.text(ncx.href, MAX_OPF_BYTES)?.let(::xml) ?: return@let
            for (point in doc.select("navPoint")) {
                val label = point.selectFirst("navLabel > text")?.text()?.trim().orEmpty()
                val src = decodeHref(point.selectFirst("content")?.attr("src").orEmpty()).substringBefore('#')
                if (label.isNotEmpty() && src.isNotEmpty()) titles.putIfAbsent(resolvePath(dirOf(ncx.href), src), label)
            }
        }
        return titles
    }

    private fun findCover(archive: Archive, opf: Document, opfDir: String, manifest: Map<String, Item>, spine: List<Item>): ByteArray? {
        fun bytesOf(href: String): ByteArray? = when {
            isPageName(href) -> firstImageOf(archive, href, maxWords = Int.MAX_VALUE)
            isImageName(href) || manifest.values.any { it.href == href && it.isImage } -> archive.bytes(href, MAX_COVER_BYTES)
            else -> null
        }?.takeIf { it.isNotEmpty() }

        val named = sequence {
            yield(manifest.values.firstOrNull { it.properties.contains("cover-image", ignoreCase = true) }?.href)
            // By the rules this holds an id, but many files put the path there.
            val meta = opf.selectFirst("meta[name=cover]")?.attr("content").orEmpty()
            yield(manifest[meta]?.href)
            if (meta.isNotEmpty()) yield(resolvePath(opfDir, decodeHref(meta)))
            yield(manifest.values.firstOrNull { it.isImage && (it.id.contains("cover", true) || it.href.substringAfterLast('/').contains("cover", true)) }?.href)
            yield(opf.selectFirst("guide > reference[type=cover]")?.attr("href")?.let { resolvePath(opfDir, decodeHref(it).substringBefore('#')) })
        }
        return named.filterNotNull().firstNotNullOfOrNull { bytesOf(it) }
            ?: spine.firstOrNull()?.let { firstImageOf(archive, it.href, maxWords = 40) }
    }

    private fun firstImageOf(archive: Archive, page: String, maxWords: Int): ByteArray? {
        val doc = Jsoup.parse(archive.text(page, MAX_CHAPTER_BYTES) ?: return null)
        if (maxWords != Int.MAX_VALUE && AutoFixEngine.countWords(doc.body().text()) > maxWords) return null
        val src = doc.select("img, image").firstNotNullOfOrNull { el ->
            sequenceOf("src", "xlink:href", "href").map { el.attr(it) }.firstOrNull { it.isNotBlank() && !it.startsWith("data:") }
        } ?: return null
        return archive.bytes(resolvePath(dirOf(page), decodeHref(src).substringBefore('#')), MAX_COVER_BYTES)
    }

    /** Shop locks scramble the pages themselves. A list with only fonts in it is not a lock. */
    private fun isLocked(archive: Archive): Boolean {
        val list = archive.text("META-INF/encryption.xml", 2 * 1024 * 1024) ?: return false
        return xml(list).getAllElements().any { it.tagName().endsWith("CipherReference") && isPageName(decodeHref(it.attr("URI"))) }
    }

    private const val UNKNOWN_AUTHOR = "Unknown Author"
    private val EMPTY_TITLES = setOf("unknown", "untitled", "title", "none", "null", "book", "epub", "[no title]", "no title")

    private fun isPageName(name: String): Boolean = name.substringAfterLast('.').lowercase() in setOf("xhtml", "html", "htm")
    private fun isImageName(name: String): Boolean = name.substringAfterLast('.').lowercase() in setOf("jpg", "jpeg", "png", "webp", "gif")
    private fun dirOf(path: String): String = if (path.contains('/')) path.substringBeforeLast('/') + "/" else ""

    private fun resolvePath(baseDir: String, relative: String): String {
        val parts = mutableListOf<String>()
        for (segment in (if (relative.startsWith("/")) relative else baseDir + relative).replace('\\', '/').split('/')) {
            when (segment) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts.add(segment)
            }
        }
        return parts.joinToString("/")
    }

    private val DIGITS_REGEX = Regex("\\d+")

    private fun decodeHref(href: String): String =
        runCatching { java.net.URLDecoder.decode(href.replace("+", "%2B"), "UTF-8") }.getOrDefault(href)

    private fun naturalSortKey(path: String): String =
        DIGITS_REGEX.replace(path.lowercase()) { it.value.padStart(10, '0') }
}
