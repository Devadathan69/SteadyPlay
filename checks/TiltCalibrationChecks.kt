package dev.steadyplay

import dev.steadyplay.tilt.*
import dev.steadyplay.course.Course
import dev.steadyplay.course.CourseLayout
import kotlin.math.sin

object TiltCalibrationChecks {
    private fun capture(reversed: Boolean = false): List<MarkedTiltSample> {
        val calibration = TiltCalibration()
        for (ms in 0L until TiltCalibration.TOTAL_MS step 10) {
            val cue = TiltCalibration.cueAt(ms)
            val base = when (cue) {
                TiltCue.NEUTRAL -> .08
                TiltCue.LEFT -> -.16
                TiltCue.RIGHT -> .32
            }
            val roll = (base + .004 * sin(ms / 70.0)).let { if (reversed) -it else it }.toFloat()
            calibration.record(ms, roll)
        }
        return calibration.samples
    }

    fun runAll() {
        val straight = Course(CourseLayout.TILT)
        straight.advanceTo(4000L, 0f, -.58f)
        check(straight.finished && straight.x == Course.START_X) { "Neutral tilt must reach the straight goal" }
        val result = fitTilt(capture())
        check(result is TiltFitResult.Success) { "Expected usable tilt setup, got $result" }
        val profile = result.profile
        check(profile.steering(.08f) == 0f)
        check(profile.steering(.32f) > .55f)
        check(profile.steering(-.16f) < -.55f)
        val reverse = fitTilt(capture(reversed = true))
        check(reverse is TiltFitResult.Success)
        check(reverse.profile.steering(-.32f) > .55f)
        check(fitTilt(capture().take(20)) is TiltFitResult.Retry)
        println("PASS  independent IMU tilt calibration and linear steering map")
    }
}
