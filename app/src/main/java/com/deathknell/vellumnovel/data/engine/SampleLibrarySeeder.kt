package com.deathknell.vellumnovel.data.engine

import com.deathknell.vellumnovel.data.local.CategoryEntity
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase

/** Puts the shelves and a few example text swaps into an empty app. No books, feeds or sources. */
object SampleLibrarySeeder {

    suspend fun seedIfNeeded(db: VellumDatabase) {
        if (db.categoryDao().count() == 0) {
            db.categoryDao().insertAll(
                listOf(
                    CategoryEntity(id = 1L, name = "Reading", sortOrder = 0, isSystem = true),
                    CategoryEntity(id = 2L, name = "Plan to Read", sortOrder = 1, isSystem = true),
                    CategoryEntity(id = 3L, name = "Completed", sortOrder = 2, isSystem = true),
                    CategoryEntity(id = 4L, name = "On Hold", sortOrder = 3, isSystem = true),
                    CategoryEntity(id = 5L, name = "Dropped", sortOrder = 4, isSystem = true)
                )
            )
        }

        if (db.replaceRuleDao().count() == 0) {
            db.replaceRuleDao().insertAll(
                listOf(
                    ReplaceRuleEntity(
                        label = "Write \"ch.\" as \"Chapter\"",
                        pattern = "\\bch\\.\\s*(\\d+)",
                        replacement = "Chapter $1",
                        isRegex = true,
                        ignoreCase = true,
                        enabled = false
                    ),
                    ReplaceRuleEntity(
                        label = "Turn ` into a normal apostrophe",
                        pattern = "`",
                        replacement = "’",
                        isRegex = false,
                        ignoreCase = false,
                        enabled = false
                    ),
                    ReplaceRuleEntity(
                        label = "Remove translator notes in brackets",
                        pattern = "\\[(?:TL|TN):[^\\]]*\\]",
                        replacement = "",
                        isRegex = true,
                        ignoreCase = true,
                        enabled = false
                    )
                )
            )
        }
    }
}
