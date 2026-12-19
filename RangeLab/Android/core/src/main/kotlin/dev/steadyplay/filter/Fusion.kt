package dev.steadyplay.filter

import dev.steadyplay.input.*
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

private const val AXES = 6
private const val PERIOD = 10L
private const val COUNT = 40
private const val SPAN = COUNT * PERIOD
private const val GYRO_FLOOR = .012 // rad/s
private const val ACCEL_FLOOR = .08 // m/s²

/** Session only. No history or calibration examples travel with the coefficients. */
class MotionProfile internal constructor(
    private val scale: DoubleArray,
    private val weights: Array<DoubleArray>
) {
    internal fun predict(row: DoubleArray, axis: Int): Double {
        var value = 0.0
        for (j in 0 until AXES) value += weights[axis][j] * feature(row[j], scale[j])
        return value
    }
}

private fun feature(value: Double, scale: Double) = (value / scale).coerceIn(-3.0, 3.0)

// The source supplies landscape axes, the older reading's age and null for unreliable
// pairs. Never bridge a missing pair, a re-grip, a step or a long touch silence.
private class PairedHistory {
    private val points = ArrayDeque<Sample>()
    private val grid = Array(COUNT) { DoubleArray(AXES + 2) }
    private val mean = DoubleArray(AXES + 2)

    fun reset() = points.clear()

    fun push(s: Sample) {
        val m = s.motion
        if (s.released || s.ms < 0 || m == null || m.elapsedSinceSampleMs !in 0f..30f ||
            abs(m.gyroX) !in 0f..6f || abs(m.gyroY) !in 0f..6f || abs(m.gyroZ) !in 0f..6f ||
            hypot(hypot(m.accelX, m.accelY), m.accelZ) !in 5f..16f) {
            reset()
            return
        }
        val last = points.lastOrNull()
        if (last != null && (s.contact == Contact.DOWN || s.ms - last.ms !in 0..35 ||
                hypot(s.stick.x - last.stick.x, s.stick.y - last.stick.y) >= .07f)) reset()
        if (points.lastOrNull()?.ms == s.ms) points.removeLast()
        points.addLast(s)
        while (points.size > 1 && points[1].ms <= s.ms - SPAN) points.removeFirst()
    }

    // Both streams on one trailing 100 Hz grid. Interpolate within already observed
    // intervals only. The buffer is reused; training takes a copy of accepted rows.
    fun window(): Array<DoubleArray>? {
        val start = (points.lastOrNull()?.ms ?: return null) - SPAN
        if (points.first().ms > start) return null
        mean.fill(0.0)
        var index = 1
        for (i in grid.indices) {
            val t = start + (i + 1) * PERIOD
            while (points[index].ms < t) index++
            val a = points[index - 1]
            val b = points[index]
            val f = (t - a.ms).toDouble() / (b.ms - a.ms)
            fun at(x: Float, y: Float) = x + (y - x) * f
            val u = a.motion!!
            val v = b.motion!!
            val r = grid[i]
            r[0] = at(u.gyroX, v.gyroX)
            r[1] = at(u.gyroY, v.gyroY)
            r[2] = at(u.gyroZ, v.gyroZ)
            r[3] = at(u.accelX, v.accelX)
            r[4] = at(u.accelY, v.accelY)
            r[5] = at(u.accelZ, v.accelZ)
            r[6] = at(a.stick.x, b.stick.x)
            r[7] = at(a.stick.y, b.stick.y)
            for (j in mean.indices) mean[j] += r[j] / COUNT
        }
        // Local DC estimates remove gravity, gyro bias and the held stick position.
        var rotation = 0.0
        var acceleration = 0.0
        var jitter = 0.0
        var driftX = 0.0
        var driftY = 0.0
        for ((i, r) in grid.withIndex()) {
            for (j in mean.indices) r[j] -= mean[j]
            rotation += r[0] * r[0] + r[1] * r[1] + r[2] * r[2]
            acceleration += r[3] * r[3] + r[4] * r[4] + r[5] * r[5]
            jitter += r[6] * r[6] + r[7] * r[7]
            if (i < COUNT / 2) {
                driftX += r[6]
                driftY += r[7]
            }
        }
        val rms = sqrt(jitter / COUNT)
        if (sqrt(rotation / COUNT) < GYRO_FLOOR && sqrt(acceleration / COUNT) < ACCEL_FLOOR) return null
        if (rms !in .002.. .06 || hypot(driftX, driftY) * 4 / COUNT > rms * .8) return null
        return grid
    }
}

// Ridge on clipped, RMS-scaled columns. Coordinate descent on a 6x6 Gram matrix
// keeps the work bounded even for collinear sensors. No intercept after DC removal.
private fun regress(rows: List<DoubleArray>): MotionProfile {
    val scale = DoubleArray(AXES) { j ->
        maxOf(if (j < 3) GYRO_FLOOR else ACCEL_FLOOR, sqrt(rows.sumOf { it[j] * it[j] } / rows.size))
    }
    val gram = Array(AXES) { DoubleArray(AXES + 2) }
    for (row in rows) {
        val x = DoubleArray(AXES) { feature(row[it], scale[it]) }
        for (j in x.indices) {
            for (k in x.indices) gram[j][k] += x[j] * x[k]
            for (k in 6..7) gram[j][k] += x[j] * row[k].coerceIn(-.06, .06)
        }
    }
    val weights = Array(2) { axis ->
        val w = DoubleArray(AXES)
        repeat(40) {
            for (j in w.indices) {
                var target = gram[j][AXES + axis]
                for (k in w.indices) if (k != j) target -= gram[j][k] * w[k]
                w[j] = target / (gram[j][j] + .08 * rows.size)
            }
        }
        w
    }
    return MotionProfile(scale, weights)
}

// Out-of-sample improvement vs predicting no disturbance. Unlike correlation
// alone this also penalizes the wrong amplitude. Require agreement in both halves.
private fun MotionProfile.reliable(grid: Array<DoubleArray>): Boolean {
    for (start in 0 until COUNT step COUNT / 2) {
        var energy = 0.0
        var error = 0.0
        for (i in start until start + COUNT / 2) {
            val r = grid[i]
            for (axis in 0..1) {
                val target = r[AXES + axis]
                val miss = target - predict(r, axis)
                energy += target * target
                error += miss * miss
            }
        }
        if (energy < COUNT / 2 * .002 * .002 || error > energy * .45) return false
    }
    return true
}

/** Fit on disjoint settled hold windows. Each qualifying cue must generalize
 * from the others before refitting on the combined calibration data. */
fun fitMotion(samples: List<MarkedSample>): MotionProfile? {
    val history = PairedHistory()
    val blocks = mutableMapOf<Cue, MutableList<Array<DoubleArray>>>()
    var previous: Cue? = null
    var down: Long? = null
    var last = -1L
    for ((s, cue, settling) in samples) {
        if (s.ms < last || s.ms !in 0..Calibration.TOTAL_MS) return null
        last = s.ms
        if (s.contact == Contact.DOWN) down = s.ms
        if (s.released) down = null
        if (previous != cue) history.reset()
        previous = cue
        val target = cue.target(0)
        if (down == null || s.ms - down < 350 || settling || s.ms % Calibration.PHASE_MS < 500 ||
            cue != Calibration.cueAt(s.ms) || cue == Cue.SLOW || cue == Cue.FAST ||
            hypot(s.stick.x - target.x, s.stick.y - target.y) > .35f) {
            history.reset()
            continue
        }
        history.push(s)
        val grid = history.window() ?: continue
        blocks.getOrPut(cue) { mutableListOf() }.add(Array(COUNT) { grid[it].copyOf() })
        history.reset()
    }
    val holds = blocks.values.filter { it.size >= 4 }
    if (holds.size < 3) return null
    fun trainExcept(index: Int) = regress(holds.filterIndexed { i, _ -> i != index }
        .flatten().flatMap { it.asList() })
    for ((i, test) in holds.withIndex()) {
        val model = trainExcept(i)
        if (test.count { model.reliable(it) } < .75 * test.size) return null
    }
    return trainExcept(-1)
}

/** Wrap a fresh full-strength touch filter; apply Blend outside this wrapper. */
fun withMotion(touch: SteeringFilter, profile: MotionProfile): MotionFilter = MotionFilter(touch, profile)

class MotionFilter internal constructor(
    private val touch: SteeringFilter,
    private val profile: MotionProfile
) : SteeringFilter {
    private val history = PairedHistory()
    private var last: Sample? = null
    private var corrected = false
    /** True only when the latest apply actually used a correction. */
    val usingMotion: Boolean get() = corrected

    override fun reset() {
        touch.reset()
        history.reset()
        last = null
        corrected = false
    }

    override fun apply(input: Sample): Stick {
        val warm = touch.apply(input)
        corrected = false
        history.push(input)
        val previous = last
        last = input.takeUnless { it.released || it.ms < 0 }
        if (previous == null || input.ms <= previous.ms) return warm
        val grid = history.window() ?: return warm
        if (!profile.reliable(grid)) return warm

        // A smoothed touch can lag the raw wobble. Only subtract the component
        // still present along the prediction, never cross the fitted hold centre.
        val r = grid.last()
        val x = profile.predict(r, 0)
        val y = profile.predict(r, 1)
        val length = hypot(x, y)
        if (length < .001 || length > .09) return warm
        // A new movement can be hidden in an otherwise excellent window.
        if (hypot(x - r[6], y - r[7]) > minOf(.012, .5 * length + .002)) return warm
        val dx = (warm.x - input.stick.x) + r[6]
        val dy = (warm.y - input.stick.y) + r[7]
        val overlap = (x * dx + y * dy) / length
        val correction = .5 * minOf(overlap, length, .03)
        if (correction <= 0) return warm
        val result = Stick.normalized((warm.x - x * correction / length).toFloat(),
            (warm.y - y * correction / length).toFloat())
        corrected = result != warm
        return result
    }

    override fun heldAt(ms: Long, latest: Stick): Stick {
        // Blend supplies the already mixed position. Let the warm filter project
        // from that value without modifying its state. Raw has no settling of its own.
        val projected = touch.heldAt(ms, latest)
        val target = last ?: return projected
        if (!corrected || projected != latest || ms <= target.ms) return projected
        val age = ms - target.ms
        if (age <= 16) return latest
        if (age >= 116) return target.stick
        val t = (age - 16) / 100f
        return Stick.normalized(latest.x + t * (target.stick.x - latest.x),
            latest.y + t * (target.stick.y - latest.y))
    }
}
