package dev.steadyplay.input

import kotlin.math.PI
import kotlin.math.hypot

/**
 * Two-dimensional One Euro reference for integration. Casiez et al., CHI 2012.
 * Use a shared cutoff from the vector speed to avoid axis-dependent steering.
 * Defaults frozen on the odd-ID development split; see docs/Replay-Benchmark.md.
 */
class OneEuro(
    private val minHz: Float = .8f,
    private val beta: Float = 1f,
    private val derivativeHz: Float = 2f
) : SteeringFilter {
    init { require(minHz > 0f && beta >= 0f && derivativeHz > 0f) }

    private var previous: Sample? = null
    private var output = Stick.ZERO
    private var dx = 0f
    private var dy = 0f

    override fun reset() {
        previous = null
        output = Stick.ZERO
        dx = 0f
        dy = 0f
    }

    // Android may deliver no MOVEs for a stationary finger. After a short grace
    // period settle toward the last measured position, even on a quiet stream.
    override fun heldAt(ms: Long, latest: Stick): Stick {
        val last = previous ?: return latest
        val idle = ms - last.ms - 16L
        if (idle <= 0L || last.stick == latest) return latest
        if (idle >= 750L) return last.stick
        val k = kotlin.math.exp(-2 * PI * minHz * idle / 1000.0).toFloat()
        return Stick.normalized(last.stick.x + (latest.x - last.stick.x) * k,
            last.stick.y + (latest.y - last.stick.y) * k)
    }

    override fun apply(input: Sample): Stick {
        if (input.released) {
            reset()
            return Stick.ZERO
        }
        val last = previous
        if (last == null || input.contact == Contact.DOWN) {
            reset()
            previous = input
            output = input.stick
            return output
        }
        if (input.ms <= last.ms) {
            // Keep the newest target when batched positions share a timestamp.
            // No time elapsed, so do not advance the derivative or output.
            if (input.ms == last.ms) previous = input
            return output
        }
        output = heldAt(input.ms, output)
        val dt = (input.ms - last.ms).coerceAtMost(16L) / 1000f
        if (input.ms - last.ms > 16L) {
            val decay = kotlin.math.exp(-2 * PI * derivativeHz * (input.ms - last.ms - 16) / 1000.0).toFloat()
            dx *= decay
            dy *= decay
        }
        fun alpha(hz: Float) = (1.0 / (1.0 + 1.0 / (2 * PI * hz * dt))).toFloat()
        val a = alpha(derivativeHz)
        val stick = input.stick
        dx += a * ((stick.x - last.stick.x) / dt - dx)
        dy += a * ((stick.y - last.stick.y) / dt - dy)
        val weight = alpha(minHz + beta * hypot(dx, dy))
        previous = input
        output = Stick.normalized(
            output.x + weight * (stick.x - output.x),
            output.y + weight * (stick.y - output.y)
        )
        return output
    }
}
