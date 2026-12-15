package com.lagency.airmouse.ui.tips

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.animation.LinearInterpolator
import com.lagency.airmouse.R
import com.lagency.airmouse.ui.ThemeManager
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Small looping vector animation that explains one gesture: a rounded rectangle is the touchpad (or a
 * button), circles are fingers, arrows show the direction and a trail of dots shows the movement.
 * Everything is drawn with the current theme colours, no bitmaps.
 */
class GestureDiagramView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    enum class Gesture { MOVE, TWO_TAP, DRAG, ASSIST, SCROLL_V, SCROLL_H, PINCH, SWIPE3, GYRO, MODIFIER }

    var gesture: Gesture = Gesture.MOVE
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private var t = 0f
    private val pad = RectF()
    private var fingerR = 0f

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2800
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            t = it.animatedValue as Float
            invalidate()
        }
    }

    private val primary = ThemeManager.color(context, androidx.appcompat.R.attr.colorPrimary)
    private val onPrimary = ThemeManager.color(context, com.google.android.material.R.attr.colorOnPrimary)
    private val container = ThemeManager.color(context, com.google.android.material.R.attr.colorSurfaceContainerHighest)
    private val outline = ThemeManager.color(context, com.google.android.material.R.attr.colorOutline)
    private val textColor = ThemeManager.color(context, com.google.android.material.R.attr.colorOnSurfaceVariant)

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        // SP -> px through the platform: scaledDensity is deprecated (it ignores non-linear font scaling)
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, resources.displayMetrics)
        color = textColor
    }
    private val path = Path()

    // ------------------------------------------------------------------ lifecycle

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        pad.set(w * 0.06f, h * 0.06f, w * 0.94f, h * 0.94f)
        fingerR = pad.height() * 0.095f
    }

    // ------------------------------------------------------------------ drawing

    override fun onDraw(canvas: Canvas) {
        when (gesture) {
            Gesture.GYRO -> drawGyro(canvas)
            Gesture.MODIFIER -> drawModifier(canvas)
            else -> {
                drawPad(canvas)
                when (gesture) {
                    Gesture.MOVE -> drawMove(canvas)
                    Gesture.TWO_TAP -> drawTwoTap(canvas)
                    Gesture.DRAG -> drawDrag(canvas)
                    Gesture.ASSIST -> drawAssist(canvas)
                    Gesture.SCROLL_V -> drawScroll(canvas, vertical = true)
                    Gesture.SCROLL_H -> drawScroll(canvas, vertical = false)
                    Gesture.PINCH -> drawPinch(canvas)
                    Gesture.SWIPE3 -> drawSwipe3(canvas)
                    else -> {}
                }
            }
        }
    }

    private fun drawPad(canvas: Canvas) {
        val r = min(pad.width(), pad.height()) * 0.12f
        fillPaint.color = container
        canvas.drawRoundRect(pad, r, r, fillPaint)
        linePaint.color = outline
        linePaint.alpha = 160
        canvas.drawRoundRect(pad, r, r, linePaint)
    }

    private fun drawMove(canvas: Canvas) {
        val a = pt(0.22f, 0.72f)
        val b = pt(0.78f, 0.30f)
        arrow(canvas, a, b, 0.3f)
        val p = seg(t, 0.08f, 0.78f)
        val alpha = fade(t, 0.08f, 0.88f, 1f)
        trail(canvas, a, b, p, alpha)
        val pos = lerp(a, b, p)
        finger(canvas, pos[0], pos[1], alpha)
    }

    private fun drawTwoTap(canvas: Canvas) {
        val phase = tapPhase(t)
        for (u in floatArrayOf(0.42f, 0.58f)) {
            val c = pt(u, 0.5f)
            finger(canvas, c[0], c[1], phase.alpha, phase.scale, phase.pressed)
            ripple(canvas, c[0], c[1], phase.ripple)
        }
    }

    private fun drawDrag(canvas: Canvas) {
        val a = pt(0.25f, 0.66f)
        val b = pt(0.75f, 0.34f)
        arrow(canvas, a, b, 0.25f)
        val alpha = fade(t, 0.04f, 0.93f, 1f)
        val hold = seg(t, 0.05f, 0.4f)
        val move = seg(t, 0.46f, 0.9f)
        val pos = lerp(a, b, move)

        if (move > 0f) trail(canvas, a, b, move, alpha)
        if (move == 0f) {
            // the hold ring fills while the finger rests
            linePaint.color = primary
            linePaint.alpha = (255 * alpha).toInt()
            val r = fingerR * 1.6f
            canvas.drawArc(RectF(pos[0] - r, pos[1] - r, pos[0] + r, pos[1] + r), -90f, 360f * hold, false, linePaint)
        }
        finger(canvas, pos[0], pos[1], alpha, 1f, pressed = hold >= 1f)
    }

    private fun drawAssist(canvas: Canvas) {
        val a = pt(0.18f, 0.72f)
        val b = pt(0.6f, 0.32f)
        arrow(canvas, a, b, 0.25f)
        val p = seg(t, 0.04f, 0.86f)
        val alpha = fade(t, 0.04f, 0.9f, 1f)
        trail(canvas, a, b, p, alpha)
        val pos = lerp(a, b, p)
        finger(canvas, pos[0], pos[1], alpha)

        // the second finger taps while the first one is moving
        val tap = seg(t, 0.42f, 0.5f) * (1f - seg(t, 0.68f, 0.78f))
        val c = pt(0.82f, 0.66f)
        if (tap > 0f) finger(canvas, c[0], c[1], tap, 1f, pressed = true)
        ripple(canvas, c[0], c[1], seg(t, 0.48f, 0.8f))
    }

    private fun drawScroll(canvas: Canvas, vertical: Boolean) {
        val p = seg(t, 0.1f, 0.85f)
        val alpha = fade(t, 0.1f, 0.88f, 1f)
        val (from, to) = if (vertical) 0.7f to 0.3f else 0.3f to 0.7f
        val v = from + (to - from) * p
        val lanes = floatArrayOf(0.42f, 0.58f)

        // double headed arrow beside the fingers
        if (vertical) {
            val x = pt(0.84f, 0.5f)[0]
            arrow(canvas, floatArrayOf(x, pt(0f, 0.8f)[1]), floatArrayOf(x, pt(0f, 0.2f)[1]), 0.35f, both = true)
        } else {
            val y = pt(0.5f, 0.86f)[1]
            arrow(canvas, floatArrayOf(pt(0.2f, 0f)[0], y), floatArrayOf(pt(0.8f, 0f)[0], y), 0.35f, both = true)
        }

        for (lane in lanes) {
            val start = if (vertical) pt(lane, from) else pt(from, lane)
            val end = if (vertical) pt(lane, to) else pt(to, lane)
            trail(canvas, start, end, p, alpha, small = true)
            val pos = if (vertical) pt(lane, v) else pt(v, lane)
            finger(canvas, pos[0], pos[1], alpha)
        }
    }

    private fun drawPinch(canvas: Canvas) {
        val c = pt(0.5f, 0.5f)
        val unit = min(pad.width(), pad.height())
        val dx = cos(PI / 4).toFloat()
        val dy = -sin(PI / 4).toFloat()
        val near = unit * 0.10f
        val far = unit * 0.36f
        val p = seg(t, 0.1f, 0.8f)
        val k = near + (far - near) * p
        val alpha = fade(t, 0.1f, 0.88f, 1f)

        // outward arrows
        for (s in floatArrayOf(-1f, 1f)) {
            val a = floatArrayOf(c[0] + s * dx * unit * 0.14f, c[1] + s * dy * unit * 0.14f)
            val b = floatArrayOf(c[0] + s * dx * unit * 0.42f, c[1] + s * dy * unit * 0.42f)
            arrow(canvas, a, b, 0.3f)
            val pos = floatArrayOf(c[0] + s * dx * k, c[1] + s * dy * k)
            trail(canvas, floatArrayOf(c[0] + s * dx * near, c[1] + s * dy * near), floatArrayOf(c[0] + s * dx * far, c[1] + s * dy * far), p, alpha, small = true)
            finger(canvas, pos[0], pos[1], alpha)
        }
    }

    private fun drawSwipe3(canvas: Canvas) {
        val p = seg(t, 0.1f, 0.8f)
        val alpha = fade(t, 0.1f, 0.88f, 1f)
        val a = pt(0.22f, 0.5f)
        val b = pt(0.74f, 0.5f)
        arrow(canvas, pt(0.2f, 0.9f), pt(0.8f, 0.9f), 0.35f)
        for (v in floatArrayOf(0.28f, 0.5f, 0.72f)) {
            val start = floatArrayOf(a[0], pt(0f, v)[1])
            val end = floatArrayOf(b[0], pt(0f, v)[1])
            trail(canvas, start, end, p, alpha, small = true)
            val pos = lerp(start, end, p)
            finger(canvas, pos[0], pos[1], alpha)
        }
    }

    private fun drawGyro(canvas: Canvas) {
        val bw = pad.width() * 0.5f
        val bh = pad.height() * 0.36f
        val cx = pad.centerX()
        val cy = pad.top + pad.height() * 0.38f
        val button = RectF(cx - bw / 2, cy - bh / 2, cx + bw / 2, cy + bh / 2)
        val radius = bh * 0.3f

        // first tap switches the pointer on, the second one off
        val pressedAmount = maxOf(
            seg(t, 0.1f, 0.18f) * (1f - seg(t, 0.28f, 0.34f)),
            seg(t, 0.58f, 0.64f) * (1f - seg(t, 0.74f, 0.8f))
        )
        val active = seg(t, 0.2f, 0.26f) * (1f - seg(t, 0.66f, 0.72f))

        fillPaint.color = primary
        fillPaint.alpha = (50 + 190 * maxOf(active, pressedAmount * 0.6f)).toInt()
        canvas.drawRoundRect(button, radius, radius, fillPaint)
        linePaint.color = primary
        linePaint.alpha = 255
        canvas.drawRoundRect(button, radius, radius, linePaint)
        textPaint.color = if (active > 0.5f) onPrimary else textColor
        drawFitText(canvas, context.getString(R.string.diagram_gyro), cx, cy + textPaint.textSize * 0.35f, bw * 0.9f)

        val fx = cx + bw * 0.2f
        val fy = cy + bh * 0.25f
        val second = t >= 0.46f
        val a = if (!second) seg(t, 0.02f, 0.1f) * (1f - seg(t, 0.38f, 0.45f))
        else seg(t, 0.48f, 0.56f) * (1f - seg(t, 0.9f, 0.97f))
        finger(canvas, fx, fy, a, 1f, pressed = pressedAmount > 0.5f)
        ripple(canvas, fx, fy, if (!second) seg(t, 0.14f, 0.44f) else seg(t, 0.6f, 0.9f))

        textPaint.color = textColor
        drawFitText(
            canvas,
            context.getString(if (second) R.string.diagram_gyro_off else R.string.diagram_gyro_on),
            cx, pad.bottom - pad.height() * 0.1f, pad.width() * 0.9f
        )
    }

    private fun drawModifier(canvas: Canvas) {
        val bw = pad.width() * 0.3f
        val bh = pad.height() * 0.36f
        val cy = pad.top + pad.height() * 0.42f
        val shift = RectF(pad.left + pad.width() * 0.14f, cy - bh / 2, pad.left + pad.width() * 0.14f + bw, cy + bh / 2)
        val key = RectF(pad.right - pad.width() * 0.14f - bw, cy - bh / 2, pad.right - pad.width() * 0.14f, cy + bh / 2)
        val radius = bh * 0.28f

        val shiftOn = seg(t, 0.14f, 0.2f) * (1f - seg(t, 0.95f, 1f))
        val keyFlash = seg(t, 0.6f, 0.64f) * (1f - seg(t, 0.74f, 0.82f))

        drawKey(canvas, shift, radius, "Shift", shiftOn)
        drawKey(canvas, key, radius, "A", keyFlash)

        // finger: tap Shift, travel to A, tap A
        val s = floatArrayOf(shift.centerX(), shift.centerY() + bh * 0.15f)
        val k = floatArrayOf(key.centerX(), key.centerY() + bh * 0.15f)
        val travel = seg(t, 0.36f, 0.54f)
        val pos = lerp(s, k, travel)
        val alpha = seg(t, 0.02f, 0.1f) * (1f - seg(t, 0.84f, 0.92f))
        val pressed = (t in 0.12f..0.3f) || (t in 0.58f..0.76f)
        finger(canvas, pos[0], pos[1], alpha, 1f, pressed)
        ripple(canvas, s[0], s[1], seg(t, 0.14f, 0.34f))
        ripple(canvas, k[0], k[1], seg(t, 0.6f, 0.8f))
        textPaint.color = textColor
        drawFitText(canvas, context.getString(R.string.diagram_modifier), pad.centerX(), pad.bottom - pad.height() * 0.1f, pad.width() * 0.9f)
    }

    private fun drawKey(canvas: Canvas, r: RectF, radius: Float, label: String, on: Float) {
        fillPaint.color = primary
        fillPaint.alpha = (50 + 190 * on).toInt()
        canvas.drawRoundRect(r, radius, radius, fillPaint)
        linePaint.color = primary
        linePaint.alpha = 255
        canvas.drawRoundRect(r, radius, radius, linePaint)
        textPaint.color = if (on > 0.5f) onPrimary else textColor
        drawFitText(canvas, label, r.centerX(), r.centerY() + textPaint.textSize * 0.35f, r.width() * 0.9f)
    }

    /**
     * Draws a one-line label that always fits [maxWidth]: the text shrinks (down to 70 %) and, if that is still
     * not enough (long translations), ends with an ellipsis instead of running off the diagram.
     */
    private fun drawFitText(canvas: Canvas, text: String, x: Float, y: Float, maxWidth: Float) {
        val base = textPaint.textSize
        val width = textPaint.measureText(text)
        if (width > maxWidth) textPaint.textSize = base * (maxWidth / width).coerceAtLeast(0.7f)
        val shown = if (textPaint.measureText(text) > maxWidth) {
            TextUtils.ellipsize(text, TextPaint(textPaint), maxWidth, TextUtils.TruncateAt.END).toString()
        } else text
        canvas.drawText(shown, x, y, textPaint)
        textPaint.textSize = base
    }

    // ------------------------------------------------------------------ building blocks

    private class TapPhase(val alpha: Float, val scale: Float, val pressed: Boolean, val ripple: Float)

    private fun tapPhase(t: Float): TapPhase {
        val appear = seg(t, 0f, 0.18f)
        val vanish = seg(t, 0.84f, 0.98f)
        return TapPhase(
            alpha = appear * (1f - vanish),
            scale = 1.35f - 0.35f * appear,
            pressed = t in 0.2f..0.5f,
            ripple = seg(t, 0.24f, 0.8f)
        )
    }

    private fun finger(canvas: Canvas, x: Float, y: Float, alpha: Float, scale: Float = 1f, pressed: Boolean = false) {
        if (alpha <= 0f) return
        val r = fingerR * scale
        fillPaint.color = primary
        fillPaint.alpha = (80 * alpha).toInt()
        canvas.drawCircle(x, y, r, fillPaint)
        linePaint.color = primary
        linePaint.alpha = (255 * alpha).toInt()
        canvas.drawCircle(x, y, r, linePaint)
        if (pressed) {
            fillPaint.color = primary
            fillPaint.alpha = (230 * alpha).toInt()
            canvas.drawCircle(x, y, r * 0.42f, fillPaint)
        }
    }

    /** Dots behind a moving finger, fading out. [progress] is the finger position along a->b (0..1). */
    private fun trail(canvas: Canvas, a: FloatArray, b: FloatArray, progress: Float, alpha: Float, small: Boolean = false) {
        if (alpha <= 0f || progress <= 0f) return
        for (i in 1..7) {
            val q = progress - i * 0.065f
            if (q < 0f) break
            val pos = lerp(a, b, q)
            val f = 1f - i / 8f
            fillPaint.color = primary
            fillPaint.alpha = (150 * f * alpha).toInt()
            canvas.drawCircle(pos[0], pos[1], fingerR * (if (small) 0.2f else 0.26f) * f + 1.5f * density, fillPaint)
        }
    }

    private fun ripple(canvas: Canvas, x: Float, y: Float, progress: Float) {
        if (progress <= 0f || progress >= 1f) return
        linePaint.color = primary
        linePaint.alpha = (200 * (1f - progress)).toInt()
        canvas.drawCircle(x, y, fingerR * (1f + 1.1f * progress), linePaint)
    }

    private fun arrow(canvas: Canvas, a: FloatArray, b: FloatArray, alpha: Float, both: Boolean = false) {
        linePaint.color = primary
        linePaint.alpha = (255 * alpha).toInt()
        canvas.drawLine(a[0], a[1], b[0], b[1], linePaint)
        head(canvas, a, b)
        if (both) head(canvas, b, a)
    }

    /** Arrow head at [b] for a line coming from [a]. */
    private fun head(canvas: Canvas, a: FloatArray, b: FloatArray) {
        val angle = Math.atan2((b[1] - a[1]).toDouble(), (b[0] - a[0]).toDouble())
        val len = 9f * density
        path.reset()
        for (side in doubleArrayOf(0.5, -0.5)) {
            path.moveTo(b[0], b[1])
            path.lineTo(b[0] - len * cos(angle + side).toFloat(), b[1] - len * sin(angle + side).toFloat())
        }
        canvas.drawPath(path, linePaint)
    }

    // ------------------------------------------------------------------ math

    private fun pt(u: Float, v: Float) = floatArrayOf(pad.left + u * pad.width(), pad.top + v * pad.height())

    private fun lerp(a: FloatArray, b: FloatArray, p: Float) =
        floatArrayOf(a[0] + (b[0] - a[0]) * p, a[1] + (b[1] - a[1]) * p)

    /** 0..1 progress of [t] between [from] and [to], eased. */
    private fun seg(t: Float, from: Float, to: Float): Float {
        val x = ((t - from) / (to - from)).coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    /** Fades in from [inStart] over 0.06 and out between [outStart] and [outEnd]. */
    private fun fade(t: Float, inStart: Float, outStart: Float, outEnd: Float): Float =
        seg(t, inStart - 0.06f, inStart) * (1f - seg(t, outStart, outEnd))
}
