package dev.steadyplay

import dev.steadyplay.input.*
import dev.steadyplay.lab.*

object PrecisionTrialChecks {
    @JvmStatic fun main(args: Array<String>) {
        val samples = listOf(0L,7000L,8300L,10000L).map { t -> Sample(t,PrecisionTrial.target(t),
            if (t == 0L) Contact.DOWN else if (t == 10000L) Contact.UP else Contact.MOVE) }
        val path = PrecisionTrial.replay(samples,emptyList(),Raw())
        val ideal = PrecisionTrial.score(path,emptyList())
        check(ideal.turnMs == 0 && ideal.wallEntries == 0 && ideal.nudgeGain == 1f && ideal.meanKick == null)
        check(ideal.finishMs != null && ideal.overshoot == 0f)
        val disturbed = path.toMutableList()
        repeat(10) { disturbed[500+it] = Stick(.08f,-.68f) }
        val measured = PrecisionTrial.score(disturbed,listOf(GripTap(2500,Stick.ZERO,null)))
        check(measured.meanKick!! > .079 && measured.recoveryMs == 50.0 && measured.lateralRms > 0)
        val stalled = PrecisionTrial.score(List(2000) { Stick(.2f,0f) },emptyList())
        check(stalled.finishMs == null && stalled.turnMs == null && stalled.wallEntries == 1)
        println("PASS  precision corridor, turn, kick, recovery and incomplete attempts")
    }
}
