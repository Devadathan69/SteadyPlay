package dev.steadyplay

import android.content.Context
import android.graphics.*
import android.view.View
import dev.steadyplay.course.*
import dev.steadyplay.input.*
import kotlin.math.*

object Palette {
    const val DARK = 0xFF091418.toInt()
    const val PANEL = 0xFF112228.toInt()
    const val TEXT = 0xFFF0F9F7.toInt()
    const val MUTED = 0xFFA2BBC0.toInt()
    const val LIME = 0xFFC2F571.toInt()
    const val GOLD = 0xFFFFBD75.toInt()
    const val CYAN = 0xFF78DEFF.toInt()
    const val CORAL = 0xFFFF7D77.toInt()
}

/** Replay lanes, course scores and plots all use this order. */
enum class SteeringMode(val label: String, val color: Int) {
    RAW("Raw", Palette.GOLD),
    ONE_EURO("One Euro", Palette.LIME),
    PERSONALIZED("Personalized", Palette.CYAN),
    FUSION("Motion", Palette.CORAL)
}

/** Draw all board elements in the simulator's coordinate system. */
class Board(context: Context) : View(context) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bold = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val mono = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    private val route = Path().apply {
        moveTo(Course.START_X, Course.START_Y)
        lineTo(Course.START_X, Course.TURN_Y)
        lineTo(Course.GOAL_X, Course.TURN_Y)
    }
    private val dash = DashPathEffect(floatArrayOf(11f, 20f), 0f)
    private val tracks = Array(SteeringMode.entries.size) { Path() }
    private val bounds = RectF()
    private val clip = Path()
    var drive = Drive(Lane(Raw()))
    var replay: Replay? = null
    var calibration: Calibration? = null
    var elapsed = 0L
    var ended = false
    var held = false
    var mode = SteeringMode.RAW
    var showFusion = false
    val usingFilter get() = mode != SteeringMode.RAW
    var onFrameDrawn: (() -> Unit)? = null
    private var previousTenth = -1L
    private var time = ""
    private val digits = List(6) { it.toString() }
    private val cueLabels = Cue.entries.map { "STEP 0${it.ordinal + 1}   /   06" }
    private var trackStarted = false

    fun clearTracks() {
        tracks.forEach { it.rewind() }
        trackStarted = false
    }

    private fun fill(color: Int) {
        ink.style = Paint.Style.FILL
        ink.color = color
    }

    private fun line(color: Int, stroke: Float) {
        ink.style = Paint.Style.STROKE
        ink.strokeWidth = stroke
        ink.color = color
    }

    private fun label(c: Canvas, value: String, x: Float, y: Float, size: Float,
                      color: Int = Palette.TEXT, small: Boolean = false) {
        fill(color)
        ink.typeface = if (small) mono else bold
        ink.textSize = size
        c.drawText(value, x, y, ink)
    }

    override fun onDraw(c: Canvas) {
        val s = min(width / Course.WIDTH, height / Course.HEIGHT)
        if (s <= 0) return
        onFrameDrawn?.invoke()
        c.save()
        c.translate((width - Course.WIDTH * s) / 2, (height - Course.HEIGHT * s) / 2)
        c.scale(s, s)
        bounds.set(0f, 0f, Course.WIDTH, Course.HEIGHT)
        clip.rewind()
        clip.addRoundRect(bounds, 30f, 30f, Path.Direction.CW)
        c.clipPath(clip)
        c.drawColor(Palette.PANEL)
        line(0xFF1A3036.toInt(), 1.5f)
        for (x in 0..1000 step 40) c.drawLine(x.toFloat(), 0f, x.toFloat(), 600f, ink)
        for (y in 0..600 step 40) c.drawLine(0f, y.toFloat(), 1000f, y.toFloat(), ink)
        val tenths = elapsed / 100
        if (previousTenth != tenths) {
            time = "${tenths / 10}.${tenths % 10} s"
            previousTenth = tenths
        }
        val cal = calibration
        if (cal != null) drawGuide(c) else drawCourse(c)
        c.restore()
    }

    private fun drawGuide(c: Canvas) {
        val cue = Calibration.cueAt(elapsed)
        label(c, cueLabels[cue.ordinal], 75f, 97f, 28f, Palette.GOLD, true)
        label(c, time, 755f, 97f, 30f, Palette.TEXT, true)
        if (elapsed == Calibration.TOTAL_MS) {
            label(c, "Fitting touch model…", 72f, 224f, 69f)
        } else {
            label(c, cue.prompt, 72f, 224f, 69f)
            label(c, if (held) "Follow the gold ring with your thumb." else "Touch the stick to continue.",
                75f, 302f, 36f, Palette.MUTED)
            label(c, "Lift to pause. Use your usual grip.", 75f, 361f, 33f, Palette.MUTED)
        }
        for (i in 0..5) {
            val x = 75f + i * 144f
            val portion = ((elapsed - i * 5000) / 5000f).coerceIn(0f, 1f)
            fill(0xFF30494F.toInt())
            c.drawRoundRect(x, 445f, x + 131, 462f, 8f, 8f, ink)
            fill(Palette.LIME)
            c.drawRoundRect(x, 445f, x + 131 * portion, 462f, 8f, 8f, ink)
        }
        label(c, "30 s   /   Touch + motion if available   /   In memory", 75f, 537f, 28f, Palette.MUTED)
    }

    private fun drawCourse(c: Canvas) {
        val compare = replay
        val lead = compare?.lanes?.first() ?: drive.lane
        ink.strokeJoin = Paint.Join.ROUND
        ink.strokeCap = Paint.Cap.ROUND
        line(0xFF304A4F.toInt(), 167f)
        c.drawPath(route, ink)
        line(0xFF1C353B.toInt(), 161f)
        c.drawPath(route, ink)
        line(0xFF567278.toInt(), 3f)
        ink.pathEffect = dash
        c.drawPath(route, ink)
        ink.pathEffect = null
        for (index in Course.gates.indices) {
            val g = Course.gates[index]
            val status = lead.display.status(index)
            val color = when (status) {
                GateStatus.PASSED -> Palette.LIME
                GateStatus.MISSED -> Palette.CORAL
                GateStatus.PENDING -> Palette.GOLD
            }
            c.save()
            c.translate(g.x, g.y)
            if (g.vertical) c.rotate(90f)
            line(color, 11f)
            c.drawLine(-81f, 0f, -g.halfWidth - 5.5f, 0f, ink)
            c.drawLine(81f, 0f, g.halfWidth + 5.5f, 0f, ink)
            c.restore()
            val mark = when (status) {
                GateStatus.PENDING -> digits[index + 1]
                GateStatus.MISSED -> "×"
                GateStatus.PASSED -> "✓"
            }
            label(c, mark, if (g.vertical) g.x - 8 else 50f, if (g.vertical) 36f else g.y + 10, 29f, color)
        }
        line(Palette.LIME, 4f)
        c.drawCircle(Course.GOAL_X, Course.TURN_Y, Course.GOAL_RADIUS, ink)
        for (i in 0..3) for (j in 0..3) {
            fill(if ((i + j) % 2 == 0) Palette.TEXT else Palette.DARK)
            val x = Course.GOAL_X - 20 + i * 10
            val y = Course.TURN_Y - 20 + j * 10
            c.drawRect(x, y, x + 10, y + 10, ink)
        }
        line(Palette.MUTED, 5f)
        c.drawLine(166f, 155f, 166f, 122f, ink)
        c.drawLine(166f, 122f, 205f, 122f, ink)
        c.drawLine(193f, 110f, 205f, 122f, ink)
        c.drawLine(193f, 134f, 205f, 122f, ink)
        if (compare == null) drawRover(c, lead, 0, Palette.LIME)
        else for (i in compare.lanes.indices) {
            if (i == SteeringMode.FUSION.ordinal && !showFusion) continue
            drawRover(c, compare.lanes[i], i, SteeringMode.entries[i].color)
        }
        trackStarted = true
        ink.strokeCap = Paint.Cap.BUTT
        if (compare == null) {
            val modeLabel = when (mode) {
                SteeringMode.RAW -> "01  /  RAW"
                SteeringMode.ONE_EURO -> "01  /  ONE EURO"
                SteeringMode.PERSONALIZED -> "PERSONALIZED  /  TOUCH ONLY"
                SteeringMode.FUSION -> "EXPERIMENTAL  /  MOTION"
            }
            label(c, modeLabel, 335f, 305f, 25f, Palette.LIME, true)
            label(c, time, 781f, 305f, 29f, Palette.TEXT, true)
            val result = lead.display
            val title = when {
                result.finished -> "Dock reached"
                ended -> "Run ended"
                !drive.started -> "Switchback"
                !held -> "Rover stopped"
                result.y > 175f && result.x < 290f -> "Head up"
                result.x < 280f -> "Turn right"
                else -> "Reach the dock"
            }
            label(c, title, 332f, 389f, 62f)
            score(c, result, 452f, Palette.TEXT)
            val tip = when {
                ended -> "Replay this run or reset to drive."
                !drive.started -> "Drag up, then turn right."
                !held -> "Drag to resume or watch the replay."
                else -> "Lift to stop. Cross between the posts."
            }
            label(c, tip, 335f, 520f, 31f, Palette.MUTED)
        } else {
            label(c, if (compare.trace.simulated) "SIMULATED INPUT" else "YOUR INPUT", 335f, 305f, 27f, Palette.TEXT, true)
            label(c, time, 781f, 305f, 29f, Palette.TEXT, true)
            val compact = compare.lanes.size >= 3
            for (i in compare.lanes.indices) {
                if (i == SteeringMode.FUSION.ordinal && !showFusion) continue
                val laneMode = SteeringMode.entries[i]
                val y = if (showFusion) 352f + 46f * i else if (compact) 362f + 58f * i else 381f + 78f * i
                label(c, laneMode.label, 335f, y, if (compact) 30f else 34f, laneMode.color)
                score(c, compare.lanes[i].display, y, laneMode.color, if (compact) 549f else 497f)
            }
            val note = when {
                showFusion -> "Experimental motion   /   100%"
                compact -> "Same input   /   Touch only   /   100%"
                ended -> "Replay complete"
                else -> "Same input   /   Two paths"
            }
            label(c, note, 335f, 540f, 30f, Palette.MUTED)
        }
    }

    private val scores = Array(6) { p -> Array(6) { m -> "$p / 5 passed    $m missed" } }
    private fun score(c: Canvas, result: Course, y: Float, color: Int, x: Float = 335f) {
        label(c, scores[result.passed][result.missed], x, y, 32f, color)
    }

    private fun drawRover(c: Canvas, lane: Lane, index: Int, color: Int) {
        val course = lane.display
        val path = tracks[index]
        if (!trackStarted) path.moveTo(Course.START_X, Course.START_Y)
        path.lineTo(course.x, course.y)
        line(color, when (index) { 0 -> 7f; 1 -> 4f; else -> 2f })
        c.drawPath(path, ink)
        c.save()
        c.translate(course.x, course.y)
        if (lane.stick != Stick.ZERO) c.rotate(atan2(lane.stick.x, -lane.stick.y) * 180f / PI.toFloat())
        fill(Palette.DARK)
        c.drawRoundRect(-17f, -16f, 17f, 16f, 6f, 6f, ink)
        fill(color)
        c.drawRoundRect(-12f, -19f, 12f, 19f, 6f, 6f, ink)
        fill(Palette.DARK)
        c.drawRoundRect(-8f, -11f, 8f, -2f, 3f, 3f, ink)
        c.drawCircle(0f, 8f, 4f, ink)
        c.restore()
    }
}
