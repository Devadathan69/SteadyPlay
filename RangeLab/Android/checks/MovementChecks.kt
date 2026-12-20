package dev.steadyplay

import dev.steadyplay.course.*
import dev.steadyplay.filter.FitQuality
import dev.steadyplay.filter.Profile
import dev.steadyplay.filter.newLiveFilter
import dev.steadyplay.input.*

object MovementChecks {
    fun runAll() {
        val p = Profile(FitQuality(100, 100, .02, .68), List(5) { 0.0 }, List(5) { 1.0 },
            listOf(2.0, 0.0, .1, -.05, .01), -1.0)
        val layout = CourseLayout.PRECISION
        fun references() = listOf(Raw(), OneEuro(), newLiveFilter(p)).map { Lane(it, layout, measureFilter = true) }
        val drive = Drive(Lane(Blend(OneEuro(), .35f), layout), references(), playedMode = 1, strength = 35)
        check(drive.movementLog() == null)
        val ahead = Stick(0f, -.85f)
        val right = Stick(.82f, 0f)
        drive.record(1000, ahead, Contact.DOWN)
        drive.preview(2700) // Render can run ahead of a historically batched input.
        drive.record(3500, right, Contact.MOVE)
        drive.record(3500, Stick(.82f, .08f), Contact.MOVE)
        val interim = checkNotNull(drive.movementLog())
        drive.record(8000, Stick.ZERO, Contact.UP)
        drive.record(8010, right, Contact.DOWN)
        val trace = drive.finish(8400)
        drive.preview(trace.durationMs)
        val replay = Replay(trace, references())
        replay.seekForward(trace.durationMs)
        check(drive.comparison.zip(replay.lanes).all { (a, b) ->
            a.display.x == b.display.x && a.display.y == b.display.y && a.stick == b.stick
        })
        check(drive.lane.display.y != drive.comparison[1].display.y)
        check(interim.eventCount == 4)
        val snapshot = checkNotNull(drive.movementLog())
        val csv = buildString(snapshot::writeCsv).trimEnd().lines()
        val columns = csv.first().split(',')
        check(columns.size == 19 && columns[12] == "steering_update_ns")
        val expectedTime = listOf("0", "2500", "2500", "7000", "7010", "7400", "7400")
        val expectedEvents = listOf("DOWN", "MOVE", "MOVE", "UP", "DOWN", "CANCEL", "END")
        check(snapshot.eventCount == expectedEvents.size && csv.size == 1 + 3 * expectedEvents.size)
        csv.drop(1).chunked(3).forEachIndexed { i, group ->
            group.map { it.split(',') }.forEachIndexed { lane, row ->
                check(row.size == columns.size && row[0] == "rover_precision" && row[1].toInt() == i)
                check(row[2] == expectedTime[i] && row[3] == expectedEvents[i])
                check(row[4] == "one_euro" && row[5] == "35" && row[6] == listOf("raw", "one_euro", "personalized")[lane])
                check(row[7] == if (lane == 0) "0" else "100")
                if (row[3] == "MOVE") check(row[12].toLong() >= 0) else check(row[12].isEmpty())
                if (row[3] in listOf("UP", "CANCEL", "END")) check(row[8].toFloat() == 0f && row[9].toFloat() == 0f)
                check(row[13].toInt() in 0..5 && row[14].toInt() in 0..5 && row.subList(16, 19).all { it.isEmpty() })
            }
        }
        val uncalibrated = Drive(Lane(Raw()), listOf(Lane(Raw()), Lane(OneEuro())))
        uncalibrated.record(1, ahead, Contact.DOWN)
        check("personalized" !in buildString(checkNotNull(uncalibrated.movementLog())::writeCsv))
        println("PASS  Synchronized live movement CSV, isolated played strength, batched input and replay parity")
    }
}
