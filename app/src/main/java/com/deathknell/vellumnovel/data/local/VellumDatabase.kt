package com.deathknell.vellumnovel.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        NovelEntity::class,
        ChapterEntity::class,
        CategoryEntity::class,
        BookmarkEntity::class,
        HighlightNoteEntity::class,
        ReplaceRuleEntity::class,
        ReadingSessionEntity::class,
        CustomFeedEntity::class,
        ExtensionRepoEntity::class,
        InstalledExtensionEntity::class,
        SourceHealthEntity::class,
        DictionaryCacheEntity::class,
        ImportLedgerEntity::class
    ],
    version = 3,
    exportSchema = true
)
abstract class VellumDatabase : RoomDatabase() {
    abstract fun novelDao(): NovelDao
    abstract fun chapterDao(): ChapterDao
    abstract fun categoryDao(): CategoryDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun highlightDao(): HighlightDao
    abstract fun replaceRuleDao(): ReplaceRuleDao
    abstract fun readingSessionDao(): ReadingSessionDao
    abstract fun customFeedDao(): CustomFeedDao
    abstract fun extensionRepoDao(): ExtensionRepoDao
    abstract fun installedExtensionDao(): InstalledExtensionDao
    abstract fun sourceHealthDao(): SourceHealthDao
    abstract fun dictionaryCacheDao(): DictionaryCacheDao
    abstract fun importLedgerDao(): ImportLedgerDao

    companion object {
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `extension_repos` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `sourceCount` INTEGER NOT NULL,
                        `lastSyncedAt` INTEGER NOT NULL,
                        `lastError` TEXT,
                        `enabled` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_extension_repos_url` ON `extension_repos` (`url`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `installed_extensions` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `version` INTEGER NOT NULL,
                        `lang` TEXT NOT NULL,
                        `baseUrl` TEXT NOT NULL,
                        `repoUrl` TEXT NOT NULL,
                        `specJson` TEXT NOT NULL,
                        `enabled` INTEGER NOT NULL,
                        `installedAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var INSTANCE: VellumDatabase? = null

        fun getInstance(context: Context): VellumDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VellumDatabase::class.java,
                    "vellum_novel.db"
                )
                    .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                    .addMigrations(MIGRATION_2_3)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
