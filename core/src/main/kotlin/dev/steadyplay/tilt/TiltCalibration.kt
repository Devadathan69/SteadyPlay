package dev.steadyplay.tilt

import kotlin.math.abs
import kotlin.math.sqrt

/** Screen-relative roll in radians, sampled during the dedicated tilt setup. */
data class TiltSample(val ms: Long, val roll: Float)

enum class TiltCue(val prompt: String, val target: Double) {
    NEUTRAL("Hold your normal driving position", 0.0),
    LEFT("Tilt comfortably left", -.70),
    RIGHT("Tilt comfortably right", .70)
}

/** A short, independent setup for games that use phone tilt as steering input. */
class TiltCalibration {
    companion object {
        const val PHASE_MS = 4_000L
        const val TOTAL_MS = PHASE_MS * 3
        fun cueAt(ms: Long) = TiltCue.entries[(ms.coerceIn(0, TOTAL_MS - 1) / PHASE_MS).toInt()]
    }

    private val recorded = ArrayList<MarkedTiltSample>()
    val samples: List<MarkedTiltSample> get() = recorded

    fun record(ms: Long, roll: Float) {
        if (ms !in 0 until TOTAL_MS || !roll.isFinite()) return
        if (recorded.lastOrNull()?.sample?.ms == ms) recorded.removeLast()
        if (recorded.lastOrNull()?.sample?.ms?.let { ms < it } == true) return
        recorded += MarkedTiltSample(TiltSample(ms, roll), cueAt(ms))
    }
}

data class MarkedTiltSample(val sample: TiltSample, val cue: TiltCue)

data class TiltQuality(val neutralSamples: Int, val leftSamples: Int, val rightSamples: Int, val rmse: Double)

/** A compact per-device mapping from calibrated roll to a bounded steering value. */
class TiltProfile(
    val neutralRoll: Double,
    val slope: Double,
    val deadZone: Double,
    val quality: TiltQuality
) {
    init {
        require(neutralRoll.isFinite() && slope.isFinite() && deadZone in 0.0..0.35)
        require(abs(slope) in .20..20.0 && quality.rmse in 0.0..1.0)
    }

    /** Maps a screen-relative roll reading into the game's -1..1 steering axis. */
    fun steering(roll: Float): Float {
        if (!roll.isFinite()) return 0f
        val raw = ((roll - neutralRoll) * slope).coerceIn(-1.0, 1.0)
        val magnitude = abs(raw)
        if (magnitude <= deadZone) return 0f
        val shaped = ((magnitude - deadZone) / (1.0 - deadZone)).coerceIn(0.0, 1.0)
        return (if (raw < 0) -shaped else shaped).toFloat()
    }
}

sealed interface TiltFitResult {
    data class Success(val profile: TiltProfile) : TiltFitResult
    data class Retry(val reason: String) : TiltFitResult
}

/**
 * Fits y = slope * (roll - neutral) from three deliberate poses.  The neutral
 * mean is fitted first, which keeps the runtime mapping centred at zero.
 */
fun fitTilt(samples: List<MarkedTiltSample>): TiltFitResult {
    if (samples.isEmpty() || samples.zipWithNext { a, b -> a.sample.ms > b.sample.ms }.any { it }) {
        return TiltFitResult.Retry("Keep the phone steady and complete all three tilt prompts.")
    }
    val grouped = samples.groupBy { it.cue }
    fun usable(cue: TiltCue) = grouped[cue].orEmpty().filter { it.sample.roll.isFinite() }
    val neutral = usable(TiltCue.NEUTRAL)
    val left = usable(TiltCue.LEFT)
    val right = usable(TiltCue.RIGHT)
    if (neutral.size < 40 || left.size < 40 || right.size < 40) {
        return TiltFitResult.Retry("Not enough IMU readings. Hold each position until the prompt changes.")
    }
    val centre = neutral.map { it.sample.roll.toDouble() }.average()
    if (!centre.isFinite()) return TiltFitResult.Retry("The orientation sensor did not provide valid readings.")
    val train = left + right
    var denominator = 0.0
    var numerator = 0.0
    for (row in train) {
        val x = row.sample.roll - centre
        denominator += x * x
        numerator += x * row.cue.target
    }
    if (denominator < .002) return TiltFitResult.Retry("Tilt farther left and right, then try again.")
    val slope = numerator / denominator
    if (!slope.isFinite() || abs(slope) !in .20..20.0) {
        return TiltFitResult.Retry("Could not map this tilt range. Repeat the left and right holds.")
    }
    val leftMean = left.map { it.sample.roll.toDouble() }.average()
    val rightMean = right.map { it.sample.roll.toDouble() }.average()
    if ((leftMean - centre) * slope >= -.08 || (rightMean - centre) * slope <= .08) {
        return TiltFitResult.Retry("Left and right did not produce distinct tilt readings. Please retry.")
    }
    val rmse = sqrt(train.sumOf { row ->
        val predicted = slope * (row.sample.roll - centre)
        val error = predicted - row.cue.target
        error * error
    } / train.size)
    if (!rmse.isFinite() || rmse > .45) {
        return TiltFitResult.Retry("Tilt readings were too variable. Brace the phone and try again.")
    }
    val jitter = neutral.map { abs(it.sample.roll - centre) }.sorted().let { values ->
        (values[(values.size - 1) / 2] + values[values.size / 2]) / 2
    }
    val deadZone = (abs(slope) * jitter * 3.0).coerceIn(.015, .20)
    return TiltFitResult.Success(TiltProfile(centre, slope, deadZone,
        TiltQuality(neutral.size, left.size, right.size, rmse)))
}
