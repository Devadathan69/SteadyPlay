package dev.steadyplay.performance

import dev.steadyplay.capture.MotionBuffer
import dev.steadyplay.input.Motion

/** Standalone JVM checks: compile with Input.kt, MotionBuffer.kt and RunMetrics.kt. */
fun main() {
    val ms = 1_000_000L
    // Same absolute touch uptime, different amounts of deep sleep before each session.
    for (offset in listOf(0L, 36_000_000_123_456L)) {
        val buffer = MotionBuffer(offset)
        val t = offset + 100 * ms
        buffer.gyro.add(t - 30 * ms, 1f, 2f, 3f, true)
        check(buffer.atTouch(100, 0) == null)
        buffer.accel.add(t, 4f, 5f, 9.8f, true)
        buffer.gyro.add(t + 1, 8f, 9f, 10f, true)
        // A later sensor callback is already available when the historical touch arrives.
        check(buffer.atTouch(100, 1) == Motion(30f, -2f, 1f, 3f, -5f, 4f, 9.8f))
        check(buffer.atTouch(100, 3) == Motion(30f, 2f, -1f, 3f, 5f, -4f, 9.8f))
        check(buffer.atTouch(99, 0) == null)
        check(buffer.atTouch(131, 0) == null)
        buffer.accel.add(t + ms, 4f, 5f, 9.8f, false)
        check(buffer.atTouch(101, 0) == null)
        buffer.accel.add(t + 2 * ms, Float.NaN, 5f, 9.8f, true)
        check(buffer.atTouch(102, 0) == null)
        for (i in 1..100) {
            buffer.accel.add(t + i * 10 * ms, 1f, 2f, 3f, true)
            buffer.gyro.add(t + i * 10 * ms, 0f, 0f, 0f, true)
        }
        check(buffer.atTouch(100, 0) == null)
        check(buffer.atTouch(1095, 0)?.elapsedSinceSampleMs == 5f)
    }

    val run = RunMetrics(120f, hasDeadline = true)
    run.observe(60f)
    run.touch(100)
    run.touch(104)
    run.touch(104)
    run.draw(1, 110 * ms, 110)
    run.draw(1, 111 * ms, 111)
    run.draw(2, 130 * ms, 130)
    run.touch(140) // not consumed by a draw
    run.frameMetrics(9 * ms, 8 * ms, 2)
    run.frameMetrics(10 * ms, 12 * ms, 0)
    repeat(19) { run.inference(250_000L) }
    run.inference(2 * ms)
    val report = run.report()
    check("2 draws · 50.0 FPS" in report)
    check("6.0/10.0 ms (3/4)" in report)
    check("Missed deadlines 1/2" in report && "Dropped callbacks 2" in report)
    check("Inference p95 0.250 ms" in report)

    val legacy = RunMetrics(null, hasDeadline = false)
    legacy.observe(60f)
    legacy.frameMetrics(17 * ms, -1, 0)
    check("(est.) 1/1" in legacy.report())
    println("PASS  causal sensor pairing, rotation, gaps, draw timing and window metrics")
}
