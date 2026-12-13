package com.lagency.airmouse.ui

import android.graphics.Color
import android.graphics.Typeface
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.SeekBar
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.lagency.airmouse.databinding.ViewControlEditorBinding
import com.lagency.airmouse.models.ControlElement
import com.lagency.airmouse.models.ControlType
import com.lagency.airmouse.models.KeyPayload
import com.lagency.airmouse.models.MousePayload
import com.lagency.airmouse.util.Json

/**
 * Property panel of one widget (type, label, action, sensitivity, layer).
 * Sections are shown or hidden through their own containers; the old version located labels by
 * "child index minus one" in the view hierarchy, which broke as soon as the layout changed.
 */
class ControlEditorPanel(
    private val ui: ViewControlEditorBinding,
    private val onApply: (ControlElement) -> Unit,
    private val onDelete: (ControlElement) -> Unit,
    private val onHidden: () -> Unit = {}
) {
    private val gson = Json.gson
    private var current: ControlElement? = null
    private var updating = false

    private val types = ControlType.values().toList()
    private val typeTitles = listOf("Button", "Touchpad", "Keyboard", "Gyro mouse")

    private val keyGroups = listOf(
        "Common" to listOf("ENTER", "ESC", "SPACE", "TAB", "BACKSPACE"),
        "Mouse" to listOf("MOUSE_LEFT", "MOUSE_RIGHT", "MOUSE_MIDDLE", "MOUSE_X1", "MOUSE_X2"),
        "Modifiers" to listOf("CTRL", "RCTRL", "SHIFT", "RSHIFT", "ALT", "RALT", "WIN", "CAPSLOCK", "NUMLOCK"),
        "Function" to (1..12).map { "F$it" },
        "Arrows" to listOf("LEFT", "UP", "RIGHT", "DOWN"),
        "Special" to listOf("PRINTSCREEN", "SCROLLLOCK", "PAUSE", "INSERT", "DELETE", "HOME", "END", "PAGEUP", "PAGEDOWN"),
        "Media" to listOf("VOLUME_MUTE", "VOLUME_DOWN", "VOLUME_UP", "MEDIA_NEXT_TRACK", "MEDIA_PREV_TRACK", "MEDIA_STOP", "MEDIA_PLAY_PAUSE")
    )
    private val keyEntries: List<String> = keyGroups.flatMap { (group, keys) -> listOf("--- ${group.uppercase()} ---") + keys }
    private val modifierKeys = setOf("CTRL", "RCTRL", "SHIFT", "RSHIFT", "ALT", "RALT", "WIN", "CAPSLOCK", "NUMLOCK")

    init {
        setupSpinners()
        setupListeners()
        ui.stepZIndex.min = 0
        ui.stepZIndex.max = 100
    }

    // ------------------------------------------------------------------ show / hide

    private var shown = false
    val isVisible: Boolean get() = shown

    fun show(control: ControlElement) {
        updating = true
        current = control
        if (!shown) {
            shown = true
            ui.root.animate().cancel()
            ui.root.visibility = View.VISIBLE
            // slide up from the bottom edge
            ui.root.translationY = ui.root.resources.displayMetrics.heightPixels * 0.5f
            ui.root.animate().translationY(0f).setDuration(260).setStartDelay(0)
                .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        }

        ui.spinnerControlType.setSelection(types.indexOf(control.type))
        ui.editControlName.setText(control.name)
        ui.stepZIndex.value = control.zIndex
        setSensitivity(ui.seekSensitivity, ui.txtSensitivity, "Movement sensitivity", control.sensitivity)
        setSensitivity(ui.seekScrollSensitivity, ui.txtScrollSensitivity, "Scroll / zoom sensitivity", control.scrollSensitivity)

        if (control.type == ControlType.BUTTON) loadButtonAction(control)
        showSectionsFor(control.type)
        updating = false
        refreshModifierOption()
        refreshLabelHint()
    }

    fun hide() {
        if (!shown) return
        shown = false
        current = null
        ui.root.animate().cancel()
        ui.root.animate().translationY(ui.root.height.toFloat().coerceAtLeast(300f)).setStartDelay(0).setDuration(180)
            .setInterpolator(android.view.animation.AccelerateInterpolator())
            .withEndAction { if (!shown) ui.root.visibility = View.GONE }.start()
        onHidden()
    }

    private fun loadButtonAction(control: ControlElement) {
        ui.checkCustomPayload.isChecked = false
        ui.editCustomPayload.setText("")
        try {
            val key = if (control.action == "mouse_button") {
                "MOUSE_" + gson.fromJson(control.payload, MousePayload::class.java).Button?.uppercase()
            } else {
                gson.fromJson(control.payload, KeyPayload::class.java).Key ?: ""
            }
            val index = keyEntries.indexOf(key)
            if (index >= 0) {
                ui.spinnerPredefinedKeys.setSelection(index)
            } else {
                ui.checkCustomPayload.isChecked = true
                ui.editCustomPayload.setText(key)
            }
        } catch (e: Exception) {
            ui.spinnerPredefinedKeys.setSelection(1)
        }
        ui.checkIsModifier.isChecked = control.isModifier
    }

    // ------------------------------------------------------------------ setup

    private fun setupSpinners() {
        val ctx = ui.root.context
        ui.spinnerControlType.adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_item, typeTitles).also {
            it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }

        val keyAdapter = object : ArrayAdapter<String>(ctx, android.R.layout.simple_spinner_item, keyEntries) {
            private var normalColor: android.content.res.ColorStateList? = null

            override fun isEnabled(position: Int) = !getItem(position)!!.startsWith("---")

            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getDropDownView(position, convertView, parent)
                if (v is TextView) {
                    if (normalColor == null) normalColor = v.textColors
                    val header = !isEnabled(position)
                    v.isEnabled = !header
                    if (header) v.setTextColor(Color.GRAY) else normalColor?.let { v.setTextColor(it) }
                    v.setTypeface(null, if (header) Typeface.BOLD else Typeface.NORMAL)
                }
                return v
            }
        }
        keyAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        ui.spinnerPredefinedKeys.adapter = keyAdapter
        ui.spinnerPredefinedKeys.setSelection(1)
        ui.spinnerPredefinedKeys.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (!keyAdapter.isEnabled(position)) { // a group header was selected: move to the first key of the group
                    ui.spinnerPredefinedKeys.setSelection(position + 1)
                    return
                }
                refreshModifierOption(); refreshLabelHint()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    private fun setupListeners() {
        ui.spinnerControlType.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                showSectionsFor(types[position]); refreshModifierOption(); refreshLabelHint()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        ui.checkCustomPayload.setOnCheckedChangeListener { _, checked ->
            ui.editCustomPayload.isEnabled = checked
            ui.spinnerPredefinedKeys.isEnabled = !checked
            refreshModifierOption(); refreshLabelHint()
        }
        ui.editCustomPayload.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) = refreshLabelHint()
            override fun afterTextChanged(s: Editable?) {}
        })

        ui.seekSensitivity.setOnSeekBarChangeListener(seekListener(ui.txtSensitivity, "Movement sensitivity"))
        ui.seekScrollSensitivity.setOnSeekBarChangeListener(seekListener(ui.txtScrollSensitivity, "Scroll / zoom sensitivity"))

        ui.btnCloseEditor.setOnClickListener { hide() }
        ui.btnSaveControl.setOnClickListener { apply() }
        ui.btnDeleteControl.setOnClickListener {
            val control = current ?: return@setOnClickListener
            MaterialAlertDialogBuilder(ui.root.context)
                .setTitle("Delete widget")
                .setMessage("Delete '${control.displayName()}'?")
                .setPositiveButton("Delete") { _, _ -> onDelete(control); hide() }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun seekListener(label: TextView, title: String) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
            label.text = "$title: ${sensitivityOf(progress)}"
        }
        override fun onStartTrackingTouch(bar: SeekBar?) {}
        override fun onStopTrackingTouch(bar: SeekBar?) {}
    }

    private fun sensitivityOf(progress: Int) = 0.25f + progress * 0.25f
    private fun progressOf(value: Float) = ((value - 0.25f) / 0.25f).toInt().coerceIn(0, 7)

    private fun setSensitivity(bar: SeekBar, label: TextView, title: String, value: Float) {
        bar.progress = progressOf(value)
        label.text = "$title: ${sensitivityOf(bar.progress)}"
    }

    // ------------------------------------------------------------------ sections

    private fun selectedType(): ControlType = types[ui.spinnerControlType.selectedItemPosition.coerceAtLeast(0)]

    private fun showSectionsFor(type: ControlType) {
        val button = type == ControlType.BUTTON
        ui.sectionLabel.visibility = if (button) View.VISIBLE else View.GONE
        ui.sectionAction.visibility = if (button) View.VISIBLE else View.GONE
        ui.sectionSensitivity.visibility = if (type == ControlType.MOUSE_PAD || type == ControlType.GYRO_MOUSE) View.VISIBLE else View.GONE
        // scroll / zoom only exist on the touchpad; the gyro pointer has just movement sensitivity
        ui.groupScrollSensitivity.visibility = if (type == ControlType.MOUSE_PAD) View.VISIBLE else View.GONE
    }

    private fun refreshModifierOption() {
        if (updating) return
        val custom = ui.checkCustomPayload.isChecked
        val key = ui.spinnerPredefinedKeys.selectedItem as? String ?: ""
        val canBeModifier = selectedType() == ControlType.BUTTON && !custom && key in modifierKeys
        ui.checkIsModifier.isEnabled = canBeModifier
        if (!canBeModifier) ui.checkIsModifier.isChecked = false
    }

    // ------------------------------------------------------------------ action <-> payload

    /** (action, payload) for the button currently described by the panel. */
    private fun buttonAction(): Pair<String, String>? {
        if (ui.checkCustomPayload.isChecked) {
            val ch = ui.editCustomPayload.text.toString()
            return if (ch.isEmpty()) null else "key_press" to gson.toJson(KeyPayload(Key = ch))
        }
        val key = ui.spinnerPredefinedKeys.selectedItem as? String ?: return null
        return if (key.startsWith("MOUSE_")) {
            "mouse_button" to gson.toJson(MousePayload(Button = key.removePrefix("MOUSE_").lowercase()))
        } else {
            "key_press" to gson.toJson(KeyPayload(Key = key))
        }
    }

    private fun refreshLabelHint() {
        if (updating) return
        val base = current ?: return
        val type = selectedType()
        val hint = if (type == ControlType.BUTTON) {
            val (action, payload) = buttonAction() ?: ("" to "")
            base.copy(type = type, name = "", action = action, payload = payload).displayName()
        } else {
            base.copy(type = type, name = "").displayName()
        }
        ui.editControlName.hint = hint
    }

    private fun apply() {
        val control = current ?: return
        control.type = selectedType()
        control.name = if (control.type == ControlType.BUTTON) ui.editControlName.text.toString().trim() else ""
        control.zIndex = ui.stepZIndex.value
        control.isModifier = ui.checkIsModifier.isChecked
        control.sensitivity = sensitivityOf(ui.seekSensitivity.progress)
        control.scrollSensitivity = sensitivityOf(ui.seekScrollSensitivity.progress)

        when (control.type) {
            ControlType.BUTTON -> buttonAction()?.let { (a, p) -> control.action = a; control.payload = p }
            ControlType.MOUSE_PAD, ControlType.GYRO_MOUSE -> control.action = "mouse_move"
            ControlType.KEYBOARD -> control.action = "keyboard_text"
        }
        onApply(control)
        hide()
    }
}
