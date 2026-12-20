package dev.steadyplay

import dev.steadyplay.input.*
import dev.steadyplay.lab.IntentExperiment

object IntentChecks {
    @JvmStatic fun main(args: Array<String>) {
        val cal = Calibration()
        check(IntentExperiment.run(cal.samples) == null)
        for (t in 0L..30000 step 10) cal.record(t, Calibration.cueAt(t).target(t%5000),
            if (t == 0L) Contact.DOWN else if (t == 30000L) Contact.UP else Contact.MOVE)
        val result = checkNotNull(IntentExperiment.run(cal.samples))
        check(result.holdVsMove > .9 && result.threeWay > .7 && result.windows >= 100)
        println("PASS  shadow intent on clean synthetic hold and sweep cues")
    }
}
