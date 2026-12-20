package dev.steadyplay

import dev.steadyplay.course.*
import dev.steadyplay.filter.*
import dev.steadyplay.input.*
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Synthetic integration checks, separate from the frozen V2 evaluation.
 * The same profile and touch trace face four different sensor conditions.
 * Scores describe these controls only. No filter is required to win.
 */
object MatrixChecks {
    private enum class Sensor { PAIRED, UNRELATED, BRACED, MISSING }
    private val still = Motion(2f, 0f, 0f, 0f, 0f, 0f, 9.81f)

    private fun motion(ms: Long, phase: Double, amplitude: Float, paired: Boolean = true): Motion {
        val t = 2 * PI * ms / 1000
        return still.copy(
            gyroY = amplitude * (.16 * sin((if (paired) 7.5 else 12.5) * t + phase)).toFloat(),
            accelX = amplitude * (.7 * cos((if (paired) 10 else 5) * t - phase)).toFloat()
        )
    }

    private fun disturb(target: Stick, m: Motion) =
        Stick.normalized(target.x - .15f * m.gyroY, target.y + .03f * m.accelX)

    private fun calibration(): List<MarkedSample> {
        val cal = Calibration()
        val phase = Random(7051).nextDouble(0.0, 2 * PI)
        for (ms in 0L until Calibration.TOTAL_MS step 10) {
            val target = Calibration.cueAt(ms).target(ms % Calibration.PHASE_MS)
            val m = motion(ms, phase, 1f)
            cal.record(ms, disturb(target, m), if (ms == 0L) Contact.DOWN else Contact.MOVE, m)
        }
        cal.record(Calibration.TOTAL_MS, Stick.ZERO, Contact.UP)
        check(cal.hasCoverage())
        return cal.samples
    }

    // Each leg is fixed before replay. Retain one deliberately off-centre hold
    // and one early release so missed gates and pending gates stay distinguishable.
    private fun episode(layout: CourseLayout, trial: Int): Trace {
        val random = Random(8192 + trial + 100 * layout.ordinal)
        val phase = random.nextDouble(0.0, 2 * PI)
        val amplitude = listOf(0f, .5f, 1f, 1.6f, 1f)[trial]
        val samples = mutableListOf<Sample>()
        var ms = 0L
        var x = Course.START_X
        var y = Course.START_Y
        fun leg(end: Long, toX: Float, toY: Float) {
            val range = Course.SPEED * (end - ms) / 1000f
            val drift = if (trial == 3 && ms == 0L) .08f else 0f
            val target = Stick.normalized((toX - x) / range + drift, (toY - y) / range)
            while (ms < end) {
                val m = motion(ms, phase, amplitude)
                samples += Sample(ms, disturb(target, m), if (ms == 0L) Contact.DOWN else Contact.MOVE, m)
                ms = minOf(end, ms + if (trial == 0) 10L else random.nextLong(6L, 19L))
            }
            x = toX
            y = toY
        }
        leg(3000L, Course.START_X, Course.TURN_Y)
        if (trial != 4) {
            for ((i, end) in listOf(4200L, 6000L, 7800L).withIndex()) {
                val gate = layout.gates[2 + i]
                leg(end, gate.x, gate.y)
            }
            leg(9000L, Course.GOAL_X, Course.TURN_Y)
        }
        samples += Sample(ms, Stick.ZERO, Contact.UP)
        return Trace(samples, ms, simulated = true, layout = layout)
    }

    private data class Score(val rms: Double, val passed: Int, val missed: Int, val pending: Int, val dock: Long?)

    private fun run(trace: Trace, condition: Sensor, p: Profile, paired: MotionProfile): List<Score> {
        val current = trace.copy(samples = trace.samples.map { s ->
            val m = when (condition) {
                Sensor.PAIRED -> s.motion
                Sensor.UNRELATED -> motion(s.ms, .2, 1f, paired = false)
                Sensor.BRACED -> still
                Sensor.MISSING -> null
            }
            if (s.released) s else s.copy(motion = m)
        })
        val lanes = listOf(Raw(), OneEuro(), newLiveFilter(p), withMotion(newLiveFilter(p), paired))
            .map { Lane(it, trace.layout) }
        val replay = Replay(current, lanes)
        val sx = DoubleArray(lanes.size)
        val sy = DoubleArray(lanes.size)
        val energy = DoubleArray(lanes.size)
        var n = 0
        // Equal time weights over the known first hold, excluding initial settling.
        while (!replay.ended) {
            replay.seekForward(replay.positionMs + 10L)
            if (condition == Sensor.MISSING || condition == Sensor.BRACED) {
                check(lanes[2].stick == lanes[3].stick) { "Touch fallback mismatch at ${replay.positionMs} ms" }
            }
            if (replay.positionMs !in 500L until 2500L) continue
            for ((i, lane) in lanes.withIndex()) {
                val x = lane.stick.x.toDouble()
                val y = lane.stick.y.toDouble()
                sx[i] += x
                sy[i] += y
                energy[i] += x * x + y * y
            }
            n++
        }
        check(n == 200)
        return lanes.mapIndexed { i, lane ->
            val c = lane.display
            val pending = trace.layout.gates.indices.count { c.status(it) == GateStatus.PENDING }
            check(c.passed + c.missed + pending == trace.layout.gates.size && lane.stick == Stick.ZERO)
            val variance = energy[i] / n - (sx[i] * sx[i] + sy[i] * sy[i]) / (n * n)
            check(variance.isFinite() && variance >= -1e-10)
            Score(sqrt(maxOf(0.0, variance)), c.passed, c.missed, pending, c.elapsedMs.takeIf { c.finished })
        }
    }

    private fun report(label: String, scores: List<Score>, baseline: List<Score>) {
        val pairs = scores.zip(baseline)
        val better = pairs.count { (s, b) -> s.rms < b.rms - 1e-6 }
        val worse = pairs.count { (s, b) -> s.rms > b.rms + 1e-6 }
        val delta = pairs.map { (s, b) -> s.rms - b.rms }.average()
        val moreMisses = pairs.count { (s, b) -> s.missed > b.missed }
        val fewerFinishes = pairs.count { (s, b) -> s.dock == null && b.dock != null }
        println(String.format(Locale.ROOT, "%s n=%d meanRMS=%.6f pairedDelta=%+.6f lower/tie/higher=%d/%d/%d " +
            "passed/missed/pending=%d/%d/%d docked=%d extraMissRuns=%d lostFinishes=%d",
            label, scores.size, scores.map { it.rms }.average(), delta, better, scores.size - better - worse, worse,
            scores.sumOf { it.passed }, scores.sumOf { it.missed }, scores.sumOf { it.pending },
            scores.count { it.dock != null }, moreMisses, fewerFinishes))
    }

    fun runAll() {
        val data = calibration()
        val p = (fit(data) as FitResult.Success).profile
        val motionModel = checkNotNull(fitMotion(data))
        for (layout in listOf(CourseLayout.SWITCHBACK, CourseLayout.PRECISION)) {
            val cases = (0..4).map { trial ->
                val trace = episode(layout, trial)
                val outcomes = Sensor.entries.associateWith { run(trace, it, p, motionModel) }
                val plain = outcomes.getValue(Sensor.MISSING)
                check(outcomes.values.all { it.take(3) == plain.take(3) })
                check(plain[2] == plain[3] && outcomes.getValue(Sensor.BRACED)[3] == plain[2])
                if (trial == 0) check(plain.first().rms < 1e-6)
                if (trial == 4) check(plain.all { it.pending >= 3 && it.dock == null })
                outcomes
            }
            println("SYNTHETIC QA ${layout.label} first hold RMS in stick radii, including clean and early-stop controls")
            fun column(i: Int, sensor: Sensor = Sensor.MISSING) = cases.map { it.getValue(sensor)[i] }
            report("OneEuro vs raw", column(1), column(0))
            report("Live vs OneEuro", column(2), column(1))
            for (s in Sensor.entries) report("$s vs live", column(3, s), column(2))
        }
        println("PASS  synthetic steering matrix, both courses, four sensor conditions, gate accounting and fallback")
    }
}
