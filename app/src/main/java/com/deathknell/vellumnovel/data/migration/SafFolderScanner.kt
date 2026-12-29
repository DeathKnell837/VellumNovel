package com.deathknell.vellumnovel.data.migration

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import java.util.ArrayDeque

data class ScannedDoc(
    val uri: Uri,
    val documentId: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val relativeFolder: String
) {
    val fingerprint: String
        get() = "$uri|$sizeBytes|$lastModified"

    val extension: String
        get() = displayName.substringAfterLast('.', "").lowercase()
}

object SafFolderScanner {

    private val PROJECTION = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_SIZE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED
    )

    private val SUPPORTED_EXTENSIONS = setOf("epub", "txt", "md", "html", "htm", "fb2", "json")
    private val SKIP_DIRS = setOf(".thumbnails", ".git", "@eaDir", "\$RECYCLE.BIN", "lost+found")

    fun takeTreePermission(context: Context, treeUri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
    }

    /**
     * Single-query-per-directory BFS scanner using pure Android SDK DocumentsContract.
     * Avoids DocumentFile's slow multi-IPC-per-file overhead on 100-500+ novel folders.
     */
    fun scanTree(context: Context, treeUri: Uri, maxDepth: Int = 10): List<ScannedDoc> {
        val resolver = context.contentResolver
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val queue = ArrayDeque<Triple<String, Int, String>>()
        val visited = mutableSetOf<String>()
        val results = mutableListOf<ScannedDoc>()

        queue.add(Triple(rootDocId, 0, ""))
        visited.add(rootDocId)

        while (queue.isNotEmpty()) {
            val (parentDocId, depth, relPath) = queue.removeFirst()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            runCatching {
                resolver.query(childrenUri, PROJECTION, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                    while (cursor.moveToNext()) {
                        val docId = if (idIdx >= 0) cursor.getString(idIdx) ?: continue else continue
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx) ?: continue else continue
                        val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                        val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                        val mod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L

                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (depth < maxDepth && name !in SKIP_DIRS && !name.startsWith(".") && visited.add(docId)) {
                                val nextRel = if (relPath.isEmpty()) name else "$relPath/$name"
                                queue.add(Triple(docId, depth + 1, nextRel))
                            }
                        } else {
                            val ext = name.substringAfterLast('.', "").lowercase()
                            val supported = ext in SUPPORTED_EXTENSIONS ||
                                mime.contains("epub", ignoreCase = true) ||
                                mime == "text/plain" ||
                                mime == "application/json"
                            if (supported && size >= 0L && !name.startsWith(".")) {
                                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                                results.add(
                                    ScannedDoc(
                                        uri = docUri,
                                        documentId = docId,
                                        displayName = name,
                                        mimeType = mime,
                                        sizeBytes = size,
                                        lastModified = mod,
                                        relativeFolder = relPath
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
        return results
    }
}
