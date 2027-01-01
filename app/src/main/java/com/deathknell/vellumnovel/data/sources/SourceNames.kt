package com.deathknell.vellumnovel.data.sources

/** Names and facts about every source id that can sit in a saved library, also ones the app dropped. */
object SourceNames {
    /** Built in and read chapter by chapter. */
    val BUILT_IN = setOf("scribblehub", "royalroad", "webnovel")

    /** These hand out whole books, not chapters. */
    val CATALOGS = setOf("opds", "gutenberg")

    /** Sites that answer wishes such as "finished" and "best rated", so the app may ask them for picks by itself. */
    val PICKS = setOf("scribblehub", "royalroad", "webnovel")

    /** Everything the app comes with that has novels of its own. */
    fun isBuiltIn(sourceId: String): Boolean = sourceId in BUILT_IN || sourceId == "gutenberg"

    /** Came with older versions. Books saved from them still open, and nothing new is fetched. */
    val RETIRED = mapOf(
        // Taken out in 2.5: most of its chapters cost coins. Books from it keep what was read and saved.
        "webnovel" to "WebNovel",
        "tapas" to "Tapas",
        "spacebattles" to "SpaceBattles",
        "inkitt" to "Inkitt",
        "wattpad" to "Wattpad",
        "ao3" to "AO3",
        "author_sites" to "Author sites"
    )

    fun isRetired(sourceId: String): Boolean = sourceId in RETIRED

    fun isOnPhone(sourceId: String): Boolean = sourceId == "local" || sourceId == "tracked"

    fun of(sourceId: String): String = when (sourceId) {
        "scribblehub" -> "Scribble Hub"
        "royalroad" -> "Royal Road"
        "webnovel" -> "WebNovel"
        "gutenberg" -> "Gutenberg"
        "rss_serial" -> "Story feed"
        "opds" -> "Book catalog"
        "local" -> "On this phone"
        "tracked" -> "Needs a file"
        else -> RETIRED[sourceId] ?: sourceId.removePrefix("ext_js_").removePrefix("ext_").split('_')
            .filter { it.isNotBlank() }
            .joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
            .ifBlank { "Your source" }
    }
}
