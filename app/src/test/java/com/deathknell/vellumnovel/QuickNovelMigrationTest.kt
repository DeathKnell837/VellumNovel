package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.engine.EpubParser
import com.deathknell.vellumnovel.data.migration.DetectedFileKind
import com.deathknell.vellumnovel.data.migration.MigrationReconciler
import com.deathknell.vellumnovel.data.migration.QuickNovelBackupParser
import com.deathknell.vellumnovel.data.local.NovelEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class QuickNovelMigrationTest {

    @Test
    fun detectsQuickNovelAndVellumBackupsByContent() {
        assertEquals(DetectedFileKind.QUICKNOVEL_BACKUP, QuickNovelBackupParser.detectFileKind("""{"datastore":{"_String":{}},"settings":{}}"""))
        assertEquals(DetectedFileKind.VELLUM_BACKUP, QuickNovelBackupParser.detectFileKind("""{"version":1,"novels":[]}"""))
        assertEquals(DetectedFileKind.PLAIN_BOOK, QuickNovelBackupParser.detectFileKind("Chapter 1\n\nIt was a dark and stormy night."))
    }

    @Test
    fun parsesQuickNovel39BackupWithNegativeIdBitSetAndSlashTitle() {
        // BitSet with chapters 0, 2, 5 read -> byte 0 = 0b00100101 = 37
        val b64BitSet = Base64.getEncoder().encodeToString(byteArrayOf(37))
        val title = "Re:Zero / Arc 1"
        val id = -123456
        val backupJson = """{
          "datastore": {
            "_String": {
              "result_bookmarked_state/$id": "5",
              "result_bookmarked/$id": "{\"source\":\"https://example.com/rz\",\"name\":\"$title\",\"apiName\":\"NovelBin\",\"id\":$id,\"author\":\"Tappei\",\"rating\":850,\"totalChapters\":400,\"cachedTime\":1735000000000,\"synopsis\":\"Time loop\"}",
              "downloads_size/$id": "120",
              "reader_epub_visual_position/$id": "42",
              "reader_epub_position_chapter/$title": "\"Chapter 43: Return\"",
              "reader_epub_read_biset/$id": "\"$b64BitSet\"",
              "reader_epub_position_read/$title/10": "1735000005000"
            }
          },
          "settings": {}
        }"""

        val parsed = QuickNovelBackupParser.parse(backupJson)
        assertEquals("QuickNovel 3.9+", parsed.flavor)
        assertEquals(1, parsed.novels.size)
        val n = parsed.novels.first()
        assertEquals(id, n.qnId)
        assertEquals(title, n.title)
        assertEquals(5, n.readTypeId) // READING
        assertEquals(4.25f, n.rating5, 0.01f)
        assertEquals(42, n.lastReadChapterIndex)
        assertEquals("Chapter 43: Return", n.lastChapterTitle)
        assertEquals(120, n.downloadedCount)
        assertTrue(n.readChapterIndices.containsAll(listOf(0, 2, 5, 10)))
    }

    @Test
    fun parsesNeoQnBackupWithTripleEncodedCategoriesNotesAndReplacements() {
        val neoJson = """{
          "datastore": {
            "_String": {
              "download_settings/CUSTOM_CATEGORIES": "\"[{\\\"id\\\":11,\\\"name\\\":\\\"Favorites\\\",\\\"isSystem\\\":false}]\"",
              "RESULT_USER_NOTE/99": "{\"note\":\"Peak fiction\"}",
              "novel_replacements/99": "{\"MC\":\"Klein\"}"
            }
          },
          "settings": {},
          "novels": [
            {
              "id": 99,
              "source": "https://example.com/lotm",
              "name": "Lord of the Mysteries",
              "author": "Cuttlefish",
              "apiName": "RoyalRoad",
              "bookmarkType": 11,
              "rating": 980,
              "downloadTotal": 1432,
              "downloadProgress": 1000
            }
          ]
        }"""
        val parsed = QuickNovelBackupParser.parse(neoJson)
        assertEquals("NeoQN", parsed.flavor)
        assertTrue(parsed.categories.any { it.id == 11 && it.name == "Favorites" })
        val n = parsed.novels.first()
        assertEquals("Lord of the Mysteries", n.title)
        assertEquals(11, n.readTypeId)
        assertEquals("Peak fiction", n.userNote)
        assertEquals("Klein", n.wordReplacements["MC"])
        assertEquals(1432, n.totalChapters)
    }

    @Test
    fun matchesSanitizedAndNormalizedTitles() {
        val entry = QuickNovelBackupParser.parse(
            """{"datastore":{"_String":{"result_bookmarked_state/1":"5","result_bookmarked/1":"{\"source\":\"\",\"name\":\"Player: Who Returned 10,000 Years Later?\",\"apiName\":\"NB\",\"id\":1,\"author\":\"Unknown\"}"}},"settings":{}}"""
        ).novels.first()
        val candidate = NovelEntity(
            id = "local_abc",
            sourceId = "local",
            externalId = "local_abc",
            title = "Player Who Returned 10,000 Years Later (Complete)",
            author = "Local Import"
        )
        val matched = MigrationReconciler.findBestNovelMatch(entry, listOf(candidate))
        assertEquals("local_abc", matched?.id)
    }

    @Test
    fun streamingEpubParserRejectsPathTraversalEntries() {
        val tmp = File.createTempFile("traversal_test_", ".epub")
        try {
            ZipOutputStream(FileOutputStream(tmp)).use { zos ->
                zos.putNextEntry(ZipEntry("../../evil.html"))
                zos.write("<html><body><h1>Evil</h1><p>Should never be read by parser.</p></body></html>".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("ch1.html"))
                zos.write("<html><body><h1>Safe Chapter</h1><p>Safe valid content inside the book archive.</p></body></html>".toByteArray())
                zos.closeEntry()
            }
            val parsed = EpubParser.parseFile(tmp, defaultTitle = "Safe Book")
            assertEquals(1, parsed.chapters.size)
            assertEquals("Safe Chapter", parsed.chapters.first().title)
        } finally {
            tmp.delete()
        }
    }
}
