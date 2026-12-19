package dev.steadyplay

import dev.steadyplay.course.*
import dev.steadyplay.input.*
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

/** Repeated, seeded gestures, including coalesced times, missing events and re-grips. */
object StressChecks {
    fun runAll() {
        ignoreOrphanMoves()
        verifyCalibration()
        println("PASS  orphan moves, sparse holds, settling-only gestures and incomplete sweeps")
        for (seed in 1..8) {
            val stream = gestures(seed)
            checkStrengths(stream)
            for (strength in listOf(0f, .25f, .5f, .75f, 1f)) {
                verifyReplay(seed, stream, strength)
            }
        }
        println("PASS  40 seeded drives, 5 assist strengths, cancellations and 120 replay comparisons")
    }

    private fun ignoreOrphanMoves() {
        for (release in listOf(Contact.CANCEL, Contact.UP)) {
            val drive = Drive(Lane(OneEuro()))
            drive.record(10, Stick.ZERO, Contact.DOWN)
            drive.record(60, Stick.ZERO, release)
            drive.record(64, Stick(1f, 0f), Contact.MOVE)
            check(drive.lane.preview(1050).x == Course.START_X && drive.lane.stick == Stick.ZERO) {
                "Orphan MOVE restarted steering after $release"
            }
            drive.record(1100, Stick(1f, 0f), Contact.DOWN)
            check(drive.lane.preview(1200).x > Course.START_X) { "Re-grip blocked after $release" }
        }
    }

    private fun verifyCalibration() {
        // Quiet holds may have a single event for the entire five-second phase.
        fun capture(override: (Long, Stick) -> Stick?): Boolean {
            val c = Calibration()
            c.record(0L, Stick.ZERO, Contact.DOWN)
            for (ms in 50L until Calibration.TOTAL_MS step 50L) {
                val cue = Calibration.cueAt(ms)
                val ideal = cue.target(ms % Calibration.PHASE_MS)
                val stick = override(ms, ideal) ?: continue
                c.record(ms, stick, Contact.MOVE)
            }
            c.record(Calibration.TOTAL_MS, Stick.ZERO, Contact.UP)
            return c.hasCoverage()
        }
        check(capture { ms, ideal ->
            if (ms < 20_000L && ms % Calibration.PHASE_MS != 0L) null else ideal
        }) { "A stationary finger does not generate constant MOVE events" }
        check(!capture { ms, ideal ->
            if (ms in 5_250L until 10_000L) Stick.ZERO else ideal
        }) { "A short flick during settling was counted as an upward hold" }
        check(!capture { ms, ideal ->
            when (ms) {
                20_100L -> Stick(0.6f, 0f)
                in 20_500L until 25_000L -> Stick.ZERO
                else -> ideal
            }
        }) { "The slow sweep only hit the targets during settling" }
        check(!capture { ms, ideal ->
            if (ms >= 25_000L) Cue.SLOW.target(ms - 25_000L) else ideal
        }) { "One slow sweep was accepted as three fast sweeps" }
    }

    private fun gestures(seed: Int): List<Sample> = buildList {
        val rng = Random(seed)
        var ms = 0L
        for (segment in 0..3) {
            val horizontal = segment >= 2
            fun point(): Stick {
                val jitter = (rng.nextFloat() - .5f) * .48f
                val speed = .8f + rng.nextFloat() * .35f
                return if (horizontal) Stick.normalized(speed, jitter) else Stick.normalized(jitter, -speed)
            }
            add(Sample(ms, point(), Contact.DOWN))
            val end = ms + if (horizontal) 2600 else 1400
            var i = 0
            while (ms < end) {
                val dt = when (i++ % 50) {
                    0 -> 0L // same millisecond as DOWN or a previous MOVE
                    20 -> 803L // stationary finger
                    else -> rng.nextLong(1, 24)
                }
                ms = minOf(ms + dt, end)
                add(Sample(ms, point(), Contact.MOVE))
            }
            add(Sample(ms, Stick.ZERO, if (segment % 2 == 0) Contact.CANCEL else Contact.UP))
            ms += rng.nextLong(10, 110)
        }
    }

    private fun checkStrengths(stream: List<Sample>) {
        val raw = Raw()
        val full = OneEuro()
        val half = Blend(OneEuro(), .5f)
        val off = Blend(OneEuro(), 0f)
        for (sample in stream) {
            val a = raw.apply(sample)
            val b = full.apply(sample)
            val m = half.apply(sample)
            check(off.apply(sample) == a)
            if (sample.released) check(b == Stick.ZERO && m == Stick.ZERO)
            if (sample.contact == Contact.DOWN) check(b == a && m == a)
            for (delay in listOf(0L, 31L, 120L, 800L)) {
                val t = sample.ms + delay
                val tail = full.heldAt(t, b)
                val mid = half.heldAt(t, m)
                check(abs(mid.x - (a.x + tail.x) / 2) <= 2e-6f)
                check(abs(mid.y - (a.y + tail.y) / 2) <= 2e-6f)
                check(hypot(mid.x, mid.y) <= 1.00001f)
                if (delay >= 800L) check(mid == a && tail == a)
            }
        }
    }

    private fun verifyReplay(seed: Int, stream: List<Sample>, strength: Float) {
        val origin = 86_400_123L
        fun newLane() = Lane(Blend(OneEuro(), strength))
        val drive = Drive(newLane())
        for (s in stream) {
            drive.record(origin + s.ms, s.stick, s.contact)
            // A rendered frame may precede delivery of a batch of older samples.
            drive.lane.preview(s.ms + 32)
        }
        val trace = drive.finish(origin + stream.last().ms + 100)
        val live = drive.lane.preview(trace.durationMs)
        for (cadence in listOf(6L, 17L, trace.durationMs)) {
            val lane = newLane()
            val replay = Replay(trace, listOf(lane))
            while (!replay.ended) replay.seekForward(replay.positionMs + cadence)
            val c = lane.display
            val context = "seed=$seed strength=$strength cadence=$cadence"
            check(lane.stick == Stick.ZERO && c.x == live.x && c.y == live.y) { context }
            check(c.finished == live.finished && c.elapsedMs == live.elapsedMs) { context }
            check(c.passed == live.passed && c.missed == live.missed) { context }
            check(Course.gates.indices.all { c.status(it) == live.status(it) }) { context }
        }
    }
}
