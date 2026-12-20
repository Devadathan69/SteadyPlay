package dev.steadyplay

import dev.steadyplay.lab.*

object GovernorChecks {
    @JvmStatic fun main(args: Array<String>) {
        val g = Governor(PowerPlan.ULTRA)
        g.observe(null,null)
        check(g.active == PowerPlan.ULTRA)
        g.observe(1,.82f)
        check(g.active == PowerPlan.BALANCED)
        g.observe(3,null)
        repeat(2) { g.observe(0,.3f) }
        check(g.active == PowerPlan.EFFICIENCY)
        g.observe(0,.3f)
        check(g.active == PowerPlan.BALANCED)
        val eco = Governor(PowerPlan.EFFICIENCY)
        repeat(5) { eco.observe(0,null) }
        check(eco.active == PowerPlan.EFFICIENCY)
        check(eco.allowed(SensorRate.FAST) == SensorRate.FAST)
        eco.observe(3,null)
        check(eco.allowed(SensorRate.FAST) == SensorRate.ECONOMY)
        println("PASS  thermal fallback, hysteresis and user ceiling")
    }
}
