package dev.steadyplay

import dev.steadyplay.filter.*
import dev.steadyplay.input.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Injected regression signals only. These are not benchmark or device results. */
object FusionChecks {
    @JvmStatic
    fun main(args: Array<String>) = runAll()

    private val still = Motion(2f, 0f, 0f, 0f, 0f, 0f, 9.81f)

    private fun signal(ms: Long, phase: Double = 0.0): Motion {
        val t = 2 * PI * ms / 1000
        return still.copy(gyroY = (.16 * sin(7.5 * t + phase)).toFloat(),
            accelX = (.7 * cos(10 * t - phase)).toFloat())
    }

    private fun unrelated(ms: Long): Motion {
        val t = 2 * PI * ms / 1000
        return still.copy(gyroY = (.16 * cos(12.5 * t)).toFloat(),
            accelX = (.7 * sin(5 * t)).toFloat())
    }

    private fun perturb(target: Stick, m: Motion) =
        Stick(target.x - .15f * m.gyroY, target.y + .03f * m.accelX)

    private fun calibration(): List<MarkedSample> {
        val cal = Calibration()
        for (ms in 0L until Calibration.TOTAL_MS step 10) {
            val target = Calibration.cueAt(ms).target(ms % Calibration.PHASE_MS)
            val m = signal(ms)
            cal.record(ms, perturb(target, m), if (ms == 0L) Contact.DOWN else Contact.MOVE, m)
        }
        cal.record(Calibration.TOTAL_MS, Stick.ZERO, Contact.UP)
        return cal.samples
    }

    private fun play(ms: Long): Sample {
        val m = signal(ms, .73)
        return Sample(ms, perturb(Stick.ZERO, m), if (ms == 0L) Contact.DOWN else Contact.MOVE, m)
    }

    private fun energy(s: Stick) = (s.x * s.x + s.y * s.y).toDouble()

    fun runAll() {
        val input = calibration()
        fun replaceMotion(source: (MarkedSample) -> Motion?) = input.map {
            it.copy(sample = it.sample.copy(motion = source(it)))
        }
        check(fitMotion(replaceMotion { null }) == null)
        check(fitMotion(replaceMotion { still }) == null)
        check(fitMotion(replaceMotion { unrelated(it.sample.ms) }) == null)
        check(fitMotion(replaceMotion { it.sample.motion?.copy(elapsedSinceSampleMs = 31f) }) == null)
        check(fitMotion(replaceMotion {
            if (it.cue == Cue.LEFT) unrelated(it.sample.ms) else it.sample.motion
        }) == null) { "A failed held-out cue was ignored" }
        check(fitMotion(input.take(500)) == null)
        val model = checkNotNull(fitMotion(input))
        val touch = (fit(input) as FitResult.Success).profile
        val reference = newFilter(touch)
        val lane = withMotion(newFilter(touch), model)
        val replay = withMotion(newFilter(touch), model)
        val masked = withMotion(newFilter(touch), model)
        var baseline = 0.0
        var fused = 0.0
        for (ms in 0L..2500L step 10) {
            val s = play(ms)
            val warm = reference.apply(s)
            val actual = lane.apply(s)
            check(masked.apply(s.copy(motion = null)) == warm && !masked.usingMotion)
            check(replay.apply(s) == actual)
            check(lane.heldAt(ms + 770, actual) == s.stick)
            if (ms < 400) check(actual == warm && !lane.usingMotion)
            if (ms >= 1000) {
                baseline += energy(warm)
                fused += energy(actual)
            }
        }
        check(fused < baseline * .95) { "No paired correction: $fused vs $baseline" }

        // Fail on the very next event, even after a long run of actual corrections.
        val invalid = listOf(null, still.copy(elapsedSinceSampleMs = -.1f),
            still.copy(elapsedSinceSampleMs = 30.1f), still.copy(gyroX = Float.NaN),
            still.copy(accelY = Float.POSITIVE_INFINITY))
        var ms = 2500L
        for (bad in invalid) {
            var active = false
            repeat(75) {
                ms += 10
                val s = play(ms)
                reference.apply(s)
                lane.apply(s)
                active = active || lane.usingMotion
            }
            check(active)
            ms += 10
            val s = play(ms).copy(motion = bad)
            check(lane.apply(s) == reference.apply(s) && !lane.usingMotion)
        }

        val raw = withMotion(Raw(), model)
        var paired = 0
        var time = 0L
        while (time < 1800) {
            val s = play(time)
            val out = raw.apply(s)
            if (raw.usingMotion) {
                check(energy(out) < energy(s.stick))
                paired++
            }
            time += if (time % 20 == 0L) 8 else 12
        }
        check(paired > 100) { "Lost co-movement on irregular touches" }
        val gap = play(time + 100)
        check(raw.apply(gap) == gap.stick && !raw.usingMotion)
        raw.reset()
        check(!raw.usingMotion)
        for (t in 0L..1200L step 10) {
            val s = play(t).copy(motion = unrelated(t))
            check(raw.apply(s) == s.stick && !raw.usingMotion)
        }
        for (t in 0L..1200L step 10) {
            val s = play(t).copy(motion = still)
            check(raw.apply(s) == s.stick && !raw.usingMotion)
        }
        for (t in 0L..1200L step 10) {
            val s = play(t).copy(stick = Stick(t / 3000f, 0f))
            check(raw.apply(s) == s.stick && !raw.usingMotion)
        }
        for (end in listOf(Contact.UP, Contact.CANCEL)) {
            val blend = Blend(raw, .5f)
            var out = Stick.ZERO
            for (t in 0L..1000L step 10) out = blend.apply(play(t))
            check(raw.usingMotion && energy(out) < energy(play(1000).stick))
            check(blend.heldAt(1000, out) == out && blend.heldAt(1770, out) == play(1000).stick)
            val step = play(1010).copy(stick = Stick(.7f, 0f))
            check(raw.apply(step) == step.stick && !raw.usingMotion)
            check(raw.apply(step.copy(contact = end)) == Stick.ZERO && !raw.usingMotion)
            check(raw.heldAt(2000, Stick.ZERO) == Stick.ZERO)
        }
        println("PASS  injected motion fit, cue rejection, masked/warm fallback, steps and resets")
    }
}
