package com.clipverse.app.feature.proeditor

/*
 * Video effects library (CapCut "Effects"): 107 GPU effects written for ClipVerse.
 * Each one: assets/fx/HEAD.glsl + assets/fx/<id>.glsl (defines vec3 effect(vec2 uv)) + assets/fx/TAIL.glsl; picture: assets/fx/thumbs/<id>.webp.
 * Ids are saved in projects (Clip.fxLib): never rename one, only add.
 */
object FxLibrary {
    val categories: List<Pair<String, List<String>>> = listOf(
        "Trending" to listOf("Kaleido6", "Split4", "LightLeak", "Snow", "Sparkle", "RGBShake", "VHSPro", "Fisheye", "Cartoon", "DiscoLights", "BeatZoom", "Hearts", "NeonEdges", "OldFilm", "ZoomBlur", "Confetti"),
        "Split" to listOf("Split2", "Split3", "Split4", "Split6", "Split9", "Split16", "MirrorLR", "MirrorTB", "Mirror4", "Kaleido4", "Kaleido6", "Kaleido8", "FilmStrip3"),
        "Blur" to listOf("ZoomBlur", "RadialSpin", "MotionH", "MotionV", "TiltShift", "SoftFocus", "BlurPulse", "Defocus"),
        "Glitch" to listOf("RGBShake", "BlockGlitch", "ScanJitter", "DigitalNoise", "ChromaSplit", "PixelSort", "Datamosh", "BadSignal", "Hologram"),
        "Retro" to listOf("VHSPro", "OldFilm", "Super8", "Noir", "Sepia", "Polaroid", "CRT", "Halftone", "Newspaper", "Vintage"),
        "Light" to listOf("LightLeak", "LensFlareFx", "Bloom", "SunRays", "FlashPulse", "Strobe", "NeonEdges", "RainbowSweep", "Prism", "Glow"),
        "Bling" to listOf("Sparkle", "Glitter", "Stars", "Hearts", "Confetti", "Bubbles", "GoldDust"),
        "Nature" to listOf("Snow", "Rain", "Fireflies", "Petals", "Fog", "Lightning", "FireGlow", "Underwater"),
        "Distortion" to listOf("Swirl", "Fisheye", "Pinch", "Wave", "RippleFx", "HeatHazeFx", "WaterReflect", "Jelly", "TwistBars", "Stretch"),
        "Comic" to listOf("Cartoon", "Sketch", "PopArt", "CrossHatch", "Posterize", "OilPaint", "Ink", "Mosaic"),
        "Party" to listOf("DiscoLights", "ColorStrobe", "BeatZoom", "Spotlight", "Lasers", "NeonGrid", "RGBBeat", "Vibrate"),
        "Basic" to listOf("ShakeFx", "ZoomIn", "ZoomOut", "BlackWhite", "Invert", "HueCycle", "DuotonePink", "DuotoneTeal", "DuotoneGold", "Thermal", "NightVision", "XRay", "VignettePulse", "Cinematic", "Frame", "Blackout")
    )
    val all: Set<String> = categories.flatMap { it.second }.toSet()

    private val names = mapOf(
        "Split2" to "2 Screens", "Split3" to "3 Screens", "Split4" to "4 Screens", "Split6" to "6 Screens", "Split9" to "9 Screens", "Split16" to "16 Screens",
        "MirrorLR" to "Mirror", "MirrorTB" to "Mirror Up", "Mirror4" to "4 Mirror", "Kaleido4" to "Kaleido 4", "Kaleido6" to "Kaleido 6", "Kaleido8" to "Kaleido 8",
        "FilmStrip3" to "Film Strip", "MotionH" to "Motion Blur", "MotionV" to "Motion Up", "RGBShake" to "RGB Shake", "VHSPro" to "VHS",
        "CRT" to "Old TV", "LensFlareFx" to "Lens Flare", "RippleFx" to "Ripple", "HeatHazeFx" to "Heat Haze", "ShakeFx" to "Shake",
        "XRay" to "X-Ray", "RGBBeat" to "RGB Beat", "DuotonePink" to "Pink Tone", "DuotoneTeal" to "Teal Tone", "DuotoneGold" to "Gold Tone"
    )
    fun nameOf(id: String): String = names[id] ?: id.replace(Regex("(?<=[a-z0-9])(?=[A-Z])"), " ")
    fun valid(id: String?): String? = id?.takeIf { it in all }
}

data class FxLibRange(val startMs: Long, val endMs: Long, val id: String, val amount: Float)

fun fxLibRangesOf(clips: List<Clip>): List<FxLibRange> {
    var acc = 0L
    val out = ArrayList<FxLibRange>()
    for (c in clips) {
        FxLibrary.valid(c.fxLib)?.let { out += FxLibRange(acc, acc + c.timelineMs, it, if (c.fxAmount > 0f) c.fxAmount.coerceIn(0f, 1f) else 1f) }
        acc += c.timelineMs
    }
    return out
}
