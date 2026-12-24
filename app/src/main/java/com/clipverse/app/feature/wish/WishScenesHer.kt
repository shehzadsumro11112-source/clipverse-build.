package com.clipverse.app.feature.wish

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.clipverse.app.feature.wish.WishTime.BEAT
import com.clipverse.app.feature.wish.WishTime.beat
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/* Mehndi night, baby shower, anniversary and Mother's Day (5.3.0). */

private fun solid(color: Int = Color.WHITE) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
private fun pen(color: Int, w: Float) = solid(color).apply { style = Paint.Style.STROKE; strokeWidth = w; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

/** a marigold (genda), the flower of every mehndi */
internal fun marigold(c: Canvas, x: Float, y: Float, r: Float, light: Int = hex(0xFFFFD75A), mid: Int = hex(0xFFF7A416), dark: Int = hex(0xFFB55A05)) {
    val p = solid()
    for (ring in 0 until 5) {
        val rr = r * (1f - ring * .19f); val n = 15 - ring * 2; val pr = rr * .27f
        for (i in 0 until n) {
            val t = 2 * PI * i / n + ring * .3; val px = x + cos(t).toFloat() * (rr - pr); val py = y + sin(t).toFloat() * (rr - pr)
            p.shader = RadialGradient(px + cos(t).toFloat() * pr * .5f, py + sin(t).toFloat() * pr * .5f, pr * 1.7f, intArrayOf(light, mid, dark), null, Shader.TileMode.CLAMP); c.drawCircle(px, py, pr, p)
        }
    }
}

// ================================================================================================ Henna Night (mehndi)

/** A henna pattern grows ring by ring on the beat, under strings of marigolds and little lights. */
internal class HennaNight(art: WishArt, input: WishInput) : WishScene(art, input) {
    override val titleLook = TextLook("wish_script", GOLD, GOLD_STOPS, outline = hex(0xFF7A4A08), outlineW = .012f, shadow = hex(0xB3001A0E), shadowR = .10f, shadowDy = .04f, shine = true)
    override val nameLook = TextLook("wish_script", intArrayOf(hex(0xFFFFF3C9), hex(0xFFFFC94A), hex(0xFFF08A1C)), outline = hex(0xFF8A3E05), outlineW = .012f, shadow = hex(0xCC00140B), shadowR = .10f, shadowDy = .04f, glow = hex(0x66FF9A2E), glowR = .20f, shine = true)
    override val textLook = TextLook("wish_text", hex(0xFFFFF6DC), line = 1.4f, shadow = hex(0xCC00140B), shadowR = .14f)
    override val fromLook = TextLook("wish_brush", hex(0xFFFFD98A), shadow = hex(0xCC00140B), shadowR = .14f)
    override val titleSize = 170f
    override val titleLines = 2
    override val nameSize = 250f
    override val textSize = 56f
    override val accent = hex(0xFFFFC04A)
    override val flash = hex(0xFFFFE9A8)
    override val top = 470f
    override val bottom = 1530f
    override val photoSize = 430f
    private lateinit var bg: Sprite
    private lateinit var string: Sprite
    private val drops = ArrayList<Sprite>()
    private val rings = ArrayList<Sprite>()
    private lateinit var lamp: Sprite
    private val petals = ArrayList<Sprite>()

    override fun photo(p: Bitmap?) = roundPhoto(p!!, photoSize, 15f, GOLD, hex(0x99000000))

    override fun build() {
        bg = art.pic(W, H, opaque = true) { c ->
            art.vertical(c, 0f, H, intArrayOf(hex(0xFF06301F), hex(0xFF0A4A2E), hex(0xFF07331F), hex(0xFF031A10)), floatArrayOf(0f, .42f, .78f, 1f))
            art.radial(c, CX, 900f, 900f, hex(0x66E0A22A), hex(0x00E0A22A), 1f, 1.1f)
            for (y in 0 until 14) for (x in 0 until 9) { val cx = x * 135f + (if (y % 2 == 0) 0f else 67f); c.drawPath(paisley(cx, y * 150f, 34f, if (x % 2 == 0) 1f else -1f), pen(hex(0x1FFFD98A), 2.2f)) }
            art.grain(c, strength = 5)
        }
        // henna rings: every ring is a picture of its own, so they can come in one after the other
        val g = LinearGradient(0f, 0f, 980f, 980f, intArrayOf(hex(0xFFFFE39A), hex(0xFFE0A030), hex(0xFFFFD36B), hex(0xFFB87414)), null, Shader.TileMode.CLAMP)
        fun ring(draw: (Canvas) -> Unit) = rings.add(art.pic(980f, 980f) { c -> c.save(); draw(c); c.restore() })
        fun around(c: Canvas, n: Int, off: Float = 0f, one: (Canvas) -> Unit) { for (i in 0 until n) { c.save(); c.rotate(360f * i / n + off, 490f, 490f); one(c); c.restore() } }
        fun gold(w: Float) = pen(Color.WHITE, w).apply { shader = g }
        ring { c -> c.drawCircle(490f, 490f, 62f, gold(7f)); c.drawCircle(490f, 490f, 46f, gold(3f)); around(c, 12) { it.drawPath(petalPath(490f, 418f, 34f, 74f), gold(5f)) }; around(c, 12, 15f) { it.drawCircle(490f, 372f, 7f, solid().apply { shader = g }) } }
        ring { c -> c.drawCircle(490f, 490f, 142f, gold(4f)); around(c, 16) { it.drawPath(petalPath(490f, 338f, 52f, 88f), gold(5f)); it.drawPath(petalPath(490f, 338f, 26f, 54f), gold(3f)) }; around(c, 32) { it.drawCircle(490f, 236f, 5f, solid().apply { shader = g }) } }
        ring { c -> c.drawCircle(490f, 490f, 262f, gold(6f)); c.drawCircle(490f, 490f, 274f, gold(2.4f)); around(c, 14) { it.drawPath(paisley(490f, 158f, 62f, 1f), gold(5f)); it.drawPath(paisley(490f, 160f, 34f, 1f), gold(3f)) } }
        ring { c -> c.drawCircle(490f, 490f, 392f, gold(4f)); around(c, 28) { it.drawPath(petalPath(490f, 86f, 44f, 56f), gold(4.4f)); it.drawCircle(490f, 24f, 6f, solid().apply { shader = g }) } }
        // the garland along the upper edge and the strings that hang from it
        string = art.pic(W + 60f, 250f) { c ->
            val p = Path().apply { moveTo(0f, 26f); quadTo(W * .25f, 176f, W * .5f + 30f, 60f); quadTo(W * .75f + 30f, 176f, W + 60f, 26f) }; val pm = PathMeasure(p, false); val pos = FloatArray(2); val n = 26
            for (i in 0..n) { pm.getPosTan(pm.length * i / n, pos, null); if (i % 2 == 1) { leaf(c, pos[0], pos[1] + 14f, 74f, 74f + (i % 4) * 8f, hex(0xFF5F9A3A)); leaf(c, pos[0], pos[1] + 14f, 70f, 106f - (i % 4) * 8f, hex(0xFF3F7A2C)) } }
            for (i in 0..n) { pm.getPosTan(pm.length * i / n, pos, null); if (i % 3 == 2) marigold(c, pos[0], pos[1], 34f, hex(0xFFFF9A5A), hex(0xFFE8501C), hex(0xFF8E2406)) else marigold(c, pos[0], pos[1], 34f) }
        }
        for (k in 0..2) drops.add(art.pic(80f, 260f + 90f * k) { c ->
            val h = 260f + 90f * k; c.drawLine(40f, 0f, 40f, h - 60f, pen(hex(0xFFD8B25A), 3f)); var y = 26f; var i = 0
            while (y < h - 70f) { if (i % 3 == 1) marigold(c, 40f, y, 22f, hex(0xFFFFFFFF), hex(0xFFFFF0D0), hex(0xFFC9A46A)) else marigold(c, 40f, y, 22f); y += 40f; i++ }
            val bell = Path().apply { moveTo(40f, h - 74f); cubicTo(62f, h - 70f, 60f, h - 40f, 68f, h - 26f); lineTo(12f, h - 26f); cubicTo(20f, h - 40f, 18f, h - 70f, 40f, h - 74f); close() }
            c.drawPath(bell, solid().apply { shader = LinearGradient(12f, 0f, 68f, 0f, GOLD, GOLD_STOPS, Shader.TileMode.CLAMP) }); c.drawCircle(40f, h - 18f, 8f, solid(hex(0xFFB97712)))
        })
        lamp = art.pic(220f, 130f) { c ->
            val dish = Path().apply { moveTo(14f, 52f); quadTo(110f, 34f, 206f, 52f); cubicTo(196f, 112f, 150f, 124f, 110f, 124f); cubicTo(70f, 124f, 24f, 112f, 14f, 52f); close() }
            c.drawPath(dish, solid().apply { shader = LinearGradient(0f, 40f, 0f, 126f, intArrayOf(hex(0xFFE07A34), hex(0xFFA8431A), hex(0xFF5E1F0C)), null, Shader.TileMode.CLAMP) })
            c.drawOval(RectF(20f, 38f, 200f, 66f), solid(hex(0xFFFFC860))); c.drawOval(RectF(34f, 42f, 186f, 62f), solid(hex(0xFF8E3A10)))
            for (i in 0..8) c.drawCircle(38f + i * 18f, 84f + 10f * sin(i * PI / 8).toFloat(), 4.4f, solid(hex(0xFFFFE39A)))
        }
        for (col in longArrayOf(0xFFFFC02E, 0xFFF2851C, 0xFFE23C74)) petals.add(art.petal(hex(col)))
    }

    private fun petalPath(x: Float, y: Float, w: Float, h: Float) = Path().apply { moveTo(x, y + h / 2); cubicTo(x - w * .75f, y + h * .15f, x - w * .5f, y - h * .3f, x, y - h / 2); cubicTo(x + w * .5f, y - h * .3f, x + w * .75f, y + h * .15f, x, y + h / 2); close() }
    /** the drop with the curled tip */
    private fun paisley(x: Float, y: Float, r: Float, s: Float) = Path().apply {
        moveTo(x + s * r * .75f, y - r * 1.15f); cubicTo(x + s * r * .2f, y - r * 1.25f, x - s * r * .95f, y - r * .4f, x - s * r * .8f, y + r * .35f)
        cubicTo(x - s * r * .65f, y + r * 1.05f, x + s * r * .55f, y + r * 1.05f, x + s * r * .72f, y + r * .3f); cubicTo(x + s * r * .85f, y - r * .25f, x + s * r * .1f, y - r * .45f, x + s * r * .15f, y - r * .75f); cubicTo(x + s * r * .2f, y - r * 1f, x + s * r * .5f, y - r * 1.1f, x + s * r * .75f, y - r * 1.15f); close()
    }

    override fun back(c: Canvas, t: Float) {
        c.drawBitmap(bg.bmp, null, full, null)
        val hit = beat(4f); val open = easeOut(seg(t, hit - .05f, hit + .8f)); val beatP = pulse(t, 4f)
        // the henna pattern: on the beat, then it turns slowly behind the name and gets quieter
        for (i in rings.indices) {
            val p = clamp01((t - beat(i.toFloat()) - (if (i == 0) 0f else 0f)) / .42f); if (p <= 0f) continue
            val turn = (if (i % 2 == 0) 1f else -1f) * (t * (5f - i) + (1 - easeOut(p)) * 70f)
            art.put(c, rings[i], CX, 930f, backOut(p, 1.2f) * lerp(1f, 1.16f, open) * (1 + .012f * beatP), p * lerp(1f, .34f, open), turn)
        }
        // lights
        for (i in 0 until 11) { val x = 40f + i * 100f; val y = 330f + 70f * sin(i * .9f); val on = .45f + .55f * max(0f, wave(t, BEAT * 2, i * .5f)); art.put(c, art.glow(hex(0xFFFFC04A)), x, y, .62f, .55f * on, add = true); c.drawCircle(x, y, 7f, solid(argb(.7f + .3f * on, hex(0xFFFFF1C4)))) }
        fall(c, t, 0, 15)
        for (i in 0..4) { val x = 140f + i * 200f; val y = 1716f + (if (i % 2 == 0) 0f else 34f); art.put(c, art.glow(hex(0xFFFF9A2E)), x, y - 40f, 1.7f + .1f * wave(t, .7f, i * .3f), .55f, add = true); art.put(c, lamp, x, y + 20f, .92f); flame(c, x, y - 28f, t, i) }
    }

    private fun flame(c: Canvas, x: Float, y: Float, t: Float, i: Int) {
        val s = 1f + .10f * wave(t, .37f + .05f * i, i * .2f); val dx = 7f * wave(t, .9f + .1f * i, i * .37f)
        fun drop(w: Float, h: Float) = Path().apply { moveTo(x + dx, y - h * s); cubicTo(x + w * .5f + dx * .5f, y - h * .55f, x + w, y - h * .2f, x, y + 4f); cubicTo(x - w, y - h * .2f, x - w * .5f + dx * .5f, y - h * .55f, x + dx, y - h * s); close() }
        c.drawPath(drop(26f, 74f), solid(hex(0xFFFF9A1F))); c.drawPath(drop(17f, 52f), solid(hex(0xFFFFD75A))); c.drawPath(drop(8f, 28f), solid(hex(0xFFFFFBE0)))
    }

    private fun fall(c: Canvas, t: Float, from: Int, to: Int) {
        val a = seg(t, beat(3.6f), beat(5f)); if (a <= 0f) return
        for (i in from until to) { val v = 120f + 130f * rnd(i, 31); val y = (rnd(i, 32) * 2200 + v * t).mod(2200f) - 140; val x = rnd(i, 33) * W + 70 * wave(t, 3.1f + 2 * rnd(i, 34), rnd(i, 35)); art.put(c, petals[i % 3], x, y, .40f + .45f * rnd(i, 36), a, rnd(i, 37) * 360 + t * 80 * (rnd(i, 38) - .5f), sx = .3f + .7f * abs(wave(t, 2.1f + rnd(i, 39), rnd(i, 40)))) }
    }

    override fun front(c: Canvas, t: Float) {
        val d = 1.1f * wave(t, 4.2f)
        val xs = floatArrayOf(70f, 250f, 830f, 1010f); val ks = intArrayOf(2, 0, 0, 2)
        for (i in xs.indices) art.hang(c, drops[ks[i]], xs[i], if (i == 0 || i == 3) 40f else 96f, 3.2f * wave(t, 3.1f + i * .3f, i * .2f))
        art.hang(c, string, CX, -14f, d * .25f)
        fall(c, t, 15, 19)
    }
}

// ================================================================================================ Little Star (baby shower)

/** The moon sleeps on a cloud, stars come down on strings, balloons in soft colours. */
internal class LittleStar(art: WishArt, input: WishInput) : WishScene(art, input) {
    private val soft = intArrayOf(hex(0xFFFF8FB1), hex(0xFF6FB6F2), hex(0xFFFFB45E), hex(0xFF9A86EE), hex(0xFF5CC7A8))
    private val ink = hex(0xFF5A4A8C)
    override val titleLook = TextLook("wish_brush", intArrayOf(hex(0xFFFF8DB4), hex(0xFFE8609A)), outline = Color.WHITE, outlineW = .060f, shadow = hex(0x402A1C60), shadowR = .08f, shadowDy = .04f, line = 1.26f)
    override val nameLook = TextLook("wish_fun", soft, outline = Color.WHITE, outlineW = .060f, outline2 = hex(0xFF7A68B8), outline2W = .080f, shadow = hex(0x332A1C60), shadowR = .06f, shadowDy = .05f, rainbow = soft)
    override val textLook = TextLook("wish_bold", ink, line = 1.32f, glow = hex(0xF2FFFFFF), glowR = .20f)
    override val fromLook = TextLook("wish_brush", hex(0xFFD6508C), glow = hex(0xF2FFFFFF), glowR = .20f)
    override val titleSize = 150f
    override val titleLines = 2
    override val titleWidth = 730f
    override val nameSize = 240f
    override val nameWidth = 760f
    override val textSize = 56f
    override val fromSize = 56f
    override val titleIn = In.POP
    override val nameIn = In.JUMP
    override val textIn = In.POP
    override val accent = hex(0xFFFFD98A)
    override val markColor = ink
    override val shineAlpha = .4f
    override val endColor = hex(0xFF2A1758)
    override val endDim = .84f
    override val top = 640f
    override val bottom = 1500f
    override val photoSize = 420f
    private lateinit var bg: Sprite
    private lateinit var moon: Sprite
    private lateinit var cloud: Sprite
    private lateinit var teddy: Sprite
    private lateinit var blocks: Sprite
    private val stars = ArrayList<Sprite>()
    private val balloons = ArrayList<Sprite>()

    override fun photo(p: Bitmap?) = roundPhoto(p!!, photoSize, 18f, intArrayOf(Color.WHITE, hex(0xFFFFE3EE), Color.WHITE), hex(0x40503A90))

    override fun build() {
        bg = art.pic(W, H, opaque = true) { c ->
            art.vertical(c, 0f, H, intArrayOf(hex(0xFFBFDDFB), hex(0xFFD9E2FC), hex(0xFFF8E2F0), hex(0xFFFFEFE2)), floatArrayOf(0f, .34f, .70f, 1f))
            for (i in 0 until 46) { val x = rnd(i, 51) * W; val y = rnd(i, 52) * 1500f; c.drawPath(starPath(x, y, 5f + 9f * rnd(i, 53), 5, .46f), solid(argb(.35f + .5f * rnd(i, 54), Color.WHITE))) }
            // hills of clouds below
            for ((y, col) in listOf(1610f to hex(0x99FFFFFF), 1700f to hex(0xCCFFFFFF), 1790f to Color.WHITE)) for (i in -1..7) c.drawCircle(i * 190f + (y % 200f), y + 90f + 26f * rnd(i + 3, y.toInt()), 150f + 40f * rnd(i + 5, y.toInt()), solid(col))
            art.grain(c, strength = 3)
        }
        cloud = art.pic(460f, 230f) { c -> val p = solid(Color.WHITE).apply { setShadowLayer(18f, 0f, 10f, hex(0x33503A90)) }; val q = Path().apply { addCircle(120f, 140f, 66f, Path.Direction.CW); addCircle(200f, 100f, 84f, Path.Direction.CW); addCircle(300f, 116f, 74f, Path.Direction.CW); addCircle(360f, 150f, 54f, Path.Direction.CW); addRoundRect(RectF(64f, 130f, 408f, 204f), 37f, 37f, Path.Direction.CW) }; c.drawPath(q, p) }
        moon = art.pic(480f, 480f) { c ->
            art.radial(c, 240f, 240f, 236f, hex(0x99FFF3C4), hex(0x00FFF3C4))
            val m = Path().apply { addCircle(240f, 240f, 168f, Path.Direction.CW) }; val cut = Path().apply { addCircle(318f, 196f, 140f, Path.Direction.CW) }; m.op(cut, Path.Op.DIFFERENCE)
            c.drawPath(m, solid().apply { shader = LinearGradient(80f, 80f, 300f, 420f, hex(0xFFFFF6CF), hex(0xFFFFC95E), Shader.TileMode.CLAMP) }); c.drawPath(m, pen(hex(0x66E09A2E), 4f))
            // it sleeps
            c.drawArc(RectF(128f, 226f, 168f, 254f), 10f, 160f, false, pen(hex(0xFF8A5A2A), 7f)); c.drawArc(RectF(150f, 292f, 196f, 322f), 20f, 140f, false, pen(hex(0xFF8A5A2A), 6f)); art.radial(c, 124f, 288f, 30f, hex(0x99FF8FA8), hex(0x00FF8FA8))
            // night cap
            val cap = Path().apply { moveTo(120f, 142f); cubicTo(150f, 40f, 280f, 20f, 372f, 96f); cubicTo(320f, 78f, 268f, 92f, 262f, 100f); close() }; c.drawPath(cap, solid().apply { shader = LinearGradient(120f, 40f, 370f, 140f, hex(0xFF8FB8F6), hex(0xFFB79AF0), Shader.TileMode.CLAMP) })
            c.drawLine(116f, 146f, 262f, 102f, pen(Color.WHITE, 26f)); c.drawCircle(378f, 104f, 24f, solid(Color.WHITE))
        }
        for (col in soft) stars.add(art.pic(130f, 130f) { c -> c.drawPath(starPath(65f, 68f, 52f, 5, .52f), solid(col).apply { style = Paint.Style.FILL_AND_STROKE; strokeWidth = 14f; strokeJoin = Paint.Join.ROUND }); c.drawPath(starPath(58f, 58f, 24f, 5, .52f), solid(hex(0x66FFFFFF))); c.drawCircle(52f, 70f, 4.6f, solid(ink)); c.drawCircle(78f, 70f, 4.6f, solid(ink)); c.drawArc(RectF(55f, 70f, 75f, 86f), 20f, 140f, false, pen(ink, 3.6f)) })
        for (col in longArrayOf(0xFFFF9DBB, 0xFF86C4F6, 0xFFFFC98A, 0xFFB6A5F4)) balloons.add(art.balloon(hex(col)))
        teddy = art.pic(420f, 470f) { c ->
            val fur = hex(0xFFD9A268); val d = hex(0xFFB67B42); val l = hex(0xFFF7DDB8)
            fun ball(x: Float, y: Float, r: Float, a: Int = fur, b: Int = d) = c.drawCircle(x, y, r, solid().apply { shader = RadialGradient(x - r * .3f, y - r * .35f, r * 1.5f, a, b, Shader.TileMode.CLAMP) })
            ball(120f, 88f, 50f); ball(300f, 88f, 50f); c.drawCircle(120f, 90f, 26f, solid(l)); c.drawCircle(300f, 90f, 26f, solid(l))
            ball(110f, 420f, 48f); ball(310f, 420f, 48f); c.drawOval(RectF(98f, 230f, 322f, 460f), solid().apply { shader = RadialGradient(180f, 300f, 200f, fur, d, Shader.TileMode.CLAMP) }); c.drawOval(RectF(142f, 280f, 278f, 440f), solid(l))
            ball(92f, 300f, 42f); ball(328f, 300f, 42f); c.drawOval(RectF(82f, 46f, 338f, 270f), solid().apply { shader = RadialGradient(170f, 110f, 220f, hex(0xFFE8B880), d, Shader.TileMode.CLAMP) })
            c.drawOval(RectF(152f, 150f, 268f, 238f), solid(l)); c.drawOval(RectF(186f, 156f, 234f, 188f), solid(hex(0xFF5A3418))); c.drawCircle(154f, 140f, 12f, solid(hex(0xFF3A2010))); c.drawCircle(266f, 140f, 12f, solid(hex(0xFF3A2010))); c.drawCircle(150f, 136f, 4f, solid(Color.WHITE)); c.drawCircle(262f, 136f, 4f, solid(Color.WHITE))
            c.drawPath(Path().apply { moveTo(210f, 188f); cubicTo(210f, 214f, 186f, 218f, 178f, 206f); moveTo(210f, 188f); cubicTo(210f, 214f, 234f, 218f, 242f, 206f) }, pen(hex(0xFF5A3418), 5f))
            c.drawPath(heartPath(210f, 352f, 40f), solid(hex(0xFFFF7FA4)))
        }
        blocks = art.pic(360f, 350f) { c -> toys(c) }
    }

    /** three wooden toy blocks: star, heart, moon */
    private fun toys(c: Canvas) {
        fun cube(x: Float, y: Float, col: Int, rot: Float, sign: (Canvas) -> Unit) {
            c.save(); c.rotate(rot, x + 75f, y + 75f)
            c.drawRoundRect(x, y, x + 150f, y + 150f, 22f, 22f, solid(col).apply { setShadowLayer(10f, 0f, 6f, hex(0x33503A90)) }); c.drawRoundRect(x + 14f, y + 14f, x + 136f, y + 136f, 14f, 14f, solid(hex(0xFFFFFAF2)))
            c.translate(x + 75f, y + 75f); sign(c); c.restore()
        }
        cube(20f, 180f, soft[1], -3f) { it.drawPath(starPath(0f, 2f, 42f, 5, .5f), solid(soft[2]).apply { style = Paint.Style.FILL_AND_STROKE; strokeWidth = 8f; strokeJoin = Paint.Join.ROUND }) }
        cube(186f, 184f, soft[0], 2f) { it.drawPath(crescentPath(0f, 0f, 40f), solid(soft[3])) }
        cube(100f, 26f, soft[4], 5f) { it.drawPath(heartPath(0f, 4f, 40f), solid(soft[0])) }
    }

    override fun back(c: Canvas, t: Float) {
        c.drawBitmap(bg.bmp, null, full, null)
        for (i in 0..3) { val x = ((i * 330f + t * (14f + 5 * i)) % (W + 500f)) - 250f; art.put(c, cloud, x, 300f + 170f * i, .55f + .12f * (i % 3), .75f) }
        for (i in 0..5) { val a = seg(t, beat(4f + i * .25f), beat(5f + i * .25f)); if (a > 0f) { val x = if (i % 2 == 0) 70f + 30 * i else W - 40f - 30 * i; art.hang(c, balloons[i % 4], x + 16 * wave(t, 3f + .3f * i, i * .2f), lerp(H + 100f, 640f + 190f * (i / 2) + 20 * wave(t, 2.6f, i * .3f), easeOut(a)), 3f * wave(t, 3f, i * .2f), .62f) } }
        art.put(c, moon, CX - 20f, 330f + 10 * wave(t, 4f), 1f + .015f * pulse(t, 4f), 1f, 3f * wave(t, 5f))
        val up = easeOut(seg(t, beat(4.4f), beat(5.6f))); if (up > 0f) art.put(c, teddy, 185f, lerp(H + 260f, 1666f, up), .74f, 1f, 2.2f * wave(t, 2f))
        val u2 = easeOut(seg(t, beat(4.8f), beat(6f))); if (u2 > 0f) art.put(c, blocks, 880f, lerp(H + 260f, 1690f, u2), .84f)
    }

    override fun front(c: Canvas, t: Float) {
        // a star comes down on every beat
        val xs = floatArrayOf(110f, 280f, 800f, 970f, 895f); val ys = floatArrayOf(470f, 250f, 230f, 500f, 350f)
        for (i in 0..4) {
            val p = clamp01((t - beat(if (i == 4) 3.5f else i.toFloat()) + .1f) / .6f); if (p <= 0f) continue
            val y = lerp(-140f, ys[i], elastic(p)); val sway = 12f * wave(t, 2.6f + .3f * i, i * .23f)
            c.drawLine(xs[i], -10f, xs[i] + sway, y - 44f, pen(hex(0xCCFFFFFF), 3.4f)); art.put(c, stars[i], xs[i] + sway, y, 1f + .05f * pulse(t, 5f), 1f, sway * .8f)
        }
        val tw = max(0f, wave(t, 1.4f)); art.put(c, art.glint(Color.WHITE), 640f, 250f, .8f * tw, tw); val t2 = max(0f, wave(t, 1.9f, .4f)); art.put(c, art.glint(Color.WHITE), 380f, 520f, .6f * t2, t2)
    }
}

// ================================================================================================ Two Hearts (anniversary)

/** A pen of light draws two golden hearts that hold on to each other, in a room full of candles. */
internal class TwoHearts(art: WishArt, input: WishInput) : WishScene(art, input) {
    override val titleLook = TextLook("wish_script", GOLD, GOLD_STOPS, outline = hex(0xFF6E3E08), outlineW = .010f, shadow = hex(0xB3180008), shadowR = .10f, shadowDy = .04f, shine = true)
    override val nameLook = TextLook("wish_script", ROSE, null, outline = hex(0xFF5E1F28), outlineW = .012f, shadow = hex(0xCC180008), shadowR = .10f, shadowDy = .04f, glow = hex(0x55FF7F9A), glowR = .20f, shine = true)
    override val textLook = TextLook("wish_text", hex(0xFFFFE9E4), line = 1.4f, shadow = hex(0xCC180008), shadowR = .14f)
    override val fromLook = TextLook("wish_brush", hex(0xFFFFD0A0), shadow = hex(0xCC180008), shadowR = .14f)
    override val titleSize = 160f
    override val titleLines = 2
    override val nameSize = 240f
    override val nameWidth = 900f
    override val textSize = 56f
    override val accent = hex(0xFFFFC98A)
    override val flash = hex(0xFFFFE3D0)
    override val top = 600f
    override val bottom = 1520f
    override val photoSize = 420f
    private lateinit var bg: Sprite
    private lateinit var candle: Sprite
    private val petals = ArrayList<Sprite>()
    private val one = heartPath(CX - 92f, 370f, 178f); private val two = heartPath(CX + 92f, 404f, 178f)
    private val m1 = PathMeasure(one, false); private val m2 = PathMeasure(two, false)
    private val part = Path(); private val pos = FloatArray(2)
    private val goldLine = pen(Color.WHITE, 15f).apply { shader = LinearGradient(CX - 280f, 200f, CX + 280f, 600f, GOLD, GOLD_STOPS, Shader.TileMode.CLAMP) }
    private val glowLine = pen(hex(0x66FFA84A), 34f).apply { maskFilter = BlurMaskFilter(20f, BlurMaskFilter.Blur.NORMAL) }

    override fun photo(p: Bitmap?) = roundPhoto(p!!, photoSize, 15f, ROSE, hex(0x99000000))

    override fun build() {
        bg = art.pic(W, H, opaque = true) { c ->
            art.vertical(c, 0f, H, intArrayOf(hex(0xFF3A0716), hex(0xFF5E0F26), hex(0xFF3A0818), hex(0xFF16030A)), floatArrayOf(0f, .36f, .72f, 1f))
            art.radial(c, CX, 420f, 760f, hex(0x66E0803A), hex(0x00E0803A)); art.radial(c, CX, H, 900f, hex(0x55FF9A3A), hex(0x00FF9A3A), 1.2f, .6f)
            // damask on the wall
            for (y in 0 until 12) for (x in 0 until 7) { val cx = x * 180f + (if (y % 2 == 0) 0f else 90f); val cy = y * 170f; c.drawPath(starPath(cx, cy, 50f, 4, .34f), pen(hex(0x1FFFC0A0), 2.6f)); c.drawPath(heartPath(cx, cy, 16f), solid(hex(0x1FFFC0A0))) }
            val g = LinearGradient(0f, 0f, W, H, intArrayOf(hex(0xFFE9C27A), hex(0xFF8F5E10), hex(0xFFF3DCA0), hex(0xFF9A6B1C)), null, Shader.TileMode.CLAMP)
            c.drawRoundRect(44f, 60f, W - 44, H - 60, 40f, 40f, pen(Color.WHITE, 4f).apply { shader = g }); c.drawRoundRect(60f, 76f, W - 60, H - 76, 30f, 30f, pen(Color.WHITE, 1.8f).apply { shader = g })
            art.grain(c, strength = 5)
        }
        candle = art.pic(120f, 330f) { c ->
            c.drawRoundRect(22f, 60f, 98f, 330f, 16f, 16f, solid().apply { shader = LinearGradient(22f, 0f, 98f, 0f, intArrayOf(hex(0xFFD8B79A), hex(0xFFFFF4E6), hex(0xFFE9CDB2), hex(0xFFB08A6A)), null, Shader.TileMode.CLAMP) })
            c.drawOval(RectF(22f, 48f, 98f, 76f), solid(hex(0xFFFFE6B8))); c.drawLine(60f, 62f, 60f, 40f, pen(hex(0xFF3A2010), 5f))
            c.drawPath(Path().apply { moveTo(26f, 66f); cubicTo(26f, 130f, 40f, 130f, 42f, 100f); cubicTo(44f, 84f, 52f, 84f, 54f, 74f); close() }, solid(hex(0xCCFFF4E6)))
        }
        for (col in longArrayOf(0xFFC21F45, 0xFFE8486A, 0xFF8E0F2E)) petals.add(art.petal(hex(col)))
    }

    private fun draw(c: Canvas, m: PathMeasure, p: Float, a: Float) {
        if (p <= 0f) return
        part.reset(); m.getSegment(0f, m.length * p, part, true)
        glowLine.alpha = (102 * a).toInt(); goldLine.alpha = (255 * a).toInt()
        c.drawPath(part, glowLine); c.drawPath(part, goldLine)
        if (p < 1f) { m.getPosTan(m.length * p, pos, null); art.put(c, art.glow(hex(0xFFFFE0A0)), pos[0], pos[1], 2.1f, 1f, add = true); art.put(c, art.glint(Color.WHITE), pos[0], pos[1], 1.1f, 1f, 45f) }
    }

    override fun back(c: Canvas, t: Float) {
        c.drawBitmap(bg.bmp, null, full, null)
        for (i in 0 until 20) { val y = (rnd(i, 61) * 2100f - t * (18f + 22f * rnd(i, 62))).mod(2100f) - 90f; art.put(c, art.bokeh(if (i % 3 == 0) hex(0xFFFF8FA0) else hex(0xFFFFC06A)), rnd(i, 63) * W + 20 * wave(t, 6f, rnd(i, 64)), y, .35f + .9f * rnd(i, 65), (.10f + .20f * rnd(i, 66)) * (.7f + .3f * wave(t, 3f, rnd(i, 67))), add = true) }
        val hit = beat(4f); val k = 1f + .03f * pulse(t, 4f) * seg(t, hit, hit + .2f)
        c.save(); c.scale(k, k, CX, 390f)
        draw(c, m1, smooth(seg(t, beat(.2f), beat(2.2f))), 1f); draw(c, m2, smooth(seg(t, beat(1.9f), beat(3.9f))), 1f)
        // the left heart lies over the right one where they cross below
        if (t > beat(3.9f)) { c.save(); c.clipRect(CX - 40f, 470f, CX + 40f, 620f); part.reset(); m1.getSegment(0f, m1.length, part, true); c.drawPath(part, goldLine); c.restore() }
        c.restore()
        val f = clamp01(1 - (t - hit) / .5f); if (t > hit && f > 0f) art.put(c, art.glow(hex(0xFFFFE0B0)), CX, 390f, 7f, f, add = true)
        for (i in 0..5) { val x = floatArrayOf(110f, 230f, 340f, 760f, 868f, 984f)[i]; val s = floatArrayOf(1f, .78f, .6f, .6f, .78f, 1f)[i]; val base = 1900f; art.put(c, art.glow(hex(0xFFFF9A3A)), x, base - 330f * s + 20f, 1.9f * s + .1f * wave(t, .6f, i * .3f), .6f, add = true); art.put(c, candle, x, base - 165f * s, s); fire(c, x, base - 292f * s, s, t, i) }
        fall(c, t, 0, 12)
    }
    private fun fire(c: Canvas, x: Float, y: Float, s: Float, t: Float, i: Int) {
        val dx = 6f * wave(t, .8f + .1f * i, i * .31f); val h = 70f * s * (1 + .08f * wave(t, .33f, i * .2f))
        fun drop(w: Float, k: Float) = Path().apply { moveTo(x + dx, y - h * k); cubicTo(x + w * .6f, y - h * .5f * k, x + w, y - h * .15f * k, x, y + 6f); cubicTo(x - w, y - h * .15f * k, x - w * .6f, y - h * .5f * k, x + dx, y - h * k); close() }
        c.drawPath(drop(22f * s, 1f), solid(hex(0xFFFFA22E))); c.drawPath(drop(13f * s, .68f), solid(hex(0xFFFFE07A))); c.drawPath(drop(7f * s, .36f), solid(hex(0xFFFFFDF0)))
    }
    private fun fall(c: Canvas, t: Float, from: Int, to: Int) {
        val a = seg(t, beat(3.8f), beat(5.2f)); if (a <= 0f) return
        for (i in from until to) { val v = 105f + 110f * rnd(i, 71); val y = (rnd(i, 72) * 2200 + v * t).mod(2200f) - 140; val x = rnd(i, 73) * W + 60 * wave(t, 3.6f + 2 * rnd(i, 74), rnd(i, 75)); art.put(c, petals[i % 3], x, y, .45f + .5f * rnd(i, 76), a, rnd(i, 77) * 360 + t * 70 * (rnd(i, 78) - .5f), sx = .28f + .72f * abs(wave(t, 2.3f + rnd(i, 79), rnd(i, 80)))) }
    }
    override fun front(c: Canvas, t: Float) = fall(c, t, 12, 16)
}

// ================================================================================================ For Mom (Mother's Day)

/** Flowers open one after the other and become a heart around a small beating one; the words stand below it. */
internal class ForMom(art: WishArt, input: WishInput) : WishScene(art, input) {
    private val deep = hex(0xFF7A2E4A)
    override val titleLook = TextLook("wish_script", intArrayOf(hex(0xFFE0608A), hex(0xFFB8325F), hex(0xFF8E1F47)), outline = hex(0xFFA82C56), outlineW = .008f, glow = hex(0xE6FFFBF7), glowR = .16f, shine = true)
    override val nameLook = TextLook("wish_script", intArrayOf(hex(0xFFD9A441), hex(0xFFAE7318), hex(0xFF84520A)), outline = hex(0xFF9A6410), outlineW = .009f, glow = hex(0xE6FFFBF7), glowR = .16f, shine = true)
    override val textLook = TextLook("wish_text", deep, line = 1.4f, glow = hex(0xE6FFFBF7), glowR = .18f)
    override val fromLook = TextLook("wish_brush", hex(0xFFB8325F), glow = hex(0xE6FFFBF7), glowR = .18f)
    override val titleSize = 150f
    override val titleLines = 2
    override val nameSize = 240f
    override val textSize = 56f
    override val fromSize = 52f
    override val markColor = deep
    override val accent = hex(0xFFFFB0C4)
    override val flash = hex(0xFFFFF1F3)
    override val shineAlpha = .5f
    override val endDim = .84f
    override val endColor = hex(0xFF2A0A3A)
    override val top = 850f
    override val bottom = 1640f
    override val photoSize = 380f
    private lateinit var bg: Sprite
    private lateinit var corner: Sprite
    private lateinit var heart: Sprite
    private lateinit var leaves: Sprite
    private class Bloom(val x: Float, val y: Float, val s: Sprite, val scale: Float, val turn: Float)
    private val blooms = ArrayList<Bloom>()
    private val petals = ArrayList<Sprite>()

    override fun photo(p: Bitmap?) = roundPhoto(p!!, photoSize, 14f, intArrayOf(hex(0xFFFFE3EA), hex(0xFFE88AA6), hex(0xFFFFF3F6)), hex(0x407A2E4A))

    override fun build() {
        bg = art.pic(W, H, opaque = true) { c ->
            art.vertical(c, 0f, H, intArrayOf(hex(0xFFFFFCF8), hex(0xFFFFF4F1), hex(0xFFFDE9EA)))
            val wash = longArrayOf(0xFFF7B0C0, 0xFFF9D2A8, 0xFFD9C2EE, 0xFFF6B8AE)
            for (i in 0 until 20) art.radial(c, rnd(i, 81) * W, rnd(i, 82) * H, 170f + 260f * rnd(i, 83), argb(.10f + .16f * rnd(i, 84), hex(wash[i % 4])), hex(wash[i % 4]) and 0xFFFFFF, 1f, .7f + .6f * rnd(i, 85))
            art.grain(c, strength = 5)
        }
        corner = art.pic(470f, 470f) { c -> bouquet(c, true, hex(0xFFE8567F), hex(0xFFF7A9BC), hex(0xFFC9A6E6), hex(0xFF7FA377), hex(0xFFA9C09A)) }
        heart = art.pic(300f, 300f) { c ->
            art.radial(c, 150f, 150f, 148f, hex(0x66FF8FAE), hex(0x00FF8FAE)); val p = heartPath(150f, 158f, 84f)
            c.drawPath(p, solid().apply { shader = RadialGradient(118f, 116f, 170f, intArrayOf(hex(0xFFFFC2D1), hex(0xFFF06A92), hex(0xFFC22F5F)), null, Shader.TileMode.CLAMP) })
            c.drawOval(RectF(92f, 104f, 128f, 132f), solid(hex(0x8CFFFFFF)))
        }
        // flowers in five colours, each drawn once
        val kinds = longArrayOf(0xFFE8567F, 0xFFF7A9BC, 0xFFFFC98F, 0xFFC9A6E6, 0xFFFFE3E8).mapIndexed { i, col -> art.pic(260f, 260f) { c -> rose(c, 130f, 130f, 116f, hex(col), i + 3) } }
        val path = heartPath(CX, 470f, 300f); val m = PathMeasure(path, false); val pos = FloatArray(2); val n = 30
        leaves = art.pic(W, H) { c ->
            val tan = FloatArray(2)
            for (i in 0 until 56) { m.getPosTan(m.length * i / 56f, pos, tan); val a = Math.toDegrees(kotlin.math.atan2(tan[1], tan[0]).toDouble()).toFloat(); leaf(c, pos[0], pos[1], 74f + 30f * rnd(i, 91), a + (if (i % 2 == 0) 58f else -58f) + 24f * (rnd(i, 92) - .5f), if (i % 3 == 0) hex(0xFF9DBB8A) else if (i % 3 == 1) hex(0xFF7FA377) else hex(0xFFB6C9A0)) }
        }
        // from the lower tip up both sides, so the heart closes at the top
        for (i in 0 until n) { val u = (if (i % 2 == 0) .5f + i / 2 / n.toFloat() else .5f - (i / 2 + 1) / n.toFloat()).mod(1f); m.getPosTan(m.length * u, pos, null); val big = i % 3 != 1; blooms.add(Bloom(pos[0], pos[1], kinds[(i * 2 + i / 3) % 5], (if (big) .52f else .38f) + .07f * rnd(i, 93), rnd(i, 94) * 360)) }
        for (col in longArrayOf(0xFFF7A9BC, 0xFFFFC98F, 0xFFE8567F)) petals.add(art.petal(hex(col)))
    }

    override fun back(c: Canvas, t: Float) {
        c.drawBitmap(bg.bmp, null, full, null)
        val hit = beat(4f); val k = 1f + .012f * pulse(t, 4f)
        art.put(c, corner, 200f, H - 200f, 1.06f, 1f, 270f + .7f * wave(t, 5f)); art.put(c, corner, W - 200f, H - 200f, 1.06f, 1f, 180f + .7f * wave(t, 5.6f, .4f))
        c.save(); c.scale(k, k, CX, 470f)
        val la = smooth(seg(t, beat(.6f), beat(3.8f))); if (la > 0f) art.put(c, leaves, CX, H / 2, lerp(.92f, 1f, la), la)
        blooms.forEachIndexed { i, b -> val p = clamp01((t - beat(.15f) - i * (hit - beat(.5f)) / blooms.size) / .38f); if (p > 0f) art.put(c, b.s, b.x, b.y, b.scale * backOut(p, 1.6f).coerceAtLeast(.01f), clamp01(p * 3), b.turn + (1 - easeOut(p)) * -70f + 2.5f * wave(t, 4f + rnd(i, 95), rnd(i, 96))) }
        c.restore()
        val hp = clamp01((t - hit) / .5f); if (hp > 0f) art.put(c, heart, CX, 470f, backOut(hp).coerceAtLeast(.01f) * (1f + .09f * pulse(t, 5f)), clamp01(hp * 3))
        val a = seg(t, beat(4f), beat(5.4f))
        if (a > 0f) for (i in 0 until 14) { val v = 95f + 110f * rnd(i, 101); val y = (rnd(i, 102) * 2200 + v * t).mod(2200f) - 140; val x = rnd(i, 103) * W + 60 * wave(t, 3.6f + 2 * rnd(i, 104), rnd(i, 105)); art.put(c, petals[i % 3], x, y, .4f + .45f * rnd(i, 106), a * .9f, rnd(i, 107) * 360 + t * 60 * (rnd(i, 108) - .5f), sx = .28f + .72f * abs(wave(t, 2.4f + rnd(i, 109), rnd(i, 110)))) }
        for (i in 0..3) { val tw = max(0f, wave(t, 1.5f + .3f * i, i * .27f)); art.put(c, art.glint(hex(0xFFFFE9B0)), floatArrayOf(200f, 890f, 330f, 760f)[i], floatArrayOf(300f, 380f, 640f, 610f)[i], .7f * tw, tw * a) }
    }
}
