package dev.steadyplay.filter

import dev.steadyplay.input.*
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

private const val WINDOW_MS = 80L
private const val MAX_GAP_MS = 64L // accept 20 Hz capture, never bridge a silent hold
private const val MIN_JITTER = .001
private const val MIN_PER_CUE = 5

/** One entry per millisecond at most, plus the point bracketing the left edge. */
internal class TouchWindow(val jitter: Double) {
    private val history = ArrayDeque<Sample>(WINDOW_MS.toInt() + 2)
    private val scale = maxOf(jitter, MIN_JITTER)
    private var horizontalChange = 0.0

    fun reset() {
        history.clear()
        horizontalChange = 0.0
    }

    /** Training only: a single jump between stationary positions isn't a sweep. */
    fun sustainedHorizontalChange(): Double {
        if (abs(horizontalChange) < .012) return 0.0
        val end = history.last().stick.x.toDouble()
        for (i in 1 until history.lastIndex) {
            val remaining = (end - history[i].stick.x) / horizontalChange
            if (remaining in .05.. .95) return horizontalChange
        }
        return 0.0
    }

    fun push(sample: Sample): DoubleArray? {
        if (sample.released || sample.ms < 0) {
            reset()
            return null
        }
        val last = history.lastOrNull()
        if (last == null || sample.contact == Contact.DOWN || sample.ms < last.ms ||
            sample.ms - last.ms > MAX_GAP_MS) {
            reset()
        } else if (sample.ms == last.ms) {
            history[history.lastIndex] = sample
            return null
        }
        history.addLast(sample)
        val start = sample.ms - WINDOW_MS
        if (history.first().ms > start) return null
        while (history[1].ms <= start) history.removeFirst()

        // Interpolate only the left edge, using two already observed positions.
        val a = history[0]
        val b = history[1]
        val fraction = (start - a.ms).toDouble() / (b.ms - a.ms)
        val x0 = a.stick.x + fraction * (b.stick.x.toDouble() - a.stick.x)
        val y0 = a.stick.y + fraction * (b.stick.y.toDouble() - a.stick.y)
        var x = 0.0
        var y = 0.0
        var path = 0.0
        var sumX = 0.0
        var sumY = 0.0
        var sumSquared = 0.0
        var anchorX = 0.0
        var anchorY = 0.0
        var prevDx = 0.0
        var prevDy = 0.0
        var reversals = 0
        for (i in 1 until history.size) {
            val stick = history[i].stick
            val nextX = stick.x - x0
            val nextY = stick.y - y0
            val dx = nextX - x
            val dy = nextY - y
            path += sqrt(dx * dx + dy * dy)
            x = nextX
            y = nextY
            sumX += x
            sumY += y
            sumSquared += x * x + y * y

            // Accumulate small steps before testing direction, so high sample
            // rates don't hide a reversal or turn sensor noise into many flips.
            val sx = x - anchorX
            val sy = y - anchorY
            if (sx * sx + sy * sy > scale * scale * .25) {
                if (sx * prevDx + sy * prevDy < 0) reversals++
                prevDx = sx
                prevDy = sy
                anchorX = x
                anchorY = y
            }
        }
        horizontalChange = x
        val net = sqrt(x * x + y * y)
        val n = history.size
        val variance = (sumSquared - (sumX * sumX + sumY * sumY) / n) / n
        return doubleArrayOf(
            net, path * 1000 / WINDOW_MS, if (path > 0) net / path else 0.0,
            reversals.toDouble(), sqrt(maxOf(0.0, variance)) / scale
        )
    }
}

private val Cue.sweep get() = this == Cue.SLOW || this == Cue.FAST

/** Calibration timestamps count contact time. Split *before* computing any statistics. */
private fun settledRuns(samples: List<MarkedSample>): List<List<MarkedSample>> {
    val runs = mutableListOf<List<MarkedSample>>()
    var run: MutableList<MarkedSample>? = null
    var downAt: Long? = null
    for ((index, mark) in samples.withIndex()) {
        val s = mark.sample
        val cue = mark.cue
        if (s.contact != Contact.MOVE) {
            downAt = if (s.contact == Contact.DOWN) s.ms else null
            run = null
            continue
        }
        val down = downAt ?: continue
        // Coalesce positions, never contact boundaries, before counting examples.
        val next = samples.getOrNull(index + 1)?.sample
        if (next?.ms == s.ms && next.contact == Contact.MOVE) continue
        val phase = s.ms % Calibration.PHASE_MS
        val target = cue.target(phase)
        val tolerance = if (cue == Cue.CENTER) .35f else .43f
        if (s.ms !in 0 until Calibration.TOTAL_MS || cue != Calibration.cueAt(s.ms) ||
            mark.settling || phase < 500 || s.ms - down < 350 ||
            hypot(s.stick.x - target.x, s.stick.y - target.y) > tolerance) {
            run = null
            continue
        }
        val last = run?.last()
        if (last == null || last.cue != cue || s.ms - last.sample.ms !in 1..MAX_GAP_MS) {
            run = mutableListOf()
            runs.add(run)
        }
        run.add(mark)
    }
    return runs.filter { it.last().sample.ms - it.first().sample.ms >= WINDOW_MS }
}

private fun List<Double>.median(): Double {
    val values = sorted()
    return (values[(size - 1) / 2] + values[size / 2]) / 2
}

internal fun trainingSet(samples: List<MarkedSample>): TrainingSet {
    // Enough fast-sweep windows can accumulate before the final cue ends.
    // Never promote a cancelled or out-of-order snapshot to a complete profile.
    val first = samples.firstOrNull()?.sample
    val last = samples.lastOrNull()?.sample
    if (first?.contact != Contact.DOWN || first.ms != 0L || last?.ms != Calibration.TOTAL_MS ||
        !last.released || samples.asSequence().zipWithNext { a, b -> a.sample.ms > b.sample.ms }.any { it }) {
        return TrainingSet.Retry("Repeat all six prompts and keep contact until calibration finishes.")
    }
    val runs = settledRuns(samples)
    val holds = runs.filterNot { it.first().cue.sweep }.flatten().groupBy { it.cue }
    val retryHold = TrainingSet.Retry(
        "Too few hold samples. Keep your thumb on each hold target and retry, or use One Euro."
    )
    if (holds.size < 2) return retryHold
    val deviations = mutableListOf<Double>()
    val deflections = mutableListOf<Double>()
    for ((cue, marks) in holds) {
        val x = marks.map { it.sample.stick.x.toDouble() }.median()
        val y = marks.map { it.sample.stick.y.toDouble() }.median()
        for (mark in marks) {
            val stick = mark.sample.stick
            deviations.add(hypot(stick.x - x, stick.y - y))
        }
        if (cue != Cue.CENTER) deflections.add(hypot(x, y))
    }
    val jitter = maxOf(MIN_JITTER, deviations.median())
    val window = TouchWindow(jitter)
    val examples = mutableListOf<Example>()
    val counts = IntArray(Cue.entries.size)
    val side = IntArray(Cue.entries.size)
    val crossings = IntArray(Cue.entries.size)
    var turns = 0
    for (run in runs) {
        window.reset()
        for ((sample, cue) in run) {
            val slot = cue.ordinal
            val features = window.push(sample) ?: continue
            if (cue.sweep) {
                val x = sample.stick.x
                if (abs(x) > .25f) {
                    val sign = if (x > 0f) 1 else -1
                    if (side[slot] == -sign) crossings[slot]++
                    side[slot] = sign
                }
                // Skip target dwell, stationary touches and off-axis/backward motion.
                val phase = sample.ms % Calibration.PHASE_MS
                val expected = cue.target(phase).x - cue.target(phase - WINDOW_MS).x
                val dx = window.sustainedHorizontalChange()
                if (abs(expected) < .018 || dx * expected <= 0 || abs(dx) < .5 * features[0]) continue
                turns++
            }
            counts[slot]++
            examples.add(Example(features, cue, cue.sweep))
        }
    }
    val steady = examples.size - turns
    if (steady < MIN_WINDOWS || Cue.entries.count { !it.sweep && counts[it.ordinal] >= MIN_PER_CUE } < 2) {
        return retryHold
    }
    if (turns < MIN_WINDOWS || counts[Cue.SLOW.ordinal] < MIN_PER_CUE || counts[Cue.FAST.ordinal] < MIN_PER_CUE ||
        crossings[Cue.SLOW.ordinal] < 2 || crossings[Cue.FAST.ordinal] < 3) {
        return TrainingSet.Retry("Follow the target from side to side through both the slow and fast sweeps.")
    }
    return TrainingSet.Ready(examples, FitQuality(steady, turns, jitter, deflections.median()))
}
