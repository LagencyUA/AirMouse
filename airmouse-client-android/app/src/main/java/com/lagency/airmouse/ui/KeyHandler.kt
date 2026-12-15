package com.lagency.airmouse.ui

import com.lagency.airmouse.models.ControlElement
import com.lagency.airmouse.models.KeyPayload
import com.lagency.airmouse.models.MousePayload
import com.lagency.airmouse.util.Json
import com.lagency.airmouse.util.KeyComboPolicy

/**
 * Press/release handling for BUTTON controls including sticky modifiers.
 *
 * Differences to the previous version: modifiers are tracked by control id (the old code kept mutable data
 * classes in a hash set, so editing a control could silently break the lookup) and the key name of a modifier
 * is parsed once when it is toggled, not on every key press.
 */
class KeyHandler(
    private val send: (action: String, payload: String) -> Unit,
    private val onActivationChanged: (controlId: String, activated: Boolean) -> Unit,
    private val onModifiersChanged: (anyActive: Boolean) -> Unit = {}
) {
    private val gson = Json.gson

    /** control id -> key name (CTRL, SHIFT, ...), in activation order */
    private val activeModifiers = LinkedHashMap<String, String>()
    private val keyCache = HashMap<String, KeyPayload?>()

    companion object {
        private val ALLOWED_FOR_MODIFIERS = (('a'..'z') + ('A'..'Z') +
            listOf(' ', ';', ':', '\'', '"', '[', ']', '{', '}', ',', '.', '<', '>', '/', '?', '\\', '|', '`', '~', '!', '@', '#', '$', '%', '^', '&', '*', '(', ')', '-', '_', '=', '+')
        ).map { it.toString() }.toSet()

        fun isModifierAllowedForKey(key: String): Boolean {
            // Predefined keys like ENTER, TAB, etc. are usually allowed with modifiers
            val isSpecialKey = key.length > 1 && !key.startsWith("MOUSE_")
            return isSpecialKey || ALLOWED_FOR_MODIFIERS.contains(key)
        }
    }

    fun getActiveModifierKeys(): List<String> = activeModifiers.values.toList()

    fun hasActiveModifiers(): Boolean = activeModifiers.isNotEmpty()

    /** Call when the layout changes (controls were re-created, cached payloads may be stale). */
    fun invalidate() = keyCache.clear()

    fun resetModifiers() {
        if (activeModifiers.isEmpty()) return
        val ids = activeModifiers.keys.toList()
        activeModifiers.clear()
        ids.forEach { onActivationChanged(it, false) }
        onModifiersChanged(false)
    }

    private fun keyPayload(control: ControlElement): KeyPayload? =
        keyCache.getOrPut(control.id) {
            try { gson.fromJson(control.payload, KeyPayload::class.java) } catch (e: Exception) { null }
        }

    fun handleTouch(control: ControlElement, state: String) {
        if (control.isModifier) {
            if (state == "down") toggleModifier(control)
            return
        }

        when (control.action) {
            "key_press" -> handleKey(control, state)
            "mouse_button" -> {
                val p = try { gson.fromJson(control.payload, MousePayload::class.java) } catch (e: Exception) { null }
                if (p != null) send("mouse_button", gson.toJson(p.copy(State = if (state == "down") "down" else "up")))
            }
            // a key combination is one shot: it is sent when the finger lands, not again when it lifts
            "key_combo" -> if (state == "down") sendCombo(control.payload)
            else -> if (control.action.isNotEmpty()) send(control.action, control.payload)
        }
    }

    private fun sendCombo(payload: String) {
        val keys = try { gson.fromJson(payload, KeyPayload::class.java)?.Keys } catch (e: Exception) { null }
        // the host checks again; this keeps a blocked combination from even leaving the phone
        if (KeyComboPolicy.isAllowed(keys)) send("key_combo", payload)
    }

    private fun toggleModifier(control: ControlElement) {
        if (activeModifiers.remove(control.id) != null) {
            onActivationChanged(control.id, false)
        } else {
            val key = keyPayload(control)?.Key ?: return
            activeModifiers[control.id] = key
            onActivationChanged(control.id, true)
        }
        onModifiersChanged(activeModifiers.isNotEmpty())
    }

    private fun handleKey(control: ControlElement, state: String) {
        val payload = keyPayload(control) ?: return
        val key = payload.Key ?: ""

        if (activeModifiers.isNotEmpty()) {
            if (state != "down") return
            // Modifiers + this key as one combo. Keys that cannot be part of a combo are ignored.
            if (!isModifierAllowedForKey(key)) return
            val combo = KeyPayload(Keys = getActiveModifierKeys() + key, State = "press")
            if (!KeyComboPolicy.isAllowed(combo.Keys)) return
            send("key_combo", gson.toJson(combo))
        } else {
            send("key_press", gson.toJson(payload.copy(State = state)))
        }
    }
}
