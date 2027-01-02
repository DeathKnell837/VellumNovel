package com.deathknell.vellumnovel.data.work

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * Android's own backup to the reader's Google account holds 25 MB for an app and takes nothing at all when there is
 * more. A library with a few books is over that, so its sources and settings were never kept either. Now a small
 * library still goes whole, and of a large one the sources, plugins and settings.
 */
class VellumBackupAgent : BackupAgent() {
    override fun onBackup(oldState: ParcelFileDescriptor?, data: BackupDataOutput?, newState: ParcelFileDescriptor?) = Unit
    override fun onRestore(data: BackupDataInput?, appVersionCode: Int, newState: ParcelFileDescriptor?) = Unit

    override fun onFullBackup(data: FullBackupDataOutput) {
        val room = data.quota.takeIf { it > 0L } ?: ROOM
        val all = size(filesDir) + size(getDatabasePath("x").parentFile) + size(File(applicationInfo.dataDir, "shared_prefs"))
        if (all < room * 9 / 10) {
            super.onFullBackup(data)
            return
        }
        for (file in small(filesDir)) fullBackupFile(file, data)
    }

    internal companion object {
        private const val ROOM = 25L * 1024 * 1024

        /** What makes the app the reader's own, without books, covers and downloaded files. */
        fun small(filesDir: File): List<File> =
            listOf("datastore", "added_plugins", "media_plugins", "source_lists", "media/state.json")
                .flatMap { name -> File(filesDir, name).walkTopDown().filter { it.isFile }.toList() }

        private fun size(folder: File?): Long = folder?.walkTopDown()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
    }
}
