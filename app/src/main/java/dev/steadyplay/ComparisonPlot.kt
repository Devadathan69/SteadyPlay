package dev.steadyplay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import dev.steadyplay.course.Course
import dev.steadyplay.course.RUN_LIMIT_MS
import dev.steadyplay.input.Stick
import java.util.Locale

/**
 * Show a rolling X trace during playback and the entire X/Y history when it ends.
 * This is a visual sample of frames. Scores and times come from the fixed-step course.
 */
class ComparisonPlot(context: Context) : View(context) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rawPath = Path()
    private val referencePath = Path()
    private val capacity = (RUN_LIMIT_MS / 4).toInt() + 1
    private val ms = LongArray(capacity)
    private val rawX = FloatArray(capacity)
    private val rawY = FloatArray(capacity)
    private val refX = FloatArray(capacity)
    private val refY = FloatArray(capacity)
    private var count = 0
    private var rawLabel = ""
    private var refLabel = ""
    private var endLabel = ""
    private val dp = resources.displayMetrics.density
    var overview = false
        private set

    fun clear() {
        count = 0
        overview = false
        contentDescription = "Horizontal input during the last two seconds"
        invalidate()
    }

    fun append(time: Long, a: Stick, b: Stick) {
        // Keep one frame per 4 ms bucket. This bounds memory even on very fast displays.
        if (count == 0 || time / 4 != ms[count - 1] / 4) count++
        val index = count - 1
        ms[index] = time
        rawX[index] = a.x
        refX[index] = b.x
        rawY[index] = a.y
        refY[index] = b.y
        invalidate()
    }

    fun showResult(raw: Course, ref: Course) {
        fun finish(c: Course) = if (c.finished) String.format(Locale.US, "%.3f s", c.elapsedMs / 1000.0) else "DNF"
        rawLabel = "Raw  " + finish(raw)
        refLabel = "One Euro  " + finish(ref)
        endLabel = String.format(Locale.US, "%.2f s", ms[count - 1] / 1000.0)
        contentDescription = "Course times. $rawLabel. $refLabel. Full horizontal and vertical steering history."
        overview = true
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        if (count == 0 || width == 0 || height == 0) return
        val h = height.toFloat()
        val w = width.toFloat()
        val end = ms[count - 1]
        if (!overview) {
            trace(c, rawX, refX, 0f, h, 0f, w, end - 2000, 2000L)
            return
        }
        val size = minOf(13f * dp, w / 25f, h / 12f)
        ink.style = Paint.Style.FILL
        ink.textSize = size
        ink.color = Palette.GOLD
        c.drawText(rawLabel, 0f, size, ink)
        ink.color = Palette.LIME
        c.drawText(refLabel, w - ink.measureText(refLabel), size, ink)
        ink.color = Palette.MUTED
        c.drawText("X", 0f, h * .305f + size * .33f, ink)
        c.drawText("Y", 0f, h * .70f + size * .33f, ink)
        val left = size * 1.35f
        c.drawText("0 s", left, h - size * .28f, ink)
        c.drawText(endLabel, w - ink.measureText(endLabel), h - size * .28f, ink)
        val span = end.coerceAtLeast(1L)
        trace(c, rawX, refX, h * .14f, h * .47f, left, w, 0, span)
        trace(c, rawY, refY, h * .535f, h * .865f, left, w, 0, span)
    }

    private fun trace(c: Canvas, raw: FloatArray, ref: FloatArray,
                      top: Float, bottom: Float, left: Float, right: Float, from: Long, span: Long) {
        val mid = (top + bottom) * .5f
        val half = (bottom - top) * .45f
        ink.style = Paint.Style.STROKE
        ink.strokeWidth = dp
        ink.color = 0xFF36535A.toInt()
        c.drawLine(left, mid, right, mid, ink)
        if (overview) {
            ink.color = 0xFF223C43.toInt()
            for (i in 0..4) {
                val t = left + (right - left) * i / 4f
                c.drawLine(t, top, t, bottom, ink)
            }
        }
        rawPath.rewind()
        referencePath.rewind()
        var index = count - 1
        while (index > 0 && ms[index - 1] >= from) index--
        for (i in index until count) {
            val x = left + (right - left) * (ms[i] - from) / span
            val a = mid - raw[i] * half
            val b = mid - ref[i] * half
            if (i == index) {
                rawPath.moveTo(x, a)
                referencePath.moveTo(x, b)
            } else {
                rawPath.lineTo(x, a)
                referencePath.lineTo(x, b)
            }
        }
        ink.strokeWidth = dp * 2.1f
        ink.color = Palette.GOLD
        c.drawPath(rawPath, ink)
        ink.strokeWidth = dp * 1.1f
        ink.color = Palette.LIME
        c.drawPath(referencePath, ink)
    }
}
