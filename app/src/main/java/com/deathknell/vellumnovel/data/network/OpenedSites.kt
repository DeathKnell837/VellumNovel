package com.deathknell.vellumnovel.data.network

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/** What the app wants from a site, in a form a web page can ask for too. */
class PageAsk(val url: HttpUrl, val form: Map<String, String>? = null, val headers: Map<String, String> = emptyMap())

/** The site's answer. [humanCheck] means it showed its check instead. */
class PageAnswer(val code: Int, val body: String, val humanCheck: Boolean = false, val retryAfterSec: Long = 0L)

/**
 * Reads a site through the app's own web page, for sites that let a web page in and turn the app's plain
 * requests away. It only does so after the reader opened that site by hand and saw its normal page.
 */
interface OpenedSites {
    fun isOpen(url: HttpUrl): Boolean

    /** The in-app page showed the normal site at [url]. */
    fun opened(url: HttpUrl)

    /** Opened a moment ago. When the site still turns the app away then, opening it once more won't help. */
    fun justOpened(url: HttpUrl): Boolean = false

    /** The site wants its check again, so the reader has to open it again. */
    fun closed(url: HttpUrl)

    suspend fun ask(what: PageAsk): PageAnswer

    companion object {
        /** scribblehub.com for www.scribblehub.com. Sites on a shared host such as wordpress.com count one by one. */
        fun siteOf(url: HttpUrl): String {
            val host = url.host
            // The public list of shared hosts leaves out some blog hosts, and one blog must not speak for all.
            if (SHARED_HOSTS.any { host.endsWith(".$it") }) return host.removePrefix("www.")
            return url.topPrivateDomain() ?: host
        }

        private val SHARED_HOSTS = listOf(
            "wordpress.com", "blogspot.com", "tumblr.com", "github.io", "gitlab.io", "neocities.org", "substack.com", "ghost.io",
            "wixsite.com", "weebly.com", "livejournal.com", "dreamwidth.org", "netlify.app", "vercel.app", "pages.dev", "web.app"
        )

        /**
         * True on the human check's page. The check itself is the reader's to pass, so this only looks.
         */
        const val IS_CHECK_JS = "(!!window._cf_chl_opt || !!document.querySelector('#challenge-form, #challenge-running, #cf-challenge-running') || " +
            "/^just a moment/i.test(document.title))"
    }
}

/**
 * [OpenedSites] with Android's web page. The page is a plain one: its own name, its own cookies. When a
 * site answers with its human check the page is dropped at once, nothing on it runs, and the reader is asked.
 */
class WebPageSites(private val context: Context) : OpenedSites {
    private val prefs by lazy { context.getSharedPreferences("opened_sites", Context.MODE_PRIVATE) }
    private val open: MutableSet<String> by lazy {
        Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>()).apply { addAll(prefs.getStringSet(KEY, emptySet()).orEmpty()) }
    }
    private val pages = ConcurrentHashMap<String, SitePage>()
    private val openedAt = ConcurrentHashMap<String, Long>()

    override fun isOpen(url: HttpUrl) = OpenedSites.siteOf(url) in open

    override fun justOpened(url: HttpUrl) = System.currentTimeMillis() - (openedAt[OpenedSites.siteOf(url)] ?: 0L) < 60_000L

    override fun opened(url: HttpUrl) {
        openedAt[OpenedSites.siteOf(url)] = System.currentTimeMillis()
        if (open.add(OpenedSites.siteOf(url))) save()
    }

    override fun closed(url: HttpUrl) {
        if (open.remove(OpenedSites.siteOf(url))) save()
    }

    private fun save() = prefs.edit().putStringSet(KEY, open.toSet()).apply()

    override suspend fun ask(what: PageAsk): PageAnswer {
        val page = pages.getOrPut(what.url.host) { SitePage(context, what.url.newBuilder().encodedPath("/").query(null).fragment(null).build()) }
        return page.ask(what)
    }

    private companion object {
        const val KEY = "open"
    }
}

/** One unseen web page that stands on the front page of a site and asks the site for other pages from there. */
@SuppressLint("SetJavaScriptEnabled")
private class SitePage(private val context: Context, private val front: HttpUrl) {
    private val turn = Mutex()
    private val main = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    /** Where the site's front page really is: phones are often sent to another address. */
    private var at: HttpUrl = front
    private val wanted: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())
    private var next = 0
    private val drop = Runnable { close() }

    private class Stopped(val answer: PageAnswer) : Exception()

    suspend fun ask(what: PageAsk): PageAnswer = turn.withLock {
        withContext(Dispatchers.Main.immediate) {
            main.removeCallbacks(drop)
            try {
                withTimeout(TIME_LIMIT_MS) { fetch(web ?: load(), what) }
            } catch (stopped: Stopped) {
                close()
                stopped.answer
            } catch (slow: TimeoutCancellationException) {
                close()
                throw java.net.SocketTimeoutException("web page")
            } finally {
                main.postDelayed(drop, KEEP_MS)
            }
        }
    }

    private suspend fun load(): WebView {
        val done = CompletableDeferred<Unit>()
        val view = WebView(context)
        web = view
        view.settings.javaScriptEnabled = true
        view.settings.domStorageEnabled = true
        view.settings.allowFileAccess = false
        view.settings.allowContentAccess = false
        CookieManager.getInstance().setAcceptCookie(true)
        view.webViewClient = object : WebViewClient() {
            // Only the page itself and what the app asks for. No pictures, ads or scripts.
            override fun shouldInterceptRequest(v: WebView?, request: WebResourceRequest): WebResourceResponse? =
                if (request.isForMainFrame || request.url.toString() in wanted) null
                else WebResourceResponse("text/plain", "utf-8", 403, "Not needed", emptyMap(), ByteArrayInputStream(ByteArray(0)))

            override fun shouldOverrideUrlLoading(v: WebView?, request: WebResourceRequest): Boolean {
                val to = request.url.toString().toHttpUrlOrNull()
                return to == null || OpenedSites.siteOf(to) != OpenedSites.siteOf(front)
            }

            override fun onReceivedHttpError(v: WebView?, request: WebResourceRequest, response: WebResourceResponse) {
                if (!request.isForMainFrame) return
                val headers = response.responseHeaders.orEmpty().mapKeys { it.key.lowercase() }
                if (headers["cf-mitigated"].equals("challenge", ignoreCase = true)) {
                    v?.stopLoading()
                    done.completeExceptionally(Stopped(PageAnswer(response.statusCode, "", humanCheck = true)))
                } else if (response.statusCode == 429 || response.statusCode >= 500) {
                    done.completeExceptionally(Stopped(PageAnswer(response.statusCode, "", retryAfterSec = headers["retry-after"]?.toLongOrNull() ?: 0L)))
                }
            }

            override fun onReceivedError(v: WebView?, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) done.completeExceptionally(IOException("web page ${error.errorCode}"))
            }

            override fun onPageFinished(v: WebView?, url: String?) {
                url?.toHttpUrlOrNull()?.let { at = it }
                done.complete(Unit)
            }

            override fun onRenderProcessGone(v: WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean {
                done.completeExceptionally(IOException("web page gone"))
                close()
                return true
            }
        }
        view.loadUrl(front.toString())
        try {
            done.await()
        } catch (e: IOException) {
            close()
            throw e
        }
        if (view.run(OpenedSites.IS_CHECK_JS) == "true") throw Stopped(PageAnswer(403, "", humanCheck = true))
        return view
    }

    private suspend fun fetch(view: WebView, what: PageAsk): PageAnswer {
        // A page may only read answers from its own address, so the request goes where the site sent the phone.
        val url = if (what.url.host == front.host) what.url.newBuilder().scheme(at.scheme).host(at.host).build() else what.url
        val address = url.toString()
        val slot = "v${next++}"
        val options = buildString {
            append("{credentials:'include',")
            what.headers.entries.firstOrNull { it.key.equals("Referer", true) }?.value?.toHttpUrlOrNull()
                ?.newBuilder()?.host(at.host)?.build()?.let { append("referrer:${text(it.toString())},") }
            val plain = what.headers.filterKeys { it.lowercase() !in PAGE_SETS_ITSELF }.toMutableMap()
            if (what.form != null) {
                val body = what.form.entries.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }
                append("method:'POST',body:${text(body)},")
                plain["Content-Type"] = "application/x-www-form-urlencoded; charset=UTF-8"
            }
            append("headers:{${plain.entries.joinToString(",") { (k, v) -> "${text(k)}:${text(v)}" }}}}")
        }
        wanted.add(address)
        try {
            view.run(
                "(function(){var w=window.__app=window.__app||{};fetch(${text(address)},$options).then(function(r){return r.text().then(function(t){" +
                    "w.$slot={s:r.status,c:r.headers.get('cf-mitigated')||'',a:r.headers.get('retry-after')||'',t:t}})})" +
                    ".catch(function(e){w.$slot={e:String(e)}})})()"
            )
            var wait = 40L
            while (true) {
                delay(wait)
                if (wait < 250L) wait += 30L
                val head = view.run("(function(){var a=(window.__app||{}).$slot;return a?{s:a.s,c:a.c,a:a.a,e:a.e,n:a.t?a.t.length:0}:null})()")
                val o = runCatching { Json.parseToJsonElement(head) as? JsonObject }.getOrNull() ?: continue
                if (o.str("e").isNotEmpty()) throw IOException("web page: no answer")
                val code = o.int("s")
                if (o.str("c").equals("challenge", ignoreCase = true)) throw Stopped(PageAnswer(code, "", humanCheck = true))
                val length = o.int("n")
                val body = StringBuilder(length)
                // In pieces: a long chapter list is several megabytes.
                while (body.length < length) {
                    val piece = view.run("window.__app.$slot.t.substring(${body.length},${minOf(length, body.length + PIECE)})")
                    val s = (Json.parseToJsonElement(piece) as? JsonPrimitive)?.contentOrNull.orEmpty()
                    if (s.isEmpty()) throw IOException("web page: cut short")
                    body.append(s)
                }
                return PageAnswer(code, body.toString(), retryAfterSec = o.str("a").toLongOrNull() ?: 0L)
            }
        } finally {
            wanted.remove(address)
            if (web === view) view.evaluateJavascript("if(window.__app)delete window.__app.$slot", null)
        }
    }

    private suspend fun WebView.run(js: String): String = suspendCancellableCoroutine { cont ->
        evaluateJavascript(js) { if (cont.isActive) cont.resume(it ?: "null") }
    }

    private fun close() {
        main.removeCallbacks(drop)
        web?.let {
            it.stopLoading()
            it.destroy()
        }
        web = null
        at = front
    }

    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonObject.int(key: String) = (this[key] as? JsonPrimitive)?.intOrNull ?: 0
    private fun text(s: String) = JsonPrimitive(s).toString().replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
    private fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")

    private companion object {
        const val TIME_LIMIT_MS = 45_000L
        /** A web page takes a lot of memory, so it goes soon after the last request. */
        const val KEEP_MS = 45_000L
        const val PIECE = 400_000
        val PAGE_SETS_ITSELF = setOf("referer", "origin", "user-agent", "cookie", "host", "accept-encoding", "connection", "content-length")
    }
}
