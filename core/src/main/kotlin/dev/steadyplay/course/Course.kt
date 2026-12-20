package dev.steadyplay.course

import kotlin.math.abs
import kotlin.math.sqrt

/** The aperture extends [halfWidth] either side of the center, along the gate line. */
data class Gate(val x: Float, val y: Float, val halfWidth: Float, val vertical: Boolean)

enum class GateStatus { PENDING, PASSED, MISSED }

/** Switchback is also the frozen benchmark layout. Precision scores the same
 * five planes, with smaller openings and two deliberate course corrections. */
enum class CourseLayout(val label: String, val gates: List<Gate>) {
    SWITCHBACK("Switchback", Course.gates),
    TILT("Tilt straight", listOf(
        Gate(Course.START_X, 385f, 58f, vertical = false),
        Gate(Course.START_X, 245f, 45f, vertical = false)
    )),
    PRECISION("Precision", listOf(
        Gate(Course.START_X, 385f, 38f, vertical = false),
        Gate(Course.START_X, 245f, 24f, vertical = false),
        Gate(325f, Course.TURN_Y, 33f, vertical = true),
        Gate(545f, 167f, 25f, vertical = true),
        Gate(765f, 111f, 24f, vertical = true)
    ));

    val goalX: Float get() = if (this == TILT) Course.START_X else Course.GOAL_X
}

/**
 * A single run on a 1000 x 600 board. Positive X points right, positive Y down.
 * The renderer can rescale this board without changing the dynamics or scores.
 * Keep each replay lane in a separate instance.
 */
class Course(val layout: CourseLayout = CourseLayout.SWITCHBACK) {
    companion object {
        const val WIDTH = 1000f
        const val HEIGHT = 600f
        const val START_X = 180f
        const val START_Y = 510f
        const val TURN_Y = 135f
        const val GOAL_X = 900f
        const val GOAL_RADIUS = 42f
        const val ROVER_RADIUS = 12f
        const val SPEED = 150f
        const val STEP_MS = 5L
        val gates = listOf(
            Gate(START_X, 385f, 58f, vertical = false),
            Gate(START_X, 245f, 33f, vertical = false),
            Gate(325f, TURN_Y, 52f, vertical = true),
            Gate(545f, TURN_Y, 34f, vertical = true),
            Gate(765f, TURN_Y, 44f, vertical = true)
        )
    }

    private var px = START_X.toDouble()
    private var py = START_Y.toDouble()
    val x: Float get() = px.toFloat()
    val y: Float get() = py.toFloat()
    private val results = Array(layout.gates.size) { GateStatus.PENDING }
    fun status(index: Int): GateStatus = results[index]

    var passed = 0
        private set
    var missed = 0
        private set
    var finished = false
        private set
    /** Time of the last completed simulation step, frozen on arrival. */
    var elapsedMs = 0L
        private set

    private var requestedMs = 0L
    private var stepX = 0.0
    private var stepY = 0.0

    /** Snapshot only the fixed-size simulation state for a speculative render. */
    internal fun copyInto(other: Course) {
        require(layout == other.layout) { "Cannot copy between different courses" }
        other.px = px
        other.py = py
        other.passed = passed
        other.missed = missed
        other.finished = finished
        other.elapsedMs = elapsedMs
        other.requestedMs = requestedMs
        other.stepX = stepX
        other.stepY = stepY
        results.copyInto(other.results)
    }

    fun reset() {
        px = START_X.toDouble()
        py = START_Y.toDouble()
        results.fill(GateStatus.PENDING)
        passed = 0
        missed = 0
        finished = false
        elapsedMs = 0L
        requestedMs = 0L
        stepX = 0.0
        stepY = 0.0
    }

    /**
     * Apply the supplied stick over [previous requested time, timeMs), in run-relative ms.
     * At a touch change first advance with the old stick, then use the new one next time.
     * Each step samples the stick at its start. Extra render calls between input events
     * cannot change the trajectory. A held stick of length one is full speed.
     */
    fun advanceTo(timeMs: Long, stickX: Float, stickY: Float) {
        require(timeMs >= requestedMs) { "Course time must be monotonic" }
        require(stickX.isFinite() && stickY.isFinite()) { "Invalid stick position" }
        if (finished || timeMs == requestedMs) return
        val end = timeMs - timeMs % STEP_MS
        // Complete an in-flight tick using its original input, even across short calls.
        if (requestedMs > elapsedMs && end > elapsedMs) tick()
        val partial = requestedMs > elapsedMs
        requestedMs = timeMs
        if (partial || finished) return

        val sx = stickX.toDouble()
        val sy = stickY.toDouble()
        val scale = SPEED * STEP_MS / 1000.0 / sqrt(sx * sx + sy * sy).coerceAtLeast(1.0)
        stepX = sx * scale
        stepY = sy * scale
        while (elapsedMs < end && !finished) {
            if (!tick()) {
                // A neutral stick or a stationary rover pressed against a boundary.
                elapsedMs = end
                break
            }
        }
    }

    private fun tick(): Boolean {
        elapsedMs += STEP_MS
        val nx = (px + stepX).coerceIn(ROVER_RADIUS.toDouble(), (WIDTH - ROVER_RADIUS).toDouble())
        val ny = (py + stepY).coerceIn(ROVER_RADIUS.toDouble(), (HEIGHT - ROVER_RADIUS).toDouble())
        if (nx == px && ny == py) return false
        val gates = layout.gates
        for (index in gates.indices) {
            if (results[index] != GateStatus.PENDING) continue
            val gate = gates[index]
            // Score the first forward crossing of the plane, including crossings
            // outside the opening. Evaluate the exact intersection, not the tick end.
            val offset = if (gate.vertical) {
                if (px >= gate.x || nx < gate.x) continue
                py + (ny - py) * ((gate.x - px) / (nx - px)) - gate.y
            } else {
                if (py <= gate.y || ny > gate.y) continue
                px + (nx - px) * ((gate.y - py) / (ny - py)) - gate.x
            }
            if (abs(offset) + ROVER_RADIUS <= gate.halfWidth) {
                results[index] = GateStatus.PASSED
                passed++
            } else {
                results[index] = GateStatus.MISSED
                missed++
            }
        }
        px = nx
        py = ny
        val dx = px - layout.goalX
        val dy = py - TURN_Y
        finished = dx * dx + dy * dy <= GOAL_RADIUS * GOAL_RADIUS
        return true
    }
}
