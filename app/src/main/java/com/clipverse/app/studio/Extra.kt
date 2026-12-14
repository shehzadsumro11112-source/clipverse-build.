package com.clipverse.app.studio

/*
 * Colour looks (.cube and the app's filters), skin retouch, voice effects, noise reduction and the timeline
 * sums behind AutoCut, Beat Sync and speed curves. Pure Kotlin (no Android imports), tested on a PC/JVM.
 */

// ---------- 3D colour tables ----------

/** A colour table: [size] steps per colour, red changes fastest; entries are 0xRRGGBB. */
class Lut3d(val size: Int, val data: IntArray) {
    companion object {
        /** Builds a table from a colour function (values 0..1 in, 0xRRGGBB out). */
        fun from(size: Int, f: (Float, Float, Float) -> Int): Lut3d {
            val data = IntArray(size * size * size)
            var i = 0
            val max = (size - 1).toFloat()
            for (b in 0 until size) for (g in 0 until size) for (r in 0 until size) data[i++] = f(r / max, g / max, b / max) and 0xFFFFFF
            return Lut3d(size, data)
        }
    }
}

/** Reads the text of a .cube file; null when it is not a usable 3D table. */
fun parseCube(text: String): Lut3d? {
    var size = 0
    val values = ArrayList<Float>()
    for (raw in text.lineSequence()) {
        val line = raw.trim()
        if (line.isEmpty() || line.startsWith("#")) continue
        if (line.startsWith("LUT_3D_SIZE")) {
            size = line.split(Regex("\\s+")).last().toIntOrNull() ?: return null
            continue
        }
        val c = line[0]
        if (!c.isDigit() && c != '-' && c != '.') continue
        val parts = line.split(Regex("\\s+"))
        if (parts.size == 3) for (p in parts) values.add(p.toFloatOrNull() ?: return null)
    }
    if (size < 2 || size > 65 || values.size < size * size * size * 3) return null
    fun byte(v: Float) = Math.max(0, Math.min(255, Math.round(v * 255f)))
    val data = IntArray(size * size * size) { (byte(values[it * 3]) shl 16) or (byte(values[it * 3 + 1]) shl 8) or byte(values[it * 3 + 2]) }
    return Lut3d(size, data)
}

/** Colours [px] with the table (smooth between steps). [amount] 0..1 mixes with the original, [vignette] darkens the corners. */
fun applyLook(px: IntArray, w: Int, h: Int, lut: Lut3d, amount: Float, vignette: Float = 0f) {
    val n = lut.size
    val data = lut.data
    val mix = Math.max(0, Math.min(256, Math.round(amount * 256)))
    val cx = w / 2f
    val cy = h / 2f
    for (i in 0 until w * h) {
        val c = px[i]
        if (c ushr 24 == 0) continue
        val r = (c shr 16) and 255
        val g = (c shr 8) and 255
        val b = c and 255
        // position in the table with 8 bits of fraction
        val pr = r * (n - 1) * 256 / 255
        val pg = g * (n - 1) * 256 / 255
        val pb = b * (n - 1) * 256 / 255
        val r0 = pr shr 8
        val g0 = pg shr 8
        val b0 = pb shr 8
        val fr = pr and 255
        val fg = pg and 255
        val fb = pb and 255
        val dr = if (r0 < n - 1) 1 else 0
        val dg = if (g0 < n - 1) n else 0
        val db = if (b0 < n - 1) n * n else 0
        val at = r0 + g0 * n + b0 * n * n
        var outR = 0
        var outG = 0
        var outB = 0
        // the eight table entries around the colour
        for (k in 0 until 8) {
            // the eight weights add up to 65536
            val weight = ((if (k and 1 == 0) 256 - fr else fr) * (if (k and 2 == 0) 256 - fg else fg) *
                    (if (k and 4 == 0) 256 - fb else fb)) ushr 8
            if (weight == 0) continue
            val v = data[at + (if (k and 1 == 0) 0 else dr) + (if (k and 2 == 0) 0 else dg) + (if (k and 4 == 0) 0 else db)]
            outR += ((v shr 16) and 255) * weight
            outG += ((v shr 8) and 255) * weight
            outB += (v and 255) * weight
        }
        outR = (outR + 32768) shr 16
        outG = (outG + 32768) shr 16
        outB = (outB + 32768) shr 16
        if (vignette > 0f) {
            val dx = (i % w - cx) / w
            val dy = (i / w - cy) / h
            var t = (Math.sqrt((dx * dx + dy * dy).toDouble()).toFloat() - 0.3f) / 0.45f
            t = Math.max(0f, Math.min(1f, t))
            val keep = 1f - vignette * t * t * (3f - 2f * t)
            outR = (outR * keep).toInt()
            outG = (outG * keep).toInt()
            outB = (outB * keep).toInt()
        }
        outR = r + (outR - r) * mix / 256
        outG = g + (outG - g) * mix / 256
        outB = b + (outB - b) * mix / 256
        px[i] = (c and -0x1000000) or (Math.min(255, outR) shl 16) or (Math.min(255, outG) shl 8) or Math.min(255, outB)
    }
}

// ---------- retouch ----------

private fun step(e0: Float, e1: Float, x: Float): Float {
    val t = Math.max(0f, Math.min(1f, (x - e0) / (e1 - e0)))
    return t * t * (3f - 2f * t)
}

/** How much a colour looks like skin, 0..1 (the same test as the other editor). */
fun skinOf(c: Int): Float {
    val r = ((c shr 16) and 255) / 255f
    val g = ((c shr 8) and 255) / 255f
    val b = (c and 255) / 255f
    val cb = -0.168736f * r - 0.331264f * g + 0.5f * b + 0.5f
    val cr = 0.5f * r - 0.418688f * g - 0.081312f * b + 0.5f
    val a = step(0.26f, 0.31f, cb) * (1f - step(0.50f, 0.55f, cb))
    val d = step(0.51f, 0.55f, cr) * (1f - step(0.69f, 0.74f, cr))
    return a * d * step(0.12f, 0.25f, 0.299f * r + 0.587f * g + 0.114f * b)
}

/** Smooths, brightens and reddens skin only; edges (eyes, lips, hair) stay sharp. All three are 0..1. */
fun retouch(px: IntArray, temp: IntArray, w: Int, h: Int, smooth: Float, bright: Float, rosy: Float) {
    if (smooth <= 0f && bright <= 0f && rosy <= 0f) return
    System.arraycopy(px, 0, temp, 0, w * h)
    val unit = Math.max(1f, w / 720f) * (0.5f + smooth)
    val offsets = Array(16) { k ->
        val a = k * 0.3927
        val radius = if (k % 2 == 0) 6 else 3
        intArrayOf(Math.round(Math.cos(a) * radius * unit).toInt(), Math.round(Math.sin(a) * radius * unit).toInt())
    }
    for (y in 0 until h) for (x in 0 until w) {
        val i = y * w + x
        val c = temp[i]
        if (c ushr 24 == 0) continue
        val m = skinOf(c)
        if (m <= 0.01f) continue
        val r = (c shr 16) and 255
        val g = (c shr 8) and 255
        val b = c and 255
        var nr = r.toFloat()
        var ng = g.toFloat()
        var nb = b.toFloat()
        if (smooth > 0f) {
            var sr = nr
            var sg = ng
            var sb = nb
            var total = 1f
            for (o in offsets) {
                val xx = Math.max(0, Math.min(w - 1, x + o[0]))
                val yy = Math.max(0, Math.min(h - 1, y + o[1]))
                val s = temp[yy * w + xx]
                val er = ((s shr 16) and 255) - r
                val eg = ((s shr 8) and 255) - g
                val eb = (s and 255) - b
                val weight = 1f / (1f + (er * er + eg * eg + eb * eb) * 0.0012f).let { it * it }
                sr += ((s shr 16) and 255) * weight
                sg += ((s shr 8) and 255) * weight
                sb += (s and 255) * weight
                total += weight
            }
            val k = smooth * m
            nr += (sr / total - nr) * k
            ng += (sg / total - ng) * k
            nb += (sb / total - nb) * k
        }
        val lift = bright * 0.14f * m
        nr += lift * (255f - nr)
        ng += lift * (255f - ng)
        nb += lift * (255f - nb)
        nr += 0.07f * 255f * rosy * m
        ng -= 0.015f * 255f * rosy * m
        px[i] = (c and -0x1000000) or (Math.max(0, Math.min(255, nr.toInt())) shl 16) or
                (Math.max(0, Math.min(255, ng.toInt())) shl 8) or Math.max(0, Math.min(255, nb.toInt()))
    }
}

// ---------- voice effects ----------

private const val GRAIN = SAMPLE_RATE / 25      // 40 ms
private const val HOP = GRAIN / 2

/**
 * One stereo frame of a clip with its pitch changed by [pitch] and its length kept: short overlapping pieces are
 * read faster or slower. [local] = frames from the clip start. It has no memory, so preview and export match.
 */
fun pitchedFrame(source: PcmSource, offsetFrames: Double, local: Long, speed: Float, pitch: Float, frame: FloatArray) {
    frame[0] = 0f
    frame[1] = 0f
    val newest = local / HOP
    for (k in newest - 1..newest) {
        if (k < -1) continue
        val inside = local - k * HOP
        if (inside < 0 || inside >= GRAIN) continue
        val window = 0.5f - 0.5f * Math.cos(2.0 * Math.PI * inside / GRAIN).toFloat()
        val pos = offsetFrames + (k * HOP).toDouble() * speed + inside * pitch.toDouble()
        val index = pos.toInt()
        if (index < 0 || index >= source.frames - 1) continue
        val part = (pos - index).toFloat()
        for (ch in 0..1) {
            val a = source.sample(index, ch)
            frame[ch] += (a + (source.sample(index + 1, ch) - a) * part) * window
        }
    }
}

/** Removes low rumble and turns the background noise down while nobody speaks. */
class NoiseGate {
    private val previousIn = FloatArray(2)
    private val previousOut = FloatArray(2)
    private var level = 0f
    private var floor = 0.01f
    private var gain = 1f
    private val high = 1f - (2f * Math.PI.toFloat() * 90f / SAMPLE_RATE)
    private fun rate(seconds: Float) = 1f - Math.exp(-1.0 / (seconds * SAMPLE_RATE)).toFloat()
    private val attack = rate(0.005f)
    private val release = rate(0.12f)
    private val up = rate(0.015f)
    private val down = rate(0.08f)
    private val rise = rate(6f)

    /** Processes one stereo frame (16-bit range) in place. */
    fun run(frame: FloatArray) {
        var peak = 0f
        for (c in 0..1) {
            val x = frame[c] / 32768f
            val y = high * (previousOut[c] + x - previousIn[c])
            previousIn[c] = x
            previousOut[c] = y
            frame[c] = y * 32768f
            peak = Math.max(peak, Math.abs(y))
        }
        level += (peak - level) * (if (peak > level) attack else release)
        floor = if (level < floor) Math.max(level, 0.0008f) else floor + (level - floor) * rise
        val target = if (level > floor * 2.2f + 0.004f) 1f else 0.12f
        gain += (target - gain) * (if (target > gain) up else down)
        frame[0] *= gain
        frame[1] *= gain
    }
}

// ---------- AutoCut, Beat Sync, speed curves ----------

/** A second part of a clip: [from]..[to] seconds of its source. */
class Part(val from: Float, val to: Float)

private fun Project.copyPart(clip: Clip, start: Float, offset: Float, duration: Float, speed: Float, first: Boolean, last: Boolean): Clip {
    val piece = clip.copy(id = if (first) clip.id else newClipId(), start = start, offset = offset, duration = duration, speed = speed,
        transition = if (first) clip.transition else "None", fadeIn = if (first) clip.fadeIn else 0f,
        fadeOut = if (last) clip.fadeOut else 0f, crossfade = if (first) clip.crossfade else 0f,
        animIn = if (first) clip.animIn else "", animOut = if (last) clip.animOut else "")
    piece.moveKeys(-(offset - clip.offset) / clip.speed)
    return piece
}

/**
 * Keeps only [keep] (source seconds) of a clip, puts the parts one after another and pulls the later clips of the
 * track back. Returns how many seconds were removed (0 = nothing changed).
 */
fun Project.keepOnly(clip: Clip, keep: List<Part>): Float {
    val sourceEnd = clip.offset + clip.duration * clip.speed
    val parts = keep.map { Part(Math.max(clip.offset, it.from), Math.min(sourceEnd, it.to)) }
        .filter { (it.to - it.from) / clip.speed >= 0.1f }.sortedBy { it.from }
    if (parts.isEmpty()) return 0f
    val removed = clip.duration - parts.map { (it.to - it.from) / clip.speed }.sum()
    if (removed < 0.05f) return 0f
    val oldEnd = clip.end
    val pieces = ArrayList<Clip>()
    var at = clip.start
    for ((i, p) in parts.withIndex()) {
        val length = (p.to - p.from) / clip.speed
        pieces.add(copyPart(clip, at, p.from, length, clip.speed, i == 0, i == parts.lastIndex))
        at += length
    }
    val later = clips.filter { it.track == clip.track && it.id != clip.id && it.start >= oldEnd - 0.001f }
    clips.removeAll { it.id == clip.id }
    clips.addAll(pieces)
    for (c in later) c.start = Math.max(0f, c.start - removed)
    return removed
}

/** Cuts the main video (V1) at [times]; layers above stay whole. Returns the number of cuts made. */
fun Project.cutAt(times: List<Float>): Int {
    var made = 0
    for (t in times.sorted()) {
        val under = clips.filter {
            it.track == V1 && !locked[it.track] && it.assetId != -1 && t > it.start + 0.3f && t < it.end - 0.3f
        }
        for (c in under) if (split(c, t) != null) made++
    }
    return made
}

/** Timeline times of the [beats] (source seconds) of the music clip [music], taking every [every]th one. */
fun beatTimes(music: Clip, beats: List<Float>, every: Int): List<Float> {
    val out = ArrayList<Float>()
    for ((i, b) in beats.withIndex()) {
        if (i % Math.max(1, every) != 0) continue
        val t = music.start + (b - music.offset) / music.speed
        if (t > music.start + 0.05f && t < music.end - 0.05f) out.add(t)
    }
    return out
}

/**
 * Speed curve: the clip is cut into [curve] parts (share of the source, speed). Later clips of the track move so
 * nothing overlaps. Returns false when the clip is too short for it.
 */
fun Project.speedCurve(clip: Clip, curve: List<Pair<Float, Float>>): Boolean {
    val span = clip.duration * clip.speed
    if (curve.isEmpty() || curve.any { span * it.first / it.second < 0.1f }) return false
    val oldEnd = clip.end
    val pieces = ArrayList<Clip>()
    var at = clip.start
    var offset = clip.offset
    for ((i, part) in curve.withIndex()) {
        val length = span * part.first / part.second
        val piece = copyPart(clip, at, offset, length, part.second, i == 0, i == curve.lastIndex)
        pieces.add(piece)
        at += length
        offset += span * part.first
    }
    val later = clips.filter { it.track == clip.track && it.id != clip.id && it.start >= oldEnd - 0.001f }.sortedBy { it.start }
    clips.removeAll { it.id == clip.id }
    clips.addAll(pieces)
    val change = at - oldEnd
    for (c in later) c.start = Math.max(0f, c.start + change)
    return true
}

/** How much a picture of [width] x [height] has to grow to fill a frame of [frameAspect] (it is first fitted inside). */
fun fillScale(width: Int, height: Int, frameAspect: Float): Float {
    if (width <= 0 || height <= 0 || frameAspect <= 0f) return 1f
    val picture = width.toFloat() / height
    return Math.max(picture / frameAspect, frameAspect / picture)
}

// ---------- clip animations and moving stickers ----------

val CLIP_ANIMS = arrayOf("None", "Fade", "Zoom", "Slide", "Spin", "Pop", "Drop")
val STICKER_MOTIONS = arrayOf("Pulse", "Shake", "Float", "Swing")
const val ANIM_SECONDS = 0.6f

/** Where and how a picture is drawn at one moment: alpha, size, shift (share of the frame) and turn in degrees. */
class Motion(var alpha: Float = 1f, var scale: Float = 1f, var dx: Float = 0f, var dy: Float = 0f, var turn: Float = 0f) {
    val still get() = alpha == 1f && scale == 1f && dx == 0f && dy == 0f && turn == 0f
}

private fun addAnim(m: Motion, name: String, p: Float) {
    // p: 0 = not there yet, 1 = fully there
    val q = 1f - p
    when (name) {
        "Fade" -> m.alpha *= p
        "Zoom" -> { m.alpha *= p; m.scale *= 0.4f + 0.6f * p }
        "Slide" -> m.dx -= q
        "Spin" -> { m.alpha *= p; m.turn += q * 360f; m.scale *= 0.2f + 0.8f * p }
        "Pop" -> { m.alpha *= Math.min(1f, p * 3f); m.scale *= p * (1f + 0.6f * q) }
        "Drop" -> m.dy -= q * q
    }
}

fun motionAt(clip: Clip, time: Float): Motion {
    val m = Motion()
    val local = time - clip.start
    val length = Math.min(ANIM_SECONDS, clip.duration / 2f)
    // titles and emoji stickers move here; videos and pictures use the GPU animations
    if (clip.assetId == -1 && length > 0f) {
        if (clip.animIn.isNotEmpty() && local < length) addAnim(m, clip.animIn, Math.max(0f, local / length))
        val left = clip.duration - local
        if (clip.animOut.isNotEmpty() && left < length) addAnim(m, clip.animOut, Math.max(0f, left / length))
    }
    val wave = Math.sin(local * 2.0 * Math.PI)
    when (clip.motion) {
        "Pulse" -> m.scale *= 1f + 0.15f * Math.sin(local * 4.0 * Math.PI).toFloat()
        "Shake" -> m.dx += 0.012f * Math.sin(local * 18.0 * Math.PI).toFloat()
        "Float" -> m.dy += 0.03f * wave.toFloat()
        "Swing" -> m.turn += 14f * wave.toFloat()
    }
    return m
}

// ---------- film looks ----------

val MOVIE_LOOKS = arrayOf("Day for Night", "Code Green", "Two-Strip Colour", "Cross Process", "War Film",
    "Cold Horror", "Western Dust", "Red Only", "Silent Film", "Dream")

/** Colour of one pixel (0..1 in, 0xRRGGBB out) in one of the [MOVIE_LOOKS]. */
fun movieColor(name: String, r: Float, g: Float, b: Float): Int {
    val l = 0.2126f * r + 0.7152f * g + 0.0722f * b
    fun curve(v: Float, amount: Float) = v + (v * v * (3f - 2f * v) - v) * amount
    fun mix(a: Float, b2: Float, t: Float) = a + (b2 - a) * t
    var x = r
    var y = g
    var z = b
    when (name) {
        "Day for Night" -> {
            x = mix(r, l, 0.6f) * 0.32f
            y = mix(g, l, 0.5f) * 0.45f
            z = mix(b, l, 0.3f) * 0.72f + 0.02f
        }
        "Code Green" -> {
            val v = curve(l, 0.6f)
            x = v * 0.35f
            y = v * 1.05f + 0.02f
            z = v * 0.45f
        }
        "Two-Strip Colour" -> {
            val cyan = (g + b) / 2f
            x = curve(r, 0.3f)
            y = curve(mix(g, cyan, 0.75f), 0.3f)
            z = curve(mix(b, cyan, 0.75f), 0.3f)
        }
        "Cross Process" -> {
            x = curve(r, 0.7f)
            y = curve(g, 0.4f) + 0.03f
            z = b * 0.75f + 0.12f
        }
        "War Film" -> {
            x = curve(mix(r, l, 0.55f), 0.5f) * 0.96f
            y = curve(mix(g, l, 0.55f), 0.5f)
            z = curve(mix(b, l, 0.6f), 0.5f) * 0.86f
        }
        "Cold Horror" -> {
            val d = l * l * 0.35f + l * 0.65f
            x = mix(r, d, 0.7f) * 0.82f
            y = mix(g, d, 0.6f) * 0.93f
            z = mix(b, d, 0.6f) * 0.98f + 0.015f
        }
        "Western Dust" -> {
            x = mix(r, l, 0.3f) * 1.1f + 0.06f
            y = mix(g, l, 0.3f) * 0.98f + 0.04f
            z = mix(b, l, 0.45f) * 0.72f + 0.03f
        }
        "Red Only" -> {
            val redness = Math.max(0f, Math.min(1f, (r - Math.max(g, b) * 1.25f) * 5f))
            val v = curve(l, 0.35f)
            x = mix(v, r, redness)
            y = mix(v, g, redness)
            z = mix(v, b, redness)
        }
        "Silent Film" -> {
            val v = curve(l, 0.8f) * 0.92f + 0.05f
            x = v * 1.07f
            y = v * 0.97f
            z = v * 0.8f
        }
        "Dream" -> {
            x = 1f - (1f - r) * (1f - r * 0.35f) + 0.03f
            y = 1f - (1f - g) * (1f - g * 0.28f) + 0.01f
            z = 1f - (1f - b) * (1f - b * 0.4f) + 0.05f
        }
    }
    fun byte(v: Float) = Math.max(0, Math.min(255, Math.round(v * 255f)))
    return (byte(x) shl 16) or (byte(y) shl 8) or byte(z)
}
