package dev.steadyplay

import android.content.Context
import android.graphics.*
import android.view.View
import dev.steadyplay.course.*
import dev.steadyplay.input.*
import kotlin.math.*

object Palette {
    const val DARK = 0xFF080E13.toInt()
    const val PANEL = 0xFF111C24.toInt()
    const val TEXT = 0xFFF0F9F7.toInt()
    const val MUTED = 0xFFA2BBC0.toInt()
    const val LIME = 0xFFC4FA67.toInt()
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
    private val routes = CourseLayout.entries.associateWith { layout ->
        Path().apply {
            moveTo(Course.START_X, Course.START_Y)
            lineTo(Course.START_X, Course.TURN_Y)
            for (gate in layout.gates) if (gate.vertical) lineTo(gate.x, gate.y)
            lineTo(layout.goalX, Course.TURN_Y)
        }
    }
    private val surface = LinearGradient(0f, 0f, 980f, 510f,
        0xFF142631.toInt(), 0xFF0E1820.toInt(), Shader.TileMode.CLAMP)
    private val hintArrow = Path().apply {
        moveTo(-8f, 10f)
        lineTo(0f, -1f)
        lineTo(8f, 10f)
    }
    private val boost = Path().apply {
        moveTo(-12f, -18f)
        lineTo(0f, -24f)
        lineTo(12f, -18f)
        lineTo(12f, 14f)
        lineTo(6f, 19f)
        lineTo(-6f, 19f)
        lineTo(-12f, 14f)
        close()
    }
    // One additional path for the played rover when full-strength comparisons are visible.
    private val playedTrack = SteeringMode.entries.size
    private val lastX = FloatArray(playedTrack + 1) { Float.NaN }
    private val lastY = FloatArray(playedTrack + 1) { Float.NaN }
    private val lastAngle = FloatArray(playedTrack + 1)
    private val shortLabels = listOf("Raw", "One Euro", "Personal", "Motion")
    var insights: ReplayInsights? = null
        set(value) {
            field = value
            wobble = value?.lanes?.map { it.wobbleText().replace("No comparison", "N/A") }.orEmpty()
            delay = value?.lanes?.map { it.delayText() }.orEmpty()
            invalidate()
        }
    private var wobble: List<String> = emptyList()
    private var delay: List<String> = emptyList()
    private val dash = DashPathEffect(floatArrayOf(11f, 20f), 0f)
    private val tracks = Array(playedTrack + 1) { Path() }
    private val bounds = RectF()
    private val clip = Path()
    var drive = Drive(Lane(Raw()))
    var replay: Replay? = null
    var calibration: Calibration? = null
    /** Independent orientation setup uses the same full-screen guide treatment as touch calibration. */
    var tiltPrompt: String? = null
    var tiltProgress: Long = 0L
    var tiltRollDegrees: Float? = null
    var elapsed = 0L
    var ended = false
    var held = false
    var mode = SteeringMode.RAW
    var showFusion = false
    var showLivePaths = true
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
        lastX.fill(Float.NaN)
        lastY.fill(Float.NaN)
        lastAngle.fill(0f)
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
                      color: Int = Palette.TEXT, small: Boolean = false, maxWidth: Float = 0f) {
        fill(color)
        ink.typeface = if (small) mono else bold
        ink.textSize = size
        if (maxWidth > 0f) {
            val width = ink.measureText(value)
            if (width > maxWidth) ink.textSize = size * maxWidth / width
        }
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
        fill(Palette.PANEL)
        ink.shader = surface
        c.drawRect(bounds, ink)
        ink.shader = null
        line(0xFF1D313B.toInt(), 1f)
        for (x in 0..1000 step 40) c.drawLine(x.toFloat(), 0f, x.toFloat(), 600f, ink)
        for (y in 0..600 step 40) c.drawLine(0f, y.toFloat(), 1000f, y.toFloat(), ink)
        line(0xFF3E5661.toInt(), 1.6f)
        for (x in 40..960 step 120) for (y in 40..580 step 120) {
            c.drawLine(x - 4f, y.toFloat(), x + 4f, y.toFloat(), ink)
            c.drawLine(x.toFloat(), y - 4f, x.toFloat(), y + 4f, ink)
        }
        val tenths = elapsed / 100
        if (previousTenth != tenths) {
            time = "${tenths / 10}.${tenths % 10} s"
            previousTenth = tenths
        }
        val cal = calibration
        when {
            cal != null -> drawGuide(c)
            tiltPrompt != null -> drawTiltGuide(c)
            else -> drawCourse(c)
        }
        line(0xFF354B56.toInt(), 3f)
        c.drawRoundRect(bounds, 30f, 30f, ink)
        c.restore()
    }

    private fun drawGuide(c: Canvas) {
        val cue = Calibration.cueAt(elapsed)
        label(c, cueLabels[cue.ordinal], 75f, 97f, 28f, Palette.GOLD, true)
        label(c, time, 755f, 97f, 30f, Palette.TEXT, true)
        if (elapsed == Calibration.TOTAL_MS) {
            label(c, "Fitting touch model…", 72f, 224f, 69f)
        } else {
            label(c, cue.prompt, 72f, 224f, 69f, maxWidth = 850f)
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

    private fun drawTiltGuide(c: Canvas) {
        val prompt = tiltPrompt ?: return
        label(c, "TILT STEERING", 75f, 97f, 28f, Palette.GOLD, true)
        label(c, time, 755f, 97f, 30f, Palette.TEXT, true)
        label(c, prompt, 72f, 224f, 62f, maxWidth = 850f)
        label(c, "Keep the screen facing you. Hold each position until the next prompt.",
            75f, 302f, 32f, Palette.MUTED, maxWidth = 850f)
        label(c, tiltRollDegrees?.let { "Live roll  %.1f°".format(java.util.Locale.US, it) }
            ?: "Waiting for the phone orientation sensor…", 75f, 361f, 33f, Palette.MUTED)
        for (i in 0..2) {
            val x = 75f + i * 288f
            val portion = ((tiltProgress - i * 4000) / 4000f).coerceIn(0f, 1f)
            fill(0xFF30494F.toInt())
            c.drawRoundRect(x, 445f, x + 275, 462f, 8f, 8f, ink)
            fill(Palette.LIME)
            c.drawRoundRect(x, 445f, x + 275 * portion, 462f, 8f, 8f, ink)
        }
        label(c, "12 s   /   Neutral · Left · Right   /   On-device only", 75f, 537f, 28f, Palette.MUTED)
    }

    private fun drawCourse(c: Canvas) {
        val compare = replay
        val lead = compare?.lanes?.first() ?: drive.lane
        val layout = lead.layout
        val route = routes.getValue(layout)
        ink.strokeJoin = Paint.Join.ROUND
        ink.strokeCap = Paint.Cap.ROUND
        line(0xFF0A1319.toInt(), 181f)
        c.drawPath(route, ink)
        line(0xFF55707B.toInt(), 168f)
        c.drawPath(route, ink)
        line(0xFF213844.toInt(), 162f)
        c.drawPath(route, ink)
        line(0xFF1C303B.toInt(), 132f)
        c.drawPath(route, ink)
        line(0xFF62818B.toInt(), 3f)
        ink.pathEffect = dash
        c.drawPath(route, ink)
        ink.pathEffect = null
        line(0xFF9ABFC4.toInt(), 4f)
        for (y in 332..352 step 20) {
            c.save()
            c.translate(180f, y.toFloat())
            c.drawPath(hintArrow, ink)
            c.restore()
        }
        for (index in layout.gates.indices) {
            val g = layout.gates[index]
            val status = lead.display.status(index)
            val color = when (status) {
                GateStatus.PASSED -> Palette.LIME
                GateStatus.MISSED -> Palette.CORAL
                GateStatus.PENDING -> Palette.GOLD
            }
            c.save()
            c.translate(g.x, g.y)
            if (g.vertical) c.rotate(90f)
            line(color, 5f)
            c.drawLine(-79f, 0f, -g.halfWidth - 6f, 0f, ink)
            c.drawLine(79f, 0f, g.halfWidth + 6f, 0f, ink)
            for (s in -1..1 step 2) {
                val post = s * (g.halfWidth + 6f)
                fill(Palette.DARK)
                c.drawRoundRect(post - 9f, -16f, post + 9f, 16f, 6f, 6f, ink)
                fill(color)
                c.drawRoundRect(post - 6f, -12f, post + 6f, 12f, 4f, 4f, ink)
                c.drawCircle(s * 78f, 0f, 5f, ink)
            }
            c.restore()
            val mark = when (status) {
                GateStatus.PENDING -> digits[index + 1]
                GateStatus.MISSED -> "×"
                GateStatus.PASSED -> "✓"
            }
            val markX = if (g.vertical) g.x else 63f
            val markY = if (g.vertical) maxOf(25f, g.y - 108f) else g.y
            fill(Palette.DARK)
            c.drawCircle(markX, markY, 19f, ink)
            label(c, mark, markX - 8f, markY + 9f, 25f, color, true)
        }
        fill(0x223FF7C0)
        c.drawCircle(layout.goalX, Course.TURN_Y, 55f, ink)
        line(Palette.LIME, 4f)
        c.drawCircle(layout.goalX, Course.TURN_Y, Course.GOAL_RADIUS, ink)
        for (i in 0..3) for (j in 0..3) {
            fill(if ((i + j) % 2 == 0) Palette.TEXT else Palette.DARK)
            val x = layout.goalX - 20 + i * 10
            val y = Course.TURN_Y - 20 + j * 10
            c.drawRect(x, y, x + 10, y + 10, ink)
        }
        if (layout != CourseLayout.TILT) {
            line(Palette.MUTED, 5f)
            c.drawLine(166f, 155f, 166f, 122f, ink)
            c.drawLine(166f, 122f, 205f, 122f, ink)
            c.drawLine(193f, 110f, 205f, 122f, ink)
            c.drawLine(193f, 134f, 205f, 122f, ink)
        }
        val livePaths = compare == null && showLivePaths && drive.started && drive.comparison.isNotEmpty()
        if (compare == null) {
            if (livePaths) drive.comparison.forEachIndexed { i, lane ->
                track(c, lane, i, SteeringMode.entries[i].color)
            }
            drawRover(c, lead, playedTrack, if (livePaths) Palette.TEXT else Palette.LIME, !livePaths)
            if (livePaths) drive.comparison.forEachIndexed { i, lane ->
                val radius = 37f - 7f * i
                line(SteeringMode.entries[i].color, 2.5f)
                c.drawCircle(lane.display.x, lane.display.y, radius, ink)
            }
        }
        else for (i in compare.lanes.indices) {
            if (i == SteeringMode.FUSION.ordinal && !showFusion) continue
            drawRover(c, compare.lanes[i], i, SteeringMode.entries[i].color)
        }
        trackStarted = true
        // Keep off-route rovers visible. Players can recover from a missed entrance.
        if (!ended && (if (compare == null) overlapsCard(lead) else
                compare.lanes.indices.any { (it != SteeringMode.FUSION.ordinal || showFusion) && overlapsCard(compare.lanes[it]) })) {
            ink.strokeCap = Paint.Cap.BUTT
            return
        }
        ink.strokeCap = Paint.Cap.BUTT
        fill(0xEC0B151E.toInt())
        c.drawRoundRect(292f, 258f, 964f, 567f, 24f, 24f, ink)
        line(0xFF324956.toInt(), 2f)
        c.drawRoundRect(292f, 258f, 964f, 567f, 24f, 24f, ink)
        if (compare == null) {
            val modeLabel = if (layout == CourseLayout.TILT) "TILT STEERING" else when (mode) {
                SteeringMode.RAW -> "ASSIST OFF  /  RAW"
                SteeringMode.ONE_EURO -> "ASSIST  /  ONE EURO"
                SteeringMode.PERSONALIZED -> "PERSONALIZED  /  TOUCH ONLY"
                SteeringMode.FUSION -> "EXPERIMENTAL  /  MOTION"
            }
            label(c, modeLabel, 335f, 305f, 25f, Palette.LIME, true, 427f)
            label(c, time, 781f, 305f, 29f, Palette.TEXT, true)
            val result = lead.display
            val title = when {
                result.finished -> "Dock reached"
                ended -> "Run ended"
                !drive.started -> layout.label
                layout == CourseLayout.TILT -> "Reach the dock"
                !held -> "Rover stopped"
                result.y > 175f && result.x < 290f -> "Head up"
                result.x < 280f -> "Turn right"
                layout == CourseLayout.PRECISION && result.x < 545f -> "Ease down"
                layout == CourseLayout.PRECISION && result.x < 765f -> "Ease up"
                else -> "Reach the dock"
            }
            label(c, title, 332f, 389f, 62f)
            score(c, result, 452f, Palette.TEXT)
            val tip = when {
                ended -> "Replay this run or reset to drive."
                layout == CourseLayout.TILT -> "Tilt left or right to line up with the gates."
                !drive.started && layout == CourseLayout.PRECISION -> "Narrow gates. Follow the bends."
                !drive.started -> "Drag up, then turn right."
                !held -> "Drag to resume or watch the replay."
                else -> "Lift to stop. Cross between the posts."
            }
            label(c, tip, 335f, 520f, 31f, Palette.MUTED, maxWidth = 600f)
        } else {
            val result = insights
            if (ended && result != null) {
                drawSummary(c, result, layout.gates.size)
                return
            }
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

    private fun overlapsCard(lane: Lane): Boolean =
        lane.display.x >= 264f && lane.display.y >= 230f

    private fun drawSummary(c: Canvas, result: ReplayInsights, gateCount: Int) {
        label(c, if (result.labelled) "SCRIPTED DEMO" else "ESTIMATED", 318f, 302f, 23f, Palette.MUTED, true)
        label(c, "GATES", 507f, 302f, 23f, Palette.MUTED, true)
        label(c, "WOBBLE", 629f, 302f, 23f, Palette.MUTED, true)
        label(c, "TURN", 819f, 302f, 23f, Palette.MUTED, true)
        val spacing = if (result.lanes.size < 4) 59f else 46f
        val y0 = if (result.lanes.size == 2) 382f else 355f
        for (i in result.lanes.indices) {
            val lane = result.lanes[i]
            val y = y0 + spacing * i
            val hue = SteeringMode.entries[i].color
            label(c, shortLabels[i], 318f, y, 30f, hue)
            label(c, "${lane.passed}/$gateCount", 514f, y, 27f, Palette.TEXT, true)
            label(c, if (i == 0) "Baseline" else wobble[i], 629f, y, 25f, Palette.TEXT, maxWidth = 180f)
            label(c, if (i == 0) "—" else delay[i], 819f, y, 25f, Palette.TEXT, maxWidth = 132f)
        }
        label(c, "vs Raw   /   See Compare results for detail", 318f, 542f, 25f, Palette.MUTED)
    }

    private val scores = CourseLayout.entries.associateWith { layout ->
        val n = layout.gates.size
        Array(n + 1) { p -> Array(n + 1) { m -> "$p / $n passed    $m missed" } }
    }
    private fun score(c: Canvas, result: Course, y: Float, color: Int, x: Float = 335f) {
        label(c, scores.getValue(result.layout)[result.passed][result.missed], x, y, 32f, color)
    }

    private fun track(c: Canvas, lane: Lane, index: Int, color: Int) {
        val course = lane.display
        val path = tracks[index]
        if (!trackStarted || lastX[index].isNaN()) path.moveTo(Course.START_X, Course.START_Y)
        if (course.x != lastX[index] || course.y != lastY[index]) {
            path.lineTo(course.x, course.y)
            lastX[index] = course.x
            lastY[index] = course.y
        }
        line(color, when (index) { 0, playedTrack -> 7f; 1 -> 4f; else -> 2f })
        c.drawPath(path, ink)
    }

    private fun drawRover(c: Canvas, lane: Lane, index: Int, color: Int, trail: Boolean = true) {
        val course = lane.display
        if (trail) track(c, lane, index, color)
        c.save()
        c.translate(course.x, course.y)
        if (lane.stick != Stick.ZERO) lastAngle[index] = atan2(lane.stick.x, -lane.stick.y) * 180f / PI.toFloat()
        c.rotate(lastAngle[index])
        fill((color and 0xFFFFFF) or 0x22000000)
        c.drawCircle(0f, 0f, 32f, ink)
        fill(Palette.DARK)
        c.drawRoundRect(-15f, -20f, 15f, 22f, 6f, 6f, ink)
        for (s in -1..1 step 2) {
            for (wheel in -1..1) {
                val x = s * 15f
                val y = wheel * 14f
                fill(Palette.DARK)
                c.drawRoundRect(x - 5f, y - 6f, x + 5f, y + 6f, 2f, 2f, ink)
                line(0xFF82959F.toInt(), 2f)
                c.drawLine(x - 3f, y, x + 3f, y, ink)
            }
        }
        fill(color)
        c.drawPath(boost, ink)
        fill(Palette.DARK)
        c.drawRoundRect(-9f, -14f, 9f, -4f, 3f, 3f, ink)
        c.drawCircle(0f, 6f, 6f, ink)
        fill(Palette.TEXT)
        c.drawCircle(-5f, -10f, 2f, ink)
        c.drawCircle(5f, -10f, 2f, ink)
        c.restore()
    }
}
