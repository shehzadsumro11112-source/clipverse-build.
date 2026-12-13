package com.clipverse.app.feature.proeditor

/** Voice effects: a pitch change that keeps the speed. Index 0 = off. Same list for video sound and voice-over. */
val voiceFxNames = listOf("None", "Chipmunk", "Squirrel", "Deep", "Monster", "Young", "Giant", "Tiny", "Calm", "Bright")
val voiceFxPitch = listOf(1f, 1.45f, 1.8f, 0.78f, 0.6f, 1.2f, 0.5f, 2f, 0.9f, 1.1f)
fun voiceFxPitchOf(i: Int): Float = voiceFxPitch.getOrElse(i) { 1f }

/** Camera motion over one clip (export only): 0 none. */
val motionNames = listOf("None", "Zoom in", "Zoom out", "Pan left", "Pan right", "Pop")

/** Speed curve presets: a list of (share of the clip, speed). The clip is cut into these parts, each with its own speed. */
data class SpeedCurve(val name: String, val parts: List<Pair<Float, Float>>)

val speedCurves = listOf(
    SpeedCurve("Hero", listOf(0.25f to 1.5f, 0.5f to 0.4f, 0.25f to 1.5f)),
    SpeedCurve("Bullet", listOf(0.35f to 1f, 0.3f to 0.25f, 0.35f to 1f)),
    SpeedCurve("Montage", listOf(0.2f to 2f, 0.2f to 1f, 0.2f to 2f, 0.2f to 1f, 0.2f to 2f)),
    SpeedCurve("Ramp up", listOf(0.3f to 0.5f, 0.3f to 1f, 0.4f to 2f)),
    SpeedCurve("Ramp down", listOf(0.4f to 2f, 0.3f to 1f, 0.3f to 0.5f)),
    SpeedCurve("Jump cut", listOf(0.3f to 1f, 0.2f to 3f, 0.3f to 1f, 0.2f to 3f)),
    SpeedCurve("Pulse", listOf(0.25f to 2f, 0.25f to 0.5f, 0.25f to 2f, 0.25f to 0.5f)),
    SpeedCurve("Slow end", listOf(0.7f to 1f, 0.3f to 0.4f)),
    SpeedCurve("Flash in", listOf(0.2f to 3f, 0.8f to 1f)),
    SpeedCurve("Flash out", listOf(0.8f to 1f, 0.2f to 3f)),
    SpeedCurve("Slow middle", listOf(0.3f to 2f, 0.4f to 0.5f, 0.3f to 2f))
)

// ---------------------------------------------------------------- keyframes, equalizer, LUT

/** Equalizer presets for a clip's sound (export): (bass dB, treble dB). Index 0 = flat. */
val eqNames = listOf("Flat", "Bass boost", "Treble boost", "Vocal", "Soft", "Party", "Clear voice", "Warm")
val eqGains = listOf(0f to 0f, 8f to 0f, 0f to 7f, -4f to 3f, 2f to -5f, 6f to 5f, -6f to 5f, 5f to -3f)

/** Zoom / move of the main video from the clips' keyframes. [clock] turns the GPU time into timeline ms. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
fun clipMotionEffect(clips: List<Clip>, live: LiveClipXf? = null, clock: TimelineClock): androidx.media3.effect.MatrixTransformation =
    object : androidx.media3.effect.MatrixTransformation {
        override fun getMatrix(presentationTimeUs: Long): android.graphics.Matrix {
            val t = clock(presentationTimeUs)
            var acc = 0L
            var look = ClipKf(0L)
            for ((i, c) in clips.withIndex()) {
                if (t < acc + c.timelineMs || i == clips.lastIndex) {
                    // Transform open on this clip: the live pinch / drag values (no effect rebuild while the fingers move)
                    look = if (live != null && live.clipId == c.id) ClipKf(0L, live.scale, live.x, live.y)
                    else clipKfLook(c.keyframes, (t - acc).coerceAtLeast(0L))
                    break
                }
                acc += c.timelineMs
            }
            val s = look.scale.coerceIn(XF_MIN_SCALE, XF_MAX_SCALE)
            // how far the picture may move: zoomed in = up to its edge; Transform may also move it further (black shows, like CapCut)
            val room = maxOf(kotlin.math.abs(s - 1f), 2f)
            val m = android.graphics.Matrix()
            m.postScale(s, s)
            m.postTranslate((look.x * 2f).coerceIn(-room, room), (-look.y * 2f).coerceIn(-room, room))
            return m
        }
    }

/** Live Transform values of one clip, read by [clipMotionEffect] on the GL thread. clipId -1 = off. */
class LiveClipXf {
    @Volatile var clipId: Long = -1L
    @Volatile var scale: Float = 1f
    @Volatile var x: Float = 0f
    @Volatile var y: Float = 0f
}

/** Presets for the "Camera motion" chips, as keyframes over [durMs]. */
fun motionKeyframes(kind: Int, durMs: Long): List<ClipKf> = when (kind) {
    1 -> listOf(ClipKf(0L, 1f), ClipKf(durMs, 1.3f))                                   // zoom in
    2 -> listOf(ClipKf(0L, 1.3f), ClipKf(durMs, 1f))                                   // zoom out
    3 -> listOf(ClipKf(0L, 1.2f, 0.09f), ClipKf(durMs, 1.2f, -0.09f))                  // pan left
    4 -> listOf(ClipKf(0L, 1.2f, -0.09f), ClipKf(durMs, 1.2f, 0.09f))                  // pan right
    5 -> listOf(ClipKf(0L, 1f), ClipKf(durMs / 2, 1.18f), ClipKf(durMs, 1f))           // pop
    else -> emptyList()
}

/** Effects the preview shows: zoom / move keyframes, project look (filter, crop, fit, colour) and clip effects. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
fun previewEffects(state: EditorState, clock: TimelineClock, blend: List<BlendSource> = emptyList(), overlap: OverlapFrames? = null, live: LiveGrade? = null, liveXf: LiveClipXf? = null): List<androidx.media3.common.Effect> = buildList {
    // Version 20: the real overlap blend works on the plain main pictures, so it comes first (filters / crop apply to the blended result)
    overlapCutsOf(state.clips).let { if (it.isNotEmpty() && overlap != null) add(OverlapTransitionEffect(it, clock, overlap)) }
    if (liveXf != null || state.clips.any { it.keyframes.isNotEmpty() }) add(clipMotionEffect(state.clips, liveXf, clock))
    addAll(projectVideoEffects(state, live))
    val fx = fxRangesOf(state.clips)
    if (fx.isNotEmpty()) add(FxEffect(fx, clock))
    beautyRangesOf(state.clips).let { if (it.isNotEmpty()) add(BeautyEffect(it, clock)) }
    fxLibRangesOf(state.clips).let { if (it.isNotEmpty()) add(FxLibEffect(it, clock)) }
    maskRangesOf(state.clips).let { if (it.isNotEmpty()) add(ClipMaskEffect(it, clock)) }
    animRangesOf(state.clips).let { if (it.isNotEmpty()) add(ClipAnimEffect(it, clock)) }
    blend.forEach { add(BlendEffect(it)) }
}

/** Reads a .cube LUT file into the cube Media3 wants ([r][g][b] ARGB), or null when the file is not a valid 3D LUT. */
object LutLoader {
    private val cache = HashMap<String, Array<Array<IntArray>>>()

    fun load(path: String): Array<Array<IntArray>>? {
        cache[path]?.let { return it }
        return runCatching {
            var size = 0
            val vals = ArrayList<Float>()
            java.io.File(path).forEachLine { raw ->
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) return@forEachLine
                if (line.startsWith("LUT_3D_SIZE")) { size = line.split(Regex("\\s+")).last().toInt(); return@forEachLine }
                val p = line.split(Regex("\\s+"))
                if (p.size == 3 && (p[0][0].isDigit() || p[0][0] == '-' || p[0][0] == '.')) p.forEach { vals += it.toFloat() }
            }
            if (size < 2 || vals.size < size * size * size * 3) return null
            val cube = Array(size) { Array(size) { IntArray(size) } }
            var i = 0
            for (b in 0 until size) for (g in 0 until size) for (r in 0 until size) {
                cube[r][g][b] = android.graphics.Color.rgb(
                    (vals[i] * 255f).toInt().coerceIn(0, 255), (vals[i + 1] * 255f).toInt().coerceIn(0, 255), (vals[i + 2] * 255f).toInt().coerceIn(0, 255)
                )
                i += 3
            }
            cache[path] = cube
            cube
        }.getOrNull()
    }
}
