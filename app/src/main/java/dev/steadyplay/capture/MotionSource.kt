package dev.steadyplay.capture

import android.app.Activity
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import dev.steadyplay.input.Motion

/** Main thread only. Capture once at absolute event uptime, before calibration removes lift gaps. */
class MotionSource(private val activity: Activity) {
    private val manager by lazy { activity.getSystemService(SensorManager::class.java) }
    private var listener: SensorEventListener? = null
    private var buffer = MotionBuffer(0)

    fun start() = start(10_000)

    fun start(periodUs: Int) {
        require(periodUs >= 0)
        if (listener != null) return
        // System.nanoTime is Android's nanosecond uptime clock. Read it second to err on
        // the causal side of clock-read skew; resync after sleep on every new session.
        val offset = SystemClock.elapsedRealtimeNanos() - System.nanoTime()
        val session = MotionBuffer(offset)
        buffer = session
        val events = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (listener !== this) return
                val history = when (event.sensor.type) {
                    Sensor.TYPE_GYROSCOPE -> session.gyro
                    Sensor.TYPE_ACCELEROMETER -> session.accel // includes gravity
                    else -> return
                }
                val v = event.values
                history.add(event.timestamp, v[0], v[1], v[2],
                    event.accuracy > SensorManager.SENSOR_STATUS_UNRELIABLE)
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        listener = events
        val sensors = manager ?: return
        for (type in intArrayOf(Sensor.TYPE_GYROSCOPE, Sensor.TYPE_ACCELEROMETER)) {
            try {
                val sensor = sensors.getDefaultSensor(type) ?: continue
                val ok = try {
                    sensors.registerListener(events, sensor, periodUs, 0)
                } catch (_: SecurityException) { false }
                if (!ok && periodUs < 5000) sensors.registerListener(events, sensor, 5000, 0)
            } catch (_: SecurityException) {
                // Restricted sensor: keep measuring the other one; pairing requires both.
            }
        }
    }

    fun stop() {
        val events = listener ?: return
        listener = null
        manager?.unregisterListener(events)
    }

    fun atTouch(uptimeMs: Long): Motion? {
        if (listener == null) return null
        // A landscape-to-landscape flip need not recreate the activity.
        return buffer.atTouch(uptimeMs, activity.window.decorView.display?.rotation ?: 0)
    }

    fun report(): String = buffer.report()
}
