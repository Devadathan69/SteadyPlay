package dev.steadyplay.ultra

import android.app.Activity
import android.os.SystemClock
import android.view.Choreographer
import android.view.MotionEvent
import dev.steadyplay.input.SteeringFilter
import dev.steadyplay.lab.PowerPlan
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Optional cooperating-host hook. Observe before super.dispatchTouchEvent, never consume.
 * Window coordinates in pixels, Y down. One active foreground host per process. */
class UnityInput(host: Activity, filter: SteeringFilter, plan: PowerPlan = PowerPlan.ULTRA,
                 secondary: (Long, Float, Float, dev.steadyplay.input.Stick) -> Unit = { _,_,_,_ -> }) {
    private val decor = host.window.decorView
    private val device = UltraSession(host, plan, plan.rate)
    private val input = NativeStick(filter, device, { _,_ -> }, secondary)
    private val clock = Choreographer.getInstance()
    @Volatile private var fps = -1
    private var lastPlan: PowerPlan? = null
    private val frames = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (current.get() !== this@UnityInput) return
            device.tick()
            if (device.active != lastPlan) {
                lastPlan = device.active
                val rates = device.metrics.rates()
                val preferred = if (device.active == PowerPlan.ULTRA) rates.maxOrNull()
                    else rates.minByOrNull { abs(it-device.active.refresh) }
                fps = preferred?.roundToInt() ?: -1
            }
            input.project(SystemClock.uptimeMillis())
            clock.postFrameCallback(this)
        }
    }

    fun resume() {
        if (current.get() === this) return
        current.get()?.pause()
        device.start()
        current.set(this)
        lastPlan = null
        clock.postFrameCallback(frames)
    }

    fun observe(event: MotionEvent, cx: Float, cy: Float, radius: Float) {
        if (current.get() !== this) return
        if (event.actionMasked == MotionEvent.ACTION_DOWN) input.cancel(event.eventTime)
        if (!input.held) {
            val i = event.actionIndex
            if (hypot(event.getX(i)-cx,event.getY(i)-cy) > radius*1.25f) return
        }
        input.dispatch(decor,event,cx,cy,radius)
    }

    fun motionAt(eventUptimeMs: Long) = device.motion(eventUptimeMs)

    fun pause() {
        if (!current.compareAndSet(this,null)) return
        clock.removeFrameCallback(frames)
        input.cancel(SystemClock.uptimeMillis())
        device.stop()
        fps = -1
    }

    companion object {
        private val current = AtomicReference<UnityInput?>()
        @JvmStatic fun targetFps() = current.get()?.fps ?: -1
        @JvmStatic fun axes(): Long {
            val s = current.get()?.input?.snapshot() ?: return 0L
            return (s.x.toRawBits().toLong() shl 32) or (s.y.toRawBits().toLong() and 0xffffffffL)
        }
    }
}
