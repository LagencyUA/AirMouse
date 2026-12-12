package com.lagency.airmouse.network

/**
 * What the touch/gyro handlers talk to. Implemented by [NetworkService].
 * Everything is non-blocking and safe to call from the UI thread.
 */
interface InputSink {
    /**
     * Relative motion sample. [timeMs] is on the SystemClock.elapsedRealtime() timeline
     * (use [MotionClock.fromUptime] for MotionEvent times). dx/dy in pixels, scroll/hscroll in wheel units
     * (120 = 1 notch; hscroll > 0 scrolls right).
     */
    fun sendMotion(timeMs: Int, dx: Float, dy: Float, scroll: Float = 0f, hscroll: Float = 0f)

    /** A discrete input event (button / key / text). Delivered strictly in call order. */
    fun post(action: String, payload: String)
}

object MotionClock {
    /** MotionEvent times are uptimeMillis; the network timeline uses elapsedRealtime. */
    fun fromUptime(uptimeMs: Long): Int {
        val delta = android.os.SystemClock.elapsedRealtime() - android.os.SystemClock.uptimeMillis()
        return (uptimeMs + delta).toInt()
    }

    fun nowMs(): Int = android.os.SystemClock.elapsedRealtime().toInt()
}
