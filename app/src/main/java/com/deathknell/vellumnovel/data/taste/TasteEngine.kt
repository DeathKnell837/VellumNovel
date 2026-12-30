package com.deathknell.vellumnovel.data.taste

import com.deathknell.vellumnovel.data.local.LeadWish
import com.deathknell.vellumnovel.data.local.TastePrefs

/** What is known about a novel from a list. Null means the site does not say. */
data class NovelFacts(
    val title: String,
    val synopsis: String = "",
    val tags: List<String> = emptyList(),
    val completed: Boolean? = null,
    val chapters: Int = 0,
    val rating: Float = 0f,
    /** True when the site takes only stories in the writer's own words, so nothing there is translated. */
    val siteOfOriginals: Boolean = false
)

enum class Fit { KEEP, UNKNOWN, DROP }

/** Why a novel is left out. */
enum class DropReason { NOT_COMPLETED, OTHER_LEAD, MACHINE_TRANSLATED, AVOIDED_TAG, TOO_SHORT, NOT_STATED, MISSING_TAG, ALREADY_READ, IN_LIBRARY, NSFW }

data class TasteVerdict(
    val fit: Fit,
    val reason: DropReason? = null,
    /** What was asked for and the site leaves open, such as "lead". */
    val notStated: List<String> = emptyList(),
    /** Other things to know, as whole sentences. */
    val notes: List<String> = emptyList(),
    /** The liked tags it has, in the reader's own words. */
    val matched: List<String> = emptyList(),
    /** Liked tags that only its description mentions. */
    val mentioned: List<String> = emptyList(),
    /** Set when the reader asked for a lead and the site confirms it. */
    val leadText: String? = null,
    /** 0..100, higher is a better fit. */
    val score: Int = 0
)

/**
 * Decides if a novel fits the reader's wishes. It works only from what a site shows, so it never
 * claims more than that: what a site does not say ends up as "not stated", not as a yes.
 */
object TasteEngine {
    const val STATUS = "if it is finished"
    const val LEAD = "lead"
    const val TRANSLATION = "translation"
    const val LENGTH = "length"
    const val NOTE_BOTH = "Male and female leads"
    const val NOTE_MAYBE_FEMALE = "Lead may be female"
    const val NOTE_MAYBE_MALE = "Lead may be male"
    const val NOTE_HISTORICAL = "Tagged historical, but looks like a fantasy world"

    fun judge(facts: NovelFacts, prefs: TastePrefs): TasteVerdict {
        val means = TagWords.meaningsOf(facts.tags)
        val text = facts.title + "\n" + facts.synopsis
        val notStated = mutableListOf<String>()
        val notes = mutableListOf<String>()
        var leadText: String? = null
        var penalty = 0
        fun drop(r: DropReason) = TasteVerdict(Fit.DROP, r)

        if (prefs.completedOnly) when (facts.completed) {
            true -> Unit
            false -> return drop(DropReason.NOT_COMPLETED)
            null -> { notStated += STATUS; penalty += 12 }
        }
        if (prefs.hideMachineTranslated) {
            if (isMachineTranslated(means, text)) return drop(DropReason.MACHINE_TRANSLATED)
            if (!facts.siteOfOriginals && !saysHowTranslated(means, text)) { notStated += TRANSLATION; penalty += 3 }
        }
        if (prefs.lead != LeadWish.ANY) {
            val wantsMale = prefs.lead == LeadWish.MALE
            when (val lead = leadOf(means, facts.synopsis)) {
                Lead.MALE, Lead.FEMALE -> {
                    if ((lead == Lead.MALE) != wantsMale) return drop(DropReason.OTHER_LEAD)
                    leadText = if (wantsMale) "male lead" else "female lead"
                }
                Lead.BOTH -> { notes += NOTE_BOTH; penalty += 14 }
                Lead.NOT_STATED -> { notStated += LEAD; penalty += 14 }
                Lead.MAYBE_MALE, Lead.MAYBE_FEMALE -> {
                    notStated += LEAD
                    if ((lead == Lead.MAYBE_MALE) == wantsMale) penalty += 9 else {
                        notes += if (wantsMale) NOTE_MAYBE_FEMALE else NOTE_MAYBE_MALE
                        penalty += 28
                    }
                }
            }
        }
        for (tag in prefs.avoidedTags) {
            // A fantasy world of knights is often tagged historical. That is not what someone means who wants no real past.
            if (TagWords.meaningsOf(tag) == setOf(TagWords.HISTORICAL)) when (historical(means, text)) {
                true -> return drop(DropReason.AVOIDED_TAG)
                null -> { notes += NOTE_HISTORICAL; penalty += 12 }
                false -> Unit
            } else if (TagWords.has(means, tag) || saidByTitle(facts.title, tag)) return drop(DropReason.AVOIDED_TAG)
        }
        if (prefs.minChapters > 0) {
            if (facts.chapters in 1 until prefs.minChapters) return drop(DropReason.TOO_SHORT)
            if (facts.chapters <= 0) { notStated += LENGTH; penalty += 6 }
        }
        if (notStated.isNotEmpty() && !prefs.showNotStated) return drop(DropReason.NOT_STATED)

        val matched = prefs.likedTags.filter { TagWords.has(means, it) }.distinctBy { TagWords.meaningsOf(it) }
        val mentioned = prefs.likedTags.filter { it !in matched && mentions(text, it) }.distinctBy { TagWords.meaningsOf(it) }
        return TasteVerdict(
            fit = if (notes.isEmpty() && notStated.isEmpty()) Fit.KEEP else Fit.UNKNOWN,
            notStated = notStated,
            notes = notes,
            matched = matched,
            mentioned = mentioned,
            leadText = leadText,
            score = score(facts, matched, mentioned, penalty)
        )
    }

    // "BL" only in capitals: it is a word of its own then, and not a slip.
    private val boysLoveTitle = Regex("(?<![Nn]o |NO |[Nn]ot |NOT |[Nn]on[- ]|NON[- ])(?:\\bBL\\b|(?i:\\b(?:yaoi|danmei|boys['\\u2019]? love)\\b))")

    /** Many lists show no tags at all, but "The BL System" says enough. */
    private fun saidByTitle(title: String, tag: String) =
        TagWords.meaningsOf(tag) == setOf(TagWords.BOYS_LOVE) && boysLoveTitle.containsMatchIn(title)

    /** Liked tags count, but together they count for more: two of them in one novel beat either alone. */
    private fun score(facts: NovelFacts, matched: List<String>, mentioned: List<String>, penalty: Int): Int {
        var s = if (facts.rating > 0f) ((facts.rating - 2.5f).coerceIn(0f, 2.5f) / 2.5f * 30f).toInt() else 12
        s += matched.size.coerceAtMost(4) * 9
        s += (matched.size - 1).coerceIn(0, 3) * 7
        s += mentioned.size.coerceAtMost(2) * 4
        s += when {
            facts.chapters >= 300 -> 8
            facts.chapters >= 100 -> 5
            facts.chapters in 1..29 -> -6
            else -> 0
        }
        return (s - penalty).coerceIn(0, 100)
    }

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

    private val saysHow = Regex("\\b(translated by|translator|human[- ]translat|hand[- ]translat|original (english|web ?novel|story|work))\\b", RegexOption.IGNORE_CASE)

    private fun saysHowTranslated(means: Set<String>, text: String) =
        TagWords.ORIGINAL in means || saysHow.containsMatchIn(text) || mtlWords.containsMatchIn(text)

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

    /** "Male lead, time loop, horror": why it is in the list, or empty when nothing liked is in it. */
    fun why(verdict: TasteVerdict): String {
        val liked = verdict.matched.take(3).map(::inText)
        val mentions = if (liked.isEmpty()) verdict.mentioned.take(2).map(::inText) else emptyList()
        if (liked.isEmpty() && mentions.isEmpty()) return ""
        val parts = listOfNotNull(verdict.leadText) + liked + listOfNotNull(mentions.takeIf { it.isNotEmpty() }?.let { "mentions " + it.joinToString(" and ") })
        return parts.joinToString(", ").replaceFirstChar { it.uppercase() }
    }

    /** "Not stated: lead, translation. Lead may be female" or null. */
    fun doubts(verdict: TasteVerdict): String? {
        val open = verdict.notStated.takeIf { it.isNotEmpty() }?.let { "Not stated: " + it.joinToString(", ") }
        return (listOfNotNull(open) + verdict.notes).joinToString(". ").ifEmpty { null }
    }

    private fun inText(tag: String) = if (TagWords.compact(tag) == "litrpg") "LitRPG" else tag
}
