package com.clipverse.app.studio

/* Pure Kotlin colour tools: auto colour correction and safe (TV-legal) colours. Tested on a PC. */

/** Settings of the clip's Colour correction that auto colour found. */
class AutoColour(val red: Float, val green: Float, val blue: Float, val contrast: Float, val brightness: Float)

/**
 * Looks at sample pictures of a clip ([px], [count] pixels, may be several frames one after another) and finds
 * a white balance (grey world on the mid tones) and levels (darkest and brightest 0.5% become near black and
 * near white). Gives values for the Red / Green / Blue, Contrast and Brightness sliders.
 */
fun autoColour(px: IntArray, count: Int): AutoColour {
    if (count <= 0) return AutoColour(1f, 1f, 1f, 1f, 0f)
    val luma = IntArray(256)
    for (i in 0 until count) luma[lumaOf(px[i])]++
    val lo = percentile(luma, count, 0.005)
    val hi = percentile(luma, count, 0.995)
    val midLo = percentile(luma, count, 0.10)
    val midHi = percentile(luma, count, 0.90)
    // grey world on the mid tones (very dark and very bright parts say little about the light)
    var r = 0.0
    var g = 0.0
    var b = 0.0
    var n = 0
    for (i in 0 until count) {
        val p = px[i]
        val y = lumaOf(p)
        if (y < midLo || y > midHi) continue
        r += (p shr 16) and 255
        g += (p shr 8) and 255
        b += p and 255
        n++
    }
    var red = 1f
    var green = 1f
    var blue = 1f
    if (n > 0 && r > 0 && g > 0 && b > 0) {
        val grey = (r + g + b) / 3
        red = clamp((grey / r).toFloat(), 0.75f, 1.35f)
        green = clamp((grey / g).toFloat(), 0.75f, 1.35f)
        blue = clamp((grey / b).toFloat(), 0.75f, 1.35f)
        // small casts are left alone, so a good picture is not changed
        if (Math.abs(red - 1f) < 0.02f && Math.abs(green - 1f) < 0.02f && Math.abs(blue - 1f) < 0.02f) {
            red = 1f
            green = 1f
            blue = 1f
        }
    }
    // levels: lo goes to 4, hi to 250
    val span = Math.max(1, hi - lo)
    var contrast = clamp(246f / span, 0.8f, 1.5f)
    if (Math.abs(contrast - 1f) < 0.03f) contrast = 1f
    val shift = 4f - contrast * lo
    var brightness = clamp((shift - 128f * (1f - contrast)) / 255f, -0.5f, 0.5f)
    if (Math.abs(brightness) < 0.01f) brightness = 0f
    if (contrast == 1f && lo < 12 && hi > 243) brightness = 0f
    return AutoColour(red, green, blue, contrast, brightness)
}

/** What the clip's colour matrix does with these settings (no filter, hue or saturation): for tests and previews. */
fun applyAutoColour(px: IntArray, count: Int, a: AutoColour) {
    val shift = 128f * (1f - a.contrast) + a.brightness * 255f
    for (i in 0 until count) {
        val p = px[i]
        val r = clampInt(Math.round(a.contrast * ((p shr 16) and 255) * a.red + shift))
        val g = clampInt(Math.round(a.contrast * ((p shr 8) and 255) * a.green + shift))
        val b = clampInt(Math.round(a.contrast * (p and 255) * a.blue + shift))
        px[i] = (p and -16777216) or (r shl 16) or (g shl 8) or b
    }
}

/**
 * Safe colour (broadcast safe): a TV signal carries brightness plus a colour wave on top of it. Very strong
 * colours (pure yellow, cyan, red, blue) push that wave above 110 IRE or below −20 IRE, which TV stations
 * reject. This lowers only the saturation of such pixels, keeping their brightness and hue, until the signal
 * stays inside [low]..[high] (in IRE / 100). The picture's RGB is full range, so brightness is always legal.
 */
fun safeColour(px: IntArray, count: Int, high: Float = 1.10f, low: Float = -0.20f) {
    for (i in 0 until count) {
        val p = px[i]
        if (p ushr 24 == 0) continue
        val r = ((p shr 16) and 255) / 255f
        val g = ((p shr 8) and 255) / 255f
        val b = (p and 255) / 255f
        val y = 0.299f * r + 0.587f * g + 0.114f * b
        val k = safeFactor(r, g, b, high, low)
        if (k >= 1f) continue
        val nr = clampInt(Math.round((y + (r - y) * k) * 255f))
        val ng = clampInt(Math.round((y + (g - y) * k) * 255f))
        val nb = clampInt(Math.round((y + (b - y) * k) * 255f))
        px[i] = (p and -16777216) or (nr shl 16) or (ng shl 8) or nb
    }
}

/** How much of the colour can stay (1 = all) so the composite signal is inside [low]..[high]. */
fun safeFactor(r: Float, g: Float, b: Float, high: Float = 1.10f, low: Float = -0.20f): Float {
    val y = 0.299f * r + 0.587f * g + 0.114f * b
    val u = 0.492f * (b - y)
    val v = 0.877f * (r - y)
    val c = Math.sqrt((u * u + v * v).toDouble()).toFloat()
    if (c < 1e-6f) return 1f
    var k = 1f
    if (y + c > high) k = Math.min(k, Math.max(0f, (high - y) / c))
    if (y - c < low) k = Math.min(k, Math.max(0f, (y - low) / c))
    return k
}

private fun lumaOf(p: Int) = (((p shr 16) and 255) * 54 + ((p shr 8) and 255) * 183 + (p and 255) * 19) shr 8

private fun percentile(hist: IntArray, count: Int, part: Double): Int {
    val want = (count * part).toLong()
    var seen = 0L
    for (i in 0 until 256) {
        seen += hist[i]
        if (seen > want) return i
    }
    return 255
}

private fun clamp(v: Float, lo: Float, hi: Float) = Math.max(lo, Math.min(hi, v))

private fun clampInt(v: Int) = Math.max(0, Math.min(255, v))
