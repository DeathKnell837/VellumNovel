package com.deathknell.vellumnovel.data.content

/**
 * The words the sorting listens for, with how much each one says on its own. A word alone never
 * decides anything: [ChapterScanner] only counts them when several stand close together.
 *
 * In the lists "moan/s/ed/ing" stands for moan, moans, moaned and moaning.
 */
internal object ContentTerms {
    /** What a word does in [ChapterScanner]. */
    const val EXPLICIT = 1 // hardly ever used outside sex scenes
    const val INSULT = 2 // explicit too, but also shouted in fights, so it needs company
    const val SEXUAL = 3 // sexual, and also at home in clean, medical or romantic text
    const val HINT = 4 // everyday words that only add weight next to the others
    const val CLINICAL = 5 // doctors, births and operations
    const val ANIMAL_OR_GUN = 6 // roosters and cocked pistols
    const val HARMLESS = 7 // only here so a word with stars in it is not taken for something else
    const val ENGLISH = 8 // the commonest English words, to notice other languages
    const val ANATOMY = 9 // body parts a doctor names too, so they need [HEAT] beside them
    const val HEAT = 10 // touch and desire: fine in any romance, telling next to body parts

    class Term(val id: Int, val kind: Int, val weight: Float)

    private val explicit = """
        3 clit/s cum/s cumming cummed creampie/s blowjob/s handjob/s footjob/s titjob/s boobjob/s deepthroat/s/ed/ing
        3 fellatio cunnilingus paizuri dildo/s buttplug/s gangbang/s bukkake futa futanari ahegao cunny
        3 masturbat/e/es/ed/ing/ion orgasm/s/ed/ic/ing jizz precum doggystyle
        2.5 boner/s lingam yoni phallus tits titties titty butthole/s
    """

    private val anatomy = """
        2.5 penis/es vagina/s vaginal clitoris labia glans foreskin scrotum areola/s areolae semen anal
        1.5 anus testicle/s sperm orifice/s rectum
    """

    private val insult = """
        3 pussy pussies cunt/s cock/s dick/s cocksuck/er/ers/ing
    """

    private val sexual = """
        1.5 nipple/s nips erection/s intercourse threesome/s horny aroused arousal arousing cowgirl vibrator/s crotch fondl/e/es/ed/ing ejaculat/e/es/ing ejaculation/s
        1 breast/s boob/s boobies buttocks panties manhood womanhood grop/e/es/ed/ing squirt/s/ed/ing moan/s/ed/ing climax/es/ed/ing undress/ed/ing copulat/e/ed/ing/ion
        1 sex slut/s slutty phallic wetness virginity deflower/ed/ing loins lewd erotic/ally
        0.8 thrust/s/ing naked nude nakedness suck/s/ed/ing lick/s/ed/ing sexual/ly sexy lust/ful/fully groin cleavage throb/s/bed/bing straddl/e/es/ed/ing
    """

    private val heat = """
        0.5 hips thigh/s caress/es/ed/ing pleasure/s ecstasy passion desire/d groan/s/ed/ing pant/ed/ing gasp/s/ed/ing whimper/s/ed/ing shudder/s/ed/ing knead/s/ed/ing
        0.3 lips tongue kiss/es/ed/ing stroke/s/d stroking rub/s/bed/bing squeez/e/es/ed/ing grind/ing
    """

    private val hint = """
        0.5 penetrat/e/es/ed/ing/ion waist butt ass bosom womb slit shaft fuck/s/ed/ing/er wet slick slippery ejaculated erect tight/ly/er lingerie bra skirt whore/s
        0.3 hard/er deep/er inside entrance hole seed member rod length core folds tip flesh bed skin moist hot spread legs belly
        0.3 lap neck swollen sticky honey nectar juices balls mouth ride riding rode
    """

    private val clinical = """
        1 uterus uterine cervix foetus fetus foetal fetal placenta pelvis pelvic ligature/s haemorrhage hemorrhage obstetric/s gynecolog/y/ist inflammation tissue/s
        1 membrane/s abscess/es incision/s lesion/s ovary ovaries ovarian catheter forceps symptom/s disease/s diagnosis infection/s infected syphilis patient/s infant/s
        1 artery arteries secretion/s discharge glands gland urine urethra bladder antiseptic anaesthetic anesthetic tumour/s tumor/s midwife midwives species heredity
    """

    private val animalOrGun = """
        1 rooster/s crow/s crowed crowing hen/s hens chicken/s chick/s barn barnyard feather/s feathered poultry fowl/s comb pheasant/s cockfight/s cockfighting cockpit pullet/s farmyard
        1 hammer trigger pistol/s rifle/s revolver/s musket/s gun/s barrel muzzle flintlock crossbow cocked cocking
        1 kitten/s kitty cat/s willow/s
    """

    private val english = "the and of to a in was he she it i you his her that with for had but"

    private val harmless = "shit shits shitty damn damned bitch bitches bastard bastards hell crap nigger niggers kill kills killed die died dead suicide drug drugs blood rape raped god lord slap"

    /** Two words in a row: kind, weight, first words, second words. Harmless ones take back what the word alone counted. */
    private val phrases = """
        1 3 doggy style
        1 3 blow job|jobs
        1 3 hand job|jobs
        1 2.5 oral|anal sex
        1 2.5 jade stalk|rod|stem|spear
        1 2.5 yang root|rod|pillar
        1 2.5 flesh stick|rod|pole|spear|hole|pillar
        1 2.5 love juice|juices|nectar|tunnel|canal|liquid|hole
        1 2.5 lower mouth
        1 2.5 honey hole|cave
        2 1.5 his|my|your|her|hard|thick cock|dick
        2 1.5 her|my|your|wet|tight pussy
        3 2 meat stick|rod|pole|spear|shaft|hole
        3 1.5 her slit|folds|opening|entrance|wetness
        3 1.5 his|my shaft|member|rod|length|girth|seed|tip
        3 1.5 private part|parts
        3 2 secret garden|part|parts|region
        3 1.5 making|made|make|makes love
        3 1.5 have|having|had|has sex
        3 1.5 sex with
        3 1 flower core|hole|path|cave|bud|heart
        3 1 jade gate|pillar|cave|pavilion|peaks|rabbits|legs
        3 1 twin peaks|mounds|mountains
        3 1 snowy|white|soft peaks|mounds
        3 1 lower body|abdomen|half|lips
        3 1 dual cultivation
        3 1 inside her|me|him
        3 1 her core|legs|hips|thighs|chest
        3 1 sticky|white|hot|thick liquid|fluid
        7 0 naked|bare blade|blades|sword|swords|steel|eye|eyes|truth|flame|flames
        7 0 breast pocket|plate|bone|cancer
        7 0 chicken|turkey|duck breast|breasts
        7 0 cock crow|crowed|crows|crowing
        7 0 sex education|change
    """

    /** "sexual" things in the words a site or author uses to describe a book. */
    val adultTags: Set<String> = setOf(
        "smut", "erotica", "erotic", "adult", "adults only", "r18", "r 18", "18", "nsfw", "lemon", "lemons", "hentai", "porn", "pornographic",
        "xxx", "pwp", "explicit", "sexually explicit", "explicit sexual content", "adult content", "adult fiction erotica", "erotic fiction",
        "erotic romance", "erotic fantasy", "lewd", "sex scenes", "yaoi smut", "yuri smut"
    )
    val matureTags: Set<String> = setOf(
        "mature", "sexual content", "netorare", "ntr", "futanari", "futa", "bdsm", "sex slaves", "sex slave", "sexual slavery",
        "incest", "milf", "nudity", "succubus", "prostitution", "prostitutes", "cuckold", "breeding", "corruption", "mature content"
    )
    /** Tags the app or a site puts on everything. They say nothing about the book. */
    val emptyTags: Set<String> = setOf("local", "epub", "txt", "html", "htm", "pdf", "mobi", "azw3", "fb2", "opds", "rss", "web novel", "web serial", "royal road", "tracked", "original", "fan fiction", "general", "fiction")

    /** What the scanner finds for a word: its term, and whether a phrase may start here. */
    class Entry(var term: Term?, var startsPhrase: Boolean)

    val byHash: LongMap<Entry>
    val phraseHash: LongMap<Term>
    private val byLength: Map<Int, List<Pair<String, Term>>>
    val count: Int

    init {
        val words = LinkedHashMap<String, Term>()
        val all = ArrayList<Term>()
        fun group(kind: Int, text: String, line: (String) -> Pair<Float, List<String>>) {
            text.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { l ->
                val (w, entries) = line(l)
                entries.forEach { entry ->
                    // Every form of a word is one term, so "moan" and "moaned" are not two finds.
                    val term = Term(all.size, kind, w).also(all::add)
                    val parts = entry.split('/')
                    if (parts.size == 1) words.putIfAbsent(parts[0], term)
                    else {
                        words.putIfAbsent(parts[0], term)
                        parts.drop(1).forEach { words.putIfAbsent(parts[0] + it, term) }
                    }
                }
            }
        }
        val weighted: (String) -> Pair<Float, List<String>> = { l -> l.substringBefore(' ').toFloat() to l.substringAfter(' ').split(' ') }
        group(EXPLICIT, explicit, weighted)
        group(ANATOMY, anatomy, weighted)
        group(INSULT, insult, weighted)
        group(SEXUAL, sexual, weighted)
        group(HEAT, heat, weighted)
        group(HINT, hint, weighted)
        group(CLINICAL, clinical, weighted)
        group(ANIMAL_OR_GUN, animalOrGun, weighted)
        group(ENGLISH, english) { 0f to it.split(' ') }
        group(HARMLESS, harmless) { 0f to it.split(' ') }

        val table = LongMap<Entry>(words.size + 60)
        words.forEach { (w, t) -> table.put(hash(w), Entry(t, false)) }
        val phraseTable = LongMap<Term>(400)
        phrases.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { l ->
            val p = l.split(' ')
            val term = Term(all.size, p[0].toInt(), p[1].toFloat()).also(all::add)
            for (a in p[2].split('|')) {
                val first = hash(a)
                val entry = table[first] ?: Entry(null, true).also { table.put(first, it) }
                entry.startsPhrase = true
                for (b in p[3].split('|')) phraseTable.put(pair(first, hash(b)), term)
            }
        }
        byHash = table
        phraseHash = phraseTable
        // Short everyday words are left out here: "h*t" could be anything.
        byLength = words.entries.map { it.key to it.value }
            .filter { it.second.kind <= SEXUAL || it.second.kind == ANATOMY || it.second.kind == HARMLESS || it.first.startsWith("fuck") }
            .groupBy { it.first.length }
        count = all.size
    }

    fun hash(word: String): Long {
        var h = SEED
        for (c in word) h = step(h, c)
        return h
    }

    const val SEED = -3750763034362895579L
    fun step(h: Long, c: Char): Long = (h xor c.code.toLong()) * 1099511628211L
    fun pair(first: Long, second: Long): Long = first * 31 + second

    /** Finds the word behind "p*n*s". Swear words win over sexual ones when both fit. */
    fun unmask(chars: CharArray, length: Int): Term? {
        var letters = 0
        for (i in 0 until length) if (chars[i] != '*') letters++
        if (letters < 2) return null
        var best: Term? = null
        for ((word, term) in byLength[length].orEmpty()) {
            var ok = true
            for (i in 0 until length) if (chars[i] != '*' && chars[i] != word[i]) { ok = false; break }
            if (ok && (best == null || term.kind == HARMLESS)) best = term
            if (best?.kind == HARMLESS) return null
        }
        return best
    }
}

/** A hash map with Long keys and no boxing. The scanner asks it about every word of every book. */
internal class LongMap<V : Any>(expected: Int) {
    private val size = Integer.highestOneBit((expected * 4).coerceAtLeast(16)) * 2
    private val keys = LongArray(size)
    private val values = arrayOfNulls<Any>(size)

    fun put(key: Long, value: V) {
        var i = slot(key)
        while (values[i] != null && keys[i] != key) i = (i + 1) and (size - 1)
        keys[i] = key
        values[i] = value
    }

    @Suppress("UNCHECKED_CAST")
    operator fun get(key: Long): V? {
        var i = slot(key)
        while (true) {
            val v = values[i] ?: return null
            if (keys[i] == key) return v as V
            i = (i + 1) and (size - 1)
        }
    }

    private fun slot(key: Long): Int = ((key xor (key ushr 32)) * 0x9E3779B9L ushr 16).toInt() and (size - 1)
}
