package com.deathknell.vellumnovel.data.reader

import android.content.Context
import android.content.SharedPreferences

/**
 * Small things only the reader needs, kept on the phone: the exact letter each book was left at,
 * the screen brightness and whether the status line shows. The paragraph is in the library too, so
 * losing this file costs a few lines of scrolling at most.
 */
class ReaderMemory(context: Context) {
    private val store: SharedPreferences = context.applicationContext.getSharedPreferences("reader_memory", Context.MODE_PRIVATE)

    fun saveSpot(novelId: String, spot: Spot, now: Long = System.currentTimeMillis()) {
        store.edit().putString(SPOT + novelId, "${spot.chapter}|${spot.paragraph}|${spot.char}|$now").apply()
    }

    fun spot(novelId: String): Pair<Spot, Long>? {
        val n = store.getString(SPOT + novelId, null)?.split('|')?.mapNotNull { it.toLongOrNull() } ?: return null
        if (n.size != 4) return null
        return Spot(n[0].toInt(), n[1].toInt(), n[2].toInt()) to n[3]
    }

    /** Null means the phone's own brightness. Below zero the page is dimmed further than the phone can. */
    var brightness: Float?
        get() = if (store.contains(LIGHT)) store.getFloat(LIGHT, 0.5f) else null
        set(value) {
            store.edit().apply { if (value == null) remove(LIGHT) else putFloat(LIGHT, value) }.apply()
        }

    var statusLine: Boolean
        get() = store.getBoolean(STATUS, false)
        set(value) {
            store.edit().putBoolean(STATUS, value).apply()
        }

    var gesturesShown: Boolean
        get() = store.getBoolean(GESTURES, false)
        set(value) {
            store.edit().putBoolean(GESTURES, value).apply()
        }

    private companion object {
        const val SPOT = "spot:"
        const val LIGHT = "brightness"
        const val STATUS = "status_line"
        const val GESTURES = "gestures_shown"
    }
}
