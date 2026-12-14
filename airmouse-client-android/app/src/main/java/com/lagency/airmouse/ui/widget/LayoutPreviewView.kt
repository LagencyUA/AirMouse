package com.lagency.airmouse.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.lagency.airmouse.models.ControlType
import com.lagency.airmouse.models.LayoutData
import com.lagency.airmouse.ui.ThemeManager

/** Read-only thumbnail of a layout (same grid proportions as the real screen). Used by the import preview. */
class LayoutPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var layout: LayoutData? = null
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = density }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val rect = RectF()

    private fun c(attr: Int) = ThemeManager.color(context, attr)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val m = resources.displayMetrics
        val ratio = (m.heightPixels.toFloat() / m.widthPixels).coerceIn(1.2f, 2.3f)
        setMeasuredDimension(w, (w * ratio * 0.8f).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val data = layout ?: return
        val outline = c(com.google.android.material.R.attr.colorOutline)
        val onSurface = c(com.google.android.material.R.attr.colorOnSurface)

        fill.color = c(com.google.android.material.R.attr.colorSurface)
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), 14 * density, 14 * density, fill)
        stroke.color = outline
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), 14 * density, 14 * density, stroke)

        val cw = width.toFloat() / data.gridWidth
        val ch = height.toFloat() / data.gridHeight
        val gap = 1.5f * density

        data.controls.sortedBy { it.zIndex }.forEach { control ->
            rect.set(
                control.x * cw + gap, control.y * ch + gap,
                (control.x + control.width) * cw - gap, (control.y + control.height) * ch - gap
            )
            fill.color = c(
                when {
                    control.type == ControlType.MOUSE_PAD -> com.google.android.material.R.attr.colorPrimaryContainer
                    control.type == ControlType.KEYBOARD || control.type == ControlType.GYRO_MOUSE -> com.google.android.material.R.attr.colorTertiaryContainer
                    control.isModifier -> com.google.android.material.R.attr.colorSecondaryContainer
                    else -> com.google.android.material.R.attr.colorSurfaceContainerHigh
                }
            )
            canvas.drawRoundRect(rect, 5 * density, 5 * density, fill)
            stroke.color = outline
            canvas.drawRoundRect(rect, 5 * density, 5 * density, stroke)

            // label, only if it fits
            val label = control.displayName()
            text.color = onSurface
            text.textSize = (minOf(rect.height() * 0.38f, 11 * density)).coerceAtLeast(6 * density)
            if (rect.width() > 10 * density && rect.height() > 9 * density) {
                val fit = text.breakText(label, true, rect.width() - 4 * density, null)
                if (fit > 0) {
                    val shown = if (fit < label.length) label.substring(0, fit) else label
                    canvas.drawText(shown, rect.centerX(), rect.centerY() + text.textSize * 0.35f, text)
                }
            }
        }
    }
}
