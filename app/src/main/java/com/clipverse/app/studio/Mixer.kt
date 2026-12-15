package com.clipverse.app.studio

/* Pure Kotlin audio mixer, used by both preview playback and export. */

const val SAMPLE_RATE = 44100

interface PcmSource {
    val frames: Int
    /** channel 0 or 1, value in 16-bit range */
    fun sample(frame: Int, channel: Int): Float
}

/** Synthesised sound for the demo audio files. */
class DemoSound(private val kind: Int, seconds: Float) : PcmSource {
    override val frames = (seconds * SAMPLE_RATE).toInt()

    override fun sample(frame: Int, channel: Int): Float {
        val t = frame.toDouble() / SAMPLE_RATE
        val v = when (kind) {
            7 -> {
                val notes = doubleArrayOf(261.63, 329.63, 392.0, 329.63, 220.0, 261.63, 329.63, 261.63)
                val step = (t * 2).toInt()
                val f = notes[step % notes.size]
                val inStep = t * 2 - step
                Math.sin(2 * Math.PI * f * t) * Math.min(1.0, inStep * 20) * (1 - inStep * 0.7) * 0.25
            }
            8 -> if (t % 0.8 < 0.3) Math.sin(2 * Math.PI * 660 * t) * 0.2 else 0.0
            else -> {
                val total = frames.toDouble() / SAMPLE_RATE
                Math.sin(2 * Math.PI * (200 + 500 * t) * t) * Math.sin(Math.PI * t / total) * 0.3
            }
        }
        return (v * 32767).toFloat()
    }
}

/** Volume of a clip at [local] seconds from its start, including fades. */
fun gainAt(clip: Clip, local: Float): Float {
    if (clip.muted) return 0f
    var g = clip.volume
    if (clip.volumeKeys.isNotEmpty()) g *= pointAt(clip.volumeKeys, local).x
    if (clip.fadeIn > 0f && local < clip.fadeIn) g *= Math.max(0f, local / clip.fadeIn)
    val left = clip.duration - local
    if (clip.fadeOut > 0f && left < clip.fadeOut) g *= Math.max(0f, left / clip.fadeOut)
    return g
}

/** Second order filter (formulas from the Audio EQ Cookbook), stereo state. */
class Biquad {
    private var b0 = 1f
    private var b1 = 0f
    private var b2 = 0f
    private var a1 = 0f
    private var a2 = 0f
    private val x1 = FloatArray(2)
    private val x2 = FloatArray(2)
    private val y1 = FloatArray(2)
    private val y2 = FloatArray(2)

    /** kind: 0 low shelf, 1 high shelf, 2 high pass, 3 low pass */
    fun set(kind: Int, frequency: Double, gainDb: Double) {
        val w = 2 * Math.PI * frequency / SAMPLE_RATE
        val cos = Math.cos(w)
        val alpha = Math.sin(w) / 2 * Math.sqrt(2.0)
        val a = Math.pow(10.0, gainDb / 40)
        val beta = 2 * Math.sqrt(a) * alpha
        val n: DoubleArray
        val d: DoubleArray
        when (kind) {
            0 -> {
                n = doubleArrayOf(a * ((a + 1) - (a - 1) * cos + beta), 2 * a * ((a - 1) - (a + 1) * cos),
                    a * ((a + 1) - (a - 1) * cos - beta))
                d = doubleArrayOf((a + 1) + (a - 1) * cos + beta, -2 * ((a - 1) + (a + 1) * cos),
                    (a + 1) + (a - 1) * cos - beta)
            }
            1 -> {
                n = doubleArrayOf(a * ((a + 1) + (a - 1) * cos + beta), -2 * a * ((a - 1) + (a + 1) * cos),
                    a * ((a + 1) + (a - 1) * cos - beta))
                d = doubleArrayOf((a + 1) - (a - 1) * cos + beta, 2 * ((a - 1) - (a + 1) * cos),
                    (a + 1) - (a - 1) * cos - beta)
            }
            2 -> {
                n = doubleArrayOf((1 + cos) / 2, -(1 + cos), (1 + cos) / 2)
                d = doubleArrayOf(1 + alpha, -2 * cos, 1 - alpha)
            }
            else -> {
                n = doubleArrayOf((1 - cos) / 2, 1 - cos, (1 - cos) / 2)
                d = doubleArrayOf(1 + alpha, -2 * cos, 1 - alpha)
            }
        }
        b0 = (n[0] / d[0]).toFloat()
        b1 = (n[1] / d[0]).toFloat()
        b2 = (n[2] / d[0]).toFloat()
        a1 = (d[1] / d[0]).toFloat()
        a2 = (d[2] / d[0]).toFloat()
    }

    fun run(x: Float, ch: Int): Float {
        val y = b0 * x + b1 * x1[ch] + b2 * x2[ch] - a1 * y1[ch] - a2 * y2[ch]
        x2[ch] = x1[ch]
        x1[ch] = x
        y2[ch] = y1[ch]
        y1[ch] = y
        return y
    }
}

/** Filter memory of one clip, kept while it plays. */
class ClipDsp {
    private var settings = ""
    private val filters = ArrayList<Biquad>()
    private var compressorLevel = 0f
    private var gateLevel = 0f
    private var gateGain = 1f
    private val noise = NoiseGate()

    private fun prepare(c: Clip) {
        val now = "${c.bass} ${c.treble} ${c.lowCut} ${c.highCut}"
        if (now == settings) return
        settings = now
        filters.clear()
        fun add(kind: Int, f: Double, db: Double) {
            val b = Biquad()
            b.set(kind, f, db)
            filters.add(b)
        }
        if (c.bass != 0f) add(0, 200.0, c.bass.toDouble())
        if (c.treble != 0f) add(1, 4000.0, c.treble.toDouble())
        if (c.lowCut) add(2, 150.0, 0.0)
        if (c.highCut) add(3, 5000.0, 0.0)
    }

    /** Processes one stereo frame in place. */
    fun run(c: Clip, frame: FloatArray) {
        if (c.denoise) noise.run(frame)
        prepare(c)
        for (f in filters) {
            frame[0] = f.run(frame[0], 0)
            frame[1] = f.run(frame[1], 1)
        }
        val peak = Math.max(Math.abs(frame[0]), Math.abs(frame[1])) / 32768f
        if (c.gate > 0f) {
            gateLevel = Math.max(peak, gateLevel * 0.9995f)
            val target = if (gateLevel < c.gate * 0.12f) 0f else 1f
            gateGain += (target - gateGain) * 0.003f
            frame[0] *= gateGain
            frame[1] *= gateGain
        }
        if (c.compressor > 0f) {
            compressorLevel = if (peak > compressorLevel) compressorLevel + (peak - compressorLevel) * 0.01f
            else compressorLevel * 0.9998f
            val threshold = 0.125f
            var gain = 1f + c.compressor * 0.8f // make-up gain
            if (compressorLevel > threshold) {
                val ratio = 1f + c.compressor * 5f
                gain *= Math.pow((compressorLevel / threshold).toDouble(), (1.0 / ratio - 1.0)).toFloat()
            }
            frame[0] *= gain
            frame[1] *= gain
        }
    }
}

/**
 * Fills [out] (interleaved stereo) with [count] frames starting at timeline frame [startFrame].
 * Keep [dsp] between calls so audio filters stay continuous.
 */
fun mixAudio(
    scene: Scene, sources: (Int) -> PcmSource?, startFrame: Long,
    out: ShortArray, count: Int, acc: FloatArray, dsp: HashMap<Int, ClipDsp>? = null
) {
    for (i in 0 until count * 2) acc[i] = 0f
    val frame = FloatArray(2)
    for (clip in scene.clips) {
        // a video on the title track (T1) plays without its sound
        if (clip.muted || clip.frozen || isTitleTrack(clip.track)) continue
        val first = Math.round(clip.start.toDouble() * SAMPLE_RATE)
        val source = sources(clip.assetId) ?: continue
        // during a crossfade the clip before keeps sounding past its end
        var tail = 0f
        for (next in scene.clips) {
            if (next.crossfade > 0f && next.track == clip.track && next.id != clip.id &&
                Math.abs(next.start - clip.end) < 0.06f) tail = next.crossfade
        }
        val last = Math.round((clip.end + tail).toDouble() * SAMPLE_RATE)
        val from = Math.max(0L, first - startFrame).toInt()
        val to = Math.min(count.toLong(), last - startFrame).toInt()
        if (to <= from) continue
        var trackGain = scene.master
        var pan = clip.pan
        if (clip.track >= A1) {
            val bus = clip.track - A1
            if (scene.muted[bus]) continue
            trackGain *= scene.volume[bus]
            pan = Math.max(-1f, Math.min(1f, pan + scene.pan[bus]))
        }
        val left = Math.min(1f, 1f - pan)
        val right = Math.min(1f, 1f + pan)
        var effects: ClipDsp? = null
        if (clip.hasAudioEffects()) {
            effects = dsp?.get(clip.id)
            if (effects == null) {
                effects = ClipDsp()
                dsp?.put(clip.id, effects)
            }
        }
        for (i in from until to) {
            val local = (startFrame + i - first).toDouble() / SAMPLE_RATE
            val pos = (clip.offset + local * clip.speed) * SAMPLE_RATE
            val index = pos.toInt()
            if (index < 0 || index >= source.frames - 1) continue
            if (clip.pitch != 1f) pitchedFrame(source, clip.offset.toDouble() * SAMPLE_RATE, startFrame + i - first, clip.speed, clip.pitch, frame)
            else {
                val part = (pos - index).toFloat()
                for (ch in 0..1) {
                    val a = source.sample(index, ch)
                    val b = source.sample(index + 1, ch)
                    frame[ch] = a + (b - a) * part
                }
            }
            effects?.run(clip, frame)
            val t = local.toFloat()
            var gain = gainAt(clip, Math.min(t, clip.duration)) * trackGain
            if (clip.crossfade > 0f && t < clip.crossfade) gain *= t / clip.crossfade
            if (t > clip.duration) gain *= Math.max(0f, 1f - (t - clip.duration) / tail)
            acc[i * 2] += frame[0] * gain * left
            acc[i * 2 + 1] += frame[1] * gain * right
        }
    }
    for (i in 0 until count * 2) out[i] = Math.max(-32768f, Math.min(32767f, acc[i])).toInt().toShort()
}

/** Loudest level per slice (50 slices a second), 0..1, for drawing real waveforms. */
fun peaksOf(source: PcmSource): FloatArray {
    val slice = SAMPLE_RATE / 50
    val result = FloatArray(source.frames / slice + 1)
    var i = 0
    while (i < source.frames) {
        val v = Math.abs(source.sample(i, 0)) / 32768f
        val s = i / slice
        if (v > result[s]) result[s] = v
        i += 7
    }
    return result
}

/**
 * Sound of a nested sequence: its own timeline mixed in blocks, read like a sound file.
 * The mix runs ahead in blocks of [BLOCK] frames, so reading in order is cheap.
 */
class NestedSound(private val scene: Scene, private val sources: (Int) -> PcmSource?) : PcmSource {
    override val frames = Math.max(1, (scene.length() * SAMPLE_RATE).toInt())
    private val dsp = HashMap<Int, ClipDsp>()
    private val out = ShortArray(BLOCK * 2)
    private val work = FloatArray(BLOCK * 2)
    // the last two blocks, so reading across a block edge does not mix again
    private var startA = -1
    private var startB = -1
    private val blockA = FloatArray(BLOCK * 2)
    private val blockB = FloatArray(BLOCK * 2)
    private var nextIsA = true

    @Synchronized
    override fun sample(frame: Int, channel: Int): Float {
        if (frame < 0 || frame >= frames) return 0f
        val start = frame / BLOCK * BLOCK
        val block = when (start) {
            startA -> blockA
            startB -> blockB
            else -> {
                mixAudio(scene, sources, start.toLong(), out, BLOCK, work, dsp)
                val target = if (nextIsA) blockA else blockB
                System.arraycopy(work, 0, target, 0, BLOCK * 2)
                if (nextIsA) startA = start else startB = start
                nextIsA = !nextIsA
                target
            }
        }
        return block[(frame - start) * 2 + channel]
    }

    companion object {
        const val BLOCK = 4096
    }
}

/**
 * Sound lookup for [scene]: files come from [base], nested sequences are mixed from their own timelines.
 */
fun nestedSources(scene: Scene, base: (Asset?) -> PcmSource?): (Int) -> PcmSource? = lookup@{ id ->
    val a = scene.assets[id]
    if (a == null || !a.isNested()) return@lookup base(a)
    synchronized(scene.sounds) {
        scene.sounds[a.sequence] ?: run {
            val inner = scene.nested[a.sequence] ?: return@lookup null
            val sound = NestedSound(inner, nestedSources(inner, base))
            scene.sounds[a.sequence] = sound
            sound
        }
    }
}

/** Every media item a scene uses, inside nested sequences too. */
fun usedAssets(scene: Scene, out: MutableMap<Int, Asset> = LinkedHashMap(), depth: Int = 0): Map<Int, Asset> {
    for (c in scene.clips) scene.assets[c.assetId]?.let { out[it.id] = it }
    if (depth < 8) for (inner in scene.nested.values) usedAssets(inner, out, depth + 1)
    return out
}

