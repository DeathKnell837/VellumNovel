package com.deathknell.vellumnovel.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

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
        SourceHealthEntity::class,
        DictionaryCacheEntity::class,
        ImportLedgerEntity::class
    ],
    version = 2,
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
    abstract fun sourceHealthDao(): SourceHealthDao
    abstract fun dictionaryCacheDao(): DictionaryCacheDao
    abstract fun importLedgerDao(): ImportLedgerDao

    companion object {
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
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
