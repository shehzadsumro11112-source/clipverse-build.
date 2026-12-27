package com.clipverse.app.feature.glam

import android.util.Range
import kotlin.math.pow

/**
 * Light for dark rooms.
 *
 * In a dark room the camera gives a dark picture, and the colours of a filter make it darker still: brown skin becomes red or black
 * (seen on a real phone, 27 December). So before any filter the picture gets the light it needs, as if the camera had looked longer.
 * A picture that is bright enough is not touched, and dark skin in good light stays as it is: the room decides, not the skin.
 */
object Light {
    /** the most that is given (almost three steps of a camera) */
    const val MOST = 7f
    private const val FACE = .205f; private const val BRIGHT = .28f     // a well lit face, in linear light, and a very well lit one
    private const val ROOM = .185f; private const val WHITE = .62f      // the whole picture, and its bright places

    /** screen value 0..1 -> linear light, and back */
    fun linear(v: Float): Float = if (v <= .04045f) v / 12.92f else ((v + .055f) / 1.055f).pow(2.4f)
    fun screen(x: Float): Float = if (x <= .0031308f) x * 12.92f else 1.055f * x.pow(1f / 2.4f) - .055f

    /** the curve: linear light [x] with [k] times more light in the dark; white stays white */
    fun lift(x: Float, k: Float): Float = x * k / (1f + (k - 1f) * x)
    fun undo(y: Float, k: Float): Float = y / (k - (k - 1f) * y).coerceAtLeast(1e-4f)
    private fun need(x: Float, want: Float): Float { val v = x.coerceIn(.001f, .999f); return want * (1f - v) / (v * (1f - want)) }

    /** What the camera gave, in linear light: the mean, the bright places (95 %), and the skin of the face (-1 = no face). */
    class Scene(val room: Float, val white: Float, val face: Float)

    /** how much light the picture needs; 1 = nothing */
    fun wanted(s: Scene): Float {
        val room = minOf(need(s.room, ROOM), need(s.white, WHITE)).coerceIn(1f, MOST)
        if (s.face < 0f) return calm(minOf(room, 4.5f))
        val own = need(s.face, FACE).coerceAtLeast(1f)
        // a light face in a dark room: the room gets what it needs, as long as the face does not become too bright
        if (own < room) return calm(minOf(room, need(s.face, BRIGHT)).coerceAtLeast(own))
        // a face that is much darker than its room (a window behind it) may get a little more than the room needs
        val behind = ((.34f - s.face / s.room.coerceAtLeast(.004f)) / .20f).coerceIn(0f, 1f)
        return calm(minOf(own, room * (1.25f + .65f * behind)).coerceIn(1f, MOST))
    }
    private fun calm(k: Float) = if (k < 1.12f) 1f else k

    /**
     * Looks at a small picture. [n] places, [at] gives the colour of one of them (0xRRGGBB); [lit] = how much light this picture has got already;
     * [skin] = tone of the face in this picture (screen values) or null.
     */
    fun look(n: Int, lit: Float, skin: FloatArray?, at: (Int) -> Int): Scene {
        val h = IntArray(256); for (i in 0 until n) h[grey(at(i))]++
        var sum = 0.0; var seen = 0; var white = 1f; val edge = (n * .95f).toInt()
        for (v in 0..255) {
            if (h[v] == 0) continue
            val x = undo(linear(v / 255f), lit); sum += x.toDouble() * h[v]; if (seen <= edge) white = x; seen += h[v]
        }
        val face = skin?.let { undo(linear(.299f * it[0] + .587f * it[1] + .114f * it[2]), lit) } ?: -1f
        return Scene((sum / maxOf(1, n)).toFloat(), white, face)
    }
    private fun grey(c: Int) = (299 * ((c shr 16) and 255) + 587 * ((c shr 8) and 255) + 114 * (c and 255)) / 1000

    /** one colour with [k] times more light, exactly like the drawing program does it (for places where the skin is measured) */
    fun colour(rgb: Int, k: Float): Int {
        if (k <= 1f) return rgb
        val r = linear(((rgb shr 16) and 255) / 255f); val g = linear(((rgb shr 8) and 255) / 255f); val b = linear((rgb and 255) / 255f)
        val m = k / (1f + (k - 1f) * (.2126f * r + .7152f * g + .0722f * b))
        fun one(x: Float) = (screen((x * m).coerceAtMost(1f)) * 255f + .5f).toInt().coerceIn(0, 255)
        return (rgb and (255 shl 24)) or (one(r) shl 16) or (one(g) shl 8) or one(b)
    }

    /** The tone of the skin (screen values) in a picture with [from] times light, as it would be with [to] times light (1 = as the camera gave it). */
    fun tone(t: FloatArray, from: Float, to: Float): FloatArray {
        if (from <= 1f && to <= 1f) return t
        val r = linear(t[0]); val g = linear(t[1]); val b = linear(t[2]); val y = (.2126f * r + .7152f * g + .0722f * b).coerceIn(.0005f, .999f); val m = lift(undo(y, maxOf(1f, from)), maxOf(1f, to)) / y
        return floatArrayOf(screen((r * m).coerceIn(0f, 1f)), screen((g * m).coerceIn(0f, 1f)), screen((b * m).coerceIn(0f, 1f)))
    }

    private fun soft(x: Float): Float { val t = x.coerceIn(0f, 1f); return t * t * (3f - 2f * t) }
    /** More light also shows the noise of the camera. How much of it is taken away: in one picture, and from picture to picture. [noisy] 0..1 = the camera says that it is dark. */
    fun quiet(k: Float, noisy: Float = 0f): Float = maxOf(.90f * soft((k - 1.1f) / 1.7f), .60f * noisy)
    fun keep(k: Float, noisy: Float = 0f): Float = maxOf(.76f * soft((k - 1.2f) / 1.9f), .55f * noisy)
    /** how dark it is for the camera, from its own sensitivity (ISO) */
    fun noisy(iso: Int): Float = soft((iso - 700f) / 2500f)

    /**
     * How many pictures per second the camera may take. A video asks for exactly 30: then every picture gets at most 1/30 second of light,
     * which is too little in a dark room. With a range (15 to 30) the camera takes 30 in good light and looks longer when it is dark.
     * [lowest] = the smallest number that is still smooth enough. null = this camera has nothing better.
     */
    fun range(all: List<Range<Int>>, lowest: Int = 15): Range<Int>? {
        val unit = if (all.any { it.upper >= 1000 }) 1000 else 1            // very old cameras count in thousands
        val top = all.filter { it.upper / unit in 24..30 }.maxOfOrNull { it.upper } ?: return null
        val some = all.filter { it.upper == top && it.lower < top }.distinct()
        return some.filter { it.lower / unit <= lowest }.maxByOrNull { it.lower } ?: some.minByOrNull { it.lower }
    }
}
