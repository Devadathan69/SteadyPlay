package dev.steadyplay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import dev.steadyplay.input.Stick

/**
 * Display-only history of the two steering commands. Keep a fixed time horizon
 * and a fixed scale, showing horizontal input on the same scale.
 * No statistic is derived from these frame samples.
 */
class ComparisonPlot(context: Context) : View(context) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rawPath = Path()
    private val referencePath = Path()
    private val raw = FloatArray(512)
    private val reference = FloatArray(raw.size)
    private val ms = LongArray(raw.size)
    private var count = 0

    fun clear() {
        count = 0
        invalidate()
    }

    fun append(time: Long, a: Stick, b: Stick) {
        val slot = count++ % raw.size
        ms[slot] = time
        raw[slot] = a.x
        reference[slot] = b.x
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        if (count == 0) return
        val end = ms[(count - 1) % ms.size]
        val half = height / 2f
        val left = maxOf(0, count - raw.size)
        ink.style = Paint.Style.STROKE
        ink.strokeWidth = 1.2f * resources.displayMetrics.density
        ink.color = 0xFF36535A.toInt()
        c.drawLine(0f, half, width.toFloat(), half, ink)
        rawPath.rewind()
        referencePath.rewind()
        var first = true
        for (i in left until count) {
            val k = i % raw.size
            val ago = end - ms[k]
            if (ago > 2000L) continue
            val x = width * (1f - ago / 2000f)
            val a = half - raw[k] * half * .9f
            val b = half - reference[k] * half * .9f
            if (first) {
                rawPath.moveTo(x, a)
                referencePath.moveTo(x, b)
                first = false
            } else {
                rawPath.lineTo(x, a)
                referencePath.lineTo(x, b)
            }
        }
        ink.color = Palette.GOLD
        c.drawPath(rawPath, ink)
        ink.color = Palette.LIME
        c.drawPath(referencePath, ink)
    }
}
