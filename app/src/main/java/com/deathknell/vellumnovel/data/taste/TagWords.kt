package com.deathknell.vellumnovel.data.taste

import java.text.Normalizer

/**
 * Every site has its own word for the same thing: "LitRPG", "GameLit", "Game Elements", "SYSTEM".
 * This turns a site's tag into plain meanings, so they can be compared.
 */
object TagWords {
    const val MALE_LEAD = "male lead"
    const val FEMALE_LEAD = "female lead"
    /** Tags that nearly always mean a female lead, but do not say so. */
    const val FEMALE_HINT = "female lead hint"
    const val MACHINE_TRANSLATED = "machine translated"
    const val HISTORICAL = "historical"
    /** A real place or period, not only the word "historical". */
    const val REAL_PERIOD = "real period"
    const val MEDIEVAL = "medieval"
    const val FANTASY = "fantasy"
    const val ADULT = "adult"
    const val BOYS_LOVE = "boys love"
    /** Written in the language it is read in. */
    const val ORIGINAL = "original"

    // Above the map, because filling the map uses them.
    private val accents = Regex("\\p{M}+")
    private val notWord = Regex("[^\\p{L}\\p{N}]+")

    private val meanings: Map<String, Set<String>> = buildMap {
        fun means(vararg meaning: String, words: String) {
            for (w in words.split(';')) merge(compact(w), meaning.toSet()) { a, b -> a + b }
        }
        means("psychological", words = "psychological;mind games;mind game;psychological warfare")
        means("psychological", "thriller", words = "psychological thriller")
        means("psychological", "horror", words = "psychological horror")
        means("thriller", words = "thriller;suspense")
        means("horror", words = "horror;ghost stories;horror elements")
        means("supernatural", "horror", words = "supernatural horror;paranormal horror")
        means("supernatural", words = "supernatural;paranormal;ghosts;ghost;exorcism;supernatural investigation;evil spirits")
        means("eldritch", "horror", words = "eldritch;eldritch horror;cosmic horror;cosmic horrors;lovecraftian;lovecraftian horror;lovecraft;cthulhu;cthulhu mythos;outer gods;great old ones")
        means("eldritch", "horror", "mystery", words = "eldritch mystery;lovecraftian mystery")
        means("mystery", words = "mystery;detective;detectives;investigation;investigations;mystery solving;crime solving")
        means("infinite flow", words = "infinite flow;unlimited flow;infinity flow;infinite stream;infinite streaming;instance dungeon;instance dungeons;infinite dungeon;infinite horror;infinite worlds")
        means("death game", "survival", words = "death game;death games;survival game;survival games")
        means("world hopping", words = "world hopping;world hopper;quick transmigration;fast transmigration;quick wear;dimension travel;dimensional travel;dimension traveling;interdimensional travel;multiverse;world travel;world traveling;world traveler;multiple worlds;traveling through worlds;plane travel")
        means("time loop", words = "time loop;time loops;loop;looping;looper;groundhog day;groundhog day loop;groundhog;groundhog loop;return by death")
        means("regression", words = "regression;regressor;returner;second chance;time rewind;return to the past;back in time")
        means("time travel", words = "time travel;time manipulation")
        means("dark fantasy", "dark", words = "dark fantasy;grimdark;grim dark;grimdark fantasy")
        means("dark", words = "dark;dark themes;evil protagonist;ruthless protagonist")
        means("apocalypse", words = "apocalypse;apocalyptic;post apocalyptic;post apocalypse;doomsday;end of the world;world ending;collapse of civilization")
        means("apocalypse", "litrpg", words = "system apocalypse;litrpg apocalypse")
        means("apocalypse", "zombies", words = "zombie apocalypse")
        means("zombies", words = "zombies;zombie;undead apocalypse")
        means("survival", words = "survival;survivor;wilderness survival")
        means("survival", "horror", words = "survival horror")
        means("litrpg", words = "litrpg;lit rpg;gamelit;game lit;game elements;game system;gaming system;level system;leveling system;levelling;leveling;system;systems;the system;status window;status screen;rpg;rpg system;rpg mechanics;system administrator;hunter system")
        means("litrpg", "hunters", words = "hunter litrpg;hunter system litrpg;system hunter")
        means("hunters", words = "hunter;hunters;gates;gates and hunters;hunters and gates;dungeon break;awakeners;awakened hunters")
        means("dungeons", words = "dungeon;dungeons;dungeon crawler;dungeon crawling;dungeon crawl;dungeon exploration;dungeon core")
        means("progression", words = "progression;progression fantasy;weak to strong;weak to strong protagonist;power progression;level up;levelup;power fantasy;strength progression")
        means("cultivation", words = "cultivation;cultivator;cultivators;xianxia;xuanhuan;immortal cultivation;immortals;cultivation fantasy")
        means("cultivation", "dark", words = "dark cultivation;demonic cultivation;demonic cultivator;demonic cultivators;demonic path")
        means("martial arts", words = "martial arts;wuxia;murim")
        means("sci-fi", words = "sci fi;science fiction;scifi;soft sci fi;hard sci fi;space opera;cyberpunk;mecha;futuristic;futuristic setting;interstellar;first contact")
        means("sci-fi", "litrpg", words = "sci fi litrpg;science fiction litrpg;sci fi system;sci fi gamelit")
        means("game world", words = "game world;game transmigration;transmigration into a game;transported into a game;transported into a game world;transported to a game world;trapped in a game;inside a game;reincarnated into a game world;virtual reality;vr;vrmmo;vrmmorpg;mmorpg")
        means("isekai", words = "isekai;portal fantasy;portal fantasy isekai;another world;other world;transmigration;transmigrated;transported to another world;transported into another world;summoned hero;summoned to another world;reincarnated in another world")
        means("reincarnation", words = "reincarnation;reincarnated;rebirth;reborn")
        means("anti-hero", words = "anti hero;anti hero lead;antihero;antihero protagonist;villainous lead;villain;villain protagonist;villain lead")
        means("strong lead", words = "strong lead;overpowered protagonist;overpowered;op mc;strong protagonist")
        means(FANTASY, words = "fantasy;high fantasy;low fantasy;epic fantasy;fantasy world;fantasy creatures;magical world;sword and sorcery")
        means("urban fantasy", words = "urban fantasy;urban;modern fantasy")
        means("romance", words = "romance;romantic;love story;contemporary romance;fantasy romance")
        means("harem", words = "harem;harem seeking protagonist")
        means("slice of life", words = "slice of life;daily life;cozy;relaxing")
        means("comedy", words = "comedy;humor;humour")
        means("fan fiction", words = "fanfiction;fan fiction;fanfic;fan fic")

        means(MALE_LEAD, words = "male lead;male protagonist;male mc;male main character;male main lead;strong male lead;male pov")
        means(FEMALE_LEAD, words = "female lead;female protagonist;female mc;female main character;female main lead;strong female lead;strong female protagonist;female pov;heroine lead")
        means(FEMALE_HINT, words = "girls love;girl love;gl;yuri;shoujo ai;otome;otome game;villainess;villainess protagonist;reincarnated as a villainess;lesbian;lesbian protagonist;josei;shoujo;gender bender male to female")
        means("girls love", words = "girls love;girl love;gl;yuri;shoujo ai")
        means(BOYS_LOVE, words = "boys love;boy love;boys love bl;bl;bl romance;yaoi;yaoi bl;bl yaoi;shounen ai;shonen ai;danmei;male x male;man x man;boy x boy;mxm;bxb;gay romance")
        means(MACHINE_TRANSLATED, words = "mtl;machine translation;machine translated;machine translate;raw mtl;edited mtl;mtl edited;ai translation;ai translated;google translate")
        means(HISTORICAL, words = "historical;history;historical fiction;historical fantasy;alternate history;historical romance")
        means(HISTORICAL, REAL_PERIOD, words = "ancient china;ancient times;ancient rome;ancient greece;ancient egypt;ancient japan;ancient korea;regency;regency era;regency romance;victorian;victorian era;edwardian;three kingdoms;three kingdoms period;warring states;warring states period;sengoku;sengoku era;edo period;feudal japan;joseon;joseon dynasty;tang dynasty;song dynasty;ming dynasty;qing dynasty;han dynasty;qin dynasty;imperial harem;imperial china;medieval europe;world war i;world war ii;wwi;wwii;wild west;roman empire;roman;napoleonic;tudor;viking age")
        means(MEDIEVAL, words = "medieval;medieval fantasy;medieval setting;medieval times;knights;kingdoms;nobles;royalty")
        means(FANTASY, words = "medieval fantasy")
        means(ADULT, words = "adult;mature;smut;r 18;r18;18;erotica;erotic;hentai;explicit;sexual content;explicit sexual content;ecchi;pornographic")
        means("no harem", words = "no harem;non harem")
    }

    /** Offered when the reader adds a tag. */
    val suggestions: List<String> = listOf(
        "fantasy", "action", "adventure", "romance", "comedy", "mystery", "sci-fi", "horror",
        "slice of life", "drama", "magic", "isekai", "litrpg", "progression", "cultivation", "academy",
        "anti-hero", "apocalypse", "cosmic horror", "cyberpunk", "dark fantasy", "death game", "dungeons",
        "fan fiction", "game world", "gender bender", "girls love", "boys love", "harem", "historical", "hunters",
        "infinite flow", "martial arts", "military", "monsters", "psychological", "regression", "reincarnation",
        "space opera", "sports", "strategy", "supernatural", "survival", "thriller", "time loop", "tragedy",
        "urban fantasy", "vampires", "virtual reality", "world hopping", "zombies"
    )

    /** "Sci-Fi" and "SCIFI" become the same. */
    fun compact(tag: String): String =
        Normalizer.normalize(tag, Normalizer.Form.NFKD).replace(accents, "").lowercase().replace(notWord, "")

    /** What a tag means. A tag the app does not know means itself. */
    fun meaningsOf(tag: String): Set<String> {
        val key = compact(tag)
        if (key.isEmpty()) return emptySet()
        return meanings[key]
            ?: (if (key.length > 4 && key.endsWith("s")) meanings[key.dropLast(1)] else null)
            ?: setOf(key.removeSuffix("s"))
    }

    fun meaningsOf(tags: Collection<String>): Set<String> = tags.flatMapTo(HashSet()) { meaningsOf(it) }

    /** True when a novel with [novelMeanings] has the tag the reader typed. "Dark cultivation" needs both parts. */
    fun has(novelMeanings: Set<String>, wanted: String): Boolean {
        val m = meaningsOf(wanted)
        return m.isNotEmpty() && novelMeanings.containsAll(m)
    }

    /** Two tags that say the same, such as "system" and "LitRPG". */
    fun same(a: String, b: String): Boolean = meaningsOf(a) == meaningsOf(b)

    /** Says nothing about what a novel is like, so it is never shown as one of its tags. */
    fun isPlainFact(tag: String): Boolean {
        val key = compact(tag)
        if (key in setOf("completed", "ongoing", "hiatus", "original", "webnovel", "lightnovel", "novel", "local", "epub", "tracked")) return true
        val m = meaningsOf(tag)
        return MALE_LEAD in m || MACHINE_TRANSLATED in m || tag.startsWith("Provider:")
    }

    /** "WEAKTOSTRONG" stays as it is but is not shouted; "time loop" gets a capital. */
    fun display(tag: String): String {
        val t = tag.trim()
        val shouted = t.length > 4 && t.any { it.isLetter() } && t == t.uppercase()
        return when {
            compact(t) == "litrpg" -> "LitRPG"
            shouted -> t.lowercase().replaceFirstChar { it.uppercase() }
            else -> t.replaceFirstChar { it.uppercase() }
        }
    }
}
