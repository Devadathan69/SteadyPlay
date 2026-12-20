package dev.steadyplay.capture

import android.app.Activity
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.view.Surface
import kotlin.math.atan2
import kotlin.math.hypot

/** Supplies screen-relative roll from Android's gyro/accelerometer orientation fusion. */
class TiltSource(private val activity: Activity) {
    private val manager by lazy { activity.getSystemService(SensorManager::class.java) }
    private var listener: SensorEventListener? = null
    private var latest: Float? = null
    private var latestNs = 0L
    private val matrix = FloatArray(9)
    private val remapped = FloatArray(9)

    fun start(onReading: ((Long, Float) -> Unit)? = null): Boolean {
        if (listener != null) return true
        val sensors = manager ?: return false
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: return false
        val events = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (listener !== this || event.sensor.type != Sensor.TYPE_GAME_ROTATION_VECTOR ||
                    event.timestamp <= latestNs || event.accuracy <= SensorManager.SENSOR_STATUS_UNRELIABLE) return
                SensorManager.getRotationMatrixFromVector(matrix, event.values)
                val axes = when (activity.window.decorView.display?.rotation ?: Surface.ROTATION_0) {
                    Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
                    Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
                    Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
                    else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
                }
                if (SensorManager.remapCoordinateSystem(matrix, axes.first, axes.second, remapped)) {
                    // Gravity projected onto screen X. Euler roll becomes singular
                    // when the phone is held upright in landscape.
                    latest = atan2(-remapped[6].toDouble(), hypot(remapped[7].toDouble(), remapped[8].toDouble()))
                        .toFloat().takeIf { it.isFinite() }
                    latestNs = event.timestamp
                    latest?.let { onReading?.invoke(event.timestamp, it) }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        val registered = try {
            sensors.registerListener(events, sensor, 20_000, 0)
        } catch (_: SecurityException) {
            false
        }
        if (registered) listener = events
        return registered
    }

    fun roll(): Float? = latest?.takeIf { SystemClock.elapsedRealtimeNanos() - latestNs in 0L..500_000_000L }

    fun stop() {
        listener?.let { manager?.unregisterListener(it) }
        listener = null
        latest = null
        latestNs = 0L
    }
}
