package com.deathknell.vellumnovel.data.plugins

import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * A plugin picks the addresses of its covers. Loaded like the app's own, such an address would carry the
 * reader's logins to wherever it points. So each one is marked behind a "#", which no site ever sees, and
 * marked ones are loaded without any cookie and from the open internet only. The mark is saved with the novel.
 */
object PluginPictures {
    private const val MARK = "vellum-plugin="

    fun marked(url: String, pluginId: String): String =
        if (url.isBlank()) "" else url.substringBefore('#') + "#" + MARK + pluginId

    fun pluginOf(url: HttpUrl): String? = url.fragment?.takeIf { it.startsWith(MARK) }?.removePrefix(MARK)

    /** Hands marked pictures to the plugins' own client and all others to [app]. */
    fun loader(
        app: Call.Factory,
        plugins: PluginManager,
        mediaPlugins: com.deathknell.vellumnovel.data.media.MediaPluginManager? = null
    ): Call.Factory = Call.Factory { request ->
        val id = pluginOf(request.url) ?: return@Factory app.newCall(request)
        val clean = request.newBuilder()
            .header("User-Agent", ResilientHttpClient.effectiveUserAgent())
            .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
            .header("Referer", "${request.url.scheme}://${request.url.host}/")
        if (id.startsWith(com.deathknell.vellumnovel.data.media.InstalledMediaPlugin.PICTURE_PREFIX)) {
            val mp = mediaPlugins?.pluginById(id.removePrefix(com.deathknell.vellumnovel.data.media.InstalledMediaPlugin.PICTURE_PREFIX))
            val own = mp?.site?.toHttpUrlOrNull()?.host == request.url.host
            mp?.pictureHeaders?.forEach { (k, v) -> if (own || k.equals("Referer", ignoreCase = true)) runCatching { clean.header(k, v) } }
            return@Factory plugins.network.pictureClient.newCall(clean.removeHeader("Cookie").build())
        }
        val source = plugins.source(InstalledPlugin.SOURCE_PREFIX + id)
        // Only a plugin's own site gets the headers it asked for, which may hold a key.
        val own = source?.plugin?.site?.toHttpUrlOrNull()?.host == request.url.host
        source?.pictureHeaders?.forEach { (k, v) -> if (own || k.equals("Referer", ignoreCase = true)) runCatching { clean.header(k, v) } }
        plugins.network.pictureClient.newCall(clean.removeHeader("Cookie").build())
    }
}
