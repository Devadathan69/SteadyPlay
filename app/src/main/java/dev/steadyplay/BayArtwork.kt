package dev.steadyplay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import kotlin.math.max

/** Static cutaway of the practice bay for the launcher, not a measured player trace. */
internal class BayArtwork(context: Context) : View(context) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val route = Path().apply {
        moveTo(68f,142f); lineTo(147f,102f); quadTo(156f,98f,166f,103f)
        lineTo(185f,112f); quadTo(195f,117f,205f,112f); lineTo(273f,78f)
    }
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onDraw(c: Canvas) {
        val scale = max(width / 400f, height / 134f)
        c.save(); c.translate((width - 400f * scale) / 2f,(height - 134f * scale) / 2f); c.scale(scale, scale)
        fun line(color: Int, w: Float, x: Float, y: Float, x2: Float, y2: Float) {
            ink.color = color; ink.strokeWidth = w; c.drawLine(x,y,x2,y2,ink)
        }
        fun face(color: Int, vararg xy: Int) {
            path.reset(); path.moveTo(xy[0].toFloat(),xy[1].toFloat()); var i = 2
            while (i < xy.size) { path.lineTo(xy[i].toFloat(), xy[i+1].toFloat()); i += 2 }; path.close()
            ink.color = color; ink.style = Paint.Style.FILL; c.drawPath(path, ink)
        }
        c.drawColor(0xff162c32.toInt())
        for (i in -7..14) {
            val x = i * 48f
            line(0xff264048.toInt(),.65f,x,0f,x+240,134f)
            line(0xff264048.toInt(),.65f,x,0f,x-240,134f)
        }
        fun block(x: Int,y: Int,l: Int,d: Int,h: Int) {
            val ax=x+l*2; val ay=y+l; val bx=ax-d*2; val by=ay+d; val dx=x-d*2; val dy=y+d
            face(0xff2d4950.toInt(),dx,dy,bx,by,bx,by-h,dx,dy-h)
            face(0xff203a40.toInt(),bx,by,ax,ay,ax,ay-h,bx,by-h)
            face(0xff426269.toInt(),x,y-h,ax,ay-h,bx,by-h,dx,dy-h)
            line(0xff54767b.toInt(),1f,dx.toFloat(),(dy-h).toFloat(),bx.toFloat(),(by-h).toFloat())
        }
        block(7,56,30,22,18); block(104,24,42,22,18); block(266,18,18,14,10)
        block(376,22,31,18,17); block(371,112,31,15,19); block(79,131,41,27,17)
        ink.style=Paint.Style.STROKE; ink.strokeWidth=2.2f; ink.color=Palette.LIME; c.drawPath(route,ink); ink.style=Paint.Style.FILL
        // A finish gate straddles the route, with its feet on opposite sides of the lane.
        face(0xff6b913d.toInt(),246,67,250,65,250,47,246,49)
        face(0xff6b913d.toInt(),289,88,293,86,293,68,289,70)
        face(Palette.LIME,246,49,250,47,293,68,289,70)
        face(0xffa3d45f.toInt(),246,49,289,70,289,74,246,53)
        c.restore()
    }
}
