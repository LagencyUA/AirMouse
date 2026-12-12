package com.lagency.airmouse.ui.grid

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import com.lagency.airmouse.models.ControlElement
import com.lagency.airmouse.ui.ThemeManager
import kotlin.math.roundToInt

/**
 * Edit mode of [GridSnapLayout]: selection, move/resize with eight handles, grid and handle drawing.
 * Positions are kept as floats while dragging and snapped to whole cells.
 */
internal class EditController(private val grid: GridSnapLayout) {

    enum class Handle { NONE, TOP_LEFT, TOP_CENTER, TOP_RIGHT, MIDDLE_LEFT, MIDDLE_RIGHT, BOTTOM_LEFT, BOTTOM_CENTER, BOTTOM_RIGHT, BODY }

    private val density = grid.resources.displayMetrics.density
    private val handleSize = 14f * density

    private val gridPaint = Paint().apply {
        color = ThemeManager.color(grid.context, com.google.android.material.R.attr.colorOutline, Color.GRAY)
        alpha = 60
        style = Paint.Style.STROKE
        strokeWidth = 1f
    }
    private val dotPaint = Paint().apply {
        color = gridPaint.color
        alpha = 110
        style = Paint.Style.FILL
    }
    private val handlePaint = Paint().apply {
        color = ThemeManager.color(grid.context, androidx.appcompat.R.attr.colorPrimary, Color.BLUE)
        style = Paint.Style.FILL
        isAntiAlias = true
    }

    var selected: View? = null
        private set
    val selectedControl: ControlElement? get() = selected?.tag as? ControlElement

    private var handle = Handle.NONE
    private var lastX = 0f
    private var lastY = 0f
    private var tempX = 0f
    private var tempY = 0f
    private var tempW = 0f
    private var tempH = 0f

    // ------------------------------------------------------------------ selection

    fun select(view: View?, notify: Boolean = true) {
        selected = view
        handle = Handle.NONE
        view?.let { initTemp(it) }
        grid.invalidate()
        if (notify) grid.onSelectionChanged?.invoke(selectedControl)
    }

    fun clear(notify: Boolean = true) = select(null, notify)

    private fun initTemp(view: View) {
        val c = view.tag as ControlElement
        tempX = c.x.toFloat(); tempY = c.y.toFloat(); tempW = c.width.toFloat(); tempH = c.height.toFloat()
    }

    // ------------------------------------------------------------------ touch

    fun onTouch(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = ev.x; lastY = ev.y

                // 1. a handle of the already selected control?
                selected?.let { child ->
                    val h = handleAt(child, ev.x, ev.y)
                    if (h != Handle.NONE) {
                        handle = h
                        initTemp(child)
                        return true
                    }
                }

                // 2. any control -> select and start moving it
                val child = grid.controlViewAt(ev.x, ev.y)
                if (child != null) {
                    selected = child
                    handle = Handle.BODY
                    initTemp(child)
                    grid.onSelectionChanged?.invoke(child.tag as ControlElement)
                } else {
                    selected = null
                    handle = Handle.NONE
                    grid.onSelectionChanged?.invoke(null)
                }
                grid.invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val control = selectedControl ?: return false
                if (handle == Handle.NONE) return false
                val dx = (ev.x - lastX) / grid.cellWidth
                val dy = (ev.y - lastY) / grid.cellHeight
                applyDrag(control, dx, dy)
                lastX = ev.x; lastY = ev.y
                grid.requestLayout()
                grid.invalidate()
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> handle = Handle.NONE
        }
        return true
    }

    private fun applyDrag(c: ControlElement, dx: Float, dy: Float) {
        val data = grid.getLayoutData() ?: return
        when (handle) {
            Handle.BODY -> {
                tempX += dx; tempY += dy
                c.x = tempX.roundToInt().coerceIn(0, data.gridWidth - c.width)
                c.y = tempY.roundToInt().coerceIn(0, data.gridHeight - c.height)
                return
            }
            Handle.TOP_LEFT -> { tempX += dx; tempY += dy; tempW -= dx; tempH -= dy }
            Handle.TOP_CENTER -> { tempY += dy; tempH -= dy }
            Handle.TOP_RIGHT -> { tempY += dy; tempW += dx; tempH -= dy }
            Handle.MIDDLE_LEFT -> { tempX += dx; tempW -= dx }
            Handle.MIDDLE_RIGHT -> tempW += dx
            Handle.BOTTOM_LEFT -> { tempX += dx; tempW -= dx; tempH += dy }
            Handle.BOTTOM_CENTER -> tempH += dy
            Handle.BOTTOM_RIGHT -> { tempW += dx; tempH += dy }
            Handle.NONE -> return
        }

        // snap to cells and keep inside the grid, anchored on the edge that is not being dragged
        val right = c.x + c.width
        val bottom = c.y + c.height
        var x = tempX.roundToInt().coerceIn(0, data.gridWidth - 1)
        var y = tempY.roundToInt().coerceIn(0, data.gridHeight - 1)
        var w = tempW.roundToInt().coerceAtLeast(1)
        var h = tempH.roundToInt().coerceAtLeast(1)
        if (handle in LEFT_HANDLES && x + w > right) { x = (right - 1).coerceAtLeast(0); w = right - x }
        if (handle in TOP_HANDLES && y + h > bottom) { y = (bottom - 1).coerceAtLeast(0); h = bottom - y }
        w = w.coerceAtMost(data.gridWidth - x)
        h = h.coerceAtMost(data.gridHeight - y)
        c.x = x; c.width = w; c.y = y; c.height = h
    }

    private val LEFT_HANDLES = setOf(Handle.TOP_LEFT, Handle.MIDDLE_LEFT, Handle.BOTTOM_LEFT)
    private val TOP_HANDLES = setOf(Handle.TOP_LEFT, Handle.TOP_CENTER, Handle.TOP_RIGHT)

    private fun handleAt(child: View, x: Float, y: Float): Handle {
        val l = child.left.toFloat(); val t = child.top.toFloat()
        val r = child.right.toFloat(); val b = child.bottom.toFloat()
        val mw = (l + r) / 2; val mh = (t + b) / 2
        val h = handleSize
        return when {
            near(x, y, l, t, h) -> Handle.TOP_LEFT
            near(x, y, mw, t, h) -> Handle.TOP_CENTER
            near(x, y, r, t, h) -> Handle.TOP_RIGHT
            near(x, y, l, mh, h) -> Handle.MIDDLE_LEFT
            near(x, y, r, mh, h) -> Handle.MIDDLE_RIGHT
            near(x, y, l, b, h) -> Handle.BOTTOM_LEFT
            near(x, y, mw, b, h) -> Handle.BOTTOM_CENTER
            near(x, y, r, b, h) -> Handle.BOTTOM_RIGHT
            else -> Handle.NONE
        }
    }

    private fun near(x: Float, y: Float, tx: Float, ty: Float, r: Float) =
        x >= tx - r && x <= tx + r && y >= ty - r && y <= ty + r

    // ------------------------------------------------------------------ drawing

    fun drawGrid(canvas: Canvas) {
        val data = grid.getLayoutData() ?: return
        val w = grid.width.toFloat(); val h = grid.height.toFloat()
        val left = grid.paddingLeft.toFloat(); val top = grid.paddingTop.toFloat()
        for (i in 0..data.gridWidth) {
            val x = left + i * grid.cellWidth
            canvas.drawLine(x, top, x, h, gridPaint)
        }
        for (j in 0..data.gridHeight) {
            val y = top + j * grid.cellHeight
            canvas.drawLine(left, y, w, y, gridPaint)
        }
        for (i in 0..data.gridWidth) for (j in 0..data.gridHeight) {
            canvas.drawCircle(left + i * grid.cellWidth, top + j * grid.cellHeight, 2.5f * density, dotPaint)
        }
    }

    fun drawHandles(canvas: Canvas) {
        val child = selected ?: return
        val l = child.left.toFloat(); val t = child.top.toFloat()
        val r = child.right.toFloat(); val b = child.bottom.toFloat()
        val mw = (l + r) / 2; val mh = (t + b) / 2
        val radius = handleSize / 2
        for ((x, y) in listOf(l to t, mw to t, r to t, l to mh, r to mh, l to b, mw to b, r to b)) {
            canvas.drawCircle(x, y, radius, handlePaint)
        }
    }
}
