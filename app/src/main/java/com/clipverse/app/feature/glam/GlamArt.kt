package com.clipverse.app.feature.glam

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/*
 * ClipVerse's own drawings for the Glam Camera: jewellery, masks and the small pictures of the looks.
 * All of it is drawn by code, so it is sharp in every size and needs no picture files.
 */
object GlamArt {
    /** how much bigger than the hidden part of the picture the mask is drawn */
    fun maskScale(id: String): Float = when (id) { "flowers" -> 1.32f; "gold" -> 1.06f; "kitty" -> 1.30f; "panda" -> 1.26f; "butterfly" -> 1.34f; "heart" -> 1.24f; else -> 1.1f }

    fun bitmap(id: String): Bitmap {
        val mask = HideStyle.entries.any { it.sprite == id }
        val w = if (mask) 1024 else 256; val h = if (mask) 1024 else if (id.startsWith("nath")) 256 else 512
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b -> val c = Canvas(b); if (mask) { c.scale(w / 1000f, h / 1000f); mask(c, id) } else jewel(c, id) }
    }

    // ---------------------------------------------------------------- small helpers

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private fun line(color: Int, w: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.STROKE; strokeWidth = w; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private fun radial(x: Float, y: Float, r: Float, vararg c: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(x, y, r, c, null, Shader.TileMode.CLAMP) }
    private fun linear(x0: Float, y0: Float, x1: Float, y1: Float, vararg c: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(x0, y0, x1, y1, c, null, Shader.TileMode.CLAMP) }
    private fun a(color: Int, alpha: Int) = (color and 0xFFFFFF) or (alpha shl 24)
    private fun mix(p: Int, q: Int, t: Float): Int {
        fun m(s: Int) = (((p shr s) and 255) + ((((q shr s) and 255) - ((p shr s) and 255)) * t)).toInt()
        return (255 shl 24) or (m(16) shl 16) or (m(8) shl 8) or m(0)
    }
    private fun c(rgb: Int) = rgb or (255 shl 24)

    private class Metal(val hi: Int, val light: Int, val mid: Int, val dark: Int, val line: Int)
    private val gold = Metal(c(0xFFF6D0), c(0xF7D77E), c(0xD29A32), c(0x8F5C12), c(0x5E390A))
    private val silver = Metal(c(0xFFFFFF), c(0xE8EBF0), c(0xAEB4BF), c(0x6A707C), c(0x3F444E))

    private fun pearl(cv: Canvas, x: Float, y: Float, r: Float, tint: Int = c(0xFBF4EA)) {
        cv.drawCircle(x, y, r, radial(x - r * .30f, y - r * .35f, r * 1.45f, c(0xFFFFFF), tint, c(0xCDBBA2), c(0x9A8468)))
        cv.drawCircle(x - r * .34f, y - r * .38f, r * .22f, fill(a(0xFFFFFF, 235)))
    }
    private fun bead(cv: Canvas, x: Float, y: Float, r: Float, m: Metal) {
        cv.drawCircle(x, y, r, radial(x - r * .35f, y - r * .35f, r * 1.5f, m.hi, m.light, m.mid, m.dark))
    }
    private fun gem(cv: Canvas, x: Float, y: Float, r: Float, rgb: Int, m: Metal) {
        cv.drawCircle(x, y, r * 1.26f, radial(x - r * .4f, y - r * .4f, r * 1.9f, m.hi, m.light, m.mid, m.dark))
        val g = c(rgb)
        cv.drawCircle(x, y, r, radial(x - r * .25f, y - r * .3f, r * 1.35f, mix(g, c(0xFFFFFF), .55f), g, mix(g, c(0x000000), .55f)))
        // cut
        val p = line(a(0xFFFFFF, 70), r * .07f)
        for (i in 0 until 6) { val t = PI * i / 3; cv.drawLine(x, y, x + cos(t).toFloat() * r * .92f, y + sin(t).toFloat() * r * .92f, p) }
        cv.drawCircle(x - r * .32f, y - r * .36f, r * .20f, fill(a(0xFFFFFF, 220)))
        cv.drawCircle(x + r * .30f, y + r * .34f, r * .10f, fill(a(0xFFFFFF, 120)))
    }
    /** a round ornament: petals of metal with a stone in the middle */
    private fun rosette(cv: Canvas, x: Float, y: Float, r: Float, rgb: Int, m: Metal, petals: Int = 8) {
        for (i in 0 until petals) {
            val t = 2 * PI * i / petals; val px = x + cos(t).toFloat() * r * .66f; val py = y + sin(t).toFloat() * r * .66f
            cv.drawCircle(px, py, r * .34f, radial(px - r * .12f, py - r * .14f, r * .52f, m.hi, m.light, m.mid, m.dark))
            cv.drawCircle(px, py, r * .13f, fill(a(rgb, 235)))
        }
        gem(cv, x, y, r * .40f, rgb, m)
    }
    private fun chain(cv: Canvas, x: Float, y0: Float, y1: Float, r: Float, m: Metal) {
        var y = y0; var k = 0
        while (y < y1) {
            if (k % 2 == 0) cv.drawOval(RectF(x - r * .72f, y, x + r * .72f, y + r * 2.1f), line(m.mid, r * .55f).apply { shader = LinearGradient(x - r, y, x + r, y + r * 2, m.hi, m.dark, Shader.TileMode.CLAMP) })
            else cv.drawLine(x, y + r * .1f, x, y + r * 1.8f, line(m.light, r * .6f))
            y += r * 1.62f; k++
        }
    }

    // ---------------------------------------------------------------- jewellery (256 x 512, nose ring 256 x 256)

    private fun jewel(cv: Canvas, id: String) {
        when (id) {
            "jhumka_ruby" -> jhumka(cv, 0xC4122F, gold)
            "jhumka_emerald" -> jhumka(cv, 0x0E8A55, gold)
            "jhumka_silver" -> jhumka(cv, 0x3E6FB8, silver)
            "chandbali" -> chandbali(cv, 0x2D9C8A, gold)
            "ear_flower" -> earFlower(cv)
            "tikka_ruby" -> tikka(cv, 0xC4122F, gold)
            "tikka_emerald" -> tikka(cv, 0x0E8A55, gold)
            "tikka_chand" -> tikkaChand(cv, 0x2D9C8A, gold)
            "tikka_flower" -> tikkaFlower(cv)
            "nath_gold" -> nath(cv, gold)
        }
    }

    private fun jhumka(cv: Canvas, rgb: Int, m: Metal) {
        val x = 128f
        cv.drawLine(x, 14f, x, 40f, line(m.mid, 6f))
        rosette(cv, x, 78f, 56f, rgb, m, 9)
        // small drop between the stud and the bell
        bead(cv, x, 146f, 11f, m); chain(cv, x, 150f, 178f, 6f, m); bead(cv, x, 186f, 13f, m)
        // the bell
        val top = 192f; val bottom = 340f; val half = 104f
        val bell = Path().apply {
            moveTo(x - 20f, top); cubicTo(x - 62f, top + 12f, x - half + 6f, top + 62f, x - half, bottom)
            quadTo(x, bottom + 34f, x + half, bottom); cubicTo(x + half - 6f, top + 62f, x + 62f, top + 12f, x + 20f, top)
            quadTo(x, top - 10f, x - 20f, top); close()
        }
        cv.drawPath(bell, linear(x - half, 0f, x + half, 0f, m.dark, m.mid, m.light, m.hi, m.light, m.mid, m.dark))
        cv.save(); cv.clipPath(bell)
        // engraving
        for (i in -3..3) {
            val p = Path().apply { moveTo(x + i * 5f, top - 4f); cubicTo(x + i * 20f, top + 40f, x + i * 30f, top + 90f, x + i * 34f, bottom + 30f) }
            cv.drawPath(p, line(a(m.line, 95), 3f)); cv.drawPath(p.apply { offset(2.6f, 0f) }, line(a(m.hi, 110), 1.8f))
        }
        for (r in 0..1) { val y = top + 48f + r * 46f; val p = Path().apply { moveTo(x - 110f, y); quadTo(x, y + 30f, x + 110f, y) }; cv.drawPath(p, line(a(m.line, 110), 3.4f)); cv.drawPath(p.apply { offset(0f, 3f) }, line(a(m.hi, 130), 2f)) }
        cv.drawPath(bell, linear(0f, top, 0f, bottom + 20f, a(0xFFFFFF, 60), a(0xFFFFFF, 0), a(0x000000, 70)))
        cv.restore()
        // stones around the bell
        for (i in -3..3) { val px = x + i * 27f; val py = bottom - 40f + 16f * (1f - (i * i) / 9f); gem(cv, px, py, 8.6f, rgb, m) }
        // rim
        for (i in 0..18) { val t = i / 18f; val px = x - half + 2f + (2 * half - 4f) * t; val k = (t - .5f) * 2f; bead(cv, px, bottom + 17f * (1f - k * k) - 1f, 7.4f, m) }
        // pearls hanging from the rim
        for (i in 0..8) {
            val t = i / 8f; val px = x - half + 9f + (2 * half - 18f) * t; val k = (t - .5f) * 2f; val y = bottom + 17f * (1f - k * k) + 5f; val l = 20f + 16f * (1f - k * k)
            cv.drawLine(px, y, px, y + l, line(m.mid, 3f)); pearl(cv, px, y + l + 9f, 10.5f)
        }
        // the clapper
        cv.drawLine(x, bottom + 40f, x, bottom + 84f, line(m.mid, 4f)); bead(cv, x, bottom + 84f, 9f, m); gem(cv, x, bottom + 110f, 15f, rgb, m); pearl(cv, x, bottom + 142f, 12f)
    }

    private fun chandbali(cv: Canvas, rgb: Int, m: Metal) {
        val x = 128f
        cv.drawLine(x, 14f, x, 40f, line(m.mid, 6f)); rosette(cv, x, 74f, 50f, rgb, m, 8); bead(cv, x, 134f, 10f, m)
        // the moon
        val cy = 232f; val r = 108f
        val moon = Path().apply { addCircle(x, cy, r, Path.Direction.CW); fillType = Path.FillType.EVEN_ODD; addCircle(x, cy - 34f, r * .72f, Path.Direction.CW) }
        cv.drawPath(moon, linear(x - r, cy - r, x + r, cy + r, m.hi, m.light, m.mid, m.light, m.dark))
        cv.drawPath(moon, line(m.dark, 3f))
        for (i in 0..12) { val t = PI * (.03 + .94 * i / 12); val px = x + cos(t).toFloat() * r * .84f; val py = cy + sin(t).toFloat() * r * .84f; if (i % 2 == 0) gem(cv, px, py, 8.5f, rgb, m) else pearl(cv, px, py, 8f) }
        // inside the moon
        chain(cv, x, 142f, 176f, 6f, m); rosette(cv, x, 204f, 32f, rgb, m, 7); pearl(cv, x, 246f, 10f)
        for (i in 0..18) { val t = PI * (-.04 + 1.08 * i / 18); bead(cv, x + cos(t).toFloat() * (r + 4f), cy + sin(t).toFloat() * (r + 4f), 6.2f, m) }
        // pearls hanging from the moon
        for (i in 0..10) {
            val t = PI * (.10 + .80 * i / 10); val px = x + cos(t).toFloat() * (r + 8f); val py = cy + sin(t).toFloat() * (r + 8f); val l = 14f + 26f * sin(t).toFloat() * sin(t).toFloat()
            cv.drawLine(px, py, px, py + l, line(m.mid, 2.8f)); bead(cv, px, py + l, 5f, m); pearl(cv, px, py + l + 13f, 10f)
        }
        gem(cv, x, cy + r + 78f, 12f, rgb, m); pearl(cv, x, cy + r + 104f, 11f)
    }

    private fun tikka(cv: Canvas, rgb: Int, m: Metal) {
        val x = 128f; val py = 379f
        chain(cv, x, 0f, 300f, 8f, m)
        for (y in floatArrayOf(60f, 140f, 220f)) { pearl(cv, x, y, 11f); bead(cv, x, y - 15f, 5f, m); bead(cv, x, y + 15f, 5f, m) }
        bead(cv, x, 306f, 11f, m)
        // pendant
        rosette(cv, x, py, 66f, rgb, m, 10)
        for (i in 0 until 20) { val t = 2 * PI * i / 20; bead(cv, x + cos(t).toFloat() * 70f, py + sin(t).toFloat() * 70f, 6.5f, m) }
        for (i in -2..2) {
            val t = PI / 2 + i * .34; val qx = x + cos(t).toFloat() * 76f; val qy = py + sin(t).toFloat() * 76f; val l = 14f + 8f * (2 - kotlin.math.abs(i))
            cv.drawLine(qx, qy, qx, qy + l, line(m.mid, 3f)); pearl(cv, qx, qy + l + 8f, 9.5f)
        }
    }

    private fun tikkaChand(cv: Canvas, rgb: Int, m: Metal) {
        val x = 128f; val py = 372f; val r = 62f
        chain(cv, x, 0f, 296f, 8f, m)
        for (y in floatArrayOf(50f, 110f, 170f, 230f)) pearl(cv, x, y, 9.5f)
        bead(cv, x, 300f, 10f, m)
        val moon = Path().apply { addCircle(x, py, r, Path.Direction.CW); fillType = Path.FillType.EVEN_ODD; addCircle(x, py - 20f, r * .72f, Path.Direction.CW) }
        cv.drawPath(moon, linear(x - r, py - r, x + r, py + r, m.hi, m.light, m.mid, m.light, m.dark)); cv.drawPath(moon, line(m.dark, 2.4f))
        for (i in 0..8) { val t = PI * (.05 + .90 * i / 8); pearl(cv, x + cos(t).toFloat() * r * .85f, py + sin(t).toFloat() * r * .85f, 5.6f) }
        rosette(cv, x, py - 16f, 26f, rgb, m, 7)
        for (i in -2..2) { val t = PI / 2 + i * .40; val qx = x + cos(t).toFloat() * (r + 4f); val qy = py + sin(t).toFloat() * (r + 4f); val l = 12f + 9f * (2 - kotlin.math.abs(i)); cv.drawLine(qx, qy, qx, qy + l, line(m.mid, 2.6f)); pearl(cv, qx, qy + l + 8f, 9f) }
    }

    private fun nath(cv: Canvas, m: Metal) {
        val x = 128f; val y = 120f; val r = 92f
        cv.drawCircle(x, y, r, line(m.mid, 17f).apply { shader = LinearGradient(x - r, y - r, x + r, y + r, intArrayOf(m.hi, m.light, m.mid, m.dark, m.light), null, Shader.TileMode.CLAMP) })
        for (i in 0..6) { val t = PI * (.22 + .56 * i / 6); val px = x + cos(t).toFloat() * r; val py = y + sin(t).toFloat() * r; if (i % 2 == 0) pearl(cv, px, py, 13f) else gem(cv, px, py, 9f, 0xC4122F, m) }
        pearl(cv, x, y + r + 21f, 10f)
    }

    // ---------------------------------------------------------------- flowers

    /** one flower seen from the front; [kind] 0 = rose, 1 = daisy, 2 = marigold, 3 = jasmine */
    private fun flower(cv: Canvas, x: Float, y: Float, r: Float, kind: Int, rgb: Int, turn: Float) {
        cv.save(); cv.translate(x, y); cv.rotate(turn)
        val col = c(rgb); val dark = mix(col, c(0x3A0A20), .42f); val light = mix(col, c(0xFFFFFF), .48f)
        when (kind) {
            0 -> {
                for ((ring, n) in listOf(7, 6, 5, 4).withIndex()) {
                    val rr = r * (1f - ring * .23f); val pr = rr * .56f
                    for (i in 0 until n) {
                        val t = 2 * PI * i / n + ring * .5; val px = cos(t).toFloat() * rr * .52f; val py = sin(t).toFloat() * rr * .52f
                        cv.drawCircle(px, py, pr, radial(px + cos(t).toFloat() * pr * .55f, py + sin(t).toFloat() * pr * .55f, pr * 1.7f, light, mix(col, light, .25f), dark))
                    }
                }
                cv.drawCircle(0f, 0f, r * .20f, radial(-r * .05f, -r * .05f, r * .28f, col, dark))
                val s = Path().apply { moveTo(r * .02f, 0f); for (i in 0..26) { val t = i * .42; val q = r * (.02f + i * .0072f); lineTo(cos(t).toFloat() * q, sin(t).toFloat() * q) } }
                cv.drawPath(s, line(a(dark, 190), r * .028f))
            }
            1 -> {
                val n = 13
                for (i in 0 until n) {
                    cv.save(); cv.rotate(360f * i / n)
                    val p = Path().apply { moveTo(0f, 0f); cubicTo(-r * .24f, -r * .35f, -r * .20f, -r * .98f, 0f, -r); cubicTo(r * .20f, -r * .98f, r * .24f, -r * .35f, 0f, 0f); close() }
                    cv.drawPath(p, linear(0f, 0f, 0f, -r, dark, col, light)); cv.drawPath(p, line(a(dark, 60), r * .014f)); cv.restore()
                }
                cv.drawCircle(0f, 0f, r * .26f, radial(-r * .08f, -r * .08f, r * .34f, c(0xFFE88A), c(0xF2B21C), c(0xA8650A)))
            }
            2 -> {
                for (ring in 0 until 5) {
                    val rr = r * (1f - ring * .19f); val n = 16 - ring * 2; val pr = rr * .27f
                    for (i in 0 until n) { val t = 2 * PI * i / n + ring * .3; val px = cos(t).toFloat() * (rr - pr); val py = sin(t).toFloat() * (rr - pr); cv.drawCircle(px, py, pr, radial(px + cos(t).toFloat() * pr * .5f, py + sin(t).toFloat() * pr * .5f, pr * 1.7f, light, col, dark)) }
                }
            }
            else -> {
                for (i in 0 until 5) {
                    cv.save(); cv.rotate(72f * i)
                    val p = Path().apply { moveTo(0f, 0f); cubicTo(-r * .42f, -r * .42f, -r * .34f, -r * .96f, 0f, -r); cubicTo(r * .34f, -r * .96f, r * .42f, -r * .42f, 0f, 0f); close() }
                    cv.drawPath(p, linear(0f, 0f, 0f, -r, mix(col, c(0xE8D9A8), .5f), col, c(0xFFFFFF))); cv.drawPath(p, line(a(0x9A8A6A, 90), r * .022f)); cv.restore()
                }
                cv.drawCircle(0f, 0f, r * .15f, fill(c(0xF1C84B)))
            }
        }
        cv.restore()
    }
    private fun leaf(cv: Canvas, x: Float, y: Float, l: Float, turn: Float, rgb: Int = 0x4E8B45) {
        cv.save(); cv.translate(x, y); cv.rotate(turn); val col = c(rgb)
        val p = Path().apply { moveTo(0f, 0f); cubicTo(l * .30f, -l * .30f, l * .75f, -l * .26f, l, 0f); cubicTo(l * .75f, l * .26f, l * .30f, l * .30f, 0f, 0f); close() }
        cv.drawPath(p, linear(0f, -l * .25f, 0f, l * .25f, mix(col, c(0xFFFFFF), .35f), col, mix(col, c(0x06240C), .5f)))
        cv.drawLine(l * .05f, 0f, l * .92f, 0f, line(a(0xDDF0C8, 150), l * .02f)); cv.restore()
    }
    private fun bud(cv: Canvas, x: Float, y: Float, r: Float) {
        cv.drawOval(RectF(x - r * .72f, y - r, x + r * .72f, y + r), radial(x - r * .2f, y - r * .3f, r * 1.5f, c(0xFFFFFF), c(0xFBF6E6), c(0xCFC6A2)))
        cv.drawOval(RectF(x - r * .34f, y - r * 1.12f, x + r * .34f, y - r * .62f), fill(c(0x8DB36B)))
    }

    private fun earFlower(cv: Canvas) {
        val x = 128f
        leaf(cv, x - 10f, 74f, 84f, 200f); leaf(cv, x + 10f, 74f, 84f, -20f)
        flower(cv, x, 74f, 66f, 0, 0xE23C74, 12f)
        for (s in intArrayOf(-1, 0, 1)) {
            val px = x + s * 46f; val n = if (s == 0) 7 else 5; val y0 = if (s == 0) 142f else 124f
            for (i in 0 until n) bud(cv, px, y0 + i * 34f, 18f)
            val ey = y0 + n * 34f + 14f
            flower(cv, px, ey, if (s == 0) 44f else 34f, 2, if (s == 0) 0xF2A318 else 0xF7C22E, 0f)
            pearl(cv, px, ey + (if (s == 0) 54f else 43f), 9f)
        }
    }
    private fun tikkaFlower(cv: Canvas) {
        val x = 128f
        for (i in 0 until 9) bud(cv, x, 14f + i * 33f, 17f)
        for (i in 0 until 5) leaf(cv, x, 379f, 92f, 72f * i + 18f)
        for (i in 0 until 6) { val t = 2 * PI * i / 6; flower(cv, x + cos(t).toFloat() * 52f, 379f + sin(t).toFloat() * 52f, 32f, 3, 0xFFFDF4, i * 25f) }
        flower(cv, x, 379f, 50f, 0, 0xE23C74, 0f)
        bud(cv, x, 462f, 15f); pearl(cv, x, 488f, 9f)
    }

    // ---------------------------------------------------------------- masks (1000 x 1000)

    private fun mask(cv: Canvas, id: String) {
        when (id) { "flowers" -> bouquet(cv); "gold" -> goldMask(cv); "kitty" -> kitty(cv); "panda" -> panda(cv); "butterfly" -> butterfly(cv); "heart" -> heart(cv) }
    }

    private fun bouquet(cv: Canvas) {
        cv.translate(500f, 500f); cv.scale(.92f, .92f); cv.translate(-500f, -500f)
        val rnd = Random(11)
        for (i in 0 until 34) { val t = 2 * PI * i / 34; val rx = 318f; val ry = 392f; leaf(cv, 500f + cos(t).toFloat() * rx, 500f + sin(t).toFloat() * ry, 120f + rnd.nextInt(40), Math.toDegrees(t).toFloat() + rnd.nextInt(-28, 28), if (i % 3 == 0) 0x6FA85A else 0x3F7D43) }
        cv.drawOval(RectF(170f, 96f, 830f, 904f), fill(c(0x3F7D43)))
        val cols = intArrayOf(0xE83E77, 0xF4F0EA, 0xF7A8C0, 0xF2A33A, 0xC92A56, 0xFFD9E4, 0xB56BD0)
        // rings of flowers from the edge to the middle, so nothing stays open
        val rings = listOf(Triple(17, .94f, 78f), Triple(13, .70f, 92f), Triple(8, .43f, 104f), Triple(3, .16f, 116f))
        var k = 0
        for ((n, d, r) in rings) for (i in 0 until n) {
            val t = 2 * PI * i / n + d * 5; val x = 500f + cos(t).toFloat() * 316f * d; val y = 500f + sin(t).toFloat() * 390f * d
            val col = cols[(k * 3 + i) % cols.size]; flower(cv, x, y, r * (.92f + rnd.nextFloat() * .2f), if (k % 4 == 1) 1 else if (k % 7 == 3) 2 else 0, if (k % 7 == 3) 0xF2A33A else col, rnd.nextInt(360).toFloat()); k++
        }
        flower(cv, 500f, 500f, 136f, 0, 0xE83E77, 20f)
    }

    private fun facePath(): Path = Path().apply {
        moveTo(500f, 60f); cubicTo(720f, 60f, 850f, 200f, 848f, 420f); cubicTo(846f, 620f, 730f, 850f, 500f, 945f)
        cubicTo(270f, 850f, 154f, 620f, 152f, 420f); cubicTo(150f, 200f, 280f, 60f, 500f, 60f); close()
    }

    private fun goldMask(cv: Canvas) {
        val g = gold; val f = facePath()
        cv.drawPath(f, radial(430f, 330f, 720f, g.hi, g.light, g.mid, g.dark))
        cv.save(); cv.clipPath(f)
        // soft light and shade: forehead, cheeks, nose
        fun soft(x: Float, y: Float, rx: Float, ry: Float, col: Int) { cv.save(); cv.translate(x, y); cv.scale(1f, ry / rx); cv.drawCircle(0f, 0f, rx, radial(0f, 0f, rx, col, a(col and 0xFFFFFF, 0))); cv.restore() }
        soft(330f, 560f, 130f, 110f, a(0xFFF8DC, 150)); soft(670f, 560f, 130f, 110f, a(0xFFF8DC, 120)); soft(500f, 200f, 240f, 110f, a(0xFFF8DC, 120))
        soft(500f, 905f, 190f, 90f, a(0x6A3E08, 120)); soft(170f, 520f, 120f, 330f, a(0x6A3E08, 110)); soft(830f, 520f, 120f, 330f, a(0x6A3E08, 130))
        // nose
        cv.drawPath(Path().apply { moveTo(474f, 380f); cubicTo(478f, 480f, 456f, 560f, 444f, 606f); quadTo(500f, 650f, 556f, 606f); cubicTo(544f, 560f, 522f, 480f, 526f, 380f); close() }, linear(440f, 0f, 560f, 0f, a(0xFFF6D0, 190), a(0xFFF6D0, 90), a(0x8F5C12, 150)))
        cv.drawPath(Path().apply { moveTo(444f, 606f); quadTo(500f, 656f, 556f, 606f) }, line(a(g.line, 130), 6f))
        // curls
        fun curl(x: Float, y: Float, s: Float, flip: Boolean, turn: Float) {
            cv.save(); cv.translate(x, y); cv.scale(if (flip) -s else s, s); cv.rotate(turn)
            val p = Path().apply { moveTo(0f, 0f); cubicTo(30f, -60f, 110f, -60f, 112f, 4f); cubicTo(114f, 50f, 52f, 52f, 54f, 12f); cubicTo(56f, -12f, 88f, -8f, 84f, 12f) }
            cv.drawPath(p, line(a(g.line, 170), 9f)); p.offset(-2f, -3f); cv.drawPath(p, line(g.hi, 4f)); cv.restore()
        }
        for (fl in booleanArrayOf(false, true)) {
            val s = if (fl) -1 else 1
            curl(500f + s * 60f, 300f, 1.05f, fl, -8f); curl(500f + s * 180f, 260f, 1.0f, fl, 28f); curl(500f + s * 190f, 670f, .95f, fl, 60f); curl(500f + s * 250f, 590f, .8f, fl, 105f); curl(500f + s * 110f, 800f, .7f, fl, 20f)
        }
        cv.restore()
        // eyes: dark almonds with a golden rim
        for (s in intArrayOf(-1, 1)) {
            val x = 500f + s * 148f; val y = 432f
            val e = Path().apply { moveTo(x - s * 86f, y + 16f); cubicTo(x - s * 50f, y - 44f, x + s * 40f, y - 56f, x + s * 104f, y - 34f); cubicTo(x + s * 60f, y + 36f, x - s * 30f, y + 48f, x - s * 86f, y + 16f); close() }
            cv.drawPath(e, line(g.dark, 26f)); cv.drawPath(e, line(g.hi, 12f)); cv.drawPath(e, linear(0f, y - 50f, 0f, y + 50f, c(0x120A14), c(0x2E1A2C)))
            // eyebrow of stones
            for (i in 0..6) { val t = i / 6f; gem(cv, x - s * 84f + s * 200f * t, y - 74f - 46f * sin(PI * (.15 + .7 * t)).toFloat(), 10f, if (i % 2 == 0) 0xC4122F else 0x0E8A55, g) }
        }
        // lips
        val up = Path().apply { moveTo(404f, 742f); cubicTo(440f, 716f, 476f, 706f, 500f, 722f); cubicTo(524f, 706f, 560f, 716f, 596f, 742f); cubicTo(560f, 750f, 530f, 752f, 500f, 750f); cubicTo(470f, 752f, 440f, 750f, 404f, 742f); close() }
        val lo = Path().apply { moveTo(404f, 742f); cubicTo(440f, 750f, 470f, 752f, 500f, 750f); cubicTo(530f, 752f, 560f, 750f, 596f, 742f); cubicTo(560f, 800f, 440f, 800f, 404f, 742f); close() }
        cv.drawPath(up, linear(0f, 706f, 0f, 752f, c(0xB3162F), c(0x6E0A1C))); cv.drawPath(lo, linear(0f, 742f, 0f, 796f, c(0xA01028), c(0xD8425A), c(0x8C1024)))
        // edge
        cv.drawPath(f, line(g.dark, 18f)); cv.drawPath(f, line(g.light, 8f))
        val pm = android.graphics.PathMeasure(facePath(), true); val pos = FloatArray(2); val n = 64
        for (i in 0 until n) { pm.getPosTan(pm.length * i / n, pos, null); if (i % 4 == 0) gem(cv, pos[0], pos[1], 11f, if (i % 8 == 0) 0xC4122F else 0x0E8A55, g) else bead(cv, pos[0], pos[1], 9f, g) }
        rosette(cv, 500f, 196f, 66f, 0xC4122F, g, 10); for (i in -2..2) pearl(cv, 500f + i * 26f, 280f - kotlin.math.abs(i) * 14f, 11f)
    }

    /** a ginger kitten with stripes and a daisy */
    private fun kitty(cv: Canvas) {
        val fur = c(0xFFC57E); val shade = c(0xE9954B); val edge = c(0xC4732F); val stripe = c(0xD67A2E)
        for (s in intArrayOf(-1, 1)) {
            val ear = Path().apply { moveTo(500f + s * 130f, 250f); cubicTo(500f + s * 210f, 110f, 500f + s * 310f, 40f, 500f + s * 352f, 58f); cubicTo(500f + s * 402f, 120f, 500f + s * 412f, 270f, 500f + s * 374f, 420f); close() }
            cv.drawPath(ear, linear(0f, 40f, 0f, 420f, shade, fur)); cv.drawPath(ear, line(edge, 6f))
            cv.drawPath(Path().apply { moveTo(500f + s * 214f, 226f); cubicTo(500f + s * 260f, 150f, 500f + s * 312f, 108f, 500f + s * 336f, 112f); cubicTo(500f + s * 360f, 160f, 500f + s * 366f, 240f, 500f + s * 346f, 320f); close() }, linear(0f, 110f, 0f, 320f, c(0xF58FB0), c(0xFFC7D6)))
        }
        val head = Path().apply { moveTo(500f, 178f); cubicTo(770f, 178f, 910f, 340f, 910f, 560f); cubicTo(910f, 800f, 740f, 920f, 500f, 920f); cubicTo(260f, 920f, 90f, 800f, 90f, 560f); cubicTo(90f, 340f, 230f, 178f, 500f, 178f); close() }
        cv.drawPath(head, radial(440f, 400f, 640f, c(0xFFDDA6), fur, shade)); cv.drawPath(head, line(edge, 6f))
        // stripes on the forehead and the cheeks, a cream-coloured muzzle
        for (q in -1..1) { val x = 500f + q * 88f; val y = 180f + abs(q) * 9f; val tx = 500f + q * 68f; val ty = 374f - abs(q) * 58f; cv.drawPath(Path().apply { moveTo(x - 23f, y); quadTo(x - 14f - q * 4f, (y + ty) / 2, tx, ty); quadTo(x + 14f - q * 4f, (y + ty) / 2, x + 23f, y); close() }, fill(stripe)) }
        for (s in intArrayOf(-1, 1)) for (i in 0..1) cv.drawPath(Path().apply { moveTo(500f + s * (404f - i * 8f), 500f + i * 86f); quadTo(500f + s * 350f, 520f + i * 84f, 500f + s * 304f, 516f + i * 78f); quadTo(500f + s * 350f, 548f + i * 84f, 500f + s * (406f - i * 10f), 540f + i * 88f); close() }, fill(stripe))
        for (s in intArrayOf(-1, 1)) cv.drawOval(RectF(500f + s * 92f - 128f, 640f, 500f + s * 92f + 128f, 850f), radial(500f + s * 92f, 730f, 150f, c(0xFFFBF2), c(0xFFF1DA)))
        for (s in intArrayOf(-1, 1)) {
            val x = 500f + s * 190f; val y = 540f
            cv.drawOval(RectF(x - 74f, y - 96f, x + 74f, y + 96f), radial(x, y + 34f, 128f, c(0x8FE36A), c(0x2C9A58), c(0x0C3524)))
            cv.drawOval(RectF(x - 44f, y + 10f, x + 44f, y + 86f), radial(x, y + 60f, 70f, a(0xE4FFB0, 220), a(0x8FE36A, 0)))
            cv.drawCircle(x - 24f, y - 40f, 27f, fill(c(0xFFFFFF))); cv.drawCircle(x + 26f, y + 28f, 12f, fill(a(0xFFFFFF, 220)))
            for (i in 0..2) cv.drawPath(Path().apply { moveTo(x + s * (44f + i * 14f), y - 82f + i * 26f); quadTo(x + s * (78f + i * 14f), y - 104f + i * 26f, x + s * (96f + i * 12f), y - 116f + i * 32f) }, line(c(0x2A1640), 9f))
            cv.drawOval(RectF(x + s * 60f - 74f, 648f, x + s * 60f + 74f, 734f), radial(x + s * 60f, 691f, 78f, a(0xFF7FA4, 190), a(0xFF7FA4, 0)))
            for (i in -1..1) cv.drawLine(500f + s * 250f, 700f + i * 34f, 500f + s * 452f, 676f + i * 62f, line(c(0xFFFFFF), 6f))
        }
        cv.drawPath(Path().apply { moveTo(466f, 660f); cubicTo(480f, 644f, 520f, 644f, 534f, 660f); cubicTo(530f, 690f, 508f, 700f, 500f, 706f); cubicTo(492f, 700f, 470f, 690f, 466f, 660f); close() }, linear(0f, 646f, 0f, 706f, c(0xFF9CBB), c(0xE85A88)))
        cv.drawPath(Path().apply { moveTo(500f, 706f); cubicTo(500f, 756f, 450f, 768f, 424f, 738f); moveTo(500f, 706f); cubicTo(500f, 756f, 550f, 768f, 576f, 738f) }, line(c(0x8A4A60), 8f))
        // a daisy at the ear
        cv.save(); cv.translate(748f, 232f)
        for (g in 0..1) { cv.save(); cv.rotate(120f + g * 70f); cv.drawPath(Path().apply { moveTo(40f, 0f); quadTo(96f, -44f, 160f, 0f); quadTo(96f, 44f, 40f, 0f); close() }, linear(40f, -30f, 160f, 30f, c(0x7CCB5A), c(0x2F8A3C))); cv.restore() }
        for (g in 0 until 10) { cv.save(); cv.rotate(g * 36f); cv.drawOval(RectF(-23f, -112f, 23f, -20f), linear(0f, -112f, 0f, -20f, c(0xFFFFFF), c(0xE4E0F2))); cv.drawOval(RectF(-23f, -112f, 23f, -20f), line(c(0xC9C2DC), 3f)); cv.restore() }
        cv.drawCircle(0f, 0f, 36f, radial(-8f, -10f, 46f, c(0xFFE77A), c(0xFFB92E), c(0xDB8A12))); cv.restore()
    }

    private fun panda(cv: Canvas) {
        val ink = c(0x24212B)
        for (s in intArrayOf(-1, 1)) { val x = 500f + s * 300f; cv.drawCircle(x, 210f, 138f, radial(x - 30f, 170f, 190f, c(0x4A4656), ink, c(0x120F18))); cv.drawCircle(x + s * -10f, 226f, 72f, radial(x, 226f, 80f, c(0x5E596C), a(0x4A4656, 0))) }
        val head = Path().apply { moveTo(500f, 120f); cubicTo(760f, 120f, 912f, 300f, 912f, 545f); cubicTo(912f, 800f, 740f, 925f, 500f, 925f); cubicTo(260f, 925f, 88f, 800f, 88f, 545f); cubicTo(88f, 300f, 240f, 120f, 500f, 120f); close() }
        cv.drawPath(head, radial(430f, 380f, 640f, c(0xFFFFFF), c(0xFFFFFF), c(0xDCDCE8))); cv.drawPath(head, line(c(0xC6C6D6), 5f))
        for (s in intArrayOf(-1, 1)) {
            val x = 500f + s * 190f; cv.save(); cv.translate(x, 520f); cv.rotate(s * 24f); cv.drawOval(RectF(-104f, -132f, 104f, 132f), radial(-20f, -40f, 190f, c(0x3C3848), ink)); cv.restore()
            cv.drawCircle(x - s * 6f, 520f, 62f, fill(c(0xFFFFFF))); cv.drawCircle(x - s * 6f, 524f, 50f, radial(x - s * 6f, 540f, 60f, c(0x6B4226), c(0x1A0E0A))); cv.drawCircle(x - 22f - s * 6f, 500f, 18f, fill(c(0xFFFFFF))); cv.drawCircle(x + 14f - s * 6f, 546f, 8f, fill(a(0xFFFFFF, 210)))
            cv.drawOval(RectF(x + s * 84f - 78f, 656f, x + s * 84f + 78f, 752f), radial(x + s * 84f, 704f, 82f, a(0xFF8FA8, 200), a(0xFF8FA8, 0)))
        }
        cv.drawPath(Path().apply { moveTo(444f, 660f); cubicTo(460f, 634f, 540f, 634f, 556f, 660f); cubicTo(552f, 700f, 520f, 716f, 500f, 722f); cubicTo(480f, 716f, 448f, 700f, 444f, 660f); close() }, linear(0f, 636f, 0f, 722f, c(0x4A4656), c(0x15121A)))
        cv.drawPath(Path().apply { moveTo(500f, 722f); cubicTo(500f, 784f, 430f, 796f, 404f, 758f); moveTo(500f, 722f); cubicTo(500f, 784f, 570f, 796f, 596f, 758f) }, line(ink, 10f))
        flower(cv, 250f, 250f, 92f, 1, 0xFF7FA8, 10f); leaf(cv, 180f, 300f, 90f, 150f)
    }

    private fun butterfly(cv: Canvas) {
        for (s in intArrayOf(-1, 1)) {
            cv.save(); cv.translate(500f, 0f); cv.scale(s.toFloat(), 1f)
            val low = Path().apply { moveTo(16f, 520f); cubicTo(200f, 520f, 420f, 600f, 400f, 760f); cubicTo(386f, 900f, 250f, 970f, 150f, 900f); cubicTo(70f, 840f, 30f, 700f, 16f, 520f); close() }
            val up = Path().apply { moveTo(16f, 540f); cubicTo(30f, 300f, 160f, 70f, 360f, 60f); cubicTo(480f, 56f, 500f, 180f, 480f, 320f); cubicTo(460f, 480f, 330f, 600f, 16f, 540f); close() }
            cv.drawPath(low, radial(120f, 640f, 420f, c(0xFFC2E8), c(0xE45BC0), c(0x7A2FC0), c(0x2C1258)))
            cv.drawPath(up, radial(140f, 430f, 520f, c(0xFFE0F2), c(0xFF7FC4), c(0xA548E0), c(0x3A1A78)))
            for ((wing, ends) in listOf(up to listOf(120f to 180f, 230f to 100f, 360f to 90f, 450f to 200f, 460f to 330f, 380f to 470f), low to listOf(370f to 650f, 390f to 780f, 300f to 900f, 180f to 900f, 90f to 820f))) {
                cv.save(); cv.clipPath(wing)
                for ((ex, ey) in ends) cv.drawPath(Path().apply { moveTo(20f, 530f); quadTo(ex * .45f, ey + (530f - ey) * .30f, ex, ey) }, line(a(0x22103F, 200), 9f))
                cv.drawPath(wing, line(c(0x22103F), 62f))
                val pm = android.graphics.PathMeasure(wing, true); val pos = FloatArray(2); val tan = FloatArray(2); val n = 22
                for (i in 0 until n) { pm.getPosTan(pm.length * i / n, pos, tan); val nx = -tan[1]; val ny = tan[0]; val x = pos[0] + nx * 16f; val y = pos[1] + ny * 16f; if (x > 40f) cv.drawCircle(x, y, 7.5f, fill(a(0xFFFFFF, 235))) }
                cv.restore()
            }
            for ((x, y, r) in listOf(Triple(330f, 250f, 62f), Triple(230f, 760f, 50f))) { cv.drawCircle(x, y, r, radial(x - r * .2f, y - r * .2f, r * 1.2f, c(0xFFF6C8), c(0xFFC94A), c(0xF07A3A))); cv.drawCircle(x, y, r * .52f, radial(x, y, r * .6f, c(0x7ED8FF), c(0x2A60D0))); cv.drawCircle(x - r * .16f, y - r * .18f, r * .14f, fill(c(0xFFFFFF))) }
            cv.drawPath(Path().apply { moveTo(6f, 330f); cubicTo(20f, 220f, 70f, 150f, 120f, 130f) }, line(c(0x22103F), 9f)); cv.drawCircle(122f, 128f, 13f, fill(c(0xFFC94A)))
            cv.restore()
        }
        cv.drawOval(RectF(470f, 320f, 530f, 800f), linear(470f, 0f, 530f, 0f, c(0x5A3A90), c(0x22103F), c(0x0E0620)))
        for (i in 0..7) cv.drawLine(476f, 420f + i * 44f, 524f, 420f + i * 44f, line(a(0xFFC94A, 180), 6f)); cv.drawCircle(500f, 330f, 40f, radial(490f, 318f, 56f, c(0x7A56B8), c(0x22103F)))
    }

    private fun heartPath() = Path().apply { moveTo(500f, 940f); cubicTo(120f, 700f, 40f, 480f, 60f, 320f); cubicTo(84f, 130f, 340f, 40f, 500f, 230f); cubicTo(660f, 40f, 916f, 130f, 940f, 320f); cubicTo(960f, 480f, 880f, 700f, 500f, 940f); close() }
    private fun heart(cv: Canvas) {
        val p = heartPath()
        cv.drawPath(p, radial(350f, 300f, 780f, c(0xFFB3CF), c(0xFF4F8B), c(0xE01E63), c(0x8E0C40)))
        cv.save(); cv.clipPath(p)
        cv.drawPath(Path().apply { moveTo(130f, 420f); cubicTo(110f, 250f, 230f, 150f, 350f, 168f); cubicTo(260f, 200f, 180f, 290f, 180f, 430f); close() }, linear(120f, 150f, 260f, 430f, a(0xFFFFFF, 230), a(0xFFFFFF, 40)))
        cv.drawOval(RectF(640f, 150f, 800f, 230f), radial(720f, 190f, 90f, a(0xFFFFFF, 150), a(0xFFFFFF, 0)))
        cv.restore()
        cv.drawPath(p, line(c(0x9A1048), 8f))
        for ((x, y, r) in listOf(Triple(250f, 560f, 40f), Triple(720f, 420f, 54f), Triple(560f, 700f, 36f), Triple(430f, 380f, 30f), Triple(810f, 300f, 28f), Triple(400f, 620f, 24f))) star(cv, x, y, r)
    }
    private fun star(cv: Canvas, x: Float, y: Float, r: Float) {
        val p = Path().apply { for (i in 0 until 8) { val t = PI * i / 4 - PI / 2; val q = if (i % 2 == 0) r else r * .22f; val px = x + cos(t).toFloat() * q; val py = y + sin(t).toFloat() * q; if (i == 0) moveTo(px, py) else lineTo(px, py) }; close() }
        cv.drawPath(p, fill(a(0xFFFFFF, 235)))
    }

    // ---------------------------------------------------------------- the small pictures in the camera's lists

    /** A drawn face that wears the look, in a square of [size] pixels. */
    fun lookThumb(look: GlamLook, size: Int): Bitmap {
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888); val cv = Canvas(b); cv.scale(size / 400f, size / 400f)
        val skin = c(0xE9B08C); val hair = c(0x2A1712)
        cv.drawRect(0f, 0f, 400f, 400f, linear(0f, 0f, 400f, 400f, *thumbBack(look.id)))
        // hair behind, neck, face
        cv.drawPath(Path().apply { moveTo(200f, 18f); cubicTo(330f, 18f, 356f, 150f, 350f, 420f); lineTo(50f, 420f); cubicTo(44f, 150f, 70f, 18f, 200f, 18f); close() }, linear(50f, 0f, 350f, 0f, hair, c(0x4A2A20), hair))
        cv.drawRect(158f, 300f, 242f, 420f, linear(0f, 300f, 0f, 400f, c(0xB97E5E), skin))
        val face = Path().apply { moveTo(200f, 66f); cubicTo(286f, 66f, 304f, 140f, 298f, 210f); cubicTo(292f, 282f, 244f, 336f, 200f, 340f); cubicTo(156f, 336f, 108f, 282f, 102f, 210f); cubicTo(96f, 140f, 114f, 66f, 200f, 66f); close() }
        cv.drawPath(face, radial(190f, 190f, 210f, c(0xF6C6A4), skin, c(0xCF9270)))
        cv.save(); cv.clipPath(face)
        if (look.blushA > 0f) for (s in intArrayOf(-1, 1)) { val x = 200f + s * 66f; cv.drawOval(RectF(x - 40f, 214f, x + 40f, 268f), radial(x, 241f, 42f, a(look.blush, (look.blushA * 480).toInt().coerceAtMost(230)), a(look.blush, 0))) }
        if (look.glow > 0f) for (s in intArrayOf(-1, 1)) { val x = 200f + s * 70f; cv.drawOval(RectF(x - 26f, 206f, x + 26f, 224f), radial(x, 215f, 27f, a(0xFFFFFF, (look.glow * 110).toInt()), a(0xFFFFFF, 0))) }
        cv.restore()
        // hair in front
        cv.drawPath(Path().apply { moveTo(202f, 58f); cubicTo(130f, 62f, 98f, 130f, 92f, 236f); cubicTo(64f, 180f, 84f, 40f, 200f, 36f); cubicTo(316f, 40f, 336f, 180f, 308f, 236f); cubicTo(302f, 130f, 270f, 62f, 202f, 58f); close() }, linear(80f, 0f, 320f, 0f, c(0x3A2018), c(0x5A3628), c(0x3A2018)))
        cv.drawPath(Path().apply { moveTo(200f, 334f); cubicTo(196f, 338f, 204f, 338f, 200f, 334f) }, fill(skin))
        for (s in intArrayOf(-1, 1)) {
            val x = 200f + s * 48f; val y = 186f
            // eyebrow
            cv.drawPath(Path().apply { moveTo(x - s * 28f, y - 32f); quadTo(x + s * 6f, y - 52f, x + s * 36f, y - 32f); quadTo(x + s * 6f, y - 43f, x - s * 28f, y - 25f); close() }, fill(c(0x3A2018)))
            if (look.shadowA > 0f) { cv.save(); cv.translate(x + s * 3f, y - 8f); cv.scale(1f, .62f); cv.drawCircle(0f, 0f, 38f, radial(0f, 0f, 38f, a(look.shadow, (look.shadowA * 400).toInt().coerceAtMost(240)), a(look.shadow, (look.shadowA * 260).toInt().coerceAtMost(200)), a(look.shadow, 0))); cv.restore() }
            // eye
            val eye = Path().apply { moveTo(x - s * 27f, y + 6f); cubicTo(x - s * 12f, y - 17f, x + s * 16f, y - 17f, x + s * 28f, y); cubicTo(x + s * 14f, y + 15f, x - s * 12f, y + 16f, x - s * 27f, y + 6f); close() }
            cv.drawPath(eye, fill(c(0xFFFDFA))); cv.save(); cv.clipPath(eye); cv.drawCircle(x, y - 1f, 13f, radial(x, y + 3f, 14f, c(0x8A5230), c(0x3A1D10))); cv.drawCircle(x, y - 1f, 6f, fill(c(0x140A08))); cv.drawCircle(x - 4f, y - 6f, 3.4f, fill(c(0xFFFFFF))); cv.restore()
            val ink = c(0x140C0E); val th = 2.4f + 5f * look.liner
            val lid = Path().apply { moveTo(x - s * 27f, y + 6f); cubicTo(x - s * 12f, y - 17f, x + s * 16f, y - 17f, x + s * 28f, y) }
            cv.drawPath(lid, line(ink, th)); if (look.wing > 0f && look.liner > 0f) cv.drawPath(Path().apply { moveTo(x + s * 24f, y - 4f); lineTo(x + s * (30f + 18f * look.wing), y - 6f - 14f * look.wing); lineTo(x + s * 29f, y + 3f); close() }, fill(ink))
            if (look.kajal > 0f) cv.drawPath(Path().apply { moveTo(x - s * 26f, y + 7f); cubicTo(x - s * 12f, y + 17f, x + s * 14f, y + 16f, x + s * 28f, y + 1f) }, line(a(0x140C0E, (110 + 145 * look.kajal).toInt()), 2f + 3.4f * look.kajal))
            if (look.lashes > 0f) for (i in 0..5) { val t = i / 5f; val px = x + s * (-8f + 36f * t); val py = y - 11f + 11f * t * t; cv.drawPath(Path().apply { moveTo(px, py); quadTo(px + s * (4f + 5f * t), py - 5f - 5f * look.lashes, px + s * (5f + 9f * t), py - 6f - 11f * look.lashes) }, line(ink, 2f)) }
        }
        cv.drawPath(Path().apply { moveTo(188f, 250f); quadTo(200f, 258f, 212f, 250f) }, line(a(0x9A5A3E, 190), 4f))
        // lips
        val lipCol = if (look.lipA > 0f) mix(c(0xC9705F), c(look.lip), (look.lipA * 1.35f).coerceAtMost(1f)) else c(0xC9796A)
        cv.drawPath(Path().apply { moveTo(166f, 287f); cubicTo(180f, 276f, 192f, 272f, 200f, 279f); cubicTo(208f, 272f, 220f, 276f, 234f, 287f); cubicTo(220f, 312f, 180f, 312f, 166f, 287f); close() }, linear(0f, 274f, 0f, 308f, mix(lipCol, c(0x000000), .15f), lipCol, mix(lipCol, c(0xFFFFFF), .22f)))
        cv.drawPath(Path().apply { moveTo(168f, 287f); quadTo(184f, 290f, 200f, 287f); quadTo(216f, 290f, 232f, 287f) }, line(a(0x3A0A10, 170), 2.6f))
        cv.drawOval(RectF(190f, 294f, 212f, 300f), fill(a(0xFFFFFF, 95)))
        val j = Glam.jewel(look.jewel); val pt = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        j.ear?.let { e -> val p = bitmap(e); for (s in intArrayOf(-1, 1)) { val x = 200f + s * 103f; cv.drawBitmap(p, null, RectF(x - 33f, 220f, x + 33f, 352f), pt) }; p.recycle() }
        j.tikka?.let { e -> val p = bitmap(e); cv.drawBitmap(p, null, RectF(170f, 22f, 230f, 142f), pt); p.recycle() }
        j.nath?.let { e -> val p = bitmap(e); cv.drawBitmap(p, null, RectF(164f, 238f, 192f, 266f), pt); p.recycle() }
        return b
    }
    private fun thumbBack(id: String): IntArray = when (id) {
        "natural" -> intArrayOf(c(0xFDE7DA), c(0xF6C9B4)); "rose" -> intArrayOf(c(0xFFD9E6), c(0xF59BBB)); "red" -> intArrayOf(c(0xF7C0B8), c(0xB02A3C))
        "nude" -> intArrayOf(c(0xF2DFCF), c(0xCBA085)); "smokey" -> intArrayOf(c(0xB9B3C4), c(0x55506A)); "bridal" -> intArrayOf(c(0xF9D27A), c(0xA8182F))
        "mehndi" -> intArrayOf(c(0xFBE27A), c(0x5E9A42)); "eid" -> intArrayOf(c(0xBFE8DC), c(0x3E9A8C)); "berry" -> intArrayOf(c(0xE8BBD6), c(0x8A2A60))
        "kajal" -> intArrayOf(c(0xE9E2D8), c(0xA39A92)); else -> intArrayOf(c(0xE8E8F2), c(0xB8B8CC))
    }

    /** The drawn mask (or the blurred / squared face) for the list, in a square of [size] pixels. */
    fun hideThumb(style: HideStyle, size: Int): Bitmap {
        if (style.sprite != null) {
            val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888); val cv = Canvas(b)
            cv.drawRect(0f, 0f, size.toFloat(), size.toFloat(), linear(0f, 0f, size.toFloat(), size.toFloat(), c(0xFFE3EE), c(0xD9C8FF)))
            val p = bitmap(style.sprite); val k = size * .04f; cv.drawBitmap(p, null, RectF(k, k, size - k, size - k), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)); p.recycle(); return b
        }
        val face = lookThumb(Glam.look("natural"), size)
        if (style == HideStyle.OFF) return face
        val out = face.copy(Bitmap.Config.ARGB_8888, true); val cv = Canvas(out); val n = if (style == HideStyle.MOSAIC) 14 else 9
        val small = Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(face, n * 4, n * 4, true), n, n, true)
        cv.save(); cv.clipPath(Path().apply { addOval(RectF(size * .20f, size * .08f, size * .80f, size * .90f), Path.Direction.CW) })
        cv.drawBitmap(small, null, RectF(0f, 0f, size.toFloat(), size.toFloat()), Paint().apply { isFilterBitmap = style == HideStyle.BLUR }); cv.restore()
        return out
    }
}
