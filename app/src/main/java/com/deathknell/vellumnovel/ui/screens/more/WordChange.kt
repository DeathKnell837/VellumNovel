package com.deathknell.vellumnovel.ui.screens.more

import com.deathknell.vellumnovel.data.engine.PatternProblem
import com.deathknell.vellumnovel.data.engine.WordSwaps
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity

/** A word change as the reader edits it. The database keeps it as a [ReplaceRuleEntity]. */
data class WordChange(
    val id: Long = 0L,
    val find: String = "",
    val put: String = "",
    /** Null means every book. */
    val novelId: String? = null,
    val insideWords: Boolean = false,
    val sameCase: Boolean = false,
    val isPattern: Boolean = false,
    val enabled: Boolean = true
) {
    private val cleanFind get() = if (isPattern) find else find.trim()

    /** What stops it from being saved, or null. Empty fields are not worth a message. */
    val problem: String?
        get() = when {
            !isPattern -> null
            find.isEmpty() -> null
            else -> when (WordSwaps.check(find)) {
                PatternProblem.DOES_NOT_READ -> "The app can't read this pattern. Check the brackets."
                PatternProblem.MATCHES_NOTHING -> "This pattern also fits empty text, so it would match everywhere."
                PatternProblem.COULD_HANG -> "This pattern could take forever on a long chapter. Make it simpler."
                null -> null
            }
        }

    val canSave: Boolean get() = cleanFind.isNotEmpty() && cleanFind != put.trim() && problem == null

    fun toRule() = ReplaceRuleEntity(
        id = id,
        novelId = novelId,
        pattern = if (insideWords && !isPattern) WordSwaps.insideWords(cleanFind) else cleanFind,
        replacement = if (isPattern) put else put.trim(),
        isRegex = isPattern || insideWords,
        ignoreCase = !sameCase,
        enabled = enabled,
        label = cleanFind
    )

    companion object {
        fun of(rule: ReplaceRuleEntity): WordChange {
            val inside = WordSwaps.insideWordsText(rule)
            return WordChange(
                id = rule.id,
                find = inside ?: rule.pattern,
                put = rule.replacement,
                novelId = rule.novelId,
                insideWords = inside != null,
                sameCase = !rule.ignoreCase,
                isPattern = rule.isRegex && inside == null,
                enabled = rule.enabled
            )
        }

        /** "Shown as Lynn. In every book" */
        fun line(rule: ReplaceRuleEntity, bookTitle: (String) -> String?): String {
            val what = if (rule.replacement.isBlank()) "Left out" else "Shown as ${rule.replacement}"
            val where = rule.novelId?.let { id -> bookTitle(id)?.let { "Only in $it" } ?: "Only in a book you removed" } ?: "In every book"
            return "$what\n$where"
        }
    }
}
