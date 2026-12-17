package dev.steadyplay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import dev.steadyplay.input.*
import kotlin.math.*

/** Own only the finger that began this drag. Never transfer it to another pointer. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class Joystick(context: Context, private val send: (Long, Stick, Contact) -> Unit) : View(context) {
    private var pointer = -1
    val held get() = pointer >= 0
    private var thumb = Stick.ZERO
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val radius get() = min(width, height) * .365f
    var target: Stick? = null
    var demo: Stick? = null

    init {
        contentDescription = "Rover joystick. Drag up to start, then right at the bend. Lift to stop."
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    private fun move(t: Long, x: Float, y: Float, contact: Contact) {
        val dx = (x - width / 2f) / radius
        val dy = (y - height / 2f) / radius
        // Pixel-to-stick roundoff at the rim can cost a full simulation tick.
        val distance = hypot(dx, dy)
        thumb = if (distance >= .999999f) Stick(dx / distance, dy / distance) else Stick(dx, dy)
        send(t, thumb, contact)
        invalidate()
    }

    private fun release(t: Long, action: Contact) {
        if (!held) return
        pointer = -1
        thumb = Stick.ZERO
        send(t, thumb, action)
        parent?.requestDisallowInterceptTouchEvent(false)
        invalidate()
    }

    fun cancel() = release(SystemClock.uptimeMillis(), Contact.CANCEL)

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || radius <= 0) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (hypot(event.x - width / 2f, event.y - height / 2f) > radius * 1.32f) return false
                pointer = event.getPointerId(0)
                parent?.requestDisallowInterceptTouchEvent(true)
                move(event.eventTime, event.x, event.y, Contact.DOWN)
            }
            MotionEvent.ACTION_MOVE -> {
                val p = event.findPointerIndex(pointer)
                if (p == -1) release(event.eventTime, Contact.CANCEL)
                else {
                    for (i in 0 until event.historySize) {
                        move(event.getHistoricalEventTime(i), event.getHistoricalX(p, i),
                            event.getHistoricalY(p, i), Contact.MOVE)
                    }
                    move(event.eventTime, event.getX(p), event.getY(p), Contact.MOVE)
                }
            }
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP ->
                if (event.getPointerId(event.actionIndex) == pointer) release(event.eventTime, Contact.UP)
            MotionEvent.ACTION_CANCEL -> release(event.eventTime, Contact.CANCEL)
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        val r = radius
        if (r <= 0) return
        c.save()
        c.translate(width / 2f, height / 2f)
        c.scale(r / 100f, r / 100f)
        ink.style = Paint.Style.FILL
        ink.color = 0xFF15292F.toInt()
        c.drawCircle(0f, 0f, 100f, ink)
        ink.style = Paint.Style.STROKE
        ink.strokeWidth = 1.5f
        ink.color = 0xFF36535A.toInt()
        c.drawCircle(0f, 0f, 100f, ink)
        c.drawCircle(0f, 0f, 61f, ink)
        for (i in 0 until 40) {
            val axis = i % 10 == 0
            ink.color = if (axis) Palette.TEXT else 0xFF53696F.toInt()
            ink.strokeWidth = if (axis) 3f else 1.5f
            c.drawLine(0f, -107f, 0f, if (axis) -120f else -112f, ink)
            c.rotate(9f)
        }
        ink.color = 0xFF36535A.toInt()
        c.drawLine(-96f, 0f, 96f, 0f, ink)
        c.drawLine(0f, -96f, 0f, 96f, ink)
        val at = demo ?: thumb
        val x = at.x * 100f
        val y = at.y * 100f
        ink.color = Palette.LIME
        ink.strokeWidth = 3.5f
        c.drawLine(0f, 0f, x, y, ink)
        ink.style = Paint.Style.FILL
        ink.color = 0x3324DAAB
        c.drawCircle(x, y, 35f, ink)
        ink.color = Palette.LIME
        c.drawCircle(x, y, 26f, ink)
        ink.color = Palette.DARK
        c.drawCircle(x, y, 6f, ink)
        target?.let {
            ink.style = Paint.Style.STROKE
            ink.color = Palette.GOLD
            ink.strokeWidth = 5f
            c.drawCircle(it.x * 100f, it.y * 100f, 33f, ink)
        }
        c.restore()
    }
}
