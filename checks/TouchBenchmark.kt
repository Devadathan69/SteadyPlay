package dev.steadyplay.benchmark

import dev.steadyplay.course.*
import dev.steadyplay.filter.*
import dev.steadyplay.input.*
import java.io.File
import java.util.Locale
import kotlin.math.*

/** Recorded drawing residuals on a scripted course. Labels stay out of Sample. */
object TouchBenchmark {
    private const val TURN = 3125
    private val holds = listOf(500 until 3000, 3500 until 4400, 6900 until 8800)

    private fun read(file: File, end: Long): List<Sample> {
        val rows = file.readLines()
        require(rows.first() == "ms,x,y") { file.name }
        return rows.drop(1).mapIndexed { i, line ->
            val (ms, x, y) = line.split(',')
            val contact = when (i) {
                0 -> Contact.DOWN
                rows.size - 2 -> Contact.UP
                else -> Contact.MOVE
            }
            Sample(ms.toLong(), Stick(x.toFloat(), y.toFloat()), contact)
        }.also { samples ->
            require(samples.first().ms == 0L && samples.last().ms == end && samples.last().stick == Stick.ZERO)
            require(samples.zipWithNext().all { (a,b) -> a.ms <= b.ms })
        }
    }

    private data class Episode(val id: Int, val trace: Trace, val calibration: List<MarkedSample>, val fit: FitResult)

    private fun episode(dir: File, id: Int): Episode {
        val suffix = id.toString().padStart(3, '0') + ".csv"
        val cal = Calibration()
        for (s in read(dir.resolve("cal-$suffix"), 30000)) cal.record(s.ms, s.stick, s.contact)
        val trace = Trace(read(dir.resolve("drive-$suffix"), 9500), 9500, simulated = true)
        require(trace.samples.any { it.ms == TURN.toLong() })
        val result = if (cal.hasCoverage()) fit(cal.samples) else FitResult.Retry("capture coverage")
        return Episode(id, trace, cal.samples, result)
    }

    private data class Score(val rms: Double, val bias: Double, val slowError: Double, val crossing: Int?,
        val passed: Int, val missed: Int, val dock: Long?)

    private fun evaluate(trace: Trace, filter: SteeringFilter): Score {
        val lane = Lane(filter)
        val replay = Replay(trace, listOf(lane))
        var crossing: Int? = null
        var since = -1
        var slow = 0.0
        var wobble = 0.0
        var bias = 0.0
        var count = 0
        val positions = Array(holds.size) { DoubleArray(4) }
        // 1 ms query clock for the turn, otherwise 5 ms; previews never consume future samples.
        var ms = 0
        while (ms < trace.durationMs) {
            replay.seekForward(ms.toLong())
            val x = lane.stick.x.toDouble()
            val y = lane.stick.y.toDouble()
            if (ms in 2800..4100 && crossing == null) {
                // Projection from (0,-.8) to (.8,0) reaches halfway at x+y=0.
                if (x + y < 0) since = -1 else if (since < 0) since = ms
                if (since >= 0 && ms - since >= 20) crossing = since
            }
            if (ms % 5 == 0) {
                for ((index, range) in holds.withIndex()) if (ms in range) {
                    val p = positions[index]
                    p[0] += x; p[1] += y; p[2] += x*x + y*y; p[3]++
                    count++
                }
                if (ms in 4500 until 6500) {
                    val dy = y - .12 * sin(2 * PI * (ms - 4500) / 2000)
                    slow += (x - .8).pow(2) + dy * dy
                }
            }
            ms += if (ms in 2800 until 4100) 1 else 5
        }
        replay.seekForward(trace.durationMs)
        for ((i, p) in positions.withIndex()) {
            val n = p[3]
            val mx = p[0] / n
            val my = p[1] / n
            wobble += max(0.0, p[2] - n * (mx*mx + my*my))
            bias += n * if (i == 0) hypot(mx, my + .8) else hypot(mx - .8, my)
        }
        val course = lane.display
        return Score(sqrt(wobble / count), bias / count, sqrt(slow / 400), crossing,
            course.passed, course.missed, course.elapsedMs.takeIf { course.finished })
    }

    private fun List<Double>.median(): Double = sorted().let { (it[(size - 1) / 2] + it[size / 2]) / 2 }
    private fun List<Int>.p95(): Int = sorted()[ceil(size * .95).toInt() - 1]

    fun verifyMetrics() {
        // Off-tick crossings distinguish event response from the 5 ms physics clock.
        fun step(at: Long, glitch: Boolean = false): Trace {
            val up = Stick(0f, -.8f)
            val right = Stick(.8f, 0f)
            return Trace(buildList {
                add(Sample(0, up, Contact.DOWN))
                if (glitch) {
                    add(Sample(3050, right, Contact.MOVE))
                    add(Sample(3069, up, Contact.MOVE))
                }
                add(Sample(at, right, Contact.MOVE))
                add(Sample(9500, Stick.ZERO, Contact.UP))
            }, 9500, simulated = true)
        }
        val s = evaluate(step(3132, true), Raw())
        check(s.crossing == 3132 && s.rms < 1e-6 && s.bias < 1e-6)
        check(abs(s.slowError - .12 / sqrt(2.0)) < 1e-6)
        check(evaluate(step(4200), Raw()).crossing == null)
        val constant = object : SteeringFilter {
            override fun reset() = Unit
            override fun apply(input: Sample) = Stick.ZERO
        }
        val stopped = evaluate(step(3125), constant)
        check(stopped.rms == 0.0 && abs(stopped.bias - .8) < 1e-6 && stopped.dock == null && stopped.passed == 0)
        println("PASS  replay RMS, bias, slow-error, sustained crossing, non-crossing and DNF")
    }
    private data class Reference(val min: Float, val beta: Float, val derivative: Float) {
        fun create() = OneEuro(min, beta, derivative)
        override fun toString() = "$min/$beta/$derivative"
    }

    private fun stress(root: File, episodes: List<Episode>) {
        val streams = root.resolve("imu").listFiles { f -> f.extension == "csv" }?.sorted() ?: error("Run phone.py first")
        require(streams.size == 96)
        var fresh = 0L
        var total = 0L
        var accepted = 0
        var changed = 0
        for ((i, file) in streams.withIndex()) {
            val source = MotionStress(file)
            val episode = episodes[i % episodes.size]
            val paired = source.pair(episode.calibration.map { it.sample }, 1000)
            val marked = episode.calibration.mapIndexed { j, mark -> mark.copy(sample = paired[j]) }
            fresh += paired.count { it.motion != null }
            total += paired.size - 1
            val motion = fitMotion(marked) ?: continue
            accepted++
            val profile = (episode.fit as? FitResult.Success)?.profile ?: continue
            val drive = source.pair(episode.trace.samples, 32000)
            val touch = newFilter(profile)
            val fusion = withMotion(newFilter(profile), motion)
            for (event in drive) if (fusion.apply(event) != touch.apply(event)) changed++
        }
        println("Unrelated IMU control (development only): $fresh/$total fresh; $accepted/${streams.size} motion fits; $changed altered outputs")
    }

    private fun tune(episodes: List<Episode>, raw: Map<Int, Score>): Reference {
        // Select on development only. Penalize missed/pending gates, DNF, bias and slow error.
        val choices = listOf(.8f, 1.4f, 2.5f).flatMap { hz ->
            listOf(1f, 2f, 4f, 8f).flatMap { beta -> listOf(1f, 2f).map { Reference(hz, beta, it) } }
        }
        return choices.minBy { ref ->
            val scores = episodes.map { evaluate(it.trace, ref.create()) }
            val delays = episodes.zip(scores).map { (e,s) -> (s.crossing ?: 9999) - (raw.getValue(e.id).crossing ?: 0) }
            scores.map { it.rms + it.slowError + it.bias + (5-it.passed) + (if (it.dock == null) 1 else 0) }.median() +
                .0004 * max(0, delays.p95()) + scores.sumOf { 5 - it.passed + (if (it.dock == null) 1 else 0) }
        }
    }

    @JvmStatic fun main(args: Array<String>) {
        Locale.setDefault(Locale.ROOT)
        require(args.size in 2..3 && (args.size == 2 || args[2] == "--include-live")) {
            "Usage: TouchBenchmark <data-dir> <dev|test> [--include-live]"
        }
        val root = File(args[0])
        val dir = root.resolve("replays")
        val split = args[1]
        val includeLive = args.size == 3
        val ids = when (split) {
            "dev" -> 1..58 step 2
            "test" -> 2..58 step 2
            else -> error("Use dev or test")
        }
        val control = episode(dir, 0)
        val clean = evaluate(control.trace, Raw())
        // The 60 Hz sample-and-hold command lags the analytic sine by up to 17 ms.
        check(clean.crossing == TURN && clean.rms < 1e-6 && clean.slowError < .12 * PI * .017 &&
            clean.passed == 5 && clean.dock == 8775L) { clean }
        val episodes = ids.map { episode(dir, it) }
        val raw = episodes.associate { it.id to evaluate(it.trace, Raw()) }
        if (split == "dev") stress(root, episodes)
        val ref = Reference(.8f, 1f, 2f)
        if (split == "dev") check(tune(episodes, raw) == ref) { "Development reference selection changed" }
        val dev = if (split == "dev") episodes else (1..58 step 2).map { episode(dir, it) }
        val shared = dev.mapNotNull { (it.fit as? FitResult.Success)?.profile }
            .sortedBy { it.quality.jitter }.let { it[it.size / 2] }
        println("$split: ${episodes.size} participant pairs; reference=$ref; clean control=$clean")
        val results = linkedMapOf<String, MutableMap<Int, Score>>()
        val output = root.resolve(if (includeLive) "scores-live-$split.csv" else "scores-$split.csv")
        output.printWriter().use { out ->
            out.println("id,mode,fit,rms,bias,slowRmse,delayMs,passed,missed,pending,dockMs")
            for (e in episodes) {
                val profile = (e.fit as? FitResult.Success)?.profile
                if (profile == null) println("Retry ${e.id}: ${e.fit}; fallback to reference")
                fun add(name: String, s: Score) {
                    results.getOrPut(name) { mutableMapOf() }[e.id] = s
                    val anchor = raw.getValue(e.id).crossing
                    val delay = if (anchor != null && s.crossing != null) s.crossing - anchor else null
                    out.println(listOf(e.id,name,profile != null,s.rms,s.bias,s.slowError,delay ?: "",s.passed,
                        s.missed,5 - s.passed - s.missed,s.dock ?: "").joinToString(","))
                }
                add("Raw", raw.getValue(e.id))
                val reference = evaluate(e.trace, ref.create())
                check(reference == evaluate(e.trace, OneEuro())) { "App and runner baselines disagree" }
                add("OneEuro", reference)
                add("V1", evaluate(e.trace, profile?.let { originalFilter(it) } ?: ref.create()))
                add("V2", evaluate(e.trace, profile?.let { newFilter(it) } ?: ref.create()))
                add("SharedV2", evaluate(e.trace, newFilter(shared)))
                val ablation = profile?.let { Profile(it.quality, it.means, it.scales, List(it.weights.size) { 0.0 }, -80.0) }
                add("NoClassifier", evaluate(e.trace, ablation?.let { newFilter(it) } ?: ref.create()))
                if (includeLive) {
                    add("PreviousLive", evaluate(e.trace, profile?.let { previousLiveFilter(it) } ?: ref.create()))
                    add("Live", evaluate(e.trace, profile?.let { newLiveFilter(it) } ?: ref.create()))
                }
            }
        }
        for ((name, byId) in results) {
            val scores = byId.values
            val delay = byId.mapNotNull { (id,s) -> raw.getValue(id).crossing?.let { start -> s.crossing?.minus(start) } }
            val timing = if (delay.isEmpty()) "NA" else "${delay.map { it.toDouble() }.median()}/${delay.p95()}"
            println("%s hold=%.6f bias=%.6f slow=%.6f delay=%s missing=%d pass=%d miss=%d pending=%d finish=%d".format(
                name, scores.map { it.rms }.median(), scores.map { it.bias }.median(), scores.map { it.slowError }.median(),
                timing, scores.size-delay.size, scores.sumOf { it.passed }, scores.sumOf { it.missed },
                scores.sumOf { 5-it.missed-it.passed }, scores.count { it.dock != null }))
        }
    }
}
