package com.clipverse.app.studio

/* Loudness in LUFS (ITU-R BS.1770-4 / EBU R128) and scene changes. Pure Kotlin. */

/** One second-order filter section (normalised coefficients), one channel. */
private class Section(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
    private var x1 = 0.0
    private var x2 = 0.0
    private var y1 = 0.0
    private var y2 = 0.0

    fun run(x: Double): Double {
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1
        x1 = x
        y2 = y1
        y1 = y
        return y
    }
}

/**
 * Measures integrated loudness the way broadcasters and YouTube / TikTok do:
 * K-weighting, 400 ms blocks every 100 ms, absolute gate -70 LUFS and relative gate -10 LU.
 * Samples are -1..1, two channels.
 */
class LoudnessMeter(private val rate: Int) {
    private val shelf = Array(2) { highShelf() }
    private val highPass = Array(2) { highPass() }
    private val step = rate / 10                     // 100 ms
    private var inStep = 0
    private val stepSum = DoubleArray(2)
    private val steps = ArrayList<DoubleArray>()     // mean square of each 100 ms, per channel
    var peak = 0f
        private set

    // the BS.1770 pre-filter and RLB high-pass for any sample rate (same numbers as the standard at 48 kHz)
    private fun highShelf(): Section {
        val f0 = 1681.974450955533
        val g = 3.999843853973347
        val q = 0.7071752369554196
        val k = Math.tan(Math.PI * f0 / rate)
        val vh = Math.pow(10.0, g / 20.0)
        val vb = Math.pow(vh, 0.4996667741545416)
        val a0 = 1.0 + k / q + k * k
        return Section((vh + vb * k / q + k * k) / a0, 2.0 * (k * k - vh) / a0, (vh - vb * k / q + k * k) / a0,
            2.0 * (k * k - 1.0) / a0, (1.0 - k / q + k * k) / a0)
    }

    private fun highPass(): Section {
        val f0 = 38.13547087602444
        val q = 0.5003270373238773
        val k = Math.tan(Math.PI * f0 / rate)
        val a0 = 1.0 + k / q + k * k
        return Section(1.0, -2.0, 1.0, 2.0 * (k * k - 1.0) / a0, (1.0 - k / q + k * k) / a0)
    }

    fun add(left: Float, right: Float) {
        val l = Math.abs(left)
        val r = Math.abs(right)
        if (l > peak) peak = l
        if (r > peak) peak = r
        val kl = highPass[0].run(shelf[0].run(left.toDouble()))
        val kr = highPass[1].run(shelf[1].run(right.toDouble()))
        stepSum[0] += kl * kl
        stepSum[1] += kr * kr
        inStep++
        if (inStep == step) {
            steps.add(doubleArrayOf(stepSum[0] / step, stepSum[1] / step))
            stepSum[0] = 0.0
            stepSum[1] = 0.0
            inStep = 0
        }
    }

    private fun lufs(power: Double) = -0.691 + 10 * Math.log10(power)

    /** Integrated loudness in LUFS; -70 or less means (almost) silence. */
    fun integrated(): Double {
        if (steps.size < 4) return Double.NEGATIVE_INFINITY
        val blocks = ArrayList<Double>()
        for (i in 3 until steps.size) {
            var power = 0.0
            for (j in i - 3..i) power += steps[j][0] + steps[j][1]
            blocks.add(power / 4)
        }
        val loud = blocks.filter { lufs(it) > -70.0 }
        if (loud.isEmpty()) return Double.NEGATIVE_INFINITY
        val gate = lufs(loud.average()) - 10.0
        val kept = loud.filter { lufs(it) > gate }
        if (kept.isEmpty()) return Double.NEGATIVE_INFINITY
        return lufs(kept.average())
    }

    /** Highest sample level in dBFS. */
    fun peakDb(): Double = if (peak <= 0f) Double.NEGATIVE_INFINITY else 20 * Math.log10(peak.toDouble())
}

/** Measures what [scene] sounds like from [from] to [to] seconds. */
fun measureLoudness(scene: Scene, sources: (Int) -> PcmSource?, from: Float, to: Float,
                    progress: (Int) -> Unit = {}, cancelled: () -> Boolean = { false }): LoudnessMeter {
    val meter = LoudnessMeter(SAMPLE_RATE)
    val first = Math.round(from.toDouble() * SAMPLE_RATE)
    val total = Math.max(0L, Math.round(to.toDouble() * SAMPLE_RATE) - first)
    val out = ShortArray(8192)
    val acc = FloatArray(8192)
    val dsp = HashMap<Int, ClipDsp>()
    var done = 0L
    var lastShown = -1
    while (done < total && !cancelled()) {
        val count = Math.min(4096L, total - done).toInt()
        mixAudio(scene, sources, first + done, out, count, acc, dsp)
        // the unclipped mix, so loud parts are measured as they are
        for (i in 0 until count) meter.add(acc[i * 2] / 32768f, acc[i * 2 + 1] / 32768f)
        done += count
        val p = (done * 100 / total).toInt()
        if (p != lastShown) {
            lastShown = p
            progress(p)
        }
    }
    return meter
}

/**
 * How much to multiply the volume by to reach [target] LUFS, kept so the loudest sample stays at or under
 * [ceiling] dBFS. Returns the factor and the loudness it gives.
 */
fun normalizeGain(measured: Double, peakDb: Double, target: Double, ceiling: Double = -1.0): Pair<Float, Double> {
    if (measured.isInfinite()) return Pair(1f, measured)
    var db = target - measured
    if (!peakDb.isInfinite() && peakDb + db > ceiling) db = ceiling - peakDb
    return Pair(Math.pow(10.0, db / 20.0).toFloat(), measured + db)
}

// ---------- scene changes ----------

/** How different two small grey pictures are: 0 = same, 1 = completely different. */
fun pictureChange(a: IntArray, b: IntArray, n: Int): Float {
    // half from the pixels themselves, half from their brightness spread (robust to small movements)
    var diff = 0L
    val ha = IntArray(16)
    val hb = IntArray(16)
    for (i in 0 until n) {
        diff += Math.abs(a[i] - b[i])
        ha[Math.min(15, a[i] shr 4)]++
        hb[Math.min(15, b[i] shr 4)]++
    }
    var hist = 0
    for (i in 0 until 16) hist += Math.abs(ha[i] - hb[i])
    val pixel = diff.toFloat() / (n * 255f)
    val spread = hist.toFloat() / (2f * n)
    return (pixel + spread) / 2f
}

/**
 * Times of scene changes from [changes] (change between sample i-1 and i, sampled every [step] seconds).
 * A cut is a change clearly above the clip's normal movement, and at least [minGap] seconds from the last one.
 */
fun sceneCuts(changes: FloatArray, step: Float, sensitivity: Float = 0.5f, minGap: Float = 0.8f): List<Float> {
    if (changes.size < 3) return emptyList()
    var sum = 0.0
    for (c in changes) sum += c
    val mean = sum / changes.size
    var spread = 0.0
    for (c in changes) spread += (c - mean) * (c - mean)
    val sd = Math.sqrt(spread / changes.size)
    // sensitivity 0..1: 1 finds the most cuts
    val k = 5.0 - 3.5 * sensitivity
    val floor = 0.22 - 0.14 * sensitivity
    val limit = Math.max(floor, mean + k * sd)
    val cuts = ArrayList<Float>()
    var last = -1000f
    for (i in 1 until changes.size) {
        val c = changes[i]
        if (c < limit) continue
        // only the peak of a change counts, not the frames around it
        if (i + 1 < changes.size && changes[i + 1] > c) continue
        if (changes[i - 1] > c) continue
        val t = i * step
        if (t - last < minGap) continue
        cuts.add(t)
        last = t
    }
    return cuts
}
