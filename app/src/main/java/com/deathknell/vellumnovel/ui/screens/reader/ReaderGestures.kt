package com.deathknell.vellumnovel.ui.screens.reader

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope

/** What a touch on the text can mean. */
internal interface TextGestures {
    /** True when holding a finger down should run the text up. */
    val holdRuns: Boolean

    /** True when a second tap may follow, so the first one waits a moment. */
    fun waitsForSecondTap(at: Offset): Boolean

    fun onFinger(down: Boolean)
    fun onTap(at: Offset)
    fun onDoubleTap(at: Offset)
    fun onHoldRun(running: Boolean)
    fun onLongPress(at: Offset)

    /** True when the text was still gliding, so this touch only stops it. */
    fun wasMoving(): Boolean
}

private const val RUN_AFTER_MS = 230L
private const val SECOND_TAP_MS = 230L

private enum class Touch { TAP, MOVE, USED }

/**
 * Tap, double tap and hold on the text, without getting in the way of dragging it. It looks at
 * touches before the list does and takes them only while the text runs by itself.
 */
internal suspend fun PointerInputScope.detectTextGestures(on: TextGestures) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    val wasMoving = on.wasMoving()
    on.onFinger(true)
    try {
        val holdRuns = on.holdRuns
        val wait = if (holdRuns) RUN_AFTER_MS else viewConfiguration.longPressTimeoutMillis
        val touch = withTimeoutOrNull(wait) { followTouch(down) }
        when {
            touch == null && holdRuns -> {
                on.onHoldRun(true)
                try {
                    takeUntilUp(down)
                } finally {
                    on.onHoldRun(false)
                }
            }
            touch == null -> {
                on.onLongPress(down.position)
                takeUntilUp(down)
            }
            touch != Touch.TAP || wasMoving -> Unit
            !on.waitsForSecondTap(down.position) -> on.onTap(down.position)
            else -> {
                val second = withTimeoutOrNull(SECOND_TAP_MS) { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial) }
                when {
                    second == null -> on.onTap(down.position)
                    (second.position - down.position).getDistance() > viewConfiguration.touchSlop * 5 -> Unit
                    else -> {
                        second.consume()
                        on.onDoubleTap(second.position)
                        takeUntilUp(second)
                    }
                }
            }
        }
    } finally {
        on.onFinger(false)
    }
}

/** Waits for the finger to lift or to start dragging. A tap that a button took is not ours. */
private suspend fun AwaitPointerEventScope.followTouch(down: PointerInputChange): Touch {
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        if (event.changes.size > 1) return Touch.MOVE
        val change = event.changes.firstOrNull { it.id == down.id } ?: return Touch.USED
        if (!change.pressed) {
            val after = awaitPointerEvent(PointerEventPass.Final)
            val used = after.changes.firstOrNull { it.id == down.id }?.isConsumed == true
            return if (used) Touch.USED else Touch.TAP
        }
        if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) return Touch.MOVE
    }
}

private suspend fun AwaitPointerEventScope.takeUntilUp(down: PointerInputChange) {
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        event.changes.forEach { it.consume() }
        if (event.changes.none { it.id == down.id && it.pressed }) return
    }
}
