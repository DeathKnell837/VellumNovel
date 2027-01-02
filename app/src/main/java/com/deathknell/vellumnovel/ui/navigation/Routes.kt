package com.deathknell.vellumnovel.ui.navigation

import android.net.Uri

/** Every place in the app. Main tabs first, then the pages More opens. */
object Routes {
    const val LIBRARY = "library"
    const val DISCOVER = "discover"
    const val RECENT = "recent"
    const val MORE = "more"
    const val COMICS = "comics"
    const val WATCH = "watch"

    const val MEDIA_ITEM = "media/item/{key}"
    const val MEDIA_DOWNLOADS = "media/downloads/{section}"
    const val MEDIA_READ = "media/read/{key}/{part}"
    const val MEDIA_SITE = "media/site?name={name}&url={url}&source={source}"
    /** From before all sources moved to one page. Kept so that an app left open during an update finds its way back. */
    const val OLD_MEDIA_SOURCES = "more/media-sources"
    const val OLD_MEDIA_PLUGIN_LIST = "more/media-sources/list/{listId}"

    const val DETAIL = "detail/{novelId}"
    const val READER = "reader/{novelId}/{chapterIndex}"

    const val APPEARANCE = "more/appearance"
    const val READING = "more/reading"
    const val CONTENT = "more/content"
    const val CONTENT_REVIEW = "more/content/review"
    const val NSFW_KINDS = "more/content/categories"
    const val TASTE = "more/taste"
    const val ALREADY_READ = "more/taste/already-read"
    const val SOURCES = "more/sources"
    const val PLUGIN_LIST = "more/sources/list/{listId}"
    const val ADD_PLUGINS = "more/sources/list/{listId}/many"
    const val MY_PLUGINS = "more/sources/plugins"
    const val SOURCES_OF = "more/sources/of/{section}"
    const val MEDIA_PLUGIN_LIST = "more/sources/of/{section}/list/{listId}"
    const val MY_MEDIA_PLUGINS = "more/sources/of/{section}/plugins"
    const val UPDATE_CHECKS = "more/updates"
    const val BACKUP = "more/backup"
    const val FIND_SOURCES = "more/find-sources"
    const val STORAGE = "more/storage"
    const val CLEANUP = "more/cleanup"
    const val TEXT_FIXES = "more/text-fixes"
    const val STATS = "more/stats"
    const val HELP = "more/help"
    const val ABOUT = "more/about"

    fun mediaDownloads(section: String) = "media/downloads/$section"
    fun mediaItem(key: String) = "media/item/${Uri.encode(key)}"
    fun mediaRead(key: String, part: Int) = "media/read/${Uri.encode(key)}/$part"
    fun mediaSite(name: String, url: String, source: String = "") = "media/site?name=${Uri.encode(name)}&url=${Uri.encode(url)}&source=${Uri.encode(source)}"
    fun sources(section: String) = "more/sources/of/$section"
    fun mediaPluginList(section: String, listId: String) = "more/sources/of/$section/list/${Uri.encode(listId)}"
    fun myMediaPlugins(section: String) = "more/sources/of/$section/plugins"
    fun detail(novelId: String) = "detail/${Uri.encode(novelId)}"
    fun pluginList(listId: String) = "more/sources/list/${Uri.encode(listId)}"
    fun addPlugins(listId: String) = "more/sources/list/${Uri.encode(listId)}/many"
    fun reader(novelId: String, chapterIndex: Int) = "reader/${Uri.encode(novelId)}/$chapterIndex"
}
