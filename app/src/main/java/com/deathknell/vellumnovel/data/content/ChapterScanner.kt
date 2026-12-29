package com.deathknell.vellumnovel.data.content

/** What one chapter gave. Numbers only, never any of its text. */
data class ChapterFinding(
    val words: Int,
    /** Places of about [ChapterScanner.BLOCK] words that read as an explicit sex scene. */
    val explicitBlocks: Int,
    /** Places that are suggestive or could go either way. */
    val softBlocks: Int,
    /** The strongest place, for tuning and tests. */
    val topScore: Float,
    val englishWords: Int,
    /** Letters that are not Latin, such as Chinese or Cyrillic ones. */
    val otherLetters: Int
)

/**
 * Reads a text once, word by word, and looks for places where several sexual words stand close
 * together. One word on its own counts for nothing, so a rooster, a cocked pistol, a doctor's
 * report or a kiss does not make a chapter explicit.
 *
 * One instance is reused for a whole book, so nothing piles up in memory. Not thread safe.
 */
class ChapterScanner {
    private val counts = IntArray(ContentTerms.count)
    private var previous = Block()
    private var current = Block()

    private var words = 0
    private var english = 0
    private var other = 0
    private var explicitBlocks = 0
    private var softBlocks = 0
    private var top = 0f
    private var blockWords = 0

    private val word = CharArray(MAX_WORD)
    private var length = 0
    private var hash = ContentTerms.SEED
    private var masked = false
    private var firstUpper = false
    private var lastUpper = false
    private var phraseStart = false
    private var lastHash = 0L
    private var lastTerm: ContentTerms.Term? = null

    fun scan(text: String): ChapterFinding {
        words = 0; english = 0; other = 0; explicitBlocks = 0; softBlocks = 0; top = 0f; blockWords = 0
        previous.clear(); current.clear(); phraseStart = false
        startWord()
        val end = text.length
        var i = 0
        while (i < end) {
            val c = text[i]
            when {
                c in 'a'..'z' -> add(c, false)
                c in 'A'..'Z' -> add(c + 32, true)
                c == '*' && length > 0 -> { masked = true; add(c, false) }
                // "wo.rd" and "w.o.r.d": some sites break up words so that filters miss them.
                c == '.' && length > 0 && i + 1 < end && text[i + 1] in 'a'..'z' -> Unit
                c.code in 0x200B..0x200D || c == '\u00AD' || c == '\u2060' -> Unit
                else -> {
                    if (length > 0) endWord()
                    if (c.code >= 0x370 && c.isLetter()) other++
                    // A sentence end or a line break also ends a phrase.
                    if (c != ' ') phraseStart = false
                }
            }
            i++
        }
        if (length > 0) endWord()
        closeBlock()
        return ChapterFinding(words, explicitBlocks, softBlocks, top, english, other)
    }

    private fun add(c: Char, upper: Boolean) {
        if (length < MAX_WORD) word[length] = c
        if (length == 0) firstUpper = upper
        lastUpper = upper
        length++
        hash = ContentTerms.step(hash, c)
    }

    private fun startWord() {
        length = 0
        hash = ContentTerms.SEED
        masked = false
    }

    private fun endWord() {
        words++
        val h = hash
        if (masked) {
            var n = minOf(length, MAX_WORD)
            while (n > 0 && word[n - 1] == '*') n--
            if (n == length) ContentTerms.unmask(word, n)?.let(current::add)
            else if (n > 1) take(ContentTerms.byHash[ContentTerms.hash(String(word, 0, n))]?.term)
            phraseStart = false
        } else {
            val entry = ContentTerms.byHash[h]
            val phrase = if (phraseStart) ContentTerms.phraseHash[ContentTerms.pair(lastHash, h)] else null
            if (phrase == null) take(entry?.term)
            else if (phrase.kind == ContentTerms.HARMLESS) current.dropLast(lastTerm)
            else { current.add(phrase); take(entry?.term) }
            lastTerm = entry?.term
            phraseStart = entry?.startsPhrase == true
            lastHash = h
        }
        startWord()
        if (++blockWords == BLOCK) closeBlock()
    }

    private fun take(term: ContentTerms.Term?) {
        if (term == null) return
        when (term.kind) {
            ContentTerms.ENGLISH -> english++
            ContentTerms.HARMLESS -> Unit
            // Dick is also a name, so a capital letter does not count there.
            ContentTerms.INSULT -> if (!firstUpper || lastUpper) current.add(term)
            else -> current.add(term)
        }
    }

    private fun closeBlock() {
        blockWords = 0
        if (current.size > 0) judge()
        val old = previous
        previous = current
        current = old
        current.clear()
    }

    /** Weighs the last two blocks together, so a scene is not cut in half by a block edge. */
    private fun judge() {
        if (previous.sexual + current.sexual < 2) return
        var clinical = 0
        var animalOrGun = 0
        for (b in 0..1) {
            val block = if (b == 0) previous else current
            for (k in 0 until block.size) {
                val t = block.terms[k]!!
                counts[t.id]++
                if (t.kind == ContentTerms.CLINICAL) clinical++
                if (t.kind == ContentTerms.ANIMAL_OR_GUN) animalOrGun++
            }
        }
        var explicit = 0; var anatomy = 0; var insult = 0; var sexual = 0; var heat = 0
        var anatomyScore = 0f; var insultScore = 0f; var score = 0f; var hints = 0f
        for (b in 0..1) {
            val block = if (b == 0) previous else current
            for (k in 0 until block.size) {
                val t = block.terms[k]!!
                val n = counts[t.id]
                if (n == 0) continue
                counts[t.id] = 0
                // Saying the same word again adds less and less.
                val part = t.weight * minOf(1f + 0.5f * (n - 1), 2f)
                when (t.kind) {
                    ContentTerms.EXPLICIT -> { explicit++; score += part }
                    ContentTerms.ANATOMY -> { anatomy++; anatomyScore += part }
                    ContentTerms.INSULT -> { insult++; insultScore += part }
                    ContentTerms.SEXUAL -> { sexual++; score += part }
                    ContentTerms.HEAT -> { heat++; hints += part }
                    ContentTerms.HINT -> hints += part
                }
            }
        }
        if (animalOrGun < 2 && insult > 0 && (explicit >= 1 || sexual >= 2 || heat >= 2)) {
            score += insultScore
            explicit += insult
        }
        if (anatomy > 0) {
            if (heat >= 1 || explicit >= 1) { score += anatomyScore; explicit += anatomy } else score += anatomyScore * 0.4f
        }
        score += minOf(hints, MAX_HINTS)
        if (clinical >= 2) score *= if (clinical >= 4) 0.35f else 0.7f
        if (score > top) top = score
        val anchored = explicit >= 1 && explicit + sexual >= 3 || explicit >= 2 && heat >= 3 || sexual >= 5
        if (anchored && score >= EXPLICIT_SCORE) explicitBlocks++
        else if (score >= SOFT_SCORE && clinical < 2) softBlocks++
    }

    private class Block {
        val terms = arrayOfNulls<ContentTerms.Term>(BLOCK * 2)
        var size = 0
        /** Finds that are more than everyday words. Most blocks have none and are skipped. */
        var sexual = 0
        fun add(term: ContentTerms.Term) {
            if (size == terms.size) return
            terms[size++] = term
            if (term.kind <= ContentTerms.SEXUAL || term.kind == ContentTerms.ANATOMY) sexual++
        }
        fun dropLast(term: ContentTerms.Term?) {
            if (term == null || size == 0 || terms[size - 1] !== term) return
            size--
            if (term.kind <= ContentTerms.SEXUAL || term.kind == ContentTerms.ANATOMY) sexual--
        }
        fun clear() { size = 0; sexual = 0 }
    }

    companion object {
        const val BLOCK = 60
        private const val MAX_WORD = 24
        private const val MAX_HINTS = 3f
        const val EXPLICIT_SCORE = 7.5f
        const val SOFT_SCORE = 5f
    }
}
