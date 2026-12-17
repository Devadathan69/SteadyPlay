package dev.steadyplay

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.*
import android.widget.*
import dev.steadyplay.course.*
import dev.steadyplay.input.*
import kotlin.math.roundToInt

/** Use the same course and input scale within a session in either orientation. */
@SuppressLint("SetTextI18n")
class MainActivity : Activity() {
    private lateinit var board: Board
    private lateinit var pad: Joystick
    private lateinit var assist: Button
    private lateinit var replay: Button
    private lateinit var guide: Button
    private lateinit var reset: Button
    private lateinit var caption: TextView
    private lateinit var slider: SeekBar
    private lateinit var plot: ComparisonPlot
    private lateinit var bottom: FrameLayout
    private var latestCapture: List<MarkedSample>? = null
    private var replayStart = 0L
    private var tracing = false
    private var active = false
    private var level = 100
    private var filtered = false
    private val dp get() = resources.displayMetrics.density
    private fun px(value: Int) = (dp * value).roundToInt()
    private fun rowParams(w: Int, h: Int, weight: Float = 0f) =
        LinearLayout.LayoutParams(if (w < 0) w else px(w), if (h < 0) h else px(h), weight)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val compact = resources.configuration.screenWidthDp < 480
        val stacked = resources.configuration.screenHeightDp > resources.configuration.screenWidthDp
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.DARK)
            isMotionEventSplittingEnabled = false
            setOnApplyWindowInsetsListener { view, insets ->
                if (Build.VERSION.SDK_INT >= 30) {
                    val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    view.setPadding(safe.left + px(10), safe.top, safe.right + px(10), safe.bottom + px(6))
                }
                insets
            }
            setPadding(px(10), 0, px(10), px(6))
        }
        val toolbar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val title = TextView(this).apply {
            text = if (resources.configuration.screenWidthDp < 340) "SP" else "SteadyPlay"
            typeface = Typeface.DEFAULT_BOLD
            textSize = 20f
            setTextColor(Palette.TEXT)
            gravity = Gravity.CENTER_VERTICAL
            setSingleLine()
            setAutoSizeTextTypeUniformWithConfiguration(12, 21, 1, 2)
        }
        toolbar.addView(title, rowParams(0, 48, 1f))
        guide = button("Calibrate") { toggleCalibration() }
        replay = button("Demo", true) { startReplay() }
        reset = button("Reset") { resetDrive() }
        toolbar.addView(guide, rowParams(if (compact) 86 else 102, 48))
        toolbar.addView(replay, rowParams(if (compact) 74 else 92, 48))
        toolbar.addView(reset, rowParams(if (compact) 61 else 75, 48))
        root.addView(toolbar, rowParams(-1, 57))

        val body = LinearLayout(this).apply { isMotionEventSplittingEnabled = false }
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = rounded(Palette.PANEL)
            setPadding(px(8), px(5), px(8), px(4))
        }
        assist = button("Assist off") {
            filtered = !filtered
            resetDrive()
        }
        caption = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(Palette.MUTED)
            textSize = 13f
            setSingleLine()
            setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, 2)
        }
        pad = Joystick(this, ::onSample)
        slider = SeekBar(this).apply {
            max = 100
            progress = level
            contentDescription = "Filter strength in percent"
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, user: Boolean) {
                    if (!user) return
                    level = value
                    board.drive = Drive(Lane(filter()))
                    refreshControls()
                }
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
        }
        controls.addView(assist, rowParams(-1, 48))
        controls.addView(pad, rowParams(-1, 0, 1f))
        controls.addView(caption, rowParams(-1, 24))
        plot = ComparisonPlot(this)
        bottom = FrameLayout(this)
        bottom.addView(slider, FrameLayout.LayoutParams(-1, -1))
        bottom.addView(plot, FrameLayout.LayoutParams(-1, -1))
        controls.addView(bottom, rowParams(-1, 48))
        board = Board(this)
        if (stacked) {
            body.orientation = LinearLayout.VERTICAL
            body.addView(board, rowParams(-1, 0, .42f))
            body.addView(controls, rowParams(-1, 0, .58f).apply { topMargin = px(6) })
        } else {
            body.addView(controls, rowParams(0, -1, .29f))
            body.addView(board, rowParams(0, -1, .71f).apply { leftMargin = px(8) })
        }
        root.addView(body, rowParams(-1, 0, 1f))
        setContentView(root)
        refreshControls()
    }

    private fun rounded(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = 12f * dp
    }

    private fun button(label: String, primary: Boolean = false, click: () -> Unit) =
        Button(this).apply {
            text = label
            isAllCaps = false
            setSingleLine()
            setPadding(px(4), 0, px(4), 0)
            setAutoSizeTextTypeUniformWithConfiguration(10, 15, 1, 2)
            setTextColor(if (primary) Palette.DARK else Palette.TEXT)
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x5599DFAA),
                android.graphics.drawable.InsetDrawable(
                    rounded(if (primary) Palette.LIME else 0xFF20373D.toInt()), px(3), px(4), px(3), px(4)
                ), null
            )
            setOnClickListener { click() }
        }

    private fun filter(): SteeringFilter = if (filtered) Blend(OneEuro(), level / 100f) else Raw()

    private fun refreshControls() {
        val cal = board.calibration != null
        val comparing = board.replay != null
        val overview = comparing && board.ended
        val locked = cal || comparing || board.drive.started
        assist.isEnabled = !locked
        assist.alpha = if (locked) .72f else 1f
        assist.text = when {
            cal -> "Touch capture"
            overview -> "Course times"
            comparing -> "Replay"
            filtered -> "One Euro · $level%"
            else -> "Assist off"
        }
        assist.contentDescription = if (locked) assist.text else "${assist.text}. Tap to switch steering mode."
        board.keepScreenOn = locked && !board.ended && (!cal || pad.held)
        pad.isEnabled = !comparing && !board.ended
        val showPad = if (overview) View.GONE else View.VISIBLE
        if (pad.visibility != showPad) {
            pad.visibility = showPad
            bottom.layoutParams = if (overview) rowParams(-1, 0, 1f) else rowParams(-1, 48)
        }
        guide.text = if (cal) "Cancel" else if (latestCapture == null) "Calibrate" else "Recalibrate"
        guide.isEnabled = !comparing
        guide.alpha = if (comparing) .45f else 1f
        replay.isEnabled = !cal
        replay.alpha = if (cal) .45f else 1f
        replay.text = when {
            comparing -> "Restart"
            board.drive.started -> "Replay"
            else -> "Demo"
        }
        reset.text = if (comparing) "Drive" else "Reset"
        slider.visibility = if (filtered && !comparing && !cal) View.VISIBLE else View.INVISIBLE
        plot.visibility = if (comparing) View.VISIBLE else View.GONE
        slider.isEnabled = !locked
        board.usingFilter = filtered && level > 0
        caption.text = when {
            cal -> "Follow the gold ring"
            overview -> "Full run  ·  100% reference"
            comparing -> "Horizontal input  ·  2 s"
            board.drive.started -> "Reset to change assist"
            filtered -> "Strength   $level%"
            else -> "Tap above for One Euro"
        }
        board.invalidate()
        pad.invalidate()
    }

    private fun resetDrive() {
        pad.cancel()
        board.replay = null
        board.calibration = null
        board.drive = Drive(Lane(filter()))
        board.ended = false
        board.held = false
        board.elapsed = 0
        board.clearTracks()
        pad.target = null
        pad.demo = null
        refreshControls()
        schedule()
    }

    private fun toggleCalibration() {
        val starting = board.calibration == null
        resetDrive()
        if (starting) {
            board.calibration = Calibration()
            pad.target = Stick.ZERO
            refreshControls()
        }
    }

    private fun startReplay() {
        val now = SystemClock.uptimeMillis()
        pad.cancel()
        val trace = board.replay?.trace ?: if (board.drive.started) {
            board.drive.finish(now)
        } else Trace.tutorial()
        board.replay = Replay(trace, listOf(Lane(Raw()), Lane(OneEuro())))
        board.clearTracks()
        board.ended = false
        plot.clear()
        replayStart = now
        refreshControls()
        schedule()
    }

    private fun onSample(t: Long, stick: Stick, event: Contact) {
        if (board.ended || board.replay != null) return
        val cal = board.calibration
        if (cal != null) cal.record(t, stick, event)
        else {
            val started = board.drive.started
            board.drive.record(t, stick, event)
            if (!started && board.drive.started) refreshControls()
        }
        schedule()
    }

    private val frame = Runnable {
        tracing = false
        if (active) render(SystemClock.uptimeMillis())
    }

    private fun schedule() {
        if (active && !tracing) {
            tracing = true
            board.postOnAnimation(frame)
        }
    }

    private fun render(now: Long) {
        val cal = board.calibration
        val run = board.drive
        val comparison = board.replay
        board.held = pad.held
        when {
            cal != null -> {
                val ms = cal.progress(now)
                board.elapsed = ms
                if (ms == Calibration.TOTAL_MS) {
                    pad.cancel()
                    val valid = cal.hasCoverage()
                    if (valid) latestCapture = cal.samples.toList()
                    resetDrive()
                    val note = if (valid) "Touch captured. Model training is pending."
                        else "Incomplete capture. Retry and follow all six prompts."
                    Toast.makeText(this, note,
                        Toast.LENGTH_LONG).show()
                    return
                }
                pad.target = Calibration.cueAt(ms).target(ms % Calibration.PHASE_MS)
                pad.invalidate()
                board.keepScreenOn = pad.held
                if (pad.held) schedule()
            }
            comparison != null -> {
                comparison.seekForward(now - replayStart)
                board.elapsed = comparison.positionMs
                plot.append(board.elapsed, comparison.lanes[0].stick, comparison.lanes[1].stick)
                pad.demo = comparison.lanes.first().stick
                pad.invalidate()
                board.ended = comparison.ended
                if (!board.ended) schedule() else {
                    plot.showResult(comparison.lanes[0].display, comparison.lanes[1].display)
                    refreshControls()
                }
            }
            run.started && !board.ended -> {
                val at = run.elapsed(now)
                val position = run.lane.preview(at)
                board.elapsed = at
                if (at == RUN_LIMIT_MS || position.finished || run.full) {
                    run.finish(now)
                    board.elapsed = run.last?.ms ?: at
                    board.ended = true
                    pad.cancel()
                    refreshControls()
                } else schedule()
            }
        }
        board.invalidate()
    }

    override fun onResume() {
        super.onResume()
        active = true
        schedule()
    }

    override fun onPause() {
        active = false
        board.keepScreenOn = false
        board.removeCallbacks(frame)
        tracing = false
        pad.cancel()
        if (board.replay != null || board.drive.started) resetDrive()
        super.onPause()
    }
}
