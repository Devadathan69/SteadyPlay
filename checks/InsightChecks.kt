package dev.steadyplay

import dev.steadyplay.course.*
import dev.steadyplay.input.*
import kotlin.math.abs

/** Known answers for the on-device comparison. No Android or benchmark dataset needed. */
object InsightChecks {
    private val up = Stick(0f, -.8f)
    private val right = Stick(.8f, 0f)

    private class TestFilter(val transform: (Long, Stick) -> Stick) : SteeringFilter {
        private var raw = Stick.ZERO
        override fun reset() { raw = Stick.ZERO }
        override fun apply(input: Sample): Stick {
            raw = input.stick
            return transform(input.ms, raw)
        }
        override fun heldAt(ms: Long, latest: Stick) = transform(ms, raw)
    }

    private fun analyze(trace: Trace, vararg others: SteeringFilter): ReplayInsights {
        val filters = listOf(Raw(), *others)
        return ReplayInsights.analyze(trace, filters, filters.map { Course(trace.layout) })
    }

    private fun checkRms() {
        // More callbacks on the positive half of each cycle. A per-event mean is biased.
        val samples = buildList {
            for (ms in 0L until 2000L) {
                if (ms % 20 > 10) continue
                val x = if (ms % 20 == 10L) -.08f else .08f
                add(Sample(ms, Stick(x, -.8f), if (ms == 0L) Contact.DOWN else Contact.MOVE))
            }
            add(Sample(2000, Stick.ZERO, Contact.UP))
        }
        val report = analyze(Trace(samples, 2000, simulated = true),
            TestFilter { _, v -> Stick(v.x * .5f, v.y) },
            TestFilter { _, v -> Stick(v.x * 1.5f, v.y) })
        check(!report.labelled && report.holdMs == 1800L && report.turns == 0)
        check(abs(checkNotNull(report.lanes[0].holdRms) - .08) < 1e-6)
        check(abs(checkNotNull(report.lanes[1].reductionPct) - 50.0) < 1e-4)
        check(abs(checkNotNull(report.lanes[2].reductionPct) + 50.0) < 1e-4)
        val clean = samples.map { if (it.released) it else it.copy(stick = up) }
        val steady = analyze(Trace(clean, 2000)).lanes.first()
        check(steady.holdRms == 0.0 && steady.reductionPct == null && steady.addedDelayMs == null)
    }

    private fun checkTurn() {
        val trace = Trace(listOf(
            Sample(0, up, Contact.DOWN),
            Sample(953, right, Contact.MOVE),
            Sample(2000, Stick.ZERO, Contact.UP)
        ), 2000)
        // A 19 ms excursion must not count. Turn precision is independent of physics ticks.
        val report = analyze(trace,
            TestFilter { ms, _ -> if (ms in 780L..798L || ms >= 990L) right else up },
            TestFilter { _, _ -> up })
        check(report.turns == 1 && report.holdMs == 0L)
        check(report.turnMarkersMs == listOf(953))
        check(report.lanes[0].addedDelayMs == 0.0 && report.lanes[0].holdRms == null)
        check(report.lanes[1].addedDelayMs == 37.0 && report.lanes[1].p95DelayMs == 37L)
        check(report.lanes[2].matchedTurns == 0 && report.lanes[2].addedDelayMs == null)
        val regrip = trace.samples.toMutableList().apply {
            add(1, Sample(950, Stick.ZERO, Contact.CANCEL))
            this[2] = this[2].copy(contact = Contact.DOWN)
        }
        val released = analyze(Trace(regrip, 2000))
        check(released.turns == 0 && released.lanes.first().p95DelayMs == null)
        check(released.turnMarkersMs.isEmpty())
        check(analyze(Trace(emptyList(), 0)).lanes.single().pending == 5)
        val stop = Trace(listOf(
            Sample(0, up, Contact.DOWN),
            Sample(800, Stick.ZERO, Contact.MOVE),
            Sample(1000, right, Contact.MOVE),
            Sample(2000, Stick.ZERO, Contact.UP)
        ), 2000)
        check(analyze(stop).turns == 0)
        val two = Trace(listOf(
            Sample(0, up, Contact.DOWN),
            Sample(1000, right, Contact.MOVE),
            Sample(2000, up, Contact.MOVE),
            Sample(3000, Stick.ZERO, Contact.UP)
        ), 3000)
        val stats = analyze(two, TestFilter { t, _ -> if (t in 998L until 2030L) right else up })
        check(stats.turns == 2 && stats.lanes[1].matchedTurns == 2)
        check(stats.turnMarkersMs == listOf(1000, 2000))
        check(stats.lanes[1].addedDelayMs == 14.0 && stats.lanes[1].p95DelayMs == 30L)
    }

    private fun checkTutorials() {
        for (layout in listOf(CourseLayout.SWITCHBACK, CourseLayout.PRECISION)) {
            val trace = Trace.tutorial(layout)
            fun replay(step: Long): ReplayInsights {
                val lanes = listOf(Lane(Raw(), layout), Lane(OneEuro(), layout))
                val replay = Replay(trace, lanes)
                while (!replay.ended) replay.seekForward(replay.positionMs + step)
                val report = ReplayInsights.analyze(trace, listOf(Raw(), OneEuro()), lanes.map { it.display })
                check(report.labelled && report.turns == 1 && report.holdMs > 0L)
                check(report.turnMarkersMs.single() == if (layout == CourseLayout.PRECISION) 3000 else 2750)
                report.lanes.forEachIndexed { index, lane ->
                    check(lane.passed == lanes[index].display.passed && lane.missed == lanes[index].display.missed)
                    check(lane.pending == layout.gates.size - lane.passed - lane.missed)
                    check(lane.matchedTurns == 1 && lane.reductionPct != null)
                }
                return report
            }
            check(replay(6) == replay(33))
        }
        // Removing the labels must exercise the free-play detector, including
        // its ability to find a steady direction despite repeated reversals.
        val free = analyze(Trace.tutorial().copy(isTutorial = false, simulated = false))
        check(!free.labelled && free.holdMs > 1000 && free.turns == 1)
    }

    fun runAll() {
        checkRms()
        checkTurn()
        checkTutorials()
        println("PASS  weighted hold RMS, signed change, sustained turn delay, raw crossings, uncertainty and both tutorials")
    }
}
