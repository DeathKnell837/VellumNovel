package com.deathknell.vellumnovel.data.media

import java.text.Normalizer

/** Raw entry from a feed or API before Watch filtering, title cleaning and show grouping. */
data class RawWatchEntry(
    val videoId: String,
    val title: String,
    val cover: String = "",
    val summary: String = "",
    val published: String = "",
    val linkUrl: String = "",
    val pageUrl: String = ""
)

data class CleanedWatchTitle(
    val showTitle: String,
    val episodeNumber: Int? = null,
    val episodeLabel: String = "",
    val year: String = ""
)

/**
 * Filters Watch entries down to full episodes and full movies, cleans noisy upload titles,
 * and groups episodes of the same show under one card with episodes in ascending order.
 */
object WatchCatalog {
    private val NON_FULL_TITLE = Regex(
        """(?i)(#shorts?\b|\bshorts\b|character\s*(pv|trailer|video|intro|spotlight|profile|showcase)|\bpv\s*\d*\b|\bcm\s*\d*\b|\btrailer\b|\bteaser\b|\bpreview\b|\bpromo\b|\bclips?\b|\bhighlights?\b|behind the scenes|making of|\binterview\b|bloopers|deleted scene|sneak peek|coming soon|coming back|announcement|opening theme|ending theme|creditless|\[(?:new\s+)?(?:op|ed|ost|mv)\]|\bost\b|music video|live stream|play to watch|预告|預告|片头曲|片尾曲|精華|花絮|会员抢先看|会员专享|加入会员)"""
    )

    private val NOISE_BRACKETS = Regex(
        """(?i)(?:\[|\(|【)\s*(?:english\s+sub(?:s|titled)?|eng\s+sub|en\s+sub|multi\s+sub|en\s+dub|english\s+dub|dubbed|subbed|tv\s+series|full\s+movie|free\s+movie|hd|4k|1080p|720p|new\s+op|new\s+ed|official|s\d+\s*e\d+|繁中字幕[^】\])]*)\s*(?:\]|\)|】)"""
    )

    private val TRAILING_NOISE = Regex(
        """(?i)\s*\|\s*(?:full\s+movie|free\s+movie|tropics\s+entertainment|muse(?:\s+[a-z]+)?|ani-one(?:\s+[a-z]+)?|pokemon\s+asia\s+eng|pokémon\s+asia\s+eng|tencent|action|comedy|drama|thriller|horror|mystery|sci\s*-?\s*fi|romance|superhero|cult\s+classic|directed\s+by|movie|official|multi\s+sub|4k|hd).*$"""
    )

    private val EP_PATTERNS = listOf(
        // "Show - Episode 19", "Show | Episode 07", "Show Episode47"
        Regex("""(?i)(?:\s*[-–—|:]\s*|\s+)episode\s*(\d{1,4})\b.*$"""),
        // "Show - Ep. 19", "Show EP06"
        Regex("""(?i)(?:\s*[-–—|:]\s*|\s+)ep\.?\s*(\d{1,4})\b.*$"""),
        // "Show S2E19" or "(S2E19)"
        Regex("""(?i)(?:\s*[-–—|:]\s*|\s+)\(?s\d+\s*e(\d{1,4})\)?\b.*$"""),
        // "Show #12"
        Regex("""(?:\s*[-–—|:]\s*|\s+)#(\d{1,4})\b.*$"""),
        // "《Show》第12話" / "第12集"
        Regex("""(?:\s*[-–—|:]\s*|\s*)第\s*(\d{1,4})\s*[話话集].*$""")
    )

    private val MOVIE_YEAR = Regex("""\((\d{4})\)""")
    private val FULLWIDTH_SPACE = Regex("""[\u3000\s]+""")
    private val EMPTY_PARENS = Regex("""\(\s*\)|\[\s*\]|【\s*】""")
    private val TRAILING_SEP = Regex("""[\s\-–—|:]+$""")
    private val LEADING_SEP = Regex("""^[\s\-–—|:•·🔴▶►]+""")
    private val OUTER_BOOK_QUOTES = Regex("""^《([^》]+)》$""")

    /** True only when an entry looks like a full episode, full movie, or marathon (never shorts, trailers, clips or PVs). */
    fun isFullWatchEntry(rawTitle: String, linkUrl: String = ""): Boolean {
        if (linkUrl.contains("/shorts/", ignoreCase = true)) return false
        val normalized = normalizeBasic(rawTitle)
        if (normalized.isBlank()) return false
        if (NON_FULL_TITLE.containsMatchIn(normalized)) return false
        return true
    }

    /** Cleans upload noise from a show or movie title and extracts episode number / year when present. */
    fun cleanWatchTitle(rawTitle: String, kind: MediaKind): CleanedWatchTitle {
        var s = normalizeBasic(rawTitle)
        s = s.replace(LEADING_SEP, "").trim()

        // Strip known channel/tag brackets before episode matching.
        s = s.replace(NOISE_BRACKETS, " ")
        // For movies, keep the first title segment before "| FULL MOVIE ..." and extract any year.
        var year = ""
        if (kind == MediaKind.MOVIE) {
            val pipeParts = s.split('|').map { it.trim() }.filter { it.isNotBlank() }
            if (pipeParts.size > 1) {
                s = pipeParts.first()
                pipeParts.drop(1).firstNotNullOfOrNull { p -> Regex("""\b(19\d{2}|20\d{2})\b""").find(p)?.groupValues?.get(1) }?.let { year = it }
            }
            s = s.replace(Regex("""(?i)\s*\bfull\s+movie\b.*$"""), "")
            MOVIE_YEAR.find(s)?.let { m ->
                if (year.isEmpty()) year = m.groupValues[1]
                s = s.replace(m.value, " ")
            }
        } else {
            s = s.replace(TRAILING_NOISE, "")
        }

        // Clean leftover whitespace and brackets.
        s = s.replace(EMPTY_PARENS, " ").replace(FULLWIDTH_SPACE, " ").trim()
        s = s.replace(TRAILING_SEP, "").trim()

        var epNumber: Int? = null
        if (kind != MediaKind.MOVIE) {
            for (pattern in EP_PATTERNS) {
                val match = pattern.find(s)
                if (match != null) {
                    val candidate = match.groupValues[1].toIntOrNull()
                    if (candidate != null && candidate in 0..5000) {
                        val before = s.substring(0, match.range.first).replace(TRAILING_SEP, "").trim()
                        if (before.isNotBlank()) {
                            epNumber = candidate
                            s = before
                            break
                        }
                    }
                }
            }
        }

        // Unwrap outer 《Title》 brackets when they wrap the whole show title.
        s = s.replace(LEADING_SEP, "").replace(TRAILING_SEP, "").trim()
        OUTER_BOOK_QUOTES.matchEntire(s)?.let { s = it.groupValues[1].trim() }
        // Handle "Title | Extra" leftovers for anime (e.g. "《Shiny and Moony》｜Episode 07").
        if (kind != MediaKind.MOVIE && s.contains('|')) {
            val parts = s.split('|').map { it.trim() }.filter { it.isNotBlank() }
            if (parts.isNotEmpty()) {
                val first = OUTER_BOOK_QUOTES.matchEntire(parts[0])?.groupValues?.get(1)?.trim() ?: parts[0]
                if (first.isNotBlank()) s = first
            }
        }
        // Clean stray spaces around colons left by fullwidth replacement ("Lapis Re: LiGHTs" stays readable, "Re:LiGHTs" kept).
        s = s.replace(FULLWIDTH_SPACE, " ").replace(TRAILING_SEP, "").trim()
        val finalTitle = s.ifBlank { normalizeBasic(rawTitle) }
        return CleanedWatchTitle(
            showTitle = finalTitle,
            episodeNumber = epNumber,
            episodeLabel = epNumber?.let { "Episode $it" }.orEmpty(),
            year = year
        )
    }

    /** Cleans an individual playlist episode title by stripping the show prefix when possible. */
    fun cleanEpisodeTitle(rawTitle: String, showTitle: String, fallbackIndex: Int): String {
        val cleaned = cleanWatchTitle(rawTitle, MediaKind.ANIME)
        if (cleaned.episodeNumber != null) return "Episode ${cleaned.episodeNumber}"
        val base = cleaned.showTitle
        val stripped = if (showTitle.isNotBlank() && base.startsWith(showTitle, ignoreCase = true)) {
            base.removeRange(0, showTitle.length).trimStart(' ', '-', '–', '—', ':', '|')
        } else base
        return stripped.ifBlank { "Episode ${fallbackIndex + 1}" }
    }

    /**
     * Groups raw channel entries into one [MediaItem] per show (with episodes sorted in ascending order)
     * plus standalone movie/special items. Filters out shorts, trailers, clips and character videos.
     */
    fun groupShowEntries(
        sourceId: String,
        kind: String,
        entries: List<RawWatchEntry>
    ): Pair<List<MediaItem>, Map<String, List<MediaPart>>> {
        val mediaKind = MediaKind.of(kind) ?: MediaKind.ANIME
        val valid = entries.filter { isFullWatchEntry(it.title, it.linkUrl) }

        data class Parsed(val entry: RawWatchEntry, val clean: CleanedWatchTitle, val groupKey: String)
        val parsed = valid.map { e ->
            val c = cleanWatchTitle(e.title, mediaKind)
            Parsed(e, c, showSlug(c.showTitle))
        }

        val items = ArrayList<MediaItem>()
        val partsByKey = LinkedHashMap<String, List<MediaPart>>()
        val grouped = parsed.groupBy { it.groupKey }

        grouped.forEach { (slug, group) ->
            val isSeries = mediaKind != MediaKind.MOVIE && (group.any { it.clean.episodeNumber != null } || group.size > 1)
            if (isSeries) {
                val latest = group.maxByOrNull { it.clean.episodeNumber ?: -1 } ?: group.first()
                val newestPub = group.maxByOrNull { it.entry.published } ?: latest
                val itemId = "show:$slug"
                val sortedParts = group
                    .distinctBy { it.entry.videoId }
                    .sortedWith(
                        compareBy<Parsed> { it.clean.episodeNumber ?: Int.MAX_VALUE }
                            .thenBy(NaturalOrder) { it.clean.episodeLabel.ifBlank { it.clean.showTitle } }
                    )
                    .mapIndexed { i, p ->
                        val title = p.clean.episodeLabel.ifBlank { "Episode ${i + 1}" }
                        MediaPart(p.entry.videoId, title, i, p.entry.published)
                    }
                val item = MediaItem(
                    sourceId = sourceId,
                    id = itemId,
                    title = newestPub.clean.showTitle,
                    kind = kind,
                    cover = newestPub.entry.cover,
                    summary = newestPub.entry.summary,
                    year = latest.clean.episodeLabel.ifBlank { newestPub.entry.published },
                    pageUrl = newestPub.entry.pageUrl
                )
                items += item
                partsByKey[item.key] = sortedParts
            } else {
                group.forEach { p ->
                    val item = MediaItem(
                        sourceId = sourceId,
                        id = "v:${p.entry.videoId}",
                        title = p.clean.showTitle,
                        kind = kind,
                        cover = p.entry.cover,
                        summary = p.entry.summary,
                        year = p.clean.year.ifBlank { p.entry.published },
                        pageUrl = p.entry.pageUrl
                    )
                    items += item
                    partsByKey[item.key] = listOf(MediaPart(p.entry.videoId, "Play", 0, p.entry.published))
                }
            }
        }
        return items to partsByKey
    }

    fun showSlug(title: String): String {
        val norm = Normalizer.normalize(title, Normalizer.Form.NFKC).lowercase()
        val slug = norm.replace(Regex("[^a-z0-9]+"), "-").trim('-')
        return slug.ifBlank { Integer.toHexString(title.hashCode()) }.take(64)
    }

    private fun normalizeBasic(text: String): String = text
        .replace('：', ':')
        .replace('｜', '|')
        .replace('（', '(')
        .replace('）', ')')
        .replace('［', '[')
        .replace('］', ']')
        .replace("&#39;", "'")
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace(FULLWIDTH_SPACE, " ")
        .trim()
}
