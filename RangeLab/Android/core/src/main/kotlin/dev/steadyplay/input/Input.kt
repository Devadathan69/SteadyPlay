package dev.steadyplay.input

import kotlin.math.hypot

/** Dimensionless displacement from stick centre, screen axes. */
data class Stick(val x: Float, val y: Float) {
    init {
        require(x.isFinite() && y.isFinite() && hypot(x, y) <= 1.00001f)
    }

    companion object {
        val ZERO = Stick(0f, 0f)
        fun normalized(x: Float, y: Float): Stick {
            val scale = maxOf(1f, hypot(x, y))
            return Stick(x / scale, y / scale)
        }
    }
}

enum class Contact { DOWN, MOVE, UP, CANCEL }

/** Motion must be causal and matched before calling a filter. Null means unavailable. */
data class Motion(
    val elapsedSinceSampleMs: Float,
    val gyroX: Float, val gyroY: Float, val gyroZ: Float, // rad/s
    val accelX: Float, val accelY: Float, val accelZ: Float // m/s² including gravity
)

/** Milliseconds relative to the start of this session, from Android event uptime. */
data class Sample(val ms: Long, val stick: Stick, val contact: Contact, val motion: Motion? = null) {
    val released get() = contact == Contact.UP || contact == Contact.CANCEL
}

interface SteeringFilter {
    fun reset()
    fun apply(input: Sample): Stick
    /** Predict unchanged contact without creating a touch. Must settle within 770 ms. */
    fun heldAt(ms: Long, latest: Stick): Stick = latest
}

class Raw : SteeringFilter {
    override fun reset() = Unit
    override fun apply(input: Sample) = if (input.released) Stick.ZERO else input.stick
}
