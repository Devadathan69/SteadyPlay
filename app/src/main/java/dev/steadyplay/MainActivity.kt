package dev.steadyplay

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.*
import android.widget.*
import dev.steadyplay.capture.MotionSource
import dev.steadyplay.course.*
import dev.steadyplay.filter.*
import dev.steadyplay.input.*
import dev.steadyplay.performance.DeviceMetrics
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.roundToInt

/** Count changed measurements across re-grips, never just sensor availability. */
private class FusionRun(private val filter: MotionFilter) : SteeringFilter by filter {
    var samples = 0
        private set
    var corrected = 0
        private set

    override fun apply(input: Sample): Stick {
        val stick = filter.apply(input)
        samples++
        if (filter.usingMotion) corrected++
        return stick
    }
}

/** Keep reset, quiet-contact projection and course physics outside the measurement. */
private class TimedFilter(private val filter: SteeringFilter, private val metrics: DeviceMetrics) :
    SteeringFilter by filter {
    override fun apply(input: Sample): Stick {
        val start = System.nanoTime()
        val stick = filter.apply(input)
        val elapsed = System.nanoTime() - start
        metrics.inference(elapsed)
        return stick
    }
}

/** Use the same course and input scale within a session in either orientation. */
@SuppressLint("SetTextI18n")
class MainActivity : Activity() {
    private lateinit var board: Board
    private lateinit var pad: Joystick
    private lateinit var assist: Button
    private lateinit var replay: Button
    private lateinit var guide: Button
    private lateinit var reset: Button
    private lateinit var device: Button
    private lateinit var caption: TextView
    private lateinit var slider: SeekBar
    private lateinit var plot: ComparisonPlot
    private lateinit var bottom: FrameLayout
    private val worker = Executors.newSingleThreadExecutor()
    private var fitting: Future<*>? = null
    private var profile: Profile? = null
    private var runProfile: Profile? = null
    private var motionProfile: MotionProfile? = null
    private var peak: HoldPeak? = null
    private var liveFusion: FusionRun? = null
    private var replayFusion: FusionRun? = null
    private var retry: String? = null
    private lateinit var motion: MotionSource
    private lateinit var metrics: DeviceMetrics
    private var collecting = false
    private var fastRefresh = false
    private var lastReport: String? = null
    private var reportDialog: AlertDialog? = null
    private var replayStart = 0L
    private var tracing = false
    private var active = false
    private var level = 100
    private var mode = SteeringMode.RAW
    private val dp get() = resources.displayMetrics.density
    private fun px(value: Int) = (dp * value).roundToInt()
    private fun rowParams(w: Int, h: Int, weight: Float = 0f) =
        LinearLayout.LayoutParams(if (w < 0) w else px(w), if (h < 0) h else px(h), weight)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        motion = MotionSource(this)
        metrics = DeviceMetrics(this)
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
        if (!compact) toolbar.addView(TextView(this).apply {
            text = "SteadyPlay"
            typeface = Typeface.DEFAULT_BOLD
            textSize = 20f
            setTextColor(Palette.TEXT)
            gravity = Gravity.CENTER_VERTICAL
            setSingleLine()
            setAutoSizeTextTypeUniformWithConfiguration(12, 21, 1, 2)
        }, rowParams(0, 48, 1f))
        device = button("Device") { showReport() }
        device.contentDescription = "Device report, refresh rate and session profile"
        toolbar.addView(device, if (compact) rowParams(0, 48, 1f) else rowParams(78, 48))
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
            mode = nextMode()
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
                    if (!user || !bar.isEnabled) return
                    level = value
                    prepareDrive()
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
        resetDrive()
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

    private fun nextMode() = when (mode) {
        SteeringMode.RAW -> SteeringMode.ONE_EURO
        SteeringMode.ONE_EURO -> if (profile != null) SteeringMode.PERSONALIZED else SteeringMode.RAW
        SteeringMode.PERSONALIZED -> if (motionProfile != null) SteeringMode.FUSION else SteeringMode.RAW
        SteeringMode.FUSION -> SteeringMode.RAW
    }

    private fun prepareDrive() {
        runProfile = profile
        liveFusion = null
        val filter = when (mode) {
            SteeringMode.RAW -> Raw()
            SteeringMode.ONE_EURO -> Blend(OneEuro(), level / 100f)
            SteeringMode.PERSONALIZED -> Blend(newFilter(checkNotNull(runProfile)), level / 100f)
            SteeringMode.FUSION -> {
                val combined = withMotion(newFilter(checkNotNull(runProfile)), checkNotNull(motionProfile))
                Blend(FusionRun(combined).also { liveFusion = it }, level / 100f)
            }
        }
        board.mode = if (level == 0) SteeringMode.RAW else mode
        board.drive = Drive(Lane(TimedFilter(filter, metrics)))
    }

    private fun refreshControls() {
        val cal = board.calibration != null
        val comparing = board.replay != null
        val overview = comparing && board.ended
        val locked = cal || comparing || board.drive.started
        val filtered = mode != SteeringMode.RAW
        device.isEnabled = !locked || board.ended
        device.alpha = if (device.isEnabled) 1f else .45f
        assist.isEnabled = !locked
        assist.alpha = if (locked) .72f else 1f
        assist.text = when {
            fitting != null -> "Fitting touch model…"
            cal -> "Touch capture"
            overview -> "Course times"
            comparing -> "Replay"
            filtered -> "${mode.label} · $level%"
            else -> "Assist off · Raw"
        }
        assist.contentDescription = if (locked) assist.text else "${assist.text}. Tap for ${nextMode().label}."
        board.keepScreenOn = locked && !board.ended && (!cal || pad.held)
        pad.isEnabled = !comparing && !board.ended && fitting == null
        val showPad = if (overview) View.GONE else View.VISIBLE
        if (pad.visibility != showPad) {
            pad.visibility = showPad
            bottom.layoutParams = if (overview) rowParams(-1, 0, 1f) else rowParams(-1, 48)
        }
        guide.text = if (cal) "Cancel" else if (profile == null) "Calibrate" else "Recalibrate"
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
        caption.text = when {
            fitting != null -> "Session only · Cancel to stop"
            cal -> "Follow the gold ring"
            overview -> "Full trace  ·  100% filters"
            comparing -> "Horizontal input  ·  2 s"
            board.drive.started -> "Reset to change assist"
            retry != null -> if (profile == null) "Retry · Raw or One Euro" else "Retry · Prior profile kept"
            mode == SteeringMode.FUSION -> "Experimental · Touch fallback"
            mode == SteeringMode.PERSONALIZED -> if (motionProfile == null) "Touch only · Strength $level%" else "Tap above for motion assist"
            mode == SteeringMode.ONE_EURO && profile != null -> "Tap above for Personalized"
            filtered -> "Strength   $level%"
            else -> "Tap above for One Euro"
        }
        board.invalidate()
        pad.invalidate()
    }

    private fun resetDrive() {
        pad.cancel()
        stopCollection()
        fitting?.cancel(true)
        fitting = null
        board.replay = null
        replayFusion = null
        board.showFusion = false
        board.calibration = null
        prepareDrive()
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

    private fun completeCalibration(cal: Calibration) {
        pad.cancel()
        if (!cal.hasCoverage()) {
            finishFit(FitResult.Retry("Incomplete capture. Follow all six prompts and try again."))
            return
        }
        val samples = cal.samples.toList()
        fitting = worker.submit {
            var paired: MotionProfile? = null
            var frequency: HoldPeak? = null
            val result = try {
                fit(samples).also {
                    if (it is FitResult.Success) {
                        paired = fitMotion(samples)
                        frequency = holdPeak(samples)
                    }
                }
            } catch (error: RuntimeException) {
                android.util.Log.e("SteadyPlay", "Touch model fit failed", error)
                FitResult.Retry("Could not fit the touch model. Please repeat calibration.")
            }
            runOnUiThread {
                // Cancellation may race a queued result, even after a new attempt starts.
                if (active && !isFinishing && !isDestroyed && board.calibration === cal) {
                    fitting = null
                    if (result is FitResult.Success) {
                        motionProfile = paired
                        peak = frequency
                    }
                    finishFit(result)
                }
            }
        }
        board.held = false
        pad.target = null
        refreshControls()
    }

    private fun finishFit(result: FitResult) {
        val note = when (result) {
            is FitResult.Success -> {
                retry = null
                profile = result.profile
                mode = SteeringMode.PERSONALIZED
                if (motionProfile == null) "Personalized touch ready. Motion did not qualify."
                else "Personalized touch ready. Experimental motion assist is available."
            }
            is FitResult.Retry -> {
                retry = result.reason
                result.reason
            }
        }
        resetDrive()
        Toast.makeText(this, note, Toast.LENGTH_LONG).show()
    }

    private fun startReplay() {
        val now = SystemClock.uptimeMillis()
        pad.cancel()
        stopCollection()
        val trace = board.replay?.trace ?: if (board.drive.started) {
            board.drive.finish(now)
        } else Trace.tutorial()
        val lanes = mutableListOf(Lane(Raw()), Lane(OneEuro()))
        replayFusion = null
        board.showFusion = false
        runProfile?.let { p ->
            lanes.add(Lane(newFilter(p)))
            motionProfile?.takeIf { trace.samples.any { it.motion != null } }?.let { paired ->
                val trial = FusionRun(withMotion(newFilter(p), paired))
                replayFusion = trial
                lanes.add(Lane(trial))
            }
        }
        board.replay = Replay(trace, lanes)
        board.clearTracks()
        board.ended = false
        plot.clear()
        replayStart = now
        refreshControls()
        schedule()
    }

    private fun onSample(t: Long, stick: Stick, event: Contact) {
        if (!active || board.ended || board.replay != null || fitting != null) return
        val cal = board.calibration
        if (!collecting) {
            if (event != Contact.DOWN) return
            motion.start()
            metrics.start()
            board.onFrameDrawn = metrics::onDraw
            collecting = true
        }
        // Historical MOVE times are also Android uptime. Match before record() rebases them.
        val matched = motion.atTouch(t)
        metrics.onTouch(t)
        if (cal != null) {
            cal.record(t, stick, event, matched)
            if (event == Contact.UP || event == Contact.CANCEL) stopCollection()
        } else {
            val started = board.drive.started
            board.drive.record(t, stick, event, matched)
            if (!started && board.drive.started) refreshControls()
        }
        schedule()
    }

    private fun stopCollection() {
        if (!collecting) return
        collecting = false
        board.onFrameDrawn = null
        val source = when {
            board.calibration != null -> "Calibration · last contact"
            mode == SteeringMode.RAW -> "Raw drive"
            else -> "${mode.label} drive · $level%"
        }
        metrics.stop()
        motion.stop()
        val fusion = liveFusion?.takeIf { it.samples > 0 && board.calibration == null }?.let {
            "\nMotion changed ${it.corrected}/${it.samples} samples; others used touch."
        }.orEmpty()
        lastReport = "$source\n${metrics.report()}\n${motion.report()}$fusion"
    }

    private fun showReport() {
        val message = buildString {
            appendLine(if (fastRefresh) "Requested: highest refresh rate" else "Requested: closest to 60 Hz")
            appendLine(if (motionProfile == null) "Touch only · no reliable motion fit"
                else "Experimental motion available · falls back to touch")
            retry?.let { appendLine("\n$it") }
            val quality = profile?.quality
            if (quality == null) {
                appendLine("\nRaw and One Euro available. Calibrate for Personalized.")
            } else {
                appendLine(if (retry != null) "\nEarlier calibration kept for this session." else "\nSession profile")
                appendLine("Usable windows: ${quality.holds} hold, ${quality.turns} sweep")
                appendLine(String.format(Locale.US, "Jitter %.3f, deflection %.3f stick radii",
                    quality.jitter, quality.deflection))
                appendLine(peak?.let { String.format(Locale.US, "Repeatable hold variation: %.1f Hz", it.hz) }
                    ?: "No consistent hold frequency detected")
            }
            appendLine()
            append(lastReport ?: "Drive or calibrate to collect device measurements.")
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Device report")
            .setMessage(message)
            .setPositiveButton("Close", null)
            .setNeutralButton(if (fastRefresh) "Use 60 Hz" else "Use highest") { _, _ ->
                fastRefresh = !fastRefresh
                metrics.requestRefresh(fastRefresh)
            }
        if (profile != null) {
            dialog.setNegativeButton("Delete profile") { _, _ ->
                profile = null
                motionProfile = null
                peak = null
                mode = SteeringMode.RAW
                retry = null
                lastReport = null
                level = 100
                slider.progress = level
                resetDrive()
            }
        }
        reportDialog = dialog.show().apply { setOnDismissListener { reportDialog = null } }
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
            fitting != null -> return
            cal != null -> {
                val ms = cal.progress(now)
                board.elapsed = ms
                if (ms == Calibration.TOTAL_MS) {
                    completeCalibration(cal)
                    return
                }
                pad.target = Calibration.cueAt(ms).target(ms % Calibration.PHASE_MS)
                pad.invalidate()
                board.keepScreenOn = pad.held
                if (pad.held) schedule()
            }
            comparison != null -> {
                comparison.seekForward(now - replayStart)
                board.showFusion = (replayFusion?.corrected ?: 0) > 0
                board.elapsed = comparison.positionMs
                plot.append(board.elapsed, comparison.lanes, board.showFusion)
                pad.demo = comparison.lanes.first().stick
                pad.invalidate()
                board.ended = comparison.ended
                if (!board.ended) schedule() else {
                    plot.showResult(comparison.lanes)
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
                    stopCollection()
                    refreshControls()
                } else schedule()
            }
        }
        board.invalidate()
    }

    override fun onResume() {
        super.onResume()
        metrics.requestRefresh(fastRefresh)
        active = true
        schedule()
    }

    override fun onPause() {
        reportDialog?.dismiss()
        pad.cancel()
        stopCollection()
        active = false
        board.keepScreenOn = false
        board.removeCallbacks(frame)
        tracing = false
        if (board.replay != null || board.drive.started || fitting != null) resetDrive()
        super.onPause()
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }
}
