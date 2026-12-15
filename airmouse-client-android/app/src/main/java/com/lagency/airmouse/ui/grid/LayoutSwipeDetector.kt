package com.lagency.airmouse.ui.grid

import android.content.Context
import android.view.MotionEvent
import kotlin.math.abs

/**
 * Recognises "switch layout" swipes without interfering with normal use:
 *
 *  - two fingers, both outside any touchpad, moving sideways together, or
 *  - three fingers anywhere (including on the touchpad), moving sideways together.
 *
 * Direction is +1 for a swipe to the left (next layout) and -1 for a swipe to the right (previous).
 * The detector only watches; once a swipe fires the owner must cancel the children and swallow the rest of the touch.
 */
class LayoutSwipeDetector(
    context: Context,
    private val isOnPad: (x: Float, y: Float) -> Boolean,
    private val onSwipe: (direction: Int) -> Unit
) {
    enum class Result { NONE, START, SWALLOW }

    private val density = context.resources.displayMetrics.density
    private val threshold = 72f * density
    private val slop = 8f * density
    private var armedFingers = 0
    private var startX = 0f
    private var startY = 0f
    private var travelX = 0f
    private var travelY = 0f
    private var swallowing = false

    /** Enough fingers are down in the right places for a swipe to start (it has not necessarily started moving). */
    val isArmed: Boolean get() = armedFingers > 0

    /** Armed and the fingers have already travelled sideways: very likely a swipe in progress. */
    val isSidewaysCandidate: Boolean get() = armedFingers > 0 && abs(travelX) > slop && abs(travelX) > abs(travelY)

    fun onTouch(ev: MotionEvent): Result {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> reset()

            MotionEvent.ACTION_POINTER_DOWN -> if (!swallowing) arm(ev)

            MotionEvent.ACTION_POINTER_UP -> if (!swallowing && ev.pointerCount - 1 < armedFingers) armedFingers = 0

            MotionEvent.ACTION_MOVE -> if (!swallowing && armedFingers > 0 && ev.pointerCount >= armedFingers) {
                val dx = centerX(ev, armedFingers) - startX
                val dy = centerY(ev, armedFingers) - startY
                travelX = dx
                travelY = dy
                if (abs(dx) > threshold && abs(dx) > abs(dy) * 1.8f) {
                    swallowing = true
                    armedFingers = 0
                    onSwipe(if (dx < 0) 1 else -1)
                    return Result.START
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val was = swallowing
                reset()
                return if (was) Result.SWALLOW else Result.NONE
            }
        }
        return if (swallowing) Result.SWALLOW else Result.NONE
    }

    private fun arm(ev: MotionEvent) {
        val count = ev.pointerCount
        armedFingers = when {
            count >= 3 -> 3
            count == 2 && !isOnPad(ev.getX(0), ev.getY(0)) && !isOnPad(ev.getX(1), ev.getY(1)) -> 2
            else -> 0
        }
        if (armedFingers > 0) {
            startX = centerX(ev, armedFingers)
            startY = centerY(ev, armedFingers)
            travelX = 0f
            travelY = 0f
        }
    }

    private fun reset() {
        armedFingers = 0
        travelX = 0f
        travelY = 0f
        swallowing = false
    }

    private fun centerX(ev: MotionEvent, n: Int): Float {
        var s = 0f
        for (i in 0 until n) s += ev.getX(i)
        return s / n
    }

    private fun centerY(ev: MotionEvent, n: Int): Float {
        var s = 0f
        for (i in 0 until n) s += ev.getY(i)
        return s / n
    }
}
