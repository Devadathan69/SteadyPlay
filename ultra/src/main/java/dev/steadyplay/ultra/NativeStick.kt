package dev.steadyplay.ultra

import android.view.MotionEvent
import android.view.View
import dev.steadyplay.input.*

/** Feed from the host view's touch dispatch. One writer; render threads may poll snapshot(). */
class NativeStick(private val filter: SteeringFilter, private val device: UltraSession,
                  private val observe: (Sample, Stick) -> Unit,
                  private val secondary: (Long, Float, Float, Stick) -> Unit) {
    private var owner = -1
    private var x = 0f
    private var y = 0f
    private var radius = 1f
    private var lastMs = 0L
    private var raw = Stick.ZERO
    private var latest = Stick.ZERO
    private val pressures = Range()
    private val sizes = Range()
    private var contacts = 0
    private var extraFingers = 0

    // Android devices may return constants or zero. Do not treat pressure as calibrated force.
    private class Range {
        var low = Float.POSITIVE_INFINITY
        var high = 0f
        fun add(v: Float) {
            if (!v.isFinite() || v <= 0) return
            low = minOf(low,v)
            high = maxOf(high,v)
        }
        override fun toString() = when {
            high == 0f -> "unavailable"
            high == low -> "constant"
            else -> String.format(java.util.Locale.US,"%.3f–%.3f",low,high)
        }
    }

    fun contactReport() = "Steering contacts $contacts · Secondary presses $extraFingers\n" +
        "Pressure $pressures · Relative contact size $sizes"

    private fun shape(event: MotionEvent, index: Int) {
        pressures.add(event.getPressure(index))
        sizes.add(event.getSize(index))
    }
    @Volatile private var rendered = Stick.ZERO
    fun snapshot() = rendered
    fun project(uptime: Long): Stick {
        if (owner != -1) rendered = filter.heldAt(maxOf(uptime,lastMs), latest)
        return rendered
    }

    fun cancel(time: Long) {
        if (owner != -1) emit(time, Contact.CANCEL)
    }

    private fun emit(ms: Long, contact: Contact, px: Float = x, py: Float = y) {
        if (contact == Contact.MOVE && ms < lastMs) return
        if (!px.isFinite() || !py.isFinite()) { cancel(ms); return }
        if (contact == Contact.DOWN) lastMs = ms else lastMs = maxOf(ms, lastMs)
        val release = contact == Contact.UP || contact == Contact.CANCEL
        raw = if (release) Stick.ZERO else Stick.normalized((px-x)/radius,(py-y)/radius)
        val sample = Sample(lastMs,raw,contact,if (release) null else device.motion(ms))
        if (contact != Contact.CANCEL) device.metrics.onTouch(ms)
        val start = System.nanoTime()
        latest = filter.apply(sample)
        device.metrics.inference(System.nanoTime()-start)
        rendered = latest
        if (release) owner = -1
        observe(sample,latest)
    }

    fun dispatch(view: View, e: MotionEvent, cx: Float, cy: Float, r: Float): Boolean {
        val action = e.actionMasked
        val ms = e.eventTime
        if (action == MotionEvent.ACTION_DOWN || (action == MotionEvent.ACTION_POINTER_DOWN && owner == -1)) {
            cancel(ms)
            val i = e.actionIndex
            if (!cx.isFinite() || !cy.isFinite() || !r.isFinite() || r <= 0 || !e.getX(i).isFinite() || !e.getY(i).isFinite()) return false
            x = cx; y = cy; radius = r
            owner = e.getPointerId(i)
            contacts++
            shape(e,i)
            view.requestUnbufferedDispatch(e)
            emit(ms,Contact.DOWN,e.getX(i),e.getY(i))
            return true
        }
        if (owner == -1) return false
        val index = e.findPointerIndex(owner)
        if (index < 0 || action == MotionEvent.ACTION_CANCEL) { cancel(ms); return true }
        for (i in 0 until e.historySize) {
            pressures.add(e.getHistoricalPressure(index,i))
            sizes.add(e.getHistoricalSize(index,i))
            emit(e.getHistoricalEventTime(i), Contact.MOVE,e.getHistoricalX(index,i),e.getHistoricalY(index,i))
            if (owner == -1) return true
        }
        when (action) {
            MotionEvent.ACTION_MOVE -> {
                shape(e,index)
                emit(ms,Contact.MOVE,e.getX(index),e.getY(index))
            }
            MotionEvent.ACTION_UP -> emit(ms,Contact.UP)
            MotionEvent.ACTION_POINTER_UP -> if (e.actionIndex == index) emit(ms,Contact.UP)
            MotionEvent.ACTION_POINTER_DOWN -> {
                extraFingers++
                secondary(ms,e.getX(e.actionIndex),e.getY(e.actionIndex),raw)
            }
        }
        return true
    }
    val held get() = owner != -1
}
