package dev.steadyplay

import dev.steadyplay.course.*
import dev.steadyplay.filter.*
import dev.steadyplay.input.*
import dev.steadyplay.range.RangeEngine
import dev.steadyplay.sdk.UnityBridge
import java.util.Base64
import java.util.Random
import kotlin.math.*

/** Local tests only. No Android events are created or sent to other processes. */
object RangeChecks {
    private fun calibrate(sink: (Long, Stick, Contact) -> Unit) {
        for (ms in 0L until 30_000 step 10) {
            val p = Calibration.cueAt(ms).target(ms % Calibration.PHASE_MS)
            val phase = 2 * PI * 8 * ms / 1000
            val input = Stick.normalized(p.x + (.014 * sin(phase)).toFloat(), p.y + (.014 * cos(phase)).toFloat())
            sink(ms, input, if (ms == 0L) Contact.DOWN else Contact.MOVE)
        }
        sink(30_000, Stick.ZERO, Contact.UP)
    }

    // Unmodified Kotlin UnityBridge vs the actual reference Lane for each known trace.
    private fun checkBridge() {
        val capture = Calibration()
        calibrate { ms, p, c -> capture.record(ms, p, c) }
        check(capture.hasCoverage())
        val profile = (fit(capture.samples) as FitResult.Success).profile
        for (rotation in listOf(1, 3)) {
            val game = RangeEngine(profile, rotation)
            val ready = game.tick(0)
            check(ready[16] == 1f && ready[17] == 2f && ready[18] == 75f && ready[28] == 3f)
            game.input(4, 0, 0, 0, 0f, .8f)
            game.input(4, 0, 2, 100, 0f, 0f)
            check(game.replay(2))
        }
        val fresh = RangeEngine(null, 3).tick(0)
        check(fresh[16] == 0f && fresh[17] == 0f && fresh[28] == 2f)
        println("PASS  A startup fit enables Personalized play and replay; an unmatched fresh round is Raw")
        val record = StoredProfile(profile, Grip.LEFT, 1)
        val encoded = Base64.getEncoder().encodeToString(checkNotNull(ProfileCodec.encode(record)))
        var count = 0
        for (layout in CourseLayout.entries) for (mode in 0..2) {
            val jni = UnityBridge()
            if (mode == 2) check(jni.useProfile(encoded, "LEFT", 1))
            val direct = Lane(when (mode) {
                0 -> Raw()
                1 -> OneEuro()
                else -> newLiveFilter(profile)
            }, layout)
            for (s in Trace.tutorial(layout).samples) {
                val t = 19500L + s.ms
                val p = s.stick
                when (s.contact) {
                    Contact.DOWN -> jni.begin(5, t, p.x, -p.y, if (mode == 0) 0f else 1f)
                    Contact.MOVE -> jni.move(5, t, p.x, -p.y)
                    Contact.UP -> jni.end(5, t)
                    Contact.CANCEL -> jni.cancel()
                }
                direct.accept(s)
                for (dt in listOf(0L, 4L)) {
                    direct.preview(s.ms + dt)
                    val pair = jni.read(t + dt)
                    check(abs(pair[0] - direct.stick.x) < 1e-6f && abs(pair[1] + direct.stick.y) < 1e-6f) {
                        "Unexpected movement at $layout / $mode / $t"
                    }
                    count++
                }
            }
        }
        println("PASS  Existing UnityBridge matches both frozen rover tutorials in all 3 modes ($count comparisons)")
    }

    private fun controls() {
        val game = RangeEngine()
        check(game.configure(2, 100) == 1)
        game.tick(1000)
        game.input(4, 0, 0, 994, 0f, .85f) // batched after render
        game.input(7, 1, 0, 1000, .8f, .5f)
        game.input(9, 2, 0, 1000, 0f, 0f)
        game.input(5, 0, 0, 1000, -.8f, 0f) // occupied
        game.input(7, 1, 1, 1010, .92f, .6f)
        game.input(4, 0, 1, 1010, .3f, .8f)
        val together = game.tick(1010)
        check(together[1] > 0f && abs(together[2] - 21.6f) < .001f && abs(together[3] + 13.5f) < .001f)
        check(together[4] in .001f.. .29f && together[5] > .79f)
        check(together[6] == 1f && together[7] == 1f)
        check(game.tick(1010)[7] == 0f)
        println("PASS  Independent move, look and fire in one frame, pulse consumed once")

        check(game.configure(0, 100) == 0)
        val off = game.tick(1010)
        check(off[4] == .3f && off[5] == .8f && off[18] == 0f)
        check(game.configure(1, 40) == 1)
        for (release in listOf(2, 3)) {
            val ms = 1000L + release * 10L
            game.input(4, 0, release, ms, Float.NaN, Float.NaN)
            val zero = game.tick(ms)
            check(zero[4] == 0f && zero[5] == 0f && zero[6] == 1f)
            game.input(7, 1, 1, ms, .92f + .03f * release, .6f)
            game.input(4, 0, 1, ms, -.6f, 0f) // orphan after release
            val still = game.tick(ms + 3)
            check(still[0] == zero[0] && still[1] == zero[1] && still[2] > zero[2])
            game.input(7, 0, 0, ms + 3, 0f, .3f) // look ID cannot also own move
            game.input(4, 0, 0, ms + 3, .8f, 0f)
            val fresh = game.tick(ms + 3)
            check(fresh[4] == .8f && fresh[5] == 0f && fresh[6] == 1f)
        }
        game.cancel()
        val paused = game.tick(8000)
        check((4..7).all { paused[it] == 0f } && paused[8] < .05f && paused[17] == 1f)
        game.input(7, 1, 1, 8000, .1f, .2f)
        check(game.tick(8000)[2] == paused[2])
        game.input(1, 2, 0, 8000, 0f, 0f)
        game.input(1, 2, 2, 8001, 0f, 0f)
        val tap = game.tick(8001)
        check(tap[6] == 0f && tap[7] == 1f)
        game.input(3, 0, 0, 8001, 0f, .6f)
        game.disconnect()
        val disconnected = game.tick(8050)
        check((4..7).all { disconnected[it] == 0f })
        check(disconnected[17] == 0f && disconnected[18] == 0f)
        check(game.configure(2, 0) == 0)
        println("PASS  Lift, cancel, ID reuse, orphan rejection, Off mid-hold, pause and disconnect")
    }

    private fun collision() {
        val game = RangeEngine()
        game.input(1, 0, 0, 0, .25f, .95f)
        val blocked = game.tick(3100)
        check(blocked[9] == 1f && blocked[1] == 5.55f)
        val snapshot = checkNotNull(game.movementSnapshot())
        val endpoint = buildString(snapshot::writeCsv).trimEnd().lines().takeLast(2).first().split(',')
        check(snapshot.eventCount == 2 && endpoint[2] == "3100" && endpoint[3] == "END")
        check(endpoint[10].toFloat() == blocked[0] && endpoint[11].toFloat() == blocked[1])
        check(endpoint[16] == "1" && endpoint[17] == "false")
        check(!game.replay(2) && game.replay(0))
        game.tick(3100)
        val repeat = game.tick(6200)
        check(repeat[0] == blocked[0] && repeat[1] == blocked[1] && repeat[9] == 1f)
        check(game.report().contains("Calibrate first"))
        game.stopReplay()
        game.input(1, 0, 0, 6200, -.91f, 0f)
        val full = game.tick(40000)
        check(full[27] == 1f && full[8] == 30f && full[4] == 0f && full[5] == 0f)
        game.reset()
        check(game.tick(40000)[19] == 0f && !game.replay(0) && game.movementSnapshot() == null)
        println("PASS  Sustained jamb contact counts once, Raw replay identical, 30 s recording cap")
    }

    private fun calibration(): RangeEngine {
        val invalid = RangeEngine()
        invalid.calibrate()
        invalid.input(1, 0, 0, 0, 0f, .9f)
        invalid.tick(7500)
        invalid.cancel()
        check(invalid.tick(10_000)[10] == .25f)
        invalid.input(1, 0, 0, 10_000, 0f, .9f)
        check(invalid.tick(32_500)[15] == 4f && invalid.configure(2, 100) == 1)

        val game = RangeEngine()
        check(game.configure(2, 100) == 1)
        game.calibrate()
        calibrate { ms, p, c ->
            val phase = when (c) {
                Contact.DOWN -> 0
                Contact.MOVE -> 1
                Contact.UP -> 2
                Contact.CANCEL -> 3
            }
            game.input(0, 0, phase, ms, p.x, -p.y)
            game.tick(ms)
        }
        val deadline = System.nanoTime() + 10_000_000_000L
        while (game.tick(30_000)[15] == 2f && System.nanoTime() < deadline) Thread.sleep(5)
        val ready = game.tick(30_000)
        check(ready[15] == 3f && ready[16] == 1f && ready[17] == 2f && ready[19] == 0f) { game.cue() }
        check(ready[28] == 3f && game.movementSnapshot() == null)
        check(game.configure(2, 100) == 2)
        println("PASS  Calibration pauses, rejects incomplete cues, fits fresh profile and honors request")
        return game
    }

    private fun compare(report: String) {
        val rows = report.lines().drop(1).take(3).map { it.trim().split(Regex("\\s+")) }
        for (row in rows) check(row[3] == "yes" && row[6] == "1/1") { report }
        for ((a, b) in listOf(1 to 0, 2 to 0, 2 to 1)) {
            fun verdict(column: Int): String {
                val diff = rows[a][column].toDouble() - rows[b][column].toDouble()
                return when {
                    diff > 0 -> "regression"
                    diff < 0 -> "improved"
                    else -> "tie"
                }
            }
            println("${rows[a][0]} vs ${rows[b][0]} | contacts ${verdict(1)} | drift ${verdict(4)} | lag ${verdict(5)}")
        }
    }

    private fun readReport(game: RangeEngine): String {
        val deadline = System.nanoTime() + 10_000_000_000L
        while ("Estimating" in game.report() && System.nanoTime() < deadline) Thread.sleep(5)
        return game.report()
    }

    // Predefined input only. The RNG and time course never observe a filtered result.
    private fun heldOutDrive(game: RangeEngine) {
        game.reset()
        check(game.configure(0, 100) == 0)
        val random = Random(0x52414E47454CL)
        val phaseA = 2 * PI * random.nextDouble()
        val phaseB = 2 * PI * random.nextDouble()
        for (ms in 0L until 8200L step 10L) {
            val t = 2 * PI * ms / 1000.0
            val jitter = (.08 * sin(6.2 * t + phaseA) + .02 * sin(8.45 * t + phaseB)).toFloat()
            game.input(3, 0, if (ms == 0L) 0 else 1, 31_000 + ms,
                if (ms < 4200) jitter else .9f, if (ms < 4200) .9f else jitter)
        }
        game.input(3, 0, 2, 39_200, 0f, 0f)
        val original = game.tick(39_200)
        check(original[0] > 9f && original[1] in 11f..13f && original[19] == 1f)
        check(original[13] == -1f && original[28] == 3f && original[29] == 1f)
        val csv = buildString(checkNotNull(game.movementSnapshot())::writeCsv).trimEnd().lines().drop(1)
        for (group in csv.chunked(3)) {
            val rows = group.map { it.split(',') }
            check(rows.size == 3 && rows.map { it.take(6) }.distinct().size == 1)
            check(rows.map { it[6] } == listOf("raw", "one_euro", "personalized"))
            check(rows.all { it[0] == "range_lab" && it[4] == "raw" && it[5] == "0" && it[13].isEmpty() })
            if (rows.first()[3] == "MOVE") check(rows.all { it[12].toLong() >= 0 })
        }
        val forward = csv.first().split(',')
        check(forward[9].toFloat() < 0f) // Same positive-down stick coordinates as rover.
        check(game.replay(0))
        game.tick(40_000)
        val end = game.tick(48_200)
        check(end[20] == 1f && end[0] == original[0] && end[1] == original[1])
        check((21..26).all { end[it] == original[it] }) { "Live lanes diverged from a replay of the same events" }
        check((21..25 step 2).all { end[it] > 9f && end[it + 1] in 11f..13f })
        val report = readReport(game)
        println("Simulated held-out Range Lab drive. Software times only. Comparisons at displayed precision.")
        println(report)
        compare(report)
        for (mode in 1..2) {
            val start = 50_000L + mode * 10_000L
            check(game.replay(mode))
            for (dt in 0L until 8200L step (if (mode == 1) 17L else 6L)) game.tick(start + dt)
            val again = game.tick(start + 8200)
            check(again[20] == 1f && again[13] == mode.toFloat() && again[0] == end[21 + 2 * mode])
            check((21..26).all { again[it] == end[it] } && readReport(game) == report)
        }
        game.stopReplay()
        val live = game.tick(79_000)
        check(live[13] == -1f && live[19] == 1f && live[0] == original[0] && live[1] == original[1])
        check(game.replay(2))
        game.disconnect()
        check(game.tick(80_000)[13] == -1f)
        println("PASS  Both legs in all modes. Identical paths at 17 ms, 6 ms and batch advances")
    }

    @JvmStatic fun main(args: Array<String>) {
        checkBridge()
        check(RangeEngine().selfCheck())
        controls()
        collision()
        heldOutDrive(calibration())
    }
}
