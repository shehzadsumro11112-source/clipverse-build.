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
            val cs = clips.toList()          // one snapshot per frame (the preview's list can change while it plays)
            for ((i, c) in cs.withIndex()) {
                if (t < acc + c.timelineMs || i == cs.lastIndex) {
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
/**
 * Preview only: the clip-based effect data (transitions, clip effects, masks, animations ...) lives HERE and is read by the GPU
 * every frame. A new transition / split / trim only updates it - the effect chain (and so the player) stays the same.
 * Changing the chain means a new player, and a new player taking the screen while the old one still lets go of it was the
 * cause of the dead Play button after adding a transition (emulator: "EGL surface 0x3003 / already connected").
 */
class LiveClips {
    @Volatile var clips: List<Clip> = emptyList(); private set
    @Volatile var cuts: List<OverlapCut> = emptyList(); private set
    @Volatile var fx: List<FxRange> = emptyList(); private set
    @Volatile var beauty: List<BeautyRange> = emptyList(); private set
    @Volatile var fxLib: List<FxLibRange> = emptyList(); private set
    @Volatile var mask: List<MaskRange> = emptyList(); private set
    @Volatile var anim: List<AnimRange> = emptyList(); private set
    /** once a project had a transition, the transition stage stays in the chain (removing / adding one again = no new player) */
    @Volatile var hadCuts = false; private set
    @Volatile var hadMotion = false; private set

    fun update(all: List<Clip>) {
        clips = all
        cuts = overlapCutsOf(all); if (cuts.isNotEmpty()) hadCuts = true
        fx = fxRangesOf(all); beauty = beautyRangesOf(all); fxLib = fxLibRangesOf(all); mask = maskRangesOf(all); anim = animRangesOf(all)
        if (all.any { it.keyframes.isNotEmpty() }) hadMotion = true
    }

    /** Which stages the chain needs: when only this changes, the chain is built again. */
    fun structure(): String = listOf(hadCuts, hadMotion, fx.isNotEmpty(), beauty.isNotEmpty(), fxLib.isNotEmpty(), mask.isNotEmpty(), anim.isNotEmpty()).joinToString("") { if (it) "1" else "0" }
}

/** A list that always shows what [src] returns now (iteration works on a snapshot, so a change mid-frame is safe). */
private class LiveList<T>(private val src: () -> List<T>) : AbstractList<T>() {
    override val size: Int get() = src().size
    override fun get(index: Int): T = src()[index]
    override fun iterator(): Iterator<T> = src().iterator()
}

fun previewEffects(state: EditorState, clock: TimelineClock, blend: List<BlendSource> = emptyList(), overlap: OverlapFrames? = null, live: LiveGrade? = null, liveXf: LiveClipXf? = null, liveClips: LiveClips? = null): List<androidx.media3.common.Effect> = buildList {
    if (liveClips != null) {
        // live version: the stages are chosen by liveClips.structure(), their data is read every frame
        val L = liveClips
        if (L.hadCuts && overlap != null) add(OverlapTransitionEffect(LiveList { L.cuts }, clock, overlap))
        if (liveXf != null || L.hadMotion) add(clipMotionEffect(LiveList { L.clips }, liveXf, clock))
        addAll(projectVideoEffects(state, live))
        if (L.fx.isNotEmpty()) add(FxEffect(LiveList { L.fx }, clock))
        if (L.beauty.isNotEmpty()) add(BeautyEffect(LiveList { L.beauty }, clock))
        if (L.fxLib.isNotEmpty()) add(FxLibEffect(LiveList { L.fxLib }, clock))
        if (L.mask.isNotEmpty()) add(ClipMaskEffect(LiveList { L.mask }, clock))
        if (L.anim.isNotEmpty()) add(ClipAnimEffect(LiveList { L.anim }, clock))
        blend.forEach { add(BlendEffect(it)) }
        return@buildList
    }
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
        val key = java.io.File(path).let { "$path:${it.length()}:${it.lastModified()}" }          // another file can have the same name
        cache[key]?.let { return it }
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
            if (cache.size > 6) cache.clear()
            cache[key] = cube
            cube
        }.getOrNull()
    }
}
