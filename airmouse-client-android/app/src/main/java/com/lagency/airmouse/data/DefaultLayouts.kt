package com.lagency.airmouse.data

import com.lagency.airmouse.models.ControlElement
import com.lagency.airmouse.models.ControlType
import com.lagency.airmouse.models.KeyPayload
import com.lagency.airmouse.models.LayoutData
import com.lagency.airmouse.models.MousePayload
import com.lagency.airmouse.util.Json

/** The layouts a fresh install starts with (and "Restore default layouts" brings back). */
object DefaultLayouts {
    private val gson = Json.gson

    fun all(): List<LayoutData> = listOf(mouse(), keyboard())

    // ------------------------------------------------------------------ Mouse

    /**
     * Big touchpad, three mouse buttons + the two side buttons, and the two "mode" widgets
     * (phone keyboard, gyro pointer) on their own row so nothing overlaps the touchpad.
     */
    fun mouse() = LayoutData(
        name = "Mouse", gridWidth = 12, gridHeight = 20,
        controls = mutableListOf(
            ControlElement(id = "mouse_pad", name = "Mouse Pad", x = 0, y = 0, width = 12, height = 14, type = ControlType.MOUSE_PAD),

            mouseButton("btn_mouse_x1", "x1", "X1", 0, 14, 2, 2),
            mouseButton("btn_mouse_x2", "x2", "X2", 0, 16, 2, 2),
            mouseButton("btn_lmb", "left", "LMB", 2, 14, 4, 4),
            mouseButton("btn_mmb", "middle", "MMB", 6, 14, 2, 4),
            mouseButton("btn_rmb", "right", "RMB", 8, 14, 4, 4),

            ControlElement(
                id = "btn_keyboard", name = "Keyboard", x = 0, y = 18, width = 6, height = 2,
                type = ControlType.KEYBOARD, action = "keyboard_text"
            ),
            ControlElement(
                id = "btn_gyro", name = "Gyro", x = 6, y = 18, width = 6, height = 2,
                type = ControlType.GYRO_MOUSE, action = "mouse_move"
            )
        )
    )

    // ------------------------------------------------------------------ Keyboard

    /**
     * Compact PC keyboard: function row, arrows in the middle with the editing keys on both sides,
     * sticky modifiers, space, navigation keys, volume / media keys and the phone keyboard.
     */
    fun keyboard(): LayoutData {
        val keys = mutableListOf<ControlElement>()

        // function row
        for (i in 1..12) keys += key("kb_f$i", "F$i", i - 1, 0, 1, 2)

        // left block / arrows / right block
        keys += key("kb_esc", "ESC", 0, 2, 3, 2)
        keys += key("kb_up", "UP", 5, 2, 2, 2, "↑")
        keys += key("kb_backspace", "BACKSPACE", 8, 2, 4, 2)

        keys += key("kb_tab", "TAB", 0, 4, 4, 2)
        keys += key("kb_left", "LEFT", 4, 4, 2, 2, "←")
        keys += key("kb_right", "RIGHT", 6, 4, 2, 2, "→")
        keys += key("kb_enter", "ENTER", 8, 4, 2, 2)
        keys += key("kb_delete", "DELETE", 10, 4, 2, 2)

        keys += key("kb_shift", "SHIFT", 0, 6, 4, 2, modifier = true)
        keys += key("kb_down", "DOWN", 5, 6, 2, 2, "↓")
        keys += key("kb_rshift", "RSHIFT", 8, 6, 4, 2, modifier = true)

        // modifier row
        keys += key("kb_ctrl", "CTRL", 0, 8, 2, 2, modifier = true)
        keys += key("kb_win", "WIN", 2, 8, 2, 2)
        keys += key("kb_alt", "ALT", 4, 8, 2, 2, modifier = true)
        keys += key("kb_prtsc", "PRINTSCREEN", 6, 8, 2, 2, "PrtSc")
        keys += key("kb_ralt", "RALT", 8, 8, 2, 2, modifier = true)
        keys += key("kb_rctrl", "RCTRL", 10, 8, 2, 2, modifier = true)

        keys += key("kb_space", "SPACE", 2, 10, 8, 2)

        // navigation + media
        keys += key("kb_home", "HOME", 0, 12, 3, 2)
        keys += key("kb_end", "END", 3, 12, 3, 2)
        keys += key("kb_pgup", "PAGEUP", 6, 12, 3, 2, "PgUp")
        keys += key("kb_pgdn", "PAGEDOWN", 9, 12, 3, 2, "PgDn")

        keys += key("kb_vol_down", "VOLUME_DOWN", 0, 14, 3, 2, "Vol −")
        keys += key("kb_vol_up", "VOLUME_UP", 3, 14, 3, 2, "Vol +")
        keys += key("kb_mute", "VOLUME_MUTE", 6, 14, 3, 2, "Mute")
        keys += key("kb_play", "MEDIA_PLAY_PAUSE", 9, 14, 3, 2, "Play / Pause")

        // the phone keyboard for real typing
        keys += ControlElement(
            id = "kb_phone_keyboard", name = "Keyboard", x = 0, y = 16, width = 12, height = 4,
            type = ControlType.KEYBOARD, action = "keyboard_text"
        )

        return LayoutData(name = "Keyboard", gridWidth = 12, gridHeight = 20, controls = keys)
    }

    // ------------------------------------------------------------------ helpers

    private fun mouseButton(id: String, button: String, label: String, x: Int, y: Int, w: Int, h: Int) = ControlElement(
        id = id, name = label, x = x, y = y, width = w, height = h,
        type = ControlType.BUTTON, action = "mouse_button",
        payload = gson.toJson(MousePayload(Button = button))
    )

    private fun key(
        id: String, key: String, x: Int, y: Int, w: Int, h: Int,
        label: String = "", modifier: Boolean = false
    ) = ControlElement(
        id = id, name = label, x = x, y = y, width = w, height = h,
        type = ControlType.BUTTON, action = "key_press",
        payload = gson.toJson(KeyPayload(Key = key)), isModifier = modifier
    )
}
