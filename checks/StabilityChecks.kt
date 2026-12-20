package dev.steadyplay

import dev.steadyplay.input.Stick
import dev.steadyplay.lab.Stability
import kotlin.math.sin

object StabilityChecks {
    @JvmStatic fun main(args: Array<String>) {
        val monitor = Stability()
        fun hold(noise: Float) = List(240) { Stick(noise*sin(it*.25).toFloat(),-.7f) }
        repeat(3) { check(!monitor.observe(hold(.01f))!!.offerMore) }
        check(monitor.observe(List(240) { Stick(.0005f*it,-.7f) }) == null)
        check(!monitor.observe(hold(.04f))!!.offerMore)
        check(monitor.observe(hold(.04f))!!.offerMore)
        check(!monitor.observe(hold(.01f))!!.offerMore)
        println("PASS  stability baseline, intentional movement exclusion and sustained change")
    }
}
