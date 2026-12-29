package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.migration.DirectStorageScanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class DirectStorageScannerTest {

    @Test
    fun scanStorageFindsDownloadEpubAndBackups() {
        val root = Files.createTempDirectory("vellum_scan_test").toFile()
        try {
            val epubDir = root.resolve("Download/Epub").apply { mkdirs() }
            epubDir.resolve("book1.epub").writeBytes(ByteArray(128))
            epubDir.resolve("book2.epub").writeBytes(ByteArray(256))
            val dlDir = root.resolve("Download").apply { mkdirs() }
            dlDir.resolve("QN_Backup_2026.txt").writeText("""{"datastore":{"_Int":{"reader_epub_position":{}}}}""")

            val result = DirectStorageScanner.scanStorage(root)
            assertEquals(1, result.folders.size)
            assertEquals(2, result.folders[0].files.size)
            assertTrue(result.folders[0].displayPath.equals("Download/Epub", ignoreCase = true))
            assertEquals(1, result.backups.size)
            assertEquals("QN_Backup_2026.txt", result.backups[0].file.name)
        } finally {
            root.deleteRecursively()
        }
    }
}
