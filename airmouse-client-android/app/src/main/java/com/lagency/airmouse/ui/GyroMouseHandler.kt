package com.lagency.airmouse.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.widget.Toast
import com.lagency.airmouse.R
import com.lagency.airmouse.models.ControlElement
import com.lagency.airmouse.network.InputSink

/**
 * Gyroscope pointer. Angular velocity is integrated with the real time step between sensor events
 * (rad/s * dt), so the feel no longer depends on how fast a particular phone's sensor reports.
 *
 * A gyroscope only reports how fast the phone turns, it has no "centre", so there is nothing to re-centre:
 * to reposition the phone, switch the pointer off, move the phone and switch it on again.
 * The owner decides when the pointer must not run any more (layout switched, settings or edit mode opened,
 * app left) and calls [stop].
 */
class GyroMouseHandler(
    private val context: Context,
    private val sink: () -> InputSink?,
    private val onActivationChanged: (Boolean) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val gyroSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    private var isEnabled = false

    /** true while the sensor is registered and motion is being sent */
    val isRunning: Boolean get() = isEnabled
    private var sensitivity = 1.0f
    private var lastTimestampNs = 0L

    private val smoother = GyroSmoother()
    private var smoothing = 0

    /** Pixels per radian at sensitivity 1.0 (same overall gain the old fixed "*50 per 8 ms" produced at 50 Hz). */
    private val pixelsPerRadian = 2500f

    fun setSensitivity(value: Float) {
        sensitivity = value
    }

    /** 0 = off, 1..10 = increasing smoothing (see [GyroSmoother]). */
    fun setSmoothing(level: Int) {
        smoothing = level.coerceIn(0, GyroSmoother.MAX_LEVEL)
    }

    fun toggle() {
        if (isEnabled) stop() else start()
    }

    private fun start() {
        if (isEnabled) return
        if (gyroSensor == null) {
            Toast.makeText(context, R.string.gyro_missing, Toast.LENGTH_SHORT).show()
            return
        }
        isEnabled = true
        lastTimestampNs = 0L
        smoother.reset()
        onActivationChanged(true)
        sensorManager.registerListener(this, gyroSensor, 5000) // ~200 Hz where available
    }

    fun stop() {
        if (!isEnabled) return
        isEnabled = false
        onActivationChanged(false)
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!isEnabled || event.sensor.type != Sensor.TYPE_GYROSCOPE) return

        val last = lastTimestampNs
        lastTimestampNs = event.timestamp
        if (last == 0L) return

        val dt = ((event.timestamp - last) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.1f)
        // X axis: tilt up/down -> vertical; Z axis: steering-wheel motion -> horizontal
        smoother.filter(vx = -event.values[2], vy = -event.values[0], dt = dt, level = smoothing)
        val dx = smoother.outX * dt * pixelsPerRadian * sensitivity
        val dy = smoother.outY * dt * pixelsPerRadian * sensitivity

        // SensorEvent.timestamp is on the elapsedRealtime clock, same timeline as touch samples
        sink()?.sendMotion((event.timestamp / 1_000_000L).toInt(), dx, dy, 0f)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
