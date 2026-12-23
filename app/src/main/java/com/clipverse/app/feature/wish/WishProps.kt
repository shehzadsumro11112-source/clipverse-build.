package com.clipverse.app.feature.wish

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/* The things in the wish videos (balloons, lanterns, cake, mosque, roses ...), all drawn with code: nothing to license. */

private fun paint(color: Int = Color.WHITE) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply { this.color = color }
private fun line(color: Int, w: Float) = paint(color).apply { style = Paint.Style.STROKE; strokeWidth = w; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
private fun vert(y0: Float, y1: Float, vararg colors: Int) = LinearGradient(0f, y0, 0f, y1, colors, null, Shader.TileMode.CLAMP)
private fun horz(x0: Float, x1: Float, vararg colors: Int) = LinearGradient(x0, 0f, x1, 0f, colors, null, Shader.TileMode.CLAMP)
internal fun hex(v: Long): Int = v.toInt()

// ------------------------------------------------------------------------------------------------ party

/** Balloon with string; its middle is the middle of the sprite (240 x 620), the body is in the upper part. */
internal fun WishArt.balloon(color: Int): Sprite = pic(240f, 620f) { c ->
    val body = Path().apply {
        moveTo(120f, 12f); cubicTo(192f, 12f, 226f, 78f, 222f, 134f); cubicTo(217f, 196f, 162f, 240f, 120f, 254f)
        cubicTo(78f, 240f, 23f, 196f, 18f, 134f); cubicTo(14f, 78f, 48f, 12f, 120f, 12f); close()
    }
    c.drawPath(Path().apply { moveTo(120f, 262f); cubicTo(150f, 360f, 84f, 440f, 122f, 610f) }, line(argb(.55f, mix(color, Color.WHITE, .6f)), 2.6f))
    c.drawPath(Path().apply { moveTo(120f, 246f); lineTo(104f, 274f); quadTo(120f, 266f, 136f, 274f); close() }, paint(mix(color, Color.BLACK, .22f)))
    c.drawPath(body, paint().apply { shader = RadialGradient(84f, 78f, 190f, intArrayOf(mix(color, Color.WHITE, .62f), mix(color, Color.WHITE, .12f), color, mix(color, Color.BLACK, .34f)), floatArrayOf(0f, .34f, .66f, 1f), Shader.TileMode.CLAMP) })
    c.save(); c.clipPath(body)
    radial(c, 172f, 206f, 80f, argb(.38f, Color.WHITE), argb(0f, Color.WHITE), .8f, .6f)
    c.restore()
    c.save(); c.rotate(28f, 72f, 72f); c.drawOval(54f, 40f, 88f, 104f, paint(argb(.78f, Color.WHITE)).apply { maskFilter = BlurMaskFilter(7f, BlurMaskFilter.Blur.NORMAL) }); c.restore()
}

internal fun heartPath(cx: Float, cy: Float, r: Float) = Path().apply {
    moveTo(cx, cy + r * .92f)
    cubicTo(cx - r * 1.5f, cy - r * .05f, cx - r * .95f, cy - r * 1.05f, cx, cy - r * .38f)
    cubicTo(cx + r * .95f, cy - r * 1.05f, cx + r * 1.5f, cy - r * .05f, cx, cy + r * .92f); close()
}

/** shiny foil heart balloon, 300 x 620 */
internal fun WishArt.foilHeart(light: Int, mid: Int, dark: Int): Sprite = pic(300f, 620f) { c ->
    c.drawPath(Path().apply { moveTo(150f, 262f); cubicTo(180f, 380f, 110f, 440f, 152f, 610f) }, line(argb(.6f, mid), 2.6f))
    val h = heartPath(150f, 146f, 130f)
    c.drawPath(h, paint().apply { shader = LinearGradient(30f, 20f, 260f, 270f, intArrayOf(light, mid, dark, mid, light, dark), floatArrayOf(0f, .28f, .47f, .6f, .74f, 1f), Shader.TileMode.CLAMP) })
    c.save(); c.clipPath(h)
    c.drawPath(heartPath(150f, 146f, 112f), line(argb(.35f, Color.WHITE), 5f))
    for (i in 0 until 14) { val a = i * 2 * PI / 14; c.drawLine((150 + cos(a) * 118).toFloat(), (140 + sin(a) * 118).toFloat(), (150 + cos(a) * 84).toFloat(), (140 + sin(a) * 84).toFloat(), line(argb(.22f, if (i % 2 == 0) Color.WHITE else dark), 5f)) }
    c.restore()
    c.save(); c.rotate(35f, 88f, 92f); c.drawOval(66f, 58f, 108f, 128f, paint(argb(.85f, Color.WHITE)).apply { maskFilter = BlurMaskFilter(10f, BlurMaskFilter.Blur.NORMAL) }); c.restore()
}

/** a line of little flags between two points of the upper edge; w = distance, sag = how deep it hangs */
internal fun WishArt.bunting(w: Float, sag: Float, colors: IntArray, flags: Int): Sprite = pic(w, sag + 130f) { c ->
    fun y(u: Float) = 8f + sag * 4 * u * (1 - u)
    val p = Path().apply { moveTo(0f, 8f); quadTo(w / 2, 8f + 2 * sag, w, 8f) }
    for (i in 0 until flags) {
        val u0 = (i + .12f) / flags; val u1 = (i + .88f) / flags; val um = (u0 + u1) / 2
        val x0 = w * u0; val x1 = w * u1
        val f = Path().apply { moveTo(x0, y(u0)); lineTo(x1, y(u1)); lineTo(w * um, y(um) + (x1 - x0) * 1.12f); close() }
        val col = colors[i % colors.size]
        c.drawPath(f, paint().apply { shader = horz(x0, x1, mix(col, Color.WHITE, .22f), col, mix(col, Color.BLACK, .16f)) })
    }
    c.drawPath(p, line(argb(.9f, Color.WHITE), 5f))
}

/** Birthday cake 620 x 470; the flames are drawn by [flames] so that they can move. */
internal fun WishArt.cake(icing: Int, sponge: Int, plate: Int): Sprite = pic(620f, 470f) { c ->
    c.drawOval(20f, 400f, 600f, 466f, paint().apply { shader = vert(400f, 466f, mix(plate, Color.WHITE, .4f), mix(plate, Color.BLACK, .15f)) })
    fun tier(l: Float, t: Float, r: Float, b: Float, col: Int, seed: Int) {
        c.drawRoundRect(l, t, r, b, 26f, 26f, paint().apply { shader = horz(l, r, mix(col, Color.WHITE, .25f), col, mix(col, Color.BLACK, .16f)) })
        // icing with drops
        val p = Path(); val w = r - l; val n = (w / 46).toInt(); val s = w / n
        p.moveTo(l, t + 34f); p.lineTo(l, t + 16f); p.quadTo(l, t - 10f, l + 28f, t - 10f); p.lineTo(r - 28f, t - 10f); p.quadTo(r, t - 10f, r, t + 16f); p.lineTo(r, t + 34f)
        for (i in n - 1 downTo 0) { val x = l + i * s; val d = 26f + 46f * rnd(i, seed); p.lineTo(x + s, t + 30f); p.cubicTo(x + s, t + 30 + d, x + s * .12f, t + 30 + d, x + s * .12f, t + 30f) }
        p.close()
        c.drawPath(p, paint(argb(.22f, Color.BLACK)).apply { maskFilter = BlurMaskFilter(8f, BlurMaskFilter.Blur.NORMAL) })
        c.drawPath(p, paint().apply { shader = vert(t - 10f, t + 90f, mix(icing, Color.WHITE, .5f), icing) })
        val dots = intArrayOf(hex(0xFFFFD23F), hex(0xFF3DDBFF), hex(0xFF7CF29B), hex(0xFFFFFFFF), hex(0xFFB47BFF))
        for (i in 0 until (w / 13).toInt()) { val x = l + 14 + rnd(i, seed + 3) * (w - 28); val y = t + 70 + rnd(i, seed + 4) * (b - t - 92); c.save(); c.rotate(rnd(i, seed + 5) * 180, x, y); c.drawRoundRect(x - 9, y - 3f, x + 9, y + 3f, 3f, 3f, paint(dots[i % dots.size])); c.restore() }
    }
    tier(70f, 262f, 550f, 432f, sponge, 5)
    tier(150f, 128f, 470f, 272f, mix(sponge, Color.WHITE, .22f), 9)
    val cols = intArrayOf(hex(0xFFFF5D8F), hex(0xFF3DB7FF), hex(0xFFFFC53D), hex(0xFF7ED957), hex(0xFFB47BFF))
    for (i in 0 until 5) {
        val x = 190f + i * 60f; val top = 52f + abs(i - 2) * 8f
        c.drawRoundRect(x - 9, top, x + 9, 122f, 5f, 5f, paint(Color.WHITE))
        c.save(); c.clipRect(x - 9, top, x + 9, 122f)
        for (q in 0 until 7) c.drawLine(x - 16, top + 6 + q * 15f, x + 16, top - 8 + q * 15f, line(cols[i], 6f))
        c.restore()
        c.drawLine(x, top, x, top - 9, line(hex(0xFF40302A), 3f))
    }
}

/** five moving flames for [cake], drawn with the middle of the cake at x, y */
internal fun WishArt.flames(c: Canvas, x: Float, y: Float, t: Float, a: Float) {
    if (a <= 0f) return
    for (i in 0 until 5) {
        val fx = x - 310f + 190f + i * 60f; val fy = y - 235f + 52f + abs(i - 2) * 8f - 24f
        val f = 1f + .10f * wave(t, .31f, i * .37f) + .06f * wave(t, .17f, i * .11f)
        put(c, glow(hex(0xFFFFB84A)), fx, fy - 2, 1.0f * f, .55f * a, add = true)
        put(c, flame, fx + 1.5f * wave(t, .4f, i * .2f), fy, a * f, a)
    }
}
private val flameCache = java.util.WeakHashMap<WishArt, Sprite>()
private val WishArt.flame: Sprite get() = flameCache.getOrPut(this) {
    pic(44f, 64f) { c ->
        fun drop(cx: Float, top: Float, bottom: Float, w: Float) = Path().apply { moveTo(cx, top); cubicTo(cx + w * .3f, top + (bottom - top) * .35f, cx + w, bottom - (bottom - top) * .3f, cx, bottom); cubicTo(cx - w, bottom - (bottom - top) * .3f, cx - w * .3f, top + (bottom - top) * .35f, cx, top); close() }
        c.drawPath(drop(22f, 2f, 62f, 24f), paint().apply { shader = vert(2f, 62f, hex(0xFFFF7A1F), hex(0xFFFFB52E), hex(0xFFFFE27A)) })
        c.drawPath(drop(22f, 24f, 60f, 13f), paint(hex(0xFFFFFBE0)))
    }
}

/** gift box 460 x 380 and its lid 520 x 250 (with the bow) */
internal fun WishArt.giftBox(col: Int, ribbon: Int): Pair<Sprite, Sprite> {
    val box = pic(460f, 380f) { c ->
        c.drawRoundRect(10f, 0f, 450f, 376f, 16f, 16f, paint().apply { shader = horz(10f, 450f, mix(col, Color.WHITE, .22f), col, mix(col, Color.BLACK, .22f)) })
        for (i in 0 until 40) { val x = 30 + rnd(i, 3) * 400; val y = 30 + rnd(i, 4) * 330; c.drawCircle(x, y, 9f, paint(argb(.20f, Color.WHITE))) }
        c.drawRect(190f, 0f, 270f, 376f, paint().apply { shader = horz(190f, 270f, mix(ribbon, Color.WHITE, .4f), ribbon, mix(ribbon, Color.BLACK, .12f)) })
        c.drawRect(10f, 0f, 450f, 34f, paint().apply { shader = vert(0f, 34f, argb(.35f, Color.BLACK), argb(0f, Color.BLACK)) })
    }
    val lid = pic(520f, 250f) { c ->
        val shade = paint().apply { shader = vert(20f, 170f, mix(ribbon, Color.WHITE, .45f), ribbon, mix(ribbon, Color.BLACK, .2f)) }
        fun loop(s: Float) = Path().apply { moveTo(260f, 150f); cubicTo(260f + s * 60, 20f, 260f + s * 220, 0f, 260f + s * 190, 86f); cubicTo(260f + s * 176, 140f, 260f + s * 90, 156f, 260f, 150f); close() }
        for (s in listOf(-1f, 1f)) { c.drawPath(loop(s), shade); c.drawPath(Path().apply { moveTo(260f + s * 26, 134f); cubicTo(260f + s * 80, 56f, 260f + s * 170, 50f, 260f + s * 150, 90f); cubicTo(260f + s * 138, 118f, 260f + s * 80, 136f, 260f + s * 26, 134f); close() }, paint(argb(.28f, mix(ribbon, Color.BLACK, .6f)))) }
        c.drawRoundRect(8f, 150f, 512f, 246f, 16f, 16f, paint().apply { shader = horz(8f, 512f, mix(col, Color.WHITE, .34f), mix(col, Color.WHITE, .06f), mix(col, Color.BLACK, .16f)) })
        c.drawRect(216f, 150f, 304f, 246f, paint().apply { shader = horz(216f, 304f, mix(ribbon, Color.WHITE, .5f), ribbon, mix(ribbon, Color.BLACK, .1f)) })
        c.drawOval(226f, 116f, 294f, 176f, paint().apply { shader = vert(116f, 176f, mix(ribbon, Color.WHITE, .5f), mix(ribbon, Color.BLACK, .12f)) })
    }
    return box to lid
}

/** party popper pointing up and to the right, 260 x 260; its mouth is at the upper right corner */
internal fun WishArt.popper(a: Int, b: Int): Sprite = pic(260f, 260f) { c ->
    val cone = Path().apply { moveTo(18f, 242f); lineTo(118f, 62f); lineTo(198f, 142f); close() }
    c.save(); c.clipPath(cone); c.drawColor(a)
    for (i in 0 until 5) { val o = 26f + i * 58f; c.drawLine(o - 40, 260f - o - 90, o + 90, 260f - o + 40, line(b, 24f)) }
    c.drawPath(cone, paint().apply { shader = LinearGradient(60f, 130f, 140f, 210f, intArrayOf(argb(.35f, Color.WHITE), 0, argb(.30f, Color.BLACK)), null, Shader.TileMode.CLAMP) })
    c.restore()
    c.save(); c.rotate(45f, 158f, 102f); c.drawOval(98f, 80f, 218f, 124f, paint(mix(a, Color.BLACK, .35f))); c.drawOval(98f, 80f, 218f, 124f, line(Color.WHITE, 7f)); c.restore()
}

/** ribbon for a name: w = width of the letters */
internal fun WishArt.ribbon(w: Float, h: Float, col: Int): Sprite {
    val full = w + 250f
    return pic(full, h + 60f) { c ->
        val dark = mix(col, Color.BLACK, .32f)
        for (s in listOf(0, 1)) {
            c.save(); if (s == 1) c.scale(-1f, 1f, full / 2, 0f)
            c.drawPath(Path().apply { moveTo(6f, 48f); lineTo(118f, 48f); lineTo(118f, h + 48f); lineTo(6f, h + 48f); lineTo(46f, h / 2 + 48f); close() }, paint().apply { shader = horz(6f, 118f, mix(col, Color.BLACK, .08f), mix(col, Color.BLACK, .22f)) })
            c.drawPath(Path().apply { moveTo(72f, h + 8f); lineTo(118f, h + 8f); lineTo(118f, h + 48f); close() }, paint(dark))
            c.restore()
        }
        c.drawRoundRect(72f, 8f, full - 72f, h + 10f, 10f, 10f, paint(argb(.25f, Color.BLACK)).apply { maskFilter = BlurMaskFilter(10f, BlurMaskFilter.Blur.NORMAL) })
        c.drawRoundRect(72f, 6f, full - 72f, h + 8f, 8f, 8f, paint().apply { shader = vert(6f, h + 8f, mix(col, Color.WHITE, .22f), col, mix(col, Color.BLACK, .06f)) })
        c.drawLine(86f, 20f, full - 86f, 20f, line(argb(.45f, Color.WHITE), 3f)); c.drawLine(86f, h - 6f, full - 86f, h - 6f, line(argb(.35f, Color.WHITE), 3f))
    }
}

// ------------------------------------------------------------------------------------------------ night, Eid, Jumma

/** paper sky lantern with its light, 300 x 340 */
internal fun WishArt.skyLantern(): Sprite = pic(300f, 340f) { c ->
    radial(c, 150f, 190f, 148f, argb(.62f, hex(0xFFFF9A3C)), argb(0f, hex(0xFFFF7A2C)))
    val p = Path().apply { moveTo(96f, 104f); cubicTo(98f, 70f, 202f, 70f, 204f, 104f); lineTo(190f, 238f); quadTo(150f, 252f, 110f, 238f); close() }
    c.drawPath(p, paint().apply { shader = vert(78f, 246f, hex(0xFFC4501E), hex(0xFFF07F2A), hex(0xFFFFB347), hex(0xFFFFF0B0)) })
    c.save(); c.clipPath(p)
    radial(c, 150f, 232f, 84f, argb(.95f, hex(0xFFFFFBE2)), argb(0f, hex(0xFFFFD97A)), 1f, .9f)
    c.drawRect(90f, 60f, 210f, 250f, paint().apply { shader = horz(94f, 206f, argb(.34f, hex(0xFF7A1F0A)), 0, 0, argb(.38f, hex(0xFF7A1F0A))) })
    for (x in floatArrayOf(126f, 174f)) c.drawLine(x, 74f, lerp(x, 150f, .16f), 250f, line(argb(.22f, hex(0xFF8A2A0A)), 2.4f))
    c.restore()
    c.drawPath(Path().apply { moveTo(110f, 238f); quadTo(150f, 252f, 190f, 238f) }, line(hex(0xFF8A3B12), 4f))
}

/** golden Eid lantern on a chain; hangs from the middle of its upper edge. chain = length above the lantern */
internal fun WishArt.fanous(chain: Float, light: Int = hex(0xFFFFB84A)): Sprite = pic(260f, chain + 400f) { c ->
    val gold = intArrayOf(hex(0xFFFFF0B8), hex(0xFFE3B04B), hex(0xFFA06A16), hex(0xFFF0C868))
    val gp = paint().apply { shader = horz(60f, 200f, *gold) }
    fun gl(w: Float) = line(0, w).apply { color = Color.WHITE; shader = horz(60f, 200f, *gold) }
    var y = 0f; while (y < chain) { c.drawOval(126f, y, 134f, y + 13f, line(hex(0xFFD9A441), 2.6f)); y += 11f }
    c.save(); c.translate(0f, chain)
    radial(c, 130f, 215f, 130f, argb(.55f, light), argb(0f, light))
    c.drawCircle(130f, 16f, 14f, gl(5f))
    c.drawPath(Path().apply { moveTo(130f, 30f); cubicTo(136f, 58f, 184f, 74f, 190f, 118f); lineTo(70f, 118f); cubicTo(76f, 74f, 124f, 58f, 130f, 30f); close() }, gp)
    c.drawRoundRect(56f, 116f, 204f, 134f, 7f, 7f, gp)
    val body = Path().apply { moveTo(66f, 134f); lineTo(194f, 134f); lineTo(208f, 200f); lineTo(182f, 292f); lineTo(78f, 292f); lineTo(52f, 200f); close() }
    c.drawPath(body, paint().apply { shader = RadialGradient(130f, 222f, 120f, intArrayOf(hex(0xFFFFFBE0), hex(0xFFFFDC82), light, mix(light, hex(0xFF9A3A08), .55f)), floatArrayOf(0f, .28f, .6f, 1f), Shader.TileMode.CLAMP) })
    c.drawPath(body, gl(6f))
    for (x in floatArrayOf(100f, 160f)) c.drawPath(Path().apply { moveTo(x, 134f); lineTo(lerp(130f, x, 1.35f), 200f); lineTo(lerp(130f, x, .92f), 292f) }, gl(4f))
    // pointed windows
    for (x in floatArrayOf(130f)) c.drawPath(Path().apply { moveTo(x - 18, 276f); lineTo(x - 18, 206f); quadTo(x - 16, 176f, x, 160f); quadTo(x + 16, 176f, x + 18, 206f); lineTo(x + 18, 276f); close() }, gl(3f))
    c.drawLine(52f, 200f, 208f, 200f, gl(3f))
    c.drawRoundRect(70f, 290f, 190f, 306f, 7f, 7f, gp)
    c.drawPath(Path().apply { moveTo(84f, 306f); lineTo(176f, 306f); quadTo(164f, 336f, 130f, 344f); quadTo(96f, 336f, 84f, 306f); close() }, gp)
    c.drawCircle(130f, 354f, 9f, gp); c.drawLine(130f, 362f, 130f, 392f, gl(4f))
    c.restore()
}

internal fun crescentPath(cx: Float, cy: Float, r: Float, thin: Float = .78f, dx: Float = .36f, dy: Float = -.12f) = Path().apply {
    addCircle(cx, cy, r, Path.Direction.CW)
    val cut = Path().apply { addCircle(cx + r * dx, cy + r * dy, r * thin, Path.Direction.CW) }
    op(cut, Path.Op.DIFFERENCE)
}

internal fun starPath(cx: Float, cy: Float, r: Float, points: Int = 5, inner: Float = .42f, turn: Float = -90f) = Path().apply {
    for (i in 0 until points * 2) { val a = (turn + i * 180f / points) * PI / 180; val q = if (i % 2 == 0) r else r * inner; val x = (cx + cos(a) * q).toFloat(); val y = (cy + sin(a) * q).toFloat(); if (i == 0) moveTo(x, y) else lineTo(x, y) }
    close()
}

private fun onion(cx: Float, base: Float, w: Float, h: Float) = Path().apply {
    moveTo(cx - w * .42f, base); cubicTo(cx - w * .72f, base - h * .42f, cx - w * .30f, base - h * .66f, cx, base - h)
    cubicTo(cx + w * .30f, base - h * .66f, cx + w * .72f, base - h * .42f, cx + w * .42f, base); close()
}

/** mosque 1080 x 560 standing on its lower edge. lit = colour of the light in the windows (0 = none) */
internal fun WishArt.mosque(top: Int, bottom: Int, lit: Int, edge: Int = 0): Sprite = pic(W, 560f) { c ->
    val p = paint().apply { shader = vert(40f, 560f, top, bottom) }
    val e = if (edge != 0) line(edge, 2.4f) else null
    fun add(path: Path) { c.drawPath(path, p); e?.let { c.drawPath(path, it) } }
    fun rect(l: Float, t: Float, r: Float, b: Float) = add(Path().apply { addRect(l, t, r, b, Path.Direction.CW) })
    fun tip(x: Float, y: Float, s: Float) { c.drawLine(x, y, x, y - s, line(top, 4f)); c.drawPath(crescentPath(x, y - s - 9f, 11f, .8f, .4f, -.25f), paint(if (lit != 0) lit else top)) }
    fun window(x: Float, y: Float, w: Float, h: Float) { if (lit != 0) c.drawPath(Path().apply { moveTo(x - w / 2, y); lineTo(x - w / 2, y - h * .6f); quadTo(x - w / 2, y - h * .86f, x, y - h); quadTo(x + w / 2, y - h * .86f, x + w / 2, y - h * .6f); lineTo(x + w / 2, y); close() }, paint().apply { shader = vert(y - h, y, mix(lit, Color.WHITE, .45f), lit) }) }
    fun minaret(x: Float, h: Float, w: Float) {
        rect(x - w / 2, 560f - h, x + w / 2, 560f)
        rect(x - w * .82f, 560f - h * .72f, x + w * .82f, 560f - h * .72f + 12f); rect(x - w * .82f, 560f - h, x + w * .82f, 560f - h + 11f)
        add(onion(x, 560f - h, w * 1.05f, w * 1.6f)); tip(x, 560f - h - w * 1.5f, 14f)
        window(x, 560f - h * .80f, w * .36f, 30f); window(x, 560f - h * .50f, w * .36f, 30f)
    }
    minaret(96f, 372f, 40f); minaret(984f, 372f, 40f); minaret(286f, 446f, 46f); minaret(794f, 446f, 46f)
    for (x in floatArrayOf(190f, 890f)) { rect(x - 78f, 430f, x + 78f, 560f); add(onion(x, 432f, 130f, 104f)); tip(x, 334f, 14f); window(x - 34f, 536f, 30f, 66f); window(x + 34f, 536f, 30f, 66f) }
    for (x in floatArrayOf(388f, 692f)) { rect(x - 66f, 384f, x + 66f, 560f); add(onion(x, 386f, 112f, 92f)); tip(x, 300f, 14f); window(x, 530f, 44f, 96f) }
    rect(430f, 340f, 650f, 560f); add(onion(540f, 342f, 250f, 214f)); tip(540f, 134f, 24f)
    for (i in 0 until 5) window(460f + i * 40f, 386f, 18f, 32f)
    window(540f, 560f, 86f, 146f); window(462f, 540f, 34f, 82f); window(618f, 540f, 34f, 82f)
    c.drawRect(0f, 520f, W, 560f, p)
}

/** faint pattern of eight-pointed stars */
internal fun WishArt.starPattern(c: Canvas, w: Float, h: Float, color: Int, step: Float = 150f) {
    val p = line(color, 2.2f)
    var y = 0f; var r = 0
    while (y < h + step) { var x = if (r % 2 == 0) 0f else step / 2; while (x < w + step) { val q = step * .34f
        c.drawPath(starPath(x, y, q, 8, .765f), p); c.drawPath(starPath(x, y, q * .5f, 8, .765f), p)
        c.drawLine(x + q, y, x + step - q, y, p); x += step }; y += step / 2; r++ }
}

// ------------------------------------------------------------------------------------------------ flowers

internal fun leaf(c: Canvas, x: Float, y: Float, len: Float, angle: Float, col: Int) {
    c.save(); c.translate(x, y); c.rotate(angle)
    val p = Path().apply { moveTo(0f, 0f); cubicTo(len * .3f, -len * .34f, len * .75f, -len * .24f, len, 0f); cubicTo(len * .75f, len * .24f, len * .3f, len * .34f, 0f, 0f); close() }
    c.drawPath(p, paint().apply { shader = LinearGradient(0f, -len * .3f, 0f, len * .3f, mix(col, Color.WHITE, .30f), mix(col, Color.BLACK, .25f), Shader.TileMode.CLAMP) })
    c.drawLine(len * .05f, 0f, len * .9f, 0f, line(argb(.35f, Color.WHITE), max(1f, len * .018f)))
    c.restore()
}

/** a rose seen from above */
internal fun rose(c: Canvas, x: Float, y: Float, r: Float, col: Int, seed: Int = 1) {
    val dark = mix(col, hex(0xFF4A0418), .55f); val light = mix(col, Color.WHITE, .42f)
    c.drawCircle(x + r * .04f, y + r * .08f, r * .98f, paint(argb(.20f, hex(0xFF3A0A14))).apply { maskFilter = BlurMaskFilter(max(1f, r * .12f), BlurMaskFilter.Blur.NORMAL) })
    val rings = intArrayOf(7, 6, 5, 4, 3)
    for ((j, n) in rings.withIndex()) {
        val rr = r * (1f - j * .185f)
        for (i in 0 until n) {
            val a = i * 360f / n + j * 31f + rnd(i + j * 10, seed) * 16f
            c.save(); c.translate(x, y); c.rotate(a)
            val w = rr * (if (j < 2) .70f else .78f)
            val p = Path().apply { moveTo(-w * .22f, -rr * .12f); cubicTo(-w * 1.02f, -rr * .42f, -w * .66f, -rr * 1.04f, 0f, -rr); cubicTo(w * .66f, -rr * 1.04f, w * 1.02f, -rr * .42f, w * .22f, -rr * .12f); close() }
            c.drawPath(p, paint(argb(.34f, dark)).apply { maskFilter = BlurMaskFilter(max(.8f, r * .05f), BlurMaskFilter.Blur.NORMAL) })
            c.drawPath(p, paint().apply { shader = LinearGradient(0f, -rr, 0f, -rr * .15f, intArrayOf(light, mix(col, light, .35f), mix(col, dark, .25f + j * .10f), dark), floatArrayOf(0f, .22f, .62f, 1f), Shader.TileMode.CLAMP) })
            c.drawPath(Path().apply { moveTo(-w * .62f, -rr * .80f); quadTo(0f, -rr * 1.10f, w * .62f, -rr * .80f) }, line(argb(.45f, mix(col, Color.WHITE, .75f)), max(1f, r * .018f)))
            c.restore()
        }
    }
    c.drawCircle(x, y, r * .15f, paint().apply { shader = RadialGradient(x, y, r * .16f, mix(dark, Color.BLACK, .1f), mix(col, dark, .5f), Shader.TileMode.CLAMP) })
    val sp = Path(); for (i in 0..26) { val a = i * .42; val q = r * .02f + r * .0068f * i; val px = (x + cos(a) * q).toFloat(); val py = (y + sin(a) * q).toFloat(); if (i == 0) sp.moveTo(px, py) else sp.lineTo(px, py) }
    c.drawPath(sp, line(argb(.6f, light), max(1f, r * .02f)))
}

/** one petal, 90 x 90 */
internal fun WishArt.petal(col: Int): Sprite = pic(90f, 90f) { c ->
    val p = Path().apply { moveTo(45f, 84f); cubicTo(2f, 62f, 6f, 10f, 40f, 12f); quadTo(46f, 18f, 52f, 11f); cubicTo(86f, 12f, 88f, 62f, 45f, 84f); close() }
    c.drawPath(p, paint().apply { shader = LinearGradient(20f, 8f, 60f, 86f, intArrayOf(mix(col, Color.WHITE, .55f), col, mix(col, hex(0xFF6A0A24), .35f)), null, Shader.TileMode.CLAMP) })
    c.drawPath(Path().apply { moveTo(45f, 80f); quadTo(44f, 50f, 46f, 22f) }, line(argb(.25f, Color.WHITE), 1.6f))
}

// ------------------------------------------------------------------------------------------------ glitter

/** Small shiny dust that gets thicker towards an edge. y0 = the edge, depth = how far it reaches (negative = upwards) */
internal fun glitterDust(c: Canvas, y0: Float, depth: Float, n: Int, colors: IntArray, seed: Int, w: Float = W) {
    val r = Random(seed.toLong()); val p = paint()
    for (i in 0 until n) {
        val d = abs(r.nextGaussian()).toFloat() * depth * .5f
        val col = colors[r.nextInt(colors.size)]; val a = .25f + .75f * r.nextFloat()
        p.color = argb(a * (1 - clamp01(abs(d / depth)) * .6f), if (r.nextFloat() < .10f) Color.WHITE else col)
        val s = 1.1f + 2.6f * r.nextFloat() * r.nextFloat()
        c.drawCircle(r.nextFloat() * w, y0 + d, s, p)
    }
}

/** tile that looks like glued glitter, used as paint for big numbers */
internal fun glitterTile(colors: IntArray, seed: Int = 4): Bitmap {
    val n = 220; val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(colors[colors.size / 2])
    val r = Random(seed.toLong()); val p = paint()
    repeat(9000) { val v = r.nextFloat(); p.color = if (v > .955f) Color.WHITE else mix(colors[r.nextInt(colors.size)], if (v < .3f) Color.BLACK else Color.WHITE, if (v < .3f) .28f else .10f * v); val s = .8f + 1.5f * r.nextFloat(); c.drawCircle(r.nextFloat() * n, r.nextFloat() * n, s, p) }
    return b
}

internal fun roundRectPath(r: RectF, rad: Float) = Path().apply { addRoundRect(r, rad, rad, Path.Direction.CW) }
