package com.lagency.airmouse.ui.grid

import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import com.lagency.airmouse.data.SettingsManager
import com.lagency.airmouse.models.ControlElement
import com.lagency.airmouse.models.ControlType
import com.lagency.airmouse.models.LayoutData
import com.lagency.airmouse.network.InputSink
import com.lagency.airmouse.ui.ControlStyle
import com.lagency.airmouse.ui.GyroMouseHandler
import com.lagency.airmouse.ui.KeyHandler
import com.lagency.airmouse.ui.KeyboardHandler
import com.lagency.airmouse.ui.MousePadHandler

/**
 * Lays controls out on a columns x rows grid.
 *
 * This class only does measuring, layout and drawing plus wiring. Everything else lives in small helpers:
 *  - [EditController]       edit mode (selection, move/resize, handles)
 *  - [ControlTouchRouter]   play mode touch routing per control type
 *  - [LayoutSwipeDetector]  multi-finger swipe to change layout
 *  - [SwipePressGuard]      keeps that swipe from pressing the buttons under the fingers
 */
class GridSnapLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ViewGroup(context, attrs, defStyleAttr) {

    private val settings = SettingsManager(context)
    private val density = resources.displayMetrics.density

    private var layoutData: LayoutData? = null
    internal var cellWidth = 0f
        private set
    internal var cellHeight = 0f
        private set

    /** Space kept free around every control (each side gets half). */
    private var gapPx = 0
    private var swipeEnabled = true

    /** Where motion and discrete input go. Null = offline (layouts can be viewed and edited, nothing is sent). */
    var inputSink: InputSink? = null

    var onSelectionChanged: ((ControlElement?) -> Unit)? = null

    /** +1 = next layout (swipe left), -1 = previous layout (swipe right). */
    var onLayoutSwipe: ((direction: Int) -> Unit)? = null

    var isEditMode: Boolean = false
        set(value) {
            field = value
            if (!value) edit.clear(notify = false)
            if (value) {
                // widgets are being edited, nothing may keep acting on the host
                gyroHandler.stop()
                pressGuard.discard()
            }
            invalidate()
        }

    // ---------------------------------------------------------------- helpers

    private val keyHandler: KeyHandler by lazy {
        KeyHandler(
            send = { action, payload -> inputSink?.post(action, payload) },
            onActivationChanged = { id, activated -> controlViewById(id)?.isActivated = activated },
            onModifiersChanged = { any -> keyboardHandler.onModifiersChanged(any) }
        )
    }

    private val keyboardHandler: KeyboardHandler by lazy {
        KeyboardHandler(
            context = context,
            getActiveModifiers = { keyHandler.getActiveModifierKeys() },
            onSendPacket = { action, payload -> inputSink?.post(action, payload) }
        )
    }

    private val gyroHandler: GyroMouseHandler by lazy {
        GyroMouseHandler(
            context = context,
            sink = { inputSink },
            onActivationChanged = { activated ->
                forEachControlView { v, c -> if (c.type == ControlType.GYRO_MOUSE) v.isActivated = activated }
            }
        )
    }

    private val router: ControlTouchRouter by lazy {
        ControlTouchRouter(settings, MousePadHandler({ inputSink }, settings), gyroHandler, keyHandler, keyboardHandler)
    }

    internal val edit = EditController(this)

    private val swipeDetector = LayoutSwipeDetector(
        context,
        isOnPad = { x, y -> padAt(x, y) },
        onSwipe = { dir -> onLayoutSwipe?.invoke(dir) }
    )

    private val pressGuard = SwipePressGuard(
        host = this,
        swipe = swipeDetector,
        isButtonAt = { x, y -> (controlViewAt(x, y)?.tag as? ControlElement)?.type == ControlType.BUTTON }
    )

    // ---------------------------------------------------------------- public api

    fun getLayoutData(): LayoutData? = layoutData
    fun getSelectedControl(): ControlElement? = edit.selectedControl

    /**
     * @param resetState true when switching to another layout: hides the keyboard (and wipes its buffer)
     * and releases sticky modifiers. Pass false when only re-rendering the layout being edited.
     */
    fun setLayout(data: LayoutData, resetState: Boolean = true) {
        if (resetState) {
            keyboardHandler.hideKeyboard()
            keyHandler.resetModifiers()
        }
        keyHandler.invalidate()
        val previouslySelected = edit.selectedControl?.id
        layoutData = data
        reloadPreferences(rebuild = false)
        rebuildViews()
        previouslySelected?.let { reselectById(it) }
    }

    /** Re-read spacing / gesture preferences (call after returning from settings). */
    fun reloadPreferences(rebuild: Boolean = true) {
        gapPx = (settings.widgetGap * density).toInt()
        swipeEnabled = settings.swipeLayouts
        if (rebuild) requestLayout()
    }

    fun clearSelection() = edit.clear()

    fun reselectById(id: String) {
        controlViewById(id)?.let { edit.select(it, notify = false) }
    }

    /** Switch the gyro pointer off (layout switched, settings or edit mode opened, app left). */
    fun stopGyro() = gyroHandler.stop()

    /** Make the gyro widgets show the real state of the pointer (views are re-created, the app may have been away). */
    fun syncGyroState() {
        val running = gyroHandler.isRunning
        forEachControlView { v, c -> if (c.type == ControlType.GYRO_MOUSE) v.isActivated = running }
    }

    fun resetModifiers() = keyHandler.resetModifiers()
    fun hideKeyboard() = keyboardHandler.hideKeyboard()

    // ---------------------------------------------------------------- lifecycle

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        keyboardHandler.attachTo(this)
    }

    override fun onDetachedFromWindow() {
        pressGuard.discard()
        gyroHandler.stop()
        super.onDetachedFromWindow()
    }

    // ---------------------------------------------------------------- views

    private fun rebuildViews() {
        val data = layoutData ?: return
        removeAllViews()
        edit.clear(notify = false)
        keyboardHandler.attachTo(this) // the hidden EditText was removed with everything else

        data.controls.sortedBy { it.zIndex }.forEach { addView(createControlView(it)) }

        // the gyro pointer belongs to a gyro widget: without one it must not keep running, with one the
        // freshly created view has to show the real state
        if (data.controls.none { it.type == ControlType.GYRO_MOUSE }) gyroHandler.stop() else syncGyroState()
        requestLayout()
        invalidate()
    }

    private fun createControlView(control: ControlElement): View = Button(context).apply {
        text = control.displayName()
        tag = control
        elevation = minOf(control.zIndex, 8) * 1.5f * density
        ControlStyle.style(this, control.type == ControlType.MOUSE_PAD)

        setOnClickListener { if (!isEditMode) router.onClick(control) }
        setOnTouchListener { v, event -> !isEditMode && router.onTouch(v, control, event) }
    }

    internal fun forEachControlView(action: (View, ControlElement) -> Unit) {
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            (v.tag as? ControlElement)?.let { action(v, it) }
        }
    }

    internal fun controlViewById(id: String): View? {
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            if ((v.tag as? ControlElement)?.id == id) return v
        }
        return null
    }

    internal fun controlViewAt(x: Float, y: Float): View? {
        for (i in childCount - 1 downTo 0) {
            val v = getChildAt(i)
            if (v.tag is ControlElement && x >= v.left && x <= v.right && y >= v.top && y <= v.bottom) return v
        }
        return null
    }

    private fun padAt(x: Float, y: Float): Boolean {
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            val c = v.tag as? ControlElement ?: continue
            if (c.type == ControlType.MOUSE_PAD && x >= v.left && x <= v.right && y >= v.top && y <= v.bottom) return true
        }
        return false
    }

    // ---------------------------------------------------------------- touch

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (isEditMode || !swipeEnabled) {
            pressGuard.discard()
            return super.dispatchTouchEvent(ev)
        }
        when (swipeDetector.onTouch(ev)) {
            LayoutSwipeDetector.Result.START -> {
                // buttons that were only waiting for this decision never see the touch ...
                pressGuard.discard()
                // ... and whatever the fingers were already doing is ended (releases keys, stops pad gestures)
                val cancel = MotionEvent.obtain(ev)
                cancel.action = MotionEvent.ACTION_CANCEL
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
                return true
            }
            LayoutSwipeDetector.Result.SWALLOW -> { // ... and the rest of this touch is ignored
                pressGuard.discard()
                return true
            }
            LayoutSwipeDetector.Result.NONE -> {}
        }
        return pressGuard.handle(ev, ::deliverToChildren)
    }

    private fun deliverToChildren(ev: MotionEvent): Boolean = super.dispatchTouchEvent(ev)

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean =
        if (isEditMode) true else super.onInterceptTouchEvent(ev)

    /**
     * In play mode the grid itself consumes touches nobody else wants (empty space). Without this a touch that
     * starts on empty space is dropped by the parent after ACTION_DOWN and the layout swipe never sees its
     * later pointers/moves, so two-finger swipes only worked when a finger had landed on a widget.
     */
    override fun onTouchEvent(ev: MotionEvent): Boolean =
        if (isEditMode) edit.onTouch(ev) else true

    // ---------------------------------------------------------------- measure / layout / draw

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val data = layoutData
        cellWidth = (width - paddingLeft - paddingRight).toFloat() / (data?.gridWidth ?: 1)
        cellHeight = (height - paddingTop - paddingBottom).toFloat() / (data?.gridHeight ?: 1)

        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val c = child.tag as? ControlElement
            val w = if (c != null) (c.width * cellWidth - gapPx).toInt().coerceAtLeast(1) else 1
            val h = if (c != null) (c.height * cellHeight - gapPx).toInt().coerceAtLeast(1) else 1
            child.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        }
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val half = gapPx / 2
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val c = child.tag as? ControlElement
            if (c == null) {
                child.layout(0, 0, child.measuredWidth, child.measuredHeight) // hidden keyboard field
                continue
            }
            val left = paddingLeft + (c.x * cellWidth).toInt() + half
            val top = paddingTop + (c.y * cellHeight).toInt() + half
            child.layout(left, top, left + child.measuredWidth, top + child.measuredHeight)

            if (c.type == ControlType.MOUSE_PAD && android.os.Build.VERSION.SDK_INT >= 29) {
                // stop edge swipes on the pad from triggering the system back gesture
                child.systemGestureExclusionRects = listOf(Rect(0, 0, child.measuredWidth, child.measuredHeight))
            }
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (isEditMode) edit.drawGrid(canvas)
        super.dispatchDraw(canvas)
        if (isEditMode) edit.drawHandles(canvas)
    }
}
