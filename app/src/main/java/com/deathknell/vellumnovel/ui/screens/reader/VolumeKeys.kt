package com.deathknell.vellumnovel.ui.screens.reader

import android.view.KeyEvent

/**
 * Hands the volume keys to the reader while it wants them. MainActivity asks here first, so it
 * doesn't matter which part of the screen has the focus. Sheets are windows of their own, so with
 * one open the keys change the volume as usual.
 */
object VolumeKeys {
    /** Gets true for volume up and says whether it used the key. */
    private var listener: ((up: Boolean, repeated: Boolean) -> Boolean)? = null
    private var holding = 0

    fun listen(onKey: (up: Boolean, repeated: Boolean) -> Boolean): () -> Unit {
        listener = onKey
        return { if (listener === onKey) listener = null }
    }

    fun handle(event: KeyEvent): Boolean = handle(event.keyCode, event.action, event.repeatCount)

    internal fun handle(keyCode: Int, action: Int, repeatCount: Int): Boolean {
        if (keyCode != KeyEvent.KEYCODE_VOLUME_UP && keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        if (action == KeyEvent.ACTION_DOWN) {
            val used = listener?.invoke(keyCode == KeyEvent.KEYCODE_VOLUME_UP, repeatCount > 0) == true
            holding = if (used) keyCode else 0
            return used
        }
        // The matching release goes the same way, or Android would beep.
        return (holding == keyCode).also { if (it) holding = 0 }
    }
}
