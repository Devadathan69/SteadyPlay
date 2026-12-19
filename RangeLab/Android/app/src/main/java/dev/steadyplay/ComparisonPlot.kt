package dev.steadyplay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import dev.steadyplay.course.Lane
import dev.steadyplay.course.RUN_LIMIT_MS
import java.util.Locale

/**
 * Show a rolling X trace during playback and the entire X/Y history when it ends.
 * This is a visual sample of frames. Scores and times come from the fixed-step course.
 */
class ComparisonPlot(context: Context) : View(context) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val capacity = (RUN_LIMIT_MS / 4).toInt() + 1
    private val ms = LongArray(capacity)
    private val paths = Array(SteeringMode.entries.size) { Path() }
    private val markers = Path()
    private val xValues = Array(paths.size) { FloatArray(capacity) }
    private val yValues = Array(paths.size) { FloatArray(capacity) }
    private var count = 0
    private var laneCount = 0
    private var labels = emptyList<String>()
    private var endLabel = ""
    private val dp = resources.displayMetrics.density
    var overview = false
        private set
    var turnMarkersMs: List<Int> = emptyList()
        set(value) {
            field = value.toList()
            describePlot()
            invalidate()
        }

    fun clear() {
        count = 0
        overview = false
        turnMarkersMs = emptyList()
    }

    fun append(time: Long, lanes: List<Lane>, showFusion: Boolean) {
        // Keep one frame per 4 ms bucket. This bounds memory even on very fast displays.
        if (count == 0 || time / 4 != ms[count - 1] / 4) count++
        val index = count - 1
        ms[index] = time
        laneCount = if (showFusion) lanes.size else minOf(3, lanes.size)
        for (i in lanes.indices) {
            xValues[i][index] = lanes[i].stick.x
            yValues[i][index] = lanes[i].stick.y
        }
        invalidate()
    }

    fun showResult(lanes: List<Lane>) {
        labels = lanes.take(laneCount).mapIndexed { i, lane ->
            val c = lane.display
            val time = if (c.finished) String.format(Locale.US, "%.3f s", c.elapsedMs / 1000.0) else "DNF"
            "${SteeringMode.entries[i].label}  $time"
        }
        endLabel = String.format(Locale.US, "%.2f s", ms[count - 1] / 1000.0)
        overview = true
        describePlot()
        invalidate()
    }

    private fun describePlot() {
        contentDescription = if (!overview) "Horizontal input during the last two seconds" else buildString {
            append("Course times. ${labels.joinToString(". ")}. Full horizontal and vertical steering history.")
            if (turnMarkersMs.isNotEmpty()) {
                append(" Dashed lines mark when raw input reached halfway through each detected turn at ")
                append(turnMarkersMs.take(6).joinToString { String.format(Locale.US, "%.3f seconds", it / 1000.0) })
                if (turnMarkersMs.size > 6) append(", plus ${turnMarkersMs.size - 6} later turns")
                append('.')
            }
        }
    }

    override fun onDraw(c: Canvas) {
        if (count == 0 || width == 0 || height == 0) return
        val h = height.toFloat()
        val w = width.toFloat()
        val end = ms[count - 1]
        if (!overview) {
            trace(c, xValues, 0f, h, 0f, w, end - 2000, 2000L)
            return
        }
        val size = minOf(13f * dp, w / 26f, h / 13f)
        ink.style = Paint.Style.FILL
        ink.textSize = size
        for (i in labels.indices) {
            ink.color = SteeringMode.entries[i].color
            val space = w - ink.measureText(labels[i])
            val x = when (i) { 0 -> 0f; 1 -> space; else -> space / 2 }
            c.drawText(labels[i], x, if (i < 2) size else size * (2.25f + (i-2) * 1.25f), ink)
        }
        val top = size * (1.6f + (laneCount - 2) * 1.25f)
        val half = (h - top - 1.4f * size) / 2
        ink.color = Palette.MUTED
        c.drawText("X", 0f, top + half * .47f + size * .33f, ink)
        c.drawText("Y", 0f, top + half * 1.53f + size * .33f, ink)
        val left = size * 1.35f
        c.drawText("0 s", left, h - size * .28f, ink)
        c.drawText(endLabel, w - ink.measureText(endLabel), h - size * .28f, ink)
        val span = end.coerceAtLeast(1L)
        trace(c, xValues, top, top + half * .94f, left, w, 0, span)
        trace(c, yValues, top + half * 1.06f, top + half * 2f, left, w, 0, span)
    }

    private fun trace(c: Canvas, values: Array<FloatArray>,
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
            // Use raw event times on both axes. The nearest drawn frame can differ by several ms.
            // Explicit dash segments also work with hardware acceleration on Android 8.
            markers.rewind()
            for (time in turnMarkersMs) {
                val x = left + (right - left) * (time - from) / span
                var y = top
                while (y < bottom) {
                    markers.moveTo(x, y)
                    markers.lineTo(x, minOf(y + 3 * dp, bottom))
                    y += 6 * dp
                }
            }
            ink.color = 0xB3FFBD75.toInt()
            c.drawPath(markers, ink)
        }
        var index = count - 1
        while (index > 0 && ms[index - 1] >= from) index--
        for (lane in 0 until laneCount) {
            val path = paths[lane]
            path.rewind()
            for (i in index until count) {
                val x = left + (right - left) * (ms[i] - from) / span
                val y = mid - values[lane][i] * half
                if (i == index) path.moveTo(x, y) else path.lineTo(x, y)
            }
            ink.strokeWidth = dp * (1.1f + (laneCount - lane - 1))
            ink.color = SteeringMode.entries[lane].color
            c.drawPath(path, ink)
        }
    }
}
