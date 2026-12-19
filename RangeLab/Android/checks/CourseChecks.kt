package dev.steadyplay.course

import kotlin.math.hypot
import kotlin.math.abs

object CourseChecks {
    fun runAll() {
        straightThenRightClearsAllGatesAndFreezesAtGoal()
        offsetHitsDoorwayAndRecrossingCannotFixIt()
        obliqueCrossingUsesApertureAtIntersection()
        renderingCadenceCannotAffectPositionsOrScores()
        tickStartsWithOriginalStickAndResetClearsAnIncompleteTick()
        diagonalSpeedIsCappedAndWorldContainsWholeRover()
        regressingTimestampsAreRejectedEvenWithinATick()
    }

    private fun straightThenRightClearsAllGatesAndFreezesAtGoal() {
        val course = Course()
        course.advanceTo(2500, 0f, -1f)
        check(course.y == Course.TURN_Y) { "Full up for 2.5 s must reach the bend" }
        check(course.passed == 2) { "Both entry gates should pass" }
        course.advanceTo(7019, 1f, 0f)
        check(!course.finished) { "Rover arrived early" }
        course.advanceTo(7300, 1f, 0f)
        check(course.finished) { "Rover did not reach the goal" }
        check(course.passed == 5 && course.missed == 0) { "Clean route should clear all five gates" }
        course.advanceTo(8100, -1f, 0f)
        check(course.x == Course.GOAL_X - Course.GOAL_RADIUS) { "Rover moved after arrival" }
        check(course.elapsedMs == 7020L) { "Expected arrival at 7020 ms, got ${course.elapsedMs}" }
        course.reset()
        assertSameRun(Course(), course)
    }

    private fun offsetHitsDoorwayAndRecrossingCannotFixIt() {
        val course = Course()
        course.advanceTo(200, 1f, 0f) // 30 units right, narrower than gate 1 but clips gate 2.
        course.advanceTo(2200, 0f, -1f)
        check(course.status(0) == GateStatus.PASSED) { "Wide gate should pass at +30" }
        check(course.status(1) == GateStatus.MISSED) { "Narrow doorway must account for rover radius" }
        course.advanceTo(4200, 0f, 1f)
        course.advanceTo(4400, -1f, 0f)
        course.advanceTo(6900, 0f, -1f)
        course.advanceTo(11700, 1f, 0f)
        check(course.finished) { "A miss must not block arrival" }
        check(course.status(1) == GateStatus.MISSED) { "Recrossing changed the doorway score" }
        check(course.passed == 4 && course.missed == 1) { "A gate was scored twice" }
    }

    private fun obliqueCrossingUsesApertureAtIntersection() {
        val course = Course()
        course.advanceTo(135, 1f, 0f)
        course.advanceTo(1900, 0f, -1f) // x = 200.25, y = 245.25
        course.advanceTo(1910, .55f, -.20f)
        // x = 200.9375 at the doorway, but > 201 at the tick end.
        check(course.x > 201f) { "Oblique crossing fixture ended too early" }
        check(course.status(1) == GateStatus.PASSED) { "Doorway score used the tick end" }
    }

    private fun renderingCadenceCannotAffectPositionsOrScores() {
        fun run(frameMs: Long): Course {
            val course = Course()
            var time = 0L
            fun segment(until: Long, x: Float, y: Float) {
                while (time < until) {
                    time = minOf(until, time + frameMs)
                    course.advanceTo(time, x, y)
                }
            }
            segment(411, .09f, -.99f)
            segment(1624, -.059f, -.89f)
            segment(1627, 0f, 0f)
            segment(2502, 0f, -1f)
            segment(5809, .87f, -.03f)
            return course
        }
        val original = run(10000)
        for (cadence in listOf(1L, 6L, 8L, 16L, 17L, 33L)) {
            assertSameRun(original, run(cadence))
        }
    }

    private fun tickStartsWithOriginalStickAndResetClearsAnIncompleteTick() {
        val course = Course()
        course.advanceTo(2, 1f, 0f)
        course.advanceTo(4, 0f, -1f)
        course.advanceTo(5, 0f, 0f)
        check(course.x == Course.START_X + .75f && course.y == Course.START_Y) {
            "A later input changed the in-flight tick"
        }
        course.advanceTo(7, -1f, 0f)
        course.reset()
        course.advanceTo(5, 0f, 0f)
        check(course.x == Course.START_X) { "Reset retained a partial tick" }
    }

    private fun diagonalSpeedIsCappedAndWorldContainsWholeRover() {
        val course = Course()
        course.advanceTo(1000, 1f, -1f)
        val dx = course.x - Course.START_X
        val dy = course.y - Course.START_Y
        check(abs(Course.SPEED - hypot(dx, dy)) <= .001f) { "Diagonal input changed maximum speed" }
        course.advanceTo(20000, -1f, 1f)
        check(course.x == Course.ROVER_RADIUS && course.y == Course.HEIGHT - Course.ROVER_RADIUS) {
            "Boundary clamp did not contain the rover"
        }
    }

    private fun regressingTimestampsAreRejectedEvenWithinATick() {
        val course = Course()
        course.advanceTo(4, 0f, 0f)
        val failure = runCatching { course.advanceTo(3, 0f, 0f) }.exceptionOrNull()
        check(failure is IllegalArgumentException) {
            "Regressing time did not raise IllegalArgumentException"
        }
    }

    private fun assertSameRun(a: Course, b: Course) {
        check(a.x == b.x && a.y == b.y) { "Expected (${a.x}, ${a.y}), got (${b.x}, ${b.y})" }
        check(a.finished == b.finished && a.elapsedMs == b.elapsedMs) { "Run clocks diverged" }
        check(a.passed == b.passed && a.missed == b.missed) { "Run scores diverged" }
        for (i in Course.gates.indices) {
            check(a.status(i) == b.status(i)) { "Gate ${i + 1} scores diverged" }
        }
    }
}
