package com.lagency.airmouse.ui.grid

import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.lagency.airmouse.data.SettingsManager
import com.lagency.airmouse.models.ControlElement
import com.lagency.airmouse.models.ControlType
import com.lagency.airmouse.ui.GyroMouseHandler
import com.lagency.airmouse.ui.KeyHandler
import com.lagency.airmouse.ui.KeyboardHandler
import com.lagency.airmouse.ui.MousePadHandler
import kotlin.math.hypot

/** Routes touches on a control (play mode) to the handler for its type. */
internal class ControlTouchRouter(
    private val settings: SettingsManager,
    private val pad: MousePadHandler,
    private val gyro: GyroMouseHandler,
    private val keys: KeyHandler,
    private val keyboard: KeyboardHandler
) {
    // A gyro tap is one finger that lands and lifts without moving. A second finger, a drag or a cancel
    // (for example a layout swipe taking over the touch) is never a tap.
    private var gyroTapValid = false
    private var gyroDownX = 0f
    private var gyroDownY = 0f

    fun onClick(control: ControlElement) {
        if (control.type == ControlType.KEYBOARD) keyboard.showKeyboard()
    }

    /** @return true when the event was consumed */
    fun onTouch(v: View, control: ControlElement, event: MotionEvent): Boolean {
        return when (control.type) {
            ControlType.MOUSE_PAD -> {
                pad.handleTouch(v, control, event)
                true
            }

            ControlType.GYRO_MOUSE -> {
                gyroTouch(v, control, event)
                true
            }

            ControlType.KEYBOARD -> false // the click listener opens the keyboard

            ControlType.BUTTON -> {
                buttonTouch(v, control, event)
                true
            }
        }
    }

    private fun gyroTouch(v: View, control: ControlElement, event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                v.isPressed = true
                gyroTapValid = true
                gyroDownX = event.x
                gyroDownY = event.y
            }

            MotionEvent.ACTION_POINTER_DOWN -> gyroTapValid = false

            MotionEvent.ACTION_MOVE -> if (gyroTapValid) {
                val slop = ViewConfiguration.get(v.context).scaledTouchSlop
                if (hypot(event.x - gyroDownX, event.y - gyroDownY) > slop) gyroTapValid = false
            }

            MotionEvent.ACTION_UP -> {
                v.isPressed = false
                if (gyroTapValid) {
                    gyro.setSensitivity(control.sensitivity)
                    gyro.setSmoothing(control.smoothing)
                    gyro.toggle()
                }
                gyroTapValid = false
            }

            MotionEvent.ACTION_CANCEL -> {
                v.isPressed = false
                gyroTapValid = false
            }
        }
    }

    private fun buttonTouch(v: View, control: ControlElement, event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                v.isPressed = true
                if (settings.haptics) v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                keys.handleTouch(control, "down")
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                v.isPressed = false
                keys.handleTouch(control, "up")
            }
        }
    }
}
