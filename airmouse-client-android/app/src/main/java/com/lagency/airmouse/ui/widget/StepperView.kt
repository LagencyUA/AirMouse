package com.lagency.airmouse.ui.widget

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.lagency.airmouse.R

/**
 * [-] 12 [+] number stepper with icon buttons (the old "-" / "+" text buttons were clipped by the button
 * padding and showed nothing) and press-and-hold auto repeat.
 */
class StepperView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    var min = 0
    var max = 100
    var onChanged: ((Int) -> Unit)? = null

    var value: Int = 0
        set(v) {
            field = v.coerceIn(min, max)
            valueText.text = field.toString()
            minusButton.isEnabled = field > min
            plusButton.isEnabled = field < max
        }

    private val handler = Handler(Looper.getMainLooper())
    private val valueText = TextView(context)
    private val minusButton = iconButton(R.drawable.ic_minus, -1, context.getString(R.string.stepper_decrease))
    private val plusButton = iconButton(R.drawable.ic_plus, +1, context.getString(R.string.stepper_increase))

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val d = resources.displayMetrics.density

        valueText.apply {
            gravity = Gravity.CENTER
            textSize = 18f
            minWidth = (56 * d).toInt()
            setTextColor(com.lagency.airmouse.ui.ThemeManager.color(context, com.google.android.material.R.attr.colorOnSurface))
        }
        addView(minusButton)
        addView(valueText, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(plusButton)
        value = value
    }

    private fun iconButton(icon: Int, delta: Int, description: String): MaterialButton {
        val d = resources.displayMetrics.density
        return MaterialButton(context, null, com.google.android.material.R.attr.materialIconButtonOutlinedStyle).apply {
            setIconResource(icon)
            contentDescription = description
            layoutParams = LayoutParams((48 * d).toInt(), (48 * d).toInt())
            // press once = one step, keep holding = repeat
            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> if (isEnabled) {
                        step(delta)
                        handler.postDelayed(repeat(delta), 400)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> handler.removeCallbacksAndMessages(null)
                }
                false // let the button show its pressed state
            }
        }
    }

    private fun repeat(delta: Int): Runnable = object : Runnable {
        override fun run() {
            step(delta)
            handler.postDelayed(this, 70)
        }
    }

    private fun step(delta: Int) {
        val before = value
        value = before + delta
        if (value != before) onChanged?.invoke(value)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }
}
