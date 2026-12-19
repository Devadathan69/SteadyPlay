package dev.steadyplay.course

import dev.steadyplay.input.*
import kotlin.math.PI
import kotlin.math.sin

const val RUN_LIMIT_MS = 30_000L

data class Trace(
    val samples: List<Sample>,
    val durationMs: Long,
    val simulated: Boolean = false,
    val layout: CourseLayout = CourseLayout.SWITCHBACK,
    val isTutorial: Boolean = false
) {
    init {
        require(!isTutorial || simulated) { "Only a scripted tutorial has known steering cues" }
        require(durationMs in 0..RUN_LIMIT_MS)
        var previous = 0L
        for (sample in samples) {
            require(sample.ms in previous..durationMs)
            previous = sample.ms
        }
    }

    companion object {
        /** Tutorial input only. No fitted profile, comparison claim or hand data. */
        fun tutorial(layout: CourseLayout = CourseLayout.SWITCHBACK): Trace {
            if (layout == CourseLayout.PRECISION) return precisionTutorial()
            val samples = mutableListOf<Sample>()
            for (ms in 0L..8200L step 10L) {
                val t = ms / 1000.0
                val lateral = (.18 * sin(2 * PI * 5.3 * t) + .06 * sin(2 * PI * 2.3 * t)).toFloat()
                val stick = if (ms < 2750) Stick(lateral, -.91f) else Stick(.91f, lateral)
                samples.add(Sample(ms, stick, if (ms == 0L) Contact.DOWN else Contact.MOVE))
            }
            samples.add(Sample(8210, Stick.ZERO, Contact.UP))
            return Trace(samples, 8210L, simulated = true, layout = layout, isTutorial = true)
        }

        /** Fixed, open-loop commands. All lanes receive the exact same perturbations.
         * Nothing observes the rover or a filter's output when generating this trace. */
        private fun precisionTutorial(): Trace {
            val layout = CourseLayout.PRECISION
            val samples = ArrayList<Sample>(901)
            var start = 0L
            var x = Course.START_X
            var y = Course.START_Y
            fun leg(end: Long, toX: Float, toY: Float) {
                val range = Course.SPEED * (end - start) / 1000f
                val dx = (toX - x) / range
                val dy = (toY - y) / range
                for (ms in start until end step 10L) {
                    val t = ms / 1000.0
                    val jitter = (.12 * sin(2 * PI * 5.0 * t) + .05 * sin(2 * PI * 2.5 * t)).toFloat()
                    val stick = if (dx == 0f) Stick(jitter, dy) else Stick(dx, dy + jitter)
                    samples.add(Sample(ms, stick, if (ms == 0L) Contact.DOWN else Contact.MOVE))
                }
                x = toX
                y = toY
                start = end
            }
            leg(3000L, Course.START_X, Course.TURN_Y)
            leg(4200L, layout.gates[2].x, layout.gates[2].y)
            leg(6000L, layout.gates[3].x, layout.gates[3].y)
            leg(7800L, layout.gates[4].x, layout.gates[4].y)
            leg(9000L, Course.GOAL_X, Course.TURN_Y)
            samples.add(Sample(start, Stick.ZERO, Contact.UP))
            return Trace(samples, start, simulated = true, layout = layout, isTutorial = true)
        }
    }
}

/** A lane consumes samples, never frames. Preview ticks must not commit beyond batched touches. */
class Lane(private val filter: SteeringFilter, val layout: CourseLayout = CourseLayout.SWITCHBACK) {
    private val state = Course(layout)
    val display = Course(layout)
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
    init {
        require(lanes.all { it.layout == trace.layout }) { "Replay must use the recorded course" }
    }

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
        return Trace(events.toList(), last?.ms ?: 0L, layout = lane.layout)
    }

    fun snapshot(now: Long) = Trace(events.toList(), if (closed) last?.ms ?: 0L else elapsed(now),
        layout = lane.layout)
}
