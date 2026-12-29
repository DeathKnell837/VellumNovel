package com.deathknell.vellumnovel.data.engine

import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File

/**
 * Holds the finished chapters of one book in a temporary file between reading the book and saving it.
 * That keeps memory flat for books with thousands of chapters, and it keeps the database locked only
 * for the short time the chapters are written.
 */
class ChapterStage(private val file: File) : Closeable {
    private val out = DataOutputStream(file.outputStream().buffered(64 * 1024))

    var count = 0
        private set
    var firstTitle = ""
        private set
    var lastTitle = ""
        private set

    fun add(chapter: ParsedEpubChapter) {
        if (count == 0) firstTitle = chapter.title
        lastTitle = chapter.title
        writeText(chapter.title)
        writeText(chapter.rawHtml)
        writeText(chapter.cleanedText)
        out.writeInt(chapter.autoFixCount)
        out.writeInt(chapter.wordCount)
        count++
    }

    /** Hands the chapters back in order, a few at a time. [onBatch] gets the index of its first one. */
    suspend fun forEachBatch(maxChapters: Int = 50, maxChars: Int = 1_500_000, onBatch: suspend (Int, List<ParsedEpubChapter>) -> Unit) {
        out.flush()
        DataInputStream(file.inputStream().buffered(64 * 1024)).use { input ->
            val batch = ArrayList<ParsedEpubChapter>(maxChapters)
            var chars = 0
            var start = 0
            repeat(count) {
                val chapter = ParsedEpubChapter(
                    title = readText(input),
                    rawHtml = readText(input),
                    cleanedText = readText(input),
                    autoFixCount = input.readInt(),
                    wordCount = input.readInt()
                )
                batch.add(chapter)
                chars += chapter.rawHtml.length + chapter.cleanedText.length
                if (batch.size >= maxChapters || chars >= maxChars) {
                    onBatch(start, batch.toList())
                    start += batch.size
                    batch.clear()
                    chars = 0
                }
            }
            if (batch.isNotEmpty()) onBatch(start, batch.toList())
        }
    }

    override fun close() {
        runCatching { out.close() }
        file.delete()
    }

    private fun writeText(text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        out.writeInt(bytes.size)
        out.write(bytes)
    }

    private fun readText(input: DataInputStream): String {
        val size = input.readInt()
        if (size < 0) throw EOFException()
        val bytes = ByteArray(size)
        input.readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }
}
