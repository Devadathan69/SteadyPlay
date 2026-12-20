package dev.steadyplay.filter

import dev.steadyplay.input.*
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow

/** Fit a snapshot on a worker thread. A retry must never replace a previous profile. */
fun fit(samples: List<MarkedSample>): FitResult = when (val data = trainingSet(samples)) {
    is TrainingSet.Retry -> FitResult.Retry(data.reason)
    is TrainingSet.Ready -> train(data)
}

/** Each live run and each replay lane needs its own history. V1 profiles are touch only. */
fun newFilter(profile: Profile, useMotion: Boolean = false) = PersonalizedFilter(profile, useMotion)

/** Player-facing response. Keep newFilter() as the frozen V2 benchmark. */
fun newLiveFilter(profile: Profile): SteeringFilter =
    PersonalizedFilter(profile, motionFallback = false, followCorrections = true, quietHold = true)

/** Frozen 0.3 response for comparisons with the previous shipping filter. */
fun previousLiveFilter(profile: Profile): SteeringFilter =
    PersonalizedFilter(profile, motionFallback = false, followCorrections = true)

/** Frozen original response for reproducible paired comparison. */
fun originalFilter(profile: Profile) = PersonalizedFilter(profile, false, legacy = true)

class PersonalizedFilter internal constructor(
    private val profile: Profile,
    val motionFallback: Boolean,
    private val legacy: Boolean = false,
    followCorrections: Boolean = false,
    private val quietHold: Boolean = false
) : SteeringFilter {
    private val window = TouchWindow(profile.quality.jitter)
    private val slowStroke = if (followCorrections) SlowStroke(profile.quality.jitter, quietHold) else null
    private var previous: Sample? = null
    private var output = Stick.ZERO
    private var cutoff = HOLD_HZ
    private var grace = GRACE_MS.toDouble()
    private var trend = Stick.ZERO
    private var baseline = Stick.ZERO
    private var activity = Stick.ZERO

    // A deliberate step may arrive with no recent MOVEs. Don't wait for the history
    // window to fill to respond to a change far outside the calibrated noise floor.
    private val stepThreshold = maxOf(.18 * profile.quality.deflection, 6 * profile.quality.jitter)
        .coerceIn(.10, .50)

    override fun reset() {
        previous = null
        output = Stick.ZERO
        cutoff = HOLD_HZ
        grace = GRACE_MS.toDouble()
        trend = Stick.ZERO
        baseline = Stick.ZERO
        activity = Stick.ZERO
        window.reset()
        slowStroke?.reset()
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
            slowStroke?.observe(input)
            previous = input
            output = input.stick
            trend = output
            baseline = output
            return output
        }
        if (input.ms < last.ms) return output
        val features = window.push(input)
        val dt = input.ms - last.ms
        val delta = hypot(input.stick.x - last.stick.x, input.stick.y - last.stick.y)
        if (delta >= stepThreshold) slowStroke?.reset()
        val correctionFloor = slowStroke?.observe(input)
        if (dt == 0L) {
            // Preserve the latest target, but don't integrate a second time.
            if (delta >= stepThreshold) cutoff = TURN_HZ
            previous = input
            return output
        }
        val activeMs = minOf(dt, grace.toLong())
        output = heldAt(input.ms, output)
        val probability = when {
            delta >= stepThreshold -> 1.0
            features == null -> 0.0
            else -> profile.turnProbability(features)
        }
        // Smoothstep keeps uncertain holds near the low cutoff and confident turns fast.
        val t = ((probability - .25) / .6).coerceIn(0.0, 1.0)
        val confidence = t * t * (3 - 2 * t)
        if (legacy) {
            cutoff = HOLD_HZ + (TURN_HZ - HOLD_HZ) * confidence
        } else {
            // Short arcs of oscillation also look straight over 80 ms. Require the
            // trend to clear the user's noise floor before opening up the cutoff.
            if (dt > 64 || delta >= stepThreshold) {
                trend = input.stick
                baseline = input.stick
                activity = Stick.ZERO
            } else {
                trend = approach(trend, input.stick, dt, 2.0)
                baseline = approach(baseline, input.stick, dt, .65)
                grace += .2 * (dt.coerceIn(4, 20) - grace)
            }
            val noise = profile.quality.jitter.coerceIn(.003, .07)
            val drift = hypot(trend.x - baseline.x, trend.y - baseline.y)
            val evidence = ((drift / noise - 2.0) / 3).coerceIn(0.0, 1.0)
            activity = approach(activity, Stick.normalized(trend.x - baseline.x, trend.y - baseline.y), dt, 1.35)
            // Average the vector, not the speed: repeated opposing motions cancel.
            val correction = ((hypot(activity.x, activity.y) - .009 - .16 * noise) / .015).coerceIn(0.0, 1.0)
            val fast = delta >= stepThreshold || (features != null && features[0] > maxOf(.18, 5 * noise) && features[2] > .85)
            // Strengthen smoothing on steady contact, not on clear translations.
            val moving = ((drift / noise - .50) / .8).coerceIn(0.0, 1.0)
            val steady = slowStroke?.holdEvidence ?: 0.0
            val holdHz = .74 - .20 * steady * (1 - moving * moving * (3 - 2 * moving))
            cutoff = if (fast) TURN_HZ else holdHz + correction * 1.65 + confidence * evidence.pow(3) * 23.0
            // Only increase response to an established slow correction. Keep the
            // fast path intact and never extrapolate beyond the measured stick.
            if (correctionFloor != null) cutoff = maxOf(cutoff, correctionFloor)
        }
        output = approach(output, input.stick, activeMs)
        previous = input
        return output
    }

    // Pure projection: a rendered frame can precede a batch of older real events.
    override fun heldAt(ms: Long, latest: Stick): Stick {
        val last = previous ?: return latest
        val age = ms - last.ms
        return when {
            age <= grace.toLong() || latest == last.stick -> latest
            age >= 770L -> last.stick
            // With no new observation there is no measured oscillation to reject.
            else -> approach(latest, last.stick, age - grace.toLong(), if (quietHold) maxOf(cutoff, .74) else cutoff)
        }
    }

    private fun approach(from: Stick, target: Stick, dtMs: Long, hz: Double = cutoff): Stick {
        val alpha = (1 - exp(-2 * PI * hz * dtMs / 1000.0)).toFloat()
        return Stick.normalized(from.x + alpha * (target.x - from.x), from.y + alpha * (target.y - from.y))
    }

    // Initial development settings. Use the same sparse-contact grace as the reference.
    private companion object {
        const val HOLD_HZ = 1.6
        const val TURN_HZ = 48.0
        const val GRACE_MS = 16L
    }
}
