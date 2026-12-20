package dev.steadyplay

import dev.steadyplay.filter.FitQuality
import dev.steadyplay.filter.Profile
import dev.steadyplay.filter.newFilter
import dev.steadyplay.filter.newLiveFilter
import dev.steadyplay.filter.previousLiveFilter
import dev.steadyplay.input.Contact
import dev.steadyplay.input.Sample
import dev.steadyplay.input.Stick
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Engineering controls for the live extension. These are new synthetic signals,
 * not the tutorial or the published drawing-derived test set. Hold the classifier
 * fixed so differences can only come from how the response tracks corrections.
 */
object CorrectionChecks {
    private fun profile(noise: Double) = Profile(
        FitQuality(100, 100, noise, .68),
        List(5) { 0.0 }, List(5) { 1.0 }, listOf(25.0, 0.0, 0.0, 0.0, 0.0), -4.0
    )

    fun runAll() {
        for (seed in 1..12) ramp(seed)
        for (hz in listOf(3.0, 4.5, 8.0, 11.0)) holdAndStep(hz)
        quietAndRegrip()
        println("PASS  12 slow corrections, 4 oscillatory holds, fast steps and quiet re-grip")
    }

    private fun ramp(seed: Int) {
        val random = Random(seed)
        val angle = random.nextDouble(0.0, 2 * PI)
        val speed = random.nextDouble(.12, .18)
        val p = profile(.014)
        val baseline = newFilter(p)
        val live = newLiveFilter(p)
        val independent = newLiveFilter(p)
        var prior = Stick.ZERO
        var ms = 0L
        var v2Error = 0.0
        var liveError = 0.0
        var count = 0
        while (ms <= 1600L) {
            val dx = speed * cos(angle) * ms / 1000.0
            val dy = speed * sin(angle) * ms / 1000.0
            val x = .17 + dx
            val y = -.36 + dy
            val raw = Stick(
                (x + random.nextDouble(-.0004, .0004)).toFloat(),
                (y + random.nextDouble(-.0004, .0004)).toFloat()
            )
            val event = Sample(ms, raw, if (ms == 0L) Contact.DOWN else Contact.MOVE)
            val a = baseline.apply(event)
            val b = live.apply(event)
            if (ms < 240L) check(a == b) { "Changed before the evidence window filled" }
            check(b == independent.apply(event)) { "Frame preview affected the next real event" }
            live.heldAt(ms + 1100L, b)
            if (ms >= 480L) {
                val old = hypot(a.x - x, a.y - y)
                val now = hypot(b.x - x, b.y - y)
                v2Error += old * old
                liveError += now * now
                count++
            }
            prior = b
            ms += random.nextLong(6L, 22L)
        }
        check(count > 0 && liveError < .90 * v2Error) {
            "Seed $seed slow correction RMS regressed, V2 " +
                "${sqrt(v2Error / count)} live ${sqrt(liveError / count)}"
        }
        val turn = Sample(ms + 12L, Stick(0f, .8f), Contact.MOVE)
        val changed = live.apply(turn)
        check(changed.y > (prior.y + turn.stick.y) * .5f) { "Clear turn waited for more history" }
        check(live.apply(turn) == changed) { "Duplicate timestamp integrated twice" }
        check(live.apply(turn.copy(contact = Contact.CANCEL)) == Stick.ZERO)
    }

    private fun holdAndStep(hz: Double) {
        val p = profile(.014)
        val baseline = previousLiveFilter(p)
        val live = newLiveFilter(p)
        var previousEnergy = 0.0
        var liveEnergy = 0.0
        for (ms in 0L..1500L step 10L) {
            val x = .045 * sin(hz * 2 * PI * ms / 1000 + .31)
            val s = Sample(ms, Stick(x.toFloat(), -.65f), if (ms == 0L) Contact.DOWN else Contact.MOVE)
            val a = baseline.apply(s)
            val b = live.apply(s)
            if (ms < 240L) check(a == b)
            if (ms >= 500L) {
                previousEnergy += a.x.toDouble() * a.x
                liveEnergy += b.x.toDouble() * b.x
            }
        }
        check(liveEnergy < previousEnergy) { "$hz Hz hold did not get quieter" }
        val turn = Sample(1510L, Stick(.75f, 0f), Contact.MOVE)
        val value = live.apply(turn)
        check(baseline.apply(turn).x > .5f && value.x > .5f) { "Clear turn lost its fast response" }
    }

    private fun quietAndRegrip() {
        val p = profile(.05)
        val baseline = newFilter(p)
        val live = newLiveFilter(p)
        // A clean drift whose total window excursion is below this player's noise floor.
        for (ms in 0L..600L step 12L) {
            val s = Sample(ms, Stick(ms * .0001f, 0f), if (ms == 0L) Contact.DOWN else Contact.MOVE)
            val result = live.apply(s)
            check(result == baseline.apply(s))
            if (ms == 600L) check(live.heldAt(ms + 800, result) == s.stick)
        }
        val first = Sample(1600L, Stick(.5f, 0f), Contact.DOWN)
        check(live.apply(first) == first.stick)
        check(live.apply(first.copy(contact = Contact.UP)) == Stick.ZERO)
    }
}
