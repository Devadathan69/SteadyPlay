package dev.steadyplay.iqoolab

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.*
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import dev.steadyplay.input.*
import dev.steadyplay.lab.*
import dev.steadyplay.ultra.*
import kotlin.math.*

internal const val DARK = 0xff080e13.toInt()
internal const val PANEL = 0xff111c24.toInt()
internal const val TEXT = 0xfff0f9f7.toInt()
internal const val LIME = 0xffc4fa67.toInt()
internal const val CYAN = 0xff78deff.toInt()

internal enum class Task(val title: String, val duration: Long, val instruction: String) {
    PRACTICE("Free practice", 0, "Move the stick to see raw and assisted input. Lift to stop."),
    CALIBRATE("Calibration", Calibration.TOTAL_MS, "Follow the ring for six cues. Lift to pause, then touch to resume."),
    VALIDATE("AutoTune", AutoTune.DURATION, "Follow the ring: up, nudge, right. Repeat three times without lifting."),
    GRIP("GripSync", 10000, "Hold up. Tap the pad with another finger about once every half second. Aim for 12 taps."),
    TRIAL("Precision trial", PrecisionTrial.DURATION, "Hold up. Tap the pad every half second when prompted. Follow the ring without lifting.")
}

internal class Recording {
    val calibration = Calibration()
    val samples = mutableListOf<Sample>()
    val taps = mutableListOf<GripTap>()
}

/** The control and tap pad share a MotionEvent stream. Only the left well can own steering. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
internal class TrialView(host: Activity, private val task: Task, response: Response,
                         private val device: UltraSession, haptics: Boolean,
                         private val report: (String) -> Unit,
                         private val done: (Recording?, String) -> Unit) : View(host) {
    private val record = Recording()
    private val filter = response.create()
    private val sense = if (haptics) TouchSense(host,device) else null
    private val native = NativeStick(filter,device,::capture,::tap)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val dp = resources.displayMetrics.density
    private val cx get() = width*.332f
    private val cy get() = height*.545f
    private val radius get() = min(width*.263f,height*.324f)
    private val tx get() = width*.814f
    private val ty get() = height*.68f
    private val pad get() = min(width*.13f,height*.17f)
    private var raw = Stick.ZERO
    private var start = -1L
    private var nextReport = 0L
    private var finished = false
    private var flash = 0L
    private val history = FloatArray(4*40)
    private var count = 0
    private var lastTrail = 0L
    private val timed get() = task != Task.PRACTICE
    private val pairing get() = task == Task.GRIP || task == Task.TRIAL

    init {
        contentDescription = task.instruction
        keepScreenOn = true
    }

    fun stop() {
        finished = true
        native.cancel(SystemClock.uptimeMillis())
        sense?.stop()
        device.stop()
    }

    fun metrics() = "${device.report()}\n${native.contactReport()}"

    private fun progress(now: Long) = if (task == Task.CALIBRATE) record.calibration.progress(now)
        else if (start < 0) 0 else (now-start).coerceAtLeast(0)

    private fun tap(ms: Long, x: Float, y: Float, anchor: Stick) {
        if (finished || hypot(x-tx,y-ty) > pad || (timed && progress(ms) >= task.duration)) return
        flash = ms+110
        val tap = GripTap(ms,anchor,device.motion(ms))
        if (filter is GripSync) filter.pressed(tap)
        if (pairing) record.taps += tap.copy(ms = ms-start)
    }

    private fun capture(sample: Sample, output: Stick) {
        if (finished) return
        if (start < 0) start = sample.ms
        raw = sample.stick
        sense?.accept(sample)
        if (sample.released) count = 0
        if (!timed) return
        val ms = progress(sample.ms)
        when {
            sample.contact == Contact.CANCEL -> finish(false)
            ms >= task.duration -> finish(true)
            task == Task.CALIBRATE -> record.calibration.record(sample.ms,raw,sample.contact,sample.motion)
            sample.released -> finish(false)
            else -> record.samples += sample.copy(ms = ms)
        }
    }

    private fun finish(success: Boolean) {
        if (finished) return
        finished = true
        if (success) {
            if (task == Task.CALIBRATE) record.calibration.record(SystemClock.uptimeMillis(),Stick.ZERO,Contact.UP)
            else record.samples += Sample(task.duration,Stick.ZERO,Contact.UP)
        }
        post {
            if (!isAttachedToWindow) return@post
            stop()
            if (success) sense?.play(Pulse.COMPLETE)
            done(if (success) record else null, metrics())
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (finished || radius <= 0) return false
        if (!native.held) {
            val i = event.actionIndex
            if (hypot(event.getX(i)-cx,event.getY(i)-cy) > radius*1.26f) return false
        }
        return native.dispatch(this,event,cx,cy,radius)
    }

    private fun circle(c: Canvas, x: Float, y: Float, r: Float, color: Int, stroke: Float = 0f) {
        paint.color = color
        paint.style = if (stroke == 0f) Paint.Style.FILL else Paint.Style.STROKE
        paint.strokeWidth = stroke*dp
        c.drawCircle(x,y,r,paint)
    }

    private fun label(c: Canvas, text: String, x: Float, y: Float, size: Float, color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textSize = min(size*dp,width*.046f)
        c.drawText(text,x,y,paint)
    }

    override fun onDraw(c: Canvas) {
        if (finished) return
        val before = System.nanoTime()
        val now = SystemClock.uptimeMillis()
        val ms = progress(now)
        if (timed && ms >= task.duration) { finish(true); return }
        device.tick()
        val assisted = native.project(now)
        val cue = Calibration.cueAt(ms)
        val goal = when (task) {
            Task.PRACTICE -> null
            Task.CALIBRATE -> cue.target(ms%5000)
            Task.VALIDATE -> AutoTune.target(ms)
            else -> PrecisionTrial.target(if (task == Task.GRIP) 0L else ms)
        }
        val tapNow = task == Task.GRIP && ms in 800..9600 || task == Task.TRIAL && ms in 2000..6400
        val prompt = when {
            !native.held -> if (ms == 0L) "Touch stick to start" else "Touch to resume"
            task == Task.CALIBRATE -> cue.prompt
            goal == null -> "Free practice"
            tapNow -> "Hold up and tap"
            goal.x == 0f -> "Hold up"
            goal.y == 0f -> "Turn right"
            else -> "Nudge right"
        }
        c.drawColor(DARK)
        if (timed) {
            paint.style = Paint.Style.FILL
            paint.color = LIME
            c.drawRect(0f,0f,width*ms.toFloat()/task.duration,3*dp,paint)
        }
        label(c,prompt,cx,height*.112f,19f,TEXT)
        if (timed) label(c,"${(task.duration-ms+999)/1000} s",tx,height*.112f,19f,LIME)
        val r = radius
        circle(c,cx,cy,r,0xff152933.toInt())
        for (scale in floatArrayOf(.61f,.82f,1f)) circle(c,cx,cy,r*scale,0xff42626c.toInt(),1f)
        if (native.held && device.active != PowerPlan.EFFICIENCY) {
            if (now-lastTrail >= 12) {
                val i = (count++%40)*4
                history[i] = raw.x; history[i+1] = raw.y
                history[i+2] = assisted.x; history[i+3] = assisted.y
                lastTrail = now
            }
            for (j in 0 until min(count, if (device.active == PowerPlan.ULTRA) 40 else 16)) {
                val i = ((count-1-j)%40)*4
                circle(c,cx+r*history[i],cy+r*history[i+1],2*dp,CYAN)
                circle(c,cx+r*history[i+2],cy+r*history[i+3],1.5f*dp,LIME)
            }
        }
        fun dots(x: Float, y: Float, size: Float) {
            circle(c,x+raw.x*size,y+raw.y*size,size*.10f,CYAN,2f)
            circle(c,x+assisted.x*size,y+assisted.y*size,size*.066f,LIME)
            if (goal != null) circle(c,x+goal.x*size,y+goal.y*size,size*.16f,TEXT,2f)
        }
        dots(cx,cy,r)
        circle(c,tx,height*.315f,pad*.75f,PANEL)
        dots(tx,height*.315f,pad*.75f)
        if (pairing || !timed) {
            val bright = tapNow || !timed
            circle(c,tx,ty,pad,if (now < flash) TEXT else if (bright) LIME else PANEL)
            label(c,if (pairing) "Tap  ${record.taps.size}" else "Tap",tx,ty+dp*5,15f,if (bright || now < flash) DARK else TEXT)
        }
        label(c,"Raw",cx-r*.43f,height*.957f,14f,CYAN)
        label(c,"Output",cx+r*.43f,height*.957f,14f,LIME)
        device.drawn(System.nanoTime()-before)
        if (now >= nextReport) {
            nextReport = now+device.active.reportMs
            val summary = metrics()
            post { if (!finished) report(summary) }
        }
        postInvalidateOnAnimation()
    }
}
