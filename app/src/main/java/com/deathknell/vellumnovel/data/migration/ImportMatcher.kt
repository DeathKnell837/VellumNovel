package com.deathknell.vellumnovel.data.migration

import com.deathknell.vellumnovel.data.local.ImportLedgerEntity
import java.io.File

/** Where a file on the phone stands with the library. */
enum class KnownState { NEW, IN_LIBRARY, REMOVED }

/** What a ledger row says about the file it was written for: "address|size|time". */
data class FileMark(val address: String, val size: Long, val modified: Long) {
    val path: String? get() = address.takeIf { it.startsWith(FILE) }?.removePrefix(FILE)

    companion object {
        private const val FILE = "file://"

        fun of(file: File): FileMark = FileMark(FILE + DirectStorageScanner.safeCanonical(file), file.length(), file.lastModified())

        fun parse(fingerprint: String): FileMark? {
            val parts = fingerprint.split('|')
            if (parts.size < 3) return null
            val size = parts[parts.size - 2].toLongOrNull() ?: return null
            val modified = parts.last().toLongOrNull() ?: return null
            return FileMark(parts.dropLast(2).joinToString("|"), size, modified)
        }
    }

    val fingerprint: String get() = "$address|$size|$modified"
}

/**
 * Tells new files from known ones without opening them. A file counts as known when the ledger has
 * its exact address, or the same name and size from another address, such as a folder picked by hand.
 */
class ImportMatcher(ledger: List<ImportLedgerEntity>, private val inLibraryById: Map<String, Boolean>) {
    private val byFingerprint = HashMap<String, String>()
    private val byNameAndSize = HashMap<String, String>()

    init {
        for (row in ledger) {
            if (row.status != "COMPLETED" || row.novelId !in inLibraryById) continue
            byFingerprint[row.fingerprint] = row.novelId
            val size = FileMark.parse(row.fingerprint)?.size ?: 0L
            if (size > 0L && row.fileName.isNotBlank()) byNameAndSize[key(row.fileName, size)] = row.novelId
        }
    }

    fun state(fingerprint: String, name: String, size: Long): KnownState {
        val id = byFingerprint[fingerprint].takeIf { size > 0L } ?: byNameAndSize[key(name, size)] ?: return KnownState.NEW
        return if (inLibraryById[id] == true) KnownState.IN_LIBRARY else KnownState.REMOVED
    }

    fun state(file: File): KnownState = FileMark.of(file).let { state(it.fingerprint, file.name, it.size) }

    private fun key(name: String, size: Long) = "${name.lowercase()}|$size"
}
