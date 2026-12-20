package dev.steadyplay.lab

import dev.steadyplay.filter.*
import dev.steadyplay.input.*
import kotlin.math.*
import kotlin.random.Random

/** CPU-only shadow experiment. Never modifies the steering response. */
object IntentExperiment {
    data class Report(val windows: Int, val threeWay: Double, val holdVsMove: Double,
                      val logistic: Double, val p95Micros: Double)
    private data class Row(val input: DoubleArray, val label: Int, val features: DoubleArray)
    private const val CHANNELS = 5
    private const val KERNEL = CHANNELS * 3
    private const val MAPS = 8
    private const val POSITIONS = 6

    // Eight time steps -> learned width-three convolutions -> mean ReLU -> softmax.
    private class Network {
        private val random = Random(17)
        private val conv = Array(MAPS) { DoubleArray(KERNEL+1) { random.nextDouble(-.25,.25) } }
        private val out = Array(3) { DoubleArray(MAPS+1) { random.nextDouble(-.25,.25) } }
        private val activations = Array(MAPS) { DoubleArray(POSITIONS) }
        private val pooled = DoubleArray(MAPS+1).apply { this[MAPS] = 1.0 }
        private val logits = DoubleArray(3)

        fun predict(x: DoubleArray): Int {
            for (f in conv.indices) {
                var sum = 0.0
                for (p in 0 until POSITIONS) {
                    var a = conv[f][KERNEL]
                    for (j in 0 until KERNEL) a += x[p*CHANNELS+j]*conv[f][j]
                    activations[f][p] = maxOf(0.0,a)
                    sum += activations[f][p]
                }
                pooled[f] = sum/POSITIONS
            }
            for (c in logits.indices) {
                var z = 0.0
                for (j in pooled.indices) z += out[c][j]*pooled[j]
                logits[c] = z
            }
            return logits.indices.maxBy { logits[it] }
        }

        fun learn(row: Row) {
            val x = row.input
            val peak = logits[predict(x)]
            for (c in logits.indices) logits[c] = exp(logits[c]-peak)
            val total = logits.sum()
            for (c in logits.indices) logits[c] = logits[c]/total - if (row.label == c) 1.0 else 0.0
            for (f in conv.indices) {
                var grad = 0.0
                for (c in logits.indices) grad += logits[c]*out[c][f]
                val step = .015*grad/POSITIONS
                for (p in 0 until POSITIONS) if (activations[f][p] > 0) {
                    conv[f][KERNEL] -= step
                    for (j in 0 until KERNEL) conv[f][j] -= step*x[p*CHANNELS+j]
                }
            }
            for (c in logits.indices) for (j in pooled.indices) out[c][j] -= .015*logits[c]*pooled[j]
        }
    }

    fun run(marks: List<MarkedSample>): Report? {
        // Reserve the tail after the second slow crossing. Keep the final UP sentinel.
        val split = 4250L
        val dev = marks.filter { it.sample.ms % 5000 < split }
        val baseline = (fit(dev) as? FitResult.Success)?.profile ?: return null
        val train = mutableListOf<Row>()
        val test = mutableListOf<Row>()
        val history = ArrayDeque<Sample>()
        val window = TouchWindow(baseline.quality.jitter)
        var last = -100L
        for ((s,cue,settling) in marks) {
            val phase = s.ms % 5000
            if (settling || s.contact != Contact.MOVE || s.ms-last > 45 ||
                history.lastOrNull()?.ms?.let { it % 5000 < split && phase >= split } == true) {
                history.clear(); window.reset()
            }
            last = s.ms
            if (settling || s.contact != Contact.MOVE) continue
            val features = window.push(s)
            if (history.isNotEmpty() && s.ms-history.last().ms < 15) continue
            history.addLast(s)
            if (history.size > 9) history.removeFirst()
            if (features == null || history.size < 9) continue
            val label = when (cue) { Cue.SLOW -> 1; Cue.FAST -> 2; else -> 0 }
            val target = cue.target(phase)
            if (hypot(s.stick.x-target.x,s.stick.y-target.y) > .4 ||
                (label != 0 && abs(target.x-cue.target(phase-100).x) < .04)) continue
            val x = DoubleArray(8*CHANNELS)
            for (i in 0..7) {
                val a = history[i]; val b = history[i+1]
                val dt = (b.ms-a.ms)/1000.0
                val k = i*CHANNELS
                x[k] = ((b.stick.x-a.stick.x)/dt).coerceIn(-4.0,4.0)
                x[k+1] = ((b.stick.y-a.stick.y)/dt).coerceIn(-4.0,4.0)
                x[k+2] = hypot(x[k],x[k+1])
                b.motion?.let { m ->
                    x[k+3] = hypot(hypot(m.gyroX,m.gyroY),m.gyroZ).toDouble().coerceAtMost(3.0)
                    x[k+4] = (hypot(hypot(m.accelX,m.accelY),m.accelZ)-9.81).coerceIn(-3.0,3.0)
                }
            }
            if (x.all { it.isFinite() }) (if (phase < split) train else test).add(Row(x,label,features))
        }
        val classes = (0..2).map { c -> train.filter { it.label == c } }
        if (classes.any { it.size < 12 } || (0..2).any { c -> test.count { it.label == c } < 5 }) return null
        val model = Network()
        val random = Random(19)
        repeat(1400) { for (group in classes) model.learn(group.random(random)) }
        var correct = 0; var binary = 0; var logistic = 0
        val times = test.map { row ->
            val start = System.nanoTime()
            val prediction = model.predict(row.input)
            val ns = System.nanoTime()-start
            if (prediction == row.label) correct++
            if ((prediction == 0) == (row.label == 0)) binary++
            if ((baseline.turnProbability(row.features) < .5) == (row.label == 0)) logistic++
            ns
        }.sorted()
        val n = test.size.toDouble()
        return Report(test.size,correct/n,binary/n,logistic/n,times[ceil(n*.95).toInt()-1]/1000.0)
    }
}
