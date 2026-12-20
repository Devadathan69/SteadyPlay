package dev.steadyplay.lab

import dev.steadyplay.filter.*
import dev.steadyplay.input.*
import kotlin.math.hypot
import kotlin.math.sqrt

/** Factories, never shared mutable filter histories. Motion coefficients belong to this grip only. */
class Response(val name: String, val strength: Float, val motion: Boolean = false,
               val create: () -> SteeringFilter) {
    companion object {
        val raw = Response("Raw", 0f) { Raw() }
        val standard = Response("Standard", 1f) { OneEuro() }
        fun personal(profile: Profile, amount: Float = 1f, model: MotionProfile? = null) =
            Response(if (model == null) "Personal" else "Motion", amount, model != null) {
                val touch = newLiveFilter(profile)
                Blend(if (model == null) touch else withMotion(touch, model), amount)
            }
    }
}

data class ValidationScore(val response: Response, val spread: Double, val worstDelayMs: Long?,
                           val trackingRms: Double, val wins: Int)
data class Recommendation(val selected: ValidationScore, val scores: List<ValidationScore>) {
    val reduction get() = if (scores.first().spread < 1e-6) 0.0 else 1 - selected.spread / scores.first().spread
}

/** A second recording, never passed to fit(). Repeat the hold/nudge/turn three times. */
object AutoTune {
    const val BLOCK = 3200L
    const val DURATION = BLOCK * 3
    fun target(ms: Long) = when (ms % BLOCK) {
        in 0 until 1600 -> Stick(0f, -.68f)
        in 1600 until 2400 -> Stick(.17f, -.68f)
        else -> Stick(.68f, 0f)
    }

    private data class Trial(val spread: Double, val tracking: Double, val nudge: Long?, val turn: Long?)

    // Score on a fixed grid so batching, a silent hold and a fast digitizer carry equal weight.
    private fun replay(trace: List<Sample>, response: Response): List<Trial>? {
        val filter = response.create()
        var next = 0
        var latest = Stick.ZERO
        return (0..2).map { block ->
            var sx = 0.0
            var sy = 0.0
            var squares = 0.0
            var n = 0
            var error = 0.0
            var moving = 0
            var nudge: Long? = null
            var turn: Long? = null
            var consecutive = 0
            for (phase in 0 until BLOCK step 5L) {
                val ms = block * BLOCK + phase
                while (next < trace.size && trace[next].ms <= ms) latest = filter.apply(trace[next++])
                if (phase < 600) continue
                val s = filter.heldAt(ms, latest)
                val goal = target(ms)
                val miss = hypot(s.x - goal.x, s.y - goal.y).toDouble()
                if (phase < 1600) {
                    if (miss > .25) return null
                    sx += s.x
                    sy += s.y
                    squares += s.x.toDouble() * s.x + s.y.toDouble() * s.y
                    n++
                } else {
                    error += miss * miss
                    moving++
                    if (phase == 2400L) consecutive = 0
                    consecutive = if (miss < (if (phase < 2400) .085 else .20)) consecutive + 1 else 0
                    if (consecutive >= 10) {
                        if (phase < 2400 && nudge == null) nudge = phase - 45
                        if (phase >= 2400 && turn == null) turn = phase - 45
                    }
                }
            }
            Trial(sqrt(maxOf(0.0, (squares - (sx * sx + sy * sy) / n) / n)),
                sqrt(error / moving), nudge, turn)
        }
    }

    /** Null means insufficient validation; never overwrite a working setting on a retry. */
    fun evaluate(trace: List<Sample>, profile: Profile?, motion: MotionProfile? = null): Recommendation? {
        if (trace.firstOrNull()?.contact != Contact.DOWN || trace.first().ms != 0L ||
            trace.last().ms != DURATION || trace.last().contact != Contact.UP ||
            trace.zipWithNext().any { (a,b) -> a.ms > b.ms } ||
            trace.subList(1, trace.lastIndex).any { it.contact != Contact.MOVE }) return null
        val raw = replay(trace, Response.raw) ?: return null
        if (raw.any { it.nudge == null || it.turn == null }) return null
        val choices = mutableListOf(Response.raw, Response.standard,
            Response("Quick", 1f) { OneEuro(1.6f, 3f) })
        if (profile != null) for (strength in listOf(.25f, .5f, .75f, 1f)) {
            choices += Response.personal(profile, strength)
            if (motion != null) choices += Response.personal(profile, strength, motion)
        }
        val scores = mutableListOf<ValidationScore>()
        var best: ValidationScore? = null
        for (choice in choices) {
            val trials = if (choice === Response.raw) raw else replay(trace, choice) ?: continue
            val delay = if (trials.any { it.nudge == null || it.turn == null }) null else
                trials.indices.maxOf { i -> maxOf(trials[i].nudge!! - raw[i].nudge!!, trials[i].turn!! - raw[i].turn!!) }
            val score = ValidationScore(choice, trials.map { it.spread }.average(), delay,
                trials.map { it.tracking }.average(), trials.indices.count { trials[it].spread < raw[it].spread * .95 })
            scores += score
            val base = scores.first()
            if (best == null) best = base
            // Require visible absolute benefit, repeated wins and bounded added delay on BOTH tasks.
            if (delay == null || delay > 35 || score.wins < 2 || score.trackingRms > base.trackingRms + .012 ||
                base.spread - score.spread < .002 || score.spread > base.spread * .90 ||
                trials.indices.any { trials[it].spread > raw[it].spread + .002 }) continue
            if (choice.motion) {
                val touch = scores.find { it.response.name == "Personal" && it.response.strength == choice.strength }
                if (touch == null || score.spread >= touch.spread * .98) continue
            }
            if (score.spread < best.spread * .98) best = score
        }
        return Recommendation(best!!, scores)
    }
}
