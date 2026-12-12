package com.lagency.airmouse.ui.grid

import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.lagency.airmouse.data.SettingsManager
import com.lagency.airmouse.models.ControlElement
import com.lagency.airmouse.models.ControlType
import com.lagency.airmouse.ui.GyroMouseHandler
import com.lagency.airmouse.ui.KeyHandler
import com.lagency.airmouse.ui.KeyboardHandler
import com.lagency.airmouse.ui.MousePadHandler

/** Routes touches on a control (play mode) to the handler for its type. */
internal class ControlTouchRouter(
    private val settings: SettingsManager,
    private val pad: MousePadHandler,
    private val gyro: GyroMouseHandler,
    private val keys: KeyHandler,
    private val keyboard: KeyboardHandler
) {
    private var gyroDownTime = 0L

    private companion object {
        const val GYRO_LONG_PRESS_MS = 200L
    }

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
                gyroDownTime = System.currentTimeMillis()
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                v.isPressed = false
                if (System.currentTimeMillis() - gyroDownTime >= GYRO_LONG_PRESS_MS) {
                    gyro.reset()
                } else {
                    gyro.setSensitivity(control.sensitivity)
                    gyro.toggle()
                }
                gyroDownTime = 0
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
