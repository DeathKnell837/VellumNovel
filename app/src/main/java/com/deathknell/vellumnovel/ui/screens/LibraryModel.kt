package com.deathknell.vellumnovel.ui.screens

import com.deathknell.vellumnovel.data.local.CategoryEntity
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.LibraryContentView
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.NsfwKindEntity
import com.deathknell.vellumnovel.data.local.Shelves
import com.deathknell.vellumnovel.data.local.shelfName
import com.deathknell.vellumnovel.data.local.wasOpened
import com.deathknell.vellumnovel.data.sources.SourceNames
import java.util.Locale

enum class LibrarySort(val label: String) {
    LAST_READ("Last read"),
    TITLE("Title"),
    AUTHOR("Author"),
    ADDED("Date added"),
    MOST_CHAPTERS("Most chapters"),
    MOST_LEFT("Most left to read")
}

/** Everything the reader picked on the library page. Kept as one short text in the settings. */
data class LibraryChoices(
    /** 0 is "All", anything else is a shelf id. */
    val shelf: Long = ALL_SHELVES,
    val sort: LibrarySort = LibrarySort.LAST_READ,
    val notStarted: Boolean = false,
    val offlineOnly: Boolean = false,
    val needsFile: Boolean = false,
    /** A source id, or empty for every site. */
    val site: String = "",
    /** One of the reader's NSFW categories. Only counts while the NSFW books are on screen. */
    val kind: Long = ALL_KINDS
) {
    val filterCount: Int get() = listOf(notStarted, offlineOnly, needsFile, site.isNotEmpty()).count { it }

    fun withoutFilters() = copy(notStarted = false, offlineOnly = false, needsFile = false, site = "")

    fun encode(): String = "shelf=$shelf;sort=${sort.name};new=$notStarted;offline=$offlineOnly;file=$needsFile;site=$site;kind=$kind"

    companion object {
        const val ALL_SHELVES = 0L
        const val ALL_KINDS = 0L
        /** NSFW books that are in no category yet. */
        const val NO_KIND = -1L

        fun decode(text: String): LibraryChoices {
            val values = text.split(';').associate { it.substringBefore('=') to it.substringAfter('=', "") }
            return LibraryChoices(
                shelf = values["shelf"]?.toLongOrNull() ?: ALL_SHELVES,
                sort = LibrarySort.entries.firstOrNull { it.name == values["sort"] } ?: LibrarySort.LAST_READ,
                notStarted = values["new"] == "true",
                offlineOnly = values["offline"] == "true",
                needsFile = values["file"] == "true",
                site = values["site"].orEmpty(),
                kind = values["kind"]?.toLongOrNull() ?: ALL_KINDS
            )
        }
    }
}

data class ShelfPill(val id: Long, val name: String, val count: Int)

/** What the library page shows for one set of choices. All counts are of books the reader would see on tapping. */
data class LibraryPage(
    val books: List<NovelEntity>,
    val shelves: List<ShelfPill>,
    /** Books under All, and how many NSFW ones the same filters find. */
    val allCount: Int,
    val nsfwCount: Int,
    /** Only filled while the NSFW books are on screen. */
    val kinds: List<ShelfPill>,
    val sites: List<String>,
    val unchecked: Int,
    val unsure: Int,
    val hasNeedsFile: Boolean,
    val allOffline: Boolean
)

fun buildLibraryPage(
    novels: List<NovelEntity>,
    ratingOf: (String) -> ContentRating,
    categories: List<CategoryEntity>,
    view: LibraryContentView,
    choices: LibraryChoices,
    search: String,
    kinds: List<NsfwKindEntity> = emptyList(),
    kindsOf: (String) -> Set<Long> = { emptySet() }
): LibraryPage {
    val query = search.trim()
    val namedKinds = if (query.isEmpty()) emptySet() else kinds.filter { it.name.contains(query, true) }.mapTo(HashSet()) { it.id }
    fun inNamedKind(id: String) = namedKinds.isNotEmpty() && ratingOf(id) == ContentRating.NSFW && kindsOf(id).any { it in namedKinds }
    val found = novels.filter { book ->
        (!choices.notStarted || (!book.wasOpened && book.categoryId != Shelves.FINISHED)) &&
            (!choices.offlineOnly || isSavedOffline(book)) &&
            (!choices.needsFile || book.isTrackedOnly) &&
            (choices.site.isEmpty() || book.sourceId == choices.site) &&
            (query.isEmpty() || book.title.contains(query, true) || book.author.contains(query, true) || book.tagsCsv.contains(query, true) || inNamedKind(book.id))
    }
    val inEveryKind = found.filter { matchesView(ratingOf(it.id), view) }
    val known = kinds.mapTo(HashSet()) { it.id }
    val kindPills = if (view != LibraryContentView.NSFW) emptyList() else {
        val counts = HashMap<Long, Int>()
        var none = 0
        for (book in inEveryKind) {
            val mine = kindsOf(book.id).filter { it in known }
            if (mine.isEmpty()) none++ else mine.forEach { counts.merge(it, 1, Int::plus) }
        }
        buildList {
            kinds.forEach { add(ShelfPill(it.id, it.name, counts[it.id] ?: 0)) }
            if (kinds.isNotEmpty() && (none > 0 || choices.kind == LibraryChoices.NO_KIND)) add(ShelfPill(LibraryChoices.NO_KIND, "No category", none))
        }
    }
    val kind = choices.kind.takeIf { id -> kindPills.any { it.id == id } } ?: LibraryChoices.ALL_KINDS
    val inView = when (kind) {
        LibraryChoices.ALL_KINDS -> inEveryKind
        LibraryChoices.NO_KIND -> inEveryKind.filter { book -> kindsOf(book.id).none { it in known } }
        else -> inEveryKind.filter { kind in kindsOf(it.id) }
    }
    val byShelf = inView.groupingBy { it.categoryId }.eachCount()
    val shelves = buildList {
        add(ShelfPill(LibraryChoices.ALL_SHELVES, "All", inView.size))
        for (shelf in categories) {
            val count = byShelf[shelf.id] ?: 0
            if (count > 0 || shelf.id in ALWAYS_SHOWN || shelf.id == choices.shelf) add(ShelfPill(shelf.id, shelf.shelfName, count))
        }
    }
    val shelf = choices.shelf.takeIf { id -> shelves.any { it.id == id } } ?: LibraryChoices.ALL_SHELVES
    return LibraryPage(
        books = sortBooks(if (shelf == LibraryChoices.ALL_SHELVES) inView else inView.filter { it.categoryId == shelf }, choices.sort),
        shelves = shelves,
        allCount = if (view == LibraryContentView.SAFE) inEveryKind.size else found.size,
        nsfwCount = found.count { ratingOf(it.id) == ContentRating.NSFW },
        kinds = kindPills,
        sites = novels.map { it.sourceId }.distinct().filterNot { SourceNames.isOnPhone(it) }.sortedBy { SourceNames.of(it).lowercase() },
        unchecked = novels.count { ratingOf(it.id) == ContentRating.UNCHECKED },
        unsure = novels.count { ratingOf(it.id) == ContentRating.UNSURE },
        hasNeedsFile = novels.any { it.isTrackedOnly },
        allOffline = novels.all { isSavedOffline(it) }
    )
}

private val ALWAYS_SHOWN = setOf(Shelves.READING, Shelves.PLAN_TO_READ, Shelves.FINISHED)

private fun matchesView(rating: ContentRating, view: LibraryContentView) = when (view) {
    LibraryContentView.ALL -> true
    LibraryContentView.SAFE -> rating != ContentRating.NSFW
    LibraryContentView.NSFW -> rating == ContentRating.NSFW
}

fun isSavedOffline(book: NovelEntity): Boolean = book.totalChapters > 0 && book.downloadedChapters >= book.totalChapters

private fun sortBooks(books: List<NovelEntity>, sort: LibrarySort): List<NovelEntity> {
    val byTitle = compareBy<NovelEntity, String>(String.CASE_INSENSITIVE_ORDER) { it.title }
    return books.sortedWith(
        when (sort) {
            // Books that were never opened come after the opened ones, newest first.
            LibrarySort.LAST_READ -> compareByDescending<NovelEntity> { it.lastReadAt }.thenByDescending { it.addedAt }
            LibrarySort.TITLE -> byTitle
            LibrarySort.AUTHOR -> compareBy<NovelEntity> { authorOf(it) == null }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.author }.then(byTitle)
            LibrarySort.ADDED -> compareByDescending { it.addedAt }
            LibrarySort.MOST_CHAPTERS -> compareByDescending { it.totalChapters }
            LibrarySort.MOST_LEFT -> compareByDescending { if (it.categoryId == Shelves.FINISHED) 0 else it.unreadChapters }
        }
    )
}

/** Null when the file did not say who wrote the book. */
fun authorOf(book: NovelEntity): String? =
    book.author.trim().takeUnless { it.isEmpty() || it.equals("Unknown Author", true) || it.equals("Unknown", true) || it == "Local Import" }

fun chaptersText(count: Int): String = if (count == 1) "1 chapter" else "%,d chapters".format(Locale.US, count)

/** The one plain line under a title. */
fun factsLine(book: NovelEntity): String {
    val total = book.totalChapters
    val place = "Chapter %,d of %,d".format(Locale.US, (book.lastReadChapterIndex + 1).coerceAtMost(total.coerceAtLeast(1)), total)
    return when {
        book.isTrackedOnly -> if (book.wasOpened && total > 0) "Needs its file · $place" else "Needs its file"
        total <= 0 -> "No chapters yet"
        book.categoryId == Shelves.FINISHED -> "Finished · ${chaptersText(total)}"
        !book.wasOpened -> "Not started · ${chaptersText(total)}"
        else -> place
    }
}

/** For the list: a book that was never opened only says how long it is. */
fun rowFactsLine(book: NovelEntity): String =
    if (!book.wasOpened && !book.isTrackedOnly && book.totalChapters > 0 && book.categoryId != Shelves.FINISHED) chaptersText(book.totalChapters) else factsLine(book)

/** For the narrow columns of the cover view. */
fun shortFactsLine(book: NovelEntity): String = when {
    book.isTrackedOnly -> "Needs its file"
    book.totalChapters <= 0 -> "No chapters yet"
    book.categoryId == Shelves.FINISHED -> "Finished"
    !book.wasOpened -> chaptersText(book.totalChapters)
    else -> "%,d of %,d".format(Locale.US, book.lastReadChapterIndex + 1, book.totalChapters)
}

fun showsProgress(book: NovelEntity): Boolean =
    book.wasOpened && book.totalChapters > 0 && book.categoryId != Shelves.FINISHED

/** The book to go on with: the last one opened that is not finished or dropped. */
fun continueReading(books: List<NovelEntity>, nsfwIds: Set<String>, hideNsfw: Boolean): NovelEntity? = books
    .filter { it.lastReadAt > 0L && it.totalChapters > 0 && !it.isTrackedOnly }
    .filter { it.categoryId != Shelves.FINISHED && it.categoryId != Shelves.DROPPED }
    .filter { !hideNsfw || it.id !in nsfwIds }
    .maxByOrNull { it.lastReadAt }

fun booksText(count: Int): String = if (count == 1) "1 book" else "%,d books".format(Locale.US, count)
