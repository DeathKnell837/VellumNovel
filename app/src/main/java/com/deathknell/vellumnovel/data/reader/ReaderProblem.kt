package com.deathknell.vellumnovel.data.reader

import com.deathknell.vellumnovel.data.network.BrowserCheckRequiredException
import java.io.IOException
import java.io.InterruptedIOException

/** Why a chapter can't be shown. The screen turns it into plain words and one next step. */
class ReaderProblem(val kind: Kind, val site: String = "", val url: String = "") : Exception(kind.name) {
    enum class Kind {
        BOOK_GONE, NO_CHAPTERS, NEEDS_FILE, OFFLINE, SLOW_SITE, SITE_CHECK, LOCKED, EMPTY, PAGE_GONE, SOURCE_GONE, UNKNOWN
    }

    companion object {
        private val STATUS = Regex("^HTTP (\\d{3})")

        fun of(error: Throwable, site: String, url: String): ReaderProblem = when (error) {
            is ReaderProblem -> error
            is BrowserCheckRequiredException -> ReaderProblem(Kind.SITE_CHECK, error.sourceName.ifBlank { site }, error.targetUrl)
            is InterruptedIOException -> ReaderProblem(Kind.SLOW_SITE, site, url)
            is IOException -> {
                val status = STATUS.find(error.message.orEmpty())?.groupValues?.get(1)?.toInt()
                val kind = when (status) {
                    null -> Kind.OFFLINE
                    401, 402, 403 -> Kind.LOCKED
                    404, 410 -> Kind.PAGE_GONE
                    429, in 500..599 -> Kind.SLOW_SITE
                    else -> Kind.UNKNOWN
                }
                ReaderProblem(kind, site, url)
            }
            else -> ReaderProblem(Kind.UNKNOWN, site, url)
        }
    }
}
