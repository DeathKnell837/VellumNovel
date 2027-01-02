package com.deathknell.vellumnovel.data.reader

import com.deathknell.vellumnovel.data.network.BrowserCheckRequiredException
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.PlainException
import java.io.IOException
import java.io.InterruptedIOException

/** Why a chapter can't be shown. The screen turns it into plain words and one next step. */
class ReaderProblem(
    val kind: Kind, val site: String = "", val url: String = "",
    /** The site's question is about adult works, not about being human. */
    val adultQuestion: Boolean = false
) : Exception(kind.name) {
    enum class Kind {
        BOOK_GONE, NO_CHAPTERS, NEEDS_FILE, OFFLINE, SLOW_SITE, SITE_CHECK, LOCKED, REFUSED, EMPTY, PAGE_GONE, SOURCE_GONE, UNKNOWN
    }

    companion object {
        fun of(error: Throwable, site: String, url: String): ReaderProblem = when (error) {
            is ReaderProblem -> error
            is BrowserCheckRequiredException -> ReaderProblem(Kind.SITE_CHECK, error.sourceName.ifBlank { site }, error.targetUrl, error.adultQuestion)
            is InterruptedIOException -> ReaderProblem(Kind.SLOW_SITE, site, url)
            is IOException -> ReaderProblem(
                when (PlainError.kind(error)) {
                    // Most sites that say no to the app never asked anyone to pay or sign in.
                    PlainError.Kind.REFUSED -> if (PlainError.wantsSignIn(error)) Kind.LOCKED else Kind.REFUSED
                    PlainError.Kind.NOT_FOUND -> Kind.PAGE_GONE
                    PlainError.Kind.SLOW, PlainError.Kind.BUSY, PlainError.Kind.SITE_DOWN -> Kind.SLOW_SITE
                    PlainError.Kind.SITE_GONE -> Kind.SOURCE_GONE
                    PlainError.Kind.SITE_CHANGED -> Kind.EMPTY
                    PlainError.Kind.OFFLINE -> Kind.OFFLINE
                    else -> if (error is PlainException) Kind.UNKNOWN else Kind.OFFLINE
                },
                site, url
            )
            else -> ReaderProblem(Kind.UNKNOWN, site, url)
        }
    }
}
