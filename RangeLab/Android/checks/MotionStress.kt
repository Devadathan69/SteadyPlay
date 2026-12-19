package dev.steadyplay.benchmark

import dev.steadyplay.input.Motion
import dev.steadyplay.input.Sample
import java.io.File

/** Negative control only. Unrelated sensor data cannot establish a fusion benefit. */
internal class MotionStress(file: File) {
    private data class Reading(val ms: Long, val motion: Motion)
    private val readings = file.useLines { lines ->
        lines.drop(1).map { line ->
            val a = line.split(',')
            require(a.size == 8)
            Reading(a[0].toLong(), Motion(a[7].toFloat(), a[1].toFloat(), a[2].toFloat(), a[3].toFloat(),
                a[4].toFloat(), a[5].toFloat(), a[6].toFloat()))
        }.toList()
    }

    init {
        require(readings.isNotEmpty() && readings.zipWithNext().all { (a,b) -> b.ms >= a.ms })
    }

    fun pair(samples: List<Sample>, startMs: Long): List<Sample> {
        var index = -1
        return samples.map { sample ->
            val t = sample.ms + startMs
            while (index + 1 < readings.size && readings[index + 1].ms <= t) index++
            if (index == -1 || sample.released) return@map sample.copy(motion = null)
            val r = readings[index]
            val age = r.motion.elapsedSinceSampleMs + (t - r.ms)
            sample.copy(motion = if (age in 0f..30f) r.motion.copy(elapsedSinceSampleMs = age) else null)
        }
    }
}
