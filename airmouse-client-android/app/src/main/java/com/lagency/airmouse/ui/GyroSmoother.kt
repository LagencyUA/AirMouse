package com.lagency.airmouse.ui

import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow

/**
 * Adaptive low-pass filter for the gyro pointer (the idea of the "One Euro" filter).
 *
 * The cut-off frequency depends on how fast the phone is turning: while it is almost still the filter is heavy,
 * so hand tremor and sensor noise disappear and the pointer can be placed precisely; the faster the phone turns
 * the more the cut-off opens, so a deliberate flick is not delayed. One cut-off is used for both axes so the
 * direction of the movement is never bent.
 *
 * [level] 0 = off (the filter is bypassed), 1 = light ... 10 = very heavy.
 * Works on angular velocity (rad/s) before it is integrated into pixels.
 */
class GyroSmoother {
    private var fx = 0f
    private var fy = 0f
    private var primed = false

    var outX = 0f
        private set
    var outY = 0f
        private set

    fun reset() {
        primed = false
    }

    fun filter(vx: Float, vy: Float, dt: Float, level: Int) {
        if (level <= 0 || dt <= 0f) {
            fx = vx; fy = vy; primed = true
            outX = vx; outY = vy
            return
        }
        if (!primed) {
            fx = vx; fy = vy; primed = true
        } else {
            val speed = hypot(fx, fy)                       // rad/s, of the already smoothed signal
            val cutoff = minCutoff(level) + SPEED_GAIN * speed
            val tau = 1f / (2f * Math.PI.toFloat() * cutoff)
            val alpha = 1f - exp(-dt / tau)
            fx += alpha * (vx - fx)
            fy += alpha * (vy - fy)
        }
        outX = fx
        outY = fy
    }

    companion object {
        /** Cut-off in Hz while the phone is still: 12 Hz at level 1 down to about 1.3 Hz at level 10. */
        fun minCutoff(level: Int): Float = 12f * 0.78f.pow(level.coerceIn(1, MAX_LEVEL) - 1)

        const val MAX_LEVEL = 10

        /** Hz added to the cut-off per rad/s of turning speed. */
        private const val SPEED_GAIN = 6f
    }
}
