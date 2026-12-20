package dev.steadyplay.qa

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import dev.steadyplay.Board
import dev.steadyplay.ComparisonPlot
import dev.steadyplay.Joystick
import dev.steadyplay.HomeActivity
import dev.steadyplay.MainActivity
import dev.steadyplay.iqoolab.LabActivity
import dev.steadyplay.ultra.PlaySession
import dev.steadyplay.profile.PlayerSettings
import dev.steadyplay.course.Course
import dev.steadyplay.course.CourseLayout
import dev.steadyplay.filter.FitQuality
import dev.steadyplay.filter.Grip
import dev.steadyplay.filter.Profile
import dev.steadyplay.profile.ProfileStore
import dev.steadyplay.course.RUN_LIMIT_MS
import dev.steadyplay.input.Calibration
import dev.steadyplay.input.Contact
import dev.steadyplay.input.Stick
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.FutureTask
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Device smoke checks with no accessibility service, screen capture permission,
 * external test framework or system-wide input injection. Gesture timestamps
 * are synthetic. Replay runs on the actual Android frame clock.
 */
class SmokeRunner : Instrumentation() {
    private lateinit var activity: MainActivity
    private lateinit var root: View
    private lateinit var board: Board
    private lateinit var pad: Joystick
    private lateinit var slider: SeekBar
    private var stage = "launch"
    private var handoffOnly = false
    private lateinit var host: Activity

    override fun callActivityOnResume(activity: Activity) {
        super.callActivityOnResume(activity)
        if (handoffOnly) host = activity // Home may be recreated across Lab's orientation change.
        if (activity is MainActivity) {
            this.activity = activity
            root = activity.findViewById(android.R.id.content)
            board = views(root).filterIsInstance<Board>().single()
            pad = views(root).filterIsInstance<Joystick>().single()
            slider = views(root).filterIsInstance<SeekBar>().single()
        }
    }

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        handoffOnly = arguments?.getString("sessionHandoff") == "true"
        start()
    }

    override fun onStart() {
        val error = runCatching {
            if (handoffOnly) {
                try { sessionHandoff() } finally { ui { PlaySession.clear() } }
                return@runCatching
            }
            stage = "isolated test settings"
            check(targetContext.getSharedPreferences("qa-player", Context.MODE_PRIVATE).edit().clear().commit())
            profileFiles()
            val intent = Intent(targetContext, MainActivity::class.java)
                .putExtra("dev.steadyplay.qa.ISOLATED", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            startActivitySync(intent)
            await { ::board.isInitialized && board.width > 0 && board.height > 0 &&
                pad.width > 0 && pad.height > 0 }
            capture("ready")
            pass("launch and layout")
            if (targetContext.getSystemService(android.hardware.SensorManager::class.java)
                    ?.getDefaultSensor(android.hardware.Sensor.TYPE_GAME_ROTATION_VECTOR) != null) {
                stage = "tilt setup and cancellation"
                click("Tilt setup")
                await { board.tiltPrompt != null && !button("Demo").isEnabled && !pad.isEnabled }
                click("Cancel tilt")
                await { board.tiltPrompt == null && button("Demo").isEnabled && pad.isEnabled }
                click("Touch drive")
                await { board.drive.lane.layout == CourseLayout.TILT && !pad.isShown }
                ui { views(root).filterIsInstance<Button>().single { it.text == "Tilt drive" && it.isEnabled }.performClick() }
                await { board.drive.lane.layout == CourseLayout.SWITCHBACK && pad.isEnabled }
                pass(stage)
            }
            demo()
            precisionAndHand()
            cancelDisplayCheck()
            fingers()
            batchedMove()
            timeout()
            course(false)
            course(true)
            landscape()
            incompleteCalibration()
            calibration()
            ui { activity.finish() }
        }.exceptionOrNull()
        if (error == null) {
            finish(Activity.RESULT_OK, stream("STEADYPLAY_PASS"))
        } else {
            if (::root.isInitialized) runCatching { capture("failure") }
            finish(Activity.RESULT_CANCELED, stream("STEADYPLAY_FAIL at " + stage + "\n" +
                error.stackTraceToString().take(3500)))
        }
    }

    private fun stream(line: String) = Bundle().apply { putString("stream", "\n" + line + "\n") }
    private fun pass(line: String) = sendStatus(0, stream("PASS  " + line))

    // FutureTask propagates assertion failures back to the instrumentation thread.
    private fun <T> ui(block: () -> T): T {
        val task = FutureTask(Callable { block() })
        runOnMainSync(task)
        return task.get()
    }

    private fun await(limitMs: Long = 5000, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + limitMs
        while (!ui(condition)) {
            check(SystemClock.uptimeMillis() < deadline) { "Timed out during " + stage }
            SystemClock.sleep(60)
        }
    }

    private fun views(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) yieldAll(views(view.getChildAt(index)))
        }
    }

    private fun button(prefix: String) = views(root).filterIsInstance<Button>()
        .single { it.text.startsWith(prefix, ignoreCase = true) && it.isShown }

    private fun click(prefix: String) = ui {
        val view = button(prefix)
        check(view.isEnabled && view.performClick()) { "Button unavailable: " + prefix }
    }

    private fun sessionHandoff() {
        fun controls() = views(host.findViewById(android.R.id.content))
        fun action(prefix: String) = controls().filterIsInstance<Button>()
            .singleOrNull { it.text.startsWith(prefix) }
        fun clickOn(type: Class<out Activity>, prefix: String) {
            stage = "${type.simpleName}: $prefix"
            await(15000) { type.isInstance(host) && host.hasWindowFocus() &&
                action(prefix)?.let { it.isShown && it.isEnabled && it.performClick() } == true }
        }
        stage = "empty play session"
        ui { PlaySession.clear() }
        startActivitySync(Intent(targetContext, HomeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        val clear = targetContext.getString(dev.steadyplay.R.string.home_clear_session)
        await { host is HomeActivity && host.hasWindowFocus() && action(clear)?.visibility == View.GONE }

        ui { check(action("Steering lab")?.isShown == false && action("Rover course")?.isShown == false) }
        clickOn(HomeActivity::class.java, "Set up steering")
        stage = "synthetic Lab calibration"
        fun trial() = controls().singleOrNull { it.contentDescription?.startsWith("Follow the ring for six cues") == true }
        await { trial()?.let { it.width > 0 && it.height > 0 } == true }
        val rotation = ui {
            val view = checkNotNull(trial())
            val r = minOf(view.width * .263f, view.height * .324f)
            val start = SystemClock.uptimeMillis() - Calibration.TOTAL_MS
            // Six complete cues in event time, using the same left well as the native Lab checks.
            for (ms in 0L..Calibration.TOTAL_MS step 10) {
                val goal = Calibration.cueAt(ms).target(ms % Calibration.PHASE_MS)
                val phase = when (ms) {
                    0L -> MotionEvent.ACTION_DOWN
                    Calibration.TOTAL_MS -> MotionEvent.ACTION_UP
                    else -> MotionEvent.ACTION_MOVE
                }
                val event = MotionEvent.obtain(start, start + ms, phase,
                    view.width * .332f + r * (goal.x + .018f * sin(ms * .06f)), view.height * .545f + r * goal.y, 0)
                try { check(view.dispatchTouchEvent(event)) } finally { event.recycle() }
            }
            checkNotNull(view.display).rotation
        }
        stage = "Lab fit ready for explicit sharing"
        val share = "Use for this play session"
        await(30000) { action(share)?.isShown == true }
        ui { check(PlaySession.touch == null) { "Lab shared the fit before the player chose to" } }
        clickOn(LabActivity::class.java, share)
        stage = "Home received Lab result"
        clickOn(HomeActivity::class.java, "More options")
        await { host is HomeActivity && host.hasWindowFocus() && action(clear)?.isShown == true }
        val fit = ui {
            val record = checkNotNull(PlaySession.touch)
            check(record.grip == Grip.LEFT && record.rotation == rotation)
            check(PlaySession.matching(Grip.LEFT, rotation) === record.profile)
            check(PlaySession.matching(Grip.RIGHT, rotation) == null)
            check(PlaySession.matching(Grip.LEFT, (rotation + 1) % 4) == null)
            record
        }
        clickOn(HomeActivity::class.java, "Steering lab")
        stage = "Lab reopened with Home's fitted profile"
        await { host is LabActivity && controls().filterIsInstance<TextView>().any { it.text == "Steering: Personal 100%" } }
        clickOn(LabActivity::class.java, "Leave lab")
        await { host is HomeActivity && host.hasWindowFocus() }
        ui { check(PlaySession.touch === fit) { "Cancelled Lab visit replaced the shared fit" } }
        clickOn(HomeActivity::class.java, clear)
        ui { check(PlaySession.touch == null && action(clear)?.visibility == View.GONE) }
        pass("Lab share result, grip/rotation matching, cancelled visit and Home clear action")

        // Lab forces landscape; Rover follows Home's display. Seed this emulator's actual
        // Rover slot with the fitted synthetic model without modifying player preferences.
        ui {
            val grip = if (PlayerSettings(targetContext).right) Grip.RIGHT else Grip.LEFT
            PlaySession.share(fit.copy(grip = grip, rotation = checkNotNull(host.window.decorView.display).rotation))
        }
        clickOn(HomeActivity::class.java, "Rover course")
        stage = "Rover imported in-memory fit"
        await { host is MainActivity && host.hasWindowFocus() && board.usingFilter &&
            board.drive.comparison.size == 3 && action("Personalized")?.isShown == true &&
            controls().filterIsInstance<TextView>().any { it.text == "Touch only · Strength 100%" } }
        ui { host.finish() }
        stage = "finishing Home clears shared fit"
        await { host is HomeActivity && host.hasWindowFocus() && action(clear)?.isShown == true }
        val home = ui { checkNotNull(PlaySession.touch); host.also { it.finish() } }
        await { home.isDestroyed && PlaySession.touch == null }
        pass("Rover imported the shared model; finishing Home discarded it")
    }

    private fun capture(name: String) {
        // Render only this app's content. Exclude the notification bar and other windows.
        val bitmap = ui {
            val scale = minOf(1f, 1600f / maxOf(root.width, root.height))
            Bitmap.createBitmap((root.width * scale).roundToInt(),
                (root.height * scale).roundToInt(), Bitmap.Config.ARGB_8888).also {
                val canvas = Canvas(it)
                canvas.scale(scale, scale)
                root.draw(canvas)
            }
        }
        try {
            val dir = File(targetContext.cacheDir, "steadyplay-qa")
            check(dir.isDirectory || dir.mkdirs())
            File(dir, name + ".png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun demo() {
        stage = "demo"
        click("Demo")
        await(20000) { board.ended && board.replay?.ended == true }
        ui {
            val replay = checkNotNull(board.replay)
            check(replay.trace.simulated && replay.lanes.size == 2)
            replay.lanes.forEach { assertFinish(it.display) }
        }
        await {
            val graph = views(root).filterIsInstance<ComparisonPlot>().single()
            graph.overview && graph.isShown && !pad.isShown && graph.height > 0
        }
        await { board.insights?.labelled == true && button("Compare results").isEnabled }
        capture("demo")
        click("Restart")
        await { !board.ended && board.replay?.trace?.simulated == true }
        click("Drive")
        assertReset()
        pass("simulated replay, two 5/5 finishes, restart and return to drive")
    }

    private fun profileFiles() {
        stage = "isolated touch profiles"
        val off = ProfileStore(targetContext, isolated = true)
        val store = ProfileStore(targetContext, personalDeviceOptIn = true, isolated = true)
        val profile = Profile(FitQuality(100, 100, .02, .7),
            List(5) { 0.0 }, List(5) { 1.0 }, List(5) { .1 }, -.5)
        check(store.delete())
        try {
            check(!off.save(profile, Grip.LEFT, 0))
            check(store.save(profile, Grip.LEFT, 0))
            check(store.save(profile, Grip.RIGHT, 1))
            check(off.load(Grip.LEFT, 0) == null)
            check(store.load(Grip.RIGHT, 0) == null && store.load(Grip.LEFT, 1) == null)
            check(store.load(Grip.LEFT, 0)?.quality == profile.quality)
            check(store.delete(Grip.LEFT, 0))
            check(store.load(Grip.LEFT, 0) == null && store.load(Grip.RIGHT, 1)?.weights == profile.weights)
        } finally {
            check(store.delete())
        }
        check(store.load(Grip.RIGHT, 1) == null)
        pass("private profile opt-in, hand and rotation matching, single and all deletion")
    }

    private fun precisionAndHand() {
        stage = "hand and course selectors"
        fun padX(): Int = IntArray(2).also { pad.getLocationInWindow(it) }[0]
        val left = ui { padX() }
        click("Left hand")
        await { padX() > left && button("Right hand").isEnabled }
        click("Right hand")
        await { padX() == left }
        click("Switchback")
        ui { check(board.drive.lane.layout == CourseLayout.PRECISION) }
        click("Demo")
        ui { check(!button("Precision").isEnabled && !button("Left hand").isEnabled) }
        await(20000) { board.ended && board.insights?.labelled == true }
        ui {
            val replay = checkNotNull(board.replay)
            val insights = checkNotNull(board.insights)
            check(replay.trace.layout == CourseLayout.PRECISION && replay.trace.durationMs == 9000L)
            assertFinish(replay.lanes.first().display)
            check(insights.lanes.size == 2 && insights.turns == 1)
            check(insights.lanes[1].reductionPct != null && insights.lanes[1].addedDelayMs != null)
            check(button("Compare results").isEnabled)
        }
        capture("precision")
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            click("Compare results")
            await { !activity.hasWindowFocus() }
            ui {
                val sheet = android.view.inspector.WindowInspector.getGlobalWindowViews()
                    .single { window -> window.hasWindowFocus() && window !== root.rootView }
                val buttons = views(sheet).filterIsInstance<Button>().toList()
                check(buttons.any { it.text == "Copy summary as CSV" })
                check(buttons.single { it.text == "Done" }.performClick())
            }
            await { activity.hasWindowFocus() && board.ended }
        }
        click("Drive")
        click("Precision")
        assertReset()
        ui { check(board.drive.lane.layout == CourseLayout.SWITCHBACK) }
        pass("handedness, Precision tutorial, signed metrics, results dialog and return to Switchback")
    }

    private fun cancelDisplayCheck() {
        if (android.os.Build.VERSION.SDK_INT < 29) return
        stage = "display check cancellation"
        click("Device")
        await { !activity.hasWindowFocus() }
        ui {
            val sheet = android.view.inspector.WindowInspector.getGlobalWindowViews()
                .single { it.hasWindowFocus() && it !== root.rootView }
            val run = views(sheet).filterIsInstance<Button>().single { it.text == "Run 90 s display check" }
            check(run.performClick())
        }
        await { activity.hasWindowFocus() && board.replay != null && board.elapsed > 0L }
        ui { check(board.keepScreenOn && !pad.isEnabled && !button("Testing").isEnabled) }
        click("Stop")
        assertReset()
        pass("display check starts with simulated input, stops and restores the live controls")
    }

    private fun assertFinish(c: Course) {
        check(c.finished && c.passed == 5 && c.missed == 0) {
            "Unexpected finish=" + c.finished + ", passed=" + c.passed + ", missed=" + c.missed
        }
    }

    private fun assertReset() = ui {
        val c = board.drive.lane.display
        check(board.replay == null && board.calibration == null && !board.ended)
        check(!board.drive.started && pad.isEnabled && !pad.held && board.elapsed == 0L)
        check(c.x == Course.START_X && c.y == Course.START_Y && c.passed == 0 && c.missed == 0)
        check(!board.keepScreenOn && pad.isShown)
    }

    private data class Finger(val id: Int, val x: Float, val y: Float)

    /** Coordinates are fractions of the joystick's radius, positive Y down. */
    private fun touch(start: Long, offset: Long, action: Int, vararg fingers: Finger) {
        val r = minOf(pad.width, pad.height) * .365f
        val ids = Array(fingers.size) { index ->
            MotionEvent.PointerProperties().apply {
                id = fingers[index].id
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val points = Array(fingers.size) { index ->
            MotionEvent.PointerCoords().apply {
                x = pad.width / 2f + r * fingers[index].x
                y = pad.height / 2f + r * fingers[index].y
                pressure = 1f
                size = .2f
            }
        }
        val event = MotionEvent.obtain(start, start + offset, action, fingers.size, ids, points,
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        try {
            check(pad.dispatchTouchEvent(event)) { "Joystick rejected action " + action }
        } finally {
            event.recycle()
        }
    }

    private fun fingers() {
        stage = "pointer identity"
        ui {
            val t = SystemClock.uptimeMillis() - 100
            val owner = Finger(3, 0f, -.8f)
            val second = Finger(7, .8f, 0f)
            val index1 = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
            touch(t, 0, MotionEvent.ACTION_DOWN, owner)
            touch(t, 10, MotionEvent.ACTION_POINTER_DOWN or index1, owner, second)
            touch(t, 20, MotionEvent.ACTION_MOVE, second, owner)
            check(pad.held && board.drive.lane.stick.y < -.7f)
            touch(t, 30, MotionEvent.ACTION_POINTER_UP or index1, second, owner)
            touch(t, 40, MotionEvent.ACTION_MOVE, second)
            touch(t, 50, MotionEvent.ACTION_UP, second)
            check(!pad.held && board.drive.lane.stick == Stick.ZERO)
            check(board.drive.last?.contact == Contact.UP)
            touch(t + 70, 0, MotionEvent.ACTION_DOWN, owner)
            touch(t + 70, 20, MotionEvent.ACTION_CANCEL, owner)
            check(board.drive.last?.contact == Contact.CANCEL && board.drive.lane.stick == Stick.ZERO)
        }
        click("Reset")
        assertReset()
        pass("pointer reordering, active finger lift, cancellation and reset")
    }

    private fun batchedMove() {
        stage = "touch history"
        ui {
            val t = SystemClock.uptimeMillis() - 100
            val rest = Finger(0, 0f, 0f)
            touch(t, 0, MotionEvent.ACTION_DOWN, rest)
            val x = pad.width / 2f
            val y = pad.height / 2f
            val d = minOf(pad.width, pad.height) * .20f
            val event = MotionEvent.obtain(t, t + 10, MotionEvent.ACTION_MOVE, x, y - d, 0)
            try {
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                event.addBatch(t + 30, x + d, y, 1f, .2f, 0)
                event.addBatch(t + 65, x - d, y, 1f, .2f, 0)
                check(event.historySize == 2 && pad.dispatchTouchEvent(event))
            } finally {
                event.recycle()
            }
            touch(t, 80, MotionEvent.ACTION_UP, rest)
            val samples = board.drive.snapshot(t + 80).samples
            check(samples.map { it.ms } == listOf(0L, 10L, 30L, 65L, 80L))
            check(samples[1].stick.y < -.4f && samples[2].stick.x > .4f && samples[3].stick.x < -.4f)
            check(samples.last().released && board.drive.lane.stick == Stick.ZERO)
        }
        click("Reset")
        assertReset()
        pass("batched MOVE preserves chronological history and coordinates")
    }

    private fun timeout() {
        stage = "run timeout"
        ui {
            val t = SystemClock.uptimeMillis() - RUN_LIMIT_MS - 100
            touch(t, 0, MotionEvent.ACTION_DOWN, Finger(0, 0f, 0f))
            check(board.keepScreenOn)
        }
        await { board.ended }
        ui {
            val c = board.drive.lane.display
            check(board.elapsed == RUN_LIMIT_MS && board.drive.closed)
            check(!c.finished && c.passed == 0 && c.missed == 0)
            check(!pad.held && !board.keepScreenOn && board.drive.last?.released == true)
        }
        click("Reset")
        assertReset()
        pass("30 s timeout, pending gates and automatic release on an aged contact")
    }

    private fun dragStrength(fraction: Float) = ui {
        val t = SystemClock.uptimeMillis() - 30
        val x = slider.paddingLeft + fraction * (slider.width - slider.paddingLeft - slider.paddingRight)
        val actions = intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP)
        for ((i, action) in actions.withIndex()) {
            val event = MotionEvent.obtain(t, t + 10L * i, action, x, slider.height / 2f, 0)
            try {
                check(slider.dispatchTouchEvent(event))
            } finally {
                event.recycle()
            }
        }
        check(abs(slider.progress - slider.max * fraction) <= 1f)
        check(button("One Euro").text.contains(slider.progress.toString() + "%"))
    }

    private fun course(assisted: Boolean) {
        stage = if (assisted) "One Euro" else "raw"
        if (assisted) {
            click("Assist off")
            await { slider.isShown && slider.isEnabled && slider.width > 0 }
            for (fraction in listOf(0f, .25f, .5f, .75f, 1f)) dragStrength(fraction)
            capture("assisted")
        }
        ui {
            check(board.usingFilter == assisted)
            val t = SystemClock.uptimeMillis() - 7500
            // Deliberately clear the rim so view-dependent pixel rounding cannot
            // make the known-answer input fractionally weaker than full stick.
            val up = Finger(0, 0f, -1.05f)
            val right = Finger(0, 1.05f, 0f)
            touch(t, 0, MotionEvent.ACTION_DOWN, up)
            touch(t, 2500, MotionEvent.ACTION_MOVE, right)
            check(!button(if (assisted) "One Euro" else "Assist off").isEnabled)
            if (assisted) check(!slider.isEnabled && board.drive.lane.stick.x < .99f)
            touch(t, 7500, MotionEvent.ACTION_UP, right)
        }
        await { board.ended }
        val finishMs = ui {
            val c = board.drive.lane.display
            assertFinish(c)
            if (!assisted) check(c.elapsedMs == 7020L) {
                "Full stick reached the dock at ${c.elapsedMs} ms; expected 7020: " +
                    board.drive.snapshot(SystemClock.uptimeMillis()).samples.map { Triple(it.ms, it.stick, it.contact) }
            }
            check(!pad.held && board.drive.lane.stick == Stick.ZERO)
            c.elapsedMs
        }
        click("Replay")
        await(20000) { board.ended && board.replay?.ended == true }
        ui {
            val replay = checkNotNull(board.replay)
            check(!replay.trace.simulated && replay.lanes.size == 2)
            replay.lanes.forEach { assertFinish(it.display) }
            val matched = replay.lanes[if (assisted) 1 else 0]
            check(matched.display.elapsedMs == finishMs) { "Live/replay finish mismatch" }
        }
        await { board.insights?.labelled == false }
        ui {
            val measures = checkNotNull(board.insights)
            check(measures.turns == 1 && measures.holdMs == 0L)
            check(measures.lanes.all { it.reductionPct == null && it.matchedTurns == 1 })
        }
        if (assisted) capture("replay")
        click("Drive")
        assertReset()
        pass(stage + " joystick, 5/5 finish, matching replay at " + finishMs + " ms")
    }

    private fun landscape() {
        stage = "landscape recreation"
        ui { activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        await(10000) {
            root.isAttachedToWindow && root.width > root.height &&
                pad.width > 0 && pad.height > 0 && board.width > 0 && board.height > 0
        }
        assertReset()
        capture("landscape")
        pass("landscape layout and neutral game state")
    }

    private fun incompleteCalibration() {
        stage = "stationary calibration"
        click("Calibrate")
        val attempt = ui {
            val cal = checkNotNull(board.calibration)
            val t = SystemClock.uptimeMillis() - Calibration.TOTAL_MS - 100
            touch(t, 0, MotionEvent.ACTION_DOWN, Finger(0, 0f, 0f))
            cal
        }
        await { board.calibration == null }
        ui {
            check(!attempt.hasCoverage() && attempt.progress(SystemClock.uptimeMillis()) == Calibration.TOTAL_MS)
            check(button("Calibrate").isEnabled)
        }
        assertReset()
        pass("stationary 30 s calibration rejected without creating a profile")
    }

    private fun calibration() {
        stage = "calibration"
        click("Calibrate")
        val rest = Finger(0, 0f, 0f)
        val start = ui {
            SystemClock.uptimeMillis().also { touch(it, 0, MotionEvent.ACTION_DOWN, rest) }
        }
        SystemClock.sleep(1000)
        val paused = ui {
            val now = SystemClock.uptimeMillis()
            touch(start, now - start, MotionEvent.ACTION_UP, rest)
            now - start
        }
        await { !pad.held && board.elapsed == paused && !board.keepScreenOn }
        SystemClock.sleep(500)
        val cal = ui { checkNotNull(board.calibration) }
        val resume = ui {
            check(cal.progress(SystemClock.uptimeMillis()) == paused)
            SystemClock.uptimeMillis().also { touch(it, 0, MotionEvent.ACTION_DOWN, rest) }
        }
        var captured = false
        var nextMove = paused + 16L
        while (true) {
            val elapsed = ui {
                val now = SystemClock.uptimeMillis()
                val ms = cal.progress(now)
                if (ms == Calibration.TOTAL_MS) return@ui ms
                check(board.calibration === cal && pad.held)
                // Preserve the synthetic 16 ms input clock when the instrumentation
                // thread is descheduled. UI stalls must not create training gaps.
                while (nextMove <= ms) {
                    val target = Calibration.cueAt(nextMove).target(nextMove % Calibration.PHASE_MS)
                    touch(resume, nextMove - paused, MotionEvent.ACTION_MOVE, Finger(0, target.x, target.y))
                    nextMove += 16L
                }
                ms
            }
            if (elapsed == Calibration.TOTAL_MS) break
            check(SystemClock.uptimeMillis() - resume < 40000L) { "Calibration stopped advancing" }
            if (!captured && elapsed >= 6500L) {
                capture("calibration")
                captured = true
            }
            SystemClock.sleep(45)
        }
        await { board.calibration == null }
        ui {
            check(cal.hasCoverage())
            check(board.usingFilter) { "Expected an active profile, fit returned ${dev.steadyplay.filter.fit(cal.samples)}" }
        }
        assertReset()
        click("Recalibrate")
        click("Cancel")
        assertReset()
        pass("six timed calibration cues, pause on lift, resume, coverage, retry and cancel")
        stage = "personalized steering"
        val startMs = ui {
            check(button("Personalized").isEnabled && board.usingFilter)
            val startMs = SystemClock.uptimeMillis() - 300
            touch(startMs, 0, MotionEvent.ACTION_DOWN, Finger(0, 0f, -.6f))
            touch(startMs, 10, MotionEvent.ACTION_MOVE, Finger(0, .025f, -.6f))
            check(board.drive.lane.stick.x in .0001f.. .024f) { "Fitted filter did not smooth the input" }
            val lanes = board.drive.comparison
            check(board.showLivePaths && lanes.size == 3 && lanes[0].stick.x > lanes[2].stick.x)
            startMs
        }
        await {
            val lanes = board.drive.comparison
            pad.held && lanes[0].display.x != lanes[2].display.x
        }
        capture("profile-live")
        ui {
            touch(startMs, 200, MotionEvent.ACTION_UP, rest)
            val snapshot = checkNotNull(board.drive.movementLog())
            val rows = buildString(snapshot::writeCsv).lineSequence().drop(1).filter { it.isNotBlank() }
            check(rows.map { it.split(',')[6] }.toSet() == setOf("raw", "one_euro", "personalized"))
        }
        click("Replay")
        await { board.ended && board.replay?.ended == true }
        ui {
            val replay = checkNotNull(board.replay)
            check(replay.lanes.size == 3 && !board.showFusion)
            check(replay.lanes[0].display.x != replay.lanes[2].display.x)
        }
        await { board.insights?.lanes?.size == 3 }
        ui { check(board.insights?.turns == 0) }
        capture("profile-replay")
        click("Drive")
        pass("trained profile survives cancelled retry and drives distinct live, CSV and replay lanes")
    }
}
