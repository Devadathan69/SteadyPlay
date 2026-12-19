package dev.steadyplay

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.Window
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.steadyplay.course.*
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Small, scrollable settings and report sheets. Native controls keep focus and large text usable. */
@SuppressLint("SetTextI18n")
internal class Panel(private val host: Activity, title: String, kicker: String) : Dialog(host) {
    private fun dp(n: Int) = (n * host.resources.displayMetrics.density).roundToInt()
    private val body = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
    private fun box(fill: Int, radius: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
        setStroke(dp(1), 0xFF344046.toInt())
    }
    private fun row(top: Int = 0) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        val root = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            background = box(Palette.PANEL, 22)
            setPadding(dp(18), dp(14), dp(18), dp(14))
        }
        val label = TextView(host).apply {
            text = kicker.uppercase(Locale.US)
            typeface = Typeface.MONOSPACE
            letterSpacing = .09f
            textSize = 12f
            setTextColor(Palette.LIME)
        }
        root.addView(label, row())
        root.addView(TextView(host).apply {
            text = title
            textSize = 23f
            setTextColor(Palette.TEXT)
            typeface = Typeface.DEFAULT_BOLD
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        }, row(4))
        root.addView(ScrollView(host).apply {
            addView(body)
            isVerticalScrollBarEnabled = true
            isFillViewport = true
        }, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(6) })
        root.addView(control("Done", true) { dismiss() }, row(12))
        setContentView(root)
        setCanceledOnTouchOutside(true)
    }

    override fun onStart() {
        super.onStart()
        val decor = host.window.decorView
        window?.setLayout(minOf(dp(530), (decor.width * .94f).roundToInt()), minOf(dp(690), (decor.height * .89f).roundToInt()))
    }

    private fun control(value: String, primary: Boolean, action: () -> Unit) = Button(host).apply {
        text = value
        isAllCaps = false
        minHeight = dp(48)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        gravity = if (primary) Gravity.CENTER else Gravity.START or Gravity.CENTER_VERTICAL
        textSize = 15f
        setTextColor(if (primary) Palette.DARK else Palette.TEXT)
        background = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x448AB6AB),
            box(if (primary) Palette.LIME else 0xFF233039.toInt(), 14), null
        )
        setOnClickListener { dismiss(); action() }
    }

    fun heading(value: String, color: Int = Palette.LIME) {
        body.addView(TextView(host).apply {
            text = value
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(color)
            if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        }, row(16))
    }

    fun detail(value: String) {
        body.addView(TextView(host).apply {
            text = value
            textSize = 14f
            setTextColor(0xFFCAD6DC.toInt())
            setLineSpacing(0f, 1.14f)
        }, row(5))
    }

    fun action(label: String, handler: () -> Unit) {
        body.addView(control(label, false, handler), row(8))
    }

    fun copy(label: String, data: String) {
        action(label) {
            host.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("SteadyPlay", data))
            if (Build.VERSION.SDK_INT < 33) Toast.makeText(host, "Report copied", Toast.LENGTH_SHORT).show()
        }
    }
}

private fun Double.f(decimals: Int) = String.format(Locale.US, "%.${decimals}f", this)
internal fun LaneInsights.wobbleText(): String {
    val value = reductionPct ?: return "No comparison"
    return when {
        abs(value) < .05 -> "No change"
        value > 0 -> "${value.f(1)}% lower"
        else -> "${(-value).f(1)}% higher"
    }
}
internal fun LaneInsights.delayText() = addedDelayMs?.let {
    val sign = if (it > 0) "+" else ""
    sign + it.f(if (it % 1.0 == 0.0) 0 else 1) + " ms"
} ?: "N/A"

internal fun Panel.results(replay: Replay, data: ReplayInsights) {
    val source = if (data.labelled) "Scripted demo" else "Your run • estimated holds and turns"
    val coverage = "${(data.holdMs / 1000.0).f(2)} s of holds  /  ${data.turns} eligible turns"
    detail("$source\n$coverage")
    detail("All filters run at 100% on the same recorded input. Gate markers on the map follow Raw.")
    val csv = StringBuilder("course,source,mode,strength_pct,hold_ms,hold_rms_radii,reduction_vs_raw_pct,turns,matched,median_added_ms,p95_added_ms,passed,missed,pending,dock_ms\n")
    data.lanes.forEachIndexed { i, lane ->
        val mode = SteeringMode.entries[i]
        val c = replay.lanes[i].display
        val dock = if (c.finished) "${(c.elapsedMs / 1000.0).f(3)} s" else "Did not finish"
        heading("${mode.label}   ·   $dock", mode.color)
        detail("${lane.passed} passed   ${lane.missed} missed   ${lane.pending} pending")
        val rms = lane.holdRms?.let { "${it.f(4)} radii" } ?: "N/A"
        val change = if (i == 0) "" else "  ·  ${lane.wobbleText()}"
        detail("Hold wobble  $rms$change")
        if (i != 0) {
            val tail = lane.p95DelayMs?.let { "  ·  p95 $it ms" }.orEmpty()
            detail("Added turn delay  ${lane.delayText()}$tail\nMatched turns  ${lane.matchedTurns} of ${data.turns}")
        }
        csv.appendLine(listOf(replay.trace.layout.label, if (data.labelled) "tutorial" else "estimated",
            mode.label, if (i == 0) 0 else 100, data.holdMs, lane.holdRms, lane.reductionPct, data.turns,
            lane.matchedTurns, lane.addedDelayMs, lane.p95DelayMs, lane.passed, lane.missed,
            lane.pending, c.elapsedMs.takeIf { c.finished }).joinToString(",") { it?.toString() ?: "" })
    }
    heading("How to read these numbers")
    detail("Wobble measures variation around each held direction in joystick radii. Lower means steadier. A negative change in the CSV means more wobble. Timing compares sustained steering changes against Raw, independent of display latency. N/A means there was too little signal to compare.")
    detail("Each lane ends with the recording. A filtered rover can run out of time if the original drive finished earlier. Review misses alongside pending gates.")
    copy("Copy summary as CSV", csv.toString())
}
