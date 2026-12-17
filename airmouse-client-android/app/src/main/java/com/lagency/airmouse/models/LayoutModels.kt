package com.lagency.airmouse.models

import com.lagency.airmouse.util.Json

enum class ControlType {
    BUTTON,
    MOUSE_PAD,
    KEYBOARD,
    GYRO_MOUSE,
//    ACCELEROMETER
//Implement in the future
}

data class LayoutData(
    var name: String,
    var gridWidth: Int = DEFAULT_COLUMNS,
    var gridHeight: Int = DEFAULT_ROWS,
    val controls: MutableList<ControlElement> = mutableListOf()
) {
    /**
     * Change the grid size. Controls that no longer fit are moved/shrunk so nothing ends up off-screen.
     */
    fun resizeGrid(columns: Int, rows: Int) {
        gridWidth = columns.coerceIn(MIN_COLUMNS, MAX_COLUMNS)
        gridHeight = rows.coerceIn(MIN_ROWS, MAX_ROWS)
        controls.forEach { c ->
            c.width = c.width.coerceIn(1, gridWidth)
            c.height = c.height.coerceIn(1, gridHeight)
            c.x = c.x.coerceIn(0, gridWidth - c.width)
            c.y = c.y.coerceIn(0, gridHeight - c.height)
        }
    }

    companion object {
        const val DEFAULT_COLUMNS = 12
        const val DEFAULT_ROWS = 20
        const val MIN_COLUMNS = 4
        const val MAX_COLUMNS = 30
        const val MIN_ROWS = 4
        const val MAX_ROWS = 40
    }
}

data class ControlElement(
    val id: String,
    var name: String,
    var x: Int,
    var y: Int,
    var width: Int,
    var height: Int,
    var type: ControlType = ControlType.BUTTON,
    var action: String = "",
    var payload: String = "", // raw JSON string
    var zIndex: Int = 0,
    var isModifier: Boolean = false,
    var sensitivity: Float = 1.0f,
    var scrollSensitivity: Float = 1.0f,
    /** Gyro widget only: 0 = no smoothing, 1..10 = increasing smoothing. Layouts saved before 1.3.0 read as 0. */
    var smoothing: Int = 0
) {
    fun displayName(): String {
        if (name.isNotEmpty()) return name
        val gson = Json.gson
        return when (type) {
            ControlType.MOUSE_PAD -> "Touchpad"
            ControlType.KEYBOARD -> "Keyboard"
            ControlType.GYRO_MOUSE -> "Gyro Mouse"
            ControlType.BUTTON -> {
                when (action) {
                    "mouse_button" -> {
                        try {
                            val p = gson.fromJson(payload, MousePayload::class.java)
                            when (p.Button?.lowercase()) {
                                "left" -> "LMB"
                                "right" -> "RMB"
                                "middle" -> "MMB"
                                "x1" -> "X1"
                                "x2" -> "X2"
                                else -> p.Button?.uppercase() ?: "Btn"
                            }
                        } catch (e: Exception) { "Btn" }
                    }
                    "key_press" -> {
                        try {
                            val p = gson.fromJson(payload, KeyPayload::class.java)
                            p.Key?.replace("MOUSE_", "") ?: "Key"
                        } catch (e: Exception) { "Key" }
                    }
                    "key_combo" -> {
                        try {
                            val p = gson.fromJson(payload, KeyPayload::class.java)
                            p.Keys?.joinToString("+") { com.lagency.airmouse.util.KeyComboPolicy.short(it) } ?: "Combo"
                        } catch (e: Exception) { "Combo" }
                    }
                    "mouse_scroll" -> "Scroll"
                    else -> "Btn"
                }
            }
        }
    }
}
