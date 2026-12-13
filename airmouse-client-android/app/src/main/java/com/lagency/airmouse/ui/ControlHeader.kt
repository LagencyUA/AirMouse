package com.lagency.airmouse.ui

import android.content.res.ColorStateList
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.core.widget.ImageViewCompat
import com.lagency.airmouse.R
import com.lagency.airmouse.databinding.ActivityControlBinding

/**
 * The top bar of the control screen: three floating bubbles per mode.
 *
 *  normal   back (left)  |  layout name (middle)  |  tools (right)
 *           tools opens a tray of round buttons (edit, settings, disconnect) that pops out to the left
 *  edit     cancel (left)  |  widget tools: add, properties, layout settings (middle)  |  save (right)
 *
 * All animation lives here; the activity only reacts to the callbacks.
 */
class ControlHeader(
    private val ui: ActivityControlBinding,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        fun onBackClicked()
        fun onLayoutNameClicked()
        /** Swiped the layout name bubble: +1 = next layout (swipe left), -1 = previous. */
        fun onLayoutSwiped(direction: Int)
        fun onTipsClicked()
        fun onEditClicked()
        fun onSettingsClicked()
        fun onCancelEdit()
        fun onSaveEdit()
        fun onAddWidget()
        fun onWidgetProperties()
        fun onLayoutSettings()
    }

    private val density = ui.root.resources.displayMetrics.density
    private var trayOpen = false
    private var editMode = false
    private var widgetSelected = false

    init {
        ui.btnBack.setOnClickListener { collapseTools(); callbacks.onBackClicked() }
        ui.pillLayoutName.setOnClickListener { collapseTools(); callbacks.onLayoutNameClicked() }
        setupNameSwipe()
        ui.btnTools.setOnClickListener { if (trayOpen) collapseTools() else expandTools() }
        ui.trayScrim.setOnClickListener { collapseTools() }

        ui.btnToolTips.setOnClickListener { collapseTools(); callbacks.onTipsClicked() }
        ui.btnToolEdit.setOnClickListener { collapseTools(); callbacks.onEditClicked() }
        ui.btnToolSettings.setOnClickListener { collapseTools(); callbacks.onSettingsClicked() }

        ui.btnCancelEdit.setOnClickListener { callbacks.onCancelEdit() }
        ui.btnSaveEdit.setOnClickListener { callbacks.onSaveEdit() }
        ui.btnAddElement.setOnClickListener { callbacks.onAddWidget() }
        ui.btnEditElement.setOnClickListener { callbacks.onWidgetProperties() }
        ui.btnLayoutSettings.setOnClickListener { callbacks.onLayoutSettings() }

        tintWidgetButton(false)
    }

    // ------------------------------------------------------------------ state

    /** @param direction +1 / -1 slides the old name out and the new one in; 0 just sets it */
    fun setLayoutName(name: String?, direction: Int = 0) {
        val text = name ?: ui.root.context.getString(R.string.layouts)
        val label = ui.txtLayoutName
        if (direction == 0 || label.text == text) {
            label.text = text
            return
        }
        val d = 18 * density
        label.animate().cancel()
        label.animate().alpha(0f).translationX(-direction * d).setDuration(90).withEndAction {
            label.text = text
            label.translationX = direction * d
            label.animate().alpha(1f).translationX(0f).setDuration(150).setInterpolator(DecelerateInterpolator()).start()
        }.start()
    }

    /**
     * The layout name bubble: tap = layout sheet, swipe left/right = next/previous layout (wraps around).
     * The name follows the finger a little while dragging.
     */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun setupNameSwipe() {
        val context = ui.root.context
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        val threshold = 44 * density
        val maxDrag = 26 * density
        var downX = 0f
        var dragging = false

        ui.pillLayoutName.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    dragging = false
                    v.isPressed = true
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    if (kotlin.math.abs(dx) > slop) dragging = true
                    if (dragging) ui.txtLayoutName.translationX = (dx * 0.45f).coerceIn(-maxDrag, maxDrag)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    val dx = e.rawX - downX
                    ui.txtLayoutName.animate().cancel()
                    ui.txtLayoutName.animate().translationX(0f).setDuration(140).start()
                    if (e.actionMasked == MotionEvent.ACTION_UP) {
                        if (dragging && kotlin.math.abs(dx) > threshold) callbacks.onLayoutSwiped(if (dx < 0) 1 else -1)
                        else if (!dragging) v.performClick()
                    }
                }
            }
            true
        }
    }

    fun setStatus(text: String?, visible: Boolean) {
        ui.txtStatus.text = text
        ui.txtStatus.visibility = if (visible && !text.isNullOrEmpty()) View.VISIBLE else View.GONE
    }

    // ------------------------------------------------------------------ tools tray

    private fun trayButtons(): List<View> =
        listOf(ui.btnToolTips, ui.btnToolEdit, ui.btnToolSettings).filter { it.visibility == View.VISIBLE }

    fun expandTools() {
        if (trayOpen || editMode) return
        trayOpen = true
        ui.trayScrim.visibility = View.VISIBLE

        // The layout name makes room. It must become INVISIBLE, not just transparent: a view with a tooltip
        // keeps consuming touches even when it is not clickable, which used to cover the tray buttons.
        ui.pillLayoutName.animate().cancel()
        ui.pillLayoutName.animate().alpha(0f).scaleX(0.92f).scaleY(0.92f).setStartDelay(0).setDuration(140)
            .withEndAction { if (trayOpen) ui.pillLayoutName.visibility = View.INVISIBLE }.start()

        ui.trayTools.visibility = View.VISIBLE
        // bubbles pop out one after another, starting with the one next to the tools button
        trayButtons().reversed().forEachIndexed { i, v ->
            v.animate().cancel()
            v.alpha = 0f
            v.translationX = 28 * density
            v.scaleX = 0.6f
            v.scaleY = 0.6f
            v.animate().alpha(1f).translationX(0f).scaleX(1f).scaleY(1f)
                .setStartDelay(i * 45L).setDuration(240)
                .setInterpolator(OvershootInterpolator(1.2f)).start()
        }
        swapToolsIcon(open = true)
    }

    fun collapseTools(animate: Boolean = true) {
        if (!trayOpen) return
        trayOpen = false
        ui.trayScrim.visibility = View.GONE

        val buttons = trayButtons()
        buttons.forEachIndexed { i, v ->
            v.animate().cancel()
            if (!animate) {
                v.alpha = 0f
                return@forEachIndexed
            }
            val last = i == buttons.lastIndex
            v.animate().alpha(0f).translationX(20 * density).scaleX(0.7f).scaleY(0.7f)
                .setStartDelay(i * 25L).setDuration(140)
                .withEndAction { if (last && !trayOpen) ui.trayTools.visibility = View.INVISIBLE }
                .start()
        }
        if (!animate || buttons.isEmpty()) ui.trayTools.visibility = View.INVISIBLE

        ui.pillLayoutName.animate().cancel()
        ui.pillLayoutName.visibility = View.VISIBLE
        ui.pillLayoutName.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setStartDelay(if (animate) 80 else 0).setDuration(if (animate) 180 else 0).start()
        swapToolsIcon(open = false)
    }

    private fun swapToolsIcon(open: Boolean) {
        val button = ui.btnTools
        button.animate().cancel()
        button.setImageResource(if (open) R.drawable.ic_close else R.drawable.ic_more)
        button.rotation = if (open) -90f else 90f
        button.animate().rotation(0f).setDuration(220).setInterpolator(DecelerateInterpolator()).start()
    }

    // ------------------------------------------------------------------ mode switch

    fun setEditMode(edit: Boolean) {
        if (edit == editMode) return
        editMode = edit
        collapseTools(animate = false)

        val outgoing: View = if (edit) ui.headerNormal else ui.headerEdit
        val incoming: View = if (edit) ui.headerEdit else ui.headerNormal
        outgoing.animate().cancel()
        incoming.animate().cancel()

        outgoing.animate().alpha(0f).translationY(-10 * density).setStartDelay(0).setDuration(120)
            .withEndAction {
                if (editMode == edit) { // not toggled again in the meantime
                    outgoing.visibility = View.GONE
                    outgoing.alpha = 1f
                    outgoing.translationY = 0f
                }
            }.start()

        incoming.alpha = 0f
        incoming.translationY = 10 * density
        incoming.visibility = View.VISIBLE
        incoming.animate().alpha(1f).translationY(0f).setStartDelay(90).setDuration(220)
            .setInterpolator(DecelerateInterpolator()).start()
    }

    /** First appearance of the screen: the three bubbles slide down one after another. */
    fun playEntrance() {
        listOf<View>(ui.btnBack, ui.pillLayoutName, ui.btnTools).forEachIndexed { i, v ->
            v.alpha = 0f
            v.translationY = -16 * density
            v.animate().alpha(1f).translationY(0f).setStartDelay(60L + i * 70L).setDuration(260)
                .setInterpolator(DecelerateInterpolator()).start()
        }
    }

    // ------------------------------------------------------------------ edit mode: widget selection

    fun setWidgetSelected(selected: Boolean) {
        if (selected == widgetSelected) return
        widgetSelected = selected
        ui.btnEditElement.isEnabled = selected
        tintWidgetButton(selected)
        ui.btnEditElement.animate().cancel()
        ui.btnEditElement.animate().alpha(if (selected) 1f else 0.4f).setDuration(150).start()
        if (selected) {
            // small "pop" so the user notices that the properties became available
            ui.btnEditElement.animate().scaleX(1.25f).scaleY(1.25f).setDuration(110)
                .withEndAction { ui.btnEditElement.animate().scaleX(1f).scaleY(1f).setDuration(140).start() }.start()
        }
    }

    private fun tintWidgetButton(selected: Boolean) {
        val attr = if (selected) androidx.appcompat.R.attr.colorPrimary else com.google.android.material.R.attr.colorOnSurface
        ImageViewCompat.setImageTintList(ui.btnEditElement, ColorStateList.valueOf(ThemeManager.color(ui.root.context, attr)))
    }
}
