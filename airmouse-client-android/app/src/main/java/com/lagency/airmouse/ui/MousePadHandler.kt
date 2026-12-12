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
import kotlin.math.hypot

/**
 * Touchpad gestures. Same behaviour as before (tap = LMB, two-finger tap = RMB, hold = drag,
 * two-finger scroll, second finger while moving = LMB), but motion is no longer polled:
 *
 *  - every touch sample, including the batched history inside a MotionEvent, is forwarded
 *    immediately with its own timestamp; the host re-times them (see MotionPlayer on the host);
 *  - fractional pixels are kept (no Int truncation), scroll is continuous (no threshold).
 */
class MousePadHandler(
    private val sink: () -> InputSink?,
    private val settings: SettingsManager
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    private enum class TouchMode { NONE, MOVE, DRAG, SCROLL }

    private var touchMode = TouchMode.NONE
    private var activePointerId = -1
    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var lastScrollY = 0f
    private var scrollStartY = 0f
    private var lastSampleTime = 0L
    private var smoothedSpeed = 0f

    private var dragPressed = false
    private var tapDownTime = 0L
    private var secondFingerTapTime = 0L
    private val baseScrollFactor = 1.5f

    private var movedEnough = false
    private var primaryWasMoving = false
    private var secondFingerAssist = false
    private var scrolledEnough = false

    private var slopPx = 0f
    private var haptics = true
    private var accelStrength = 0f
    private var scrollSign = 1f

    private var view: View? = null

    private val dragRunnable = Runnable {
        if (touchMode == TouchMode.MOVE && !movedEnough) {
            sendButton("left", "down")
            dragPressed = true
            touchMode = TouchMode.DRAG
            if (haptics) view?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
    }

    fun handleTouch(view: View, control: ControlElement, event: MotionEvent) {
        this.view = view
        val sensitivity = control.sensitivity
        val scrollSensitivity = control.scrollSensitivity * baseScrollFactor

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Receive every touch sample at full panel rate instead of once per frame.
                view.parent?.requestDisallowInterceptTouchEvent(true)
                view.requestUnbufferedDispatch(event)

                slopPx = ViewConfiguration.get(view.context).scaledTouchSlop.toFloat()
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
                secondFingerAssist = false
                scrolledEnough = false
                touchMode = TouchMode.MOVE

                // anchor sample so the host does not interpolate across the idle gap
                sink()?.sendMotion(MotionClock.fromUptime(event.eventTime), 0f, 0f, 0f)
                mainHandler.postDelayed(dragRunnable, 250)
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                mainHandler.removeCallbacks(dragRunnable)
                if (event.pointerCount == 2) {
                    secondFingerTapTime = System.currentTimeMillis()
                    if (primaryWasMoving) {
                        secondFingerAssist = true
                    } else {
                        lastScrollY = (event.getY(0) + event.getY(1)) / 2f
                        scrollStartY = lastScrollY
                        scrolledEnough = false
                        touchMode = TouchMode.SCROLL
                    }
                }
            }

            MotionEvent.ACTION_MOVE -> when (touchMode) {
                TouchMode.MOVE, TouchMode.DRAG -> {
                    val idx = event.findPointerIndex(activePointerId).let { if (it < 0) 0 else it }
                    // history first (older samples), then the current one
                    val n = event.historySize
                    for (h in 0 until n) {
                        moveSample(
                            event.getHistoricalX(idx, h), event.getHistoricalY(idx, h),
                            event.getHistoricalEventTime(h), sensitivity
                        )
                    }
                    moveSample(event.getX(idx), event.getY(idx), event.eventTime, sensitivity)
                }

                TouchMode.SCROLL -> if (event.pointerCount >= 2) {
                    val n = event.historySize
                    for (h in 0 until n) {
                        val cy = (event.getHistoricalY(0, h) + event.getHistoricalY(1, h)) / 2f
                        scrollSample(cy, event.getHistoricalEventTime(h), scrollSensitivity)
                    }
                    scrollSample((event.getY(0) + event.getY(1)) / 2f, event.eventTime, scrollSensitivity)
                }

                else -> {}
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (event.pointerCount == 2) {
                    val duration = System.currentTimeMillis() - secondFingerTapTime
                    if (secondFingerAssist) {
                        if (duration < 180) sendButton("left", "click")
                        secondFingerAssist = false
                    } else if (touchMode == TouchMode.SCROLL) {
                        if (!scrolledEnough && duration < 180) {
                            sendButton("right", "click")
                            if (haptics) view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                        }
                        touchMode = TouchMode.MOVE
                    }
                    val remainIndex = if (event.actionIndex == 0) 1 else 0
                    activePointerId = event.getPointerId(remainIndex)
                    lastX = event.getX(remainIndex)
                    lastY = event.getY(remainIndex)
                    lastSampleTime = event.eventTime
                } else if (event.pointerCount > 2) {
                    // keep following the original finger if it is still down
                    if (event.getPointerId(event.actionIndex) == activePointerId) {
                        val remainIndex = if (event.actionIndex == 0) 1 else 0
                        activePointerId = event.getPointerId(remainIndex)
                        lastX = event.getX(remainIndex)
                        lastY = event.getY(remainIndex)
                    }
                }
            }

            MotionEvent.ACTION_UP -> {
                mainHandler.removeCallbacks(dragRunnable)
                val duration = System.currentTimeMillis() - tapDownTime

                // closing sample at the lift-off time
                sink()?.sendMotion(MotionClock.fromUptime(event.eventTime), 0f, 0f, 0f)

                if (!movedEnough && touchMode == TouchMode.MOVE && duration < 180) {
                    sendButton("left", "click")
                    if (haptics) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                }
                releaseDrag()
                touchMode = TouchMode.NONE
            }

            MotionEvent.ACTION_CANCEL -> {
                mainHandler.removeCallbacks(dragRunnable)
                releaseDrag()
                touchMode = TouchMode.NONE
            }
        }
    }

    private fun releaseDrag() {
        if (dragPressed) {
            sendButton("left", "up")
            dragPressed = false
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
            val speed = hypot(dx, dy) / dt                // px per ms
            smoothedSpeed += (speed - smoothedSpeed) * 0.4f
            val t = ((smoothedSpeed - 0.25f) / 1.75f).coerceIn(0f, 1f)
            val gain = 1f + accelStrength * t * t * (3f - 2f * t) // smoothstep curve
            dx *= gain
            dy *= gain
        }

        lastX = x
        lastY = y
        lastSampleTime = eventTime
        sink()?.sendMotion(MotionClock.fromUptime(eventTime), dx, dy, 0f)
    }

    private fun scrollSample(centerY: Float, eventTime: Long, scrollSensitivity: Float) {
        val delta = (centerY - lastScrollY) * scrollSensitivity * scrollSign
        if (kotlin.math.abs(centerY - scrollStartY) > slopPx) scrolledEnough = true
        lastScrollY = centerY
        sink()?.sendMotion(MotionClock.fromUptime(eventTime), 0f, 0f, delta)
    }

    private fun sendButton(button: String, state: String) {
        sink()?.post("mouse_button", "{\"Button\":\"$button\",\"State\":\"$state\"}")
    }
}
