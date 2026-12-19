package dev.steadyplay.performance

import java.util.Locale

private fun decimal(value: Double) = String.format(Locale.US, "%.1f", value)

/** Nearest-rank percentiles across the entire run, including long soaks. Saturation is explicit. */
private class Durations(private val stepNs: Long = 100_000L) {
    private val bins = IntArray(10_001)
    var count = 0
        private set

    fun add(ns: Long) {
        if (ns < 0) return
        val rounded = (minOf(ns, bins.lastIndex * stepNs) + stepNs / 2) / stepNs
        bins[rounded.toInt()]++
        count++
    }

    fun nanos(percentile: Int): Long? {
        if (count == 0) return null
        var rank = (percentile * count.toLong() + 99) / 100
        for (index in bins.indices) {
            rank -= bins[index]
            if (rank <= 0) return index * stepNs
        }
        error("Missing duration")
    }

    fun ms(percentile: Int): String {
        val ns = nanos(percentile) ?: return "—"
        val value = ns / 1e6
        val text = if (stepNs < 100_000L) String.format(Locale.US, "%.3f", value) else decimal(value)
        return if (ns == bins.lastIndex * stepNs) "≥$text" else text
    }

    fun summary() = "${ms(50)}/${ms(95)} ms"
}

/** Per-run counters using only monotonic times, independent of Android UI and sensors. */
class RunMetrics(var requested: Float?, private val hasDeadline: Boolean) {
    private var displayHz = 0f
    private var minHz = Float.POSITIVE_INFINITY
    private var maxHz = 0f
    private val intervals = Durations()
    private val rendering = Durations()
    private val proxy = Durations()
    private val inference = Durations(1_000L)
    private var lastFrame = -1L
    private var firstDrawNs = 0L
    private var lastDrawNs = 0L
    private var draws = 0L
    private var callbacks = 0L
    private var drops = 0L
    private var budgets = 0L
    private var missed = 0L
    private var firstTouchMs = 0L
    private var lastTouchMs = 0L
    private val pending = LongArray(512)
    private var sequence = 0L
    private var consumed = 0L

    fun observe(hz: Float) {
        if (!hz.isFinite() || hz <= 0) return
        displayHz = hz
        minHz = minOf(minHz, hz)
        maxHz = maxOf(maxHz, hz)
    }

    fun touch(uptimeMs: Long) {
        if (sequence == 0L) firstTouchMs = uptimeMs
        lastTouchMs = uptimeMs
        pending[(sequence++ % pending.size).toInt()] = uptimeMs
    }

    fun draw(frame: Long, nowNs: Long, uptimeMs: Long) {
        if (frame == lastFrame) return
        lastFrame = frame
        if (draws++ == 0L) firstDrawNs = nowNs else intervals.add(nowNs - lastDrawNs)
        lastDrawNs = nowNs

        // Each delivered position, including history and same-ms events, belongs to one first
        // draw. Overwritten or undrawn touches remain in the denominator of the proxy coverage.
        consumed = maxOf(consumed, sequence - pending.size)
        while (consumed < sequence) {
            val eventMs = pending[(consumed++ % pending.size).toInt()]
            proxy.add((uptimeMs - eventMs) * 1_000_000L)
        }
    }

    fun frameMetrics(totalNs: Long, deadlineNs: Long, dropped: Int) {
        callbacks++
        drops += dropped
        if (totalNs < 0) return
        rendering.add(totalNs)
        val budget = when {
            hasDeadline -> deadlineNs
            displayHz > 0 -> (1e9 / displayHz).toLong()
            else -> return
        }
        if (budget <= 0) return
        budgets++
        if (totalNs >= budget) missed++
    }

    fun inference(nanos: Long) = inference.add(nanos)

    fun report(displayOnly: Boolean = false): String {
        val target = requested?.let { "${decimal(it.toDouble())} Hz" } ?: "system"
        val observed = when {
            displayHz == 0f -> "—"
            minHz == maxHz -> "${decimal(displayHz.toDouble())} Hz"
            else -> "${decimal(displayHz.toDouble())} Hz (${decimal(minHz.toDouble())}–${decimal(maxHz.toDouble())})"
        }
        val delivered = if (lastDrawNs > firstDrawNs) (draws - 1) * 1e9 / (lastDrawNs - firstDrawNs) else null
        val fps = delivered?.let { decimal(it) } ?: "—"
        val touchHz = if (lastTouchMs > firstTouchMs) decimal((sequence - 1) * 1e3 / (lastTouchMs - firstTouchMs)) else "—"
        val deadline = if (hasDeadline) "Missed deadlines" else "At/over display period (est.)"
        val misses = if (budgets > 0) "$missed/$budgets" else "—"
        val dropped = if (callbacks > 0) drops.toString() else "—"
        val frames = "Requested $target · Display mode $observed\n" +
            "$draws draws · $fps FPS · Interval p50/p95 ${intervals.summary()}\n" +
            "Window p50/p95 ${rendering.summary()} · Dropped callbacks $dropped\n" +
            "$deadline $misses"
        if (displayOnly) {
            val hz = requested
            val p95 = intervals.nanos(95)
            val result = when {
                hz == null || p95 == null || delivered == null || lastDrawNs - firstDrawNs < 59_000_000_000L ->
                    "Insufficient frame coverage"
                delivered >= .95 * hz && p95 < 1.5e9 / hz -> "Met the target for this run"
                else -> "Below the target for this run"
            }
            return "$frames\n$result\nGoal ≥95% of requested FPS and p95 below 1.5 frame periods."
        }
        return "$frames · Touch $touchHz Hz\n" +
            "Event→draw software proxy p50/p95 ${proxy.summary()} (${proxy.count}/$sequence)\n" +
            "Inference p95 ${inference.ms(95)} ms"
    }
}
