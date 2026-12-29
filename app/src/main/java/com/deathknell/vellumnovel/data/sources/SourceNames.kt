package com.deathknell.vellumnovel.data.sources

/** Names and facts about every source id that can sit in a saved library, also ones the app dropped. */
object SourceNames {
    /** Built in and working: search, details and chapters. */
    val BUILT_IN = setOf("scribblehub", "royalroad", "webnovel")

    /** Came with older versions. Books saved from them still open, and nothing new is fetched. */
    val RETIRED = mapOf(
        "tapas" to "Tapas",
        "ao3" to "AO3",
        "spacebattles" to "SpaceBattles",
        "inkitt" to "Inkitt",
        "wattpad" to "Wattpad"
    )

    fun isRetired(sourceId: String): Boolean = sourceId in RETIRED

    fun isOnPhone(sourceId: String): Boolean = sourceId == "local" || sourceId == "tracked"

    fun of(sourceId: String): String = when (sourceId) {
        "scribblehub" -> "Scribble Hub"
        "royalroad" -> "Royal Road"
        "webnovel" -> "WebNovel"
        "rss_serial" -> "Story feed"
        "opds" -> "Book catalog"
        "local" -> "On this phone"
        "tracked" -> "Needs a file"
        else -> RETIRED[sourceId] ?: sourceId.removePrefix("ext_").split('_')
            .filter { it.isNotBlank() }
            .joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
            .ifBlank { "Your source" }
    }
}
