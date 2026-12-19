package dev.steadyplay.filter

import dev.steadyplay.input.*
import kotlin.math.*

/** Describes repeatable variation in contact position, not a clinical tremor estimate. */
data class HoldPeak(val hz: Double, val fraction: Double)

/** Offline only. Avoid treating inconsistent peaks, long gaps or a frozen thumb as periodic. */
fun holdPeak(samples: List<MarkedSample>): HoldPeak? {
    val peaks = mutableListOf<HoldPeak>()
    for (cue in listOf(Cue.CENTER, Cue.UP, Cue.RIGHT, Cue.LEFT)) {
        val hold = samples.filter { it.cue == cue && !it.settling && it.sample.contact == Contact.MOVE }
        if (hold.size < 80 || hold.last().sample.ms - hold.first().sample.ms < 2000 ||
            hold.zipWithNext().any { (a,b) -> b.sample.ms - a.sample.ms !in 1L..40L }) continue
        val mx = hold.map { it.sample.stick.x.toDouble() }.average()
        val my = hold.map { it.sample.stick.y.toDouble() }.average()
        val power = hold.sumOf { (it.sample.stick.x - mx).pow(2) + (it.sample.stick.y - my).pow(2) }
        if (power / hold.size < 1e-6) continue
        // Evaluate sin/cos projections at the actual event times. No resampling or FFT
        // padding: a 2–4.5 s hold only supports a coarse frequency estimate.
        var best = HoldPeak(0.0, 0.0)
        for (bin in 12..48) {
            val omega = 2 * PI * (bin / 4.0) / 1000
            var xc = 0.0; var xs = 0.0; var yc = 0.0; var ys = 0.0
            var cc = 0.0; var ss = 0.0; var cs = 0.0
            for ((s) in hold) {
                val c = cos(s.ms * omega)
                val u = sin(s.ms * omega)
                xc += (s.stick.x - mx) * c; xs += (s.stick.x - mx) * u
                yc += (s.stick.y - my) * c; ys += (s.stick.y - my) * u
                cc += c*c; ss += u*u; cs += c*u
            }
            val det = cc*ss - cs*cs
            if (det < 1e-8) continue
            val explained = (ss*(xc*xc + yc*yc) + cc*(xs*xs + ys*ys) - 2*cs*(xc*xs + yc*ys)) / (det * power)
            if (explained > best.fraction) best = HoldPeak(bin / 4.0, explained.coerceAtMost(1.0))
        }
        if (best.fraction >= .25) peaks += best
    }
    val group = peaks.map { p -> peaks.filter { abs(it.hz - p.hz) <= .5 } }.maxByOrNull { it.size } ?: return null
    if (group.size < 3) return null
    return HoldPeak(group.map { it.hz }.average(), group.map { it.fraction }.average())
}
