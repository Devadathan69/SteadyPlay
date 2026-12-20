package dev.steadyplay

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.hardware.display.DisplayManager
import dev.steadyplay.profile.PlayerSettings
import dev.steadyplay.profile.ProfileSlot
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.*
import android.widget.*
import dev.steadyplay.capture.MotionSource
import dev.steadyplay.capture.TiltSource
import dev.steadyplay.course.*
import dev.steadyplay.filter.*
import dev.steadyplay.input.*
import dev.steadyplay.tilt.*
import dev.steadyplay.performance.DeviceMetrics
import dev.steadyplay.performance.MovementExport
import dev.steadyplay.ultra.PlaySession
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.abs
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
    private var tiltDriving = false
    private var smoothTilt = 0f
    private var lastTiltFrame = 0L
    private lateinit var driveMode: Button
    private lateinit var board: Board
    private lateinit var pad: Joystick
    private lateinit var assist: Button
    private lateinit var replay: Button
    private lateinit var guide: Button
    private lateinit var tiltGuide: Button
    private lateinit var reset: Button
    private lateinit var device: Button
    private lateinit var caption: TextView
    private lateinit var liveLegend: LinearLayout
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
    private lateinit var tilt: TiltSource
    private var tiltCalibration: TiltCalibration? = null
    private var tiltStarted = 0L
    private var tiltCue = -1
    private var tiltProfile: TiltProfile? = null
    private lateinit var metrics: DeviceMetrics
    private var collecting = false
    private var fastRefresh = false
    private var preferredHz: Float? = null
    private var displayTrial: DisplayTrial? = null
    private var trialTextSeconds = -1
    private var lastDisplayCheck: String? = null
    private var lastReport: String? = null
    private var reportDialog: Dialog? = null
    private lateinit var course: Button
    private lateinit var hand: Button
    private lateinit var hint: TextView
    private lateinit var body: LinearLayout
    private lateinit var controls: LinearLayout
    private lateinit var padFrame: FrameLayout
    private lateinit var preferences: PlayerSettings
    private var stacked = false
    private var layout = CourseLayout.SWITCHBACK
    private var slot: ProfileSlot? = null
    private var loadGeneration = 0
    private var analysis: Future<*>? = null
    private var summary: ReplayInsights? = null
    private var analysisFailed = false
    private var savedTouch = false
    private var loadingProfile = false
    private val rotations = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (active && currentSlot() != slot) bindSlot()
        }
    }
    private var replayStart = 0L
    private var tracing = false
    private var active = false
    private var preservingForExport = false
    private var level = 100
    private var mode = SteeringMode.RAW
    private val dp get() = resources.displayMetrics.density
    private fun px(value: Int) = (dp * value).roundToInt()
    private fun rowParams(w: Int, h: Int, weight: Float = 0f) =
        LinearLayout.LayoutParams(if (w < 0) w else px(w), if (h < 0) h else px(h), weight)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        motion = MotionSource(this)
        tilt = TiltSource(this)
        metrics = DeviceMetrics(this)
        val compact = resources.configuration.screenWidthDp < 480
        val debug = applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
        preferences = PlayerSettings(this, isolated = debug && intent.getBooleanExtra("dev.steadyplay.qa.ISOLATED", false))
        stacked = resources.configuration.screenHeightDp > resources.configuration.screenWidthDp
        fastRefresh = preferences.fast
        layout = if (preferences.precision) CourseLayout.PRECISION else CourseLayout.SWITCHBACK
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
            text = "SteadyPlay"
            typeface = Typeface.create("sans-serif-black", Typeface.ITALIC)
            letterSpacing = -.035f
            setTextColor(Palette.TEXT)
            setSingleLine()
            setAutoSizeTextTypeUniformWithConfiguration(12, 23, 1, 2)
        }
        course = button("Switchback") {
            if (board.drive.started || board.calibration != null || board.replay != null) return@button
            preferences.precision = !preferences.precision
            layout = if (preferences.precision) CourseLayout.PRECISION else CourseLayout.SWITCHBACK
            resetDrive()
        }
        hand = button("Left") { switchHand() }
        val short = compact || resources.configuration.screenWidthDp < 655
        if (stacked) {
            val identity = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            identity.addView(title, rowParams(0, 48, 1f))
            identity.addView(course, rowParams(if (compact) 111 else 144, 48))
            identity.addView(hand, rowParams(if (compact) 86 else 110, 48))
            root.addView(identity, rowParams(-1, 50))
        } else {
            if (!short) toolbar.addView(title, rowParams(0, 48, 1f))
            toolbar.addView(course, rowParams(0, 48, if (short) 1.28f else .92f))
            toolbar.addView(hand, rowParams(0, 48, if (short) 1f else .7f))
        }
        device = button("Device") { showReport() }
        device.contentDescription = "Device report, movement logs, refresh and saved profile settings"
        guide = button("Calibrate") { toggleCalibration() }
        tiltGuide = button("Tilt setup") {
            if (tiltCalibration != null) cancelTiltCalibration("Tilt setup cancelled.") else startTiltCalibration()
        }
        driveMode = button("Touch drive") {
            if (!tiltDriving && !tilt.start()) {
                Toast.makeText(this, "Tilt sensor unavailable. Use touch drive on this device.", Toast.LENGTH_LONG).show()
                return@button
            }
            tiltDriving = !tiltDriving
            smoothTilt = 0f
            lastTiltFrame = 0L
            if (!tiltDriving) tilt.stop()
            resetDrive()
        }
        replay = button("Demo", true) { startReplay() }
        reset = button("Reset") { resetDrive() }
        val stretch = stacked || short
        toolbar.addView(device, if (stretch) rowParams(0, 48, .88f) else rowParams(78, 48))
        toolbar.addView(guide, if (stretch) rowParams(0, 48, 1f) else rowParams(96, 48))
        toolbar.addView(tiltGuide, if (stretch) rowParams(0, 48, 1.18f) else rowParams(112, 48))
        toolbar.addView(driveMode, if (stretch) rowParams(0, 48, 1.1f) else rowParams(110, 48))
        toolbar.addView(replay, if (stretch) rowParams(0, 48, 1f) else rowParams(88, 48))
        toolbar.addView(reset, if (stretch) rowParams(0, 48, .79f) else rowParams(72, 48))
        root.addView(toolbar, rowParams(-1, if (stacked) 51 else 56))

        body = LinearLayout(this).apply {
            // The profile follows the physical hand even when the phone's locale is RTL.
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            isMotionEventSplittingEnabled = false
            if (stacked) orientation = LinearLayout.VERTICAL
        }
        controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = rounded(Palette.PANEL)
            setPadding(px(8), px(5), px(8), px(4))
        }
        assist = button("Assist off") {
            if (board.ended && board.replay != null) {
                showResults()
            } else {
                mode = nextMode()
                resetDrive()
            }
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
        padFrame = FrameLayout(this)
        padFrame.addView(pad)
        controls.addView(padFrame, rowParams(-1, 0, 1f))
        controls.addView(caption, rowParams(-1, 24))
        plot = ComparisonPlot(this)
        bottom = FrameLayout(this)
        bottom.addView(slider, FrameLayout.LayoutParams(-1, -1))
        bottom.addView(plot, FrameLayout.LayoutParams(-1, -1))
        hint = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(Palette.TEXT)
            setSingleLine()
            setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, 2)
        }
        bottom.addView(hint, FrameLayout.LayoutParams(-1, -1))
        liveLegend = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            for (lane in SteeringMode.entries.take(3)) {
                addView(TextView(this@MainActivity).apply {
                    text = if (lane == SteeringMode.PERSONALIZED) "Model" else lane.label
                    gravity = Gravity.CENTER
                    setSingleLine()
                    setTextColor(lane.color)
                    setAutoSizeTextTypeUniformWithConfiguration(9, 13, 1, 2)
                    setPadding(px(2), 0, px(2), 0)
                }, rowParams(0, -1, 1f))
            }
        }
        bottom.addView(liveLegend, FrameLayout.LayoutParams(-1, -1))
        controls.addView(bottom, rowParams(-1, 48))
        board = Board(this)
        root.addView(body, rowParams(-1, 0, 1f))
        setContentView(root)
        arrangeControls()
        resetDrive()
    }

    private fun arrangeControls() {
        val right = preferences.right
        hand.text = if (right) "Right hand" else "Left hand"
        hand.contentDescription = "${hand.text}. Tap to move the stick to the opposite hand"
        body.removeAllViews()
        if (stacked) {
            body.addView(board, rowParams(-1, 0, .43f))
            body.addView(controls, rowParams(-1, 0, .57f).apply { topMargin = px(6) })
        } else {
            val panel = rowParams(0, -1, .30f)
            val field = rowParams(0, -1, .70f).apply { if (right) rightMargin = px(8) else leftMargin = px(8) }
            if (right) body.addView(board, field)
            body.addView(controls, panel)
            if (!right) body.addView(board, field)
        }
        val padWidth = if (stacked) px((resources.configuration.screenWidthDp * .68f).toInt()) else -1
        pad.layoutParams = FrameLayout.LayoutParams(padWidth, -1,
            if (right) Gravity.END else Gravity.START)
    }

    private fun rounded(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = 14f * dp
        setStroke(px(1), if (color == Palette.LIME) Palette.LIME else 0xFF304049.toInt())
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
        val driveLayout = if (tiltDriving) CourseLayout.TILT else layout
        runProfile = if (tiltDriving) null else profile
        liveFusion = null
        val filter = if (tiltDriving) Raw() else when (mode) {
            SteeringMode.RAW -> Raw()
            SteeringMode.ONE_EURO -> Blend(OneEuro(), level / 100f)
            SteeringMode.PERSONALIZED -> Blend(newLiveFilter(checkNotNull(runProfile)), level / 100f)
            SteeringMode.FUSION -> {
                val combined = withMotion(newLiveFilter(checkNotNull(runProfile)), checkNotNull(motionProfile))
                Blend(FusionRun(combined).also { liveFusion = it }, level / 100f)
            }
        }
        board.mode = if (tiltDriving || level == 0) SteeringMode.RAW else mode
        val references = buildList {
            if (!tiltDriving) {
                add(Lane(Raw(), driveLayout, measureFilter = true))
                add(Lane(OneEuro(), driveLayout, measureFilter = true))
                runProfile?.let { add(Lane(newLiveFilter(it), driveLayout, measureFilter = true)) }
            }
        }
        val appliedStrength = if (board.mode == SteeringMode.RAW) 0 else level
        board.drive = Drive(Lane(TimedFilter(filter, metrics), driveLayout), references, board.mode.ordinal, appliedStrength)
    }

    /** Default tilt is deliberately simple; a successful setup replaces it with the fitted profile. */
    private fun tiltSteering(roll: Float): Float {
        tiltProfile?.let { return it.steering(roll) }
        val raw = (roll / .62f).coerceIn(-1f, 1f)
        val magnitude = abs(raw)
        if (magnitude <= .055f) return 0f
        return if (raw < 0f) -(magnitude - .055f) / .945f else (magnitude - .055f) / .945f
    }

    /** The rover advances continuously; roll supplies only its left/right steering component. */
    private fun recordTiltDrive(now: Long) {
        if (!tiltDriving || board.drive.closed || board.replay != null || board.calibration != null ||
            tiltCalibration != null || fitting != null || board.ended) return
        val roll = tilt.roll() ?: run {
            if (board.drive.started) {
                board.drive.finish(now)
                board.ended = true
                tilt.stop()
                refreshControls()
            }
            return
        }
        val dt = if (lastTiltFrame == 0L) 0L else (now - lastTiltFrame).coerceIn(0L, 50L)
        lastTiltFrame = now
        val target = tiltSteering(roll) * .72f
        val alpha = if (dt == 0L) 1f else (1.0 - kotlin.math.exp(-dt / 75.0)).toFloat()
        smoothTilt += alpha * (target - smoothTilt)
        val input = Stick.normalized(smoothTilt, -.58f)
        val first = !board.drive.started
        board.drive.record(now, input, if (first) Contact.DOWN else Contact.MOVE)
        if (first) refreshControls()
    }

    private fun refreshControls() {
        val cal = board.calibration != null
        val imuCal = tiltCalibration != null
        val comparing = board.replay != null
        val overview = comparing && board.ended
        val locked = loadingProfile || cal || imuCal || comparing || board.drive.started
        val filtered = !tiltDriving && mode != SteeringMode.RAW
        driveMode.text = if (tiltDriving) "Tilt drive" else "Touch drive"
        driveMode.contentDescription = "${driveMode.text}. Tap to switch driving controls."
        driveMode.isEnabled = !loadingProfile && !cal && !imuCal && !comparing
        device.isEnabled = !locked || board.ended || (comparing && displayTrial == null)
        device.alpha = if (device.isEnabled) 1f else .45f
        val shownCourse = board.replay?.trace?.layout ?: if (tiltDriving) CourseLayout.TILT else layout
        course.text = shownCourse.label + "  ⇄"
        course.contentDescription = "${shownCourse.label} course. Switch difficulty before starting"
        for (option in listOf(hand, course)) {
            option.isEnabled = !locked && !tiltDriving
            option.alpha = if (option.isEnabled) 1f else .52f
        }
        assist.isEnabled = (!tiltDriving && !locked) || (overview && summary != null)
        assist.alpha = if (assist.isEnabled) 1f else .72f
        assist.setTextColor(if (overview && summary != null) Palette.LIME else Palette.TEXT)
        assist.text = when {
            loadingProfile -> "Checking saved profile"
            fitting != null -> "Fitting touch model…"
            cal -> "Touch capture"
            overview && analysisFailed -> "No signal report"
            overview && summary == null -> "Calculating…"
            overview -> "Compare results  ›"
            displayTrial != null -> "Display check"
            comparing -> "Replay"
            tiltDriving -> "Tilt drive"
            filtered -> "${mode.label} · $level%"
            else -> "Assist off · Raw"
        }
        assist.contentDescription = if (locked) assist.text else "${assist.text}. Tap for ${nextMode().label}."
        board.keepScreenOn = !loadingProfile && locked && !board.ended && (!cal || pad.held)
        pad.isEnabled = (cal || !tiltDriving) && !loadingProfile && !comparing && !imuCal && !board.ended && fitting == null
        val showPad = if (overview || (tiltDriving && !cal)) View.GONE else View.VISIBLE
        if (padFrame.visibility != showPad) {
            padFrame.visibility = showPad
            bottom.layoutParams = if (overview) rowParams(-1, 0, 1f) else rowParams(-1, 48)
        }
        guide.text = if (cal) "Cancel" else if (profile == null) "Calibrate" else "Recalibrate"
        guide.isEnabled = !loadingProfile && !comparing && !imuCal && !tiltDriving
        guide.alpha = if (guide.isEnabled) 1f else .45f
        tiltGuide.text = if (imuCal) "Cancel tilt" else "Tilt setup"
        tiltGuide.isEnabled = !loadingProfile && !comparing && !cal && (!board.drive.started || tiltDriving)
        tiltGuide.alpha = if (tiltGuide.isEnabled) 1f else .45f
        replay.isEnabled = !loadingProfile && !cal && !imuCal && displayTrial == null && (!tiltDriving || board.drive.started || comparing)
        replay.alpha = if (replay.isEnabled) 1f else .45f
        reset.isEnabled = !loadingProfile
        replay.text = when {
            displayTrial != null -> "Testing"
            comparing -> "Restart"
            board.drive.started -> "Replay"
            else -> "Demo"
        }
        reset.text = when {
            displayTrial != null -> "Stop"
            comparing -> "Drive"
            else -> "Reset"
        }
        val livePaths = !tiltDriving && board.showLivePaths && !comparing && !cal && board.drive.started
        slider.visibility = if (filtered && !comparing && !cal && !livePaths) View.VISIBLE else View.INVISIBLE
        plot.visibility = if (comparing) View.VISIBLE else View.GONE
        slider.isEnabled = !locked
        liveLegend.visibility = if (livePaths) View.VISIBLE else View.GONE
        liveLegend.getChildAt(2).visibility = if (runProfile != null) View.VISIBLE else View.GONE
        hint.visibility = if (!comparing && !livePaths && (!filtered || cal || imuCal)) View.VISIBLE else View.GONE
        hint.text = when {
            cal -> "Lift to pause"
            imuCal -> "Use Cancel tilt to stop setup"
            tiltDriving -> "Tilt left and right to steer"
            board.drive.started -> "Lift to stop"
            profile == null -> "Calibrate for personal steering"
            else -> "Tap assist to change steering"
        }
        caption.text = when {
            fitting != null -> "Learning your steering…"
            cal -> "Follow the gold ring"
            imuCal -> "Tilt setup · ${TiltCalibration.cueAt((SystemClock.uptimeMillis() - tiltStarted).coerceAtLeast(0L)).prompt}"
            overview -> if (board.replay?.trace?.isTutorial == true) "Scripted  ·  Full strength" else "Your run  ·  Full strength"
            displayTrial != null -> "Warm-up  ·  30 s"
            comparing -> "Horizontal input  ·  2 s"
            livePaths -> if (runProfile != null) "Live paths · Full strength" else "Calibrate to add the model"
            board.drive.started && tiltDriving -> if (tiltProfile == null) "Tilt steering · Standard mapping" else "Tilt steering · Personalized mapping"
            board.drive.started -> "Reset to change assist"
            retry != null -> if (profile == null) "Retry · Raw or One Euro" else "Retry · Prior profile kept"
            mode == SteeringMode.FUSION -> "Experimental · Touch fallback"
            mode == SteeringMode.PERSONALIZED -> when {
                savedTouch -> "Saved touch profile"
                motionProfile != null -> "Tap above for motion assist"
                else -> "Touch only · Strength $level%"
            }
            mode == SteeringMode.ONE_EURO && profile != null -> "Tap above for Personalized"
            filtered -> "Strength   $level%"
            else -> "Tap above for One Euro"
        }
        board.invalidate()
        pad.invalidate()
    }

    private fun resetDrive() {
        cancelTiltCalibration()
        smoothTilt = 0f
        lastTiltFrame = 0L
        if (displayTrial != null) {
            board.onFrameDrawn = null
            metrics.stop()
            displayTrial = null
        }
        pad.cancel()
        stopCollection()
        fitting?.cancel(true)
        fitting = null
        clearAnalysis()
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
        pad.assisted = null
        if (active && tiltDriving) tilt.start()
        refreshControls()
        schedule()
    }

    private fun toggleCalibration() {
        val starting = board.calibration == null
        resetDrive()
        if (starting) {
            loadGeneration++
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
                savedTouch = false
                if (level == 0) {
                    level = 100
                    slider.progress = level
                }
                saveCurrentIfEnabled()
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

    /** Independent setup for host games that map device tilt to a steering axis. */
    private fun startTiltCalibration() {
        if (board.drive.started && tiltDriving) resetDrive()
        if (board.drive.started || board.calibration != null || board.replay != null || fitting != null) return
        tilt.stop()
        val capture = TiltCalibration()
        val startNs = SystemClock.elapsedRealtimeNanos()
        if (!tilt.start { ns, value -> if (ns >= startNs) capture.record((ns - startNs) / 1_000_000L, value) }) {
            Toast.makeText(this, "Tilt sensor unavailable. Use touch drive on this device.", Toast.LENGTH_LONG).show()
            return
        }
        tiltCalibration = capture
        tiltStarted = SystemClock.uptimeMillis()
        tiltCue = -1
        board.tiltPrompt = TiltCue.NEUTRAL.prompt
        board.tiltProgress = 0L
        board.tiltRollDegrees = null
        refreshControls()
        schedule()
    }

    private fun cancelTiltCalibration(message: String? = null) {
        if (tiltCalibration == null) return
        tiltCalibration = null
        tilt.stop()
        tiltCue = -1
        board.tiltPrompt = null
        board.tiltProgress = 0L
        board.tiltRollDegrees = null
        if (tiltDriving && active) tilt.start()
        refreshControls()
        schedule()
        message?.let { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
    }

    private fun completeTiltCalibration(calibration: TiltCalibration) {
        tilt.stop()
        tiltCalibration = null
        tiltCue = -1
        board.tiltPrompt = null
        board.tiltProgress = 0L
        board.tiltRollDegrees = null
        if (tiltDriving && active) tilt.start()
        val result = fitTilt(calibration.samples)
        val message = when (result) {
            is TiltFitResult.Success -> {
                tiltProfile = result.profile
                "Tilt steering profile ready. It is separate from touch assist."
            }
            is TiltFitResult.Retry -> result.reason
        }
        refreshControls()
        schedule()
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun startReplay() {
        if (tiltCalibration != null) return
        tilt.stop()
        val now = SystemClock.uptimeMillis()
        pad.cancel()
        stopCollection()
        val trace = board.replay?.trace ?: if (board.drive.started) {
            board.drive.finish(now)
        } else Trace.tutorial(layout)
        clearAnalysis()
        val lanes = mutableListOf(Lane(Raw(), trace.layout), Lane(OneEuro(), trace.layout))
        replayFusion = null
        board.showFusion = false
        runProfile?.let { p ->
            lanes.add(Lane(newLiveFilter(p), trace.layout))
            motionProfile?.takeIf { trace.samples.any { it.motion != null } }?.let { paired ->
                val trial = FusionRun(withMotion(newLiveFilter(p), paired))
                replayFusion = trial
                lanes.add(Lane(trial, trace.layout))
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
        if (tiltDriving && board.calibration == null) return
        if (!active || board.ended || board.replay != null || fitting != null) return
        val cal = board.calibration
        if (!collecting) {
            if (event != Contact.DOWN) return
            loadGeneration++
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

    @Suppress("DEPRECATION")
    private fun currentSlot() = ProfileSlot(
        if (preferences.right) Grip.RIGHT else Grip.LEFT,
        window.decorView.display?.rotation ?: windowManager.defaultDisplay.rotation
    )

    private fun switchHand() {
        if (board.drive.started || board.calibration != null || board.replay != null) return
        preferences.right = !preferences.right
        arrangeControls()
        bindSlot()
    }

    private fun clearSession() {
        loadGeneration++
        profile = null
        runProfile = null
        savedTouch = false
        motionProfile = null
        peak = null
        mode = SteeringMode.RAW
        retry = null
        lastReport = null
        level = 100
        slider.progress = level
        resetDrive()
    }

    /** A calibration belongs to the hand and orientation it was captured with. */
    private fun bindSlot() {
        reportDialog?.dismiss()
        loadingProfile = preferences.remember
        clearSession()
        val key = currentSlot()
        slot = key
        val shared = if (intent.getBooleanExtra("dev.steadyplay.qa.ISOLATED", false)) null
            else PlaySession.matching(key.grip, key.rotation)
        if (shared != null) {
            loadingProfile = false
            profile = shared
            mode = SteeringMode.PERSONALIZED
            resetDrive()
            return
        }
        val generation = loadGeneration
        preferences.load(key) { restored ->
            if (isDestroyed || isFinishing || generation != loadGeneration || key != slot) return@load
            loadingProfile = false
            if (restored == null || key != currentSlot()) {
                refreshControls()
                return@load
            }
            profile = restored
            savedTouch = true
            mode = SteeringMode.PERSONALIZED
            resetDrive()
        }
    }

    private fun notifyPlayer(note: String) {
        if (!isFinishing && !isDestroyed && active) Toast.makeText(this, note, Toast.LENGTH_LONG).show()
    }

    private fun saveCurrentIfEnabled() {
        val key = slot ?: return
        val current = profile ?: return
        if (current === PlaySession.matching(key.grip, key.rotation)) return // Shared only for this play session.
        preferences.save(key, current) { success ->
            if (key != slot || current !== profile || !preferences.remember || isDestroyed) return@save
            savedTouch = success
            if (!success) notifyPlayer("Profile works for this session. Saving failed.")
            refreshControls()
        }
    }

    private fun show(panel: Panel) {
        if (isFinishing || isDestroyed || !active) return
        reportDialog?.dismiss()
        reportDialog = panel
        panel.setOnDismissListener { if (reportDialog === panel) reportDialog = null }
        panel.show()
    }

    private fun askToSave() {
        show(Panel(this, "Save on this phone?", "Personal device only").apply {
            detail("Save fitted touch parameters for each hand and screen orientation. They stay in private app storage and load automatically when you return.")
            detail("Touch recordings and motion readings stay in memory. Use session mode on shared or competition phones. You can turn saving off to erase all saved profiles.")
            action("Enable local saving") {
                preferences.setRemember(true) { ok ->
                    if (!ok) notifyPlayer("Erase the previous files before enabling saving.")
                    else if (preferences.remember) notifyPlayer("Profile saving enabled for this phone.")
                }
                saveCurrentIfEnabled()
            }
        })
    }

    private fun askToForget(all: Boolean) {
        val key = slot ?: return
        show(Panel(this, if (all) "Remove saved profiles?" else "Delete this profile?", "Profile controls").apply {
            detail(if (all) "This turns off saving, clears the current session and removes profiles for both hands and all orientations."
                else "This removes the current hand and orientation profile and clears this run. You can calibrate again.")
            action(if (all) "Turn off and erase all" else "Confirm deletion") {
                if (all || PlaySession.matching(key.grip, key.rotation) != null) PlaySession.clear()
                clearSession()
                val done: (Boolean) -> Unit = { ok ->
                    val message = when {
                        ok -> "Profile removed"
                        all -> "Erase incomplete. In Device, retry erasing saved profiles."
                        else -> "Could not erase this file. Use Device to erase all profiles."
                    }
                    notifyPlayer(message)
                }
                if (all) preferences.setRemember(false, done) else preferences.forget(key, done)
            }
        })
    }

    private fun showReport() {
        val session = profile
        val measured = lastReport
        show(Panel(this, "Controls & device", "SteadyPlay   /   Settings").apply {
            heading("Live movement")
            detail("Raw, One Euro and Personalized (after calibration) use the same input. The colored paths show full-strength comparisons; the white rover uses the selected assist.")
            if (!board.drive.started && board.replay == null) {
                action(if (board.showLivePaths) "Hide live paths" else "Show live paths") {
                    board.showLivePaths = !board.showLivePaths
                    refreshControls()
                }
            }
            if (board.drive.hasMovementLog) action("Save movement CSV…") { saveMovement() }
            detail("Logs stay in memory until you save. Finish the drive or tap Replay to save the comparison.")
            heading("Touch profile")
            val side = if (preferences.right) "Right hand" else "Left hand"
            detail("$side  ·  " + if (preferences.remember) "Local saving enabled" else "Session only")
            if (session != null && session === PlaySession.touch?.profile) detail("Using your shared lab fit for this play session only.")
            if (session == null) {
                detail("Follow the six calibration cues to enable personalized steering. Choose your hand and orientation first.")
            } else {
                val q = session.quality
                detail(String.format(Locale.US, "%d hold windows  ·  %d sweep windows\nJitter %.3f  ·  Deflection %.3f stick radii",
                    q.holds, q.turns, q.jitter, q.deflection))
                peak?.let { detail(String.format(Locale.US, "Repeatable hold variation %.1f Hz", it.hz)) }
                detail(if (motionProfile == null) "Touch only. No reliable motion fit for this session."
                    else "Experimental motion is available. Unreliable or missing readings use touch.")
            }
            retry?.let { detail(it) }
            when {
                preferences.erasePending -> action("Retry erasing saved profiles") { askToForget(true) }
                preferences.remember -> action("Turn off saving and erase profiles") { askToForget(true) }
                else -> action("Remember profiles on this phone…") { askToSave() }
            }
            if (session != null) action("Delete current profile…") { askToForget(false) }
            heading("Tilt steering (IMU)")
            val tiltSession = tiltProfile
            if (tiltSession == null) {
                detail("No tilt profile yet. Use Tilt setup from the rover toolbar. The profile is separate from touch steering.")
            } else {
                val q = tiltSession.quality
                detail(String.format(Locale.US, "Ready · %d neutral / %d left / %d right readings\nLinear fit RMSE %.3f · dead zone %.3f stick units",
                    q.neutralSamples, q.leftSamples, q.rightSamples, q.rmse, tiltSession.deadZone))
            }
            heading("Display")
            detail(when {
                preferredHz != null -> "Requesting ${preferredHz?.roundToInt()} Hz for this session."
                fastRefresh -> "Requesting the highest same-resolution rate."
                else -> "Requesting the mode closest to 60 Hz."
            })
            action(if (fastRefresh || preferredHz != null) "Request 60 Hz" else "Request highest refresh rate") {
                setDisplayMode(!fastRefresh && preferredHz == null)
            }
            val rates = metrics.rates()
            if (preferredHz != null) action("Request highest refresh rate") { setDisplayMode(true) }
            for (rate in rates) if (rate > 61f && rate != rates.lastOrNull() && rate != preferredHz) {
                action("Try ${rate.roundToInt()} Hz for this session") { setDisplayMode(false, rate) }
            }
            heading("Display check")
            detail("30 s warm-up, then 60 s of the same two-lane Switchback demo. Measures drawing performance without touch or sensor data. Stop cancels the check.")
            if (board.replay == null && !board.drive.started) {
                action("Run 90 s display check") { startDisplayCheck() }
            } else detail("Return to Drive or Reset first to keep your results.")
            lastDisplayCheck?.let { report ->
                detail(report)
                copy("Copy display check", report)
            }
            heading("Last measurement")
            detail(measured ?: "Drive or calibrate to measure your phone.")
            if (measured != null) {
                detail("Event to draw is a software estimate. It does not measure when the screen emits light.")
                copy("Copy device report", measured)
            }
            heading("How to play")
            detail("Drag up, turn right at the bend and steer through all five openings. Precision adds two course corrections. Lift to stop. A cyan ring shows the assisted input. Reset to change course, hand or steering mode.")
            detail("Demo uses a scripted recording. Replay uses your own touches with independent full-strength filters for comparison. Motion appears only when it changes a sample.")
        })
    }

    private fun setDisplayMode(fast: Boolean, rate: Float? = null) {
        preferredHz = rate
        fastRefresh = fast
        if (rate == null) preferences.fast = fast
        metrics.requestRefresh(fast, rate)
        notifyPlayer("Display preference updated. Reopen Device for the display check.")
    }

    private fun startDisplayCheck() {
        resetDrive()
        val trial = DisplayTrial(SystemClock.uptimeMillis())
        displayTrial = trial
        trialTextSeconds = -1
        board.replay = trial.replay
        plot.clear()
        refreshControls()
        schedule()
    }

    private fun renderTrial(trial: DisplayTrial, now: Long) {
        val measuring = trial.measuring
        trial.advance(now)
        if (trial.complete) {
            resetDrive()
            val report = "Switchback  /  Simulated input  /  60 s\n" + metrics.report(displayOnly = true)
            lastDisplayCheck = report
            show(Panel(this, "Display check", "Completed   /   60 seconds").apply {
                detail(report)
                detail("Repeat three times per mode. Compare the measured frame rates. Test touch response separately during a live drive.")
                copy("Copy display check", report)
            })
            return
        }
        if (!measuring && trial.measuring) {
            metrics.start()
            board.onFrameDrawn = metrics::onDraw
        }
        if (trial.remainingSeconds != trialTextSeconds) {
            trialTextSeconds = trial.remainingSeconds
            caption.text = (if (trial.measuring) "Measuring" else "Warm-up") + "  ·  $trialTextSeconds s"
        }
        val lap = trial.replay
        if (board.replay !== lap) {
            board.replay = lap
            board.clearTracks()
            plot.clear()
        }
        board.elapsed = lap.positionMs
        plot.append(lap.positionMs, lap.lanes, false)
        pad.demo = lap.lanes.first().stick
        pad.invalidate()
        board.invalidate()
        schedule()
    }

    private fun clearAnalysis() {
        analysis?.cancel(true)
        analysis = null
        summary = null
        board.insights = null
        analysisFailed = false
    }

    private fun analyze(replay: Replay) {
        val touch = runProfile
        val paired = motionProfile.takeIf { board.showFusion }
        val courses = replay.lanes.take(if (paired == null) 3 else 4).map { it.display }
        analysis = worker.submit {
            val result = try {
                val filters = mutableListOf<SteeringFilter>(Raw(), OneEuro())
                touch?.let { p ->
                    filters.add(newLiveFilter(p))
                    paired?.let { filters.add(withMotion(newLiveFilter(p), it)) }
                }
                ReplayInsights.analyze(replay.trace, filters, courses)
            } catch (_: java.util.concurrent.CancellationException) {
                return@submit
            } catch (e: RuntimeException) {
                android.util.Log.w("SteadyPlay", "Replay analysis failed", e)
                null
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || replay !== board.replay || !board.ended) return@runOnUiThread
                summary = result
                analysisFailed = result == null
                board.insights = result
                plot.turnMarkersMs = result?.turnMarkersMs.orEmpty()
                refreshControls()
            }
        }
    }

    private fun showResults() {
        val replay = board.replay ?: return
        val report = summary ?: return
        show(Panel(this, "Steering comparison", replay.trace.layout.label + "   /   Results").apply {
            if (board.drive.hasMovementLog) action("Save movement CSV…") { saveMovement() }
            results(replay, report)
        })
    }

    private fun saveMovement() {
        val snapshot = board.drive.movementLog() ?: return
        preservingForExport = true
        MovementExport.save(this, snapshot, "steadyplay-rover.csv")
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
        displayTrial?.let {
            renderTrial(it, now)
            return
        }
        tiltCalibration?.let { calibration ->
            val elapsed = (now - tiltStarted).coerceAtLeast(0L)
            val roll = tilt.roll()
            if (elapsed >= TiltCalibration.TOTAL_MS) {
                completeTiltCalibration(calibration)
                return
            }
            val cue = (elapsed / TiltCalibration.PHASE_MS).toInt()
            if (cue != tiltCue) {
                tiltCue = cue
                refreshControls()
            }
            board.elapsed = elapsed
            board.tiltProgress = elapsed
            board.tiltPrompt = TiltCalibration.cueAt(elapsed).prompt
            board.tiltRollDegrees = roll?.let { Math.toDegrees(it.toDouble()).toFloat() }
            board.keepScreenOn = true
            board.invalidate()
            schedule()
            return
        }
        val cal = board.calibration
        val run = board.drive
        val comparison = board.replay
        if (tiltDriving && cal == null && comparison == null) recordTiltDrive(now)
        if (tiltDriving && cal == null && comparison == null && !run.started) schedule()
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
            comparison != null && !board.ended -> {
                comparison.seekForward(now - replayStart)
                board.showFusion = (replayFusion?.corrected ?: 0) > 0
                board.elapsed = comparison.positionMs
                plot.append(board.elapsed, comparison.lanes, board.showFusion)
                pad.demo = comparison.lanes.first().stick
                pad.invalidate()
                board.ended = comparison.ended
                if (!board.ended) schedule() else {
                    plot.showResult(comparison.lanes)
                    analyze(comparison)
                    refreshControls()
                }
            }
            run.started && !board.ended -> {
                val at = run.elapsed(now)
                val position = run.preview(at)
                pad.assisted = if (pad.held && board.usingFilter) run.lane.stick else null
                board.elapsed = at
                if (at == RUN_LIMIT_MS || position.finished || run.full) {
                    run.finish(now)
                    board.elapsed = run.last?.ms ?: at
                    run.preview(board.elapsed)
                    board.ended = true
                    if (tiltDriving) tilt.stop()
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
        metrics.requestRefresh(fastRefresh, preferredHz)
        active = true
        if (tiltDriving && board.replay == null && !board.ended) tilt.start()
        if (preservingForExport) {
            board.replay?.let { replayStart = SystemClock.uptimeMillis() - it.positionMs }
            preservingForExport = false
        }
        getSystemService(DisplayManager::class.java)?.registerDisplayListener(rotations, null)
        if (slot != currentSlot()) bindSlot()
        schedule()
    }

    override fun onPause() {
        getSystemService(DisplayManager::class.java)?.unregisterDisplayListener(rotations)
        reportDialog?.dismiss()
        active = false
        cancelTiltCalibration()
        pad.cancel()
        tilt.stop()
        stopCollection()
        board.keepScreenOn = false
        board.removeCallbacks(frame)
        tracing = false
        if (!preservingForExport && (board.replay != null || board.drive.started || fitting != null)) resetDrive()
        super.onPause()
    }

    override fun onDestroy() {
        loadGeneration++
        worker.shutdownNow()
        super.onDestroy()
    }
}
