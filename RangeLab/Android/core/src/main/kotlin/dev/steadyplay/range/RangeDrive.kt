package dev.steadyplay.range

import dev.steadyplay.course.Course
import dev.steadyplay.course.ReplayInsights
import dev.steadyplay.course.Trace
import dev.steadyplay.filter.*
import dev.steadyplay.input.*
import dev.steadyplay.performance.MovementReading
import dev.steadyplay.sdk.UnityBridge
import java.util.Base64
import java.util.Locale
import java.util.concurrent.CompletableFuture
import kotlin.math.*

internal const val STEP_MS = 5L
internal const val LIMIT_MS = 30_000L
internal const val MAX_EVENTS = 16384
internal const val MOVE = 0
internal const val LOOK = 1
internal const val FIRE = 2
internal const val DOWN = 0
internal const val DRAG = 1
internal const val UP = 2
internal const val CANCEL = 3

/** Memory-only. Gameplay and calibration use exactly the same left stick, locked to landscape. */
internal class LocalProfile private constructor(val model: Profile, val rotation: Int, val encoded: String) {
    companion object {
        fun from(model: Profile, rotation: Int): LocalProfile? {
            val bytes = ProfileCodec.encode(StoredProfile(model, Grip.LEFT, rotation)) ?: return null
            return LocalProfile(model, rotation, Base64.getEncoder().encodeToString(bytes))
        }
    }
}

internal data class DriveEvent(val time: Long, val id: Int, val kind: Int, val phase: Int,
                               val x: Float, val y: Float)

/** All three replays start at (0,0) looking along +Z. No world feedback enters filtering. */
internal class RangeLane(mode: Int, level: Int, profile: LocalProfile?, private val measure: Boolean = false) {
    private val bridge = UnityBridge()
    private var strength = 0f
    private var activeMove: Int? = null
    private var rawX = 0f
    private var rawY = 0f
    private var lastLookX = 0f
    private var lastLookY = 0f
    private var time = 0L
    private var step = 0L
    private var updateNs: Long? = null

    var x = 0f
        private set
    var z = 0f
        private set
    var yaw = 0f
        private set
    var pitch = 0f
        private set
    var contacts = 0
        private set
    var cleared = false
        private set
    var reachedBend = false
        private set
    var firing = false
        private set
    var pulse = false
    private var touching = false
    private var integrated = 0.0
    private var walkMs = 0L
    val drift get() = if (walkMs == 0L) null else sqrt(integrated / walkMs)

    init { configure(mode, level, profile) }

    // Re-seed a strength/mode transition using only the current raw position. No stale low-pass tail.
    fun configure(mode: Int, level: Int, profile: LocalProfile?) {
        bridge.clearProfile()
        if (mode == 2) {
            checkNotNull(profile)
            check(bridge.useProfile(profile.encoded, "LEFT", profile.rotation))
        }
        strength = if (mode == 0) 0f else level / 100f
        activeMove?.let { bridge.begin(it, time, rawX, rawY, strength) }
    }

    fun value() = bridge.read(time)

    fun movement(includeTiming: Boolean = false) = MovementReading(bridge.readStick(time), x, z,
        updateNs.takeIf { includeTiming }, doorContacts = contacts, doorCleared = cleared,
        lateralRmsCm = drift?.times(100))

    fun event(e: DriveEvent) {
        advance(e.time)
        when (e.kind) {
            MOVE -> {
                rawX = e.x
                rawY = e.y
                when (e.phase) {
                    DOWN -> {
                        activeMove = e.id
                        bridge.begin(e.id, time, rawX, rawY, strength)
                    }
                    DRAG -> if (measure) {
                        val start = System.nanoTime()
                        bridge.move(e.id, time, rawX, rawY)
                        updateNs = System.nanoTime() - start
                    } else bridge.move(e.id, time, rawX, rawY)
                    else -> {
                        activeMove = null
                        if (e.phase == CANCEL) bridge.cancel() else bridge.end(e.id, time)
                    }
                }
            }
            LOOK -> {
                if (e.phase == DRAG) {
                    yaw = (yaw + (e.x - lastLookX) * 180f) % 360f
                    pitch = (pitch - (e.y - lastLookY) * 135f).coerceIn(-77f, 77f)
                }
                lastLookX = e.x
                lastLookY = e.y
            }
            FIRE -> {
                if (e.phase == DOWN) pulse = true
                if (e.phase == CANCEL) pulse = false
                firing = e.phase < UP
            }
        }
    }

    /** Fixed endpoints. Advance on old input before each new event, including batched frames. */
    fun advance(stop: Long) {
        require(stop >= time)
        while (step + STEP_MS <= stop) {
            step += STEP_MS
            if (activeMove != null) {
                val v = bridge.readStick(step)
                move(v.x, -v.y)
            }
        }
        time = stop
    }

    private fun move(right: Float, forward: Float) {
        val magnitude = hypot(right, forward)
        if (magnitude <= .08f) return
        val bearing = yaw * (PI / 180.0)
        val scale = (magnitude - .08f) / (.92f * magnitude) * 3.2f * STEP_MS / 1000f
        val dx = (right * cos(bearing) + forward * sin(bearing)).toFloat() * scale
        val dz = (forward * cos(bearing) - right * sin(bearing)).toFloat() * scale
        // Radius .25 m, wall depth .4 m, doorway clear half-width .86 m.
        // Separate axes slide along a jamb and cannot tunnel through it.
        val freeX = (x + dx).coerceIn(-2.75f, if (z >= 9.25f) 14.75f else 2.75f)
        val trialX = if (z > 5.55f && z < 6.45f) freeX.coerceIn(-.61f, .61f) else freeX
        val freeZ = (z + dz).coerceIn(if (trialX > 2.75f) 9.25f else -1.75f, 14.75f)
        val trialZ = when {
            abs(trialX) <= .61f -> freeZ
            z <= 5.55f -> min(freeZ, 5.55f)
            else -> max(freeZ, 6.45f)
        }
        val blocked = freeX != trialX || freeZ != trialZ
        if (blocked && !touching) contacts++
        if (blocked) touching = true
        else if (abs(trialZ - 6f) > .48f || abs(trialX) < .58f) touching = false
        x = trialX
        z = trialZ
        if (z >= 6.45f) cleared = true
        if (z >= 9.25f) reachedBend = true
        if (!reachedBend) {
            integrated += x.toDouble() * x * STEP_MS
            walkMs += STEP_MS
        }
    }
}

/** One immutable event stream, no tutorial or calibration traces, no touch injection. */
internal class RangeReplay(private val events: List<DriveEvent>, val duration: Long,
                           val selected: Int, profile: LocalProfile?) {
    val lanes = List(if (profile == null) 2 else 3) { RangeLane(it, 100, profile) }
    private var index = 0
    var position = 0L
        private set
    val complete get() = position >= duration
    private val timers = CompletableFuture.supplyAsync {
        val samples = events.filter { it.kind == MOVE }.map { ev ->
            val contact = when (ev.phase) {
                DOWN -> Contact.DOWN
                DRAG -> Contact.MOVE
                UP -> Contact.UP
                else -> Contact.CANCEL
            }
            Sample(ev.time, Stick.normalized(ev.x, -ev.y), contact)
        }
        val filters = mutableListOf<SteeringFilter>(Raw(), OneEuro())
        profile?.let { filters.add(newLiveFilter(it.model)) }
        // The shared signal estimator only uses Course for rover counters. Never use these
        // dummy counters in the FPS. All contacts and drift come from the RangeLane physics.
        ReplayInsights.analyze(Trace(samples, duration), filters, filters.map { Course() })
    }

    fun advance(now: Long) {
        position = now.coerceIn(position, duration)
        while (index < events.size && events[index].time <= position) {
            val ev = events[index++]
            for (lane in lanes) lane.event(ev)
        }
        for (lane in lanes) lane.advance(position)
    }

    fun report(): String {
        val timing = if (complete && timers.isDone && !timers.isCompletedExceptionally) timers.join() else null
        val rows = lanes.mapIndexed { i, lane ->
            val label = listOf("Raw", "Standard", "Personal")[i]
            val drift = lane.drift?.let { String.format(Locale.US, "%.1f", 100 * it) } ?: "--"
            val stats = timing?.lanes?.get(i)
            val delay = stats?.addedDelayMs?.let { String.format(Locale.US, "%+.1f", it) } ?: "--"
            val passed = if (lane.cleared) "yes" else "no"
            val matched = if (stats == null) "--" else "${stats.matchedTurns}/${timing.turns}"
            String.format(Locale.US, "%-9s %2d / %-3s   %6s   %6s    %s",
                label, lane.contacts, passed, drift, delay, matched)
        }.toMutableList()
        if (lanes.size == 2) rows.add("Personal   Calibrate first")
        return ("Mode     Door/Clear   RMS cm  Turn ms  Matched\n" + rows.joinToString("\n") +
            when {
                !complete -> "\nReplaying recorded movement..."
                timing == null && !timers.isDone -> "\nEstimating turns..."
                else -> "\n100% / Movement lag vs Raw / -- insufficient"
            })
    }
}
