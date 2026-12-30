package com.deathknell.vellumnovel.data.plugins

import com.deathknell.vellumnovel.data.network.BrowserCheckRequiredException
import com.deathknell.vellumnovel.data.network.OfflineException
import com.deathknell.vellumnovel.data.network.OpenedSites
import com.deathknell.vellumnovel.data.network.PageAsk
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.network.SiteAnswerException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.Buffer
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.SocketAddress
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The app refused a request of a plugin. */
class PluginBlockedException(message: String) : IOException(message)

internal class WebAsk(
    val url: String,
    val method: String = "GET",
    val headers: List<Pair<String, String>> = emptyList(),
    val body: ByteArray? = null,
    /** Give a redirect back instead of following it. */
    val stopAtRedirect: Boolean = false
)

internal class WebAnswer(
    val status: Int,
    val statusText: String,
    val url: String,
    val headers: List<Pair<String, String>>,
    val body: ByteArray,
    val redirected: Boolean
) {
    val contentType: String? get() = headers.firstOrNull { it.first.equals("content-type", true) }?.second
}

/** What is left of what one call of a plugin may use. */
internal class WebBudget(requests: Int, bytes: Long) {
    private var requestsLeft = requests
    private var bytesLeft = bytes

    @Synchronized
    fun takeRequest() {
        if (requestsLeft-- <= 0) throw PluginBlockedException("Too many requests in one go")
    }

    @Synchronized
    fun takeBytes(count: Long) {
        bytesLeft -= count
        if (bytesLeft < 0) throw PluginBlockedException("Too much data in one go")
    }
}

/**
 * The only way out for plugins. It has its own connections and no cookies, files or logins of the app.
 * One object serves all plugins, so that they keep the pace of a site together. What belongs to one
 * plugin, such as its cookies, is in its [PluginWeb].
 */
class PluginNetwork(
    /** Cookies the in-app browser holds for an address. Only ever asked about a plugin's own site. */
    private val browserCookies: (HttpUrl) -> List<Cookie> = { emptyList() },
    private val openedSites: OpenedSites? = null,
    private val rules: AddressRules = PublicAddresses,
    private val minGapMs: Long = 250L,
    internal val limits: WebLimits = WebLimits(),
    lookup: Dns = Dns.SYSTEM
) {
    private val nextSlot = ConcurrentHashMap<String, Long>()
    private val turnedAway = ConcurrentHashMap<String, Long>()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false)
        .followSslRedirects(false)
        // A proxy would look up names itself, out of reach of the rules.
        .proxy(Proxy.NO_PROXY)
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                val found = lookup.lookup(hostname)
                if (found.any { !rules.allowsAddress(it) }) throw PluginBlockedException(NOT_PUBLIC)
                return found
            }
        })
        // OkHttp connects to numbers without asking Dns, so every connection is looked at as it is made.
        .socketFactory(object : SocketFactory() {
            override fun createSocket(): Socket = object : Socket() {
                override fun connect(endpoint: SocketAddress?, timeout: Int) {
                    val there = (endpoint as? InetSocketAddress)?.address
                    if (there == null || !rules.allowsAddress(there)) throw PluginBlockedException(NOT_PUBLIC)
                    super.connect(endpoint, timeout)
                }
            }
            override fun createSocket(host: String?, port: Int) = throw PluginBlockedException(NOT_PUBLIC)
            override fun createSocket(host: String?, port: Int, from: InetAddress?, fromPort: Int) = throw PluginBlockedException(NOT_PUBLIC)
            override fun createSocket(host: InetAddress?, port: Int) = throw PluginBlockedException(NOT_PUBLIC)
            override fun createSocket(host: InetAddress?, port: Int, from: InetAddress?, fromPort: Int) = throw PluginBlockedException(NOT_PUBLIC)
        })
        .addNetworkInterceptor { chain ->
            // A line that just closed has no address. That says nothing about where the link leads.
            val there = chain.connection()?.socket()?.inetAddress ?: throw IOException("The connection closed")
            if (!rules.allowsAddress(there)) throw PluginBlockedException(NOT_PUBLIC)
            chain.proceed(chain.request())
        }
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .callTimeout(limits.requestMs, TimeUnit.MILLISECONDS)
        .build()

    /** For covers and pictures that a plugin names. Same rules, no cookies, redirects are checked too. */
    val pictureClient: OkHttpClient = client.newBuilder()
        .followRedirects(true)
        .followSslRedirects(true)
        .addNetworkInterceptor { chain ->
            if (!rules.allowsUrl(chain.request().url)) throw PluginBlockedException(NOT_PUBLIC)
            chain.proceed(chain.request())
        }
        .build()

    fun mayOpen(url: String): Boolean = url.toHttpUrlOrNull()?.let(rules::allowsUrl) == true

    /** The page of a list or the code of a plugin. Carries no cookies at all. */
    internal suspend fun download(url: String, maxBytes: Long, what: String): WebAnswer {
        val answer = try {
            PluginWeb(null, what, this).fetch(WebAsk(url, headers = listOf("Cache-Control" to "no-cache")), WebBudget(limits.redirects + 1, maxBytes))
        } catch (e: PluginBlockedException) {
            throw PlainException("The app can't open that link. It has to be a public web address, and not a huge file.", cause = e)
        }
        if (answer.status !in 200..299) throw SiteAnswerException(answer.status, url)
        return answer
    }

    internal fun checkAddress(url: HttpUrl) {
        if (!rules.allowsUrl(url)) throw PluginBlockedException(NOT_PUBLIC)
    }

    /** One request, no redirect followed. */
    internal suspend fun send(request: Request, budget: WebBudget): Pair<Response, ByteArray> {
        checkAddress(request.url)
        budget.takeRequest()
        waitForTurn(request.url.host)
        return client.newCall(request).answer { response ->
            if (response.code == 429) {
                val wait = response.header("Retry-After")?.trim()?.toLongOrNull()?.coerceIn(1L, 60L) ?: 5L
                nextSlot[request.url.host] = System.currentTimeMillis() + wait * 1000L
            }
            response to readBody(response, budget)
        }
    }

    private fun readBody(response: Response, budget: WebBudget): ByteArray {
        val source = response.body?.source() ?: return ByteArray(0)
        val all = Buffer()
        // Counted after unpacking, so a small packed answer can't grow without end.
        while (true) {
            val got = source.read(all, 16_384L)
            if (got < 0) break
            budget.takeBytes(got)
            if (all.size > limits.answerBytes) throw PluginBlockedException("The answer is too large")
        }
        return all.readByteArray()
    }

    internal suspend fun waitForTurn(host: String) {
        var wait = 0L
        nextSlot.compute(host) { _, slot ->
            val now = System.currentTimeMillis()
            val mine = maxOf(now, slot ?: 0L)
            wait = mine - now
            mine + minGapMs
        }
        if (wait > 0L) delay(wait)
    }

    internal fun cookiesFromBrowser(url: HttpUrl): List<Cookie> = runCatching { browserCookies(url) }.getOrDefault(emptyList())

    /**
     * The reader opened this site by hand and saw its normal page, and the site still turned the plain
     * request away. Then the app asks from that page, as it does for its own sources.
     */
    internal fun mayAskFromPage(url: HttpUrl): Boolean = openedSites?.isOpen(url) == true

    internal fun asksFromPageNow(url: HttpUrl): Boolean =
        mayAskFromPage(url) && System.currentTimeMillis() - (turnedAway[url.host] ?: 0L) < TURNED_AWAY_MS

    internal suspend fun askFromPage(what: PageAsk, shown: String, name: String, budget: WebBudget): WebAnswer {
        val sites = openedSites ?: throw BrowserCheckRequiredException(shown, name)
        budget.takeRequest()
        waitForTurn(what.url.host)
        turnedAway[what.url.host] = System.currentTimeMillis()
        val answer = sites.ask(what)
        if (answer.humanCheck) {
            sites.closed(what.url)
            turnedAway.remove(what.url.host)
            // Asking the reader to open it again and again would be a circle.
            if (sites.justOpened(what.url)) throw SiteAnswerException(403, shown)
            throw BrowserCheckRequiredException(shown, name)
        }
        if (answer.body.length > limits.answerBytes) throw PluginBlockedException("The answer is too large")
        val body = answer.body.toByteArray()
        budget.takeBytes(body.size.toLong())
        return WebAnswer(answer.code, "", what.url.toString(), listOf("content-type" to "text/html; charset=utf-8"), body, false)
    }

    private suspend fun <T> Call.answer(read: (Response) -> T): T = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { runCatching { cancel() } }
        enqueue(object : Callback {
            override fun onResponse(call: Call, response: Response) {
                val result = runCatching { response.use(read) }
                if (cont.isActive) result.fold(cont::resume, cont::resumeWithException)
            }

            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }
        })
    }

    companion object {
        internal const val NOT_PUBLIC = "The app does not let plugins open this address"
        private const val TURNED_AWAY_MS = 30 * 60_000L

        /** With the app's own cookies and opened sites, which only count for a plugin's own site. */
        fun of(http: ResilientHttpClient) = PluginNetwork(http.okHttpClient.cookieJar::loadForRequest, http.openedSites)
    }
}

data class WebLimits(
    val answerBytes: Long = 8L * 1024 * 1024,
    val callBytes: Long = 40L * 1024 * 1024,
    val callRequests: Int = 80,
    val atOnce: Int = 3,
    val redirects: Int = 8,
    val requestMs: Long = 60_000L,
    val sendBytes: Int = 1024 * 1024
)

/** The way out for one plugin, with the cookies of that plugin. [site] is the one the reader agreed to. */
internal class PluginWeb(private val site: HttpUrl?, private val name: String, private val net: PluginNetwork) {
    private val ownSite = site?.let(OpenedSites::siteOf)
    private val jar = ArrayList<Pair<String, Cookie>>()

    private fun isOwn(url: HttpUrl) = ownSite != null && OpenedSites.siteOf(url) == ownSite

    suspend fun fetch(ask: WebAsk, budget: WebBudget): WebAnswer {
        try {
            return follow(ask, budget)
        } catch (e: PluginBlockedException) {
            throw e
        } catch (e: PlainException) {
            throw e
        } catch (e: IOException) {
            // OkHttp wraps what its name lookup throws.
            generateSequence<Throwable>(e) { it.cause }.take(6).firstOrNull { it is PluginBlockedException }?.let { throw it }
            if (ResilientHttpClient.looksOnline() == false) throw OfflineException(e)
            throw e
        }
    }

    private suspend fun follow(ask: WebAsk, budget: WebBudget): WebAnswer {
        if (ask.url.length > MAX_URL) throw PluginBlockedException("The address is too long")
        if ((ask.body?.size ?: 0) > net.limits.sendBytes) throw PluginBlockedException("Too much to send")
        if (ask.method !in METHODS) throw PluginBlockedException("The app does not send ${ask.method.take(12)}")
        var url = (ask.url.toHttpUrlOrNull() ?: throw PluginBlockedException("Not a web address")).plain()
        var method = ask.method
        var body = ask.body
        var headers = ask.headers.filter { (k, v) -> mayName(k) && v.length <= 8192 }.take(40)
        repeat(net.limits.redirects + 1) { hop ->
            net.checkAddress(url)
            val fromPage = pageAsk(url, method, headers, body)
            if (fromPage != null && net.asksFromPageNow(url)) return net.askFromPage(fromPage, shown(url, method), name, budget)

            val (response, bytes) = net.send(request(url, method, headers, body), budget)
            keep(url, response)
            if (isHumanCheck(response, bytes)) {
                if (!isOwn(url)) throw PluginBlockedException("${url.host} asks for a human check, and it is not the plugin's own site")
                if (fromPage != null && net.mayAskFromPage(url)) return net.askFromPage(fromPage, shown(url, method), name, budget)
                throw BrowserCheckRequiredException(shown(url, method), name)
            }
            val next = response.header("Location")?.takeIf { response.code in REDIRECTS && !ask.stopAtRedirect }?.let { url.resolve(it) }
            if (next == null) {
                return WebAnswer(
                    response.code, response.message, url.toString(),
                    response.headers.filter { (k, _) -> k.lowercase() !in SECRET_ANSWERS }.map { (k, v) -> k to v }, bytes, hop > 0
                )
            }
            if (response.code == 303 || (response.code <= 302 && method == "POST")) {
                if (method != "HEAD") method = "GET"
                body = null
                headers = headers.filter { !it.first.startsWith("content-", true) }
            }
            if (next.host != url.host) headers = headers.filter { !it.first.equals("authorization", true) }
            url = next.plain()
        }
        throw PluginBlockedException("Too many redirects")
    }

    private fun HttpUrl.plain() = newBuilder().username("").password("").fragment(null).build()

    /** The page to open for a human check: the very page that showed it, as another may have none. */
    private fun shown(url: HttpUrl, method: String): String = if (method == "GET") url.toString() else (site ?: url).toString()

    private fun request(url: HttpUrl, method: String, headers: List<Pair<String, String>>, body: ByteArray?): Request {
        val built = Request.Builder().url(url)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
        headers.forEach { (k, v) -> runCatching { built.header(k, v) } }
        // A passed human check only counts for this exact one, so a plugin can't choose another.
        built.header("User-Agent", ResilientHttpClient.effectiveUserAgent())
        cookies(url).takeIf { it.isNotEmpty() }?.let { all -> built.header("Cookie", all.joinToString("; ") { "${it.name}=${it.value}" }) }
        val sends = method != "GET" && method != "HEAD"
        return built.method(method, if (sends) (body ?: ByteArray(0)).toRequestBody(null) else null).build()
    }

    private fun cookies(url: HttpUrl): List<Cookie> {
        val here = OpenedSites.siteOf(url)
        val now = System.currentTimeMillis()
        val mine = synchronized(jar) {
            jar.removeAll { it.second.expiresAt < now }
            jar.filter { (from, cookie) -> from == here && cookie.matches(url) }.map { it.second }
        }
        val browser = if (isOwn(url)) net.cookiesFromBrowser(url) else emptyList()
        return browser + mine.filter { own -> browser.none { it.name == own.name } }
    }

    private fun keep(url: HttpUrl, response: Response) {
        val fresh = Cookie.parseAll(url, response.headers).filter { it.name.length + it.value.length <= 4096 }
        if (fresh.isEmpty()) return
        val from = OpenedSites.siteOf(url)
        synchronized(jar) {
            fresh.forEach { c ->
                jar.removeAll { (site, old) -> site == from && old.name == c.name && old.domain == c.domain && old.path == c.path }
                jar.add(from to c)
            }
            while (jar.size > 100) jar.removeAt(0)
        }
    }

    private fun pageAsk(url: HttpUrl, method: String, headers: List<Pair<String, String>>, body: ByteArray?): PageAsk? {
        if (!isOwn(url)) return null
        val type = headers.firstOrNull { it.first.equals("content-type", true) }?.second.orEmpty()
        val rest = headers.filter { !it.first.equals("content-type", true) }.toMap()
        return when {
            method == "GET" -> PageAsk(url, headers = rest)
            method == "POST" && (body == null || type.startsWith("application/x-www-form-urlencoded", true)) -> {
                val pairs = String(body ?: ByteArray(0)).split('&').filter { it.isNotEmpty() }.map {
                    val key = it.substringBefore('=')
                    decode(key) to decode(it.substringAfter('=', ""))
                }
                // The page can only send a name once.
                if (pairs.distinctBy { it.first }.size == pairs.size) PageAsk(url, pairs.toMap(), rest) else null
            }
            else -> null
        }
    }

    private fun decode(s: String) = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

    private fun isHumanCheck(response: Response, body: ByteArray): Boolean {
        if (response.header("cf-mitigated").equals("challenge", ignoreCase = true)) return true
        if (response.code != 403 && response.code != 503 && response.code != 429) return false
        val head = String(body, 0, minOf(body.size, 16_384), Charsets.ISO_8859_1)
        return CHECK_MARKS.any { head.contains(it, ignoreCase = true) }
    }

    internal companion object {
        private const val MAX_URL = 8192
        private val METHODS = setOf("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE")
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)
        private val CHECK_MARKS = listOf("Just a moment", "challenges.cloudflare.com", "cf-browser-verification", "cf_chl_opt")
        private val SECRET_ANSWERS = setOf("set-cookie", "set-cookie2", "content-encoding", "content-length", "transfer-encoding")
        private val APP_SETS = setOf(
            "cookie", "cookie2", "host", "user-agent", "connection", "keep-alive", "content-length", "transfer-encoding", "te", "trailer",
            "upgrade", "expect", "via", "forwarded", "accept-encoding", "x-real-ip"
        )

        fun mayName(header: String): Boolean {
            val name = header.trim().lowercase()
            return name !in APP_SETS && name.isNotEmpty() && listOf("proxy-", "sec-", "x-forwarded-", "cf-").none(name::startsWith)
        }
    }
}
