package dev.steadyplay

import dev.steadyplay.input.*
import dev.steadyplay.lab.*
import kotlin.math.sin

object AutoTuneChecks {
    @JvmStatic fun main(args: Array<String>) {
        fun trial(noise: Float) = (0L..AutoTune.DURATION step 10).map { ms ->
            val t = AutoTune.target(ms)
            Sample(ms, Stick(t.x + noise * sin(.06 * ms).toFloat(), t.y), when (ms) {
                0L -> Contact.DOWN
                AutoTune.DURATION -> Contact.UP
                else -> Contact.MOVE
            })
        }
        val clean = trial(0f)
        check(AutoTune.evaluate(clean, null)!!.selected.response === Response.raw)
        check(AutoTune.evaluate(clean.dropLast(1), null) == null)
        check(AutoTune.evaluate(clean.map { it.copy(stick = Stick(0f, -.68f)) }, null) == null)
        val noisy = trial(.04f)
        val cal = Calibration()
        for (ms in 0L..30000L step 10) {
            val s = Calibration.cueAt(ms).target(ms % 5000)
            cal.record(ms, Stick(s.x, s.y + .01f * sin(.06 * ms).toFloat()),
                if (ms == 0L) Contact.DOWN else if (ms == 30000L) Contact.UP else Contact.MOVE)
        }
        val profile = (dev.steadyplay.filter.fit(cal.samples) as dev.steadyplay.filter.FitResult.Success).profile
        val tuned = AutoTune.evaluate(noisy, profile)!!
        check(tuned.reduction > .1 && tuned.selected.worstDelayMs!! <= 35)
        check(tuned.scores.size == 7 && tuned.selected.wins >= 2)
        println("PASS  AutoTune clean, noisy, missing correction and incomplete validation")
    }
}
