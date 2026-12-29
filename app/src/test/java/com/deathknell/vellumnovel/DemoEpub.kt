package com.deathknell.vellumnovel

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Writes made-up EPUB files of any size for tests. */
class DemoEpub(
    private val title: String = "The Lantern Keeper",
    private val author: String = "M. K. Halvorsen",
    private val chapters: Int = 3,
    private val wordsEach: Int = 40,
    private val subjects: List<String> = emptyList(),
    private val extraMeta: String = "",
    private val coverPageOnly: Boolean = false,
    private val reverseFiles: Boolean = false,
    private val lockedPages: Boolean = false,
    private val headingsInside: Int = 0
) {
    fun writeTo(file: File): File {
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            fun add(name: String, body: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(body)
                zip.closeEntry()
            }
            add("META-INF/container.xml", """<container><rootfiles><rootfile full-path="OEBPS/book.opf"/></rootfiles></container>""".toByteArray())
            if (lockedPages) add(
                "META-INF/encryption.xml",
                """<encryption xmlns:enc="e"><enc:EncryptedData><enc:CipherData><enc:CipherReference URI="OEBPS/text/ch1.xhtml"/></enc:CipherData></enc:EncryptedData></encryption>""".toByteArray()
            )
            add("OEBPS/book.opf", opf().toByteArray())
            if (coverPageOnly) {
                add("OEBPS/text/front.xhtml", """<html><body><svg><image xlink:href="../pics/front%20page.jpg"/></svg></body></html>""".toByteArray())
                add("OEBPS/pics/front page.jpg", IMAGE)
            }
            val order = (1..chapters).let { if (reverseFiles) it.reversed() else it }
            for (n in order) add("OEBPS/text/ch$n.xhtml", page(n).toByteArray())
        }
        return file
    }

    private fun opf() = buildString {
        append("""<package xmlns:dc="d"><metadata><dc:title>$title</dc:title><dc:creator>$author</dc:creator>""")
        subjects.forEach { append("<dc:subject>$it</dc:subject>") }
        append(extraMeta)
        append("</metadata><manifest>")
        if (coverPageOnly) {
            append("""<item id="p0" href="text/front.xhtml" media-type="application/xhtml+xml"/>""")
            append("""<item id="pic" href="pics/front%20page.jpg" media-type="image/jpeg"/>""")
        }
        for (n in 1..chapters) append("""<item id="p$n" href="text/ch$n.xhtml" media-type="application/xhtml+xml"/>""")
        append("</manifest><spine>")
        if (coverPageOnly) append("""<itemref idref="p0"/>""")
        for (n in 1..chapters) append("""<itemref idref="p$n"/>""")
        append("</spine></package>")
    }

    private fun page(n: Int) = buildString {
        append("<html><head><title>$title</title></head><body><h1>Chapter $n</h1>")
        if (headingsInside > 0) {
            repeat(headingsInside) { h ->
                append("<p>Chapter ${h + 1}: Door ${h + 1}</p>")
                paragraphs(wordsEach / headingsInside, h)
            }
        } else {
            paragraphs(wordsEach, n)
        }
        append("</body></html>")
    }

    private fun StringBuilder.paragraphs(words: Int, seed: Int) {
        var left = words
        while (left > 0) {
            append("<p>")
            repeat(minOf(40, left)) { append(WORDS[(it * 7 + seed + left) % WORDS.size]).append(' ') }
            append("</p>")
            left -= 40
        }
    }

    companion object {
        val IMAGE = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 9, 8, 7, 6)
        private val WORDS = listOf("rain", "ticked", "against", "tall", "windows", "while", "ledger", "opened", "itself", "quietly", "at", "a", "page")
    }
}
