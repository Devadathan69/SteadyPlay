package dev.steadyplay.filter

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

private const val MIN_SCALE = 1e-6
private const val CLIP = 4.0
private const val L2 = .001
private const val ITERATIONS = 480

private fun standardize(value: Double, mean: Double, scale: Double): Double =
    ((value - mean) / scale).coerceIn(-CLIP, CLIP)

private fun sigmoid(logit: Double): Double {
    val e = exp(-abs(logit))
    return if (logit >= 0.0) 1.0 / (1.0 + e) else e / (1.0 + e)
}

/** Invalid windows cannot trigger the fast turn path. */
internal fun Profile.turnProbability(features: DoubleArray): Double {
    if (features.size != FEATURE_COUNT) return 0.0
    var logit = intercept
    for (j in features.indices) {
        if (!features[j].isFinite()) return 0.0
        logit += weights[j] * standardize(features[j], means[j], scales[j])
    }
    return if (logit.isFinite()) sigmoid(logit) else 0.0
}

/** Full-batch logistic regression. Cue selection and window eligibility precede training. */
internal fun train(data: TrainingSet.Ready): FitResult {
    val examples = data.examples.toTypedArray()
    val quality = data.quality
    val turns = examples.count { it.turn }
    val holds = examples.size - turns
    if (holds < MIN_WINDOWS || turns < MIN_WINDOWS || holds != quality.holds || turns != quality.turns) {
        return FitResult.Retry("Repeat the holds and sweeps for more usable windows.")
    }
    if (quality.jitter !in 0.0..2.01 || quality.deflection !in 0.0..1.01 ||
        examples.any { it.features.size != FEATURE_COUNT || it.features.any { x -> !x.isFinite() } }) {
        return FitResult.Retry("Invalid touch measurements. Please repeat calibration.")
    }

    // Each class contributes half of both the normalization statistics and the loss.
    val mass = DoubleArray(examples.size) { if (examples[it].turn) .5 / turns else .5 / holds }
    val means = DoubleArray(FEATURE_COUNT)
    val scales = DoubleArray(FEATURE_COUNT)
    for ((i, example) in examples.withIndex()) {
        for (j in means.indices) means[j] += mass[i] * example.features[j]
    }
    for ((i, example) in examples.withIndex()) {
        for (j in scales.indices) {
            val delta = example.features[j] - means[j]
            scales[j] += mass[i] * delta * delta
        }
    }
    for (j in scales.indices) {
        if (!means[j].isFinite() || !scales[j].isFinite()) {
            return FitResult.Retry("Touch measurements are out of range. Please repeat calibration.")
        }
        scales[j] = sqrt(scales[j]).coerceAtLeast(MIN_SCALE)
    }
    val rows = Array(examples.size) { i ->
        DoubleArray(FEATURE_COUNT) { j -> standardize(examples[i].features[j], means[j], scales[j]) }
    }

    // Logistic curvature is at most 1/4. Each standardized column has weighted
    // second moment <= 1; include the unpenalized intercept in the step bound.
    val step = 1.0 / ((FEATURE_COUNT + 1) * .25 + L2)
    val weights = DoubleArray(FEATURE_COUNT)
    val gradient = DoubleArray(FEATURE_COUNT)
    var intercept = 0.0
    repeat(ITERATIONS) {
        gradient.fill(0.0)
        var biasGradient = 0.0
        for (i in rows.indices) {
            val row = rows[i]
            var logit = intercept
            for (j in row.indices) logit += weights[j] * row[j]
            val target = if (examples[i].turn) 1.0 else 0.0
            val error = mass[i] * (sigmoid(logit) - target)
            biasGradient += error
            for (j in row.indices) gradient[j] += error * row[j]
        }
        intercept -= step * biasGradient
        for (j in weights.indices) weights[j] -= step * (gradient[j] + L2 * weights[j])
    }
    if (!intercept.isFinite() || weights.any { !it.isFinite() } || weights.all { abs(it) < 1e-8 }) {
        return FitResult.Retry("Could not distinguish holds from sweeps. Please repeat calibration.")
    }
    return FitResult.Success(Profile(quality, means.toList(), scales.toList(), weights.toList(), intercept))
}
