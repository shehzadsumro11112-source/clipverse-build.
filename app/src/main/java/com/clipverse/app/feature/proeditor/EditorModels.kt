@file:OptIn(UnstableApi::class)

package com.clipverse.app.feature.proeditor

import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.media3.common.Effect
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.ScaleAndRotateTransformation
import java.util.Locale

/** One zoom / move keyframe of a clip: scale (1 = normal), x / y = move as a share of the frame (-0.5..0.5). */
data class ClipKf(val tMs: Long, val scale: Float = 1f, val x: Float = 0f, val y: Float = 0f)

/** The zoom / move of a clip [relMs] after its start (smooth ease in / out between keyframes, held before the first and after the last). */
fun clipKfLook(kfs: List<ClipKf>, relMs: Long): ClipKf {
    if (kfs.isEmpty()) return ClipKf(relMs)
    val s = kfs.sortedBy { it.tMs }
    if (relMs <= s.first().tMs) return s.first().copy(tMs = relMs)
    if (relMs >= s.last().tMs) return s.last().copy(tMs = relMs)
    val i = s.indexOfLast { it.tMs <= relMs }
    val a = s[i]; val b = s[i + 1]
    val lin = (relMs - a.tMs).toFloat() / (b.tMs - a.tMs).coerceAtLeast(1L)
    val f = lin * lin * (3f - 2f * lin)   // smoothstep: starts and stops gently
    return ClipKf(relMs, a.scale + (b.scale - a.scale) * f, a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f)
}

/** One video clip on the timeline. start/end are positions inside the SOURCE file. */
data class Clip(
    val id: Long,
    val uri: Uri,
    val sourceDurationMs: Long,
    val startMs: Long,
    val endMs: Long,
    val width: Int,
    val height: Int,
    val speed: Float = 1f,
    val volume: Float = 1f, // 0 = muted
    val voiceFx: Int = 0,         // voice effect (pitch) of the clip's sound, see voiceFxNames
    val denoise: Boolean = false, // noise reduction on the clip's sound (export)
    val motion: Int = 0,          // label of the last motion preset, see motionNames
    val fx: Int = 0,              // video effect on this clip, see fxNames
    val eq: Int = 0,              // equalizer preset of the clip sound (export), see eqNames
    val keyframes: List<ClipKf> = emptyList(),  // zoom / move keyframes (time = ms from the start of the clip)
    val transition: Int = 0,      // Version 19: transition at the cut AFTER this clip, see transitionNames (0 = none)
    val transitionMs: Long = 600L, // how long that transition lasts (100 .. 1200 ms)
    /**
     * Version 20 (real overlap): the part of THIS clip (in source ms) that lies under the end of the clip before it.
     * startMs is already moved past it, so [timelineMs] stays the visible length and every sum (project length, split, seek ...)
     * is Clip1 + Clip2 - overlap. The hidden head = [startMs - ovSrcMs, startMs). 0 = no overlap.
     */
    val ovSrcMs: Long = 0L,
    /**
     * Version 33: the filter of THIS clip only. 0 = follow the project filter (old projects), -1 = no filter, n > 0 = filterDefs[n].
     * [filterAmt] = strength 0..1. (0 / 0f are also what an old saved draft reads back as, so old drafts keep working.)
     */
    val filter: Int = 0,
    val filterAmt: Float = 1f,
    /** Animations (ClipAnims ids, null = none): In opens the clip from black, Out closes it to black. Ms 0 = default (old saves read 0). */
    val animIn: String? = null,
    val animInMs: Long = 0L,
    val animOut: String? = null,
    val animOutMs: Long = 0L,
    /** Mask (CapCut style): see maskNames. Outside the shape the clip is black. Position/size 0..1, rotation degrees, feather 0..1. */
    val maskKind: Int = 0,
    val maskX: Float = 0.5f,
    val maskY: Float = 0.5f,
    val maskSize: Float = 0.6f,
    val maskRot: Float = 0f,
    val maskFeather: Float = 0.1f,
    val maskInvert: Boolean = false,
    /** Video effect from the library (FxLibrary id, null = none) and its strength 0..1 (0 = full, old saves read 0). */
    val fxLib: String? = null,
    val fxAmount: Float = 0f,
    /** Retouch (beauty) on skin: smooth / brighten / rosy 0..1 (0 = off). */
    val beautySmooth: Float = 0f,
    val beautyBright: Float = 0f,
    val beautyRosy: Float = 0f
) {
    /** Length of this clip on the timeline (speed changes it). */
    val timelineMs: Long get() = ((endMs - startMs) / speed).toLong()
}

/** startMs = where the sound begins on the timeline (0 = at the start of the video). */
/** [durationMs] = how long it plays (after cutting); [inMs] = where in the file it starts (after cutting the beginning). */
data class AudioItem(val id: Long, val uri: Uri, val name: String, val durationMs: Long, val volume: Float = 1f, val startMs: Long = 0L, val inMs: Long = 0L,
    val fadeInMs: Long = 0L,    // sound ramps 0 -> full volume over this time at the start (0 = no fade)
    val fadeOutMs: Long = 0L,   // and full -> 0 over this time at the end
    val voiceFx: Int = 0,       // voice effect (pitch), used for the voice-over
    val waveform: Boolean = false   // true for a generated text-to-speech voice: its bar shows the waveform
) {
    /** Length of the bar on the timeline: the sound, clipped to the video length (same rule as the export). */
    fun barLengthMs(totalMs: Long): Long = minOf(durationMs, (totalMs - startMs).coerceAtLeast(300L))

    /**
     * Fade factor 0..1 at a timeline time (1 in the middle of the bar, or when no fade is set).
     * The preview multiplies the player volume by this; the export uses the same maths in AudioFadeProcessor.
     */
    fun fadeGainAt(timelineMs: Long, totalMs: Long): Float {
        if (fadeInMs <= 0L && fadeOutMs <= 0L) return 1f
        val rel = timelineMs - startMs
        val len = barLengthMs(totalMs)
        val fin = if (fadeInMs > 0L) (rel / fadeInMs.toFloat()).coerceIn(0f, 1f) else 1f
        val fout = if (fadeOutMs > 0L) ((len - rel) / fadeOutMs.toFloat()).coerceIn(0f, 1f) else 1f
        return minOf(fin, fout)
    }
}

/**
 * A second video shown on top of the main video (picture-in-picture).
 * startMs..endMs = the part of the source file that is used; timelineStartMs = where it begins on the timeline.
 * x, y = centre of the overlay as a fraction (0..1) of the video frame; scale = its width as a fraction of the frame width.
 */
/** One keyframe of an overlay: its look at [tMs] after the start of its bar (timeline milliseconds). */
data class OverlayKeyframe(
    val tMs: Long, val x: Float, val y: Float, val scale: Float, val rotation: Float, val opacity: Float
)

/** What an overlay looks like at one moment: position / size are fractions of the frame, rotation in degrees. */
data class OverlayLook(val x: Float, val y: Float, val scale: Float, val rotation: Float, val opacity: Float)

private fun mix(a: Float, b: Float, f: Float) = a + (b - a) * f

data class OverlayClip(
    val id: Long,
    val uri: Uri,
    val sourceDurationMs: Long,
    val startMs: Long,
    val endMs: Long,
    val width: Int,
    val height: Int,
    val timelineStartMs: Long = 0L,
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val scale: Float = 0.5f,
    val volume: Float = 1f,
    val opacity: Float = 1f,
    val rotation: Float = 0f,
    val flipH: Boolean = false,       // mirror left <-> right
    val fadeInMs: Long = 0L,          // opacity ramps 0 -> full over this time at the start of the bar
    val fadeOutMs: Long = 0L,         // and full -> 0 over this time at its end
    val speed: Float = 1f,            // 0.25 .. 4 (video and sound)
    val mask: Int = 0,                // 0 none, 1 circle / oval, 2 rounded corners
    val blend: Int = 0,               // blend mode, see blendNames (export)
    val chroma: Boolean = false,      // remove a plain background colour (green screen)
    val chromaKey: Int = 0,           // 0 green, 1 blue, 2 red
    val chromaSim: Float = 0.50f,     // how close to the key colour is removed
    val chromaSmooth: Float = 0.10f,  // feather edge
    val chromaC1: Int = 0,            // colours picked on the picture (ARGB, 0 = none); with no pick the preset above is used
    val chromaC2: Int = 0,
    val chromaC3: Int = 0,
    val chromaShadow: Float = 0f,     // keep the shadow that falls on the screen (0 .. 1)
    val chromaClean: Float = 0f,      // clean up the edge: remove the colour spill, pull the edge in a little (0 .. 1)
    val animIn: Int = 0,              // 0 none, 1 zoom, 2 left, 3 right, 4 up, 5 down, 6 spin
    val animOut: Int = 0,
    val animMs: Long = 500L,
    val keyframes: List<OverlayKeyframe> = emptyList()   // sorted by tMs; empty = the fixed x / y / scale / rotation / opacity
) {
    /** Length of the bar on the timeline: the used part of the source divided by the speed. */
    val lengthMs: Long get() = ((endMs - startMs) / speed).toLong().coerceAtLeast(1L)
    val timelineEndMs: Long get() = timelineStartMs + lengthMs

    /** Position / size / turn / opacity from the keyframes (or the fixed values), without fades and animations. */
    fun keyLook(timelineMs: Long): OverlayLook {
        val ks = keyframes
        if (ks.isEmpty()) return OverlayLook(x, y, scale, rotation, opacity)
        val t = timelineMs - timelineStartMs
        fun of(k: OverlayKeyframe) = OverlayLook(k.x, k.y, k.scale, k.rotation, k.opacity)
        if (t <= ks.first().tMs) return of(ks.first())
        if (t >= ks.last().tMs) return of(ks.last())
        val i = ks.indexOfLast { it.tMs <= t }
        val a = ks[i]; val b = ks[i + 1]
        val f = ((t - a.tMs) / (b.tMs - a.tMs).coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
        return OverlayLook(mix(a.x, b.x, f), mix(a.y, b.y, f), mix(a.scale, b.scale, f), mix(a.rotation, b.rotation, f), mix(a.opacity, b.opacity, f))
    }

    /**
     * The final look at a timeline time: keyframes, then fade in / out, then the in / out animation.
     * The preview and the export both use this one function, so they always agree.
     */
    fun lookAt(timelineMs: Long): OverlayLook {
        val l = keyLook(timelineMs)
        var x = l.x; var y = l.y; var sc = l.scale; var rot = l.rotation
        val op = l.opacity * fadeAt(timelineMs)
        val t = timelineMs - timelineStartMs
        val remain = timelineEndMs - timelineMs
        fun ease(v: Float): Float { val c = v.coerceIn(0f, 1f); return c * c * (3f - 2f * c) }
        // p = 0: fully "away" (small / off to the side), p = 1: normal
        fun apply(kind: Int, p: Float) {
            val q = 1f - p
            when (kind) {
                1 -> sc *= (0.2f + 0.8f * p)
                2 -> x -= q * 0.7f
                3 -> x += q * 0.7f
                4 -> y -= q * 0.7f
                5 -> y += q * 0.7f
                6 -> { rot += q * 360f; sc *= (0.3f + 0.7f * p) }
            }
        }
        if (animIn != 0 && animMs > 0 && t < animMs) apply(animIn, ease(t / animMs.toFloat()))
        if (animOut != 0 && animMs > 0 && remain < animMs) apply(animOut, ease(remain / animMs.toFloat()))
        return OverlayLook(x, y, sc, rot, op)
    }

    /** Fade factor 0..1 at a timeline time (1 in the middle of the bar). Used by both the preview and the export. */
    fun fadeAt(timelineMs: Long): Float {
        val fin = if (fadeInMs > 0) ((timelineMs - timelineStartMs) / fadeInMs.toFloat()).coerceIn(0f, 1f) else 1f
        val fout = if (fadeOutMs > 0) ((timelineEndMs - timelineMs) / fadeOutMs.toFloat()).coerceIn(0f, 1f) else 1f
        return minOf(fin, fout)
    }
}

enum class TextKind { TEXT, CAPTION, STICKER }

/** Text, caption or emoji sticker shown between startMs..endMs (timeline time). */
data class TextItem(
    val id: Long,
    val text: String,
    val kind: TextKind,
    val startMs: Long,
    val endMs: Long,
    val styleIndex: Int = 0,
    val fontIndex: Int = 0,
    val colorArgb: Int? = null,   // null = use the style's colour
    val sizeFrac: Float,          // font size as a fraction of the video's short side
    val y: Float,                 // vertical centre, 0 = top, 1 = bottom
    val x: Float = 0.5f,          // horizontal centre, 0 = left, 1 = right
    val rotation: Float = 0f,     // clockwise degrees
    val hiStart: Int = -1,        // word-by-word caption: characters hiStart until hiEnd are the word being spoken (-1 = none)
    val hiEnd: Int = -1,
    val animIn: Int = 0,          // text animation in: 1 Fade 2 Pop 3 Slide up 4 Slide left 5 Zoom 6 Typewriter
    val animOut: Int = 0,         // out: 1 Fade 2 Slide down 3 Zoom out
    val animLoop: Int = 0,        // loop: 1 Pulse 2 Shake 3 Float
    val animMs: Long = 500L,      // length of the in / out animation
    val groupId: Long = 0L,       // word-by-word caption: all items of one caption group share it (0 = a plain text)
    val wordIndex: Int = -1,      // which word of the group this item is for
    val hiScale: Float = 1.2f,    // size of the spoken word (1.0 = same as the others); the pop is 2 steps: 1.4 then 1.2
    val curve: Float = 0f,        // curved text: -1..1 (0 = straight, 1 = half circle arching up, -1 = smiling down)
    val track: List<TrackPt>? = null,  // motion tracking: how far it moves with the followed object (null / empty = still)
    val center: Boolean = false        // lines under each other stand in the middle (credits)
) {
    /** Points of the motion-tracking path (old saves read null). */
    val trackPts: List<TrackPt> get() = track ?: emptyList()
    /** Anything that changes its look while it plays (animations or a tracking path). */
    val isMoving: Boolean get() = kind != TextKind.CAPTION && (animIn != 0 || animOut != 0 || animLoop != 0 || trackPts.isNotEmpty())
}

/** One point of a tracking path: [tMs] after the item starts it is moved by dx / dy (fractions of the frame). */
data class TrackPt(      // the names in saved projects are fixed like those of ProjectStore.Saved
    @field:com.google.gson.annotations.SerializedName(value = "a", alternate = ["tMs"]) val tMs: Long,
    @field:com.google.gson.annotations.SerializedName(value = "b", alternate = ["dx"]) val dx: Float,
    @field:com.google.gson.annotations.SerializedName(value = "c", alternate = ["dy"]) val dy: Float
)

/** Where the tracking path puts the item [relMs] after its start (straight line between points). */
fun trackOffset(pts: List<TrackPt>, relMs: Long): Pair<Float, Float> {
    if (pts.isEmpty()) return 0f to 0f
    if (relMs <= pts.first().tMs) return pts.first().dx to pts.first().dy
    if (relMs >= pts.last().tMs) return pts.last().dx to pts.last().dy
    var lo = 0; var hi = pts.lastIndex
    while (hi - lo > 1) { val m = (lo + hi) / 2; if (pts[m].tMs <= relMs) lo = m else hi = m }
    val a = pts[lo]; val b = pts[hi]
    val f = ((relMs - a.tMs).toFloat() / (b.tMs - a.tMs).coerceAtLeast(1L)).coerceIn(0f, 1f)
    return (a.dx + (b.dx - a.dx) * f) to (a.dy + (b.dy - a.dy) * f)
}

/**
 * A picture on top of the video (overlay), like CapCut: drag, pinch, rotate, opacity, flip, mask, split, trim.
 * startMs..endMs = when it is visible (timeline time). x, y = centre as a fraction of the video frame,
 * scale = its width as a fraction of the frame width, rotation = clockwise degrees, mask: 0 none, 1 oval, 2 rounded.
 */
data class ImageLayer(
    val id: Long,
    val uri: Uri,
    val width: Int,
    val height: Int,
    val startMs: Long,
    val endMs: Long,
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val scale: Float = 0.45f,
    val rotation: Float = 0f,
    val opacity: Float = 1f,
    val flipH: Boolean = false,
    val mask: Int = 0,
    val animated: Boolean = false,  // a GIF: the file is played frame by frame (preview + export)
    val blend: Int = 0              // blend mode, see blendNames (export)
)

data class EditorState(
    val clips: List<Clip> = emptyList(),
    val audio: AudioItem? = null,
    val extraAudios: List<AudioItem> = emptyList(),   // more music tracks (track 2, 3, 4) played together with [audio]
    val selectedExtraId: Long? = null,                // set while one of the extra tracks is the selected bar
    val texts: List<TextItem> = emptyList(),
    val images: List<ImageLayer> = emptyList(),   // picture overlays
    val selectedImageId: Long? = null,
    val selectedClipId: Long? = null,
    val selectedTextId: Long? = null,
    val filterIndex: Int = 0,
    val filterIntensity: Float = 1f,
    val adjBrightness: Float = 0f,   // -1..1
    val adjContrast: Float = 0f,     // -1..1
    val adjSaturation: Float = 0f,   // -1..1
    val adjWarmth: Float = 0f,       // -1..1
    val adjTint: Float = 0f,         // -1..1
    val adjHue: Float = 0f,          // -1..1 (= -180..180 degrees)
    // CapCut "Adjust" extras (0 = no change; old saves read 0): sharpen / fade / vignette / grain 0..1, highlights / shadows -1..1
    val adjSharpen: Float = 0f,
    val adjHighlights: Float = 0f,
    val adjShadows: Float = 0f,
    val adjFade: Float = 0f,
    val adjVignette: Float = 0f,
    val adjGrain: Float = 0f,
    val lutPath: String? = null,     // an imported .cube colour LUT
    val lutName: String = "",
    val fitMode: Int = 0,            // 0 fill (crop), else fit with a background, see fitNames

    val mirror: Boolean = false,
    val rotation: Int = 0,          // clockwise degrees: 0 / 90 / 180 / 270
    val crop: String = if (com.clipverse.app.BuildConfig.IS_VEXORA) "orig" else "9:16",   // orig, 1:1, 9:16, 16:9, 4:5 (ClipVerse: new projects open as 9:16)
    val voice: AudioItem? = null,   // voice-over recording
    val overlays: List<OverlayClip> = emptyList(),   // picture-in-picture videos (several layers)
    val selectedOverlayId: Long? = null,
    val selectedAudio: Boolean = false,
    val coverMs: Long = 0L,         // cover frame of the video (timeline time); 0 = not chosen
    val duck: Float = 0f,           // how much the music goes down while somebody speaks (0 = not at all), see Duck
    val bars: Float = 0f            // cinema bars: the shape that is left between them (2.39 = wide screen), 0 = none
) {
    val totalMs: Long get() = clips.sumOf { it.timelineMs }
    /** The music bar the toolbar works on: an extra track when one is selected, else track 1. */
    val selectedTrack: AudioItem? get() = if (selectedExtraId != null) extraAudios.firstOrNull { it.id == selectedExtraId } else audio
}

enum class CaptionLang(val label: String) { URDU("Urdu"), ROMAN_URDU("Roman Urdu"), ENGLISH("English") }

// ---------------------------------------------------------------- text styles

data class TextStyleSpec(
    val name: String,
    val color: Color,
    val bg: Color? = null,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val hi: Color = Color(0xFFFFE23D),     // colour of the word that is being spoken (word-by-word captions)
    val stroke: Color? = null,             // outline colour (captions)
    val strokeEm: Float = 0.12f,           // outline width as a part of the font size
    val shadow: Boolean = false,
    val glow: Color? = null,
    val upper: Boolean = false,
    val activeBox: Color? = null,          // colour box behind the spoken word (karaoke)
    val gradient: List<Color>? = null      // text templates: the letters are filled with this top -> bottom gradient
)

/** 10 Text Styles */
val textStyles = listOf(
    TextStyleSpec("Classic", Color.White),
    TextStyleSpec("Bold", Color.White, bold = true),
    TextStyleSpec("Box", Color.Black, bg = Color.White),
    TextStyleSpec("Dark Box", Color.White, bg = Color(0xCC000000)),
    TextStyleSpec("Gold", Color(0xFFFFC83D), bold = true),
    TextStyleSpec("Neon", Color(0xFFFF4DDB), bold = true),
    TextStyleSpec("Purple Box", Color.White, bg = Color(0xFF7C3AED), bold = true),
    TextStyleSpec("Italic", Color.White, italic = true),
    TextStyleSpec("Red", Color(0xFFFF4D4D), bold = true),
    TextStyleSpec("Cyan", Color(0xFF4DE1FF), bold = true, italic = true),
    TextStyleSpec("Lime", Color(0xFFB6FF3D), bold = true),
    TextStyleSpec("Orange", Color(0xFFFF8A3D), bold = true),
    TextStyleSpec("Green Box", Color.White, bg = Color(0xFF1B8A4C)),
    TextStyleSpec("Pink", Color(0xFFFF4D8D), bold = true),
    TextStyleSpec("Sky", Color(0xFF4DC3FF), bold = true),
    TextStyleSpec("Red Box", Color.White, bg = Color(0xFFD62828)),
    TextStyleSpec("Yellow Box", Color.Black, bg = Color(0xFFFFE14D)),
    // ---- text templates (CapCut-like designed texts). Only ADD at the end: the index is saved in projects.
    TextStyleSpec("Fire", Color(0xFFFFB000), gradient = listOf(Color(0xFFFFF176), Color(0xFFFF6D00), Color(0xFFD50000)), stroke = Color(0xFF3E0000), strokeEm = 0.08f, shadow = true, upper = true),
    TextStyleSpec("Ocean", Color(0xFF00B8D4), gradient = listOf(Color(0xFFB2FFFF), Color(0xFF00B8D4), Color(0xFF1A237E)), stroke = Color(0xFF00103A), strokeEm = 0.07f),
    TextStyleSpec("Sunset", Color(0xFFFF7043), gradient = listOf(Color(0xFFFFD180), Color(0xFFFF6E9C), Color(0xFF8E24AA)), shadow = true),
    TextStyleSpec("Gold Luxe", Color(0xFFFFD54F), gradient = listOf(Color(0xFFFFF8E1), Color(0xFFFFC107), Color(0xFF8D6E00)), stroke = Color(0xFF3B2B00), strokeEm = 0.06f, shadow = true, upper = true),
    TextStyleSpec("Neon Blue", Color.White, glow = Color(0xFF00B0FF)),
    TextStyleSpec("Neon Pink", Color.White, glow = Color(0xFFFF2BD6)),
    TextStyleSpec("Toxic", Color(0xFFCCFF00), glow = Color(0xFF00E676), bold = true),
    TextStyleSpec("Love", Color.White, glow = Color(0xFFFF1744)),
    TextStyleSpec("Comic", Color(0xFFFFEB3B), stroke = Color.Black, strokeEm = 0.16f, shadow = true, upper = true),
    TextStyleSpec("Bubble", Color.White, stroke = Color(0xFFFF4D8D), strokeEm = 0.18f),
    TextStyleSpec("Graffiti", Color(0xFFB6FF3D), stroke = Color(0xFF111111), strokeEm = 0.14f, shadow = true),
    TextStyleSpec("Retro", Color(0xFFFF9100), stroke = Color(0xFF4A148C), strokeEm = 0.12f, shadow = true, upper = true),
    TextStyleSpec("Ice", Color.White, gradient = listOf(Color.White, Color(0xFFB3E5FC)), glow = Color(0xFF80D8FF)),
    TextStyleSpec("Candy", Color(0xFFFF80AB), gradient = listOf(Color(0xFFFF80AB), Color(0xFFB388FF)), stroke = Color.White, strokeEm = 0.12f),
    TextStyleSpec("Chrome", Color(0xFFE0E0E0), gradient = listOf(Color.White, Color(0xFF9E9E9E), Color(0xFFF5F5F5), Color(0xFF616161)), stroke = Color(0xFF212121), strokeEm = 0.06f, upper = true),
    TextStyleSpec("Rainbow", Color.White, gradient = listOf(Color(0xFFFF1744), Color(0xFFFFEA00), Color(0xFF00E676), Color(0xFF2979FF), Color(0xFFD500F9)), stroke = Color.Black, strokeEm = 0.08f),
    TextStyleSpec("Galaxy", Color(0xFFB388FF), gradient = listOf(Color(0xFFEA80FC), Color(0xFF651FFF), Color(0xFF1A237E)), glow = Color(0xFF7C4DFF)),
    TextStyleSpec("Big Shadow", Color.White, shadow = true, bold = true, stroke = Color(0x55000000), strokeEm = 0.05f),
    TextStyleSpec("Vlog", Color.Black, bg = Color.White, upper = true, bold = true),
    TextStyleSpec("Breaking", Color.White, bg = Color(0xFFD50000), upper = true, bold = true),
    TextStyleSpec("Night Box", Color(0xFFFFE57F), bg = Color(0xE6101030)),
    TextStyleSpec("Mint", Color(0xFF004D40), bg = Color(0xFF64FFDA), bold = true),
    TextStyleSpec("Lemon", Color(0xFFFFFF00), shadow = true, stroke = Color(0xFF5D4037), strokeEm = 0.07f),
    TextStyleSpec("Royal", Color(0xFFFFD700), stroke = Color(0xFF311B92), strokeEm = 0.12f, glow = Color(0xFF7C4DFF), upper = true)
)
const val FIRST_TEMPLATE_STYLE = 17

/** 10 Caption Styles: heavy font + real outline / shadow / glow / boxes (drawn by CaptionRenderer) */
val captionStyles = listOf(
    TextStyleSpec("Classic White", Color.White, hi = Color(0xFFFFD400), stroke = Color.Black, strokeEm = 0.13f, shadow = true),
    TextStyleSpec("Yellow Pop", Color.White, hi = Color(0xFFFFE600), stroke = Color(0xFF111111), strokeEm = 0.15f, shadow = true),
    TextStyleSpec("Neon Glow", Color.White, hi = Color(0xFF00F0FF), glow = Color(0xFFFF2BD6)),
    TextStyleSpec("Bold Black Box", Color.White, bg = Color(0xE6000000), hi = Color(0xFFFFD400)),
    TextStyleSpec("Hormozi", Color.White, hi = Color(0xFF00E676), stroke = Color.Black, strokeEm = 0.16f, upper = true, shadow = true),
    TextStyleSpec("MrBeast", Color.White, hi = Color(0xFFFF3B30), stroke = Color.Black, strokeEm = 0.2f, upper = true, shadow = true),
    TextStyleSpec("Karaoke", Color.White, hi = Color.White, stroke = Color(0xCC000000), strokeEm = 0.08f, activeBox = Color(0xFF7C3AED), shadow = true),
    TextStyleSpec("Minimal", Color(0xFFF2F2F2), hi = Color.White, shadow = true),
    TextStyleSpec("Shadow", Color.White, hi = Color(0xFFFFA63D), shadow = true),
    TextStyleSpec("Outline", Color.White, hi = Color(0xFFFF4DDB), stroke = Color.White, strokeEm = 0.07f, shadow = true)
)

fun styleFor(item: TextItem): TextStyleSpec {
    val list = if (item.kind == TextKind.CAPTION) captionStyles else textStyles
    return list[item.styleIndex.coerceIn(0, list.lastIndex)]
}

/** [compose] is made on first use (Android fonts cannot be loaded in plain unit tests). */
class FontSpec(val name: String, private val make: () -> FontFamily, val android: String) {
    constructor(name: String, family: FontFamily, android: String) : this(name, { family }, android)
    val compose: FontFamily by lazy(make)
}

/** A font the phone already has (Android system families), so preview and export draw the same letters. */
private fun systemFont(name: String, family: String) =
    FontSpec(name, { FontFamily(androidx.compose.ui.text.font.Typeface(android.graphics.Typeface.create(family, android.graphics.Typeface.NORMAL))) }, family)

/** The first 4 keep their place (old projects save the index). */
val fontSpecs = listOf(
    FontSpec("Sans", FontFamily.SansSerif, "sans-serif"),
    FontSpec("Serif", FontFamily.Serif, "serif"),
    FontSpec("Mono", FontFamily.Monospace, "monospace"),
    FontSpec("Cursive", FontFamily.Cursive, "cursive"),
    systemFont("Heavy", "sans-serif-black"),
    systemFont("Medium", "sans-serif-medium"),
    systemFont("Light", "sans-serif-light"),
    systemFont("Thin", "sans-serif-thin"),
    systemFont("Narrow", "sans-serif-condensed"),
    systemFont("Narrow Light", "sans-serif-condensed-light"),
    systemFont("Casual", "casual"),
    systemFont("Small Caps", "sans-serif-smallcaps"),
    systemFont("Typewriter", "serif-monospace")
)

/**
 * Animated text templates (CapCut "Text templates"): a ready look + animation in one tap.
 * style = index in [textStyles], font = index in [fontSpecs], anim values as in [TextItem].
 */
data class TextPreset(val name: String, val text: String, val style: Int, val font: Int, val animIn: Int, val animOut: Int, val animLoop: Int, val size: Float = 0.08f, val curve: Float = 0f)

val textPresets = listOf(
    TextPreset("Pop Title", "WOW!", 4, 4, 2, 3, 0, 0.11f),
    TextPreset("Typewriter", "Once upon a time...", 0, 12, 6, 1, 0),
    TextPreset("Neon Glow", "NIGHT VIBES", 5, 4, 1, 1, 1, 0.09f),
    TextPreset("Slide Caption", "New video out now", 3, 5, 3, 2, 0, 0.06f),
    TextPreset("Breaking", "BREAKING NEWS", 8, 8, 4, 2, 0, 0.07f),
    TextPreset("Love", "Love you ❤️", 9, 3, 5, 3, 3, 0.09f),
    TextPreset("Shake", "OMG 😱", 4, 4, 2, 1, 2, 0.11f),
    TextPreset("Floating", "Dreamy days", 7, 6, 1, 1, 3, 0.08f),
    TextPreset("Subscribe", "FOLLOW ✅", 6, 4, 2, 3, 1, 0.08f),
    TextPreset("Arc Title", "SUMMER", 4, 4, 5, 3, 0, 0.12f, 0.6f),
    TextPreset("Quote", "\u201cBe yourself\u201d", 1, 1, 1, 1, 0, 0.07f),
    TextPreset("Gaming", "LEVEL UP", 10, 8, 2, 3, 2, 0.1f)
)

val textColors = listOf(
    Color.White, Color.Black, Color(0xFFFFE23D), Color(0xFFFF4D4D),
    Color(0xFFFF6BD6), Color(0xFF4DE1FF), Color(0xFF5CFF8A), Color(0xFF7C3AED)
)

/** Emoji that keep moving: loop 1 = pulse, 2 = shake, 3 = float. */
val animatedStickers = listOf("❤️" to 1, "🔥" to 3, "😂" to 2, "⭐" to 1, "🎉" to 2, "👏" to 2, "😍" to 1, "🚀" to 3, "💥" to 1, "👍" to 2)
val stickerEmojis = listOf("😀", "😍", "🔥", "❤️", "⭐", "🎉", "👍", "😎", "💯", "🇵🇰", "😂", "🥳", "🤩", "😭", "🙏", "👏", "✨", "💥", "🌙", "🌹", "🎵", "✅", "🤣", "😘", "🤔", "😱", "💪", "👌", "🎂", "🎁", "🏆", "⚽", "🏏", "🕌", "🌟", "💖", "😴", "🤗", "🚀", "🍕", "☕", "📸")

// ---------------------------------------------------------------- filters

private fun rgb(r: Float, g: Float, b: Float): Effect =
    RgbAdjustment.Builder().setRedScale(r).setGreenScale(g).setBlueScale(b).build()

private fun sat(v: Float): Effect = HslAdjustment.Builder().adjustSaturation(v).build()

/** A filter = a function from intensity (0..1) to Media3 effects. Same effects drive preview AND export. */
class FilterDef(val name: String, val swatch: Color, val look: GradeLook? = null, val cat: String = "Classic", val build: (Float) -> List<Effect>)

private val NO_TINT = floatArrayOf(0f, 0f, 0f)
private fun classicLook(name: String, exposure: Float, contrast: Float, sat: Float, warm: Float, fade: Float = 0f) =
    GradeLook(name, "Classic", exposure, contrast, sat, 0f, fade, 0f, 0f, warm, 0f, 1f, NO_TINT, NO_TINT)

/** 10 Filters */
val filterDefs = listOf(
    FilterDef("Original", Color(0xFF9CA3AF)) { emptyList() },
    FilterDef("Vintage", Color(0xFFB08968), classicLook("Vintage", 0f, -0.1f, 0.8f, 1.4f, 0.04f)) { i -> listOf(rgb(1f + .12f * i, 1f, 1f - .25f * i), Contrast(-.1f * i), sat(-20f * i)) },
    FilterDef("Cinematic", Color(0xFF1F4E5F), classicLook("Cinematic", 0f, 0.25f, 1f, -0.6f)) { i -> listOf(rgb(1f - .06f * i, 1f, 1f + .08f * i), Contrast(.25f * i)) },
    FilterDef("Bright", Color(0xFFFFE9A8), classicLook("Bright", 0.25f, 0f, 1.15f, 0f)) { i -> listOf(Brightness(.2f * i), sat(15f * i)) },
    FilterDef("Dark Mood", Color(0xFF2B2B3A), classicLook("Dark Mood", -0.3f, 0.25f, 0.85f, 0f)) { i -> listOf(Brightness(-.2f * i), Contrast(.25f * i), sat(-15f * i)) },
    FilterDef("Desi Vibes", Color(0xFFE8892B), classicLook("Desi Vibes", 0f, 0.1f, 1.45f, 0.9f)) { i -> listOf(rgb(1f + .1f * i, 1f + .03f * i, 1f - .1f * i), sat(45f * i), Contrast(.1f * i)) },
    FilterDef("Black & White", Color(0xFF6B7280), classicLook("Black & White", 0f, 0f, 0f, 0f)) { i -> listOf(sat(-100f * i)) },
    FilterDef("Warm", Color(0xFFFF9F68), classicLook("Warm", 0f, 0f, 1f, 1.6f)) { i -> listOf(rgb(1f + .2f * i, 1f, 1f - .2f * i)) },
    FilterDef("Cool", Color(0xFF68B7FF), classicLook("Cool", 0f, 0f, 1f, -1.6f)) { i -> listOf(rgb(1f - .2f * i, 1f, 1f + .2f * i)) },
    // No real face-smoothing in Media3: this is a soft, bright, low-contrast look.
    FilterDef("Beauty", Color(0xFFFFC2D1), classicLook("Beauty", 0.1f, -0.12f, 1.1f, 0f, 0.02f)) { i -> listOf(Brightness(.08f * i), Contrast(-.12f * i), sat(10f * i)) }
) +
    gradeLooks.map { lk -> FilterDef(lk.name, lk.swatch(), lk, lk.cat) { i -> if (i <= 0.01f) emptyList() else listOf<Effect>(GradeEffect(lk, i)) } }

/** Project-wide video effects (filter + mirror). Used by the preview player and by the exporter. */
fun projectVideoEffects(state: EditorState, live: LiveGrade? = null): List<Effect> = buildList {
    if (state.mirror) add(ScaleAndRotateTransformation.Builder().setScale(-1f, 1f).build())
    // ScaleAndRotateTransformation turns counter-clockwise, so a clockwise turn is a negative angle
    if (state.rotation % 360 != 0) add(ScaleAndRotateTransformation.Builder().setRotationDegrees(-state.rotation.toFloat()).build())
    cropAspect(state.crop)?.let {
        if (state.fitMode != 0) add(FitBackgroundEffect(it, state.fitMode))
        else add(Presentation.createForAspectRatio(it, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
    }
    // Version 33: filters are per clip. The preview draws them with one live shader (LiveGrade, see gradeRangesOf), the export with the
    // same shader on the timeline clock, so a filter is applied to its clip only and preview = export.
    if (live != null) add(LiveGradeEffect(live))
    state.lutPath?.let { p -> LutLoader.load(p)?.let { cube -> add(androidx.media3.effect.SingleColorLut.createFromCube(cube)) } }
    if (state.adjWarmth != 0f) add(rgb(1f + .25f * state.adjWarmth, 1f, 1f - .25f * state.adjWarmth))
    if (state.adjTint != 0f) add(rgb(1f + .08f * state.adjTint, 1f - .2f * state.adjTint, 1f + .08f * state.adjTint))
    if (state.adjHue != 0f) add(HslAdjustment.Builder().adjustHue(state.adjHue * 180f).build())
    if (state.adjBrightness != 0f) add(Brightness(state.adjBrightness))
    if (state.adjContrast != 0f) add(Contrast(state.adjContrast))
    if (state.adjSaturation != 0f) add(sat(state.adjSaturation * 100f))
    if (state.adjSharpen != 0f || state.adjHighlights != 0f || state.adjShadows != 0f || state.adjFade != 0f || state.adjVignette != 0f || state.adjGrain != 0f)
        add(AdjustExtraEffect(state.adjSharpen, state.adjHighlights, state.adjShadows, state.adjFade, state.adjVignette, state.adjGrain))
}

/** Version 33: which filter / strength a clip really has (its own, or the project one for old projects). */
fun effFilterIndex(s: EditorState, c: Clip): Int = when { c.filter > 0 -> c.filter; c.filter < 0 -> 0; else -> s.filterIndex }
fun effFilterAmount(s: EditorState, c: Clip): Float = if (c.filter != 0) c.filterAmt else s.filterIntensity

/** One entry per clip that has a filter: the timeline time it covers and its look. The last clip runs to the very end. */
fun gradeRangesOf(s: EditorState): List<GradeRange> {
    val out = ArrayList<GradeRange>()
    var acc = 0L
    s.clips.forEachIndexed { i, c ->
        val idx = effFilterIndex(s, c).coerceIn(0, filterDefs.lastIndex)
        val look = filterDefs[idx].look
        val amt = effFilterAmount(s, c).coerceIn(0f, 1f)
        val end = if (i == s.clips.lastIndex) Long.MAX_VALUE else acc + c.timelineMs
        if (idx > 0 && look != null && amt > 0.01f) out += GradeRange(acc, end, look, amt)
        acc += c.timelineMs
    }
    return out
}

/** The filter of ONE clip as an effect (used when a clip is exported on its own, e.g. under a video layer). */
fun clipGradeEffect(s: EditorState, c: Clip): Effect? {
    val idx = effFilterIndex(s, c).coerceIn(0, filterDefs.lastIndex)
    val look = filterDefs[idx].look ?: return null
    val amt = effFilterAmount(s, c).coerceIn(0f, 1f)
    return if (idx > 0 && amt > 0.01f) GradeEffect(look, amt) else null
}

/** Names of the "Featured" tab, in this order (the same names exist in filterDefs). */
val featuredFilterNames = listOf("Crystal Touch", "Cinematic", "Apricot Harvest", "Green Lake", "4K", "Bokeh", "Physique", "Vlog", "Retro")

fun formatTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s < 3600) String.format(Locale.US, "%02d:%02d", s / 60, s % 60) else String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
}

// ---------------------------------------------------------------- auto captions hook

data class CaptionLine(val text: String, val startMs: Long, val endMs: Long, val isWord: Boolean = false)

/**
 * Plug a speech-to-text engine in here (Whisper, Google Cloud STT, Azure...).
 * Urdu / Roman Urdu / English all need a real STT service: Android has no built-in
 * "transcribe this video file" API.
 */
interface AutoCaptionProvider {
    suspend fun transcribe(videoUri: Uri, lang: CaptionLang): List<CaptionLine>
}

object NotConfiguredCaptionProvider : AutoCaptionProvider {
    override suspend fun transcribe(videoUri: Uri, lang: CaptionLang): List<CaptionLine> =
        throw UnsupportedOperationException("No speech-to-text engine connected")
}

val cropOptions = listOf("orig" to "Original", "9:16" to "9:16", "1:1" to "1:1", "4:5" to "4:5", "16:9" to "16:9")

fun cropAspect(crop: String): Float? = when (crop) {
    "1:1" -> 1f
    "9:16" -> 9f / 16f
    "16:9" -> 16f / 9f
    "4:5" -> 4f / 5f
    else -> null
}

/** Shape of the finished video (used so the preview matches the export). */
fun outputAspect(state: EditorState): Float {
    cropAspect(state.crop)?.let { return it }
    val first = state.clips.firstOrNull() ?: return 16f / 9f
    val a = first.width.toFloat() / first.height
    return if (state.rotation % 180 != 0) 1f / a else a
}

// ---------------------------------------------------------------- templates (a ready-made look: filter + title + sticker)

data class EditorTemplate(
    val name: String,
    val emoji: String,
    val filterIndex: Int,
    val intensity: Float,
    val title: String,
    val titleStyle: Int,
    val sticker: String,
    val crop: String = "orig",
    val category: String = "Daily Life",
    // the edit itself (filled by [recipe]): cut every [cutMs] (0 = no cuts), this transition on every cut,
    // camera motion on every piece, an In animation on the first piece, and the Safe music mood to suggest
    val cutMs: Long = 0L,
    val transition: Int = 0,
    val motion: Int = 0,
    val animIn: String? = null,
    val textAnim: Int = 2,
    val mood: String? = null
) {
    /** Energetic templates cut fast with punchy transitions; calm ones cut slow with soft fades. */
    fun recipe(): EditorTemplate {
        val n = name.lowercase()
        val fast = listOf("viral", "party", "hype", "street", "gym", "funny", "neon", "foodie", "desi")
        val calm = listOf("cinematic", "golden", "love", "travel", "slowmo", "morning", "eid", "black", "retro", "vlog", "cool", "glam", "selfie", "pretty")
        return when {
            fast.any { it in n } -> copy(cutMs = 700L, transition = if ("neon" in n || "gym" in n) 13 else 1, motion = 5, animIn = "SimpleZoom", textAnim = 2,
                mood = when { "desi" in n -> "dance"; "funny" in n -> "happy"; "gym" in n -> "rock"; "foodie" in n -> "happy"; "street" in n -> "hip hop"; else -> "electronic" })
            calm.any { it in n } -> copy(cutMs = 2200L, transition = if ("black" in n || "cinematic" in n) 5 else 7, motion = 1, animIn = "Fade", textAnim = 1,
                mood = when { "love" in n || "pretty" in n -> "romantic"; "cinematic" in n -> "cinematic"; "travel" in n -> "acoustic"; "morning" in n -> "happy"; "eid" in n -> "piano"; "retro" in n -> "lofi"; else -> "chill" })
            else -> copy(cutMs = 1500L, transition = 7, motion = 1, animIn = "Fade", mood = "happy")
        }
    }
}

/** Trending Templates (each one is a real edit, see [EditorTemplate.recipe]) */
val editorTemplates get() = baseTemplates.map { it.recipe() }
private val baseTemplates = listOf(
    EditorTemplate("Viral Pop", "🔥", 5, 0.9f, "VIRAL", 4, "🔥"),
    EditorTemplate("Desi Vibes", "🇵🇰", 5, 1f, "Desi Vibes", 1, "🇵🇰"),
    EditorTemplate("Cinematic", "🎬", 2, 1f, "Cinematic", 7, "⭐"),
    EditorTemplate("Neon Night", "🌃", 4, 0.8f, "NIGHT MODE", 5, "✨"),
    EditorTemplate("Retro", "📼", 1, 1f, "Retro", 2, "📼"),
    EditorTemplate("Golden Hour", "🌅", 7, 0.9f, "Golden Hour", 4, "☀️"),
    EditorTemplate("Black & White", "🖤", 6, 1f, "Classic", 3, "🖤"),
    EditorTemplate("Fresh Vlog", "📹", 3, 0.7f, "My Vlog", 1, "📹"),
    EditorTemplate("Cool Blue", "🧊", 8, 0.9f, "Cool", 9, "🧊"),
    EditorTemplate("Glam", "💄", 9, 1f, "Glow Up", 5, "💖"),
    EditorTemplate("Party", "🎉", 5, 0.7f, "PARTY TIME", 6, "🎉"),
    EditorTemplate("Funny", "😂", 3, 0.6f, "LOL", 4, "😂"),
    EditorTemplate("Travel", "✈️", 2, 0.7f, "Travel Diary", 1, "✈️"),
    EditorTemplate("Love", "❤️", 7, 0.7f, "Love", 8, "❤️"),
    EditorTemplate("Hype", "💯", 4, 0.6f, "HYPE", 6, "💯"),
    // 10 more
    EditorTemplate("Slowmo Vibe", "🐢", 2, 0.8f, "Slowmo", 7, "🎞️", category = "Daily Life"),
    EditorTemplate("Selfie Glow", "🤳", 9, 1f, "Selfie Time", 5, "✨", "9:16", "Selfie"),
    EditorTemplate("Good Morning", "☕", 3, 0.8f, "Good Morning", 1, "☀️", category = "Daily Life"),
    EditorTemplate("Street Style", "🧢", 4, 0.7f, "STREET", 6, "🔥", "9:16", "Selfie"),
    EditorTemplate("Eid Mubarak", "🌙", 7, 0.9f, "Eid Mubarak", 8, "🌙", category = "Daily Life"),
    EditorTemplate("Gym Beast", "💪", 4, 0.9f, "NO PAIN", 6, "💪", category = "Daily Life"),
    EditorTemplate("Foodie", "🍕", 5, 0.8f, "Yummy", 4, "😋", category = "Daily Life"),
    EditorTemplate("Pretty Face", "🌸", 9, 0.9f, "So Pretty", 5, "🌸", "9:16", "Selfie"),
    EditorTemplate("Birthday", "🎂", 5, 0.7f, "Happy Birthday", 4, "🎂", category = "Daily Life"),
    EditorTemplate("Dark Mood", "🌑", 4, 1f, "MOOD", 3, "🖤", "9:16", "Selfie")
)

/** One word of a caption group: its text and when it starts / ends (timeline ms). */
data class CapWord(val text: String, val startMs: Long, val endMs: Long)

/** How a text / sticker looks at a moment of its life: alpha, scale, shift (fraction of the frame) and how much of the text is typed. */
class TextAnimState(val alpha: Float = 1f, val scale: Float = 1f, val dx: Float = 0f, val dy: Float = 0f, val chars: Float = 1f)

private fun easeOutQuad(t: Float) = 1f - (1f - t) * (1f - t)

/** Same maths for the preview and the exported video. [ms] = timeline time. */
fun textAnimAt(it: TextItem, ms: Long): TextAnimState {
    val tracked = it.trackPts
    if (it.animIn == 0 && it.animOut == 0 && it.animLoop == 0) {
        if (tracked.isEmpty()) return TextAnimState()
        val (tx, ty) = trackOffset(tracked, ms - it.startMs)
        return TextAnimState(dx = tx, dy = ty)
    }
    val len = (it.endMs - it.startMs).coerceAtLeast(1L)
    val d = it.animMs.coerceIn(100L, maxOf(100L, len / 2)).toFloat()
    val t = (ms - it.startMs).toFloat().coerceAtLeast(0f)
    var a = 1f; var s = 1f; var dx = 0f; var dy = 0f; var chars = 1f
    if (it.animIn != 0 && t < d) {
        val k = easeOutQuad((t / d).coerceIn(0f, 1f))
        when (it.animIn) {
            1 -> a = k
            2 -> { s = 0.5f + 0.5f * k + 0.15f * kotlin.math.sin(Math.PI * k).toFloat(); a = minOf(1f, k * 2f) }
            3 -> { dy = 0.08f * (1f - k); a = k }
            4 -> { dx = 0.12f * (1f - k); a = k }
            5 -> { s = 2f - k; a = k }
            6 -> chars = (t / d).coerceIn(0f, 1f)
        }
    }
    val rest = (len - t)
    if (it.animOut != 0 && rest < d) {
        val k = easeOutQuad((rest / d).coerceIn(0f, 1f))   // 1 -> 0
        when (it.animOut) {
            1 -> a *= k
            2 -> { dy += 0.08f * (1f - k); a *= k }
            3 -> { s *= 0.5f + 0.5f * k; a *= k }
        }
    }
    when (it.animLoop) {
        1 -> s *= 1f + 0.06f * kotlin.math.sin(t / 180f)
        2 -> dx += 0.012f * kotlin.math.sin(t / 45f)
        3 -> dy += 0.015f * kotlin.math.sin(t / 300f)
    }
    if (tracked.isNotEmpty()) { val (tx, ty) = trackOffset(tracked, ms - it.startMs); dx += tx; dy += ty }
    return TextAnimState(a.coerceIn(0f, 1f), s, dx, dy, chars)
}
