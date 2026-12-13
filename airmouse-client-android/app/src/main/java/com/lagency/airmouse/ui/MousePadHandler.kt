package com.lagency.airmouse.ui

import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.lagency.airmouse.data.SettingsManager
import com.lagency.airmouse.models.ControlElement
import com.lagency.airmouse.network.InputSink
import com.lagency.airmouse.network.MotionClock
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Touchpad gestures.
 *
 *  one finger        move; tap = left click; press & hold = drag
 *  second finger     tap = right click; while the first finger is moving = left click (assist)
 *  two fingers       vertical + horizontal scroll (soft axis lock), or pinch zoom when the fingers clearly
 *                    spread/close instead of travelling together (scroll wins when it is unclear)
 *
 * Motion is event driven: every touch sample (including the batched history of a MotionEvent) is forwarded
 * with its own timestamp, the host re-times it. Fractional pixels are preserved, scroll is continuous.
 */
class MousePadHandler(
    private val sink: () -> InputSink?,
    private val settings: SettingsManager
) {
    private enum class Mode { NONE, MOVE, DRAG, TWO_UNDECIDED, SCROLL, PINCH }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var view: View? = null
    private var mode = Mode.NONE

    // one-finger state
    private var activePointerId = -1
    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var lastSampleTime = 0L
    private var smoothedSpeed = 0f
    private var tapDownTime = 0L
    private var movedEnough = false
    private var primaryWasMoving = false
    private var dragPressed = false

    // two-finger state
    private var twoStartTime = 0L
    private var twoStartCx = 0f
    private var twoStartCy = 0f
    private var twoStartDist = 0f
    private var lastCx = 0f
    private var lastCy = 0f
    private var lastDist = 0f
    private var assistClick = false
    private var zoomActive = false

    // per gesture settings (read once on ACTION_DOWN)
    private var slopPx = 0f
    private var haptics = true
    private var accelStrength = 0f
    private var scrollSign = 1f

    private companion object {
        const val TAP_MAX_MS = 180L
        const val HOLD_TO_DRAG_MS = 250L
        const val BASE_SCROLL_FACTOR = 1.5f
        const val PINCH_UNITS_PER_PX = 8.0f   // quarter screen pixels of finger spread per phone pixel (= 2 px, laptop-like reach)
        const val PINCH_DOMINANCE = 1.6f      // spread must beat the travel of the finger centre by this factor
        const val PINCH_MIN_SLOPS = 1.5f      // ... and be at least this many touch slops
        const val SCROLL_START_FACTOR = 1.0f  // centre travel (in touch slops) that starts a scroll
        const val ASSIST_WINDOW_MS = 150L     // first finger must have moved this recently for "click assist"
    }

    private val dragRunnable = Runnable {
        if (mode == Mode.MOVE && !movedEnough) {
            button("left", "down")
            dragPressed = true
            mode = Mode.DRAG
            if (haptics) view?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
    }

    fun handleTouch(v: View, control: ControlElement, event: MotionEvent) {
        view = v
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> onDown(v, event)
            MotionEvent.ACTION_POINTER_DOWN -> onPointerDown(event)
            MotionEvent.ACTION_MOVE -> onMove(event, control)
            MotionEvent.ACTION_POINTER_UP -> onPointerUp(v, event)
            MotionEvent.ACTION_UP -> onUp(v, event)
            MotionEvent.ACTION_CANCEL -> {
                mainHandler.removeCallbacks(dragRunnable)
                releaseDrag()
                endZoom()
                mode = Mode.NONE
            }
        }
    }

    // ------------------------------------------------------------------ down / up

    private fun onDown(v: View, event: MotionEvent) {
        v.parent?.requestDisallowInterceptTouchEvent(true)
        v.requestUnbufferedDispatch(event) // full touch panel rate instead of once per frame

        slopPx = ViewConfiguration.get(v.context).scaledTouchSlop.toFloat()
        haptics = settings.haptics
        accelStrength = when (settings.acceleration) { 1 -> 0.6f; 2 -> 1.2f; 3 -> 2.0f; else -> 0f }
        scrollSign = if (settings.naturalScroll) 1f else -1f

        activePointerId = event.getPointerId(0)
        tapDownTime = System.currentTimeMillis()
        lastX = event.x; lastY = event.y
        downX = event.x; downY = event.y
        lastSampleTime = event.eventTime
        smoothedSpeed = 0f
        movedEnough = false
        primaryWasMoving = false
        assistClick = false
        mode = Mode.MOVE

        // anchor sample so the host does not interpolate across the idle gap
        sink()?.sendMotion(MotionClock.fromUptime(event.eventTime), 0f, 0f)
        mainHandler.postDelayed(dragRunnable, HOLD_TO_DRAG_MS)
    }

    private fun onPointerDown(event: MotionEvent) {
        mainHandler.removeCallbacks(dragRunnable)
        if (event.pointerCount != 2) return // extra fingers are ignored (3 fingers = layout swipe, handled outside)

        twoStartTime = System.currentTimeMillis()
        // Click assist only while the first finger is actually moving right now. Having moved at some point
        // earlier must not matter, otherwise a second finger could never start a scroll or a pinch after the
        // cursor had been moved.
        val firstFingerMovingNow = primaryWasMoving && event.eventTime - lastSampleTime < ASSIST_WINDOW_MS
        if (firstFingerMovingNow) {
            // second finger tapped while the first one is moving: left click assist
            assistClick = true
        } else {
            beginTwoFinger(event)
        }
    }

    private fun beginTwoFinger(event: MotionEvent) {
        twoStartCx = centerX(event); twoStartCy = centerY(event)
        twoStartDist = spread(event)
        lastCx = twoStartCx; lastCy = twoStartCy; lastDist = twoStartDist
        mode = Mode.TWO_UNDECIDED
    }

    private fun onPointerUp(v: View, event: MotionEvent) {
        if (event.pointerCount == 2) {
            val duration = System.currentTimeMillis() - twoStartTime
            if (assistClick) {
                if (duration < TAP_MAX_MS) button("left", "click")
                assistClick = false
            } else if (mode == Mode.TWO_UNDECIDED && duration < TAP_MAX_MS) {
                button("right", "click")
                if (haptics) v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            }
            endZoom()
            if (mode == Mode.TWO_UNDECIDED || mode == Mode.SCROLL || mode == Mode.PINCH) {
                mode = Mode.MOVE
                movedEnough = true // lifting the last finger after a two-finger gesture must not click
            }
            // continue with the finger that stays on the pad
            val remain = if (event.actionIndex == 0) 1 else 0
            activePointerId = event.getPointerId(remain)
            lastX = event.getX(remain); lastY = event.getY(remain)
            lastSampleTime = event.eventTime
        } else if (event.pointerCount > 2 && event.getPointerId(event.actionIndex) == activePointerId) {
            val remain = if (event.actionIndex == 0) 1 else 0
            activePointerId = event.getPointerId(remain)
            lastX = event.getX(remain); lastY = event.getY(remain)
        }
    }

    private fun onUp(v: View, event: MotionEvent) {
        mainHandler.removeCallbacks(dragRunnable)
        val duration = System.currentTimeMillis() - tapDownTime

        // closing sample at the lift-off time
        sink()?.sendMotion(MotionClock.fromUptime(event.eventTime), 0f, 0f)

        if (!movedEnough && mode == Mode.MOVE && duration < TAP_MAX_MS) {
            button("left", "click")
            if (haptics) v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
        releaseDrag()
        endZoom()
        mode = Mode.NONE
    }

    private fun releaseDrag() {
        if (dragPressed) {
            button("left", "up")
            dragPressed = false
        }
    }

    // ------------------------------------------------------------------ move

    private fun onMove(event: MotionEvent, control: ControlElement) {
        when (mode) {
            Mode.MOVE, Mode.DRAG -> {
                val idx = event.findPointerIndex(activePointerId).let { if (it < 0) 0 else it }
                for (h in 0 until event.historySize) {
                    moveSample(
                        event.getHistoricalX(idx, h), event.getHistoricalY(idx, h),
                        event.getHistoricalEventTime(h), control.sensitivity
                    )
                }
                moveSample(event.getX(idx), event.getY(idx), event.eventTime, control.sensitivity)
            }

            Mode.TWO_UNDECIDED, Mode.SCROLL, Mode.PINCH -> {
                if (event.pointerCount < 2) return
                val scrollGain = control.scrollSensitivity * BASE_SCROLL_FACTOR
                for (h in 0 until event.historySize) {
                    twoFingerSample(
                        (event.getHistoricalX(0, h) + event.getHistoricalX(1, h)) / 2f,
                        (event.getHistoricalY(0, h) + event.getHistoricalY(1, h)) / 2f,
                        hypot(
                            event.getHistoricalX(0, h) - event.getHistoricalX(1, h),
                            event.getHistoricalY(0, h) - event.getHistoricalY(1, h)
                        ),
                        event.getHistoricalEventTime(h), scrollGain
                    )
                }
                twoFingerSample(centerX(event), centerY(event), spread(event), event.eventTime, scrollGain)
            }

            else -> {}
        }
    }

    private fun moveSample(x: Float, y: Float, eventTime: Long, sensitivity: Float) {
        var dx = (x - lastX) * sensitivity
        var dy = (y - lastY) * sensitivity
        val dt = (eventTime - lastSampleTime).coerceAtLeast(1L)

        if (!movedEnough && hypot(x - downX, y - downY) > slopPx) {
            movedEnough = true
            primaryWasMoving = true
            if (!dragPressed) mainHandler.removeCallbacks(dragRunnable)
        }

        if (accelStrength > 0f) {
            val speed = hypot(dx, dy) / dt // px per ms
            smoothedSpeed += (speed - smoothedSpeed) * 0.4f
            val t = ((smoothedSpeed - 0.25f) / 1.75f).coerceIn(0f, 1f)
            val gain = 1f + accelStrength * t * t * (3f - 2f * t) // smoothstep curve
            dx *= gain
            dy *= gain
        }

        lastX = x
        lastY = y
        lastSampleTime = eventTime
        sink()?.sendMotion(MotionClock.fromUptime(eventTime), dx, dy)
    }

    // ------------------------------------------------------------------ two fingers

    private fun twoFingerSample(cx: Float, cy: Float, dist: Float, eventTime: Long, scrollGain: Float) {
        if (mode == Mode.TWO_UNDECIDED) {
            val travel = hypot(cx - twoStartCx, cy - twoStartCy)
            val spreadChange = abs(dist - twoStartDist)
            mode = when {
                // Pinch when the spread clearly dominates the movement of the finger centre. Spreading with ONE
                // moving finger gives a ratio of about 2, both fingers about infinity; parallel scrolling stays
                // far below 1, so 1.6 separates them while scroll keeps priority for anything unclear.
                spreadChange > maxOf(slopPx * PINCH_MIN_SLOPS, travel * PINCH_DOMINANCE) -> Mode.PINCH
                travel > slopPx * SCROLL_START_FACTOR -> Mode.SCROLL
                else -> return // still undecided
            }
            if (mode == Mode.PINCH) beginZoom()
        }

        val time = MotionClock.fromUptime(eventTime)
        when (mode) {
            Mode.SCROLL -> {
                var dx = cx - lastCx
                var dy = cy - lastCy
                // soft axis lock: mostly vertical (or horizontal) movement does not leak into the other axis
                if (abs(dy) > 2f * abs(dx)) dx = 0f else if (abs(dx) > 2f * abs(dy)) dy = 0f
                // natural: content follows the fingers (down = wheel up, right = scroll left)
                sink()?.sendMotion(time, 0f, 0f, dy * scrollGain * scrollSign, -dx * scrollGain * scrollSign)
            }

            Mode.PINCH -> {
                // The spread streams to the host as a continuous value (1 unit = 1/4 screen pixel). The host turns it
                // into a real two-finger touch gesture (native smooth pinch); spreading = zoom in.
                val units = (dist - lastDist) * PINCH_UNITS_PER_PX * (scrollGain / BASE_SCROLL_FACTOR)
                sink()?.sendMotion(time, 0f, 0f, units)
            }

            else -> {}
        }

        lastCx = cx; lastCy = cy; lastDist = dist
    }

    private fun beginZoom() {
        if (zoomActive) return
        zoomActive = true
        sink()?.post("zoom_begin", "{}")
    }

    private fun endZoom() {
        if (!zoomActive) return
        zoomActive = false
        sink()?.post("zoom_end", "{}")
    }

    private fun centerX(e: MotionEvent) = (e.getX(0) + e.getX(1)) / 2f
    private fun centerY(e: MotionEvent) = (e.getY(0) + e.getY(1)) / 2f
    private fun spread(e: MotionEvent) = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))

    private fun button(button: String, state: String) {
        sink()?.post("mouse_button", "{\"Button\":\"$button\",\"State\":\"$state\"}")
    }
}
