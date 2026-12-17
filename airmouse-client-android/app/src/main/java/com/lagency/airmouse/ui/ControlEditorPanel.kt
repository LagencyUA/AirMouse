package com.lagency.airmouse.ui

import android.animation.ValueAnimator
import android.graphics.Color
import android.graphics.Typeface
import android.text.Editable
import android.text.TextWatcher
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.lagency.airmouse.R
import com.lagency.airmouse.databinding.ViewControlEditorBinding
import com.lagency.airmouse.models.ControlElement
import com.lagency.airmouse.models.ControlType
import com.lagency.airmouse.models.KeyPayload
import com.lagency.airmouse.models.MousePayload
import com.lagency.airmouse.util.Json
import com.lagency.airmouse.util.KeyComboPolicy

/**
 * Property panel of one widget. Parameters are grouped in separate cards (widget, action, sensitivity,
 * position and size, layer). The panel slides up from the bottom, can be resized by dragging the handle at its
 * top edge, and can be expanded to full screen.
 */
class ControlEditorPanel(
    private val ui: ViewControlEditorBinding,
    private val onApply: (ControlElement) -> Unit,
    private val onDelete: (ControlElement) -> Unit,
    private val onHidden: () -> Unit = {}
) {
    private val gson = Json.gson
    private val context = ui.root.context
    private val density = context.resources.displayMetrics.density
    private var current: ControlElement? = null
    private var updating = false
    private var gridWidth = 12
    private var gridHeight = 20

    private val types = ControlType.values().toList()
    private val typeTitles = listOf(R.string.type_button, R.string.type_touchpad, R.string.type_keyboard, R.string.type_gyro)
        .map { context.getString(it) }

    private val keyGroups = listOf(
        R.string.keys_common to listOf("ENTER", "ESC", "SPACE", "TAB", "BACKSPACE"),
        R.string.keys_mouse to listOf("MOUSE_LEFT", "MOUSE_RIGHT", "MOUSE_MIDDLE", "MOUSE_X1", "MOUSE_X2"),
        R.string.keys_modifiers to listOf("CTRL", "RCTRL", "SHIFT", "RSHIFT", "ALT", "RALT", "WIN", "CAPSLOCK", "NUMLOCK"),
        R.string.keys_function to (1..12).map { "F$it" },
        R.string.keys_arrows to listOf("LEFT", "UP", "RIGHT", "DOWN"),
        R.string.keys_special to listOf("PRINTSCREEN", "SCROLLLOCK", "PAUSE", "INSERT", "DELETE", "HOME", "END", "PAGEUP", "PAGEDOWN"),
        R.string.keys_media to listOf("VOLUME_MUTE", "VOLUME_DOWN", "VOLUME_UP", "MEDIA_NEXT_TRACK", "MEDIA_PREV_TRACK", "MEDIA_STOP", "MEDIA_PLAY_PAUSE")
    )
    private val keyEntries: List<String> =
        keyGroups.flatMap { (group, keys) -> listOf("--- ${context.getString(group).uppercase()} ---") + keys }
    /** Main keys of a key combination: letters, digits and the named keys (no mouse buttons, no modifiers). */
    private val comboKeyEntries: List<String> =
        ('A'..'Z').map { it.toString() } + ('0'..'9').map { it.toString() } +
            keyGroups.filter { it.first != R.string.keys_mouse && it.first != R.string.keys_modifiers }.flatMap { it.second }
    private val comboChips get() = listOf(ui.chipComboCtrl, ui.chipComboShift, ui.chipComboAlt, ui.chipComboWin)

    /** Per modifier (order of KeyComboPolicy.MODIFIERS): 0 off, 1 any, 2 left, 3 right. A tap on the chip cycles. */
    private val modifierStates = IntArray(KeyComboPolicy.MODIFIERS.size)
    private val modifierKeys = setOf("CTRL", "RCTRL", "SHIFT", "RSHIFT", "ALT", "RALT", "WIN", "CAPSLOCK", "NUMLOCK")

    // panel size state (kept while the activity lives, so the panel opens the way the user left it)
    private var shown = false
    private var fullscreen = false
    private var normalHeight = 0
    val isVisible: Boolean get() = shown

    init {
        setupSpinners()
        setupListeners()
        setupSteppers()
        setupResize()
    }

    // ------------------------------------------------------------------ show / hide

    fun show(control: ControlElement, gridWidth: Int, gridHeight: Int) {
        updating = true
        current = control
        this.gridWidth = gridWidth
        this.gridHeight = gridHeight

        if (!shown) {
            shown = true
            ui.root.animate().cancel()
            applySavedHeight()
            ui.root.visibility = View.VISIBLE
            // slide up from the bottom edge
            ui.root.translationY = context.resources.displayMetrics.heightPixels * 0.5f
            ui.root.animate().translationY(0f).setDuration(260).setStartDelay(0)
                .setInterpolator(DecelerateInterpolator()).start()
        }

        ui.spinnerControlType.setSelection(types.indexOf(control.type))
        ui.editControlName.setText(control.name)
        setSlider(ui.seekSensitivity, ui.txtSensitivity, R.string.prop_move_sens_value, control.sensitivity)
        setSlider(ui.seekScrollSensitivity, ui.txtScrollSensitivity, R.string.prop_scroll_sens_value, control.scrollSensitivity)
        ui.seekGyroSmoothing.value = control.smoothing.coerceIn(0, 10).toFloat()
        ui.txtGyroSmoothing.text = smoothingLabel(control.smoothing)

        ui.stepZIndex.value = control.zIndex
        ui.stepW.min = 1; ui.stepH.min = 1
        ui.stepW.max = gridWidth; ui.stepH.max = gridHeight
        ui.stepW.value = control.width
        ui.stepH.value = control.height
        ui.stepX.min = 0; ui.stepY.min = 0
        ui.stepX.max = gridWidth - control.width
        ui.stepY.max = gridHeight - control.height
        ui.stepX.value = control.x
        ui.stepY.value = control.y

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
            .setInterpolator(AccelerateInterpolator())
            .withEndAction { if (!shown) ui.root.visibility = View.GONE }.start()
        onHidden()
    }

    private fun loadButtonAction(control: ControlElement) {
        ui.checkCustomPayload.isChecked = false
        ui.editCustomPayload.setText("")
        ui.checkKeyCombo.isChecked = control.action == "key_combo"
        if (control.action == "key_combo") {
            loadCombo(control)
            ui.checkIsModifier.isChecked = false
            showComboGroup(true)
            return
        }
        showComboGroup(false)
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

    // ------------------------------------------------------------------ key combination

    private fun loadCombo(control: ControlElement) {
        val keys = try { gson.fromJson(control.payload, KeyPayload::class.java).Keys.orEmpty() } catch (e: Exception) { emptyList() }
        KeyComboPolicy.MODIFIERS.forEachIndexed { i, base -> modifierStates[i] = KeyComboPolicy.modifierState(keys, base) }
        val main = keys.lastOrNull { !KeyComboPolicy.isModifier(it) }
        // position 0 of the spinner is "no key" (modifiers only, for example Right Ctrl + Right Shift)
        ui.spinnerComboKey.setSelection(if (main == null) 0 else comboKeyEntries.indexOf(main.uppercase()) + 1)
        comboChips.indices.forEach { updateChip(it) }
        refreshComboState()
    }

    private fun showComboGroup(on: Boolean) {
        ui.groupKeyCombo.visibility = if (on) View.VISIBLE else View.GONE
        ui.groupSingleKey.visibility = if (on) View.GONE else View.VISIBLE
        ui.checkIsModifier.visibility = if (on) View.GONE else View.VISIBLE
        ui.txtModifierHint.visibility = if (on) View.GONE else View.VISIBLE
    }

    /** Keys of the combination described by the chips and the spinner: modifiers first, then the main key. */
    private fun comboKeys(): List<String> {
        val modifiers = KeyComboPolicy.MODIFIERS.indices.mapNotNull { KeyComboPolicy.modifierName(KeyComboPolicy.MODIFIERS[it], modifierStates[it]) }
        val position = ui.spinnerComboKey.selectedItemPosition
        return if (position <= 0) modifiers else modifiers + comboKeyEntries[position - 1]
    }

    /** Text and checked state of a modifier chip follow its state (off / any / left / right). */
    private fun updateChip(index: Int) {
        val chip = comboChips[index]
        val base = KeyComboPolicy.MODIFIERS[index].lowercase().replaceFirstChar(Char::uppercase)
        chip.text = when (modifierStates[index]) {
            2 -> context.getString(R.string.combo_left, base)
            3 -> context.getString(R.string.combo_right, base)
            else -> base
        }
        chip.isChecked = modifierStates[index] != 0
    }

    /** null = fine, otherwise the text that explains what is wrong. */
    private fun comboProblem(): String? {
        val keys = comboKeys()
        if (keys.size < 2) return context.getString(R.string.combo_need_modifier)
        return if (KeyComboPolicy.isAllowed(keys)) null else context.getString(R.string.combo_blocked)
    }

    private fun refreshComboState() {
        // at most MAX_KEYS - 1 modifiers: one more key is always the main key
        val chosen = modifierStates.count { it != 0 }
        val full = chosen >= KeyComboPolicy.MAX_KEYS - 1
        comboChips.forEachIndexed { i, chip -> chip.isEnabled = modifierStates[i] != 0 || !full }

        val problem = comboProblem()
        val preview = comboKeys().joinToString(" + ") { KeyComboPolicy.short(it) }
        ui.txtComboPreview.text = problem ?: preview
        // warning red (readable on light and dark); colorError is not part of the Material R class of this project
        ui.txtComboPreview.setTextColor(
            if (problem != null) 0xFFE5484D.toInt()
            else com.google.android.material.color.MaterialColors.getColor(
                ui.txtComboPreview, com.google.android.material.R.attr.colorOnSurfaceVariant
            )
        )
    }

    // ------------------------------------------------------------------ resize / full screen

    private fun parentHeight(): Int = (ui.root.parent as? View)?.height ?: context.resources.displayMetrics.heightPixels

    private fun minHeight() = (260 * density).toInt()

    private fun setPanelHeight(h: Int) {
        val lp = ui.root.layoutParams
        lp.height = h
        ui.root.layoutParams = lp
    }

    private fun applySavedHeight() {
        val parent = parentHeight()
        if (normalHeight == 0) normalHeight = (parent * 0.58f).toInt()
        setPanelHeight(if (fullscreen) parent else normalHeight.coerceIn(minHeight(), parent))
        updateFullscreenButton()
    }

    private fun updateFullscreenButton() {
        ui.btnFullscreenEditor.setImageResource(if (fullscreen) R.drawable.ic_fullscreen_exit else R.drawable.ic_fullscreen)
        val description = context.getString(if (fullscreen) R.string.panel_restore else R.string.panel_fullscreen)
        ui.btnFullscreenEditor.contentDescription = description
        ui.btnFullscreenEditor.tooltipText = description
    }

    private fun animateHeightTo(target: Int) {
        val from = ui.root.height
        ValueAnimator.ofInt(from, target).apply {
            duration = 240
            interpolator = DecelerateInterpolator()
            addUpdateListener { setPanelHeight(it.animatedValue as Int) }
        }.start()
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun setupResize() {
        var startY = 0f
        var startHeight = 0
        ui.handleArea.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startY = e.rawY
                    startHeight = ui.root.height
                }
                MotionEvent.ACTION_MOVE -> {
                    val parent = parentHeight()
                    val h = (startHeight - (e.rawY - startY)).toInt().coerceIn((120 * density).toInt(), parent)
                    setPanelHeight(h)
                    val nowFull = h >= parent - (6 * density)
                    if (nowFull != fullscreen) {
                        fullscreen = nowFull
                        updateFullscreenButton()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val h = ui.root.height
                    if (h < minHeight() * 0.75f) {
                        hide() // dragged all the way down: close
                    } else if (!fullscreen) {
                        normalHeight = h.coerceAtLeast(minHeight())
                        if (h < minHeight()) animateHeightTo(minHeight())
                    }
                }
            }
            true
        }

        ui.btnFullscreenEditor.setOnClickListener {
            fullscreen = !fullscreen
            updateFullscreenButton()
            animateHeightTo(if (fullscreen) parentHeight() else normalHeight.coerceIn(minHeight(), parentHeight()))
        }
    }

    // ------------------------------------------------------------------ setup

    private fun setupSpinners() {
        ui.spinnerControlType.adapter = ArrayAdapter(context, android.R.layout.simple_spinner_item, typeTitles).also {
            it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }

        val keyAdapter = object : ArrayAdapter<String>(context, android.R.layout.simple_spinner_item, keyEntries) {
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

    private fun setupSteppers() {
        ui.stepZIndex.min = 0
        ui.stepZIndex.max = 100
        // x and width limit each other (and y / height): keep the maxima consistent while the user steps
        ui.stepW.onChanged = { w -> ui.stepX.max = gridWidth - w }
        ui.stepX.onChanged = { x -> ui.stepW.max = gridWidth - x }
        ui.stepH.onChanged = { h -> ui.stepY.max = gridHeight - h }
        ui.stepY.onChanged = { y -> ui.stepH.max = gridHeight - y }
    }

    private fun setupListeners() {
        ui.spinnerControlType.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                showSectionsFor(types[position]); refreshModifierOption(); refreshLabelHint()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        ui.spinnerComboKey.adapter = ArrayAdapter(
            context, android.R.layout.simple_spinner_item, listOf(context.getString(R.string.combo_no_key)) + comboKeyEntries
        )
            .also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        ui.spinnerComboKey.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                refreshComboState(); refreshLabelHint()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        comboChips.forEachIndexed { i, chip ->
            chip.setOnClickListener {
                modifierStates[i] = (modifierStates[i] + 1) % 4
                updateChip(i)
                refreshComboState(); refreshLabelHint()
            }
        }
        ui.checkKeyCombo.setOnCheckedChangeListener { _, checked ->
            showComboGroup(checked)
            if (checked) refreshComboState()
            refreshModifierOption(); refreshLabelHint()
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

        ui.seekSensitivity.addOnChangeListener { _, value, _ ->
            ui.txtSensitivity.text = context.getString(R.string.prop_move_sens_value, value)
        }
        ui.seekScrollSensitivity.addOnChangeListener { _, value, _ ->
            ui.txtScrollSensitivity.text = context.getString(R.string.prop_scroll_sens_value, value)
        }
        ui.seekGyroSmoothing.addOnChangeListener { _, value, _ ->
            ui.txtGyroSmoothing.text = smoothingLabel(value.toInt())
        }

        ui.btnCloseEditor.setOnClickListener { hide() }
        ui.btnSaveControl.setOnClickListener { apply() }
        ui.btnDeleteControl.setOnClickListener {
            val control = current ?: return@setOnClickListener
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.delete_widget_title)
                .setMessage(context.getString(R.string.delete_widget_message, control.displayName()))
                .setPositiveButton(R.string.delete) { _, _ -> onDelete(control); hide() }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun setSlider(slider: com.google.android.material.slider.Slider, label: TextView, format: Int, value: Float) {
        // the slider only accepts multiples of its step inside its range
        val snapped = (Math.round(value / 0.25f) * 0.25f).coerceIn(0.25f, 2.0f)
        slider.value = snapped
        label.text = context.getString(format, snapped)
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
        ui.groupGyroSmoothing.visibility = if (type == ControlType.GYRO_MOUSE) View.VISIBLE else View.GONE
    }

    private fun smoothingLabel(level: Int): String =
        if (level <= 0) context.getString(R.string.prop_gyro_smooth_off) else context.getString(R.string.prop_gyro_smooth_value, level)

    private fun refreshModifierOption() {
        if (updating) return
        val custom = ui.checkCustomPayload.isChecked
        val key = ui.spinnerPredefinedKeys.selectedItem as? String ?: ""
        val canBeModifier = selectedType() == ControlType.BUTTON && !custom && !ui.checkKeyCombo.isChecked && key in modifierKeys
        ui.checkIsModifier.isEnabled = canBeModifier
        if (!canBeModifier) ui.checkIsModifier.isChecked = false
    }

    // ------------------------------------------------------------------ action <-> payload

    /** (action, payload) for the button currently described by the panel. */
    private fun buttonAction(): Pair<String, String>? {
        if (ui.checkKeyCombo.isChecked) {
            val keys = comboKeys()
            return "key_combo" to gson.toJson(KeyPayload(Keys = keys, State = "press"))
        }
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
        // Not editControlName.hint: the field already has the floating label of its TextInputLayout, and a second
        // hint drawn by the EditText itself was shown on top of it while the field was empty and not focused.
        ui.tilControlName.helperText = context.getString(R.string.prop_label_auto, hint)
    }

    private fun apply() {
        if (selectedType() == ControlType.BUTTON && ui.checkKeyCombo.isChecked) {
            comboProblem()?.let { // a blocked or incomplete combination is never saved
                android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show()
                return
            }
        }
        val control = current ?: return
        control.type = selectedType()
        control.name = if (control.type == ControlType.BUTTON) ui.editControlName.text.toString().trim() else ""
        control.zIndex = ui.stepZIndex.value
        control.isModifier = ui.checkIsModifier.isChecked
        control.sensitivity = ui.seekSensitivity.value
        control.scrollSensitivity = ui.seekScrollSensitivity.value
        control.smoothing = if (control.type == ControlType.GYRO_MOUSE) ui.seekGyroSmoothing.value.toInt() else 0

        control.width = ui.stepW.value.coerceIn(1, gridWidth)
        control.height = ui.stepH.value.coerceIn(1, gridHeight)
        control.x = ui.stepX.value.coerceIn(0, gridWidth - control.width)
        control.y = ui.stepY.value.coerceIn(0, gridHeight - control.height)

        when (control.type) {
            ControlType.BUTTON -> buttonAction()?.let { (a, p) -> control.action = a; control.payload = p }
            ControlType.MOUSE_PAD, ControlType.GYRO_MOUSE -> control.action = "mouse_move"
            ControlType.KEYBOARD -> control.action = "keyboard_text"
        }
        onApply(control)
        hide()
    }
}
