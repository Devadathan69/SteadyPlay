package dev.steadyplay.capture

import dev.steadyplay.input.Motion
import java.util.Locale

private const val NS_PER_MS = 1_000_000L
private const val MAX_AGE_NS = 30 * NS_PER_MS

/** One session. Keep invalid readings as barriers; don't reach through one to an older good sample. */
internal class SensorHistory {
    class Reading {
        var time = 0L
        var valid = false
        var x = 0f
        var y = 0f
        var z = 0f

        // Android sensor axes: +X right, +Y up, +Z out. Rotation is in quarter turns.
        fun screenX(rotation: Int) = when (rotation) { 1 -> -y; 2 -> -x; 3 -> y; else -> x }
        fun screenY(rotation: Int) = when (rotation) { 1 -> x; 2 -> -y; 3 -> -x; else -> y }
    }

    private val ring = Array(64) { Reading() }
    private var count = 0L
    private var first = 0L
    private var last = 0L

    fun add(ns: Long, x: Float, y: Float, z: Float, reliable: Boolean) {
        if (ns <= last) return
        if (count == 0L) first = ns
        last = ns
        val reading = ring[(count++ % ring.size).toInt()]
        reading.time = ns
        reading.valid = reliable && x.isFinite() && y.isFinite() && z.isFinite()
        reading.x = x
        reading.y = y
        reading.z = z
    }

    // Historical MotionEvent positions can precede several readings already delivered to the app.
    fun latest(ns: Long): Reading? {
        var index = count
        while (index > 0 && count - index < ring.size) {
            val reading = ring[(--index % ring.size).toInt()]
            if (reading.time <= ns) return reading.takeIf { it.valid && ns - it.time <= MAX_AGE_NS }
        }
        return null
    }

    fun rate(): String = if (count < 2) "—" else
        String.format(Locale.US, "%.1f Hz", (count - 1) * 1e9 / (last - first))
}

internal class MotionBuffer(private val offsetNs: Long) {
    val gyro = SensorHistory()
    val accel = SensorHistory()
    private var touches = 0L
    private var paired = 0L

    fun atTouch(uptimeMs: Long, rotation: Int): Motion? {
        touches++
        val ns = uptimeMs * NS_PER_MS + offsetNs
        val g = gyro.latest(ns) ?: return null
        val a = accel.latest(ns) ?: return null
        val age = ns - minOf(g.time, a.time)
        paired++
        return Motion(age.toFloat() / NS_PER_MS, g.screenX(rotation), g.screenY(rotation), g.z,
            a.screenX(rotation), a.screenY(rotation), a.z)
    }

    fun report(): String {
        val coverage = if (touches == 0L) "No touches" else String.format(
            Locale.US, "%.1f%% paired · %.1f%% fallback", 100.0 * paired / touches, 100.0 * (touches - paired) / touches
        )
        return "Gyro ${gyro.rate()} · Accel ${accel.rate()} · $coverage"
    }
}
