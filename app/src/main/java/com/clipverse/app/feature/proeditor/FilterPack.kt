package com.clipverse.app.feature.proeditor

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * One colour-grade "look": the same maths runs on the GPU (GradeEffect, preview + export) and on the CPU
 * (filter thumbnails), so the small picture of a filter shows what the video will get.
 */
class GradeLook(
    val name: String, val cat: String,
    val exposure: Float, val contrast: Float, val sat: Float, val vibrance: Float,
    val fade: Float, val vignette: Float, val grain: Float,
    val warm: Float, val tint: Float, val gamma: Float,
    val shadowTint: FloatArray, val highlightTint: FloatArray
) {
    val slope = floatArrayOf(1f + .12f * warm, 1f - .08f * tint, 1f - .12f * warm)

    /** CPU version of the shader (no grain). r, g, b in 0..1, returns ARGB. */
    fun applyPixel(r0: Float, g0: Float, b0: Float, amount: Float = 1f, vig: Float = 0f): Int {
        val o = floatArrayOf(r0, g0, b0)
        val c = FloatArray(3)
        val e = 2f.pow(exposure)
        for (i in 0..2) {
            var v = (o[i] * e * slope[i]).coerceIn(0f, 1f)
            v = v.pow(1f / gamma)
            val s = v * v * (3f - 2f * v)
            v = (v + (s - v) * contrast).coerceIn(0f, 1f)
            c[i] = fade + (1f - fade) * v
        }
        var l = .2126f * c[0] + .7152f * c[1] + .0722f * c[2]
        for (i in 0..2) c[i] = (c[i] + shadowTint[i] * (1 - l) * (1 - l) + highlightTint[i] * l * l).coerceIn(0f, 1f)
        l = .2126f * c[0] + .7152f * c[1] + .0722f * c[2]
        val chroma = max(c[0], max(c[1], c[2])) - min(c[0], min(c[1], c[2]))
        val sa = sat + vibrance * (1f - chroma)
        val k = 1f - vignette * vig
        val out = IntArray(3)
        for (i in 0..2) {
            val v = ((l + (c[i] - l) * sa) * k).coerceIn(0f, 1f)
            out[i] = ((o[i] + (v - o[i]) * amount).coerceIn(0f, 1f) * 255f + .5f).toInt()
        }
        return android.graphics.Color.rgb(out[0], out[1], out[2])
    }

    /** Average look colour, used as the swatch while there is no video frame. */
    fun swatch(): Color = Color(applyPixel(.45f, .6f, .75f))
}

/** Small square picture of [src] with [look] applied (null look = original). */
fun renderFilterThumb(src: Bitmap, look: GradeLook?, size: Int = 72): Bitmap {
    val side = min(src.width, src.height)
    val sq = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
    val small = Bitmap.createScaledBitmap(sq, size, size, true)
    if (look == null) return small
    val px = IntArray(size * size)
    small.getPixels(px, 0, size, 0, 0, size, size)
    for (y in 0 until size) for (x in 0 until size) {
        val p = px[y * size + x]
        val dx = x / size.toFloat() - .5f
        val dy = y / size.toFloat() - .5f
        val d = kotlin.math.sqrt(dx * dx + dy * dy)
        val vt = ((d - .3f) / .45f).coerceIn(0f, 1f)
        px[y * size + x] = look.applyPixel(
            android.graphics.Color.red(p) / 255f, android.graphics.Color.green(p) / 255f, android.graphics.Color.blue(p) / 255f,
            1f, vt * vt * (3f - 2f * vt)
        )
    }
    small.setPixels(px, 0, size, 0, 0, size, size)
    return small
}

/** 36 colour-graded filters (appended after the 10 classic ones so old projects and templates keep their numbers). */
val gradeLooks: List<GradeLook> = listOf(
    GradeLook("Teal Orange", "Cinematic", 0f, 0.25f, 1.1f, 0.1f, 0f, 0.2f, 0f, 0.25f, 0f, 1f, floatArrayOf(-0.02f,0.03f,0.05f), floatArrayOf(0.06f,0.02f,-0.04f)),
    GradeLook("Cine Teal", "Cinematic", 0f, 0.3f, 0.9f, 0f, 0.03f, 0.25f, 0.03f, 0f, 0f, 1f, floatArrayOf(-0.03f,0.03f,0.06f), floatArrayOf(0.03f,0.01f,-0.02f)),
    GradeLook("Blockbuster", "Cinematic", 0f, 0.35f, 1.15f, 0f, 0f, 0.3f, 0f, 0.1f, 0f, 1f, floatArrayOf(-0.03f,0f,0.05f), floatArrayOf(0.05f,0.02f,-0.03f)),
    GradeLook("Moody Blue", "Cinematic", -0.15f, 0.25f, 0.85f, 0f, 0f, 0.3f, 0f, -0.35f, 0f, 1f, floatArrayOf(-0.02f,0f,0.07f), floatArrayOf(0f,0f,0f)),
    GradeLook("Black Gold", "Cinematic", -0.1f, 0.35f, 0.7f, 0f, 0f, 0.35f, 0f, 0.35f, 0f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0.08f,0.05f,-0.05f)),
    GradeLook("Noir Flash", "Cinematic", 0.05f, 0.45f, 0f, 0f, 0.02f, 0.3f, 0.06f, 0f, 0f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Clear Sky", "Fresh", 0.05f, 0.12f, 1.15f, 0.3f, 0f, 0f, 0f, -0.12f, 0f, 1f, floatArrayOf(0f,0.01f,0.03f), floatArrayOf(0f,0f,0f)),
    GradeLook("Crystal", "Fresh", 0.12f, 0.18f, 1.15f, 0.35f, 0.0f, 0f, 0f, -0.08f, 0f, 1f, floatArrayOf(0f,0.01f,0.03f), floatArrayOf(0f,0f,0f)),
    GradeLook("Fresh", "Fresh", 0.08f, 0.15f, 1.2f, 0.3f, 0f, 0f, 0f, 0.1f, -0.3f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Green Lake", "Fresh", 0f, 0.15f, 1.1f, 0.3f, 0f, 0f, 0f, -0.05f, -0.5f, 1f, floatArrayOf(-0.02f,0.03f,0.03f), floatArrayOf(0f,0f,0f)),
    GradeLook("Portrait Soft", "Fresh", 0.12f, -0.1f, 0.95f, 0f, 0.04f, 0f, 0f, 0.15f, 0.1f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0.04f,0.01f,0f)),
    GradeLook("Pastel", "Fresh", 0.15f, -0.2f, 0.75f, 0f, 0.12f, 0f, 0f, 0.05f, 0f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0.04f,0f,0.05f)),
    GradeLook("HDR Pop", "Fresh", 0f, 0.35f, 1.25f, 0.3f, 0f, 0f, 0f, 0f, 0f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Drone Blue", "Fresh", 0f, 0.2f, 1.15f, 0.2f, 0f, 0f, 0f, -0.3f, 0f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Golden Hour", "Warm", 0.05f, 0.15f, 1.1f, 0f, 0f, 0.15f, 0f, 0.45f, 0f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0.06f,0.03f,-0.04f)),
    GradeLook("Sunset", "Warm", 0f, 0.2f, 1.2f, 0f, 0f, 0f, 0f, 0.5f, 0.3f, 1f, floatArrayOf(0.03f,-0.01f,0.04f), floatArrayOf(0f,0f,0f)),
    GradeLook("Desert", "Warm", 0f, 0.15f, 0.9f, 0f, 0.03f, 0f, 0f, 0.4f, -0.1f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Autumn", "Warm", 0f, 0.15f, 1.1f, 0f, 0f, 0f, 0f, 0.5f, -0.2f, 1f, floatArrayOf(0.02f,0f,-0.01f), floatArrayOf(0f,0f,0f)),
    GradeLook("Rose", "Warm", 0.06f, 0f, 1f, 0f, 0.04f, 0f, 0f, 0.1f, 0.4f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Desi Gold", "Warm", 0f, 0.25f, 1.2f, 0.2f, 0f, 0.15f, 0f, 0.35f, 0f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Kodak 200", "Film", 0f, 0.15f, 1.05f, 0f, 0.05f, 0f, 0.04f, 0.25f, 0f, 1f, floatArrayOf(0f,0.01f,0.03f), floatArrayOf(0.03f,0.01f,-0.02f)),
    GradeLook("Fuji Green", "Film", 0f, 0.12f, 1f, 0f, 0.04f, 0f, 0.04f, -0.05f, -0.3f, 1f, floatArrayOf(0f,0.02f,0.02f), floatArrayOf(0f,0f,0f)),
    GradeLook("Vintage Film", "Film", 0f, -0.05f, 0.8f, 0f, 0.09f, 0.25f, 0.05f, 0.3f, 0f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Lofi", "Film", 0f, -0.1f, 0.85f, 0f, 0.1f, 0.2f, 0.06f, 0.15f, 0f, 1f, floatArrayOf(0.02f,0f,0.04f), floatArrayOf(0f,0f,0f)),
    GradeLook("Matte", "Film", 0f, -0.05f, 0.9f, 0f, 0.1f, 0f, 0f, 0f, 0f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Bleach", "Film", 0f, 0.35f, 0.55f, 0f, 0f, 0.2f, 0.04f, 0f, 0f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Sepia", "Film", 0f, 0.1f, 0.25f, 0f, 0.03f, 0.15f, 0.03f, 0.5f, 0f, 1f, floatArrayOf(0.04f,0.02f,-0.02f), floatArrayOf(0.08f,0.04f,-0.06f)),
    GradeLook("Neon Night", "Mood", -0.05f, 0.3f, 1.3f, 0.3f, 0f, 0.3f, 0f, 0f, 0f, 1f, floatArrayOf(0.03f,-0.02f,0.07f), floatArrayOf(0.05f,0f,0.06f)),
    GradeLook("Cyber", "Mood", 0f, 0.3f, 1.25f, 0f, 0f, 0f, 0f, -0.1f, 0f, 1f, floatArrayOf(0f,0.05f,0.07f), floatArrayOf(0.08f,-0.02f,0.06f)),
    GradeLook("Cold Steel", "Mood", 0f, 0.25f, 0.55f, 0f, 0f, 0f, 0f, -0.4f, 0f, 1f, floatArrayOf(0f,0.01f,0.04f), floatArrayOf(0f,0f,0f)),
    GradeLook("Monsoon", "Mood", -0.1f, 0.1f, 0.8f, 0f, 0.04f, 0.25f, 0f, -0.2f, -0.2f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Dreamy", "Mood", 0.12f, -0.2f, 0.95f, 0f, 0.1f, 0f, 0f, 0.1f, 0f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0.04f,0.02f,0.04f)),
    GradeLook("Mono", "B&W", 0f, 0.2f, 0f, 0f, 0f, 0f, 0.03f, 0f, 0f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Hard B&W", "B&W", 0f, 0.55f, 0f, 0f, 0f, 0.25f, 0.06f, 0f, 0f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Soft B&W", "B&W", 0.05f, -0.1f, 0f, 0f, 0.08f, 0f, 0.02f, 0f, 0f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Silver", "B&W", 0.08f, 0.15f, 0.08f, 0f, 0.03f, 0.15f, 0.03f, -0.3f, 0f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0.01f,0.03f)),
    GradeLook("Honey", "Warm", 0f, 0.1f, 1.1f, 0f, 0f, 0f, 0f, 0.6f, 0f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Ice", "Mood", 0f, 0.15f, 0.9f, 0f, 0f, 0f, 0f, -0.6f, 0f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Candy", "Mood", 0f, 0.05f, 1.35f, 0f, 0f, 0f, 0f, 0f, 0.35f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Forest", "Mood", 0f, 0.2f, 1.05f, 0f, 0f, 0f, 0f, -0.1f, -0.45f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Noir Warm", "B&W", 0f, 0.35f, 0f, 0f, 0f, 0f, 0f, 0.3f, 0f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Bright Day", "Fresh", 0.12f, 0.1f, 1.15f, 0f, 0f, 0f, 0f, 0f, 0f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Soft Skin", "Fresh", 0.08f, -0.08f, 1f, 0f, 0.03f, 0f, 0f, 0.12f, 0f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Cinema Dark", "Cinematic", -0.08f, 0.3f, 0.9f, 0f, 0f, 0.3f, 0f, 0f, 0f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Old Photo", "Film", 0f, -0.05f, 0.6f, 0f, 0.1f, 0.3f, 0f, 0.35f, 0f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Evening", "Warm", -0.05f, 0.15f, 1.1f, 0f, 0f, 0.2f, 0f, 0.45f, 0f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    // Version 33: the "Featured" looks (own values, built for this app)
    GradeLook("Crystal Touch", "Featured", 0.1f, 0.15f, 1.12f, 0.3f, 0f, 0f, 0f, -0.1f, 0f, 1.05f, floatArrayOf(0f,0.01f,0.03f), floatArrayOf(0f,0f,0f)),
    GradeLook("Apricot Harvest", "Featured", 0.03f, 0.18f, 1.15f, 0.15f, 0.02f, 0.12f, 0f, 0.6f, -0.05f, 1f, floatArrayOf(0.02f,0f,-0.01f), floatArrayOf(0.05f,0.025f,-0.03f)),
    GradeLook("4K", "Featured", 0f, 0.3f, 1.15f, 0.25f, 0f, 0.05f, 0f, 0f, 0f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Bokeh", "Featured", 0.1f, -0.08f, 1f, 0.1f, 0.05f, 0.2f, 0f, 0.15f, 0.05f, 1.05f, floatArrayOf(0f,0f,0f), floatArrayOf(0.03f,0.015f,0.02f)),
    GradeLook("Physique", "Featured", -0.03f, 0.4f, 0.75f, 0f, 0f, 0.25f, 0.02f, 0.1f, 0f, 1f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Vlog", "Featured", 0.08f, 0.12f, 1.1f, 0.25f, 0.01f, 0f, 0f, 0.12f, -0.05f, 1.02f, floatArrayOf(0f,0f,0f), floatArrayOf(0f,0f,0f)),
    GradeLook("Retro", "Featured", 0f, -0.02f, 0.85f, 0f, 0.08f, 0.3f, 0.05f, 0.4f, 0.1f, 1f, floatArrayOf(0.02f,0f,0.03f), floatArrayOf(0.05f,0.03f,-0.04f))
)

val filterCategories = listOf("Featured", "All", "Classic", "Cinematic", "Fresh", "Warm", "Film", "Mood", "B&W")
