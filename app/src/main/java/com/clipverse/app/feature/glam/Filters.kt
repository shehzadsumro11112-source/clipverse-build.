package com.clipverse.app.feature.glam

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt

/*
 * The camera and photo filters (5.4.0). Every filter is a real treatment of the picture, not a coloured sheet over it:
 * natural skin (spots and tired shadows go, pores and hair stay), light on the skin, lips and eyes, then the colours of the look,
 * and for some of them glow, light leaks, film grain, a flower at the ear or glasses.
 * All colours, light leaks and pictures are our own; everything is worked out on the phone, no picture leaves it.
 */

/**
 * [g] colours of the whole picture: gamma r g b, contrast, darkest r g b, brightest r g b, saturation.
 * [skin] light on the skin: how much lighter, tone r g b, saturation.
 */
class LookFilter(
    val id: String, val name: String, val group: String, val g: FloatArray, val skin: FloatArray,
    val lip: Int = 0, val lipA: Float = 0f, val blush: Int = 0, val blushA: Float = 0f,
    val haze: Float = 0f, val bloom: Float = 0f, val radius: Float = 1f, val pearl: Float = 0f, val trail: Float = 0f, val crisp: Float = .25f,
    val grain: Float = 0f, val gsize: Float = 1.5f, val vig: Float = 0f, val fade: Float = 0f,
    val leak: Float = 0f, val leakKind: Int = 0, val dots: Int = 0, val dotRgb: Int = 0,
    val flower: String? = null, val glasses: String? = null,
    /** how clear fine lines are; how strong and how yellow the colour of skin may get (0 = pink, 1 = yellow) */
    val sharp: Float = 1.1f, val full: Float = .37f, val warm: Float = .20f
) {
    val none: Boolean get() = id == "none"

    /**
     * The three colour curves as 256 pixels (r, g, b), used by the drawing program and for the small pictures of the list.
     * [calm] 0..1 = the face is very bright already (light skin, sun, a lamp): the look keeps its colours but does not make it brighter, so skin never turns white.
     */
    fun curves(calm: Float = 0f): IntArray {
        val up = ((1.10f - (g[0] + g[1] + g[2]) / 3f) * calm).coerceAtLeast(0f); val k = if (g[3] > 1.7f) g[3] + (1.7f - g[3]) * calm else g[3]
        val a = 1f / (1f + exp(k / 2f)); val b = 1f / (1f + exp(-k / 2f))
        return IntArray(256) { i ->
            fun one(c: Int): Int {
                var x = (i / 255f).coerceAtLeast(1e-4f).pow(g[c] + up)
                if (abs(k) >= .05f) x = (1f / (1f + exp(-k * (x - .5f))) - a) / (b - a)
                return ((g[4 + c] + (g[7 + c] - g[4 + c]) * x).coerceIn(0f, 1f) * 255f).roundToInt()
            }
            (one(0) shl 16) or (one(1) shl 8) or one(2)
        }
    }
    private val usual: IntArray by lazy { curves() }
    val saturation: Float get() = g[10]

    /** the colours of one pixel, for small pictures drawn without OpenGL; [mix] = strength */
    fun tint(argb: Int, mix: Float = 1f): Int {
        val r = (argb shr 16) and 255; val gr = (argb shr 8) and 255; val b = argb and 255; val c = usual
        val x = ((c[r] shr 16) and 255).toFloat(); val y = ((c[gr] shr 8) and 255).toFloat(); val z = (c[b] and 255).toFloat(); val l = .299f * x + .587f * y + .114f * z
        fun m(v: Float, old: Int) = (old + ((l + (v - l) * saturation).coerceIn(0f, 255f) - old) * mix).roundToInt().coerceIn(0, 255)
        return (argb and (255 shl 24)) or (m(x, r) shl 16) or (m(y, gr) shl 8) or m(z, b)
    }
}

private fun of(vararg v: Float) = v

object Filters {
    val NONE = LookFilter("none", "Normal", "", of(1f, 1f, 1f, 0f, 0f, 0f, 0f, 1f, 1f, 1f, 1f), of(0f, 1f, 1f, 1f, 1f), crisp = 0f)

    val all: List<LookFilter> = listOf(
        NONE,
        // ---- Beauty
        LookFilter("clear", "Clear", "Beauty", of(0.86f, 0.86f, 0.86f, 1.6f, 0f, 0f, 0f, 1f, 1f, 1f, 1.04f), of(0.3f, 1.01f, 1f, 1f, 0.94f), lip = 0xD0587A, lipA = 0.11f, bloom = 0.06f),
        LookFilter("porcelain", "Porcelain", "Beauty", of(1f, 0.99f, 0.89f, 3.9f, 0f, 0f, 0f, 1.03f, 1.03f, 1.03f, 0.69f), of(0.44f, 0.99f, 0.91f, 0.91f, 0.77f), lip = 0xD0587A, lipA = 0.14f, bloom = 0.16f),
        LookFilter("studio", "Studio", "Beauty", of(0.94f, 0.98f, 0.85f, 3.75f, 0.01f, 0.01f, 0.01f, 1.01f, 0.99f, 0.93f, 0.63f), of(0.26f, 1.06f, 1.02f, 1f, 0.88f), lip = 0xD0587A, lipA = 0.14f, bloom = 0.14f),
        LookFilter("rosy", "Rosy", "Beauty", of(0.82f, 0.78f, 0.8f, 3.9f, 0f, 0f, 0f, 0.86f, 0.83f, 0.86f, 1.25f), of(0.39f, 0.95f, 0.87f, 0.88f, 0.79f), lip = 0xD0587A, lipA = 0.18f, blush = 0xE8788A, blushA = 0.14f),
        LookFilter("snow", "Snow", "Beauty", of(0.6f, 0.59f, 0.5f, 3.9f, 0f, 0f, 0f, 1.03f, 1.03f, 1.03f, 1.06f), of(-0.01f, 0.97f, 0.96f, 0.97f, 1.01f), lip = 0xD0587A, lipA = 0.16f, bloom = 0.1f),
        LookFilter("fresh", "Fresh", "Beauty", of(0.62f, 0.6f, 0.59f, 3.9f, 0f, 0f, 0f, 0.98f, 0.98f, 0.95f, 1.19f), of(0.07f, 1f, 0.97f, 0.98f, 1.05f), lip = 0xD0587A, lipA = 0.14f, bloom = 0.08f),
        LookFilter("ice", "Ice", "Beauty", of(0.81f, 0.76f, 0.73f, 3.9f, 0f, 0f, 0f, 1f, 0.99f, 0.98f, 0.81f), of(0.03f, 0.97f, 0.94f, 0.94f, 0.82f), lip = 0xD0587A, lipA = 0.16f),
        LookFilter("blossom", "Blossom", "Beauty", of(0.59f, 0.57f, 0.59f, 3.9f, 0f, 0f, 0f, 1.03f, 1.01f, 1f, 0.93f), of(0.05f, 1f, 0.98f, 0.99f, 1.1f), lip = 0xD0587A, lipA = 0.14f, blush = 0xEE8AA0, blushA = 0.1f, bloom = 0.1f),
        // ---- Mood
        LookFilter("lavender", "Lavender", "Mood", of(0.69f, 0.71f, 0.65f, 3.9f, 0f, 0f, 0f, 0.97f, 0.95f, 1.03f, 0.78f), of(0.13f, 0.94f, 0.9f, 0.89f, 0.96f), lip = 0xD0587A, lipA = 0.14f, haze = 0.1f, bloom = 0.08f),
        LookFilter("candy", "Candy", "Mood", of(0.67f, 0.7f, 0.67f, 3.9f, 0f, 0f, 0f, 1.03f, 1f, 1.03f, 1f), of(0.13f, 0.96f, 0.95f, 0.99f, 1.13f), lip = 0xD0587A, lipA = 0.14f, bloom = 0.1f, pearl = 0.35f),
        LookFilter("golden", "Golden", "Mood", of(0.66f, 0.67f, 0.62f, 3.3f, 0.05f, 0.06f, 0.05f, 0.95f, 0.96f, 0.9f, 1.45f), of(0.18f, 1.01f, 0.94f, 0.93f, 0.82f), lip = 0xD0587A, lipA = 0.14f, pearl = 0.45f, leak = 0.3f, leakKind = 2),
        LookFilter("honey", "Honey", "Mood", of(0.54f, 0.53f, 0.5f, 3.9f, 0.03f, 0.03f, 0.04f, 0.98f, 0.96f, 0.91f, 1.45f), of(0.04f, 1.01f, 0.97f, 0.98f, 0.89f), lip = 0xDD6650, lipA = 0.14f, haze = 0.08f, pearl = 0.3f),
        LookFilter("peach", "Peach", "Mood", of(0.63f, 0.58f, 0.54f, 3.9f, 0f, 0f, 0f, 0.94f, 0.91f, 0.86f, 1.41f), of(0.1f, 1.02f, 0.98f, 0.99f, 0.93f), lip = 0xDD6650, lipA = 0.14f, haze = 0.12f),
        LookFilter("sunny", "Sunny", "Mood", of(0.6f, 0.6f, 0.56f, 3.73f, 0.03f, 0.04f, 0.03f, 0.94f, 0.92f, 0.87f, 1.45f), of(0.18f, 1.02f, 0.95f, 0.94f, 0.84f), lip = 0xD0587A, lipA = 0.14f, pearl = 0.5f, leak = 0.2f, leakKind = 3),
        LookFilter("mango", "Mango", "Mood", of(0.6f, 0.6f, 0.53f, 3.9f, 0f, 0f, 0f, 1.03f, 1f, 0.91f, 1.45f), of(-0.11f, 0.98f, 0.99f, 1.05f, 1.06f), lip = 0xDD6650, lipA = 0.14f, bloom = 0.1f, pearl = 0.35f),
        LookFilter("olive", "Olive", "Mood", of(0.81f, 0.75f, 0.75f, 3.9f, 0f, 0f, 0f, 0.9f, 0.91f, 0.86f, 0.96f), of(-0.13f, 1.04f, 1.01f, 1.02f, 0.96f), lip = 0xD0587A, lipA = 0.14f, vig = 0.12f),
        LookFilter("teal", "Teal", "Mood", of(0.77f, 0.72f, 0.73f, 3.9f, 0f, 0f, 0f, 0.84f, 0.84f, 0.84f, 1.27f), of(0.42f, 0.97f, 0.92f, 0.9f, 0.94f), lip = 0xD0587A, lipA = 0.14f, vig = 0.14f),
        LookFilter("cocoa", "Cocoa", "Mood", of(0.74f, 0.64f, 0.73f, 3.9f, 0f, 0f, 0f, 0.64f, 0.55f, 0.55f, 1.28f), of(0.1f, 1.04f, 1f, 0.98f, 0.85f), lip = 0xB83A5E, lipA = 0.14f, vig = 0.2f, leak = 0.42f, leakKind = 1),
        LookFilter("dusk", "Dusk", "Mood", of(0.95f, 0.91f, 0.99f, -0.5f, 0f, 0f, 0f, 0.7f, 0.71f, 0.72f, 1.24f), of(0.42f, 0.92f, 0.88f, 0.9f, 0.94f), lip = 0xB83A5E, lipA = 0.14f, vig = 0.24f),
        LookFilter("wine", "Wine", "Mood", of(0.58f, 0.62f, 0.66f, 0.11f, 0f, 0.01f, 0.01f, 0.88f, 0.8f, 0.87f, 1.45f), of(0.45f, 0.95f, 0.88f, 0.88f, 0.93f), lip = 0xB83A5E, lipA = 0.14f, haze = 0.08f),
        // ---- Film
        LookFilter("dream", "Mono Dream", "Film", of(1.27f, 0.76f, 0.6f, 3.07f, 0f, 0f, 0f, 1.03f, 1.03f, 1.03f, 0.04f), of(0.07f, 1.06f, 1.05f, 1.05f, 0.6f), haze = 0.55f, bloom = 0.22f, radius = 1.7f, trail = 0.55f, crisp = 0f),
        LookFilter("redroom", "Red Room", "Film", of(0.86f, 1.25f, 1.1f, 0.47f, 0.14f, 0.16f, 0.15f, 0.86f, 0.91f, 0.96f, 1.32f), of(0.24f, 1f, 0.88f, 0.88f, 0.75f), lip = 0xB83A5E, lipA = 0.14f, grain = 0.085f, gsize = 1.6f, vig = 0.18f),
        LookFilter("night", "Night Green", "Film", of(1.35f, 1.05f, 1.1f, 0.9f, 0.085f, 0.15f, 0.145f, 0.74f, 0.86f, 0.87f, 0.72f), of(0.42f, 0.97f, 0.98f, 0.96f, 1.05f), lip = 0xB83A5E, lipA = 0.1f, grain = 0.045f, vig = 0.3f),
        LookFilter("oldfilm", "Old Film", "Film", of(0.92f, 0.96f, 1.08f, 2.4f, 0.05f, 0.045f, 0.06f, 0.97f, 0.93f, 0.84f, 0.88f), of(0.18f, 1f, 0.98f, 0.95f, 0.95f), lip = 0xDD6650, lipA = 0.12f, grain = 0.055f, gsize = 1.8f, vig = 0.3f, fade = 0.55f, leak = 0.34f, leakKind = 2),
        LookFilter("noir", "Noir", "Film", of(1.02f, 1f, 1.04f, 5.2f, 0f, 0f, 0f, 1f, 1f, 1f, 0f), of(0.3f, 1f, 1f, 1f, 1f), bloom = 0.1f, grain = 0.05f, gsize = 1.6f, vig = 0.36f),
        // ---- Flowers
        LookFilter("frangipani", "Frangipani", "Flowers", of(0.57f, 0.54f, 0.56f, 3.9f, 0f, 0f, 0f, 0.92f, 0.91f, 0.92f, 1.45f), of(0.03f, 0.99f, 0.94f, 0.94f, 1.03f), lip = 0xD0587A, lipA = 0.14f, bloom = 0.08f, flower = "fl_frangipani"),
        LookFilter("lily", "Pink Lily", "Flowers", of(0.69f, 0.81f, 0.74f, 3.79f, 0f, 0f, 0f, 0.96f, 0.98f, 0.87f, 1.08f), of(-0.07f, 1f, 0.92f, 0.94f, 0.86f), lip = 0xD0587A, lipA = 0.14f, flower = "fl_lily"),
        LookFilter("rose", "Red Rose", "Flowers", of(0.8f, 0.86f, 0.88f, 2.6f, 0.02f, 0.02f, 0.03f, 0.99f, 0.95f, 0.92f, 1.08f), of(0.24f, 1.01f, 0.98f, 0.97f, 0.96f), lip = 0xC8344E, lipA = 0.24f, bloom = 0.1f, vig = 0.14f, flower = "fl_rose"),
        LookFilter("jasmine", "Jasmine", "Flowers", of(0.78f, 0.76f, 0.76f, 3f, 0.01f, 0.01f, 0.01f, 0.99f, 0.98f, 0.94f, 1f), of(0.22f, 1.01f, 0.99f, 0.97f, 0.95f), lip = 0xD0587A, lipA = 0.17f, bloom = 0.12f, flower = "fl_jasmine"),
        LookFilter("daisy", "Daisy Dots", "Flowers", of(0.66f, 0.66f, 0.64f, 5.6f, 0.01f, 0f, 0f, 1.03f, 1.01f, 0.99f, 0.78f), of(-0.05f, 1f, 0.98f, 0.98f, 1.05f), lip = 0xD0587A, lipA = 0.18f, dots = 1, dotRgb = 0xE88AA0, flower = "fl_daisy"),
        LookFilter("cosmos", "Pink Cosmos", "Flowers", of(0.74f, 0.78f, 0.72f, 3f, 0.01f, 0.01f, 0.02f, 1f, 0.96f, 0.98f, 1f), of(0.2f, 1.01f, 0.97f, 0.98f, 0.96f), lip = 0xD0587A, lipA = 0.18f, haze = 0.06f, bloom = 0.12f, flower = "fl_cosmos"),
        // ---- Glasses
        LookFilter("glasses", "Book Club", "Glasses", of(0.7f, 0.7f, 0.66f, 5.4f, 0.01f, 0f, 0f, 1.02f, 1.01f, 0.99f, 0.62f), of(-0.08f, 1f, 0.98f, 0.98f, 1f), lip = 0xD0587A, lipA = 0.16f, dots = 1, dotRgb = 0xE2475F, glasses = "gl_round"),
        LookFilter("cateye", "Cat Eye", "Glasses", of(0.8f, 0.86f, 0.84f, 3.2f, 0.02f, 0.02f, 0.03f, 1f, 0.97f, 0.96f, 0.96f), of(0.24f, 1.01f, 0.98f, 0.98f, 0.96f), lip = 0xC2304E, lipA = 0.24f, bloom = 0.1f, vig = 0.12f, glasses = "gl_cat"),
        LookFilter("pilot", "Pilot", "Glasses", of(0.82f, 0.84f, 0.92f, 3.4f, 0.02f, 0.02f, 0.02f, 0.99f, 0.94f, 0.84f, 1.06f), of(0.14f, 1.01f, 0.98f, 0.95f, 0.96f), lip = 0xDD6650, lipA = 0.11f, vig = 0.18f, leak = 0.26f, leakKind = 2, glasses = "gl_aviator"),
        LookFilter("lovely", "Lovely", "Glasses", of(0.72f, 0.76f, 0.72f, 2.8f, 0.01f, 0.01f, 0.02f, 1f, 0.95f, 0.98f, 1.04f), of(0.2f, 1.01f, 0.97f, 0.98f, 0.98f), lip = 0xD0587A, lipA = 0.2f, blush = 0xF07A9C, blushA = 0.16f, haze = 0.06f, bloom = 0.14f, dots = 2, dotRgb = 0xF27BA5, glasses = "gl_heart")
    )
    /** the groups in the order of the list */
    val groups: List<String> = all.map { it.group }.filter { it.isNotEmpty() }.distinct()

    fun of(id: String): LookFilter = all.firstOrNull { it.id == id } ?: NONE
    private fun of(vararg v: Float) = v
}
