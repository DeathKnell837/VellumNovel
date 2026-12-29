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
    val enabled: Boolean = true,
    /** What a pattern was called in older versions, where it had a name of its own. */
    val label: String = ""
) {
    private val cleanFind get() = if (isPattern) find else find.trim()

    val name: String get() = label.takeIf { isPattern && it.isNotBlank() } ?: find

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
        label = if (isPattern && label.isNotBlank()) label else cleanFind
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
                enabled = rule.enabled,
                label = rule.label.takeIf { rule.isRegex && inside == null && it != rule.pattern }.orEmpty()
            )
        }

        /** Older versions put three examples in every library, switched off. The fixes do their work now. */
        private val OLD_EXAMPLES = setOf("\\bch\\.\\s*(\\d+)", "`", "\\[(?:TL|TN):[^\\]]*\\]")

        /** The reader's own changes, without the old examples nobody switched on. */
        fun own(rules: List<ReplaceRuleEntity>): List<ReplaceRuleEntity> =
            rules.filterNot { !it.enabled && it.novelId == null && it.pattern in OLD_EXAMPLES }

        /** The line under a word change: what it does, then where. */
        fun line(rule: ReplaceRuleEntity, bookTitle: (String) -> String?): String {
            val what = if (rule.replacement.isBlank()) "Left out" else "Shown as ${rule.replacement}"
            val where = rule.novelId?.let { id -> bookTitle(id)?.let { "Only in $it" } ?: "Only in a book you removed" } ?: "In every book"
            return "$what\n$where"
        }
    }
}
