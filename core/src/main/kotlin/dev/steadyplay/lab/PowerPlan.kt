package dev.steadyplay.lab

enum class SensorRate(val periodUs: Int, val label: String) {
    ECONOMY(10000, "100 Hz"), BALANCED(5000, "200 Hz"), FAST(2500, "400 Hz"), MAX(0, "Fastest")
}

enum class PowerPlan(val rate: SensorRate, val refresh: Float, val reportMs: Long) {
    EFFICIENCY(SensorRate.ECONOMY, 60f, 2000), BALANCED(SensorRate.BALANCED,120f,1000),
    ULTRA(SensorRate.MAX, Float.MAX_VALUE, 500)
}

/** Thermal samples every ten seconds. Recover one tier only after three cool samples. */
class Governor(private val requested: PowerPlan) {
    private var ceiling = PowerPlan.ULTRA
    val active get() = minOf(requested,ceiling)
    fun allowed(rate: SensorRate) = minOf(rate,ceiling.rate)
    private var cool = 0
    fun observe(status: Int?, headroom: Float?) {
        val limit = when {
            (status ?: 0) >= 3 || (headroom ?: 0f) >= .95f -> PowerPlan.EFFICIENCY
            (status ?: 0) >= 2 || (headroom ?: 0f) >= .8f -> PowerPlan.BALANCED
            else -> PowerPlan.ULTRA
        }
        if (limit < ceiling) ceiling = limit
        if (limit > ceiling && status != null && status <= 1 && (headroom ?: 0f) < .65f) {
            if (++cool >= 3) { ceiling = PowerPlan.entries[ceiling.ordinal+1]; cool = 0 }
        } else cool = 0
    }
}
