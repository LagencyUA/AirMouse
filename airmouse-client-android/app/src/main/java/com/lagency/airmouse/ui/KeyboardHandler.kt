package com.lagency.airmouse.ui

import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.InputMethodManager
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.lagency.airmouse.models.KeyPayload
import com.lagency.airmouse.models.KeyboardTextPacket
import com.lagency.airmouse.util.Json

/**
 * Soft keyboard bridge. A 1x1 invisible EditText receives the IME's text; every change is diffed against
 * what was already sent and converted to key events / typed text on the host ("delta sync", so auto-correct
 * and composing text keep working).
 *
 * The buffer is wiped (and the IME told to forget it) whenever it could leak into the next use:
 * keyboard hidden or deselected, layout switched, a modifier toggled, a combo sent, Enter pressed.
 */
class KeyboardHandler(
    private val context: Context,
    private val getActiveModifiers: () -> List<String>,
    private val onSendPacket: (action: String, payload: String) -> Unit
) {
    private val gson = Json.gson
    private val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

    private var editText: HiddenEditText? = null
    private var lastSentText = BASE
    private var isInternalChange = false
    private var comboMode = false
    private var imeWasVisible = false
    private var clearPending = false

    private companion object {
        const val BASE = " " // stable base character so deletions can be detected
        const val MAX_BUFFER = 40
        const val TYPE_NORMAL = InputType.TYPE_CLASS_TEXT
        const val TYPE_COMBO = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
    }

    private inner class HiddenEditText(ctx: Context) : AppCompatEditText(ctx) {
        override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
            val conn = super.onCreateInputConnection(outAttrs) ?: return null
            return object : InputConnectionWrapper(conn, true) {
                override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                    // Only the base character is left: the TextWatcher will not fire, so send Backspace ourselves.
                    if (text.toString() == BASE && beforeLength > 0) sendSpecial("BACKSPACE")
                    return super.deleteSurroundingText(beforeLength, afterLength)
                }

                override fun sendKeyEvent(event: KeyEvent): Boolean {
                    if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_DEL &&
                        text.toString() == BASE
                    ) {
                        sendSpecial("BACKSPACE")
                        return true
                    }
                    return super.sendKeyEvent(event)
                }
            }
        }
    }

    fun attachTo(parent: ViewGroup) {
        val et = editText ?: createEditText().also { editText = it }
        val current = et.parent as? ViewGroup
        if (current === parent) return
        current?.removeView(et)
        parent.addView(et)
    }

    private fun createEditText(): HiddenEditText = HiddenEditText(context).apply {
        layoutParams = ViewGroup.LayoutParams(1, 1)
        alpha = 0.01f
        isFocusable = true
        isFocusableInTouchMode = true
        inputType = TYPE_NORMAL
        setBackgroundColor(Color.TRANSPARENT)
        imeOptions = EditorInfo.IME_ACTION_NONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        setText(BASE)
        setSelection(1)

        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (isInternalChange) return
                val currentText = s?.toString() ?: ""
                if (currentText.isEmpty()) {
                    // The base character itself was deleted
                    sendSpecial("BACKSPACE")
                    clearDeferred()
                    return
                }
                syncDelta(currentText)
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_ENTER) {
                sendSpecial("ENTER")
                clearDeferred()
                true
            } else false
        }

        // deselected -> forget everything
        setOnFocusChangeListener { _, hasFocus -> if (!hasFocus) clear(restartIme = false) }

        // keyboard dismissed with the back button / gesture -> deselect as well
        viewTreeObserver.addOnGlobalLayoutListener {
            val visible = ViewCompat.getRootWindowInsets(this)?.isVisible(WindowInsetsCompat.Type.ime()) == true
            if (imeWasVisible && !visible && hasFocus()) {
                clear(restartIme = false)
                clearFocus()
            }
            imeWasVisible = visible
        }
    }

    // ------------------------------------------------------------------ public

    fun showKeyboard() {
        val et = editText ?: return
        clear(restartIme = false)
        et.requestFocus()
        et.postDelayed({
            et.requestFocus()
            @Suppress("DEPRECATION")
            if (!imm.showSoftInput(et, InputMethodManager.SHOW_FORCED)) {
                imm.toggleSoftInput(InputMethodManager.SHOW_FORCED, 0)
            }
        }, 100)
    }

    /** Hide the keyboard, drop focus and wipe the buffer. Safe to call when nothing is shown. */
    fun hideKeyboard() {
        val et = editText ?: return
        clear(restartIme = false)
        imm.hideSoftInputFromWindow(et.windowToken, 0)
        et.clearFocus()
    }

    /** Sticky modifiers changed: switch the IME between normal and "no suggestions" mode and start clean. */
    fun onModifiersChanged(anyActive: Boolean) {
        val et = editText ?: return
        if (comboMode != anyActive) {
            comboMode = anyActive
            et.inputType = if (anyActive) TYPE_COMBO else TYPE_NORMAL
        }
        clear(restartIme = true)
    }

    // ------------------------------------------------------------------ buffer

    /** Reset the field to the base character. [restartIme] makes the IME drop its composing text / history. */
    private fun clear(restartIme: Boolean) {
        val et = editText ?: return
        isInternalChange = true
        try {
            et.setText(BASE)
            et.setSelection(1)
            lastSentText = BASE
        } finally {
            isInternalChange = false
        }
        if (restartIme && et.hasFocus()) imm.restartInput(et)
    }

    /**
     * Same, but safe to request from inside the TextWatcher (the field must not be edited re-entrantly).
     * Anything the user typed in the meantime is delivered first, so fast typing never loses characters.
     */
    private fun clearDeferred() {
        val et = editText ?: return
        if (clearPending) return
        clearPending = true
        et.post {
            clearPending = false
            val pending = et.text.toString()
            if (pending.isNotEmpty() && pending != lastSentText) syncDelta(pending, scheduleClear = false)
            clear(restartIme = true)
        }
    }

    private fun syncDelta(current: String, scheduleClear: Boolean = true) {
        if (current.endsWith("\n")) {
            sendSpecial("ENTER")
            if (scheduleClear) clearDeferred()
            return
        }

        if (getActiveModifiers().isNotEmpty()) {
            // Combo mode: only what was just typed matters, and nothing may stay in the field afterwards.
            if (current.length > lastSentText.length) sendText(current.substring(lastSentText.length))
            lastSentText = current
            if (scheduleClear) clearDeferred()
            return
        }

        // 1. common prefix
        var common = 0
        while (common < lastSentText.length && common < current.length && lastSentText[common] == current[common]) common++

        // 2. backspace the removed part (by code point, so emoji count once)
        if (lastSentText.length > common) {
            val removed = lastSentText.substring(common)
            repeat(removed.codePointCount(0, removed.length)) { sendSpecial("BACKSPACE") }
        }

        // 3. type the new part
        val added = current.substring(common)
        if (added.isNotEmpty()) sendText(added)
        lastSentText = current

        // 4. keep the buffer small, but not so often that it disturbs the IME
        if (scheduleClear && (current.length > MAX_BUFFER || (current.endsWith(" ") && current.length > 10))) clearDeferred()
    }

    // ------------------------------------------------------------------ output

    private fun sendText(text: String) {
        val modifiers = getActiveModifiers()
        if (modifiers.isEmpty()) {
            onSendPacket("keyboard_text", gson.toJson(KeyboardTextPacket(Text = text)))
            return
        }
        for (ch in text) {
            val key = ch.toString()
            if (KeyHandler.isModifierAllowedForKey(key)) {
                onSendPacket("key_combo", gson.toJson(KeyPayload(Keys = modifiers + key, State = "press")))
            }
        }
    }

    private fun sendSpecial(key: String) {
        val modifiers = getActiveModifiers()
        if (modifiers.isEmpty()) {
            onSendPacket("key_press", gson.toJson(KeyPayload(Key = key, State = "press")))
        } else if (KeyHandler.isModifierAllowedForKey(key)) {
            onSendPacket("key_combo", gson.toJson(KeyPayload(Keys = modifiers + key, State = "press")))
        }
    }
}
