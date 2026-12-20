package dev.steadyplay.lab

import dev.steadyplay.input.*
import kotlin.math.*

data class Evidence(val lateralRms: Double, val wallEntries: Int, val finishMs: Int?,
                    val turnMs: Int?, val overshoot: Float?, val nudgeGain: Float,
                    val taps: Int, val meanKick: Double?, val recoveryMs: Double?, val recovered: Int)

/** Fixed 5 ms scoring clock. No cue, wall position or score ever goes into the filter. */
object PrecisionTrial {
    const val DURATION = 10000L
    fun target(ms: Long) = when {
        ms < 7000 -> Stick(0f,-.68f)
        ms < 8300 -> Stick(.17f,-.68f)
        else -> Stick(.68f,0f)
    }

    fun replay(samples: List<Sample>, taps: List<GripTap>, filter: SteeringFilter): List<Stick> {
        require(samples.first().ms == 0L && samples.first().contact == Contact.DOWN &&
            samples.last().ms == DURATION && samples.last().contact == Contact.UP &&
            samples.zipWithNext().all { (a,b) -> a.ms <= b.ms } && taps.zipWithNext().all { (a,b) -> a.ms <= b.ms })
        filter.reset()
        var i = 0
        var p = 0
        var latest = Stick.ZERO
        return List(2000) { tick ->
            val now = tick * 5L
            while (samples[i].ms <= now) {
                val s = samples[i++]
                if (filter is GripSync) while (p < taps.size && taps[p].ms <= s.ms) filter.pressed(taps[p++])
                latest = filter.apply(s)
            }
            filter.heldAt(now, latest)
        }
    }

    /** Corridor: ±0.16 integrated stick-seconds from centre, goal 3.6 forward stick-seconds. */
    fun score(path: List<Stick>, presses: List<GripTap>): Evidence {
        require(path.size == 2000)
        var x = 0.0
        var y = 0.0
        var squared = 0.0
        var walls = 0
        var outside = false
        var finish: Int? = null
        for (i in 160 until 1400) {
            x += path[i].x * .005
            y -= path[i].y * .005
            squared += x*x
            if (!outside && abs(x) > .16) walls++
            outside = abs(x) > .16
            if (finish == null && y >= 3.6) finish = (i+1)*5
        }
        val turn = (1660..1980).firstOrNull { i -> (i until i+20).all { j ->
            path[j].x >= .425 && abs(path[j].y) < .34
        } }
        val overshoot = turn?.let { max(0f,path.drop(it).maxOf { s -> s.x } - .68f) }
        val nudge = ((1560 until 1650).sumOf { path[it].x.toDouble() } -
            (1300 until 1390).sumOf { path[it].x.toDouble() }) / 90 / .17
        val kicks = mutableListOf<Float>()
        val recoveries = mutableListOf<Int>()
        for ((index, tap) in presses.withIndex()) {
            if (tap.ms !in 2000..6400 || (index > 0 && tap.ms-presses[index-1].ms < 200)) continue
            val start = ((tap.ms+4)/5).toInt()
            val end = minOf(start+100, ((presses.getOrNull(index+1)?.ms ?: 7000)/5).toInt())
            if (end-start < 30) continue
            val before = path[start-1]
            fun miss(i: Int) = hypot(path[i].x-before.x,path[i].y-before.y)
            val peak = (start until start+30).maxBy(::miss)
            kicks += miss(peak)
            val back = (peak..end-10).firstOrNull { i -> (i until i+10).all { miss(it) < .015 } }
            if (back != null) recoveries += (back-peak)*5
        }
        return Evidence(sqrt(squared/1240),walls,finish,turn?.let { (it-1660)*5 },overshoot,nudge.toFloat(),
            kicks.size,kicks.takeIf { it.isNotEmpty() }?.average(), recoveries.takeIf { it.isNotEmpty() }?.average(),recoveries.size)
    }
}
