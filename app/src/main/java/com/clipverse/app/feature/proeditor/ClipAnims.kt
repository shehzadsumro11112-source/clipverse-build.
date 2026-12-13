package com.clipverse.app.feature.proeditor

/*
 * Clip animations (CapCut "Animations": In / Out / Combo) built from the open GL Transitions collection
 * (gl-transitions.com, MIT): every animation is a small GPU program (assets/trans/<id>.glsl + assets/anim/HEAD.glsl) that runs on the phone.
 *   In    : the clip opens from black over its first animInMs
 *   Out   : the clip closes to black over its last animOutMs
 *   Combo : the same animation at the start and the end
 * Ids are the gl-transitions names and are saved in projects, so never rename one (only add).
 * Licenses / authors: assets/anim/LICENSES.txt (the GPU code itself is shared with the transitions: assets/trans/<id>.glsl)
 */
object ClipAnims {
    /** Panel tabs (CapCut order) and the animations in each. */
    val categories: List<Pair<String, List<String>>> = listOf(
        "Trending" to listOf("Fade", "CrossZoom", "DreamyZoom", "CircleOpen", "HeartWipe", "GlitchMemories", "LightRays", "FilmBurn", "Cube", "InvertedPageCurl", "Swirl", "CameraShake", "WhipPan", "Pixelize", "LensFlare", "Doorway"),
        "Basic" to listOf("Fade", "SimpleZoom", "SimpleZoomOut", "ZoomInOut", "RotateScaleFade", "Directional", "DirectionalEased", "Squeeze", "StretchSlide", "PopIn", "Bounce", "Dreamy", "DreamyZoom", "CrossZoom", "WhipPan", "WhipSpin", "WhipTilt", "Swap", "Slides", "SlideAwayRight", "LeftRight", "TopBottom", "DefocusBlur", "Rebound"),
        "Light" to listOf("FlashFade", "LightRays", "LightStreaks", "LensFlare", "LightningFlash", "Overexposure", "GlowDissolve", "BloomDissolve", "FilmBurn", "LightWipe", "GoldenHour", "Sparkler", "BurnThrough", "SunDisc", "EdgeGlow", "BokehDissolve", "StarTrails", "LightningRift"),
        "Glitch" to listOf("GlitchMemories", "GlitchBands", "GlitchDisplace", "GlitchFlicker", "BadBytes", "StripDatamoshGlitch", "TvStatic", "TvLostSignal", "VhsTracking", "Pixelize", "StaticFade", "DotMatrix", "TvRoll", "TvTurnOff", "PixelStretch", "Mosaic", "Anaglyph", "HorizontalHold"),
        "Mask" to listOf("CircleOpen", "CircleIris", "HeartWipe", "StarWipe", "DiamondWipe", "KeyholeWipe", "RadialWipe", "ClockWipe", "WindowBlinds", "Curtains", "CurtainRise", "HorizontalOpen", "VerticalOpen", "BoxClose", "RectangleIris", "ShutterWipe", "SquaresWipe", "Puzzle", "DirectionalWipe", "BrushWipe", "SpiralWipe", "EyeBlink", "Doorway"),
        "3D" to listOf("Cube", "InsideCube", "BookFlip", "SimpleFlip", "InvertedPageCurl", "Sphere", "Globe", "Tumble", "GridFlip", "TriangleFlip", "Somersault", "CylinderRoll", "PaperFold", "Revolve", "QuadTurn", "CardSwipe", "FallOver", "Unbox"),
        "Vibration" to listOf("CameraShake", "Jackhammer", "Shockwave", "Ripple", "Swirl", "Whirl", "Vortex", "Kaleidoscope", "WaterDrop", "HeatHaze", "Undulate", "Pound", "KickSnare", "Wind", "Morph", "Tunnel", "WarpSpeed", "SpeedLines")
    )
    val all: Set<String> = categories.flatMap { it.second }.toSet()

    private val names = mapOf(
        "InvertedPageCurl" to "Page Curl", "DirectionalEased" to "Slide Eased", "Directional" to "Slide",
        "TvTurnOff" to "TV Off", "TvStatic" to "TV Static", "TvRoll" to "TV Roll", "TvLostSignal" to "Lost Signal",
        "VhsTracking" to "VHS", "SimpleZoom" to "Zoom In", "SimpleZoomOut" to "Zoom Out", "SimpleFlip" to "Flip",
        "StripDatamoshGlitch" to "Datamosh", "BadBytes" to "Bad Bytes", "PopIn" to "Pop In"
    )
    fun nameOf(id: String): String = names[id] ?: id.replace(Regex("(?<=[a-z0-9])(?=[A-Z])"), " ")

    const val DEFAULT_MS = 600L
    const val MIN_MS = 200L
    const val MAX_MS = 3000L

    /** Saved value -> a real animation id (old projects read null / unknown ids as "none"). */
    fun valid(id: String?): String? = id?.takeIf { it in all }
}

/** Animation of one clip on the timeline (ms). */
data class AnimRange(val startMs: Long, val endMs: Long, val inId: String?, val inMs: Long, val outId: String?, val outMs: Long)

/** The In / Out animation of every clip, as time ranges on the timeline (same sums as the clip effects). Empty = none. */
fun animRangesOf(clips: List<Clip>): List<AnimRange> {
    var acc = 0L
    val out = ArrayList<AnimRange>()
    for (c in clips) {
        val len = c.timelineMs
        val inId = ClipAnims.valid(c.animIn)
        val outId = ClipAnims.valid(c.animOut)
        if (inId != null || outId != null) {
            val half = (len / 2).coerceAtLeast(1L)
            val inMs = (if (c.animInMs > 0) c.animInMs else ClipAnims.DEFAULT_MS).coerceIn(1L, if (outId != null) half else len)
            val outMs = (if (c.animOutMs > 0) c.animOutMs else ClipAnims.DEFAULT_MS).coerceIn(1L, if (inId != null) half else len)
            out += AnimRange(acc, acc + len, inId, inMs, outId, outMs)
        }
        acc += len
    }
    return out
}
