package com.deathknell.vellumnovel.data.media

import kotlinx.serialization.Serializable

/** The four kinds the Media tab shows, in the order of its tabs. */
enum class MediaKind(val key: String, val label: String, val isVideo: Boolean) {
    MANGA("manga", "Manga", false),
    MANHWA("manhwa", "Manhwa", false),
    ANIME("anime", "Anime", true),
    MOVIE("movie", "Movies", true);

    val section: MediaSection get() = if (isVideo) MediaSection.WATCH else MediaSection.COMICS

    companion object {
        fun of(key: String): MediaKind? = entries.firstOrNull { it.key == key }
    }
}

/** Manga and manhwa are read the same way, anime and films are watched the same way, so each pair is one section. */
enum class MediaSection(val label: String, val kinds: List<MediaKind>, val isVideo: Boolean) {
    COMICS("Comics", listOf(MediaKind.MANGA, MediaKind.MANHWA), false),
    WATCH("Watch", listOf(MediaKind.ANIME, MediaKind.MOVIE), true)
}

/**
 * One source as a repo file lists it. A repo is only data: [type] picks one of the readers built into
 * the app, so a link can never bring new code.
 *  - site: the service's own pages, opened in the app's browser. Nothing is copied.
 *  - archive: Internet Archive items whose licence is public domain or Creative Commons.
 *  - peppercarrot: the Pepper&Carrot webcomic (CC BY 4.0).
 *  - youtube: an official channel, played in YouTube's own embedded player.
 *  - commons: Wikimedia Commons films in one category, with the licence Commons checked.
 */
@Serializable
data class MediaSourceInfo(
    val id: String,
    val name: String,
    val kind: String,
    val type: String,
    val url: String,
    val note: String = "",
    val licence: String = "",
    val lang: String = "en",
    /** For archive: the search, the licence limit is always added. */
    val query: String = "",
    /** For youtube: the channel id (UC...). */
    val channelId: String = "",
    /** For site: a search page with {q} where the words go. */
    val searchUrl: String = "",
    val onByDefault: Boolean = true,
    /** Rated for grown-ups. Shown only once 18+ is switched on in Media sources. */
    val mature: Boolean = false
) {
    val mediaKind: MediaKind? get() = MediaKind.of(kind)
    val opensSiteOnly: Boolean get() = type == TYPE_SITE

    companion object {
        const val TYPE_SITE = "site"
        const val TYPE_ARCHIVE = "archive"
        const val TYPE_PEPPER = "peppercarrot"
        const val TYPE_YOUTUBE = "youtube"
        const val TYPE_COMMONS = "commons"
        const val TYPE_PLUGIN = "plugin"
        val TYPES = setOf(TYPE_SITE, TYPE_ARCHIVE, TYPE_PEPPER, TYPE_YOUTUBE, TYPE_COMMONS)
    }
}

@Serializable
data class MediaRepoFile(
    val name: String,
    val version: Int = 1,
    val about: String = "",
    val sources: List<MediaSourceInfo> = emptyList()
)

/** A repo added by link, with its last good copy so it works offline. */
@Serializable
data class AddedMediaRepo(val url: String, val name: String, val sources: List<MediaSourceInfo>, val checkedAt: Long)

/** A series, a film or a comic. */
@Serializable
data class MediaItem(
    val sourceId: String,
    val id: String,
    val title: String,
    val kind: String,
    val cover: String = "",
    val summary: String = "",
    val licence: String = "",
    val year: String = "",
    val pageUrl: String = ""
) {
    val key: String get() = "$sourceId|$id"
}

/** A chapter or an episode. */
@Serializable
data class MediaPart(val id: String, val title: String, val index: Int, val detail: String = "")

@Serializable
data class Subtitle(val url: String, val label: String, val lang: String = "")

/** What opening a part gives. */
sealed interface Playable {
    /** [downloadable] is the source's word that a copy may be kept. */
    data class Pages(val urls: List<String>, val downloadable: Boolean = false) : Playable
    data class Video(
        val url: String,
        val subtitles: List<Subtitle> = emptyList(),
        val downloadable: Boolean = false,
        val fileName: String = "",
        val headers: Map<String, String> = emptyMap()
    ) : Playable
    data class YouTube(val videoId: String) : Playable
    data class Web(val url: String) : Playable
}

/** Where someone stopped. One per item. */
@Serializable
data class MediaProgress(
    val item: MediaItem,
    val partId: String,
    val partTitle: String,
    val partIndex: Int,
    /** Page for pictures, milliseconds for video. */
    val position: Long = 0,
    val length: Long = 0,
    val updatedAt: Long = 0
) {
    val fraction: Float get() = if (length > 0) (position.toFloat() / length).coerceIn(0f, 1f) else 0f
}

/** Tracks seen chapters/episodes and how many new ones are waiting on a saved title. */
@Serializable
data class MediaUpdateMark(
    val seenPartIds: Set<String> = emptySet(),
    val newCount: Int = 0,
    val totalParts: Int = 0,
    val checkedAt: Long = 0L
)

enum class StripMode { STRIP, PAGES }

@Serializable
data class MediaSettings(
    /** Sources switched against their default: id to on. */
    val switched: Map<String, Boolean> = emptyMap(),
    val repos: List<AddedMediaRepo> = emptyList(),
    val youtubeKey: String = "",
    val stripMode: String = StripMode.STRIP.name,
    val rightToLeft: Boolean = false,
    val keepScreenOn: Boolean = true,
    /** Null follows the phone's brightness. Negative values dim below zero with a dark overlay. */
    val comicBrightness: Float? = null,
    /** 18+ titles. Off until someone says they are 18 or older. */
    val showMature: Boolean = false,
    /** Chapter and episode lists start with the newest. */
    val newestFirst: Boolean = false,
    /** The last page seen on each site source, so it can open there again. */
    val siteLast: Map<String, String> = emptyMap()
)

@Serializable
data class MediaState(
    val settings: MediaSettings = MediaSettings(),
    val saved: List<MediaItem> = emptyList(),
    val progress: List<MediaProgress> = emptyList(),
    /** Files kept on the phone: item key + part id to file path. */
    val downloads: Map<String, String> = emptyMap(),
    /** New chapter/episode marks for saved items, keyed by [MediaItem.key]. */
    val updates: Map<String, MediaUpdateMark> = emptyMap(),
    /** Chapters and episodes read or watched to the end: item key to part ids. */
    val finished: Map<String, Set<String>> = emptyMap()
)
