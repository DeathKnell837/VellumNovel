package com.deathknell.vellumnovel.data.taste

import com.deathknell.vellumnovel.data.local.TastePrefs

/** What is known about a novel from a list. Null means the site does not say. */
data class NovelFacts(
    val title: String,
    val synopsis: String = "",
    val tags: List<String> = emptyList(),
    val completed: Boolean? = null,
    val chapters: Int = 0,
    val rating: Float = 0f
)

enum class Fit { KEEP, UNKNOWN, DROP }

/** Why a novel is left out, in words the reader sees. */
enum class DropReason(val text: String) {
    NOT_COMPLETED("Not completed"),
    FEMALE_LEAD("Female lead"),
    MACHINE_TRANSLATED("Machine translated"),
    HISTORICAL("Historical setting"),
    AVOIDED_TAG("Has a tag you avoid"),
    TOO_SHORT("Too short"),
    MISSING_TAG("Does not have the tags"),
    ALREADY_READ("Already read"),
    IN_LIBRARY("In your library"),
    NSFW("NSFW")
}

data class TasteVerdict(
    val fit: Fit,
    val reason: DropReason? = null,
    /** What the site leaves open, such as "Lead not stated". Empty when everything asked for is known. */
    val notes: List<String> = emptyList(),
    /** The liked tags it has, in the reader's own words. */
    val matched: List<String> = emptyList(),
    /** Liked tags that only its description mentions. */
    val mentioned: List<String> = emptyList(),
    /** 0..100, higher is a better fit. */
    val score: Int = 0
)

/**
 * Decides if a novel fits the reader's wishes. It works only from what a site shows, so it never
 * claims more than that: what a site does not say ends up as a note, not as a yes.
 */
object TasteEngine {
    const val NOTE_LEAD = "Lead not stated"
    const val NOTE_LEAD_MAYBE_FEMALE = "Lead not stated, may be female"
    const val NOTE_LEAD_BOTH = "Male and female leads"
    const val NOTE_STATUS = "May not be completed"
    const val NOTE_LENGTH = "Length not stated"
    const val NOTE_HISTORICAL = "Tagged historical, but looks like a fantasy world"

    fun judge(facts: NovelFacts, prefs: TastePrefs): TasteVerdict {
        val means = TagWords.meaningsOf(facts.tags)
        val text = facts.title + "\n" + facts.synopsis
        val notes = mutableListOf<String>()
        var penalty = 0
        fun drop(r: DropReason) = TasteVerdict(Fit.DROP, r)

        if (prefs.completedOnly) when (facts.completed) {
            true -> Unit
            false -> return drop(DropReason.NOT_COMPLETED)
            null -> { notes += NOTE_STATUS; penalty += 12 }
        }
        if (prefs.hideMachineTranslated && isMachineTranslated(means, text)) return drop(DropReason.MACHINE_TRANSLATED)
        if (prefs.maleLeadOnly) when (leadOf(means, facts.synopsis)) {
            Lead.MALE -> Unit
            Lead.FEMALE -> return drop(DropReason.FEMALE_LEAD)
            Lead.BOTH -> { notes += NOTE_LEAD_BOTH; penalty += 14 }
            Lead.MAYBE_MALE -> { notes += NOTE_LEAD; penalty += 9 }
            Lead.MAYBE_FEMALE -> { notes += NOTE_LEAD_MAYBE_FEMALE; penalty += 28 }
            Lead.NOT_STATED -> { notes += NOTE_LEAD; penalty += 14 }
        }
        if (prefs.hideHistorical) when (historical(means, text)) {
            true -> return drop(DropReason.HISTORICAL)
            null -> { notes += NOTE_HISTORICAL; penalty += 12 }
            false -> Unit
        }
        if (prefs.avoidedTags.any { TagWords.has(means, it) }) return drop(DropReason.AVOIDED_TAG)
        if (prefs.minChapters > 0) {
            if (facts.chapters in 1 until prefs.minChapters) return drop(DropReason.TOO_SHORT)
            if (facts.chapters <= 0) { notes += NOTE_LENGTH; penalty += 6 }
        }

        val matched = prefs.likedTags.filter { TagWords.has(means, it) }.distinctBy { TagWords.meaningsOf(it) }
        val mentioned = prefs.likedTags.filter { it !in matched && mentions(text, it) }.distinctBy { TagWords.meaningsOf(it) }
        return TasteVerdict(
            fit = if (notes.isEmpty()) Fit.KEEP else Fit.UNKNOWN,
            notes = notes,
            matched = matched,
            mentioned = mentioned,
            score = score(facts, matched, mentioned, penalty)
        )
    }

    /** Liked tags count, but together they count for more: "time loop" with "horror" beats either alone. */
    private fun score(facts: NovelFacts, matched: List<String>, mentioned: List<String>, penalty: Int): Int {
        var s = if (facts.rating > 0f) ((facts.rating - 2.5f).coerceIn(0f, 2.5f) / 2.5f * 30f).toInt() else 12
        s += matched.size.coerceAtMost(4) * 9
        s += (matched.size - 1).coerceIn(0, 3) * 7
        s += matched.count { TagWords.meaningsOf(it).any(rare::contains) }.coerceAtMost(2) * 4
        s += mentioned.size.coerceAtMost(2) * 4
        s += when {
            facts.chapters >= 300 -> 8
            facts.chapters >= 100 -> 5
            facts.chapters in 1..29 -> -6
            else -> 0
        }
        return (s - penalty).coerceIn(0, 100)
    }

    private val rare = setOf("infinite flow", "time loop", "world hopping", "eldritch", "death game", "game world")

    enum class Lead { MALE, FEMALE, BOTH, MAYBE_MALE, MAYBE_FEMALE, NOT_STATED }

    private val femaleSaid = Regex("\\b(?<!no )(?<!not a )(?<!without a )(female (lead|mc|protagonist|main character)|woman protagonist)\\b", RegexOption.IGNORE_CASE)
    private val maleSaid = Regex("\\b(?<!no )(?<!not a )(?<!fe)male (lead|mc|protagonist|main character)\\b", RegexOption.IGNORE_CASE)
    private val he = Regex("\\b(he|him|his|himself)\\b", RegexOption.IGNORE_CASE)
    private val she = Regex("\\b(she|her|hers|herself)\\b", RegexOption.IGNORE_CASE)

    /** Tags are an answer. Words such as "he" in the description are only a hint, because they may be about anyone. */
    fun leadOf(means: Set<String>, synopsis: String): Lead {
        val male = TagWords.MALE_LEAD in means || maleSaid.containsMatchIn(synopsis)
        val female = TagWords.FEMALE_LEAD in means || femaleSaid.containsMatchIn(synopsis)
        if (male && female) return Lead.BOTH
        if (male) return Lead.MALE
        if (female || TagWords.FEMALE_HINT in means) return Lead.FEMALE
        val h = he.findAll(synopsis).count()
        val s = she.findAll(synopsis).count()
        return when {
            s >= 2 && s > h * 2 -> Lead.MAYBE_FEMALE
            h >= 2 && h > s * 2 -> Lead.MAYBE_MALE
            else -> Lead.NOT_STATED
        }
    }

    private val mtlWords = Regex("\\bMTL\\b|\\bmachine[- ]translat(ed|ion|e)\\b|\\b(google|ai)[- ]translat(ed|ion|e)\\b", RegexOption.IGNORE_CASE)
    private val notMtl = Regex("(\\b(not|no|non|never|isn't|isn\\u2019t|without|zero|free of)\\b[\\s-]*(an?|any|raw|edited|just|only|purely)?[\\s-]*)$", RegexOption.IGNORE_CASE)

    private fun isMachineTranslated(means: Set<String>, text: String): Boolean =
        TagWords.MACHINE_TRANSLATED in means || mtlWords.findAll(text).any { m ->
            !notMtl.containsMatchIn(text.substring((m.range.first - 24).coerceAtLeast(0), m.range.first))
        }

    private val realPeriod = Regex(
        "\\b(ancient (china|rome|greece|egypt|japan|korea)|(tang|song|ming|qing|han|qin|joseon|jin|yuan) (dynasty|empire)|" +
            "(victorian|regency|georgian|edwardian|elizabethan) (england|london|era|period|times)|feudal japan|sengoku|edo period|" +
            "roman empire|warring states period|world war (i|ii|one|two)|napoleonic)\\b",
        RegexOption.IGNORE_CASE
    )
    private val threeKingdoms = Regex("\\bThree Kingdoms (period|era)\\b|\\bRomance of the Three Kingdoms\\b|\\b(Cao Cao|Liu Bei|Lu Bu)\\b")

    /** True, false, or null when a fantasy world only carries the "historical" tag. */
    private fun historical(means: Set<String>, text: String): Boolean? = when {
        TagWords.REAL_PERIOD in means || realPeriod.containsMatchIn(text) || threeKingdoms.containsMatchIn(text) -> true
        TagWords.HISTORICAL !in means -> false
        TagWords.FANTASY in means && TagWords.MEDIEVAL in means -> null
        else -> true
    }

    private val textWords: Map<String, Regex> = mapOf(
        "time loop" to "time loop|looping|loops? back|groundhog day|return by death",
        "infinite flow" to "infinite flow|unlimited flow|instance dungeon",
        "world hopping" to "world[- ]hopping|quick transmigration|from world to world",
        "apocalypse" to "apocalypse|apocalyptic|doomsday|end of the world",
        "litrpg" to "litrpg|gamelit|status window|\\[system|leveling system|level system",
        "cultivation" to "cultivators?|cultivation",
        "eldritch" to "eldritch|lovecraftian|cosmic horror|cthulhu",
        "horror" to "horror",
        "psychological" to "psychological",
        "progression" to "progression fantasy|weak to strong",
        "dark fantasy" to "dark fantasy|grimdark",
        "hunters" to "\\bhunters?\\b.{0,60}\\b(gates?|rank|awaken\\w*)",
        "game world" to "inside (a|the|his favou?rite) game|game world|trapped in (a|the) game",
        "sci-fi" to "sci-?fi|science fiction|starship|spaceship|cyberpunk",
        "survival" to "struggle to survive|fight to survive|survival"
    ).mapValues { Regex("(?<![\\p{L}])(${it.value})", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)) }

    private fun mentions(text: String, liked: String): Boolean {
        val m = TagWords.meaningsOf(liked)
        return m.isNotEmpty() && m.all { textWords[it]?.containsMatchIn(text) == true }
    }

    /** "Completed, 412 chapters, time loop + horror" */
    fun why(facts: NovelFacts, verdict: TasteVerdict): String {
        val parts = mutableListOf<String>()
        if (facts.completed == true) parts += "completed"
        if (facts.chapters > 0) parts += chaptersText(facts.chapters)
        when {
            verdict.matched.isNotEmpty() -> parts += verdict.matched.take(3).joinToString(" + ") { inText(it) }
            verdict.mentioned.isNotEmpty() -> parts += "mentions " + verdict.mentioned.take(2).joinToString(" and ") { inText(it) }
        }
        if (parts.isEmpty() && facts.rating > 0f) parts += "well rated"
        return parts.joinToString(", ").replaceFirstChar { it.uppercase() }
    }

    fun chaptersText(count: Int): String = if (count == 1) "1 chapter" else "$count chapters"

    private fun inText(tag: String) = if (TagWords.compact(tag) == "litrpg") "LitRPG" else tag

    /** "Completed, male lead, no machine translation": what is being looked for, for the line on Discover. */
    fun describe(prefs: TastePrefs, hideNsfw: Boolean = false): String {
        val parts = buildList {
            if (prefs.completedOnly) add("completed")
            if (prefs.maleLeadOnly) add("male lead")
            if (prefs.minChapters > 0) add("${prefs.minChapters} chapters or more")
            if (prefs.hideMachineTranslated) add("no machine translation")
            if (prefs.hideHistorical) add("no historical settings")
            if (hideNsfw) add("no NSFW")
            if (prefs.avoidedTags.isNotEmpty()) add("no " + prefs.avoidedTags.take(2).joinToString(" or ") { inText(it) })
            if (prefs.hideAlreadyRead) add("not read yet")
        }
        return if (parts.isEmpty()) "Everything the sites have" else parts.joinToString(", ").replaceFirstChar { it.uppercase() }
    }
}
