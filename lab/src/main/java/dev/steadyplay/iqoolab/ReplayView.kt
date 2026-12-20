package dev.steadyplay.iqoolab

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import dev.steadyplay.input.Stick
import kotlin.math.abs

/** Same 200 Hz time base and integration interval as PrecisionTrial.score. */
internal class Lane(val label: String, path: List<Stick>) {
    val horizontal = FloatArray(path.size) { path[it].x }
    val offset = FloatArray(path.size)
    init {
        for (i in 160 until 1400) offset[i] = offset[i-1]+horizontal[i]*.005f
    }
}

internal class ReplayView(context: Context, private val lanes: List<Lane>, private val taps: List<Int>) : View(context) {
    private val dp = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trace = Path()
    private val extent = maxOf(.2f,lanes.maxOf { l -> l.offset.maxOf { abs(it) } })
    var lane = 1
        set(value) { field = value; invalidate() }
    var tick = 1399
        set(value) { field = value; invalidate() }

    private fun x(i: Int) = dp*4 + i*(width-dp*8)/1999

    override fun onDraw(c: Canvas) {
        val h = height*.16f
        fun chart(center: Float, scale: Float, title: String, end: Int, values: (Lane) -> FloatArray) {
            paint.style = Paint.Style.FILL
            paint.color = TEXT
            paint.textSize = 13*resources.displayMetrics.scaledDensity
            c.drawText(title,x(0),center-h-7*dp,paint)
            paint.strokeWidth = dp
            paint.color = 0xff39525c.toInt()
            c.drawLine(x(0),center,x(end),center,paint)
            for (i in taps) if (i <= end) c.drawLine(x(i),center-h,x(i),center+h,paint)
            if (end < 1999) {
                paint.color = 0xffbc795b.toInt()
                for (side in listOf(-.16f,.16f)) {
                    val y = center-side*h/scale
                    c.drawLine(x(160),y,x(end),y,paint)
                }
            }
            for (index in listOf(0,lane)) {
                val samples = values(lanes[index])
                trace.rewind()
                trace.moveTo(x(0),center-samples[0]*h/scale)
                for (i in 1..end) trace.lineTo(x(i),center-samples[i]*h/scale)
                paint.color = if (index == 0) CYAN else LIME
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = (if (index == 0) 2.6f else 1.5f)*dp
                c.drawPath(trace,paint)
                if (tick <= end) {
                    paint.style = Paint.Style.FILL
                    c.drawCircle(x(tick),center-samples[tick]*h/scale,4*dp,paint)
                }
            }
        }
        chart(height*.30f,extent,"Corridor offset  ·  walls at ±0.16 stick-seconds",1399) { it.offset }
        chart(height*.81f,1f,"Horizontal stick  ·  −1 to +1",1999) { it.horizontal }
        paint.color = TEXT
        paint.strokeWidth = dp
        c.drawLine(x(tick),height*.14f,x(tick),height*.46f,paint)
        c.drawLine(x(tick),height*.65f,x(tick),height*.97f,paint)
    }
}
