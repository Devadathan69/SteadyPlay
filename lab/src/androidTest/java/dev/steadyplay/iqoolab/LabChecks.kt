package dev.steadyplay.iqoolab

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.*
import android.widget.*
import dev.steadyplay.input.*
import dev.steadyplay.lab.*
import kotlin.math.sin

/** In-process synthetic contacts. This exercises routing, fitting and replay, not device rates. */
class LabChecks : Instrumentation() {
    private lateinit var host: Activity
    override fun onCreate(arguments: Bundle?) { super.onCreate(arguments); start() }

    private fun views(v: View): List<View> = if (v is ViewGroup)
        (0 until v.childCount).flatMap { views(v.getChildAt(it)) } else listOf(v)

    private fun await(label: String, act: (List<View>) -> Boolean) {
        val end = SystemClock.uptimeMillis()+15000
        var current = ""
        do {
            var ok = false
            runOnMainSync {
                val all = views(host.findViewById(android.R.id.content))
                current = all.filterIsInstance<TextView>().joinToString { it.text }
                ok = act(all)
            }
            if (ok) return
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < end)
        error("Missing $label in $current")
    }

    private fun click(text: String) = await(text) { all ->
        all.filterIsInstance<Button>().firstOrNull { it.text.startsWith(text) }?.performClick() == true
    }
    private fun see(text: String) = await(text) { all -> all.filterIsInstance<TextView>().any { text in it.text } }
    private fun gesture(duration: Long, goal: (Long) -> Stick) = await("stick") { all ->
        val v = all.firstOrNull { it is TrialView && it.width > 0 } ?: return@await false
        val r = minOf(v.width*.263f,v.height*.324f)
        val start = SystemClock.uptimeMillis()-duration
        for (t in 0L..duration step 10) {
            val s = goal(t)
            val action = when (t) { 0L -> MotionEvent.ACTION_DOWN; duration -> MotionEvent.ACTION_UP; else -> MotionEvent.ACTION_MOVE }
            val event = MotionEvent.obtain(start,start+t,action,v.width*.332f+r*(s.x+.018f*sin(t*.06f)),v.height*.545f+r*s.y,0)
            v.dispatchTouchEvent(event)
            event.recycle()
            if (duration == PrecisionTrial.DURATION && t in 2000..6400 && t%500 == 0L) {
                val ids = Array(2) { MotionEvent.PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } }
                val coords = arrayOf(MotionEvent.PointerCoords().apply {
                    x = v.width*.332f+r*s.x; y = v.height*.545f+r*s.y
                },MotionEvent.PointerCoords().apply { x = v.width*.814f; y = v.height*.68f })
                for (a in listOf(MotionEvent.ACTION_POINTER_DOWN,MotionEvent.ACTION_POINTER_UP)) {
                    val press = MotionEvent.obtain(start,start+t,a or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                        2,ids,coords,0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,0)
                    v.dispatchTouchEvent(press)
                    press.recycle()
                }
            }
        }
        true
    }

    override fun onStart() {
        val failure = runCatching {
            host = startActivitySync(Intent(targetContext,LabActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            click("Calibrate")
            gesture(30000) { Calibration.cueAt(it).target(it%5000) }
            see("Personal response ready")
            click("Run AutoTune")
            gesture(9600,AutoTune::target)
            see("Selected ")
            click("Back to lab")
            click("Precision trial")
            gesture(10000,PrecisionTrial::target)
            see("Same input replay")
            see("(AutoTune)")
            see("Secondary presses 9")
            see("/9)")
            click("Compare paths")
            click("Next response")
            await("scrub replay") { views ->
                views.filterIsInstance<SeekBar>().singleOrNull()?.apply { progress = 1600 } != null
            }
            see("8.000 s")
            click("Back to lab")
            click("Live pair")
            gesture(10000,PrecisionTrial::target)
            click("Start second run")
            gesture(10000,PrecisionTrial::target)
            see("Two separate live inputs")
            click("Back to lab")
            click("GripSync")
            gesture(500) { Stick.ZERO }
            see("Trial stopped")
            runOnMainSync { host.finish() }
        }.exceptionOrNull()
        finish(if (failure == null) Activity.RESULT_OK else Activity.RESULT_CANCELED, Bundle().apply {
            putString("stream",failure?.stackTraceToString() ?: "LAB_PASS")
        })
    }
}
