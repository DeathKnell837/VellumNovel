package com.deathknell.vellumnovel.data.engine

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object EpubExporter {

    fun exportToBytes(
        novel: NovelEntity,
        chapters: List<ChapterEntity>,
        coverBytes: ByteArray? = null
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        exportToStream(novel, chapters, baos, coverBytes)
        return baos.toByteArray()
    }

    fun exportToFile(
        novel: NovelEntity,
        chapters: List<ChapterEntity>,
        outputFile: File,
        coverBytes: ByteArray? = null
    ): File {
        outputFile.parentFile?.mkdirs()
        FileOutputStream(outputFile).use { fos ->
            exportToStream(novel, chapters, fos, coverBytes)
        }
        return outputFile
    }

    fun exportToStream(
        novel: NovelEntity,
        chapters: List<ChapterEntity>,
        outputStream: OutputStream,
        coverBytes: ByteArray? = null
    ) {
        val sortedChapters = chapters.sortedBy { it.chapterIndex }
        val bookUuid = "urn:uuid:${UUID.nameUUIDFromBytes(novel.id.toByteArray(StandardCharsets.UTF_8))}"
        val hasCover = coverBytes != null && coverBytes.isNotEmpty()
        val modifiedIso = Instant.now().toString().substringBefore('.') + "Z"

        ZipOutputStream(outputStream).use { zos ->
            // 1. EPUB spec requires `mimetype` as entry #0, UNCOMPRESSED (STORED)
            val mimeBytes = "application/epub+zip".toByteArray(StandardCharsets.US_ASCII)
            val mimeEntry = ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mimeBytes.size.toLong()
                compressedSize = mimeBytes.size.toLong()
                val crc = CRC32().apply { update(mimeBytes) }
                this.crc = crc.value
            }
            zos.putNextEntry(mimeEntry)
            zos.write(mimeBytes)
            zos.closeEntry()

            // 2. META-INF/container.xml
            writeTextEntry(
                zos,
                "META-INF/container.xml",
                """<?xml version="1.0" encoding="UTF-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles>
    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
  </rootfiles>
</container>"""
            )

            // 3. CSS stylesheet
            writeTextEntry(
                zos,
                "OEBPS/styles.css",
                """body { font-family: Georgia, serif; line-height: 1.65; margin: 5%; color: #1E1C1A; }
h1, h2 { font-family: Georgia, serif; line-height: 1.25; margin-top: 1.5em; margin-bottom: 0.8em; text-align: center; }
p { margin: 0 0 0.9em 0; text-indent: 0; }
.scene-break { text-align: center; letter-spacing: 0.35em; margin: 1.6em 0; opacity: 0.65; }
nav ol { list-style: none; padding-left: 0; }
nav li { margin: 0.45em 0; }"""
            )

            // 4. Optional Cover Image
            if (hasCover) {
                writeBinaryEntry(zos, "OEBPS/cover.jpg", coverBytes!!)
            }

            // 5. Chapter XHTML documents
            sortedChapters.forEachIndexed { idx, chapter ->
                val fileName = chapterFileName(idx)
                val bodyHtml = chapter.displayContent
                    .split(Regex("\\n\\s*\\n+"))
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString("\n") { para ->
                        if (Regex("^([*#=~—–\\-•·]\\s*){3,}$").matches(para)) {
                            """    <p class="scene-break">${escapeXml(para)}</p>"""
                        } else {
                            val escaped = escapeXml(para).replace("\n", "<br/>")
                            """    <p>$escaped</p>"""
                        }
                    }

                writeTextEntry(
                    zos,
                    "OEBPS/$fileName",
                    """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE html>
<html xmlns="http://www.w3.org/1999/xhtml" xml:lang="${escapeXml(novel.language.ifBlank { "en" })}">
<head>
  <meta charset="UTF-8"/>
  <title>${escapeXml(chapter.title)}</title>
  <link rel="stylesheet" type="text/css" href="styles.css"/>
</head>
<body>
  <h1>${escapeXml(chapter.title)}</h1>
$bodyHtml
</body>
</html>"""
                )
            }

            // 6. EPUB 3 nav.xhtml
            val navItems = sortedChapters.mapIndexed { idx, ch ->
                """      <li><a href="${chapterFileName(idx)}">${escapeXml(ch.title)}</a></li>"""
            }.joinToString("\n")
            writeTextEntry(
                zos,
                "OEBPS/nav.xhtml",
                """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE html>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
<head>
  <meta charset="UTF-8"/>
  <title>Table of Contents</title>
  <link rel="stylesheet" type="text/css" href="styles.css"/>
</head>
<body>
  <nav epub:type="toc" id="toc">
    <h1>Table of Contents</h1>
    <ol>
$navItems
    </ol>
  </nav>
</body>
</html>"""
            )

            // 7. EPUB 2 backwards-compatibility toc.ncx
            val ncxPoints = sortedChapters.mapIndexed { idx, ch ->
                """    <navPoint id="navPoint-${idx + 1}" playOrder="${idx + 1}">
      <navLabel><text>${escapeXml(ch.title)}</text></navLabel>
      <content src="${chapterFileName(idx)}"/>
    </navPoint>"""
            }.joinToString("\n")
            writeTextEntry(
                zos,
                "OEBPS/toc.ncx",
                """<?xml version="1.0" encoding="UTF-8"?>
<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
  <head>
    <meta name="dtb:uid" content="$bookUuid"/>
    <meta name="dtb:depth" content="1"/>
    <meta name="dtb:totalPageCount" content="0"/>
    <meta name="dtb:maxPageNumber" content="0"/>
  </head>
  <docTitle><text>${escapeXml(novel.title)}</text></docTitle>
  <navMap>
$ncxPoints
  </navMap>
</ncx>"""
            )

            // 8. OEBPS/content.opf
            val manifestItems = buildString {
                appendLine("""    <item id="css" href="styles.css" media-type="text/css"/>""")
                appendLine("""    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>""")
                appendLine("""    <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>""")
                if (hasCover) {
                    appendLine("""    <item id="cover-image" href="cover.jpg" media-type="image/jpeg" properties="cover-image"/>""")
                }
                sortedChapters.indices.forEach { idx ->
                    appendLine("""    <item id="ch_${idx + 1}" href="${chapterFileName(idx)}" media-type="application/xhtml+xml"/>""")
                }
            }.trimEnd()

            val spineItems = sortedChapters.indices.joinToString("\n") { idx ->
                """    <itemref idref="ch_${idx + 1}"/>"""
            }

            val coverMeta = if (hasCover) """    <meta name="cover" content="cover-image"/>""" else ""

            writeTextEntry(
                zos,
                "OEBPS/content.opf",
                """<?xml version="1.0" encoding="UTF-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="BookId">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:identifier id="BookId">$bookUuid</dc:identifier>
    <dc:title>${escapeXml(novel.title)}</dc:title>
    <dc:creator>${escapeXml(novel.author)}</dc:creator>
    <dc:language>${escapeXml(novel.language.ifBlank { "en" })}</dc:language>
    <dc:description>${escapeXml(novel.synopsis)}</dc:description>
    <dc:publisher>VellumNovel</dc:publisher>
    <meta property="dcterms:modified">$modifiedIso</meta>
$coverMeta
  </metadata>
  <manifest>
$manifestItems
  </manifest>
  <spine toc="ncx">
$spineItems
  </spine>
</package>"""
            )
        }
    }

    private fun chapterFileName(idx: Int): String = "chapter_${(idx + 1).toString().padStart(4, '0')}.xhtml"

    private fun writeTextEntry(zos: ZipOutputStream, name: String, content: String) {
        writeBinaryEntry(zos, name, content.toByteArray(StandardCharsets.UTF_8))
    }

    private fun writeBinaryEntry(zos: ZipOutputStream, name: String, bytes: ByteArray) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(bytes)
        zos.closeEntry()
    }

    private fun escapeXml(input: String): String = input
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
