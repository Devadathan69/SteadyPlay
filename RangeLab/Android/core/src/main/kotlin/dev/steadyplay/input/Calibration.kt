package dev.steadyplay.input

import kotlin.math.PI

enum class Cue(val prompt: String) {
    CENTER("Rest at the centre"),
    UP("Hold up"),
    RIGHT("Hold right"),
    LEFT("Hold left"),
    SLOW("Sweep slowly"),
    FAST("Sweep quickly");

    fun target(phaseMs: Long): Stick = when (this) {
        CENTER -> Stick.ZERO
        UP -> Stick(0f, -.68f)
        RIGHT -> Stick(.68f, 0f)
        LEFT -> Stick(-.68f, 0f)
        SLOW, FAST -> {
            val cycles = if (this == SLOW) 1 else 3
            Stick((-.68 * kotlin.math.cos(2 * PI * phaseMs * cycles / 5000)).toFloat(), 0f)
        }
    }
}

data class MarkedSample(val sample: Sample, val cue: Cue, val settling: Boolean)

/** Calibration advances only during contact. The app discards abandoned attempts. */
class Calibration {
    companion object {
        const val PHASE_MS = 5000L
        const val TOTAL_MS = 30000L
        fun cueAt(ms: Long) = Cue.entries[(ms.coerceIn(0, TOTAL_MS - 1) / PHASE_MS).toInt()]
    }

    val samples: List<MarkedSample> get() = recorded
    private val recorded = ArrayList<MarkedSample>()
    private var downAt: Long? = null
    private var completed = 0L
    private var lastMs = 0L
    private var warmUntil = 0L

    fun progress(now: Long): Long =
        (completed + (downAt?.let { (now - it).coerceAtLeast(0L) } ?: 0L)).coerceAtMost(TOTAL_MS)

    /**
     * A quiet finger can be represented by one event for an entire hold.
     * Integrate the time spent near each target, omitting re-grip and cue transitions.
     * For sweeps count alternating excursions beyond a centre band, so jitter near
     * the middle cannot stand in for the fast prompt.
     */
    fun hasCoverage(): Boolean {
        if (lastMs < TOTAL_MS || recorded.size < 30) return false
        val holds = LongArray(Cue.entries.size)
        val points = IntArray(Cue.entries.size)
        val side = IntArray(Cue.entries.size)
        val crossings = IntArray(Cue.entries.size)
        var settledAt = 0L
        for (index in 0 until recorded.lastIndex) {
            val mark = recorded[index]
            val sample = mark.sample
            if (sample.released) continue
            if (sample.contact == Contact.DOWN) settledAt = sample.ms + 350
            val stick = sample.stick
            val cue = mark.cue
            val slot = cue.ordinal
            if (cue == Cue.SLOW || cue == Cue.FAST) {
                if (mark.settling) continue
                points[slot]++
                val sign = when {
                    stick.x > .25f -> 1
                    stick.x < -.25f -> -1
                    else -> continue
                }
                if (side[slot] != 0 && sign != side[slot]) crossings[slot]++
                side[slot] = sign
                continue
            }

            val end = recorded[index + 1].sample.ms
            var start = maxOf(sample.ms, settledAt)
            while (start < end && start < Cue.SLOW.ordinal * PHASE_MS) {
                val phase = cueAt(start)
                val base = phase.ordinal * PHASE_MS
                val stop = minOf(end, base + PHASE_MS)
                val target = phase.target(0)
                val tolerance = if (phase == Cue.CENTER) .35f else .43f
                if (kotlin.math.hypot(stick.x - target.x, stick.y - target.y) < tolerance) {
                    holds[phase.ordinal] += (stop - maxOf(start, base + 500L)).coerceAtLeast(0L)
                }
                start = stop
            }
        }
        return (0 until Cue.SLOW.ordinal).all { holds[it] >= 1500L } &&
            points[Cue.SLOW.ordinal] >= 8 && crossings[Cue.SLOW.ordinal] >= 2 &&
            points[Cue.FAST.ordinal] >= 8 && crossings[Cue.FAST.ordinal] >= 3
    }

    fun record(uptime: Long, stick: Stick, contact: Contact, motion: Motion? = null) {
        if (completed >= TOTAL_MS) return
        if (contact == Contact.DOWN) {
            if (downAt != null) return
            downAt = uptime
            warmUntil = completed + 350L
        }
        if (downAt == null) return
        val ms = maxOf(lastMs, progress(uptime))
        lastMs = ms
        val sample = Sample(ms, stick, contact, motion)
        recorded.add(MarkedSample(sample, cueAt(ms), ms < warmUntil || ms % PHASE_MS < 500L))
        if (sample.released) {
            completed = ms
            downAt = null
        }
    }
}
