package com.deathknell.vellumnovel.data.engine

import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Why a pattern cannot be used. */
enum class PatternProblem { DOES_NOT_READ, MATCHES_NOTHING, COULD_HANG }

/**
 * The reader's own word swaps.
 *
 * A plain swap only touches whole words, so "Lin" leaves "Linen" alone. To swap inside longer words
 * too, the text is stored as a quoted pattern, see [insideWords]. Every other pattern runs on its own
 * thread with a time limit: Android matches in native code, which nothing can interrupt.
 */
object WordSwaps {
    private const val TIME_LIMIT_MS = 600L
    private const val CACHE_LIMIT = 200

    private class Prepared(val regex: Regex?)

    private val prepared = ConcurrentHashMap<String, Prepared>()
    private val gaveUp: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Volatile
    private var worker: ExecutorService = newWorker()

    private fun newWorker(): ExecutorService = Executors.newSingleThreadExecutor { task ->
        Thread(task, "word-swaps").apply { isDaemon = true }
    }

    /** Stored form of "this text, also in the middle of a word". */
    fun insideWords(text: String): String = "\\Q$text\\E"

    /** The plain text of a swap made with [insideWords], or null for a real pattern. */
    fun insideWordsText(rule: ReplaceRuleEntity): String? {
        val p = rule.pattern
        if (!rule.isRegex || p.length < 5 || !p.startsWith("\\Q") || !p.endsWith("\\E")) return null
        return p.substring(2, p.length - 2).takeIf { "\\E" !in it }
    }

    fun check(pattern: String): PatternProblem? = when {
        runCatching { Regex(pattern) }.isFailure -> PatternProblem.DOES_NOT_READ
        couldHang(pattern) -> PatternProblem.COULD_HANG
        runCatching { Regex(pattern).containsMatchIn("") }.getOrDefault(true) -> PatternProblem.MATCHES_NOTHING
        else -> null
    }

    /** Applies the enabled [rules] in order. Returns the new text and how many places changed. */
    fun apply(text: String, rules: List<ReplaceRuleEntity>): Pair<String, Int> {
        var out = text
        var total = 0
        for (rule in rules) {
            if (!rule.enabled || rule.pattern.isEmpty()) continue
            val inside = insideWordsText(rule)
            val result = when {
                inside != null -> swapText(out, inside, rule.replacement, rule.ignoreCase, wholeWords = false)
                rule.isRegex -> swapPattern(out, rule)
                else -> swapText(out, rule.pattern, rule.replacement, rule.ignoreCase, wholeWords = true)
            } ?: continue
            out = result.first
            total += result.second
        }
        return out to total
    }

    private fun isWordChar(c: Char) = c.isLetterOrDigit() && c.code < 0x2E80

    private fun swapText(text: String, find: String, replacement: String, ignoreCase: Boolean, wholeWords: Boolean): Pair<String, Int> {
        var at = text.indexOf(find, 0, ignoreCase)
        if (at < 0) return text to 0
        val guardStart = wholeWords && isWordChar(find.first())
        val guardEnd = wholeWords && isWordChar(find.last())
        val sb = StringBuilder(text.length + 32)
        var copied = 0
        var count = 0
        while (at >= 0) {
            val end = at + find.length
            val partOfWord = (guardStart && at > 0 && isWordChar(text[at - 1])) ||
                (guardEnd && end < text.length && isWordChar(text[end]))
            if (partOfWord) {
                at = text.indexOf(find, at + 1, ignoreCase)
                continue
            }
            sb.append(text, copied, at)
            copied = putReplacement(sb, text, end, replacement)
            count++
            at = text.indexOf(find, maxOf(copied, end), ignoreCase)
        }
        if (count == 0) return text to 0
        return sb.append(text, copied, text.length).toString() to count
    }

    /** Adds [replacement] and returns where copying goes on. Taking text out also takes the spare space. */
    private fun putReplacement(sb: StringBuilder, text: String, end: Int, replacement: String): Int {
        sb.append(replacement)
        if (replacement.isNotEmpty()) return end
        val next = text.getOrNull(end)
        val spaceBefore = sb.isEmpty() || sb.last() == ' ' || sb.last() == '\n'
        if (spaceBefore && next == ' ') return end + 1
        if (sb.isNotEmpty() && sb.last() == ' ' && (next == null || next == '\n' || next in ".,!?;:")) sb.setLength(sb.length - 1)
        return end
    }

    private fun swapPattern(text: String, rule: ReplaceRuleEntity): Pair<String, Int>? {
        val key = "${if (rule.ignoreCase) 'i' else 'c'}${rule.pattern}"
        if (key in gaveUp) return null
        if (prepared.size > CACHE_LIMIT) prepared.clear()
        val regex = prepared.getOrPut(key) {
            val options = if (rule.ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()
            Prepared(if (couldHang(rule.pattern)) null else runCatching { Regex(rule.pattern, options) }.getOrNull())
        }.regex ?: return null

        val onWorker = worker
        val job = runCatching { onWorker.submit(Callable { runPattern(text, regex, rule.replacement) }) }.getOrNull() ?: return null
        return try {
            job.get(TIME_LIMIT_MS, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            // The old thread may stay busy for a while. It is left behind and this pattern is not tried again.
            gaveUp += key
            job.cancel(true)
            synchronized(this) { if (worker === onWorker) worker = newWorker() }
            onWorker.shutdownNow()
            null
        } catch (e: InterruptedException) {
            job.cancel(true)
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun runPattern(text: String, regex: Regex, replacement: String): Pair<String, Int> {
        val sb = StringBuilder(text.length + 32)
        var copied = 0
        var count = 0
        var match = regex.find(text)
        while (match != null) {
            if (match.value.isNotEmpty() && match.range.first >= copied) {
                sb.append(text, copied, match.range.first)
                copied = putReplacement(sb, text, match.range.last + 1, expand(replacement, match))
                count++
            }
            match = match.next()
        }
        if (count == 0) return text to 0
        return sb.append(text, copied, text.length).toString() to count
    }

    /** $1 to $9 stand for the bracketed parts of the pattern. */
    private fun expand(replacement: String, match: MatchResult): String {
        if ('$' !in replacement) return replacement
        val sb = StringBuilder()
        var i = 0
        while (i < replacement.length) {
            val group = replacement.getOrNull(i + 1)?.digitToIntOrNull()
            if (replacement[i] == '$' && group != null && group < match.groupValues.size) {
                sb.append(match.groupValues[group])
                i += 2
            } else {
                sb.append(replacement[i])
                i++
            }
        }
        return sb.toString()
    }

    /**
     * True for patterns whose work can explode: a repeated group that repeats or branches inside, like
     * (a+)+ or (a|aa)*, a back reference inside a repeat, or a long row of open ended repeats.
     */
    internal fun couldHang(pattern: String): Boolean {
        val groups = ArrayDeque<Boolean>() // for each open group: does it repeat or branch inside
        var openEnded = 0
        var i = 0
        var lastGroupVaries = false
        fun markVaries() {
            if (groups.isNotEmpty()) groups[groups.lastIndex] = true
        }
        while (i < pattern.length) {
            val c = pattern[i]
            var isAtom = true
            lastGroupVaries = false
            when (c) {
                '\\' -> {
                    val next = pattern.getOrNull(i + 1)
                    if (next == 'Q') {
                        val end = pattern.indexOf("\\E", i + 2)
                        i = if (end < 0) pattern.length else end + 2
                    } else {
                        if (next != null && next in '1'..'9') markVaries()
                        i += 2
                    }
                }
                '[' -> {
                    i++
                    if (pattern.getOrNull(i) == '^') i++
                    if (pattern.getOrNull(i) == ']') i++
                    while (i < pattern.length && pattern[i] != ']') i += if (pattern[i] == '\\') 2 else 1
                    i++
                }
                '(' -> {
                    groups.addLast(false)
                    isAtom = false
                    i++
                    if (pattern.getOrNull(i) == '?') {
                        i++
                        while (i < pattern.length && pattern[i] in ":=!<>") i++
                    }
                }
                ')' -> {
                    lastGroupVaries = groups.removeLastOrNull() ?: false
                    if (lastGroupVaries) markVaries()
                    i++
                }
                '|' -> {
                    markVaries()
                    isAtom = false
                    i++
                }
                else -> i++
            }
            if (!isAtom) continue
            val repeat = readRepeat(pattern, i) ?: continue
            i = repeat.end
            if (repeat.max > 1) {
                if (lastGroupVaries && repeat.max > 9) return true
                if (repeat.max > 1000) openEnded++
            }
            markVaries()
        }
        return openEnded > 5
    }

    private class Repeat(val end: Int, val max: Int)

    private fun readRepeat(p: String, at: Int): Repeat? {
        var end = at + 1
        val max = when (p.getOrNull(at)) {
            '*', '+' -> Int.MAX_VALUE
            '?' -> 1
            '{' -> {
                val close = p.indexOf('}', at)
                if (close < 0) return null
                end = close + 1
                val body = p.substring(at + 1, close)
                val high = if (',' in body) body.substringAfter(',').trim() else body.trim()
                if (high.isEmpty()) Int.MAX_VALUE else high.toIntOrNull() ?: Int.MAX_VALUE
            }
            else -> return null
        }
        if (p.getOrNull(end) == '?' || p.getOrNull(end) == '+') end++
        return Repeat(end, max)
    }
}
