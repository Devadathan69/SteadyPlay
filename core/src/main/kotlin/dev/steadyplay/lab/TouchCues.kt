package dev.steadyplay.lab

import dev.steadyplay.input.*
import kotlin.math.hypot

enum class Pulse { ENGAGE, EDGE, RIM, CENTER, REGRIP, COMPLETE }

/** One-shot crossings with hysteresis. No repeated buzz while holding the rim. */
class TouchCues {
    private var lifted: Long? = null
    private var next = 0L
    private var edge = false
    private var rim = false
    private var outside = false

    fun accept(sample: Sample): Pulse? {
        val ms = sample.ms
        if (sample.released) {
            lifted = ms.takeIf { sample.contact == Contact.UP }
            return null
        }
        val r = hypot(sample.stick.x,sample.stick.y)
        val pulse = when {
            sample.contact == Contact.DOWN -> if (lifted?.let { ms-it in 0..750 } == true) Pulse.REGRIP else Pulse.ENGAGE
            !rim && r >= .99f -> Pulse.RIM
            !edge && r >= .82f -> Pulse.EDGE
            outside && r < .10f -> Pulse.CENTER
            else -> null
        }
        val move = sample.contact == Contact.MOVE
        edge = r >= .82f || move && edge && r > .72f
        rim = r >= .99f || move && rim && r > .90f
        outside = r >= .22f || move && outside && r >= .10f
        if (pulse == null || ms < next) return null
        next = ms + 90
        return pulse
    }
}
