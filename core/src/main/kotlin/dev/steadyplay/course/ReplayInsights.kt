package dev.steadyplay.course

import dev.steadyplay.input.Contact
import dev.steadyplay.input.Raw
import dev.steadyplay.input.SteeringFilter
import dev.steadyplay.input.Stick
import java.util.concurrent.CancellationException
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Hold RMS is in stick radii. Positive reduction means less variation than Raw.
 * Delays are signed algorithmic differences against the same raw turn, never
 * differences between dock times. Unmatched turns do not count as zero delay.
 */
data class LaneInsights(
    val holdRms: Double?,
    val reductionPct: Double?,
    val addedDelayMs: Double?,
    val p95DelayMs: Long?,
    val matchedTurns: Int,
    val passed: Int,
    val missed: Int,
    val pending: Int
)

data class ReplayInsights(
    val lanes: List<LaneInsights>,
    val labelled: Boolean,
    val holdMs: Long,
    /** Raw 50% crossings in trace time, including turns a filter did not match. */
    val turnMarkersMs: List<Int>
) {
    val turns: Int get() = turnMarkersMs.size

    companion object {
        /**
         * Run on a worker with independent, fresh filters in replay order (Raw first).
         * Courses supply the final gameplay counters only. Signal analysis covers the
         * same time span in every lane even when a rover docks earlier than its peers.
         * UI frame samples are deliberately excluded.
         */
        fun analyze(trace: Trace, filters: List<SteeringFilter>, courses: List<Course>): ReplayInsights {
            require(filters.firstOrNull() is Raw && filters.size == courses.size)
            require(courses.all { it.layout == trace.layout })
            val raw = Signal(trace, filters.first())
            val labelled = trace.isTutorial && trace == Trace.tutorial(trace.layout)
            val cues = if (labelled) tutorialCues(trace.layout) else estimateCues(raw, trace)
            val anchors = cues.turns.mapNotNull { turn ->
                turn.crossing(raw)?.let { turn to it }
            }
            val reference = raw.rms(cues.holds)
            val results = filters.mapIndexed { index, filter ->
                val signal = if (index == 0) raw else Signal(trace, filter)
                val rms = if (index == 0) reference else signal.rms(cues.holds)
                // An almost stationary denominator makes percentage changes misleading.
                val reduction = if (reference != null && reference >= .001 && rms != null) {
                    100.0 * (1.0 - rms / reference)
                } else null
                val delays = anchors.mapNotNull { (turn, t) ->
                    turn.crossing(signal)?.let { (it - t).toLong() }
                }.sorted()
                val n = delays.size
                val median = if (n == 0) null else (delays[(n - 1) / 2] + delays[n / 2]) * .5
                val p95 = if (n == 0) null else delays[ceil(n * .95).toInt() - 1]
                val c = courses[index]
                LaneInsights(rms, reduction, median, p95, n, c.passed, c.missed,
                    c.layout.gates.size - c.passed - c.missed)
            }
            return ReplayInsights(results, labelled, cues.holds.sumOf { it.length.toLong() }, anchors.map { it.second })
        }
    }
}

private data class Period(val start: Int, val end: Int) {
    val length get() = end - start
}

private data class Cues(
    val holds: MutableList<Period> = mutableListOf(),
    val turns: MutableList<Turn> = mutableListOf()
)

/** One millisecond of weight per output, not per callback. The query step does
 * not imply millisecond touch accuracy. Only real events advance filter state.
 */
private class Signal(trace: Trace, filter: SteeringFilter) {
    val x = FloatArray(trace.durationMs.toInt())
    val y = FloatArray(x.size)

    init {
        filter.reset()
        for ((index, sample) in trace.samples.withIndex()) {
            if (Thread.currentThread().isInterrupted) throw CancellationException()
            if (sample.contact == Contact.DOWN || sample.released) filter.reset()
            if (sample.released) continue
            val latest = filter.apply(sample)
            val end = trace.samples.getOrNull(index + 1)?.ms ?: trace.durationMs
            // Same-time samples are consumed in order, but only the last has duration.
            for (t in sample.ms.toInt() until end.toInt()) {
                val stick = filter.heldAt(t.toLong(), latest)
                x[t] = stick.x
                y[t] = stick.y
            }
        }
    }

    fun mean(start: Int, end: Int): Stick {
        var sx = 0.0
        var sy = 0.0
        for (t in start until end) {
            sx += x[t]
            sy += y[t]
        }
        return Stick((sx / (end - start)).toFloat(), (sy / (end - start)).toFloat())
    }

    fun energy(start: Int, end: Int, center: Stick): Double {
        var sum = 0.0
        for (t in start until end) {
            val dx = x[t].toDouble() - center.x
            val dy = y[t].toDouble() - center.y
            sum += dx * dx + dy * dy
        }
        return sum
    }

    /** Demean each hold independently so the intended turn itself adds no wobble. */
    fun rms(holds: List<Period>): Double? {
        var total = 0.0
        var duration = 0
        for (period in holds) {
            val center = mean(period.start, period.end)
            total += energy(period.start, period.end, center)
            duration += period.length
        }
        return if (duration == 0) null else sqrt(total / duration)
    }
}

private data class Turn(val before: Stick, val after: Stick, val window: Period) {
    /** First 50% projected crossing maintained for 20 ms within the same contact. */
    fun crossing(signal: Signal): Int? {
        val dx = after.x - before.x
        val dy = after.y - before.y
        val threshold = .5f * (dx * dx + dy * dy)
        var since = -1
        for (t in window.start until window.end) {
            val progress = (signal.x[t] - before.x) * dx + (signal.y[t] - before.y) * dy
            if (progress < threshold) {
                since = -1
            } else if (t == window.start) {
                return null // Already past halfway when observation began.
            } else if (since < 0) {
                since = t
            } else if (t - since >= 20) {
                return since
            }
        }
        return null
    }
}

/** Only scripted traces carry known intent. Trim the settling part of every leg. */
private fun tutorialCues(layout: CourseLayout): Cues = when (layout) {
    CourseLayout.TILT -> Cues(mutableListOf(Period(500, 2600)), mutableListOf())
    CourseLayout.SWITCHBACK -> Cues(
        mutableListOf(Period(500, 2650), Period(3150, 8100)),
        mutableListOf(Turn(Stick(0f, -.91f), Stick(.91f, 0f), Period(2450, 3650)))
    )
    CourseLayout.PRECISION -> Cues(
        mutableListOf(Period(500, 2900), Period(3400, 4100), Period(4600, 5900),
            Period(6400, 7700), Period(8200, 8900)),
        mutableListOf(Turn(Stick(0f, -375f / 450f), Stick(145f / 180f, 0f), Period(2700, 3900)))
    )
}

private fun Stick.distance(other: Stick) = hypot(x - other.x, y - other.y)

/**
 * Free play has no intent labels. Select candidate steady stretches once from
 * raw input, never from a filter's output. Three consecutive 200 ms blocks must
 * maintain meaningful deflection and stay close to a fixed directional anchor.
 * Lift/re-grip and slow changes must not be scored as sharp turns.
 */
private fun estimateCues(raw: Signal, trace: Trace): Cues {
    val result = Cues()
    val measured = BooleanArray(raw.x.size)
    var down = -1
    fun contact(end: Int) {
        if (down < 0 || end - down < 600) return
        var start = -1
        var anchor = Stick.ZERO
        var prior: Stick? = null
        var priorEnd = -1
        fun finish(until: Int) {
            if (start < 0 || until - start < 600) return
            val hold = Period(start + 150, until - 50)
            val center = raw.mean(hold.start, hold.end)
            // A perfectly still press can anchor a turn, but sparse observations
            // cannot establish the magnitude of jitter throughout the interval.
            var first = -1
            var last = -1
            var count = 0
            for (t in hold.start until hold.end) if (measured[t]) {
                if (first < 0) first = t
                last = t
                count++
            }
            if (count >= 4 && last - first >= hold.length / 2) result.holds += hold
            val from = prior
            if (from != null && start - priorEnd <= 400 && from.distance(center) >= .50f) {
                val dot = from.x * center.x + from.y * center.y
                // A pause at the centre is a stop and restart, not a sharp turn.
                var atRest = 0
                var stopped = false
                for (t in priorEnd until start) {
                    atRest = if (hypot(raw.x[t], raw.y[t]) < .20f) atRest + 1 else 0
                    if (atRest >= 100) { stopped = true; break }
                }
                if (!stopped && dot <= .707f * hypot(from.x, from.y) * hypot(center.x, center.y)) {
                    result.turns += Turn(from, center, Period(priorEnd - 200, start + 450))
                }
            }
            priorEnd = until
            prior = center
        }
        var t = down
        while (t + 200 <= end) {
            val mean = raw.mean(t, t + 200)
            // Allow opposing half-cycles inside the block. A 5 Hz oscillation
            // can spend its entire first 100 ms to one side of the hold axis.
            val stable = hypot(mean.x, mean.y) >= .40f &&
                raw.mean(t, t + 100).distance(raw.mean(t + 100, t + 200)) <= .34f &&
                raw.energy(t, t + 200, mean) <= 200 * .22 * .22
            if (!stable || (start >= 0 && mean.distance(anchor) > .12f)) {
                finish(t)
                start = -1
            }
            if (stable && start < 0) {
                start = t
                anchor = mean
            }
            t += 200
        }
        finish(t)
    }
    for (s in trace.samples) {
        val t = s.ms.toInt()
        if (s.contact == Contact.DOWN || s.released) {
            contact(t)
            down = if (s.released) -1 else t
        }
        if (!s.released && t < measured.size) measured[t] = true
    }
    contact(trace.durationMs.toInt())
    return result
}
