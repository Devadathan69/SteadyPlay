package dev.steadyplay.course

import dev.steadyplay.input.OneEuro
import dev.steadyplay.input.Raw

/**
 * Fixed two-lane draw workload at every display mode. The original tutorial
 * drives the lanes. No sensor callbacks or artificial touch timings enter it.
 */
class DisplayTrial(private val startMs: Long) {
    private val trace = Trace.tutorial()
    private fun lap() = Replay(trace, listOf(Lane(Raw()), Lane(OneEuro())))
    private var cycle = 0L
    private var measuringSince: Long? = null
    private var last = startMs
    var replay = lap()
        private set
    val measuring get() = measuringSince != null
    var remainingSeconds = 30
        private set
    val complete get() = remainingSeconds == 0

    /** Start the full measured minute on a real frame after warm-up. */
    fun advance(nowMs: Long) {
        require(nowMs >= last)
        if (complete) return
        last = nowMs
        val elapsed = nowMs - startMs
        if (!measuring && elapsed >= 30_000L) measuringSince = nowMs
        val left = measuringSince?.let { 60_000L - (nowMs - it) } ?: (30_000L - elapsed)
        remainingSeconds = ((left.coerceAtLeast(0L) + 999L) / 1000L).toInt()
        if (complete) return
        if (elapsed / trace.durationMs != cycle) {
            cycle = elapsed / trace.durationMs
            replay = lap()
        }
        replay.seekForward(elapsed % trace.durationMs)
    }
}
