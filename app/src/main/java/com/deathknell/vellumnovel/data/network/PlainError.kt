package com.deathknell.vellumnovel.data.network

import java.io.FileNotFoundException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** An error whose message is already written for the reader. */
open class PlainException(message: String, val kind: PlainError.Kind = PlainError.Kind.OTHER, cause: Throwable? = null) :
    IOException(message, cause)

/** The phone has no connection, so nothing is wrong with the site. */
class OfflineException(cause: Throwable? = null) :
    PlainException("You are offline. Check your connection, then try again.", PlainError.Kind.OFFLINE, cause)

/** The site answered, but not with the page. */
class SiteAnswerException(val code: Int, val url: String, val retryAfterSec: Long = 0L) :
    PlainException(PlainError.forCode(code), PlainError.kindOf(code))

/** The site shows its human check. Only the reader can pass it, in the in-app browser. */
class BrowserCheckRequiredException(
    val targetUrl: String,
    val sourceName: String,
    /** The site doesn't ask for a human but if the reader wants to see adult works. Also only the reader's to answer. */
    val adultQuestion: Boolean = false
) : PlainException(
    if (adultQuestion) "$sourceName first asks if you want to see adult works. Open it, answer there, then come back."
    else "$sourceName wants to check you're human. Open it once, then come back.",
    PlainError.Kind.SITE_CHECK
)

/** The page is there, but only for people who pay or sign in. */
class LockedPageException(message: String, cause: Throwable? = null) : PlainException(message, PlainError.Kind.REFUSED, cause)

/** The one place that turns an error into words for the reader. */
object PlainError {
    enum class Kind { SITE_CHECK, OFFLINE, SLOW, BUSY, REFUSED, NOT_FOUND, SITE_DOWN, SITE_GONE, SITE_CHANGED, PHONE_FULL, OTHER }

    /** One or two short sentences: what happened, and what to do next. Never the raw message. */
    fun of(e: Throwable?): String {
        val plain = chain(e).firstOrNull { it is PlainException }
        if (plain != null) return plain.message.orEmpty()
        return when (kind(e)) {
            Kind.OFFLINE -> OfflineException().message.orEmpty()
            Kind.SLOW -> "The site took too long to answer. Try again in a moment."
            Kind.SITE_DOWN -> "The site can't be reached right now. Try again later."
            Kind.SITE_CHANGED -> "The site sent a page the app can't read. Try again later, or open the site to read there."
            Kind.PHONE_FULL -> "Your phone is out of space. Free some up, then try again."
            Kind.NOT_FOUND -> "That file isn't there anymore."
            else -> "Something went wrong. Try again."
        }
    }

    fun kind(e: Throwable?): Kind {
        for (t in chain(e)) {
            when (t) {
                is PlainException -> return t.kind
                is UnknownHostException, is NoRouteToHostException ->
                    return if (ResilientHttpClient.looksOnline() == true) Kind.SITE_DOWN else Kind.OFFLINE
                is SocketTimeoutException, is InterruptedIOException -> return Kind.SLOW
                is ConnectException, is SocketException ->
                    return if (ResilientHttpClient.looksOnline() == false) Kind.OFFLINE else Kind.SITE_DOWN
                is SSLException -> return Kind.SITE_DOWN
                is FileNotFoundException -> return Kind.NOT_FOUND
                is kotlinx.serialization.SerializationException -> return Kind.SITE_CHANGED
            }
            val m = t.message.orEmpty()
            if (m.contains("ENOSPC") || m.contains("No space left", ignoreCase = true) || m.contains("database or disk is full", ignoreCase = true)) {
                return Kind.PHONE_FULL
            }
        }
        return Kind.OTHER
    }

    /** Whose fault something was, so that nobody looks for it in the wrong place. */
    enum class Fault { CONNECTION, SITE, PLUGIN, PHONE }

    fun fault(kind: Kind): Fault = when (kind) {
        Kind.OFFLINE -> Fault.CONNECTION
        Kind.SITE_CHECK, Kind.SLOW, Kind.BUSY, Kind.REFUSED, Kind.NOT_FOUND, Kind.SITE_DOWN, Kind.SITE_GONE -> Fault.SITE
        Kind.SITE_CHANGED, Kind.OTHER -> Fault.PLUGIN
        Kind.PHONE_FULL -> Fault.PHONE
    }

    /** One sentence that says whose fault it was. */
    fun blame(kind: Kind): String = when {
        kind == Kind.SLOW -> "The site was too slow. If all of them are, it is your connection."
        kind == Kind.SITE_CHECK -> "The site wants to check that you are human first."
        else -> when (fault(kind)) {
            Fault.CONNECTION -> "It is your connection, not the site or the plugin."
            Fault.SITE -> "It is the site, not your connection."
            Fault.PLUGIN -> "It is the plugin: it can't read the site. It needs a new version from its maker."
            Fault.PHONE -> "It is your phone, not the site."
        }
    }

    /** The same in two or three words, for a row. */
    fun blameShort(kind: Kind): String = when {
        kind == Kind.SLOW -> "Site too slow"
        kind == Kind.SITE_CHECK -> "Site wants a check"
        else -> when (fault(kind)) {
            Fault.CONNECTION -> "No connection"
            Fault.SITE -> "Site doesn't answer"
            Fault.PLUGIN -> "Plugin is out of date"
            Fault.PHONE -> "Phone is full"
        }
    }

    /** The site check behind [e], also when it is wrapped in another error. */
    fun siteCheck(e: Throwable?): BrowserCheckRequiredException? =
        chain(e).filterIsInstance<BrowserCheckRequiredException>().firstOrNull()

    internal fun kindOf(code: Int): Kind = when (code) {
        404, 410 -> Kind.NOT_FOUND
        429 -> Kind.BUSY
        in 500..599 -> Kind.SITE_DOWN
        else -> Kind.REFUSED
    }

    internal fun forCode(code: Int): String = when (kindOf(code)) {
        Kind.NOT_FOUND -> "This page isn't on the site anymore."
        Kind.BUSY -> "The site asks to slow down. Wait a few minutes, then try again."
        Kind.SITE_DOWN -> "The site has a problem right now. Try again later."
        else -> if (code in SIGN_IN_CODES) "The site wants you to sign in or pay for this page. Open the site to see." else "The site refused the app. The page may still open on the site itself."
    }

    /** The site said in so many words that one has to sign in or pay. A plain no is not that. */
    fun wantsSignIn(e: Throwable?): Boolean = chain(e).any { it is LockedPageException || (it is SiteAnswerException && it.code in SIGN_IN_CODES) }

    private val SIGN_IN_CODES = setOf(401, 402)

    private fun chain(e: Throwable?): List<Throwable> {
        val out = ArrayList<Throwable>(4)
        var t = e
        while (t != null && t !in out && out.size < 8) {
            out.add(t)
            t = t.cause
        }
        return out
    }
}
