package com.deathknell.vellumnovel.data.engine

import android.database.sqlite.SQLiteFullException
import java.io.FileNotFoundException
import java.util.zip.ZipException

/** A book that could not be added. The message is written for the reader and can be shown as it is. */
class BookImportException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    companion object {
        const val LOCKED = "It is locked by the shop it came from, so no other app can open it."
        const val NO_TEXT = "There is no text in it. It may hold only pictures."
        const val DAMAGED = "The file is damaged or did not finish downloading. Download it again."

        fun from(error: Throwable): BookImportException = when {
            error is BookImportException -> error
            error is OutOfMemoryError -> BookImportException("It is too big for this phone.", error)
            error is FileNotFoundException -> BookImportException("The file is not there any more.", error)
            error is SecurityException -> BookImportException("The phone did not let the app open it.", error)
            error is ZipException -> BookImportException(DAMAGED, error)
            error is SQLiteFullException || error.message.orEmpty().contains("ENOSPC") ->
                BookImportException("The phone is out of space.", error)
            else -> BookImportException("Something in the file could not be read.", error)
        }
    }
}
