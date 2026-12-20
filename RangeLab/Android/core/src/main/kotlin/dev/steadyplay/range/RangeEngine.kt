package dev.steadyplay.range

import dev.steadyplay.course.Trace
import dev.steadyplay.filter.*
import dev.steadyplay.input.*
import dev.steadyplay.performance.MovementLog
import dev.steadyplay.performance.MovementSnapshot
import dev.steadyplay.sdk.UnityBridge
import java.util.concurrent.CompletableFuture
import kotlin.math.abs

/**
 * JNI façade owned by Range Lab. All public calls are serialized on the Unity game thread.
 * Only the asynchronous fit and signal analysis see immutable snapshots of local measurements.
 */
class RangeEngine(initialProfile: Profile? = null, private val rotation: Int = 1) {
    private var requested = 0
    private var requestedStrength = 0
    private var applied = 0
    private var strength = 0
    private var profile = initialProfile?.let { LocalProfile.from(it, rotation) }
    private var cal: Calibration? = null
    private var fitTask: CompletableFuture<FitResult>? = null
    private var status = 0
    private var note = ""
    private var lastClock = 0L
    private var moveX = 0f
    private var moveY = 0f
    private val owners = arrayOfNulls<Int>(3)
    private var live = RangeLane(0, 0, null)
    private var comparison = comparisonLanes()
    private var movement = MovementLog("range_lab", comparison.size)
    private val events = ArrayList<DriveEvent>()
    private var moved = false
    private var frozen = false
    private var elapsed = 0L
    private var running = false
    private var playback: RangeReplay? = null
    private var playbackClock: Long? = null

    init {
        if (profile != null) configure(2, 75)
    }

    private fun comparisonLanes() = List(if (profile == null) 2 else 3) { RangeLane(it, 100, profile, measure = true) }

    private fun resetComparison() {
        comparison = comparisonLanes()
        movement = MovementLog("range_lab", comparison.size)
    }

    /** Strength is a percentage. Missing calibration falls back to Standard, 0% to Raw. */
    fun configure(mode: Int, strength: Int): Int {
        requested = if (mode in 0..2) mode else 0
        requestedStrength = strength.coerceIn(0, 100)
        val next = when {
            requestedStrength == 0 -> 0
            requested == 2 && profile == null -> 1
            else -> requested
        }
        val nextStrength = if (next == 0) 0 else requestedStrength
        if (next != applied || nextStrength != this.strength) {
            applied = next
            this.strength = nextStrength
            live.configure(applied, nextStrength, profile)
            if (movement.hasEvents && !frozen) recordMovement("CONFIG")
        }
        return applied
    }

    /** Independent owners, never reassigned across regions while a gesture is in flight. */
    fun input(id: Int, kind: Int, phase: Int, ms: Long, x: Float, y: Float) {
        if (playback != null || frozen || fitTask != null || kind !in MOVE..FIRE || phase !in DOWN..CANCEL) return
        if (cal != null && kind != MOVE) return
        if (phase < UP && (!x.isFinite() || !y.isFinite())) return
        if (phase == DOWN) {
            if (owners[kind] != null || id in owners) return
        } else if (owners[kind] != id) return

        // Android batches can reach us after their frame. Clamp into the game clock in
        // delivery order, including DOWN, so a late contact never loses its owner.
        advance(ms)
        if (frozen || fitTask != null) return
        owners[kind] = if (phase < UP) id else null
        val px = if (phase < UP) x.coerceIn(-8f, 8f) else 0f
        val py = if (phase < UP) y.coerceIn(-8f, 8f) else 0f
        if (kind == MOVE) {
            moveX = px
            moveY = py
        }
        val attempt = cal
        if (attempt != null) {
            val contact = when (phase) {
                DOWN -> Contact.DOWN
                DRAG -> Contact.MOVE
                UP -> Contact.UP
                else -> Contact.CANCEL
            }
            attempt.record(lastClock, Stick.normalized(px, -py), contact)
            return
        }
        if (phase == DOWN && status >= 3) status = 0
        running = true
        if (kind == MOVE) moved = true
        record(DriveEvent(elapsed, id, kind, phase, px, py))
        if (events.size >= MAX_EVENTS - 3) freeze()
    }

    private fun record(e: DriveEvent) {
        events.add(e)
        live.event(e)
        if (e.kind == MOVE || e.kind == LOOK) comparison.forEach { it.event(e) }
        if (e.kind == MOVE) recordMovement(moveEvents[e.phase], e.phase == DRAG)
    }

    private fun recordMovement(event: String, timing: Boolean = false) =
        movement.record(elapsed, event, applied, strength) { comparison[it].movement(timing) }

    fun movementSnapshot(): MovementSnapshot? =
        movement.snapshotAt(elapsed) { comparison[it].movement() }

    private fun advance(ms: Long) {
        val now = maxOf(lastClock, ms)
        val dt = now - lastClock
        lastClock = now
        if (!running || frozen || playback != null) return
        elapsed += minOf(dt, LIMIT_MS - elapsed)
        live.advance(elapsed)
        comparison.forEach { it.advance(elapsed) }
        if (elapsed >= LIMIT_MS) freeze()
    }

    private fun freeze() {
        cancel()
        frozen = true
    }

    /** Clear contacts and stop the drive clock while a menu is open or the app is hidden. */
    fun cancel() {
        for (kind in owners.indices) {
            val id = owners[kind] ?: continue
            owners[kind] = null
            val attempt = cal
            if (attempt != null) {
                if (kind == MOVE) attempt.record(lastClock, Stick.ZERO, Contact.CANCEL)
            } else {
                record(DriveEvent(elapsed, id, kind, CANCEL, 0f, 0f))
            }
        }
        moveX = 0f
        moveY = 0f
        live.pulse = false
        running = false
        stopReplay()
    }

    fun disconnect() {
        cancel()
        configure(0, 0)
    }

    fun reset() {
        cancel()
        fitTask?.cancel(true)
        fitTask = null
        cal = null
        status = 0
        note = ""
        live = RangeLane(applied, strength, profile)
        resetComparison()
        events.clear()
        elapsed = 0L
        frozen = false
        moved = false
    }

    fun calibrate() {
        reset()
        cal = Calibration()
        status = 1
    }

    fun cue(): String {
        val c = cal ?: return note
        return Calibration.cueAt(c.progress(lastClock)).prompt
    }

    private fun updateCalibration() {
        val attempt = cal
        if (attempt != null && attempt.progress(lastClock) >= Calibration.TOTAL_MS) {
            cancel()
            cal = null
            if (!attempt.hasCoverage()) {
                status = 4
                note = "Follow all six cues and try again."
            } else {
                val snapshot = attempt.samples.toList()
                fitTask = CompletableFuture.supplyAsync { fit(snapshot) }
                status = 2
                note = "Fitting on this device..."
            }
        }
        val task = fitTask ?: return
        if (!task.isDone) return
        fitTask = null
        val result = runCatching { task.join() }.getOrNull()
        if (result is FitResult.Success) {
            val record = LocalProfile.from(result.profile, rotation)
            if (record != null) {
                profile = record
                resetComparison()
                configure(requested, requestedStrength)
                live.configure(applied, strength, profile)
                status = 3
                note = "Personalized ready"
                return
            }
        }
        status = 4
        note = (result as? FitResult.Retry)?.reason ?: "Calibration failed. Please retry."
    }

    /** Compare all available lanes. The parameter selects the camera to follow. */
    fun replay(mode: Int): Boolean {
        if (mode !in 0..2 || (mode == 2 && profile == null) || !moved || elapsed < STEP_MS) return false
        cancel()
        playback = RangeReplay(events.toList(), elapsed, mode, profile)
        return true
    }

    fun stopReplay() {
        playback = null
        playbackClock = null
    }

    fun report(): String = playback?.report() ?: "Record a drive first."

    fun tick(ms: Long): FloatArray {
        advance(ms)
        updateCalibration()
        val replay = playback
        if (replay != null) {
            if (playbackClock == null) playbackClock = lastClock
            replay.advance(lastClock - checkNotNull(playbackClock))
        }
        val lane = if (replay == null) live else replay.lanes[replay.selected]
        val out = FloatArray(30)
        out[0] = lane.x
        out[1] = lane.z
        out[2] = lane.yaw
        out[3] = lane.pitch
        val v = lane.value()
        out[4] = if (cal == null) v[0] else moveX
        out[5] = if (cal == null) v[1] else moveY
        // Replays visualize steering only and must never fire a shot.
        if (replay == null) {
            if (lane.firing) out[6] = 1f
            if (lane.pulse) out[7] = 1f
            live.pulse = false
        }
        out[8] = (replay?.position ?: elapsed) / 1000f
        out[9] = lane.contacts.toFloat()
        cal?.let {
            val at = it.progress(lastClock)
            val target = Calibration.cueAt(at).target(at % Calibration.PHASE_MS)
            out[10] = at / Calibration.TOTAL_MS.toFloat()
            out[11] = target.x
            out[12] = -target.y
        }
        out[13] = (replay?.selected ?: -1).toFloat()
        out[15] = status.toFloat()
        if (profile != null) out[16] = 1f
        out[17] = applied.toFloat()
        out[18] = strength.toFloat()
        if (moved && elapsed >= STEP_MS) out[19] = 1f
        if (replay != null) {
            out[14] = replay.position / replay.duration.toFloat()
            if (replay.complete) out[20] = 1f
        }
        val references = replay?.lanes ?: comparison
        for ((i, r) in references.withIndex()) {
            out[21 + 2 * i] = r.x
            out[22 + 2 * i] = r.z
        }
        if (frozen) out[27] = 1f
        out[28] = references.size.toFloat()
        if (movement.hasEvents) out[29] = 1f
        return out
    }

    /** In-process parity smoke on Android. The private test bridge cannot affect the player. */
    fun selfCheck(): Boolean = runCatching {
        val trace = Trace.tutorial()
        val model = Profile(FitQuality(100, 100, .01, .68), List(5) { 0.0 },
            List(5) { 1.0 }, listOf(2.0, 0.0, .1, -.05, .01), -1.0)
        val profile = checkNotNull(LocalProfile.from(model, 1))
        val references = listOf(Raw(), OneEuro(), newLiveFilter(model))
        for ((mode, direct) in references.withIndex()) {
            val bridge = UnityBridge()
            if (mode == 2) check(bridge.useProfile(profile.encoded, "LEFT", 1))
            for (s in trace.samples) {
                val p = s.stick
                when (s.contact) {
                    Contact.DOWN -> bridge.begin(1, s.ms, p.x, -p.y, if (mode == 0) 0f else 1f)
                    Contact.MOVE -> bridge.move(1, s.ms, p.x, -p.y)
                    Contact.UP -> bridge.end(1, s.ms)
                    Contact.CANCEL -> bridge.cancel()
                }
                val a = bridge.read(s.ms)
                val b = direct.apply(s)
                check(abs(a[0] - b.x) < 1e-6f && abs(a[1] + b.y) < 1e-6f)
            }
        }
        true
    }.getOrDefault(false)

    private companion object {
        val moveEvents = listOf("DOWN", "MOVE", "UP", "CANCEL")
    }
}
