package dev.steadyplay.performance

import dev.steadyplay.input.Stick

/** A paired observation after processing one event, not after rendering a frame. */
data class MovementReading(
    val stick: Stick,
    val x: Float,
    val yOrZ: Float,
    val steeringNs: Long? = null,
    val passed: Int? = null,
    val missed: Int? = null,
    val dockMs: Long? = null,
    val doorContacts: Int? = null,
    val doorCleared: Boolean? = null,
    val lateralRmsCm: Double? = null
)

internal data class MovementEvent(
    val ms: Long,
    val event: String,
    val playedMode: Int,
    val strength: Int,
    val readings: List<MovementReading>
)

/** Immutable snapshot. Hosts can write it on a worker after the user chooses a file. */
class MovementSnapshot internal constructor(private val scenario: String, private val events: List<MovementEvent>) {
    val eventCount get() = events.size

    fun writeCsv(out: Appendable) {
        out.appendLine("scenario,event_index,elapsed_ms,event,played_mode,played_strength_pct,lane,lane_strength_pct," +
            "stick_x,stick_y,world_x,world_y_or_z,steering_update_ns,gates_passed,gates_missed,dock_ms,door_contacts,door_cleared,lateral_rms_cm")
        events.forEachIndexed { index, event ->
            event.readings.forEachIndexed { lane, r ->
                out.appendLine(listOf(scenario, index, event.ms, event.event, names[event.playedMode],
                    event.strength, names[lane], if (lane == 0) 0 else 100,
                    r.stick.x, r.stick.y, r.x, r.yOrZ, r.steeringNs, r.passed, r.missed, r.dockMs,
                    r.doorContacts, r.doorCleared, r.lateralRmsCm).joinToString(",") { it?.toString().orEmpty() })
            }
        }
    }

    private companion object {
        val names = listOf("raw", "one_euro", "personalized", "motion")
    }
}

/** Bounded, memory-only. No calibration samples, sensor streams, screen positions or touch IDs. */
class MovementLog(private val scenario: String, private val laneCount: Int) {
    private val events = ArrayList<MovementEvent>()
    val hasEvents get() = events.isNotEmpty()

    init { require(laneCount in 2..3) }

    fun record(ms: Long, event: String, playedMode: Int, strength: Int, reading: (Int) -> MovementReading) {
        if (events.size < 16_384) events.add(MovementEvent(ms, event, playedMode, strength, List(laneCount, reading)))
    }

    /** A quiet hold may have no recent events. Include its current endpoint without changing the recording. */
    fun snapshotAt(ms: Long, reading: (Int) -> MovementReading): MovementSnapshot? {
        val last = events.lastOrNull() ?: return null
        return MovementSnapshot(scenario, events +
            MovementEvent(ms, "END", last.playedMode, last.strength, List(laneCount, reading)))
    }
}
