package dev.steadyplay

import dev.steadyplay.course.*
import dev.steadyplay.input.*
import kotlin.math.hypot

fun main() {
    CourseChecks.runAll()
    StressChecks.runAll()
    PrecisionChecks.runAll()
    InsightChecks.runAll()
    CorrectionChecks.runAll()
    AdapterChecks.runAll()
    TrialChecks.runAll()
    MatrixChecks.runAll()
    MovementChecks.runAll()
    println("PASS  7 course physics checks")
    val stick = Stick.normalized(3f, 4f)
    check(stick == Stick(.6f, .8f))
    val held = Stick(0f, -1f)
    val right = Stick(1f, 0f)
    val one = OneEuro()
    check(one.apply(Sample(5, held, Contact.DOWN)) == held)
    check(one.apply(Sample(5, right, Contact.MOVE)) == held)
    check(one.heldAt(1000, held) == right) { "Last same-ms MOVE must become the hold target" }
    val sameMs = Lane(OneEuro())
    sameMs.accept(Sample(0, Stick.ZERO, Contact.DOWN))
    sameMs.accept(Sample(0, held, Contact.MOVE))
    sameMs.accept(Sample(0, right, Contact.MOVE))
    check(sameMs.stick == Stick.ZERO)
    val projected = sameMs.preview(1200)
    check(sameMs.stick == right && projected.x > Course.START_X && projected.y == Course.START_Y)
    sameMs.accept(Sample(1200, Stick.ZERO, Contact.UP))
    check(sameMs.stick == Stick.ZERO)
    val intermediate = one.apply(Sample(12, right, Contact.MOVE))
    check(intermediate.x in .001f..0.999f && hypot(intermediate.x, intermediate.y) <= 1f)
    check(one.apply(Sample(15, right, Contact.CANCEL)) == Stick.ZERO)
    check(one.apply(Sample(21, right, Contact.DOWN)) == right)
    println("PASS  normalization, duplicate time, filter range and cancellation")

    val live = Drive(Lane(Raw()))
    live.record(100, held, Contact.DOWN)
    live.lane.preview(2700) // historical event delivered after a frame
    live.record(2600, right, Contact.MOVE)
    live.record(7400, Stick.ZERO, Contact.UP)
    val trace = live.snapshot(7400)
    check(trace.samples.map { it.ms } == listOf(0L, 2500L, 7300L))
    val final = live.lane.preview(trace.durationMs)
    check(final.finished && final.passed == 5 && final.elapsedMs == 7020L)
    val replay = Replay(trace, listOf(Lane(Raw()), Lane(OneEuro())))
    replay.seekForward(2499)
    replay.seekForward(2500)
    replay.seekForward(10000)
    check(replay.ended)
    val raw = replay.lanes.first().display
    check(raw.x == final.x && raw.y == final.y && raw.elapsedMs == final.elapsedMs)
    check(replay.lanes.all { it.stick == Stick.ZERO })
    check(runCatching { Trace(trace.samples.reversed(), 7300) }.isFailure)
    println("PASS  historical delivery, identical live/replay finish, release and invalid trace")

    val tutorial = Trace.tutorial()
    fun play(frame: Long): List<List<Any>> {
        val r = Replay(tutorial, listOf(Lane(Raw()), Lane(OneEuro())))
        while (!r.ended) r.seekForward(r.positionMs + frame)
        return r.lanes.map { lane ->
            val c = lane.display
            check(c.finished && c.passed == 5 && c.missed == 0)
            listOf(c.x, c.y, c.passed, c.missed, c.elapsedMs)
        }
    }
    check(play(6) == play(17) && play(6) == play(8210))
    println("PASS  synthetic replay cadence independence for both filters")

    val cal = Calibration()
    cal.record(120, Stick.ZERO, Contact.DOWN)
    cal.record(1120, Stick.ZERO, Contact.UP)
    check(cal.progress(6120) == 1000L)
    cal.record(6120, Stick.ZERO, Contact.DOWN)
    cal.record(10120, held, Contact.MOVE)
    check(cal.samples.last().cue == Cue.UP && cal.samples.last().settling)
    cal.record(10800, held, Contact.MOVE)
    check(!cal.samples.last().settling)
    check(cal.progress(35120) == Calibration.TOTAL_MS)
    check(Calibration.cueAt(30000) == Cue.FAST)
    println("PASS  calibration phase, settling mask, pause, resume and completion")

    val sparse = Drive(Lane(OneEuro()))
    sparse.record(0, Stick.ZERO, Contact.DOWN)
    sparse.record(10, held, Contact.MOVE)
    val quiet = sparse.lane.preview(2510)
    check(sparse.lane.stick == held && quiet.y < 155f)
    val stopped = sparse.finish(2510)
    check(sparse.lane.stick == Stick.ZERO && stopped.samples.last().released)
    check(sparse.finish(37500) == stopped && stopped.durationMs == 2510L)
    val reconstructed = Replay(stopped, listOf(Lane(OneEuro())))
    reconstructed.seekForward(2510)
    check(reconstructed.lanes[0].display.y == quiet.y)
    val saturated = Drive(Lane(Raw()))
    saturated.record(0, right, Contact.DOWN)
    repeat(16390) { saturated.record(it.toLong(), right, Contact.MOVE) }
    check(saturated.full && saturated.closed && saturated.last?.released == true)
    check(saturated.lane.stick == Stick.ZERO)
    val off = Blend(OneEuro(), 0f)
    off.apply(Sample(0, held, Contact.DOWN))
    check(off.apply(Sample(10, right, Contact.MOVE)) == right)
    println("PASS  silent holds, frozen duration, saturation release and zero strength")

    val still = Calibration()
    still.record(0, Stick.ZERO, Contact.DOWN)
    still.record(30000, Stick.ZERO, Contact.CANCEL)
    check(!still.hasCoverage())
    val complete = Calibration()
    complete.record(0, Stick.ZERO, Contact.DOWN)
    for (ms in 50L until 30000L step 50L) {
        complete.record(ms, Calibration.cueAt(ms).target(ms % 5000), Contact.MOVE)
    }
    complete.record(30000, Stick.ZERO, Contact.CANCEL)
    check(complete.hasCoverage())
    println("PASS  incomplete gesture rejected and six-cue coverage accepted")
}
