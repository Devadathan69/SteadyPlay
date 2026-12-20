package dev.steadyplay.capture

import android.app.Activity
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface

/** Supplies screen-relative roll from Android's gyro/accelerometer orientation fusion. */
class TiltSource(private val activity: Activity) {
    private val manager by lazy { activity.getSystemService(SensorManager::class.java) }
    private var listener: SensorEventListener? = null
    private var latest: Float? = null

    fun start() {
        if (listener != null) return
        val events = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (listener !== this || event.sensor.type != Sensor.TYPE_GAME_ROTATION_VECTOR ||
                    event.accuracy <= SensorManager.SENSOR_STATUS_UNRELIABLE) return
                val matrix = FloatArray(9)
                val remapped = FloatArray(9)
                val orientation = FloatArray(3)
                SensorManager.getRotationMatrixFromVector(matrix, event.values)
                val axes = when (activity.window.decorView.display?.rotation ?: Surface.ROTATION_0) {
                    Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
                    Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
                    Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
                    else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
                }
                if (SensorManager.remapCoordinateSystem(matrix, axes.first, axes.second, remapped)) {
                    SensorManager.getOrientation(remapped, orientation)
                    latest = orientation[2].takeIf { it.isFinite() }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        listener = events
        try {
            manager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)?.let { sensor ->
                manager?.registerListener(events, sensor, 20_000, 0)
            }
        } catch (_: SecurityException) {
            // The UI reports a retry when no usable sample arrives.
        }
    }

    fun roll(): Float? = latest

    fun stop() {
        listener?.let { manager?.unregisterListener(it) }
        listener = null
        latest = null
    }
}
