package dev.steadyplay

import dev.steadyplay.course.DisplayTrial
import dev.steadyplay.performance.RunMetrics

object TrialChecks {
    fun runAll() {
        val run = DisplayTrial(500L)
        val original = run.replay
        check(!run.measuring && run.remainingSeconds == 30)
        run.advance(8709L)
        check(run.replay === original && run.replay.positionMs == 8209L)
        run.advance(8710L)
        check(run.replay !== original && run.replay.positionMs == 0L)
        check(run.replay.lanes.size == 2 && run.replay.lanes.all { it.display.passed == 0 })
        run.advance(30499L)
        check(!run.measuring && run.remainingSeconds == 1)
        run.advance(30516L)
        check(run.measuring && run.remainingSeconds == 60)
        run.advance(90515L)
        check(run.measuring && !run.complete && run.remainingSeconds == 1)
        run.advance(90516L)
        check(run.complete)
        val metrics = RunMetrics(60f, true)
        metrics.observe(60f)
        check(metrics.report(true).contains("Insufficient frame coverage"))
        for (index in 0..3600) {
            val now = index * 1_000_000_000L / 60
            if (index == 1) metrics.touch(10L)
            metrics.draw(index.toLong(), now, now / 1_000_000)
            metrics.draw(index.toLong(), now, now / 1_000_000)
        }
        metrics.frameMetrics(19_000_000, 16_666_667, 2)
        val full = metrics.report()
        check(full.contains("3601 draws") && full.contains("60.0 FPS") && full.contains("16.7/16.7 ms"))
        check(full.contains("6.0/6.0 ms (1/1)") && full.contains("Missed deadlines 1/1"))
        check(metrics.report(true).contains("Met the target") && !metrics.report(true).contains("Touch"))
        metrics.requested = 120f
        check(metrics.report(true).contains("Below the target"))
        val stutter = RunMetrics(60f, true)
        var ns = 0L
        for (i in 0..3600) {
            stutter.draw(i.toLong(), ns, ns / 1_000_000)
            ns += if (i % 10 == 0) 30_000_000L else 15_200_000L
        }
        check(stutter.report(true).contains("Below the target"))
        println("PASS  measured FPS, duplicate frames, deadlines, event-to-draw proxy and p95 threshold")
        println("PASS  display workload restart, 30 s warm-up and full 60 s measurement clock")
    }
}
