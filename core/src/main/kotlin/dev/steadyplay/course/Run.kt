package dev.steadyplay.course

import dev.steadyplay.input.*
import kotlin.math.PI
import kotlin.math.sin

const val RUN_LIMIT_MS = 30_000L

data class Trace(val samples: List<Sample>, val durationMs: Long, val simulated: Boolean = false) {
    init {
        require(durationMs in 0..RUN_LIMIT_MS)
        var previous = 0L
        for (sample in samples) {
            require(sample.ms in previous..durationMs)
            previous = sample.ms
        }
    }

    companion object {
        /** Tutorial input only. No fitted profile, comparison claim or hand data. */
        fun tutorial(): Trace {
            val samples = mutableListOf<Sample>()
            for (ms in 0L..8200L step 10L) {
                val t = ms / 1000.0
                val lateral = (.18 * sin(2 * PI * 5.3 * t) + .06 * sin(2 * PI * 2.3 * t)).toFloat()
                val stick = if (ms < 2750) Stick(lateral, -.91f) else Stick(.91f, lateral)
                samples.add(Sample(ms, stick, if (ms == 0L) Contact.DOWN else Contact.MOVE))
            }
            samples.add(Sample(8210, Stick.ZERO, Contact.UP))
            return Trace(samples, 8210L, simulated = true)
        }
    }
}

/** A lane consumes samples, never frames. Preview ticks must not commit beyond batched touches. */
class Lane(private val filter: SteeringFilter) {
    private val state = Course()
    val display = Course()
    private var latest = Stick.ZERO
    var stick = Stick.ZERO
        private set
    private var committedMs = 0L

    init { filter.reset() }

    fun accept(sample: Sample) {
        require(sample.ms in committedMs..RUN_LIMIT_MS)
        integrate(state, sample.ms)
        committedMs = sample.ms
        if (sample.contact == Contact.DOWN || sample.released) filter.reset()
        latest = if (sample.released) Stick.ZERO else filter.apply(sample)
        stick = latest
    }

    // Apply the quiet-contact response on the physics clock. Once the output
    // settles it remains constant. No extra samples enter the trace.
    private fun integrate(course: Course, stop: Long) {
        var t = committedMs
        while (t < stop && t < committedMs + 770 && !course.finished) {
            val value = filter.heldAt(t, latest)
            t = minOf(stop, t - t % Course.STEP_MS + Course.STEP_MS)
            course.advanceTo(t, value.x, value.y)
        }
        if (t < stop && !course.finished) {
            val settled = filter.heldAt(t, latest)
            course.advanceTo(stop, settled.x, settled.y)
        }
    }

    fun preview(ms: Long): Course {
        state.copyInto(display)
        val stop = ms.coerceIn(committedMs, RUN_LIMIT_MS)
        integrate(display, stop)
        stick = filter.heldAt(stop, latest)
        return display
    }
}

/** Feed every lane in identical order, including multiple samples with the same time. */
class Replay(val trace: Trace, val lanes: List<Lane>) {
    private var index = 0
    var positionMs = 0L
        private set
    val ended get() = positionMs == trace.durationMs

    fun seekForward(ms: Long) {
        require(ms >= positionMs)
        positionMs = minOf(ms, trace.durationMs)
        while (index < trace.samples.size && trace.samples[index].ms <= positionMs) {
            val sample = trace.samples[index++]
            for (lane in lanes) lane.accept(sample)
        }
        for (lane in lanes) lane.preview(positionMs)
    }
}

/** Single in-memory recording, capped by time and sample count. */
class Drive(val lane: Lane) {
    private val events = ArrayList<Sample>()
    private var start: Long? = null
    val started get() = start != null
    val last get() = events.lastOrNull()
    var closed = false
        private set
    val full get() = events.size >= 16384
    fun elapsed(now: Long) = start?.let { (now - it).coerceIn(last?.ms ?: 0L, RUN_LIMIT_MS) } ?: 0L

    fun record(uptime: Long, stick: Stick, contact: Contact, motion: Motion? = null) {
        if (closed || (contact == Contact.MOVE && last?.released == true)) return
        if (!started) {
            if (contact != Contact.DOWN) return
            start = uptime
        }
        val sample = if (events.size == 16383) {
            closed = true
            Sample(elapsed(uptime), Stick.ZERO, Contact.CANCEL)
        } else Sample(elapsed(uptime), stick, contact, motion)
        lane.accept(sample)
        events.add(sample)
    }

    fun finish(now: Long): Trace {
        if (!closed) record(now, Stick.ZERO, Contact.CANCEL)
        closed = true
        return Trace(events.toList(), last?.ms ?: 0L)
    }

    fun snapshot(now: Long) = Trace(events.toList(), if (closed) last?.ms ?: 0L else elapsed(now))
}
