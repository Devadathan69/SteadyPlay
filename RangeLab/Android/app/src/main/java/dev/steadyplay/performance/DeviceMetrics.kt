package dev.steadyplay.performance

import android.app.Activity
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import android.view.Display
import android.view.FrameMetrics
import android.view.Window
import kotlin.math.abs

/** Main-thread hooks. Call onDraw from the drawing pass that consumes the supplied touches. */
class DeviceMetrics(private val activity: Activity) {
    private val window get() = activity.window
    private val displays by lazy { activity.getSystemService(DisplayManager::class.java) }
    private val main = Handler(Looper.getMainLooper())
    private val choreographer = Choreographer.getInstance()
    private var requested: Float? = null
    private var run: RunMetrics? = null
    private var active = false
    private var frame = 0L
    private var metricsListener: Window.OnFrameMetricsAvailableListener? = null

    @Suppress("DEPRECATION")
    private fun display(): Display? = if (Build.VERSION.SDK_INT >= 30) activity.display
        else activity.windowManager.defaultDisplay

    fun rates(): List<Float> {
        val display = display() ?: return emptyList()
        val current = display.mode
        return display.supportedModes.filter {
            it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight
        }.map { it.refreshRate }.distinctBy { Math.round(it) }.sorted()
    }

    /** Window preference only. The system may choose a different mode or change it during a run. */
    fun requestRefresh(fast: Boolean, preferred: Float? = null) {
        val display = display() ?: return
        val current = display.mode
        val modes = display.supportedModes.filter {
            it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight
        }
        val mode = when {
            preferred != null -> modes.minByOrNull { abs(it.refreshRate - preferred) }
            fast -> modes.maxByOrNull { it.refreshRate }
            else -> modes.minByOrNull { abs(it.refreshRate - 60f) }
        }
        if (mode == null) return
        window.attributes = window.attributes.apply { preferredDisplayModeId = mode.modeId }
        requested = mode.refreshRate
        if (active) run?.requested = requested
    }

    private fun observeDisplay() {
        display()?.let { run?.observe(it.mode.refreshRate) }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayChanged(displayId: Int) { if (active) observeDisplay() }
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
    }

    // A vsync alone is not a drawn frame. This token deduplicates draws in the same traversal.
    private val frames = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!active) return
            frame = frameTimeNanos
            choreographer.postFrameCallback(this)
        }
    }

    fun start() {
        if (active) return
        val session = RunMetrics(requested, Build.VERSION.SDK_INT >= 31)
        run = session
        active = true
        frame = 0L
        displays?.registerDisplayListener(displayListener, main)
        observeDisplay()
        choreographer.postFrameCallback(frames)
        if (window.decorView.isHardwareAccelerated) {
            val listener = Window.OnFrameMetricsAvailableListener { _, metrics, dropped ->
                // A callback queued before stop must not modify a later run or its report.
                if (active && run === session) {
                    val deadline = if (Build.VERSION.SDK_INT >= 31) metrics.getMetric(FrameMetrics.DEADLINE) else -1L
                    session.frameMetrics(metrics.getMetric(FrameMetrics.TOTAL_DURATION), deadline, dropped)
                }
            }
            window.addOnFrameMetricsAvailableListener(listener, main)
            metricsListener = listener
        }
    }

    fun stop() {
        if (!active) return
        active = false
        observeDisplay()
        displays?.unregisterDisplayListener(displayListener)
        choreographer.removeFrameCallback(frames)
        metricsListener?.let { window.removeOnFrameMetricsAvailableListener(it) }
        metricsListener = null
    }

    fun onTouch(uptimeMs: Long) {
        if (active) run?.touch(uptimeMs)
    }

    fun onDraw() {
        if (active) run?.draw(frame, System.nanoTime(), SystemClock.uptimeMillis())
    }

    fun inference(nanos: Long) {
        if (active) run?.inference(nanos)
    }

    fun report(displayOnly: Boolean = false): String = run?.report(displayOnly) ?: "No run measured"
}
