package dev.steadyplay.filter

import dev.steadyplay.input.*
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.hypot

/** Fit a snapshot on a worker thread. A retry must never replace a previous profile. */
fun fit(samples: List<MarkedSample>): FitResult = when (val data = trainingSet(samples)) {
    is TrainingSet.Retry -> FitResult.Retry(data.reason)
    is TrainingSet.Ready -> train(data)
}

/** Each live run and each replay lane needs its own history. V1 profiles are touch only. */
fun newFilter(profile: Profile, useMotion: Boolean = false) = PersonalizedFilter(profile, useMotion)

class PersonalizedFilter internal constructor(
    private val profile: Profile,
    val motionFallback: Boolean
) : SteeringFilter {
    private val window = TouchWindow(profile.quality.jitter)
    private var previous: Sample? = null
    private var output = Stick.ZERO
    private var cutoff = HOLD_HZ

    // A deliberate step may arrive with no recent MOVEs. Don't wait for the history
    // window to fill to respond to a change far outside the calibrated noise floor.
    private val stepThreshold = maxOf(.18 * profile.quality.deflection, 6 * profile.quality.jitter)
        .coerceIn(.10, .50)

    override fun reset() {
        previous = null
        output = Stick.ZERO
        cutoff = HOLD_HZ
        window.reset()
    }

    override fun apply(input: Sample): Stick {
        if (input.released || input.ms < 0) {
            reset()
            return Stick.ZERO
        }
        val last = previous
        if (last == null || input.contact == Contact.DOWN) {
            reset()
            window.push(input)
            previous = input
            output = input.stick
            return output
        }
        if (input.ms < last.ms) return output
        val features = window.push(input)
        val dt = input.ms - last.ms
        val delta = hypot(input.stick.x - last.stick.x, input.stick.y - last.stick.y)
        if (dt == 0L) {
            // Preserve the latest target, but don't integrate a second time.
            if (delta >= stepThreshold) cutoff = TURN_HZ
            previous = input
            return output
        }
        output = heldAt(input.ms, output)
        val probability = when {
            delta >= stepThreshold -> 1.0
            features == null -> 0.0
            else -> profile.turnProbability(features)
        }
        // Smoothstep keeps uncertain holds near the low cutoff and confident turns fast.
        val t = ((probability - .25) / .6).coerceIn(0.0, 1.0)
        cutoff = HOLD_HZ + (TURN_HZ - HOLD_HZ) * t * t * (3 - 2 * t)
        output = approach(output, input.stick, minOf(dt, GRACE_MS))
        previous = input
        return output
    }

    // Pure projection: a rendered frame can precede a batch of older real events.
    override fun heldAt(ms: Long, latest: Stick): Stick {
        val last = previous ?: return latest
        val age = ms - last.ms
        return when {
            age <= GRACE_MS || latest == last.stick -> latest
            age >= 770L -> last.stick
            else -> approach(latest, last.stick, age - GRACE_MS)
        }
    }

    private fun approach(from: Stick, target: Stick, dtMs: Long): Stick {
        val alpha = (1 - exp(-2 * PI * cutoff * dtMs / 1000.0)).toFloat()
        return Stick.normalized(from.x + alpha * (target.x - from.x), from.y + alpha * (target.y - from.y))
    }

    // Initial development settings. Use the same sparse-contact grace as the reference.
    private companion object {
        const val HOLD_HZ = 1.6
        const val TURN_HZ = 48.0
        const val GRACE_MS = 16L
    }
}
