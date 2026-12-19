package dev.steadyplay

import dev.steadyplay.course.*
import dev.steadyplay.filter.*
import dev.steadyplay.input.*
import kotlin.math.*

/** Synthetic regression fixtures only. Not the development or held-out benchmark. */
object FilterChecks {
    @JvmStatic
    fun main(args: Array<String>) {
        dev.steadyplay.benchmark.TouchBenchmark.verifyMetrics()
        FusionChecks.runAll()
        WindowChecks.runAll()
        runAll()
        ProfileChecks.runAll()
    }

    private fun capture(noise: Double): List<MarkedSample> {
        val cal = Calibration()
        for (ms in 0L until Calibration.TOTAL_MS step 10) {
            val target = Calibration.cueAt(ms).target(ms % Calibration.PHASE_MS)
            val phase = 2 * PI * 8 * ms / 1000
            val stick = Stick.normalized(target.x + (noise * sin(phase)).toFloat(),
                target.y + (noise * cos(phase)).toFloat())
            cal.record(ms, stick, if (ms == 0L) Contact.DOWN else Contact.MOVE)
        }
        cal.record(Calibration.TOTAL_MS, Stick.ZERO, Contact.CANCEL)
        check(cal.hasCoverage())
        return cal.samples.toList()
    }

    private fun fitted(samples: List<MarkedSample>): Profile {
        val result = fit(samples)
        check(result is FitResult.Success) { "Expected usable capture, got $result" }
        return result.profile
    }

    private fun knownResponse() {
        // At 0.5 radii/s an 80 ms window gives net=0.04, z=2 and logit=4.
        // The same path under a less sensitive calibration gives z=-2 instead.
        fun follow(mean: Double): Float {
            val profile = Profile(FitQuality(100, 100, .01, .68),
                listOf(mean, 0.0, 0.0, 0.0, 0.0), listOf(.01, 1.0, 1.0, 1.0, 1.0),
                listOf(2.0, 0.0, 0.0, 0.0, 0.0), 0.0)
            val filter = newFilter(profile)
            filter.apply(Sample(0, Stick.ZERO, Contact.DOWN))
            var out = Stick.ZERO
            for (i in 1..40) out = filter.apply(Sample(10L * i, Stick(i * .005f, 0f), Contact.MOVE))
            return out.x
        }
        check(follow(.02) > .195f && follow(.06) < .17f) { "Learned normalizer did not change response" }
    }

    fun runAll() {
        knownResponse()
        val input = capture(.014)
        check(abs(checkNotNull(holdPeak(input)).hz - 8.0) <= .25)
        check(holdPeak(capture(0.0)) == null)
        val profile = fitted(input)
        // An ordinary turn spans many events. Include intervals near 60, 120 and
        // 165 Hz, without assuming a phone actually delivers these touch rates.
        for (period in listOf(17L, 8L, 6L, 4L)) {
            val ramp = newFilter(profile)
            var latest = Stick.ZERO
            for (ms in 0L..620L step period) {
                val t = ((ms - 500L) / 100f).coerceIn(0f, 1f)
                val point = Stick(.8f * t, .8f * (t - 1))
                latest = ramp.apply(Sample(ms, point, if (ms == 0L) Contact.DOWN else Contact.MOVE))
                if (ms in 565..590) check(latest.x + latest.y > 0) { "Late ramp at $period ms" }
            }
            check(latest.x > .75 && ramp.heldAt(1400, latest) == Stick(.8f, 0f))
        }
        val repeated = fitted(input)
        check(profile.weights == repeated.weights && profile.intercept == repeated.intercept)
        check(profile.quality.holds >= 20 && profile.quality.turns >= 20)
        check(fit(emptyList()) is FitResult.Retry)
        check(fit(input.take(1000)) is FitResult.Retry)
        val interrupted = input.take(2900) + input.last().let { it.copy(sample = it.sample.copy(ms = 29000)) }
        check(fit(interrupted) is FitResult.Retry) { "An interrupted final sweep produced a profile" }
        check(fit(input.toMutableList().apply { java.util.Collections.swap(this, 500, 501) }) is FitResult.Retry)
        val clean = fitted(capture(0.0))
        val filter = newFilter(profile)
        val center = Sample(0, Stick.ZERO, Contact.DOWN)
        check(filter.apply(center) == Stick.ZERO)
        check(filter.apply(Sample(50, Stick.ZERO, Contact.MOVE)) == Stick.ZERO)
        val right = Stick(.8f, 0f)
        val left = Stick(-.8f, 0f)
        check(filter.apply(Sample(60, right, Contact.MOVE)).x > .6f) { "Late turn from rest" }
        check(filter.apply(Sample(70, left, Contact.MOVE)).x < -.5f) { "Late reversal" }
        check(filter.apply(Sample(70, Stick.ZERO, Contact.UP)) == Stick.ZERO)
        check(filter.heldAt(1000, Stick.ZERO) == Stick.ZERO)
        check(filter.apply(Sample(70, right, Contact.DOWN)) == right)
        check(filter.apply(Sample(70, left, Contact.MOVE)) == right)
        check(filter.heldAt(100, right).x < -.5f) { "A coalesced reversal stalled on a quiet contact" }
        check(filter.heldAt(840, right) == left)
        check(filter.apply(Sample(90, left, Contact.CANCEL)) == Stick.ZERO)

        // A small sustained movement should be tracked better than a blanket low cutoff.
        val up = Stick(0f, -.65f)
        val slow = newFilter(clean)
        slow.apply(Sample(0, up, Contact.DOWN))
        for (i in 1..100) {
            val target = Stick(i * .005f, up.y)
            val out = slow.apply(Sample(i * 10L, target, Contact.MOVE))
            if (i > 50) check(abs(out.x - target.x) < .03f) { "Lost deliberate correction: $out vs $target" }
        }
        val jitter = (0..200).map { i ->
            val phase = 2 * PI * 9 * i / 100
            val point = Stick((.014 * sin(phase)).toFloat(), up.y + (.014 * cos(phase)).toFloat())
            Sample(i * 10L, point, if (i == 0) Contact.DOWN else Contact.MOVE)
        }
        val touch = newFilter(profile)
        val bytes = checkNotNull(ProfileCodec.encode(StoredProfile(profile, Grip.RIGHT, 1)))
        val restored = newFilter(checkNotNull(ProfileCodec.decode(bytes)).profile)
        val fallback = newFilter(profile, useMotion = true)
        check(!touch.motionFallback && fallback.motionFallback)
        val off = Blend(newFilter(profile), 0f)
        val other = newFilter(clean)
        var different = false
        var error = 0.0
        for (s in jitter) {
            val actual = touch.apply(s)
            check(restored.apply(s) == actual) { "Profile reload changed steering" }
            val motion = if (s.ms in 500L..900L) null else Motion(1f, .1f, .2f, .3f, 1f, 2f, 9f)
            check(fallback.apply(s.copy(motion = motion)) == actual)
            check(off.apply(s) == s.stick)
            if (other.apply(s) != actual) different = true
            if (s.ms >= 1000) error += hypot(actual.x, actual.y - up.y).toDouble().pow(2)
        }
        check(different) { "Two distinct calibrations gave identical steering" }
        check(sqrt(error / 101) < .012) { "Jitter was not attenuated" }

        // Preview calls must not change model history, even when a batch arrives late.
        val lane = Lane(newFilter(profile))
        for (s in jitter) {
            lane.accept(s)
            lane.preview(s.ms + 30)
        }
        val live = lane.preview(2300)
        val replay = Replay(Trace(jitter, 2300, simulated = true), listOf(Lane(newFilter(profile))))
        replay.seekForward(2300)
        val result = replay.lanes.single().display
        check(result.x == live.x && result.y == live.y && result.passed == live.passed)
        println("PASS  touch fit, quiet contact, jitter, slow corrections, reversal, fallback and replay")
    }
}
