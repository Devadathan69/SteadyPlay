package dev.steadyplay.filter

import dev.steadyplay.input.Sample
import kotlin.math.sqrt

/**
 * A clear, small, sustained translation can fall below V2's drift threshold.
 * Fit the last 240 ms to a line in time, weighting by duration, so a batch of
 * densely spaced events cannot dominate a quieter part of the same gesture.
 * The estimate only sets a minimum response in Hz. It never predicts position.
 *
 * Deliberately conservative: heavily noisy corrections may be left to V2,
 * and a long, almost linear part of very slow involuntary motion can pass.
 * These thresholds are engineering choices, not validated clinical cutoffs.
 */
internal class SlowStroke(jitter: Double, private val assessHold: Boolean = false) {
    private val samples = ArrayDeque<Sample>(SPAN.toInt() + 2)
    private val minimumTravel = maxOf(.005, jitter)

    var holdEvidence = 0.0
        private set

    fun reset() {
        samples.clear()
        holdEvidence = 0.0
    }

    /** Called only on active contacts. Caller clears history on release and large steps. */
    fun observe(sample: Sample): Double {
        holdEvidence = 0.0
        val last = samples.lastOrNull()
        if (last != null) {
            when (sample.ms - last.ms) {
                0L -> {
                    samples[samples.lastIndex] = sample
                    return 0.0
                }
                !in 1L..64L -> reset()
            }
        }
        samples.addLast(sample)
        val start = sample.ms - SPAN
        if (samples.first().ms > start) return 0.0
        while (samples[1].ms <= start) samples.removeFirst()

        // Normalize elapsed time to [-0.5, 0.5]. Its integral is zero and its
        // variance is 1/12. Integrate each observed line segment exactly, clipping
        // the first at the left edge. This avoids a sampling-rate dependent fit.
        var meanX = 0.0
        var meanY = 0.0
        var covX = 0.0
        var covY = 0.0
        var secondMoment = 0.0
        for (i in 1 until samples.size) {
            val a = samples[i - 1]
            val b = samples[i]
            val left = maxOf(a.ms, start)
            val width = (b.ms - left).toDouble() / SPAN
            val midTime = (left - start).toDouble() / SPAN + .5 * width - .5
            val fraction = (b.ms - left).toDouble() / (b.ms - a.ms)
            val dx = (b.stick.x.toDouble() - a.stick.x) * fraction
            val dy = (b.stick.y.toDouble() - a.stick.y) * fraction
            val x = b.stick.x - .5 * dx
            val y = b.stick.y - .5 * dy
            meanX += width * x
            meanY += width * y
            covX += width * (midTime * x + width * dx / 12)
            covY += width * (midTime * y + width * dy / 12)
            secondMoment += width * (x * x + y * y + (dx * dx + dy * dy) / 12)
        }
        val variance = secondMoment - meanX * meanX - meanY * meanY
        if (variance <= 1e-10) return 0.0
        val explained = 12 * (covX * covX + covY * covY)
        val travel = sqrt(12 * explained) // fitted stick radii over this window
        val coherence = explained / variance
        if (assessHold) {
            // Little of the motion follows a line over the full window. Keep any
            // coherent translation on the original response, even below the noise floor.
            holdEvidence = ((.42 - coherence) / .35).coerceIn(0.0, 1.0)
        }
        val straight = ((coherence - .945) / .045).coerceIn(0.0, 1.0)
        val moving = ((travel - minimumTravel) / minimumTravel).coerceIn(0.0, 1.0)
        val slow = ((.24 - travel) / .06).coerceIn(0.0, 1.0)
        return 3.25 * straight * moving * slow
    }

    private companion object {
        const val SPAN = 240L
    }
}
