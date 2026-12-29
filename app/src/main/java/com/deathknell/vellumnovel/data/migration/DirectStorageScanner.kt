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

data class BrowserDirEntry(
    val dir: File,
    val name: String,
    val directBookCount: Int,
    val recursiveBookCount: Int,
    val subDirCount: Int
)

data class ExplicitFolderScan(
    val bookFiles: List<File>,
    val backupFiles: List<File>
)

object DirectStorageScanner {

    private const val SNIFF_BYTES = 16 * 1024
    private const val BROWSER_NODE_BUDGET = 1_500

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
    private val EXPLICIT_BOOK_EXTENSIONS = setOf("epub", "fb2", "txt", "md", "html", "htm")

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

    fun defaultBrowseStartDir(): File {
        val root = Environment.getExternalStorageDirectory()
        val download = File(root, "Download")
        return if (download.isDirectory) download else root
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
                // Check extension BEFORE expensive FUSE stat() calls on files!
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

        // Sort backups OLDEST-TO-NEWEST so newer backups always win during reconciliation!
        val backups = detectedBackups.values.sortedBy { it.file.lastModified() }
        val elapsed = System.currentTimeMillis() - startMs
        return StorageScanResult(
            folders = folders,
            backups = backups,
            totalBooks = folders.sumOf { it.files.size },
            scanTimeMs = elapsed
        )
    }

    fun listBrowserEntries(dir: File): List<BrowserDirEntry> {
        val children = runCatching { dir.listFiles() }.getOrNull() ?: return emptyList()
        return children
            .filter { it.isDirectory && !it.name.startsWith(".") && it.name.lowercase() !in SKIP_TOP_LEVEL_DIRS }
            .map { sub ->
                val subChildren = runCatching { sub.listFiles() }.getOrNull().orEmpty()
                val directBooks = subChildren.count {
                    val ext = it.name.substringAfterLast('.', "").lowercase()
                    ext in BOOK_EXTENSIONS && it.isFile && it.length() > 0L
                }
                val subDirs = subChildren.count { it.isDirectory && !it.name.startsWith(".") && it.name.lowercase() !in SKIP_TOP_LEVEL_DIRS }
                val recursiveBooks = countBooksQuick(sub, maxDepth = 3, nodeBudget = BROWSER_NODE_BUDGET)
                BrowserDirEntry(
                    dir = sub,
                    name = sub.name,
                    directBookCount = directBooks,
                    recursiveBookCount = recursiveBooks,
                    subDirCount = subDirs
                )
            }
            .sortedWith(
                compareByDescending<BrowserDirEntry> { it.recursiveBookCount > 0 }
                    .thenByDescending { it.recursiveBookCount }
                    .thenBy { it.name.lowercase() }
            )
    }

    fun countDirectAndNestedBooks(folder: File, maxDepth: Int = 6): Int = countBooksQuick(folder, maxDepth, nodeBudget = 5_000)

    fun scanExplicitFolder(folder: File, maxDepth: Int = 6): ExplicitFolderScan {
        if (!folder.exists() || !folder.isDirectory) return ExplicitFolderScan(emptyList(), emptyList())
        val visited = mutableSetOf<String>()
        val seenFiles = mutableSetOf<String>()
        val books = mutableListOf<File>()
        val backups = mutableListOf<File>()
        val queue = ArrayDeque<Pair<File, Int>>()
        queue.add(folder to 0)
        visited.add(safeCanonical(folder))

        while (queue.isNotEmpty()) {
            val (dir, depth) = queue.removeFirst()
            val children = runCatching { dir.listFiles() }.getOrNull() ?: continue
            for (child in children) {
                if (child.name.startsWith(".")) continue
                if (child.isDirectory) {
                    if (depth < maxDepth && child.name.lowercase() !in SKIP_TOP_LEVEL_DIRS) {
                        val canon = safeCanonical(child)
                        if (visited.add(canon)) queue.add(child to (depth + 1))
                    }
                    continue
                }
                val ext = child.name.substringAfterLast('.', "").lowercase()
                if (ext !in EXPLICIT_BOOK_EXTENSIONS && ext != "json") continue
                if (!child.isFile || child.length() <= 0L) continue
                if (!seenFiles.add(safeCanonical(child))) continue
                if (ext == "txt" || ext == "json") {
                    val kind = sniffBackupKind(child)
                    if (kind == DetectedFileKind.QUICKNOVEL_BACKUP || kind == DetectedFileKind.VELLUM_BACKUP) {
                        backups.add(child)
                    } else if (ext == "txt") {
                        books.add(child)
                    }
                } else {
                    books.add(child)
                }
            }
        }
        return ExplicitFolderScan(
            bookFiles = books.sortedBy { it.name.lowercase() },
            backupFiles = backups.sortedBy { it.lastModified() }
        )
    }

    private fun countBooksQuick(folder: File, maxDepth: Int, nodeBudget: Int): Int {
        var count = 0
        var nodesVisited = 0
        val visited = mutableSetOf<String>()
        val queue = ArrayDeque<Pair<File, Int>>()
        queue.add(folder to 0)
        visited.add(safeCanonical(folder))
        while (queue.isNotEmpty() && nodesVisited < nodeBudget) {
            val (dir, depth) = queue.removeFirst()
            val children = runCatching { dir.listFiles() }.getOrNull() ?: continue
            val inBookDir = dir.name.lowercase() in KNOWN_BOOK_DIR_SEGMENTS
            for (child in children) {
                if (++nodesVisited > nodeBudget) break
                if (child.name.startsWith(".")) continue
                if (child.isDirectory) {
                    if (depth < maxDepth && child.name.lowercase() !in SKIP_TOP_LEVEL_DIRS) {
                        val canon = safeCanonical(child)
                        if (visited.add(canon)) queue.add(child to (depth + 1))
                    }
                    continue
                }
                val ext = child.name.substringAfterLast('.', "").lowercase()
                if (ext in BOOK_EXTENSIONS || (ext == "txt" && inBookDir && child.length() >= 4096L && sniffBackupKind(child) == DetectedFileKind.PLAIN_BOOK)) {
                    count++
                }
            }
        }
        return count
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
