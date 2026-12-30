package com.deathknell.vellumnovel.data.sources

/**
 * Turns a tag as people say it ("time loop", "smart lead") into the names a site uses for it.
 * Each site gets a [Vocabulary] of its own ids.
 */
internal object SourceTags {

    /** Site name to site id, looked up without caring for case, spaces or signs. */
    class Vocabulary(entries: Map<String, String>) {
        private val byKey = entries.entries.associate { key(it.key) to it.value }

        /** The site's ids for [tag], best first. Empty when the site has no such tag. */
        fun find(tag: String): List<String> {
            val direct = byKey[key(tag)]
            val more = (WORDS_FOR[plain(tag)] ?: emptyList()).mapNotNull { byKey[key(it)] }
            return (listOfNotNull(direct) + more).distinct()
        }

        companion object {
            fun parse(packed: String): Map<String, String> = packed.split(';')
                .filter { '=' in it }
                .associate { it.substringBeforeLast('=') to it.substringAfterLast('=') }
        }
    }

    fun key(name: String): String = name.lowercase().filter { it.isLetterOrDigit() }

    /** "Smart MC", "smart protagonist" and "smart lead" are one wish. */
    fun plain(tag: String): String = tag.lowercase()
        .replace(Regex("[^a-z0-9]+"), " ")
        .replace(Regex("\\b(mc|protagonist|main character|hero lead)\\b"), "lead")
        .replace(Regex("\\s+"), " ")
        .trim()

    /** Other names sites use for the same thing. Keys are in [plain] form. */
    private val WORDS_FOR: Map<String, List<String>> = mapOf(
        "female lead" to listOf("Female Protagonist", "Female Lead", "singlefemalelead", "strongfl"),
        "male lead" to listOf("Male Protagonist", "Male Lead"),
        "history" to listOf("Historical"),
        "historical" to listOf("Historical", "Ancient Times"),
        "smart lead" to listOf("Clever Protagonist", "Genius Protagonist", "Cunning Protagonist", "genius", "highiq"),
        "intelligent lead" to listOf("Clever Protagonist", "Genius Protagonist", "Cunning Protagonist", "genius", "highiq"),
        "genius" to listOf("Genius Protagonist", "highiq"),
        "genius lead" to listOf("Genius Protagonist", "genius", "highiq"),
        "cunning lead" to listOf("Cunning Protagonist", "Scheming", "highiq"),
        "scheming" to listOf("Cunning Protagonist", "highiq"),
        "anti hero" to listOf("Antihero Protagonist", "Anti-Hero Lead", "antihero"),
        "antihero" to listOf("Antihero Protagonist", "Anti-Hero Lead"),
        "anti hero lead" to listOf("Antihero Protagonist", "antihero"),
        "villain" to listOf("Evil Protagonist", "Villainous Lead"),
        "villain lead" to listOf("Evil Protagonist", "Villainous Lead", "villain"),
        "evil lead" to listOf("Evil Protagonist", "Villainous Lead", "villain"),
        "ruthless lead" to listOf("Ruthless Protagonist", "Villainous Lead", "unprincipled"),
        "cold lead" to listOf("Cold Protagonist", "unprincipled"),
        "strong lead" to listOf("Overpowered Protagonist", "Protagonist Strong from the Start", "overpowered"),
        "overpowered" to listOf("Overpowered Protagonist", "Strong Lead"),
        "overpowered lead" to listOf("Overpowered Protagonist", "Strong Lead", "overpowered"),
        "op lead" to listOf("Overpowered Protagonist", "Strong Lead", "overpowered"),
        "weak to strong" to listOf("Progression"),
        "progression" to listOf("Weak to Strong", "Strong to Stronger", "levelup"),
        "progression fantasy" to listOf("Progression", "Weak to Strong", "levelup"),
        "time loop" to listOf("Time Loop", "loop"),
        "regression" to listOf("Second Chance", "Time Travel", "rebirth", "reincarnation"),
        "regressor" to listOf("Second Chance", "Time Travel", "rebirth", "reincarnation"),
        "second chance" to listOf("Time Travel", "rebirth"),
        "time travel" to listOf("Time Travel", "timetravel"),
        "reincarnation" to listOf("Reincarnated into Another World", "rebirth"),
        "rebirth" to listOf("Reincarnation", "Second Chance"),
        "isekai" to listOf("Portal Fantasy / Isekai", "Transported into Another World", "anotherworld"),
        "portal fantasy" to listOf("Portal Fantasy / Isekai", "Isekai", "anotherworld"),
        "another world" to listOf("Isekai", "Portal Fantasy / Isekai", "anotherworld"),
        "transmigration" to listOf("Portal Fantasy / Isekai", "Transported into Another World"),
        "system" to listOf("Level System", "GameLit"),
        "game system" to listOf("Level System", "Game Elements", "GameLit", "system"),
        "litrpg" to listOf("GameLit", "Game Elements"),
        "gamelit" to listOf("LitRPG", "Game Elements"),
        "game" to listOf("Game Elements", "GameLit", "videogame", "Virtual Reality"),
        "vr" to listOf("Virtual Reality", "onlinegame"),
        "virtual reality" to listOf("VRMMO", "onlinegame"),
        "psychological" to listOf("Psychological", "Mind Break"),
        "dark" to listOf("Grimdark"),
        "dark fantasy" to listOf("Dark", "Grimdark"),
        "grimdark" to listOf("Dark"),
        "apocalypse" to listOf("Apocalypse", "Post Apocalyptic", "Post-apocalyptic"),
        "post apocalyptic" to listOf("Post-apocalyptic", "Apocalypse"),
        "zombie" to listOf("Zombies", "undead"),
        "survival" to listOf("Survival Game"),
        "dungeon" to listOf("Dungeons", "Dungeon Crawler", "Dungeon Master"),
        "dungeons" to listOf("Dungeon Crawler", "dungeon"),
        "tower" to listOf("Dungeons", "Dungeon Crawler"),
        "kingdom building" to listOf("Kingdom Building", "Army Building", "Ruling Class"),
        "base building" to listOf("Kingdom Building", "Management"),
        "strategy" to listOf("Strategist", "Strategic Battles"),
        "politics" to listOf("Ruling Class", "Royalty", "royalfamily"),
        "war" to listOf("Wars", "War and Military", "Military"),
        "military" to listOf("War and Military"),
        "cultivation" to listOf("Xianxia"),
        "xianxia" to listOf("Cultivation"),
        "xuanhuan" to listOf("Cultivation"),
        "murim" to listOf("Wuxia", "Martial Arts"),
        "sci fi" to listOf("Sci-fi", "Hard Sci-fi", "Soft Sci-fi", "future"),
        "science fiction" to listOf("Sci-fi", "future"),
        "space" to listOf("Outer Space", "Space Opera", "interstellar"),
        "superhero" to listOf("Superheroes", "Super Heroes", "superpowers"),
        "superpowers" to listOf("Special Abilities", "Super Heroes"),
        "necromancer" to listOf("undead"),
        "monster lead" to listOf("Non-human Protagonist", "Non-Human Lead", "Reincarnated as a Monster", "nonhuman"),
        "non human lead" to listOf("Non-human Protagonist", "Non-Human Lead", "nonhuman"),
        "monster evolution" to listOf("Evolution"),
        "academy" to listOf("School Life", "campus"),
        "school" to listOf("School Life", "Academy", "campus"),
        "school life" to listOf("Academy", "campus"),
        "magic academy" to listOf("Academy", "School Life"),
        "mystery" to listOf("Mystery Solving"),
        "detective" to listOf("Detectives", "Mystery"),
        "thriller" to listOf("Conspiracies"),
        "horror" to listOf("scary"),
        "crime" to listOf("Criminals", "Organized Crime", "mafia"),
        "conspiracy" to listOf("Conspiracies", "Secret Organizations"),
        "revenge" to listOf("Betrayal"),
        "harem" to listOf("Multiple Lovers", "Slave Harem"),
        "no harem" to listOf("no-harem"),
        "bl" to listOf("Boys Love", "Male Gay Romance", "yaoi"),
        "boys love" to listOf("Male Gay Romance", "bl"),
        "gl" to listOf("Girls Love", "Lesbian Romance", "yuri"),
        "girls love" to listOf("Lesbian Romance", "yuri"),
        "gender bender" to listOf("Male to Female", "Female to Male", "genderbender"),
        "fan fiction" to listOf("Fanfiction"),
        "slice of life" to listOf("Cozy", "Heartwarming"),
        "cozy" to listOf("Heartwarming", "Slice of Life"),
        "crafting" to listOf("Artifact Crafting", "Blacksmith"),
        "urban" to listOf("Modern Day", "Urban Fantasy", "Contemporary"),
        "urban fantasy" to listOf("Modern Fantasy", "Modern Day", "urban"),
        "modern" to listOf("Modern Day", "Contemporary", "urban"),
        "vampire" to listOf("Vampires"),
        "dragon" to listOf("Dragons"),
        "gods" to listOf("Mythos", "Mythology"),
        "mythology" to listOf("Mythos"),
        "ecchi" to listOf("r18"),
        "adult" to listOf("Smut", "Mature", "Sexual Content", "r18"),
        "smut" to listOf("Adult", "Sexual Content", "r18"),
        "mature" to listOf("Adult", "Sexual Content", "r18"),
        "nsfw" to listOf("Adult", "Smut", "Mature", "Sexual Content", "r18"),
        "sexual content" to listOf("Adult", "Smut", "r18"),
        "gore" to listOf("Gore", "Graphic Violence")
    )
}

/** Site words for how far a story is, in the four words the app uses. Empty when the site says nothing clear. */
internal fun normalizeStatus(raw: String?): String {
    val s = raw.orEmpty().lowercase()
    return when {
        s.isBlank() -> ""
        "complete" in s || "finished" in s -> "Completed"
        "hiatus" in s || "on hold" in s || "inactive" in s || "paused" in s -> "On hold"
        "drop" in s || "cancel" in s || "abandon" in s || "stub" in s -> "Dropped"
        "ongoing" in s || "active" in s || "updating" in s || "publishing" in s -> "Ongoing"
        else -> ""
    }
}

/**
 * Sites can't answer "any of these tags" in one list, so the pages take turns between them:
 * page 1 is the first tag, page 2 the second, and so on. Remembers what ran out.
 */
internal class TurnTaker<T : Any> {
    private class Plan<T>(val groups: List<T>) {
        val turns = ArrayList<Pair<Int, Int>>()
        val nextPage = IntArray(groups.size) { 1 }
        val empty = BooleanArray(groups.size)
    }

    private val plans = object : LinkedHashMap<Any, Plan<T>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Any, Plan<T>>?): Boolean = size > 8
    }

    /** Forgets what ran out. For when the reader starts the same list again. */
    @Synchronized
    fun restart(key: Any) {
        plans.remove(key)
    }

    /** The group and its own page number for [page], or null when every group ran out. */
    @Synchronized
    fun turn(key: Any, groups: List<T>, page: Int): Pair<T, Int>? {
        val plan = plans.getOrPut(key) { Plan(groups) }
        while (plan.turns.size < page) {
            val last = plan.turns.lastOrNull()?.first ?: -1
            val g = (1..plan.groups.size).map { (last + it) % plan.groups.size }.firstOrNull { !plan.empty[it] } ?: return null
            plan.turns.add(g to plan.nextPage[g]++)
        }
        val (g, sitePage) = plan.turns[page - 1]
        return plan.groups[g] to sitePage
    }

    /** The group of [page] had nothing more. The page can then be asked again and gets another group. */
    @Synchronized
    fun ranOut(key: Any, page: Int) {
        val plan = plans[key] ?: return
        val (g, _) = plan.turns.getOrNull(page - 1) ?: return
        plan.empty[g] = true
        while (plan.turns.size >= page) plan.turns.removeAt(plan.turns.lastIndex)
    }

    /** [page] itself was fine and was the last one of its group. */
    @Synchronized
    fun ranOutAfter(key: Any, page: Int) {
        val plan = plans[key] ?: return
        plan.turns.getOrNull(page - 1)?.let { (g, _) -> plan.empty[g] = true }
    }

    @Synchronized
    fun hasMore(key: Any): Boolean = plans[key]?.empty?.any { !it } ?: false
}

/** What lists told about a novel being mature, for the lists that say so. */
internal class MatureMemory {
    private val seen = object : LinkedHashMap<String, Boolean>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean = size > 1_000
    }

    @Synchronized
    fun put(novelId: String, mature: Boolean) {
        seen[novelId] = mature
    }

    @Synchronized
    operator fun get(novelId: String): Boolean? = seen[novelId]
}

/**
 * What stays the same about a chapter when the site changes the words in its address: the site's own
 * chapter number, or the plain address when there is none. Used to find a saved chapter again.
 */
internal fun chapterKey(sourceId: String, url: String): String {
    val clean = url.substringBefore('#').trim()
    if (clean.isEmpty()) return ""
    val id = when (sourceId) {
        "royalroad", "scribblehub" -> Regex("/chapter/(\\d+)").find(clean)?.groupValues?.get(1)
        "ao3" -> Regex("/chapters/(\\d+)").find(clean)?.groupValues?.get(1)
        "webnovel" -> Regex("(\\d{6,})/?$").find(clean.substringBefore('?'))?.groupValues?.get(1)
        else -> null
    }
    return id ?: clean.trimEnd('/').substringAfter("://").removePrefix("www.").lowercase()
}
