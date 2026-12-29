package com.deathknell.vellumnovel.data.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.deathknell.vellumnovel.data.edits.ShownTags
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class NothingToExportException : IllegalStateException("No chapter of this book is saved on the phone.")

/** Writes a book as an EPUB. Only one chapter's text is in memory at a time. */
object EpubExporter {

    /** Returns the file and how many chapters are in it. */
    suspend fun exportFromDatabase(
        context: Context,
        db: VellumDatabase,
        novelId: String,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Pair<File, Int> = withContext(Dispatchers.IO) {
        val novel = db.novelDao().getById(novelId) ?: error("The book is not in the app any more.")
        val rows = db.chapterDao().getChapterRowsOnce(novelId).filter { it.isDownloaded }
        val outFile = File(File(context.cacheDir, "exports").apply { mkdirs() }, "${fileNameFor(novel.title)}.epub")
        val written = FileOutputStream(outFile).use { out ->
            export(novel, rows.size, out, coverFor(novel)) { i ->
                if (i % 10 == 0) onProgress(i, rows.size)
                db.chapterDao().getById(rows[i].id)
            }
        }
        if (written == 0) {
            outFile.delete()
            throw NothingToExportException()
        }
        outFile to written
    }

    /** Kept for callers that already hold every chapter. Prefer [exportFromDatabase]. */
    suspend fun exportToFile(novel: NovelEntity, chapters: List<ChapterEntity>, outputFile: File, coverBytes: ByteArray? = null): File {
        outputFile.parentFile?.mkdirs()
        val sorted = chapters.sortedBy { it.chapterIndex }
        FileOutputStream(outputFile).use { out -> export(novel, sorted.size, out, coverBytes) { sorted[it] } }
        return outputFile
    }

    fun fileNameFor(title: String): String =
        title.replace(Regex("[^\\p{L}\\p{N}._-]+"), " ").trim(' ', '.', '_', '-').take(80).trim().ifEmpty { "Book" }

    /**
     * Asks [chapterAt] for each of [count] chapters in turn and skips those without text.
     * Returns how many were written. Does not close [output].
     */
    suspend fun export(
        novel: NovelEntity,
        count: Int,
        output: OutputStream,
        cover: ByteArray? = null,
        chapterAt: suspend (Int) -> ChapterEntity?
    ): Int {
        val bookId = "urn:uuid:${UUID.nameUUIDFromBytes(novel.id.toByteArray())}"
        val language = escapeXml(novel.language.trim().ifBlank { "en" })
        val image = cover?.takeIf { it.isNotEmpty() }?.let { it to imageType(it) }
        val titles = ArrayList<String>(count)

        val zip = ZipOutputStream(output)
        // The rules for this file type want this entry first and not compressed.
        val mime = "application/epub+zip".toByteArray(Charsets.US_ASCII)
        zip.putNextEntry(ZipEntry("mimetype").apply {
            method = ZipEntry.STORED
            size = mime.size.toLong()
            compressedSize = mime.size.toLong()
            crc = CRC32().apply { update(mime) }.value
        })
        zip.write(mime)
        zip.closeEntry()

        zip.text(
            "META-INF/container.xml",
            """<?xml version="1.0" encoding="UTF-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles>
    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
  </rootfiles>
</container>"""
        )
        zip.text(
            "OEBPS/styles.css",
            """body { font-family: serif; line-height: 1.6; margin: 5%; }
h1 { line-height: 1.25; margin: 1.5em 0 0.8em 0; text-align: center; }
p { margin: 0 0 0.9em 0; }
.scene-break { text-align: center; margin: 1.6em 0; }
nav ol { list-style: none; padding-left: 0; }
nav li { margin: 0.45em 0; }"""
        )
        if (image != null) zip.bytes("OEBPS/${image.second.fileName}", image.first)

        for (i in 0 until count) {
            val chapter = chapterAt(i) ?: continue
            val text = chapter.cleanedContent.ifBlank { AutoFixEngine.extractHtmlToText(chapter.rawContent) }
            if (text.isBlank()) continue
            val title = chapter.title.trim().ifEmpty { "Chapter ${chapter.chapterIndex + 1}" }
            titles.add(title)
            zip.text("OEBPS/${chapterFile(titles.size)}", chapterPage(title, text, language))
        }

        zip.text("OEBPS/nav.xhtml", buildString {
            append(
                """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE html>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" lang="$language" xml:lang="$language">
<head>
  <meta charset="UTF-8"/>
  <title>Contents</title>
  <link rel="stylesheet" type="text/css" href="styles.css"/>
</head>
<body>
  <nav epub:type="toc" id="toc">
    <h1>Contents</h1>
    <ol>
"""
            )
            titles.forEachIndexed { i, t -> append("      <li><a href=\"${chapterFile(i + 1)}\">${escapeXml(t)}</a></li>\n") }
            append("    </ol>\n  </nav>\n</body>\n</html>")
        })

        // Older reading apps only know this second table of contents.
        zip.text("OEBPS/toc.ncx", buildString {
            append(
                """<?xml version="1.0" encoding="UTF-8"?>
<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
  <head>
    <meta name="dtb:uid" content="$bookId"/>
    <meta name="dtb:depth" content="1"/>
    <meta name="dtb:totalPageCount" content="0"/>
    <meta name="dtb:maxPageNumber" content="0"/>
  </head>
  <docTitle><text>${escapeXml(novel.title)}</text></docTitle>
  <navMap>
"""
            )
            titles.forEachIndexed { i, t ->
                append("    <navPoint id=\"nav-${i + 1}\" playOrder=\"${i + 1}\"><navLabel><text>${escapeXml(t)}</text></navLabel><content src=\"${chapterFile(i + 1)}\"/></navPoint>\n")
            }
            append("  </navMap>\n</ncx>")
        })

        zip.text("OEBPS/content.opf", buildString {
            append(
                """<?xml version="1.0" encoding="UTF-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="BookId">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:identifier id="BookId">$bookId</dc:identifier>
    <dc:title>${escapeXml(novel.title.ifBlank { "Book" })}</dc:title>
    <dc:creator>${escapeXml(novel.author.ifBlank { "Unknown Author" })}</dc:creator>
    <dc:language>$language</dc:language>
"""
            )
            if (novel.synopsis.isNotBlank()) append("    <dc:description>${escapeXml(novel.synopsis)}</dc:description>\n")
            ShownTags.of(novel.tags).forEach { append("    <dc:subject>${escapeXml(it)}</dc:subject>\n") }
            append("    <meta property=\"dcterms:modified\">${Instant.now().truncatedTo(ChronoUnit.SECONDS)}</meta>\n")
            if (image != null) append("    <meta name=\"cover\" content=\"cover-image\"/>\n")
            append("  </metadata>\n  <manifest>\n")
            append("    <item id=\"css\" href=\"styles.css\" media-type=\"text/css\"/>\n")
            append("    <item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/>\n")
            append("    <item id=\"ncx\" href=\"toc.ncx\" media-type=\"application/x-dtbncx+xml\"/>\n")
            if (image != null) append("    <item id=\"cover-image\" href=\"${image.second.fileName}\" media-type=\"${image.second.mime}\" properties=\"cover-image\"/>\n")
            for (n in 1..titles.size) append("    <item id=\"ch$n\" href=\"${chapterFile(n)}\" media-type=\"application/xhtml+xml\"/>\n")
            append("  </manifest>\n  <spine toc=\"ncx\">\n")
            for (n in 1..titles.size) append("    <itemref idref=\"ch$n\"/>\n")
            append("  </spine>\n</package>")
        })
        zip.finish()
        zip.flush()
        return titles.size
    }

    private val blankLine = Regex("\\n\\s*\\n+")
    private val sceneBreak = Regex("^([*#=~\\u2014\\u2013\\-\\u2022\\u00B7]\\s*){3,}$")

    private fun chapterPage(title: String, text: String, language: String) = buildString {
        append(
            """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE html>
<html xmlns="http://www.w3.org/1999/xhtml" lang="$language" xml:lang="$language">
<head>
  <meta charset="UTF-8"/>
  <title>${escapeXml(title)}</title>
  <link rel="stylesheet" type="text/css" href="styles.css"/>
</head>
<body>
  <h1>${escapeXml(title)}</h1>
"""
        )
        for (part in text.split(blankLine)) {
            val para = part.trim()
            if (para.isEmpty()) continue
            if (sceneBreak.matches(para)) append("  <p class=\"scene-break\">${escapeXml(para)}</p>\n")
            else append("  <p>${escapeXml(para).replace("\n", "<br/>")}</p>\n")
        }
        append("</body>\n</html>")
    }

    /** The saved cover as a JPEG, because many reading apps can't show the WebP the app keeps. */
    private fun coverFor(novel: NovelEntity): ByteArray? {
        val bytes = novel.localCoverPath?.let(::File)?.takeIf { it.isFile }?.readBytes() ?: return null
        if (imageType(bytes) != ImageType.WEBP) return bytes
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }

    private enum class ImageType(val fileName: String, val mime: String) {
        JPEG("cover.jpg", "image/jpeg"),
        PNG("cover.png", "image/png"),
        GIF("cover.gif", "image/gif"),
        WEBP("cover.webp", "image/webp")
    }

    private fun imageType(b: ByteArray): ImageType {
        fun at(i: Int) = if (i < b.size) b[i].toInt() and 0xFF else -1
        return when {
            at(0) == 0x89 && at(1) == 'P'.code -> ImageType.PNG
            at(0) == 'G'.code && at(1) == 'I'.code -> ImageType.GIF
            at(0) == 'R'.code && at(1) == 'I'.code && at(8) == 'W'.code && at(9) == 'E'.code -> ImageType.WEBP
            else -> ImageType.JPEG
        }
    }

    private fun chapterFile(number: Int): String = "chapter_${number.toString().padStart(4, '0')}.xhtml"

    private fun ZipOutputStream.text(name: String, content: String) = bytes(name, content.toByteArray(Charsets.UTF_8))

    private fun ZipOutputStream.bytes(name: String, content: ByteArray) {
        putNextEntry(ZipEntry(name))
        write(content)
        closeEntry()
    }

    /** Also drops control characters, which would make the whole chapter unreadable in strict apps. */
    private fun escapeXml(input: String): String = buildString(input.length + 16) {
        for (c in input) when {
            c == '&' -> append("&amp;")
            c == '<' -> append("&lt;")
            c == '>' -> append("&gt;")
            c == '"' -> append("&quot;")
            c < ' ' && c != '\n' && c != '\t' -> Unit
            c == '\uFFFE' || c == '\uFFFF' -> Unit
            else -> append(c)
        }
    }
}
