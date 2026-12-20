package dev.steadyplay.rangelab

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.os.Build
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import dev.steadyplay.performance.MovementSnapshot
import dev.steadyplay.range.RangeEngine
import kotlin.math.*

/** Implemented only in the standalone APK; the embedded game uses its own controls. */
internal interface CompanionControls {
    fun resume()
    fun pause()
    fun poll(): IntArray
    fun acknowledge(sequence: Int, mode: Int, strength: Int, calibrated: Boolean)
}

/** Owns its Activity's touchscreen only. The companion never receives these events. */
internal class RangeHud(context: Context, private val bay: BayView, private val engine: RangeEngine,
                        private val link: CompanionControls?,
                        private val saveMovement: (MovementSnapshot?) -> Unit, private val leave: () -> Unit) :
    View(context), Choreographer.FrameCallback {
    private var s = engine.tick(0L)
    private val calibrating get() = s[15].toInt() in 1..2
    private val replaying get() = s[13] >= 0f
    private val calibrated get() = s[16] > 0f
    private val frozen get() = s[27] > 0f
    private val laneCount get() = s[28].toInt()
    private val hasMovement get() = s[29] > 0f
    private var showPaths = link != null
    private var active = false
    private var linked = false
    private var panel = false
    private var local = false
    private var confirm = false
    private var sequence = -1
    private var ack = -1
    private var requested = s[17].toInt()
    private var level = if (requested == 0) 75 else s[18].toInt()
    private val names = listOf("Raw", "Standard", "Personalized")
    private val pathNames = listOf("Raw", "One Euro", "Model")
    private var clock = 0L
    private var nextShot = 0L
    private var hitUntil = 0L
    private var hits = 0
    private var score = ""
    private var nextScore = 0L

    private enum class Key { PANEL, CLOSE, RAW, STANDARD, PERSONAL, SLIDER, CAL, START, CANCEL,
        RESET, REPLAY, STOP, POV_RAW, POV_STANDARD, POV_PERSONAL, PATHS, EXPORT, LEAVE }
    private val buttons = LinkedHashMap<Key, RectF>()
    private var pressed: Key? = null
    private var menuPointer = -1
    private val ids = intArrayOf(-1, -1, -1)
    private var w = 640f
    private var h = 360f
    private var unit = 1f
    private val baseX get() = 105f
    private val baseY get() = h - 93f
    private var stickX = baseX
    private var stickY = baseY
    private val radius = 56f
    private val fireX get() = w - 77f
    private val fireY get() = h - 84f
    private val paths = Array(3) { Path() }

    fun setPlaying(value: Boolean) {
        if (value == active) return
        active = value
        if (active) {
            link?.resume()
            Choreographer.getInstance().postFrameCallback(this)
        } else {
            Choreographer.getInstance().removeFrameCallback(this)
            if (link != null) {
                link.pause()
                resetConnection()
            } else {
                // Dropping focus releases all pointers, but a local settings choice survives.
                forgetTouches()
                engine.cancel()
            }
        }
    }

    private fun forgetTouches() {
        ids.fill(-1)
        stickX = baseX
        stickY = baseY
        menuPointer = -1
        pressed = null
        buttons.clear()
    }

    private fun resetConnection() {
        forgetTouches()
        engine.disconnect()
        panel = false
        local = false
        linked = false
        confirm = false
        requested = 0
        level = 75
        ack = -1
        sequence = -1
    }

    // Check before input as well as rendering, so the first gesture after a disconnect is Raw.
    private fun syncConnection() {
        val offer = link?.poll() ?: return
        if (offer[0] == 0) {
            if (linked) resetConnection()
            return
        }
        val show = offer[4] == 1
        if (show != panel || !linked) {
            forgetTouches()
            engine.cancel()
            local = false
            confirm = false
            panel = show
        }
        linked = true
        if (offer[1] != sequence) {
            sequence = offer[1]
            requested = offer[2]
            level = offer[3]
            engine.configure(requested, level)
            ack = -1
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!active) return
        syncConnection()
        // MotionEvent and Choreographer share the uptime clock. Process each batch in
        // delivery order without moving the simulation backwards or buffering input.
        clock = maxOf(clock, frameTimeNanos / 1_000_000L)
        val wasCalibrating = calibrating
        val wasFrozen = frozen
        s = engine.tick(clock)
        if ((wasCalibrating && !calibrating) || (frozen && !wasFrozen)) forgetTouches()
        val actual = s[17].toInt()
        val strength = s[18].toInt()
        val value = actual + 4 * strength + (if (calibrated) 512 else 0)
        if (linked && value != ack) {
            link?.acknowledge(sequence, actual, strength, calibrated)
            ack = value
        }
        val speed = if (calibrating) 0f else hypot(s[4], s[5])
        bay.pose(s[0], s[1], s[2], s[3], speed)
        if (!panel && !local && !confirm && !replaying && !calibrating &&
            (s[7] > 0f || (s[6] > 0f && clock >= nextShot))) {
            if (bay.fire()) {
                hitUntil = clock + 175
                hits++
            }
            nextShot = clock + 165
        }
        if (replaying) {
            if (score.isEmpty()) for (i in 0 until laneCount) {
                paths[i].lineTo(s[21 + i * 2], -s[22 + i * 2])
            }
            if (s[20] > 0f && (score.isEmpty() || ("Estimating" in score && clock >= nextScore))) {
                score = engine.report()
                nextScore = clock + 500
            }
        }
        invalidate()
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun action(key: Key) {
        if (key == Key.PATHS) {
            showPaths = !showPaths
            return
        }
        if (key == Key.EXPORT) {
            saveMovement(engine.movementSnapshot())
            return
        }
        forgetTouches()
        when (key) {
            Key.PANEL -> if (!linked) {
                engine.cancel()
                local = true
            }
            Key.CLOSE -> local = false
            Key.CANCEL -> confirm = false
            Key.RAW, Key.STANDARD, Key.PERSONAL -> if (local && !linked) {
                requested = key.ordinal - Key.RAW.ordinal
                engine.configure(requested, level)
            }
            Key.SLIDER -> Unit
            Key.CAL -> {
                engine.cancel()
                local = false
                confirm = true
            }
            Key.START, Key.RESET -> {
                local = false
                confirm = false
                hits = 0
                hitUntil = 0L
                bay.resetTargets()
                if (key == Key.START) engine.calibrate() else engine.reset()
            }
            Key.REPLAY, Key.POV_RAW, Key.POV_STANDARD, Key.POV_PERSONAL -> {
                val mode = if (key == Key.REPLAY) 0 else key.ordinal - Key.POV_RAW.ordinal
                if (engine.replay(mode)) {
                    score = ""
                    paths.forEach { it.rewind(); it.moveTo(0f, 0f) }
                }
            }
            Key.STOP -> engine.stopReplay()
            Key.LEAVE -> leave()
            Key.PATHS, Key.EXPORT -> Unit
        }
    }

    private fun slider(x: Float) {
        val track = buttons[Key.SLIDER] ?: return
        if (!linked && local) {
            level = ((x - track.left) / track.width() * 100f).roundToInt().coerceIn(0, 100)
            engine.configure(requested, level)
        }
    }

    private fun point(e: MotionEvent, index: Int, phase: Int, history: Int = -1) {
        val id = e.getPointerId(index)
        val x = ((if (history < 0) e.getX(index) else e.getHistoricalX(index, history)) - paddingLeft) / unit
        val y = ((if (history < 0) e.getY(index) else e.getHistoricalY(index, history)) - paddingTop) / unit
        val ms = if (history < 0) e.eventTime else e.getHistoricalEventTime(history)
        if (phase == 0) {
            val key = buttons.entries.firstOrNull { it.value.contains(x, y) }?.key
            if (key != null) {
                if (menuPointer == -1) {
                    pressed = key
                    menuPointer = id
                    if (key == Key.SLIDER) slider(x)
                }
                return
            }
            if (local || confirm || replaying || frozen || s[15] == 2f || y < 58f) return
            val kind = when {
                x < w * .48f -> 0
                calibrating -> return
                hypot(x - fireX, y - fireY) <= 47f -> 2
                else -> 1
            }
            if (ids[kind] >= 0 || id in ids) return
            ids[kind] = id
            if (kind == 0 && !calibrating && hypot(x - baseX, y - baseY) > radius + 17f) {
                stickX = x.coerceIn(radius, w * .48f - radius)
                stickY = y.coerceIn(62f + radius, h - radius)
            }
        }
        if (id == menuPointer) {
            val key = pressed ?: return
            if (phase < 3 && key == Key.SLIDER) slider(x)
            if (phase >= 2) {
                pressed = null
                menuPointer = -1
                if (phase == 2 && buttons[key]?.contains(x, y) == true) action(key)
            }
            return
        }
        val kind = ids.indexOf(id)
        if (kind < 0) return
        clock = maxOf(ms, clock)
        when (kind) {
            0 -> {
                val dx = x - stickX
                val dy = stickY - y
                val scale = max(radius, hypot(dx, dy))
                engine.input(id, kind, phase, clock, dx / scale, dy / scale)
            }
            1 -> engine.input(id, kind, phase, clock, x / h, -y / h)
            2 -> engine.input(id, kind, phase, clock, 0f, 0f)
        }
        if (phase >= 2) {
            ids[kind] = -1
            if (kind == 0) {
                stickX = baseX
                stickY = baseY
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!active) return false
        syncConnection()
        if (panel) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> point(e, e.actionIndex, 0)
            MotionEvent.ACTION_MOVE -> {
                // Sample-major ordering preserves chronology across multiple pointer owners.
                for (j in 0 until e.historySize) {
                    for (i in 0 until e.pointerCount) point(e, i, 1, j)
                }
                for (i in 0 until e.pointerCount) point(e, i, 1)
            }
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP -> {
                val canceled = Build.VERSION.SDK_INT >= 33 && (e.flags and MotionEvent.FLAG_CANCELED) != 0
                point(e, e.actionIndex, if (canceled) 3 else 2)
            }
            MotionEvent.ACTION_CANCEL -> {
                if (ids.any { it >= 0 }) engine.cancel()
                forgetTouches()
            }
        }
        return true
    }

    private val ink = 0xF009131E.toInt()
    private val plate = 0xE21B2B3A.toInt()
    private val white = 0xFFF3F8FF.toInt()
    private val muted = 0xFFB5C6D5.toInt()
    private val cyan = 0xFF65EAF4.toInt()
    private val lime = 0xFFC4FA64.toInt()
    private val gold = 0xFFFFBB66.toInt()
    private val tones = intArrayOf(gold, cyan, lime)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val face = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val bold = Typeface.create("sans-serif", Typeface.BOLD)

    private fun brush(color: Int, thickness: Float = 0f): Paint = paint.apply {
        this.color = color
        style = if (thickness > 0f) Paint.Style.STROKE else Paint.Style.FILL
        strokeWidth = thickness
    }

    private fun Canvas.box(x: Float, y: Float, width: Float, height: Float, color: Int = ink, r: Float = 9f) {
        drawRoundRect(x, y, x + width, y + height, r, r, brush(color))
    }

    private fun Canvas.label(value: String, x: Float, y: Float, size: Float = 12f, color: Int = white,
                             center: Boolean = false, font: Typeface = face, limit: Float = w) {
        val p = brush(color)
        p.typeface = font
        p.textSize = size
        p.textAlign = if (center) Paint.Align.CENTER else Paint.Align.LEFT
        val length = p.measureText(value)
        if (length > limit) p.textSize = size * limit / length
        drawText(value, x, y - (p.ascent() + p.descent()) * .5f, p)
    }

    private fun Canvas.button(key: Key, title: String, x: Float, y: Float, width: Float,
                              enabled: Boolean = true, tint: Int = 0, height: Float = 40f) {
        if (enabled) buttons[key] = RectF(x, y, x + width, y + height)
        val bg = when {
            !enabled -> ink
            pressed == key -> white
            tint != 0 -> tint
            else -> plate
        }
        box(x, y, width, height, bg)
        label(title, x + width / 2, y + height / 2, 12f,
            if (!enabled) muted else if (pressed == key || tint != 0) ink else white, true, bold, width - 12)
    }

    private fun Canvas.track(x: Float, y: Float, width: Float, fraction: Float, tint: Int) {
        box(x, y, width, 4f, plate, 2f)
        if (fraction > 0) box(x, y, width * fraction, 4f, tint, 2f)
    }

    private fun appliedText(): String {
        val mode = s[17].toInt()
        return names[mode] + if (mode > 0) "  " + s[18].toInt() + "%" else "  /  Assist off"
    }

    private fun Canvas.header() {
        if (link == null) {
            if (calibrating) button(Key.RESET, "Cancel setup", w - 135, 14f, 121f)
            else {
                button(Key.PANEL,"Steering",w - 110,14f,96f)
                if (s[19] > 0f) button(Key.REPLAY,"Replay drive",w - 229,14f,113f,tint = if (frozen) lime else 0)
            }
            return
        }
        val fallback = requested == 2 && !calibrated && level > 0
        val dot = if (fallback) gold else if (linked) lime else muted
        box(14f, 12f, 174f, 44f)
        drawCircle(27f, 25f, 3f, brush(dot))
        val state = if (link == null) "LOCAL" else if (linked) "LINKED" else "OFFLINE"
        label(if (fallback) "CALIBRATE FIRST  /  $state" else "RANGE LAB   /   $state", 36f, 25f, 10f, dot, limit = 145f)
        label(appliedText(), 24f, 42f, 14f, white, font = bold)
        if (calibrating) {
            button(Key.RESET, "Cancel calibration", w - 157, 14f, 143f)
        } else {
            button(Key.PATHS, "Map", 193f, 14f, 46f, tint = if (showPaths) cyan else 0)
            if (!linked) button(Key.PANEL, "In-game controls", w - 375, 14f, 127f)
            button(Key.CAL, if (calibrated) "Recalibrate" else "Calibrate", w - 243, 14f, 84f)
            button(Key.RESET, "Reset", w - 154, 14f, 59f)
            button(Key.REPLAY, "Replay", w - 90, 14f, 76f, s[19] > 0f, if (frozen) lime else 0)
        }
    }

    private fun Canvas.stick(x: Float, y: Float, r: Float) {
        val tint = if (ids[0] >= 0) cyan else white
        drawCircle(x, y, r + 4f, brush(0x87091019.toInt()))
        drawCircle(x, y, r, brush(0x8AC3DEE8.toInt(), 1.3f))
        for (i in 0..3) {
            save()
            rotate(90f * i, x, y)
            drawLine(x, y - r + 1, x, y - r + 8, brush(tint, 2f))
            restore()
        }
        if (calibrating) {
            drawCircle(x + s[11] * r, y - s[12] * r, r * .28f, brush(lime, 3f))
        }
        val kx = x + s[4] * r
        val ky = y - s[5] * r
        drawCircle(kx, ky, 16f, brush(0x6337CEDC))
        drawCircle(kx, ky, 16f, brush(tint, 1.7f))
        drawCircle(kx, ky, 4f, brush(tint))
    }

    private fun Canvas.play() {
        if (calibrating) drawColor(0xA30B1321.toInt())
        header()
        if (calibrating) {
            val cx = w * .54f
            val cy = h * .5f
            box(cx - 134, cy - 116, 268f, 254f)
            label("CALIBRATION     /     " + (30 * s[10]).toInt() + " of 30 s", cx, cy - 94, 11f, lime, true)
            label(engine.cue(), cx, cy - 69, 19f, white, true, bold)
            track(cx - 106, cy - 49, 212f, s[10], lime)
            stick(cx, cy + 23, 52f)
            label("Match the green ring with your left thumb", cx, cy + 99, 12f, white, true)
            label("Lift to pause", cx, cy + 119, 11f, muted, true)
            stick(stickX, stickY, radius)
            return
        }
        val cx = w / 2
        val cy = h / 2
        if (showPaths && hasMovement) {
            route(w - 158, 65f, live = true)
            button(Key.EXPORT, "Save CSV", w - 270, 65f, 105f)
        }
        if (frozen) {
            box(cx - 160, cy - 47, 320f, 94f)
            label("Drive complete", cx, cy - 13, 20f, lime, true, bold)
            label(if (link == null) "Replay your drive, or open Steering to start again." else "Replay to compare or Reset for another run", cx, cy + 16, 13f, white, true)
            if (!showPaths && hasMovement) button(Key.EXPORT, "Save CSV", cx - 65, cy + 53, 130f)
            return
        }
        val marker = if (clock < hitUntil) lime else white
        for (i in 0..3) {
            save()
            rotate(i * 90f + if (clock < hitUntil) 45f else 0f, cx, cy)
            drawLine(cx + 3, cy, cx + 10, cy, brush(ink, 3.5f))
            drawLine(cx + 3, cy, cx + 10, cy, brush(marker, 1.6f))
            restore()
        }
        drawCircle(cx, cy, 1.5f, brush(marker))
        stick(stickX, stickY, radius)
        val firing = s[6] != 0f || clock < nextShot
        drawCircle(fireX, fireY, 41f, brush(if (firing) lime else 0xAD091622.toInt()))
        drawCircle(fireX, fireY, 38f, brush(lime, 1.7f))
        val fireInk = if (firing) ink else lime
        drawCircle(fireX, fireY - 7, 10f, brush(fireInk, 1.5f))
        drawCircle(fireX, fireY - 7, 4f, brush(fireInk))
        label("FIRE", fireX, fireY + 14, 11f, fireInk, true, bold)
        if (link != null || showPaths) {
            box(cx - 118, h - 42, 236f, 30f)
            val tenths = (s[8] * 10).toInt()
            label("" + tenths / 10 + "." + tenths % 10 + " s", cx - 84, h - 27, 12f, cyan, true, bold)
            label("Door hits  " + s[9].toInt(), cx - 4, h - 27, 12f, white, true)
            label("Targets  $hits", cx + 79, h - 27, 12f, lime, true)
            track(cx - 112, h - 12, 224f, s[8] / 30, cyan)
        }
        if (s[8] < 2f && !(showPaths && hasMovement)) {
            val message = when (s[15].toInt()) {
                3, 4 -> engine.cue()
                else -> "Go through the doorway, then turn right."
            }
            box(cx - 176, 66f, 352f, 30f)
            label(message, cx, 81f, 12f, if (s[15] == 4f) gold else white, true, limit = 333f)
        }
    }

    private fun Canvas.settings() {
        drawColor(0x9C02101E.toInt())
        val x = w / 2 - 193
        val y = h / 2 - if (link == null) 152 else 127
        box(x, y, 386f, if (link == null) 306f else 254f)
        label("Steering", x + 20, y + 27, 20f, white, font = bold)
        if (link != null) label("COMPANION OFFLINE", x + 239, y + 27, 11f, muted)
        val keys = listOf(Key.RAW, Key.STANDARD, Key.PERSONAL)
        for (i in 0..2) {
            button(keys[i], if (i == 0) "Assist off" else names[i], x + 20 + 117 * i, y + 52,
                112f, tint = if (i == requested) cyan else 0)
        }
        label("Strength", x + 20, y + 115, 13f, muted)
        label("$level%", x + 329, y + 115, 13f, cyan)
        val left = x + 27
        val length = 332f
        buttons[Key.SLIDER] = RectF(left, y + 125, left + length, y + 165)
        track(left, y + 143, length, level / 100f, cyan)
        drawCircle(left + length * level / 100f, y + 145, 10f, brush(white))
        val status = when {
            requested == 0 || level == 0 -> "No smoothing. The stick follows your thumb exactly."
            requested == 1 -> "Standard smooths small wobbles. More strength means more help."
            !calibrated -> "Standard is on. Set up your grip to use Personalized."
            else -> "Personalized uses the way you held and moved during setup."
        }
        label(status, x + 20, y + 177, 13f, if (requested == 2 && !calibrated) gold else white)
        if (link == null) {
            button(Key.CAL, "Set up grip", x + 20, y + 193, 112f)
            button(Key.PATHS, if (showPaths) "Hide paths" else "Show paths", x + 137, y + 193, 112f)
            button(Key.RESET, "Restart drive", x + 254, y + 193, 112f)
            button(Key.LEAVE, "Exit to SteadyPlay", x + 20, y + 250, 166f)
            button(Key.CLOSE, "Resume play", x + 192, y + 250, 174f, tint = lime)
        } else button(Key.CLOSE, "Return to range", x + 20, y + 197, 346f, tint = lime)
    }

    private fun Canvas.calibrationPrompt() {
        drawColor(0xAB05111F.toInt())
        val cx = w / 2
        val cy = h / 2
        box(cx - 195, cy - 95, 390f, 190f)
        label("Calibrate in 30 seconds", cx, cy - 62, 21f, white, true, bold)
        label("Keep your left thumb on the stick and follow six cues.", cx, cy - 27, 13f, muted, true)
        label("Your profile stays in this game until the app closes.", cx, cy - 7, 13f, muted, true)
        label(if (s[19] > 0f) "Starting will clear the current drive." else "Then record one drive to compare all three modes.",
            cx, cy + 18, 13f, if (s[19] > 0f) gold else cyan, true)
        button(Key.CANCEL, "Cancel", cx - 175, cy + 39, 114f)
        button(Key.START, "Start calibration", cx - 52, cy + 39, 227f, tint = lime)
    }

    private fun Canvas.route(x: Float, y: Float, live: Boolean = false) {
        box(x, y, 144f, 144f)
        save()
        translate(x + 30, y + 115)
        scale(6.8f, 6.8f)
        drawRect(-3f, -15f, 3f, 2f, brush(plate))
        drawRect(-3f, -15f, 15f, -9f, brush(plate))
        drawLine(-3f, -6f, -.86f, -6f, brush(muted, .38f))
        drawLine(.86f, -6f, 3f, -6f, brush(muted, .38f))
        for (i in 0 until laneCount) {
            if (!live) drawPath(paths[i], brush(tones[i], .62f - i * .19f))
            drawCircle(s[21 + i * 2], -s[22 + i * 2], .74f - i * .18f, brush(tones[i]))
        }
        restore()
        for (i in 0 until laneCount) {
            val lineY = y + 80 + 19 * i
            drawCircle(x + 62, lineY, 3f, brush(tones[i]))
            label(pathNames[i], x + 71, lineY, 11f, white)
        }
        if (live) label("LIVE  /  FULL STRENGTH", x + 72, y + 134, 9f, muted, true)
        if (live && laneCount == 2) label("Calibrate for model", x + 56, y + 118, 9f, gold)
    }

    private fun Canvas.replay() {
        val mode = s[13].toInt()
        val cx = w / 2
        val cy = h / 2
        box(13f, 12f, 117f, 40f)
        label("REPLAY  /  POV", 71f, 32f, 12f, white, true, bold)
        val keys = listOf(Key.POV_RAW, Key.POV_STANDARD, Key.POV_PERSONAL)
        for (i in 0..2) {
            button(keys[i], names[i], 136f + i * 108f, 12f, 102f,
                enabled = i < 2 || calibrated, tint = if (i == mode) tones[i] else 0)
        }
        button(Key.STOP, "Exit replay", w - 124, 12f, 110f)
        button(Key.EXPORT, "Save CSV", w - 118, h - 43, 104f, hasMovement, height = 34f)
        track(14f, 59f, w - 28f, s[14], tones[mode])
        if (s[20] == 0f) {
            route(14f, h - 158f)
            box(cx - 123, h - 49, 246f, 35f)
            label(if (calibrated) "Three modes   /   One recorded drive" else "Calibrate first for Personalized",
                cx, h - 31, 12f, if (calibrated) white else gold, true)
        } else {
            val x = cx - 291
            val y = cy - 101
            box(x, y, 582f, 230f)
            label("Drive comparison", x + 18, y + 26, 20f, white, font = bold)
            label("SOFTWARE TIMING", x + 447, y + 26, 12f, cyan, font = bold)
            route(x + 14, y + 44)
            score.lines().forEachIndexed { index, line ->
                val color = if (index in 1..3) tones[index - 1] else muted
                label(line, x + 171, y + 59 + 28 * index, 14f, color, font = Typeface.MONOSPACE, limit = 399f)
            }
            label("Door contacts and clearance   /   Lateral RMS drift   /   Turn response vs Raw",
                cx, y + 207, 12f, white, true)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val dx = (width - paddingLeft - paddingRight).toFloat()
        val dy = (height - paddingTop - paddingBottom).toFloat()
        if (dx <= 0 || dy <= 0) return
        unit = min(dx / 620f, dy / 360f)
        w = dx / unit
        h = dy / unit
        if (ids[0] == -1) stickY = baseY
        buttons.clear()
        canvas.save()
        canvas.translate(paddingLeft.toFloat(), paddingTop.toFloat())
        canvas.scale(unit, unit)
        when {
            panel -> {
                canvas.drawColor(0x50061122)
                canvas.box(w / 2 - 90, 14f, 180f, 34f)
                canvas.label("Paused   /   Close panel to play", w / 2, 31f, 12f, white, true)
            }
            local -> canvas.settings()
            confirm -> canvas.calibrationPrompt()
            replaying -> canvas.replay()
            else -> canvas.play()
        }
        canvas.restore()
    }
}
