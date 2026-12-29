package com.deathknell.vellumnovel.data.migration

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileInputStream
import java.util.ArrayDeque

data class DetectedBookFolder(
    val dirPath: String,
    val displayPath: String,
    val files: List<File>,
    val totalBytes: Long
)

data class DetectedBackupFile(
    val file: File,
    val displayPath: String,
    val kind: DetectedFileKind,
    val sizeBytes: Long
)

data class StorageScanResult(
    val folders: List<DetectedBookFolder>,
    val backups: List<DetectedBackupFile>,
    val totalBooks: Int,
    val scanTimeMs: Long
)

object DirectStorageScanner {

    private const val SNIFF_BYTES = 16 * 1024

    private val PRIORITY_ROOT_NAMES = listOf(
        "Download", "Downloads", "Books", "Documents", "QuickNovel", "LNReader", "eBooks", "Novels"
    )

    private val SKIP_TOP_LEVEL_DIRS = setOf(
        "android", "dcim", "pictures", "movies", "music",
        "alarms", "notifications", "ringtones", "recordings", "audiobooks", "podcasts",
        "lost+found", "whatsapp"
    )

    private val KNOWN_BOOK_DIR_SEGMENTS = setOf(
        "epub", "epubs", "novels", "novel", "books", "book", "ebooks", "ebook",
        "lightnovels", "light novels", "quicknovel", "lnreader", "webnovels", "web novels"
    )

    private val BACKUP_DIR_SEGMENTS = setOf(
        "download", "downloads", "backup", "backups", "quicknovel", "documents", "neoqn"
    )

    private val BOOK_EXTENSIONS = setOf("epub", "fb2")

    fun hasAllFilesPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun scanStorage(rootDir: File = Environment.getExternalStorageDirectory()): StorageScanResult {
        val startMs = System.currentTimeMillis()
        if (!rootDir.exists() || !rootDir.isDirectory) {
            return StorageScanResult(emptyList(), emptyList(), 0, 0L)
        }

        val rootCanonical = safeCanonical(rootDir)
        val visitedDirs = mutableSetOf<String>()
        val booksByFolder = linkedMapOf<String, MutableList<File>>()
        val detectedFiles = mutableSetOf<String>()
        val detectedBackups = linkedMapOf<String, DetectedBackupFile>()
        val queue = ArrayDeque<Pair<File, Int>>()

        for (name in PRIORITY_ROOT_NAMES) {
            val candidate = File(rootDir, name)
            if (candidate.isDirectory) {
                val canon = safeCanonical(candidate)
                if (visitedDirs.add(canon)) queue.add(candidate to 1)
            }
        }

        rootDir.listFiles()?.forEach { child ->
            if (child.isDirectory && !child.name.startsWith(".") && child.name.lowercase() !in SKIP_TOP_LEVEL_DIRS) {
                val canon = safeCanonical(child)
                if (visitedDirs.add(canon)) queue.add(child to 1)
            }
        }

        while (queue.isNotEmpty()) {
            val (dir, depth) = queue.removeFirst()
            val children = runCatching { dir.listFiles() }.getOrNull() ?: continue
            val relDir = relativePath(rootCanonical, dir)
            val relSegmentsLower = relDir.split('/').filter { it.isNotEmpty() }.map { it.lowercase() }
            val inKnownBookDir = relSegmentsLower.any { it in KNOWN_BOOK_DIR_SEGMENTS }
            val inBackupCandidateDir = depth <= 2 || relSegmentsLower.any { it in BACKUP_DIR_SEGMENTS }

            for (child in children) {
                val name = child.name
                if (name.startsWith(".")) continue
                    // The ending is looked at first, because asking about a file on shared storage is slow.
                val ext = name.substringAfterLast('.', "").lowercase()
                if (child.isDirectory) {
                    if (depth < 4 && name.lowercase() !in SKIP_TOP_LEVEL_DIRS) {
                        val canon = safeCanonical(child)
                        if (visitedDirs.add(canon)) queue.add(child to (depth + 1))
                    }
                    continue
                }
                if (ext !in BOOK_EXTENSIONS && ext != "txt" && ext != "json") continue
                val size = child.length()
                if (size <= 0L) continue
                val fileCanon = safeCanonical(child)
                if (!detectedFiles.add(fileCanon)) continue

                when {
                    ext in BOOK_EXTENSIONS -> {
                        val dirKey = safeCanonical(dir)
                        booksByFolder.getOrPut(dirKey) { mutableListOf() }.add(child)
                    }
                    ext == "txt" -> {
                        val backupKind = if (inBackupCandidateDir || name.contains("backup", ignoreCase = true)) {
                            sniffBackupKind(child)
                        } else DetectedFileKind.PLAIN_BOOK
                        if (backupKind == DetectedFileKind.QUICKNOVEL_BACKUP || backupKind == DetectedFileKind.VELLUM_BACKUP) {
                            detectedBackups[fileCanon] = DetectedBackupFile(
                                file = child,
                                displayPath = relativePath(rootCanonical, child),
                                kind = backupKind,
                                sizeBytes = size
                            )
                        } else if (inKnownBookDir && size >= 4096L) {
                            val dirKey = safeCanonical(dir)
                            booksByFolder.getOrPut(dirKey) { mutableListOf() }.add(child)
                        }
                    }
                    ext == "json" -> {
                        if (inBackupCandidateDir || name.contains("backup", ignoreCase = true) || name.contains("qn", ignoreCase = true)) {
                            val backupKind = sniffBackupKind(child)
                            if (backupKind == DetectedFileKind.QUICKNOVEL_BACKUP || backupKind == DetectedFileKind.VELLUM_BACKUP) {
                                detectedBackups[fileCanon] = DetectedBackupFile(
                                    file = child,
                                    displayPath = relativePath(rootCanonical, child),
                                    kind = backupKind,
                                    sizeBytes = size
                                )
                            }
                        }
                    }
                }
            }
        }

        val folders = booksByFolder.values.mapNotNull { fileList ->
            val sortedFiles = fileList.sortedBy { it.name.lowercase() }
            val parent = sortedFiles.firstOrNull()?.parentFile ?: return@mapNotNull null
            val display = relativePath(rootCanonical, parent).ifBlank { parent.name }
            DetectedBookFolder(
                dirPath = parent.absolutePath,
                displayPath = display,
                files = sortedFiles,
                totalBytes = sortedFiles.sumOf { it.length() }
            )
        }.sortedWith(
            compareByDescending<DetectedBookFolder> { it.displayPath.equals("Download/Epub", ignoreCase = true) }
                .thenByDescending { it.displayPath.endsWith("/Epub", ignoreCase = true) }
                .thenByDescending { it.files.size }
                .thenBy { it.displayPath.lowercase() }
        )

        // Oldest first, so the newest backup has the last word.
        val backups = detectedBackups.values.sortedBy { it.file.lastModified() }
        val elapsed = System.currentTimeMillis() - startMs
        return StorageScanResult(
            folders = folders,
            backups = backups,
            totalBooks = folders.sumOf { it.files.size },
            scanTimeMs = elapsed
        )
    }

    fun sniffBackupKind(file: File): DetectedFileKind {
        val head = runCatching {
            FileInputStream(file).use { stream ->
                val buf = ByteArray(SNIFF_BYTES)
                val read = stream.read(buf)
                if (read > 0) String(buf, 0, read, Charsets.UTF_8) else ""
            }
        }.getOrDefault("")
        return QuickNovelBackupParser.detectFileKind(head)
    }

    fun safeCanonical(file: File): String =
        runCatching { file.canonicalPath }.getOrElse { file.absolutePath }

    fun relativePath(rootCanonical: String, target: File): String {
        val t = safeCanonical(target)
        val prefix = if (rootCanonical.endsWith("/")) rootCanonical else "$rootCanonical/"
        return when {
            t == rootCanonical -> ""
            t.startsWith(prefix) -> t.removePrefix(prefix)
            else -> t.substringAfterLast('/')
        }
    }
}
