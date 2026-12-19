package dev.steadyplay.filter

import dev.steadyplay.input.Cue

internal const val FEATURE_COUNT = 5
internal const val MIN_WINDOWS = 20

/** Counts are usable feature windows, not touch events or contact duration. */
data class FitQuality(val holds: Int, val turns: Int, val jitter: Double, val deflection: Double)

/** Touch-only model, including the transformation learned on the calibration set. */
class Profile(
    val quality: FitQuality,
    means: List<Double>, scales: List<Double>, weights: List<Double>,
    val intercept: Double,
    val version: Int = VERSION
) {
    companion object { const val VERSION = 1 }

    val means: List<Double> = java.util.Collections.unmodifiableList(means.toList())
    val scales: List<Double> = java.util.Collections.unmodifiableList(scales.toList())
    val weights: List<Double> = java.util.Collections.unmodifiableList(weights.toList())

    init {
        require(version == VERSION && intercept.isFinite())
        require(quality.holds >= MIN_WINDOWS && quality.turns >= MIN_WINDOWS)
        require(quality.jitter in 0.0..2.01 && quality.deflection in 0.0..1.01)
        for (values in listOf(this.means, this.scales, this.weights)) {
            require(values.size == FEATURE_COUNT && values.all { it.isFinite() })
        }
        require(this.scales.all { it > 0.0 })
    }
}

sealed interface FitResult {
    data class Success(val profile: Profile) : FitResult
    data class Retry(val reason: String) : FitResult
}

internal data class Example(val features: DoubleArray, val cue: Cue, val turn: Boolean)

internal sealed interface TrainingSet {
    data class Ready(val examples: List<Example>, val quality: FitQuality) : TrainingSet
    data class Retry(val reason: String) : TrainingSet
}
