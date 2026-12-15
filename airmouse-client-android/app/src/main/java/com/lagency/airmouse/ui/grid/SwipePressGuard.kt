package com.lagency.airmouse.ui.grid

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View

/**
 * Keeps a layout swipe from pressing the widgets under the fingers.
 *
 * A two-finger swipe usually starts with a finger landing on a button. Normally the button would be pressed at
 * that very moment, and cancelling the touch afterwards only turns the press into a click. So the *press* of a
 * button (a finger landing on it) is held back for a very short time; the touch events are buffered and replayed
 * in order once it is clear that this is not a swipe:
 *
 *  - the swipe starts: the buffered events are thrown away, the button never sees the touch;
 *  - a finger lifts (a quick tap) or the touch is not moving sideways any more: the events are replayed;
 *  - the fingers are down in a swipe layout (two outside the touchpad, or three) but have not moved yet: a few
 *    more milliseconds are given, so a chord of two buttons pressed together still goes through.
 *
 * The delay only applies to buttons and only while "swipe to switch layouts" is on; touchpad, keyboard and gyro
 * widgets are not delayed (the keyboard and gyro widgets act when the finger lifts anyway).
 */
internal class SwipePressGuard(
    private val host: View,
    private val swipe: LayoutSwipeDetector,
    private val isButtonAt: (x: Float, y: Float) -> Boolean
) {
    private companion object {
        const val HOLD_MS = 32L        // normal wait for a second finger
        const val ARMED_HOLD_MS = 90L  // wait once a swipe-capable set of fingers is down
        const val EXTEND_MS = 50L      // re-check interval while the fingers move sideways
        const val MAX_HOLD_MS = 900L   // never hold a touch longer than this
    }

    private val held = ArrayList<MotionEvent>()
    private var holding = false
    private var started = 0L
    private var deadline = 0L
    private var wasArmed = false
    private var deliver: ((MotionEvent) -> Boolean)? = null

    private val check = object : Runnable {
        override fun run() {
            if (!holding) return
            val now = SystemClock.uptimeMillis()
            if (now < deadline) {
                host.postDelayed(this, deadline - now)
            } else if (swipe.isSidewaysCandidate && now - started < MAX_HOLD_MS) {
                deadline = now + EXTEND_MS
                host.postDelayed(this, EXTEND_MS)
            } else {
                flush()
            }
        }
    }

    /** Feed every touch event that was not taken by the swipe detector. Returns what dispatchTouchEvent returns. */
    fun handle(ev: MotionEvent, deliver: (MotionEvent) -> Boolean): Boolean {
        this.deliver = deliver
        val action = ev.actionMasked

        if (holding) {
            if (action == MotionEvent.ACTION_CANCEL) {
                discard()
                return deliver(ev)
            }
            held += MotionEvent.obtain(ev)
            if (!wasArmed && swipe.isArmed) {
                wasArmed = true
                deadline = maxOf(deadline, SystemClock.uptimeMillis() + ARMED_HOLD_MS)
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) flush()
            return true
        }

        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            val i = ev.actionIndex
            if (isButtonAt(ev.getX(i), ev.getY(i))) {
                begin(ev)
                return true
            }
        }
        return deliver(ev)
    }

    /** Throw the held touch away (a swipe took over, or the mode changed). Safe to call at any time. */
    fun discard() {
        host.removeCallbacks(check)
        holding = false
        held.forEach { it.recycle() }
        held.clear()
    }

    private fun begin(ev: MotionEvent) {
        val now = SystemClock.uptimeMillis()
        holding = true
        started = now
        wasArmed = swipe.isArmed
        deadline = now + if (wasArmed) ARMED_HOLD_MS else HOLD_MS
        held += MotionEvent.obtain(ev)
        host.postDelayed(check, deadline - now)
    }

    private fun flush() {
        host.removeCallbacks(check)
        holding = false
        val events = ArrayList(held)
        held.clear()
        val target = deliver
        for (e in events) {
            target?.invoke(e)
            e.recycle()
        }
    }
}
