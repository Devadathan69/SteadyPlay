package dev.steadyplay.lab

import dev.steadyplay.input.*
import kotlin.math.*

/** Secondary presses and stick samples share one clock. A tap is never a steering command. */
data class GripTap(val ms: Long, val anchor: Stick, val motion: Motion?)

private fun Motion.usable() = elapsedSinceSampleMs in 0f..30f &&
    hypot(hypot(gyroX, gyroY), gyroZ) in 0f..6f && hypot(hypot(accelX, accelY), accelZ) in 5f..16f

private fun GripTap.impulse(sample: Sample): Boolean {
    val a = motion ?: return false
    val b = sample.motion ?: return false
    if (!a.usable() || !b.usable()) return false
    return hypot(hypot(b.gyroX-a.gyroX, b.gyroY-a.gyroY), b.gyroZ-a.gyroZ) >= .035f ||
        hypot(hypot(b.accelX-a.accelX, b.accelY-a.accelY), b.accelZ-a.accelZ) >= .18f
}

/** Session-only directional impulse template. Train on the first taps and test on the last three. */
class GripModel private constructor(private val x: Float, private val y: Float) {
    companion object {
        fun fit(samples: List<Sample>, taps: List<GripTap>): GripModel? {
            if (taps.size < 8 || taps.zipWithNext().any { (a,b) -> b.ms-a.ms < 250 } ||
                samples.zipWithNext().any { (a,b) -> b.ms < a.ms }) return null
            val peaks = taps.mapNotNull { tap ->
                val window = samples.filter { it.ms - tap.ms in 0..150 }
                if (window.any { it.contact != Contact.MOVE ||
                        hypot(it.stick.x-tap.anchor.x, it.stick.y-tap.anchor.y) > .065f }) return@mapNotNull null
                window.filter { tap.impulse(it) }.map { Stick(it.stick.x-tap.anchor.x, it.stick.y-tap.anchor.y) }
                    .maxByOrNull { hypot(it.x,it.y) }
            }
            if (peaks.size < maxOf(8, ceil(.8*taps.size).toInt())) return null
            val train = peaks.dropLast(3)
            val model = GripModel(train.map { it.x }.average().toFloat(), train.map { it.y }.average().toFloat())
            if (hypot(model.x, model.y) !in .006f.. .055f) return null
            fun matches(s: Stick) = hypot(s.x-model.x,s.y-model.y) <= .6f*hypot(s.x,s.y)
            return model.takeIf { train.count(::matches) >= .8*train.size && peaks.takeLast(3).all(::matches) }
        }
    }

    internal fun compensate(tap: GripTap, sample: Sample): Stick {
        val s = sample.stick
        if (!tap.impulse(sample)) return s
        val dx = s.x-tap.anchor.x
        val dy = s.y-tap.anchor.y
        val amplitude = hypot(x,y)
        val projected = (dx*x+dy*y)/amplitude
        if (projected <= 0 || projected > 1.6f*amplitude || abs(dx*y-dy*x)/amplitude > .5f*projected) return s
        val fade = ((150-(sample.ms-tap.ms))/60f).coerceIn(0f,1f)
        val weight = fade * .6f * minOf(projected, amplitude, .03f)/amplitude
        return Stick.normalized(s.x-weight*x, s.y-weight*y)
    }
}

/** Apply before touch filtering. Release, a real turn, and silence all end compensation. */
class GripSync(private val model: GripModel) : SteeringFilter {
    private var tap: GripTap? = null
    private var last: Sample? = null
    fun pressed(event: GripTap) {
        tap = event.takeIf { last != null && event.ms >= last!!.ms }
    }
    override fun reset() { tap = null; last = null }
    override fun apply(input: Sample): Stick {
        if (input.released) { reset(); return Stick.ZERO }
        if (input.contact == Contact.DOWN) reset()
        last = input
        val event = tap ?: return input.stick
        if (input.ms < event.ms) return input.stick
        if (input.ms - event.ms >= 150 || hypot(input.stick.x-event.anchor.x,input.stick.y-event.anchor.y) > .065f) {
            tap = null
            return input.stick
        }
        return model.compensate(event, input)
    }
    override fun heldAt(ms: Long, latest: Stick): Stick {
        val s = last ?: return Stick.ZERO
        val event = tap ?: return latest
        val t = ((ms - maxOf(event.ms + 90, s.ms))/60f).coerceIn(0f,1f)
        return Stick.normalized(latest.x+t*(s.stick.x-latest.x), latest.y+t*(s.stick.y-latest.y))
    }
}
