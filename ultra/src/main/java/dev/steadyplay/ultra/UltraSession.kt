package dev.steadyplay.ultra

import android.app.Activity
import android.os.*
import dev.steadyplay.capture.MotionSource
import dev.steadyplay.lab.*
import dev.steadyplay.performance.DeviceMetrics
import kotlin.math.abs

/** One instance per foreground measurement. Report CPU work, never time asleep between frames. */
class UltraSession(private val host: Activity, private val plan: PowerPlan, private val rate: SensorRate) {
    private val sensors = MotionSource(host)
    val metrics = DeviceMetrics(host)
    private val power = host.getSystemService(PowerManager::class.java)
    private val governor = Governor(plan)
    val active get() = governor.active
    private var nextCheck = 0L
    private var status: Int? = null
    private var headroom: Float? = null
    private var savedMode = 0
    private var running = false
    private var hints: PerformanceHintManager.Session? = null
    private var requested = rate

    fun start() {
        if (running) return
        savedMode = host.window.attributes.preferredDisplayModeId
        running = true
        tick(true)
        metrics.start()
    }

    fun tick(initial: Boolean = false) {
        val now = SystemClock.uptimeMillis()
        if (!running || (!initial && now < nextCheck)) return
        nextCheck = now + 10_100
        status = if (Build.VERSION.SDK_INT >= 29) power?.currentThermalStatus else null
        headroom = if (Build.VERSION.SDK_INT >= 30) power?.getThermalHeadroom(0)?.takeIf { it.isFinite() } else null
        val before = active
        governor.observe(status,headroom)
        if (!initial && active == before) return
        val rates = metrics.rates()
        val hz = if (active == PowerPlan.ULTRA) rates.maxOrNull() else rates.minByOrNull { abs(it-active.refresh) }
        if (hz != null) metrics.requestRefresh(false,hz)
        val next = if (active == plan) rate else minOf(rate,active.rate)
        if (initial || requested != next) {
            sensors.stop()
            requested = next
            sensors.start(next.periodUs)
        }
        if (Build.VERSION.SDK_INT >= 31) {
            hints?.close()
            hints = runCatching {
                host.getSystemService(PerformanceHintManager::class.java)?.createHintSession(
                    intArrayOf(Process.myTid()), (1e9/(hz ?: 60f)).toLong())
            }.getOrNull()
        }
    }

    private var maskedUntil = -1L
    internal fun maskMotionUntil(ms: Long) { maskedUntil = maxOf(maskedUntil, ms) }
    fun motion(ms: Long) = if (ms <= maskedUntil) null else sensors.atTouch(ms)
    fun drawn(cpuNs: Long) {
        metrics.onDraw()
        if (Build.VERSION.SDK_INT >= 31 && cpuNs > 0) hints?.reportActualWorkDuration(cpuNs)
    }

    fun report(): String {
        val heat = listOf("Normal","Light","Moderate","Severe","Critical","Emergency","Shutdown")
            .getOrNull(status ?: -1) ?: "unavailable"
        return "$active · Thermal $heat · Headroom ${headroom ?: "—"}\n" +
            "Sensor request ${requested.label} · ${sensors.report()}\n${metrics.report()}"
    }

    fun stop() {
        if (!running) return
        running = false
        metrics.stop()
        sensors.stop()
        if (Build.VERSION.SDK_INT >= 31) hints?.close()
        hints = null
        host.window.attributes = host.window.attributes.apply { preferredDisplayModeId = savedMode }
    }
}
