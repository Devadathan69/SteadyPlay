package dev.steadyplay

import dev.steadyplay.course.*
import dev.steadyplay.input.*

object PrecisionChecks {
    private val precision = CourseLayout.PRECISION

    fun runAll() {
        check(Course().layout == CourseLayout.SWITCHBACK)
        check(Trace.tutorial().layout == CourseLayout.SWITCHBACK)
        check(Trace.tutorial().durationMs == 8210L)
        check(precision.gates.size == Course.gates.size)
        for (i in precision.gates.indices) {
            check(precision.gates[i].halfWidth > Course.ROVER_RADIUS)
            check(precision.gates[i].halfWidth < Course.gates[i].halfWidth)
        }

        // The original clean route reaches the dock but skips both offset openings.
        val drive = Drive(Lane(Raw(), precision))
        drive.record(0, Stick(0f, -1f), Contact.DOWN)
        drive.record(2500, Stick(1f, 0f), Contact.MOVE)
        check(drive.snapshot(3500).layout == precision)
        val live = drive.finish(7300)
        check(live.layout == precision && !live.isTutorial && !live.simulated)
        val straight = drive.lane.preview(live.durationMs)
        check(straight.finished && straight.passed == 3 && straight.missed == 2)
        check(straight.status(3) == GateStatus.MISSED && straight.status(4) == GateStatus.MISSED)
        check(runCatching { Replay(live, listOf(Lane(Raw()))) }.isFailure) {
            "A Precision drive must never be scored on Switchback"
        }
        straight.reset()
        check(straight.layout == precision && precision.gates.indices.all {
            straight.status(it) == GateStatus.PENDING
        })

        // The second gate allows exactly 12 units of lateral offset after the body radius.
        fun doorway(offsetMs: Long): GateStatus {
            val c = Course(precision)
            c.advanceTo(offsetMs, 1f, 0f)
            c.advanceTo(2200L, 0f, -1f)
            check(c.status(0) == GateStatus.PASSED)
            return c.status(1)
        }
        check(doorway(80) == GateStatus.PASSED)
        check(doorway(85) == GateStatus.MISSED)

        val tutorial = Trace.tutorial(precision)
        check(tutorial == Trace.tutorial(precision))
        check(tutorial.isTutorial && tutorial.simulated && tutorial.layout == precision)
        check(tutorial.samples.last().released && tutorial.durationMs == 9000L)
        fun play(step: Long): List<Course> {
            val replay = Replay(tutorial, listOf(Lane(Raw(), precision), Lane(OneEuro(), precision)))
            while (!replay.ended) replay.seekForward(replay.positionMs + step)
            return replay.lanes.map { it.display }
        }
        val singlePass = play(tutorial.durationMs)
        check(singlePass.first().finished && singlePass.first().passed == 5)
        for (step in listOf(6L, 17L, 33L)) {
            for ((a, b) in singlePass.zip(play(step))) {
                check(a.x == b.x && a.y == b.y && a.elapsedMs == b.elapsedMs)
                check(precision.gates.indices.all { a.status(it) == b.status(it) })
            }
        }
        println("PASS  Precision course, offsets, aperture edges, layout binding and replay cadence")
    }
}
