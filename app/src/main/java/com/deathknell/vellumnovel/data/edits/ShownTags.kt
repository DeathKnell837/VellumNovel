package com.deathknell.vellumnovel.data.edits

/** Older versions kept notes to themselves among the tags. Readers should only see real ones. */
object ShownTags {
    private const val SERIES = "Series: "
    private val internal = setOf("local", "epub", "txt", "tracked", "quicknovel", "neoqn", "imported", "local import")

    fun of(tags: List<String>): List<String> =
        tags.map { it.trim() }
            .filter { it.isNotEmpty() && it.lowercase() !in internal && !it.startsWith("Provider:", ignoreCase = true) && !it.startsWith(SERIES) }
            .distinctBy { it.lowercase() }

    /** The series a book file says it belongs to, which is kept as a tag. */
    fun seriesOf(tags: List<String>): String? =
        tags.firstOrNull { it.trim().startsWith(SERIES) }?.trim()?.removePrefix(SERIES)?.trim()?.ifEmpty { null }
}
