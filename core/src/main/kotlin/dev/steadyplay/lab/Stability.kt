package dev.steadyplay.lab

import dev.steadyplay.input.Stick
import kotlin.math.*

/** Compare the same raw hold task each round at 200 Hz. Retain only summary statistics. */
class Stability {
    data class Summary(val rms: Double, val reversalsPerSec: Double, val coherence: Double,
                       val change: Double?, val offerMore: Boolean)
    private val initial = mutableListOf<Double>()
    private var elevated = 0

    fun observe(hold: List<Stick>): Summary? {
        if (hold.size < 200) return null
        val x = hold.map { it.x }.average()
        val y = hold.map { it.y }.average()
        if (hypot(x,y) < .3 || hold.any { hypot(it.x-x,it.y-y) > .15 }) return null
        val rms = sqrt(hold.sumOf { (it.x-x).pow(2)+(it.y-y).pow(2) }/hold.size)
        var reversals = 0
        var previous = hold.first()
        var lastX = 0f
        var lastY = 0f
        var path = 0.0
        for (s in hold) {
            val dx = s.x-previous.x
            val dy = s.y-previous.y
            val length = hypot(dx,dy)
            if (length < .005) continue
            if (dx*lastX+dy*lastY < 0) reversals++
            previous = s; lastX = dx; lastY = dy
            path += length
        }
        val coherence = if (path == 0.0) 0.0 else hypot(previous.x-hold.first().x,previous.y-hold.first().y)/path
        // Exclude a sustained correction from the stability baseline.
        if (coherence > .6 && path > .035) return null
        val base = if (initial.size == 3) initial.sorted()[1] else null
        if (base == null) initial += rms
        elevated = if (base != null && rms > max(base*1.35,base+.005) && reversals >= 3) elevated+1 else 0
        return Summary(rms,200.0*reversals/hold.size,coherence,base?.let { rms-it },elevated >= 2)
    }
}
