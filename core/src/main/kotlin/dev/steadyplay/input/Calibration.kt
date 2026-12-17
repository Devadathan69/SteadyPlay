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

    /** Reject obviously incomplete gestures. The trainer will check feature quality separately. */
    fun hasCoverage(): Boolean {
        if (lastMs < TOTAL_MS || recorded.size < 30) return false
        return Cue.entries.all { cue ->
            val points = recorded.filter { it.cue == cue && !it.sample.released }
            when (cue) {
                Cue.CENTER -> points.any { kotlin.math.hypot(it.sample.stick.x, it.sample.stick.y) < .35f }
                Cue.UP -> points.any { it.sample.stick.y < -.25f }
                Cue.LEFT -> points.any { it.sample.stick.x < -.25f }
                Cue.RIGHT -> points.any { it.sample.stick.x > .25f }
                Cue.SLOW, Cue.FAST -> points.count { !it.settling } >= 8 &&
                    points.any { it.sample.stick.x > .25f } && points.any { it.sample.stick.x < -.25f }
            }
        }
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
