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
        ImportLedgerEntity::class,
        ContentRatingEntity::class,
        ReadTitleEntity::class,
        ChapterUpdateEntity::class,
        NsfwKindEntity::class,
        NsfwKindMarkEntity::class
    ],
    version = 5,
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
    abstract fun contentRatingDao(): ContentRatingDao
    abstract fun nsfwKindDao(): NsfwKindDao
    abstract fun readTitleDao(): ReadTitleDao
    abstract fun chapterUpdateDao(): ChapterUpdateDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `novels` ADD COLUMN `contentHash` TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_novels_contentHash` ON `novels` (`contentHash`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `import_ledger` (`fingerprint` TEXT NOT NULL, `contentSha256` TEXT NOT NULL, `novelId` TEXT NOT NULL, `fileName` TEXT NOT NULL, `status` TEXT NOT NULL, `errorMsg` TEXT, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`fingerprint`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_import_ledger_contentSha256` ON `import_ledger` (`contentSha256`)")
            }
        }

        /** Only adds tables. No existing row is read, moved or changed. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `content_ratings` (`novelId` TEXT NOT NULL, `detected` TEXT NOT NULL, `confidence` INTEGER NOT NULL, `reasons` TEXT NOT NULL, `userChoice` TEXT, `rulesVersion` INTEGER NOT NULL, `checkedAt` INTEGER NOT NULL, PRIMARY KEY(`novelId`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_content_ratings_detected` ON `content_ratings` (`detected`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `read_titles` (`titleKey` TEXT NOT NULL, `title` TEXT NOT NULL, `author` TEXT NOT NULL, `origin` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`titleKey`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `chapter_updates` (`chapterId` TEXT NOT NULL, `novelId` TEXT NOT NULL, `foundAt` INTEGER NOT NULL, PRIMARY KEY(`chapterId`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_chapter_updates_foundAt` ON `chapter_updates` (`foundAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_chapter_updates_novelId` ON `chapter_updates` (`novelId`)")
            }
        }

        val ALL_MIGRATIONS: Array<Migration>
            get() = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)

        /** Only adds tables, and puts the first categories in. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `nsfw_kinds` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `words` TEXT NOT NULL, `rule` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `nsfw_kind_marks` (`kindId` INTEGER NOT NULL, `novelId` TEXT NOT NULL, `state` TEXT NOT NULL, PRIMARY KEY(`kindId`, `novelId`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_nsfw_kind_marks_novelId` ON `nsfw_kind_marks` (`novelId`)")
                addFirstKinds(db)
            }
        }

        /** Once, when the table is new. A category the reader deletes later stays deleted. */
        private fun addFirstKinds(db: SupportSQLiteDatabase) = FirstNsfwKinds.all.forEach {
            db.execSQL("INSERT INTO nsfw_kinds (name, words, rule, sortOrder) VALUES (?, ?, ?, ?)", arrayOf<Any>(it.name, it.words, it.rule, it.sortOrder))
        }

        val FIRST_KINDS = object : Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) = addFirstKinds(db)
        }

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

        /** Only for tests, which start the app more than once in one process. */
        internal fun closeInstance() {
            synchronized(this) {
                INSTANCE?.close()
                INSTANCE = null
            }
        }

        fun getInstance(context: Context): VellumDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VellumDatabase::class.java,
                    "vellum_novel.db"
                )
                    .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                    // No destructive fallback: a missing migration must stop the app, never wipe the library.
                    .addMigrations(*ALL_MIGRATIONS)
                    .addCallback(FIRST_KINDS)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
