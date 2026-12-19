package dev.steadyplay

import dev.steadyplay.filter.FitResult
import dev.steadyplay.filter.fit
import dev.steadyplay.input.*
import kotlin.math.abs

object WindowChecks {
    fun runAll() {
        val calibration = Calibration()
        for (ms in 0L until Calibration.TOTAL_MS step 20) {
            val cue = Calibration.cueAt(ms)
            val target = cue.target(ms % Calibration.PHASE_MS)
            val jitter = if (ms < 20_000) ((ms / 20) % 3 - 1) * .015f else 0f
            calibration.record(ms, Stick(target.x + jitter, target.y),
                if (ms == 0L) Contact.DOWN else Contact.MOVE)
        }
        calibration.record(Calibration.TOTAL_MS, Stick.ZERO, Contact.UP)
        val trace = calibration.samples
        fun quality(input: List<MarkedSample>) = (fit(input) as FitResult.Success).profile.quality
        fun retry(input: List<MarkedSample>): String {
            val result = fit(input)
            check(result is FitResult.Retry && result.reason.isNotBlank())
            return result.reason
        }

        val clean = quality(trace)
        // 225 settled positions per hold, four intervals to fill the 80 ms window.
        check(clean.holds == 4 * (225 - 4))
        check(abs(clean.jitter - .015) < 1e-6 && abs(clean.deflection - .68) < 1e-6)
        check(quality(trace.flatMap {
            if (it.sample.contact == Contact.MOVE) listOf(it.copy(sample = it.sample.copy(stick = Stick.ZERO)), it)
            else listOf(it)
        }) == clean) { "Earlier same-ms positions changed calibration" }

        val gap = trace.filterNot { it.sample.ms in 1000L until 1200L }
        check(quality(gap).holds == clean.holds - 10 - 4)
        val regrip = trace.flatMap {
            if (it.sample.ms != 1000L) listOf(it) else listOf(
                it.copy(sample = it.sample.copy(contact = Contact.CANCEL)),
                it.copy(sample = it.sample.copy(contact = Contact.DOWN)))
        }
        check(quality(regrip).holds == clean.holds - 18 - 4) { "Re-grip must settle for 350 ms" }

        val sparse = trace.filter { it.sample.ms >= 20_000 || it.sample.ms % 200 == 0L }
        check(retry(sparse).contains("hold", ignoreCase = true))
        retry(trace.filter { it.cue == Cue.CENTER || it.sample.ms >= 20_000 })
        retry(trace.map { if (it.sample.ms < 20_000) it.copy(sample = it.sample.copy(stick = Stick.ZERO)) else it })
        for (cue in listOf(Cue.SLOW, Cue.FAST)) {
            retry(trace.filterNot { it.cue == cue })
            retry(trace.map { if (it.cue == cue) it.copy(settling = true) else it })
            retry(trace.map { if (it.cue == cue) it.copy(sample = it.sample.copy(stick = Stick.ZERO)) else it })
            // Jump to the right position every 160 ms, with no motion in between.
            retry(trace.map {
                val phase = it.sample.ms % Calibration.PHASE_MS
                if (it.cue == cue) it.copy(sample = it.sample.copy(stick = cue.target(phase - phase % 160)))
                else it
            })
        }
        println("PASS  touch calibration statistics, duplicate times, gaps, re-grips and prompt coverage")
    }
}
