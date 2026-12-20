package dev.steadyplay.iqoolab

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.*
import android.view.*
import android.widget.*
import dev.steadyplay.filter.*
import dev.steadyplay.lab.*
import dev.steadyplay.ultra.UltraSession
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

private fun Number.f(digits: Int = 3) = String.format(Locale.US,"%.${digits}f",toDouble())
private fun Response.label() = "$name ${(strength*100).roundToInt()}%"
private fun Evidence.summary() = "Lateral RMS ${lateralRms.f()} · $wallEntries wall entries · Finish ${finishMs?.let { "$it ms" } ?: "missed"}\n" +
    "Turn ${turnMs?.let { "$it ms" } ?: "missed"} · Overshoot ${overshoot?.f() ?: "—"} · Nudge gain ${nudgeGain.f(2)}×\n" +
    if (taps == 0) "No isolated taps scored" else "Kick ${meanKick?.f()} · Recovery ${recoveryMs?.f(0) ?: "—"} ms ($recovered/$taps)"

/** A separate application ID and in-memory profiles keep experiments local to this activity. */
@SuppressLint("SetTextI18n")
class LabActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var root: LinearLayout
    private var trial: TrialView? = null
    private var plan = PowerPlan.BALANCED
    private var rate = plan.rate
    private var haptic = false
    private var profile: Profile? = null
    private var motion: MotionProfile? = null
    private var grip: GripModel? = null
    private var tune: Recommendation? = null
    private var selected = Response.standard
    private var stability = Stability()
    private var offer = false
    private var pair = 0
    private var first: String? = null
    private var lastResult = ""
    private var comparison = emptyList<Lane>()
    private var tapTicks = emptyList<Int>()
    private var viewingComparison = false
    private var lastTask: Task? = null
    private var training = ""
    private var busy = false
    private var atHome = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = LinearLayout(this).apply {
            setBackgroundColor(DARK)
            fitsSystemWindows = true
            isMotionEventSplittingEnabled = false
        }
        setContentView(root)
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back() }
        }
        home()
    }

    private fun dp(n: Int) = (n*resources.displayMetrics.density).roundToInt()
    private fun column(weight: Float, shaded: Boolean = false): LinearLayout {
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20),dp(14),dp(20),dp(20))
        }
        root.addView(ScrollView(this).apply {
            if (shaded) setBackgroundColor(PANEL)
            addView(body)
        }, LinearLayout.LayoutParams(0,-1,weight))
        return body
    }

    private fun LinearLayout.line(value: String, size: Int = 15, color: Int = 0xffcad6dc.toInt()): TextView {
        val item = TextView(context).apply {
            text = value; textSize = size.toFloat(); setTextColor(color)
            setLineSpacing(0f,1.1f)
            if (size > 15) typeface = Typeface.DEFAULT_BOLD
        }
        addView(item,LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(if (size == 17) 17 else 5) })
        return item
    }

    private fun LinearLayout.action(label: String, primary: Boolean = false, choose: () -> Unit) {
        addView(Button(context).apply {
            text = label; isAllCaps = false; textSize = 15f
            minHeight = dp(48); gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(dp(14),dp(9),dp(14),dp(9))
            setTextColor(if (primary) DARK else TEXT)
            background = RippleDrawable(ColorStateList.valueOf(0x448ab6ab),GradientDrawable().apply {
                setColor(if (primary) LIME else 0xff233039.toInt()); cornerRadius = dp(13).toFloat()
            },null)
            setOnClickListener { choose() }
        },LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(9) })
    }

    private fun clear() {
        trial?.stop(); trial = null
        root.removeAllViews()
        viewingComparison = false
        atHome = false
    }

    private fun home(message: String? = null) {
        clear(); atHome = true; first = null
        column(1f).apply {
            line("SteadyPlay Lab",26,TEXT)
            line(message ?: "Compare steering responses on this phone. Recordings stay in memory.")
            if (offer) {
                line("Your last two holds were less steady. Try more help next round?",15,CYAN)
                action("Review assistance") { settings() }
            }
            action("Precision trial  ·  10 s", true) { run(Task.TRIAL) }
            action("Free practice and live metrics") { run(Task.PRACTICE) }
            if (selected === Response.raw) action("Choose a response for live comparison") { settings() }
            else action("Live pair  ·  Raw vs ${selected.label()}") { live() }
            if (lastResult.isNotEmpty()) action("Last report") { results(lastResult,lastTask) }
            if (comparison.isNotEmpty()) action("Compare last replay") { compare() }
        }
        column(1f,true).apply {
            line("Steering: ${selected.label()}",20,TEXT)
            line("$plan · ${rate.label} sensors · TouchSense ${if (haptic) "on" else "off"}")
            action("Response and device settings") { settings() }
            line("Learn your grip",17,LIME)
            action(if (profile == null) "Calibrate  ·  30 s" else "Recalibrate  ·  30 s") { run(Task.CALIBRATE) }
            action("AutoTune  ·  9.6 s") { run(Task.VALIDATE) }
            action("GripSync  ·  10 s") { run(Task.GRIP) }
            if (training.isNotEmpty()) action("Calibration and intent report") { results(training) }
        }
    }

    private fun choices() = buildList {
        add(Response.raw); add(Response.standard)
        profile?.let { add(Response.personal(it)) }
        tune?.let { add(it.selected.response) }
        grip?.let { add(Response("GripSync",1f) { GripSync(it) }) }
    }

    private fun settings() {
        clear()
        column(1f).apply {
            line("Steering response",23,TEXT)
            line("Now using ${selected.label()}. Changes apply to the next run.")
            for (option in choices().distinctBy { it.label() }) action(option.label(),option.label()==selected.label()) {
                selected = option; offer = false; home()
            }
            profile?.let { p ->
                for (n in 1..3) action("Personal ${n*25}%") {
                    selected = Response.personal(p,n*.25f); offer = false; home()
                }
            }
            if (profile == null) line("Calibrate for personalized strengths. Run AutoTune to check motion assistance.")
        }
        column(1f,true).apply {
            line("Device settings",23,TEXT)
            action("Performance: $plan") {
                plan = PowerPlan.entries[(plan.ordinal+1)%PowerPlan.entries.size]; rate = plan.rate; settings()
            }
            action("Sensors: ${rate.label}") {
                rate = SensorRate.entries[(rate.ordinal+1)%SensorRate.entries.size]; settings()
            }
            action("TouchSense: ${if (haptic) "on" else "off"}") { haptic = !haptic; settings() }
            line("Tap to cycle. Ultra requests the highest same-resolution mode. Heat can lower the request.",14)
            action("Done",true) { home() }
        }
    }

    private fun live() {
        val rawFirst = pair%2 == 0
        run(Task.TRIAL,if (rawFirst == (first == null)) Response.raw else selected,true)
    }

    private fun run(task: Task, response: Response = if (task == Task.PRACTICE || task == Task.TRIAL) selected else Response.raw,
                    paired: Boolean = false) {
        clear()
        val device = UltraSession(this,plan,rate)
        lateinit var metrics: TextView
        val view = TrialView(this,task,response,device,haptic,{ metrics.text = it }) { recording,report ->
            if (recording == null) home("Trial stopped. Keep your steering thumb down until the timer ends.")
            else process(task, recording, report, response, paired)
        }
        trial = view
        root.addView(view,LinearLayout.LayoutParams(0,-1,.62f))
        column(.38f,true).apply {
            line(if (paired) "Live ${if (first == null) 1 else 2}/2: ${response.label()}" else task.title,20,TEXT)
            line(task.instruction,14)
            action(if (task == Task.PRACTICE) "Finish practice" else "Cancel") {
                if (task == Task.PRACTICE) results("${response.label()}\n${view.metrics()}") else home()
            }
            metrics = line("Measuring…",13,CYAN)
        }
        device.start()
    }

    private fun process(task: Task, data: Recording, metrics: String, response: Response, paired: Boolean) {
        clear(); busy = true
        column(1f).line("Analyzing ${task.title.lowercase()} on this phone…",20,TEXT)
        executor.execute {
            val result = when (task) {
                Task.CALIBRATE -> calibrate(data)
                Task.VALIDATE -> validate(data)
                Task.GRIP -> {
                    val model = GripModel.fit(data.samples,data.taps)
                    if (model == null) "No repeatable impulse in ${data.taps.size} taps. Hold steady and space taps at least 250 ms apart. Previous settings kept."
                    else { grip = model; "GripSync qualified on the held-out taps. Choose it in response settings." }
                }
                Task.TRIAL -> score(data,response,paired)
                Task.PRACTICE -> error("No practice recording")
            }
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                busy = false
                val text = "$result\n\n$metrics"
                if (paired && first == null) {
                    first = text
                    clear()
                    column(1f).apply {
                        line("First run complete",24,TEXT)
                        line("Repeat the same task with the other response to compare two live runs.")
                        action("Start second run",true) { live() }
                        action("Discard pair") { home() }
                    }
                } else {
                    if (paired) pair++
                    results(if (paired) "Two separate live inputs\n\n$first\n\n$text" else text,task)
                    first = null
                }
            }
        }
    }

    private fun calibrate(data: Recording): String {
        val cal = data.calibration
        if (!cal.hasCoverage()) return "Not enough coverage. Hold each direction, then follow both sweeps. Previous settings kept."
        val trained = fit(cal.samples)
        if (trained is FitResult.Retry) return "${trained.reason} Previous settings kept."
        profile = (trained as FitResult.Success).profile
        motion = fitMotion(cal.samples)
        tune = null; grip = null; stability = Stability(); offer = false
        selected = Response.personal(trained.profile)
        val test = IntentExperiment.run(cal.samples)
        training = "Personal response ready. ${if (motion == null) "Motion did not qualify." else "Motion needs AutoTune validation."}\n" +
            "Run AutoTune with fresh input to compare assistance strengths.\n\n" +
            if (test == null) "Too few independent cue samples for the intent experiment." else
                "CPU experiment · ${test.windows} withheld windows\nHold vs move: CNN ${(100*test.holdVsMove).f(1)}%, logistic ${(100*test.logistic).f(1)}%\n" +
                "Hold / slow / fast: CNN ${(100*test.threeWay).f(1)}% · p95 ${test.p95Micros.f(1)} µs\nThe CNN only measures cue agreement."
        return training
    }

    private fun validate(data: Recording): String {
        val rec = AutoTune.evaluate(data.samples,profile,motion) ?: return "Missed a hold, nudge or turn. Follow all three sequences. Previous settings kept."
        tune = rec
        selected = rec.selected.response
        return "Selected ${selected.label()} · ${(100*rec.reduction).f(1)}% less hold spread vs Raw\n" +
            "Each row shows hold spread, worst added response time and repeated wins.\n\n" +
            rec.scores.joinToString("\n") { "${it.response.label()}: ${it.spread.f(4)} · ${it.worstDelayMs?.let { d -> "$d ms" } ?: "missed"} · ${it.wins}/3" }
    }

    private fun score(data: Recording, response: Response, paired: Boolean): String {
        fun replay(r: Response) = PrecisionTrial.replay(data.samples,data.taps,r.create())
        val raw = replay(Response.raw)
        val hold = if (data.taps.any { it.ms < 1950 }) null else stability.observe(raw.subList(160,390))
        offer = hold?.offerMore == true
        val summary = if (hold == null) "Hold excluded: keep the stick steady and up." else
            "Raw hold RMS ${hold.rms.f(4)} · ${hold.reversalsPerSec.f(1)} reversals/s · Directional coherence ${hold.coherence.f(2)} · ${hold.change?.let { "change ${it.f(4)}" } ?: "learning baseline"}"
        val lanes = if (paired) listOf(response) else (choices()+response).distinctBy { it.label() }
        val paths = mutableListOf<Lane>()
        val rows = lanes.joinToString("\n\n") {
            val path = if (it === Response.raw) raw else replay(it)
            val evidence = PrecisionTrial.score(path,data.taps)
            val tag = if (it.label() == tune?.selected?.response?.label()) " (AutoTune)" else ""
            if (!paired) paths += Lane(it.label()+tag,path)
            "${it.label()}$tag\n${evidence.summary()}"
        }
        if (!paired) {
            comparison = paths
            tapTicks = data.taps.map { (it.ms/5).toInt() }
        }
        return (if (paired) "Live response: ${response.label()}" else "Same input replay · live ${response.label()}") +
            "\n$summary\n\n$rows\n\nLateral RMS in stick-seconds. Turn time starts at the cue. Kick and overshoot in stick radii."
    }

    private fun compare() {
        clear(); viewingComparison = true
        val plot = ReplayView(this,comparison,tapTicks)
        lateinit var title: TextView
        lateinit var readout: TextView
        fun read() {
            val t = plot.tick
            val lane = comparison[plot.lane]
            title.text = lane.label
            readout.text = "${(t*.005).f(3)} s  ·  Horizontal: ${comparison[0].horizontal[t].f()} / ${lane.horizontal[t].f()}"
        }
        column(.65f).apply {
            readout = line("",16,TEXT)
            addView(plot,LinearLayout.LayoutParams(-1,dp(196)))
            addView(SeekBar(context).apply {
                contentDescription = "Replay time"
                max = 1999; progress = plot.tick
                progressTintList = ColorStateList.valueOf(LIME)
                thumbTintList = progressTintList
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onStartTrackingTouch(bar: SeekBar) = Unit
                    override fun onStopTrackingTouch(bar: SeekBar) = Unit
                    override fun onProgressChanged(bar: SeekBar, progress: Int, user: Boolean) {
                        plot.tick = progress; read()
                    }
                })
            },LinearLayout.LayoutParams(-1,dp(48)))
        }
        column(.35f,true).apply {
            line(comparison.first().label,18,CYAN)
            title = line("",18,LIME)
            read()
            line("Vertical marks show taps. The corridor ends at 7 s, before the nudge and turn.",14)
            if (comparison.size > 2) action("Next response",true) {
                plot.lane = plot.lane%(comparison.size-1)+1; read()
            }
            action("Back to lab") { home() }
        }
    }

    private fun results(text: String, task: Task? = null) {
        clear(); lastResult = text; lastTask = task
        column(.68f).apply {
            line(task?.title ?: "Session report",24,TEXT)
            line(text,15)
        }
        column(.32f,true).apply {
            if (task == Task.TRIAL && text.startsWith("Same input")) action("Compare paths") { compare() }
            action("Back to lab",true) { home() }
            if (task == Task.CALIBRATE && profile != null) action("Run AutoTune") { run(Task.VALIDATE) }
            if (task != null) action("Repeat task") { run(task) }
            action("Copy report") {
                getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("SteadyPlay",text))
                Toast.makeText(this@LabActivity,"Report copied",Toast.LENGTH_SHORT).show()
            }
        }
    }

    @Deprecated("Activity back navigation")
    override fun onBackPressed() = back()

    private fun back() {
        if (atHome || busy) finish() else if (viewingComparison && lastTask == Task.TRIAL) results(lastResult,lastTask) else home()
    }

    override fun onPause() {
        if (trial != null) home("Run stopped when the lab lost focus. Start a new run when ready.")
        super.onPause()
    }

    override fun onDestroy() {
        trial?.stop(); executor.shutdownNow()
        super.onDestroy()
    }
}
