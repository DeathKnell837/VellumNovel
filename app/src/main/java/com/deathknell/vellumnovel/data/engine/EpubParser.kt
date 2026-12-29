package com.deathknell.vellumnovel.data.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import com.deathknell.vellumnovel.data.local.AutoFixConfig
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

data class ParsedEpub(
    val title: String,
    val author: String,
    val synopsis: String,
    val language: String,
    val coverBytes: ByteArray?,
    val chapters: List<ParsedEpubChapter>,
    val autoHealedStructure: Boolean = false
)

data class ParsedEpubChapter(
    val title: String,
    val rawHtml: String,
    val cleanedText: String,
    val autoFixCount: Int,
    val wordCount: Int
)

object EpubParser {

    private const val MAX_CHAPTER_BYTES = 4 * 1024 * 1024 // 4 MB safety guard per XHTML entry
    private const val MAX_COVER_BYTES = 16 * 1024 * 1024  // 16 MB safety guard per cover image

    /**
     * Zero-OOM streaming EPUB parser using random-access ZipFile.
     * Never decompresses embedded fonts, CSS, or non-cover illustrations into RAM.
     * Rejects path-traversal ("..") entries and caps per-entry read sizes.
     */
    fun parseFile(
        epubFile: File,
        defaultTitle: String = "Untitled Book",
        config: AutoFixConfig = AutoFixConfig(),
        rules: List<ReplaceRuleEntity> = emptyList()
    ): ParsedEpub {
        ZipFile(epubFile).use { zip ->
            val entryIndex = linkedMapOf<String, ZipEntry>()
            val entryIndexLower = HashMap<String, ZipEntry>()
            val enum = zip.entries()
            while (enum.hasMoreElements()) {
                val entry = enum.nextElement()
                if (entry.isDirectory) continue
                val norm = entry.name.replace('\\', '/').trimStart('/')
                if (norm.contains("../") || norm.startsWith("..") || norm == "..") continue
                entryIndex[norm] = entry
                entryIndexLower.putIfAbsent(norm.lowercase(), entry)
            }

            fun readEntryBytes(path: String, maxBytes: Int): ByteArray? {
                val entry = entryIndex[path] ?: entryIndexLower[path.lowercase()] ?: return null
                return zip.getInputStream(entry).use { stream ->
                    readCapped(stream, maxBytes)
                }
            }

            return parseFromAccessor(
                entryNames = entryIndex.keys,
                readBytes = ::readEntryBytes,
                entrySize = { path -> (entryIndex[path] ?: entryIndexLower[path.lowercase()])?.size ?: 0L },
                defaultTitle = defaultTitle,
                config = config,
                rules = rules
            )
        }
    }

    fun parse(
        inputStream: InputStream,
        defaultTitle: String = "Untitled Book",
        config: AutoFixConfig = AutoFixConfig(),
        rules: List<ReplaceRuleEntity> = emptyList()
    ): ParsedEpub {
        val tmp = File.createTempFile("vellum_epub_", ".epub")
        return try {
            FileOutputStream(tmp).use { out -> inputStream.copyTo(out, bufferSize = 32 * 1024) }
            parseFile(tmp, defaultTitle, config, rules)
        } catch (_: Exception) {
            val entries = linkedMapOf<String, ByteArray>()
            val entriesLower = HashMap<String, ByteArray>()
            tmp.inputStream().use { fis ->
                ZipInputStream(fis).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            val norm = entry.name.replace('\\', '/').trimStart('/')
                            if (!norm.contains("..")) {
                                val bytes = readCapped(zis, MAX_CHAPTER_BYTES)
                                entries[norm] = bytes
                                entriesLower.putIfAbsent(norm.lowercase(), bytes)
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
            parseFromAccessor(
                entryNames = entries.keys,
                readBytes = { p, _ -> entries[p] ?: entriesLower[p.lowercase()] },
                entrySize = { p -> ((entries[p] ?: entriesLower[p.lowercase()])?.size ?: 0).toLong() },
                defaultTitle = defaultTitle,
                config = config,
                rules = rules
            )
        } finally {
            tmp.delete()
        }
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

    /**
     * Downsamples cover art with 2-pass BitmapFactory (target <= 480x720 RGB_565)
     * and writes compact WebP/JPEG to filesDir/covers/. Falls back to raw bytes in JVM tests.
     */
    fun saveCoverIfPresent(coverBytes: ByteArray?, filesDir: File, novelId: String): String? {
        if (coverBytes == null || coverBytes.isEmpty()) return null
        return runCatching {
            val coversDir = File(filesDir, "covers").apply { mkdirs() }
            val safeName = novelId.replace(Regex("[^a-zA-Z0-9_-]"), "_")

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(coverBytes, 0, coverBytes.size, bounds)

            if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                val sample = calculateInSampleSize(bounds.outWidth, bounds.outHeight, 480, 720)
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                val decoded = BitmapFactory.decodeByteArray(coverBytes, 0, coverBytes.size, opts)
                if (decoded != null) {
                    val scale = minOf(480f / decoded.width.coerceAtLeast(1), 720f / decoded.height.coerceAtLeast(1), 1f)
                    val target = if (scale < 0.99f) {
                        val w = (decoded.width * scale).toInt().coerceAtLeast(1)
                        val h = (decoded.height * scale).toInt().coerceAtLeast(1)
                        Bitmap.createScaledBitmap(decoded, w, h, true).also {
                            if (it !== decoded) decoded.recycle()
                        }
                    } else {
                        decoded
                    }
                    val outFile = File(coversDir, "$safeName.webp")
                    val fmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        Bitmap.CompressFormat.WEBP_LOSSY
                    } else {
                        @Suppress("DEPRECATION")
                        Bitmap.CompressFormat.WEBP
                    }
                    FileOutputStream(outFile).use { fos ->
                        target.compress(fmt, 82, fos)
                    }
                    target.recycle()
                    return@runCatching outFile.absolutePath
                }
            }

            // Fallback (e.g., JVM unit test or unusual image encoding)
            val fallbackFile = File(coversDir, "$safeName.jpg")
            fallbackFile.writeBytes(coverBytes)
            fallbackFile.absolutePath
        }.getOrNull()
    }

    private fun calculateInSampleSize(width: Int, height: Int, reqW: Int, reqH: Int): Int {
        var inSampleSize = 1
        if (height > reqH || width > reqW) {
            val halfH = height / 2
            val halfW = width / 2
            while ((halfH / inSampleSize) >= reqH && (halfW / inSampleSize) >= reqW) {
                inSampleSize *= 2
            }
        }
        return inSampleSize.coerceAtLeast(1)
    }

    private fun readCapped(stream: InputStream, maxBytes: Int): ByteArray {
        val baos = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (total < maxBytes) {
            val toRead = minOf(buf.size, maxBytes - total)
            val read = stream.read(buf, 0, toRead)
            if (read == -1) break
            baos.write(buf, 0, read)
            total += read
        }
        return baos.toByteArray()
    }

    private fun parseFromAccessor(
        entryNames: Set<String>,
        readBytes: (String, Int) -> ByteArray?,
        entrySize: (String) -> Long,
        defaultTitle: String,
        config: AutoFixConfig,
        rules: List<ReplaceRuleEntity>
    ): ParsedEpub {
        val containerBytes = readBytes("META-INF/container.xml", 256 * 1024)
        val opfPath = containerBytes?.let { bytes ->
            val doc = Jsoup.parse(String(bytes, Charsets.UTF_8), "", Parser.xmlParser())
            doc.selectFirst("rootfile")?.attr("full-path")?.replace('\\', '/')?.trimStart('/')
        } ?: entryNames.firstOrNull { it.endsWith(".opf", ignoreCase = true) }

        val opfBytes = opfPath?.let { readBytes(it, 2 * 1024 * 1024) }
        if (opfPath == null || opfBytes == null) {
            return autoHealMalformedEpub(entryNames, readBytes, entrySize, defaultTitle, config, rules)
        }

        val opfDir = if (opfPath.contains('/')) opfPath.substringBeforeLast('/') + "/" else ""
        val opfDoc = Jsoup.parse(String(opfBytes, Charsets.UTF_8), "", Parser.xmlParser())

        val title = opfDoc.selectFirst("metadata > dc|title, dc\\:title, title")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() } ?: defaultTitle
        val author = opfDoc.select("metadata > dc|creator, dc\\:creator, creator")
            .map { it.text().trim() }.filter { it.isNotEmpty() }.joinToString(", ")
            .ifBlank { "Unknown Author" }
        val synopsis = opfDoc.selectFirst("metadata > dc|description, dc\\:description, description")
            ?.text()?.let { Jsoup.parse(it).text().trim() }.orEmpty()
        val language = opfDoc.selectFirst("metadata > dc|language, dc\\:language, language")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() } ?: "en"

        data class ManifestItem(val id: String, val href: String, val mediaType: String, val properties: String)
        val manifest = linkedMapOf<String, ManifestItem>()
        for (item in opfDoc.select("manifest > item")) {
            val id = item.attr("id")
            val href = decodeHref(item.attr("href"))
            val resolved = resolvePath(opfDir, href)
            manifest[id] = ManifestItem(id, resolved, item.attr("media-type"), item.attr("properties"))
        }

        // Cover discovery (EPUB 3 properties="cover-image" or EPUB 2 meta name="cover")
        val coverHref = manifest.values.firstOrNull { it.properties.contains("cover-image", ignoreCase = true) }?.href
            ?: opfDoc.selectFirst("metadata > meta[name=cover]")?.attr("content")?.let { manifest[it]?.href }
            ?: manifest.values.firstOrNull { it.mediaType.startsWith("image/") && it.id.contains("cover", ignoreCase = true) }?.href
        val coverBytes = coverHref?.let { readBytes(it, MAX_COVER_BYTES) }

        // TOC titles from nav.xhtml or toc.ncx
        val tocTitles = linkedMapOf<String, String>()
        manifest.values.firstOrNull { it.properties.contains("nav", ignoreCase = true) }?.let { navItem ->
            readBytes(navItem.href, 2 * 1024 * 1024)?.let { bytes ->
                val navDoc = Jsoup.parse(String(bytes, Charsets.UTF_8))
                val navDir = if (navItem.href.contains('/')) navItem.href.substringBeforeLast('/') + "/" else ""
                for (a in navDoc.select("nav a[href]")) {
                    val href = decodeHref(a.attr("href")).substringBefore('#')
                    val resolved = resolvePath(navDir, href)
                    val label = a.text().trim()
                    if (label.isNotEmpty() && !tocTitles.containsKey(resolved)) tocTitles[resolved] = label
                }
            }
        }
        manifest.values.firstOrNull {
            it.mediaType.contains("dtbncx", ignoreCase = true) || it.href.endsWith(".ncx", ignoreCase = true)
        }?.let { ncxItem ->
            readBytes(ncxItem.href, 2 * 1024 * 1024)?.let { bytes ->
                val ncxDoc = Jsoup.parse(String(bytes, Charsets.UTF_8), "", Parser.xmlParser())
                val ncxDir = if (ncxItem.href.contains('/')) ncxItem.href.substringBeforeLast('/') + "/" else ""
                for (np in ncxDoc.select("navPoint")) {
                    val label = np.selectFirst("navLabel > text")?.text()?.trim().orEmpty()
                    val src = decodeHref(np.selectFirst("content")?.attr("src").orEmpty()).substringBefore('#')
                    val resolved = resolvePath(ncxDir, src)
                    if (label.isNotEmpty() && src.isNotEmpty() && !tocTitles.containsKey(resolved)) {
                        tocTitles[resolved] = label
                    }
                }
            }
        }

        // Stream spine chapters one at a time (keep rawHtml empty on huge books to save SQLite bloat!)
        val spineRefs = opfDoc.select("spine > itemref").map { it.attr("idref") }
        val isMegaBook = spineRefs.size > 400
        val chapters = mutableListOf<ParsedEpubChapter>()
        var chapterCounter = 1
        for (idRef in spineRefs) {
            val item = manifest[idRef] ?: continue
            val isHtml = item.mediaType.contains("html", ignoreCase = true) ||
                item.href.endsWith(".xhtml", ignoreCase = true) ||
                item.href.endsWith(".html", ignoreCase = true) ||
                item.href.endsWith(".htm", ignoreCase = true)
            if (!isHtml) continue
            val rawBytes = readBytes(item.href, MAX_CHAPTER_BYTES) ?: continue
            val rawHtml = String(rawBytes, Charsets.UTF_8)
            val htmlDoc = Jsoup.parse(rawHtml)
            val detectedTitle = tocTitles[item.href]
                ?: htmlDoc.selectFirst("h1, h2, h3")?.text()?.trim()?.takeIf { it.isNotEmpty() && it.length < 90 }
                ?: htmlDoc.title().trim().takeIf { it.isNotEmpty() && it.length < 90 && !it.equals(title, ignoreCase = true) }
                ?: "Chapter $chapterCounter"

            val cleaned = AutoFixEngine.cleanChapter(rawHtml, detectedTitle, config, rules)
            if (cleaned.wordCount < 15 && spineRefs.size > 3) continue
            chapters.add(
                ParsedEpubChapter(
                    title = detectedTitle,
                    rawHtml = if (isMegaBook) "" else rawHtml,
                    cleanedText = cleaned.cleanedText,
                    autoFixCount = cleaned.report.totalFixes,
                    wordCount = cleaned.wordCount
                )
            )
            chapterCounter++
        }

        if (chapters.isEmpty()) {
            return autoHealMalformedEpub(entryNames, readBytes, entrySize, title, config, rules, author, synopsis, language, coverBytes)
        }

        return ParsedEpub(title, author, synopsis, language, coverBytes, chapters, autoHealedStructure = false)
    }

    private fun autoHealMalformedEpub(
        entryNames: Set<String>,
        readBytes: (String, Int) -> ByteArray?,
        entrySize: (String) -> Long,
        defaultTitle: String,
        config: AutoFixConfig,
        rules: List<ReplaceRuleEntity>,
        author: String = "Unknown Author",
        synopsis: String = "",
        language: String = "en",
        existingCover: ByteArray? = null
    ): ParsedEpub {
        val htmlEntries = entryNames
            .filter { name ->
                val lower = name.lowercase()
                (lower.endsWith(".xhtml") || lower.endsWith(".html") || lower.endsWith(".htm")) &&
                    !lower.contains("nav.") && !lower.contains("toc.")
            }
            .sortedWith(compareBy { naturalSortKey(it) })

        val isMegaBook = htmlEntries.size > 400
        val chapters = htmlEntries.mapIndexedNotNull { idx, name ->
            val rawBytes = readBytes(name, MAX_CHAPTER_BYTES) ?: return@mapIndexedNotNull null
            val raw = String(rawBytes, Charsets.UTF_8)
            val doc = Jsoup.parse(raw)
            val heading = doc.selectFirst("h1, h2, h3")?.text()?.trim()?.takeIf { it.isNotEmpty() }
                ?: name.substringAfterLast('/').substringBeforeLast('.').replace('_', ' ').ifBlank { "Chapter ${idx + 1}" }
            val cleaned = AutoFixEngine.cleanChapter(raw, heading, config, rules)
            if (cleaned.wordCount < 5 && htmlEntries.size > 1) null
            else ParsedEpubChapter(heading, if (isMegaBook) "" else raw, cleaned.cleanedText, cleaned.report.totalFixes, cleaned.wordCount)
        }

        val fallbackCover = existingCover ?: entryNames
            .filter { k ->
                val l = k.lowercase()
                l.endsWith(".jpg") || l.endsWith(".jpeg") || l.endsWith(".png") || l.endsWith(".webp")
            }
            .maxByOrNull { entrySize(it) }
            ?.let { readBytes(it, MAX_COVER_BYTES) }

        return ParsedEpub(defaultTitle, author, synopsis, language, fallbackCover, chapters, autoHealedStructure = true)
    }

    private fun resolvePath(baseDir: String, relative: String): String {
        val combined = (baseDir + relative).replace('\\', '/')
        val parts = mutableListOf<String>()
        for (segment in combined.split('/')) {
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
