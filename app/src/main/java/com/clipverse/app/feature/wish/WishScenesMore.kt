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
import com.clipverse.app.feature.wish.WishTime.BEAT
import com.clipverse.app.feature.wish.WishTime.beat
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private fun solid(color: Int = Color.WHITE) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
private fun pen(color: Int, w: Float) = solid(color).apply { style = Paint.Style.STROKE; strokeWidth = w; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

// ================================================================================================ Balloons (birthday)

/** A gift box jumps, opens, and out come balloons, confetti and the name in bright letters. */
internal class Balloons(art: WishArt, input: WishInput) : WishScene(art, input) {
    private val bright = intArrayOf(hex(0xFFFF3D7F), hex(0xFFFF9A1F), hex(0xFF14A9F5), hex(0xFF7A45F0), hex(0xFF1FBF62))
    override val titleLook = TextLook("wish_brush", intArrayOf(Color.WHITE), outline = hex(0xFFE8327C), outlineW = .055f, deep = hex(0xFFB01458), deepDy = .05f, shadow = hex(0x40701040), shadowR = .07f, shadowDy = .05f)
    override val nameLook = TextLook("wish_fun", bright, outline = Color.WHITE, outlineW = .05f, outline2 = hex(0xFF4A2A8A), outline2W = .078f, deep = hex(0xFF33186B), deepDy = .06f, shadow = hex(0x40301060), shadowR = .06f, shadowDy = .05f, rainbow = bright)
    override val textLook = TextLook("wish_bold", hex(0xFF4A2A8A), line = 1.3f, glow = hex(0xF2FFFFFF), glowR = .20f, shadow = hex(0xB3FFFFFF), shadowR = .1f)
    override val fromLook = TextLook("wish_brush", hex(0xFFD81B66), glow = hex(0xF2FFFFFF), glowR = .20f, shadow = hex(0xB3FFFFFF), shadowR = .1f)
    override val titleSize = 152f
    override val nameSize = 260f
    override val textSize = 56f
    override val fromSize = 56f
    override val titleIn = In.POP
    override val nameIn = In.JUMP
    override val textIn = In.POP
    override val accent = hex(0xFFFF6FA5)
    override val top = 290f
    override val bottom = 1330f
    override val endDim = .84f
    override val endColor = hex(0xFF220B40)

    private lateinit var bg: Sprite
    private lateinit var cake: Sprite
    private lateinit var box: Sprite
    private lateinit var lid: Sprite
    private lateinit var flagsL: Sprite
    private val bal = ArrayList<Sprite>()
    private val conf = Confetti(intArrayOf(hex(0xFFFF3D7F), hex(0xFFFFC21F), hex(0xFF14A9F5), hex(0xFF7A45F0), hex(0xFF2BD66B), Color.WHITE), 34, 6, 1.1f)

    override fun photo(p: Bitmap?) = roundPhoto(p!!, photoSize, 18f, intArrayOf(Color.WHITE, Color.WHITE), hex(0x59501050))

    override fun build() {
        bg = art.pic(W, H, opaque = true) { c ->
            art.vertical(c, 0f, H, intArrayOf(hex(0xFF67CDFF), hex(0xFFA9E4FF), hex(0xFFFFEAF4), hex(0xFFFFC9E0), hex(0xFFFFA9CC)), floatArrayOf(0f, .28f, .56f, .8f, 1f))
            for (i in 0 until 60) { val r = 8f + 46f * rnd(i, 3) * rnd(i, 4); c.drawCircle(rnd(i, 5) * W, rnd(i, 6) * H, r, solid(argb(.10f + .16f * rnd(i, 7), Color.WHITE))) }
            // clouds
            for (q in listOf(floatArrayOf(150f, 640f, 1f), floatArrayOf(930f, 480f, .85f), floatArrayOf(880f, 1180f, 1.1f), floatArrayOf(120f, 1260f, .9f))) for (i in 0 until 7) c.drawCircle(q[0] + (i - 3) * 52f * q[2], q[1] + 16f * sin(i * 1.7).toFloat(), (46f + 26f * sin(i * .52 + .2).toFloat()) * q[2], solid(hex(0x59FFFFFF)).apply { maskFilter = BlurMaskFilter(16f, BlurMaskFilter.Blur.NORMAL) })
            art.radial(c, CX, 800f, 760f, hex(0x8CFFFFFF), hex(0x00FFFFFF), .9f, 1.1f)
            // table
            c.drawOval(-200f, 1690f, W + 200, 2120f, solid().apply { shader = LinearGradient(0f, 1690f, 0f, H, hex(0xFFFF7FB4), hex(0xFFE8327C), Shader.TileMode.CLAMP) })
            for (i in 0 until 46) { val x = rnd(i, 13) * W; val y = 1748 + rnd(i, 14) * 170; c.drawCircle(x, y, 9f, solid(hex(0x40FFFFFF))) }
            art.grain(c, strength = 5)
        }
        cake = art.cake(hex(0xFFFF7FB4), hex(0xFFFFE2B8), hex(0xFFE9F2FF))
        val g = art.giftBox(hex(0xFFFF3D7F), hex(0xFFFFD23F)); box = g.first; lid = g.second
        for (col in intArrayOf(hex(0xFFFF3D7F), hex(0xFF14A9F5), hex(0xFFFFB81F), hex(0xFF7A45F0), hex(0xFF2BC96A))) bal.add(art.balloon(col))
        flagsL = art.bunting(620f, 74f, intArrayOf(hex(0xFFFF3D7F), hex(0xFFFFC21F), hex(0xFF14A9F5), hex(0xFF7A45F0), hex(0xFF2BC96A)), 8)
    }

    override fun back(c: Canvas, t: Float) {
        c.drawBitmap(bg.bmp, null, full, null)
        art.hang(c, flagsL, 250f, 8f, 1.2f * wave(t, 4f)); art.hang(c, flagsL, 830f, 8f, 1.2f * wave(t, 4.4f, .3f))
        val open = beat(4f)
        for (i in 0 until 12) {
            // they come out of the box, then stay at the sides
            val left = i % 2 == 0; val d = t - open - i * .07f; if (d <= 0f) continue
            val e = easeOut(clamp01(d / 1.9f)); val row = i / 2
            val x = lerp(CX, (if (left) 40f else W - 40f) + (if (left) 1 else -1) * 92f * rnd(i, 71), e) + 15 * wave(t, 3.4f, rnd(i, 72)); val y = lerp(1420f, 420f + 205f * row + 70 * rnd(i, 76), e) + 18 * wave(t, 2.8f, rnd(i, 73))
            art.put(c, bal[i % bal.size], x, y, lerp(.3f, .74f + .24f * rnd(i, 74), e), 1f, 6f * wave(t, 3f, rnd(i, 75)))
        }
        val a = seg(t, beat(4.6f), beat(5.4f))
        if (a > 0f) { val y = lerp(2200f, 1560f, backOut(a, 1.1f)); art.put(c, cake, CX, y, .92f); if (a >= 1f || t > beat(5.2f)) { c.save(); c.translate(CX, y); c.scale(.92f, .92f); art.flames(c, 0f, 0f, t, seg(t, beat(5.2f), beat(6f))); c.restore() } }
        if (t > beat(4f)) conf.rain(c, t, seg(t, beat(5f), beat(7f)), .9f)
        for ((i, b) in listOf(8f, 12f).withIndex()) { val d = t - beat(b); conf.shot(c, d, -20f, 1500f, 62f, 40f, 2700f, 44, 1500 + i * 300); conf.shot(c, d, W + 20f, 1500f, 118f, 40f, 2700f, 44, 1600 + i * 300) }
    }

    override fun intro(c: Canvas, t: Float) {
        val d = t - BEAT * .95f; if (d < 0) return
        val open = beat(4f)
        val b = t / BEAT; val fr = b - kotlin.math.floor(b)
        val hop = if (t < open) kotlin.math.abs(sin(fr * PI)).toFloat() * (30f + 34f * seg(t, beat(1f), open)) else 0f
        val squash = 1f + .07f * exp(-9f * fr)
        val rock = if (t < open) wave(t, .28f) * (2f + 6f * seg(t, beat(1f), open)) * (1 - fr) else 0f
        val leave = smooth(seg(t, open + .12f, open + .5f))
        val y = 1010f - hop; val s = backOut(clamp01(d / .32f)) * (1 - .9f * leave); if (s <= 0.02f) return
        c.drawOval(CX - 250f * s, 1250f, CX + 250f * s, 1300f, solid(argb(.20f * (1 - leave), hex(0xFF7A1040))))
        c.save(); c.translate(CX, y + 270f); c.rotate(rock); c.scale(s * 1.16f * squash, s * 1.16f / squash)
        art.put(c, box, 0f, -190f, 1f)
        val up = if (t > open) t - open else 0f
        art.put(c, lid, 260f * up * 2, -420f - 2600f * up + 2200f * up * up, 1f, 1f, 300f * up)
        c.restore()
        if (t < open) art.put(c, art.glow(hex(0xFFFFE27A)), CX, y - 160f, 3.2f, .55f * pulse(t, 3f) * seg(t, beat(1f), open), sy = .5f, add = true)
        else art.put(c, art.glow(hex(0xFFFFF3B8)), CX, y - 100f, 9f * (1 + up * 2), clamp01(1 - up / .4f), add = true)
    }

    override fun front(c: Canvas, t: Float) { val d = t - beat(4f); conf.shot(c, d, CX, 980f, 90f, 130f, 2900f, 110, 100, 2.3f) }
}

// ================================================================================================ Rose Gold (birthday)

/** Satin, roses and rose gold letters. */
internal class RoseGold(art: WishArt, input: WishInput) : WishScene(art, input) {
    private val wine = hex(0xFF6B2A34)
    private val foil = intArrayOf(hex(0xFFE7A798), hex(0xFFC1705F), hex(0xFF8E4136), hex(0xFFB96454), hex(0xFFE9AE9E), hex(0xFFA3503F)); private val foilS = floatArrayOf(0f, .28f, .5f, .6f, .8f, 1f)
    override val titleLook = TextLook("wish_script", foil, foilS, outline = hex(0xFFB5634F), outlineW = .008f, shadow = hex(0x66FFFFFF), shadowR = .05f, shadowDy = .02f, glow = hex(0xCCFFF6F2), glowR = .16f, shine = true)
    override val nameLook = TextLook("wish_script", intArrayOf(hex(0xFFA64B49), hex(0xFF7A2A36), hex(0xFF5A1826)), outline = hex(0xFF7E2E38), outlineW = .009f, glow = hex(0xE6FFF6F2), glowR = .15f, shadow = hex(0x33601020), shadowR = .05f, shadowDy = .03f, shine = true)
    override val textLook = TextLook("wish_text", wine, line = 1.4f, glow = hex(0xCCFFF4F0), glowR = .18f)
    override val fromLook = TextLook("wish_brush", hex(0xFFA84B4A), glow = hex(0xCCFFF4F0), glowR = .18f)
    override val titleSize = 180f
    override val titleWidth = 800f
    override val nameSize = 320f
    override val nameWidth = 800f
    override val markColor = hex(0xFF5A1826)
    override val textSize = 54f
    override val fromSize = 52f
    override val accent = hex(0xFFFFB9A4)
    override val shineAlpha = .6f
    override val top = 330f
    override val bottom = 1540f
    override val endDim = .84f
    override val endColor = hex(0xFF220B40)

    private lateinit var bg: Sprite
    private lateinit var heart: Sprite
    private lateinit var heart2: Sprite
    private lateinit var tl: Sprite
    private lateinit var br: Sprite
    private lateinit var petal: Sprite
    private val conf = Confetti(intArrayOf(hex(0xFFE9A090), hex(0xFFFFD9CE), hex(0xFFC77463), hex(0xFFFFF3EE), hex(0xFFF2C27A)), 34, 12, .8f)

    override fun photo(p: Bitmap?) = roundPhoto(p!!, photoSize, 15f, foil, hex(0x59501820))

    override fun build() {
        bg = art.pic(W, H, opaque = true) { c ->
            c.drawBitmap(silk(), null, full, Paint(Paint.FILTER_BITMAP_FLAG))
            art.radial(c, CX, 900f, 980f, hex(0xE0FFF7F4), hex(0x00FFF7F4), .74f, 1f)
            val dust = intArrayOf(hex(0xFFE9A090), hex(0xFFC77463), hex(0xFFFFE3DA), hex(0xFFB05A4A), hex(0xFFF3C9A0))
            glitterDust(c, H, -330f, 9000, dust, 3); glitterDust(c, 0f, 230f, 5000, dust, 8)
            val g = LinearGradient(0f, 0f, W, H, intArrayOf(hex(0xFFE9AE9E), hex(0xFFA3503F), hex(0xFFF3C6B8), hex(0xFFB5634F)), null, Shader.TileMode.CLAMP)
            // arch frame
            for ((o, w) in listOf(64f to 5f, 82f to 2.2f)) { val p = Path().apply { moveTo(o, H - o - 10); lineTo(o, 620f); arcTo(o, 620f - (W / 2 - o), W - o, 620f + (W / 2 - o), 180f, 180f, false); lineTo(W - o, H - o - 10); close() }; c.drawPath(p, pen(Color.WHITE, w).apply { shader = g }) }
            art.grain(c, strength = 5)
        }
        heart = art.foilHeart(hex(0xFFFFE6DE), hex(0xFFEBA999), hex(0xFFB5604F)); heart2 = art.foilHeart(Color.WHITE, hex(0xFFFFE3E0), hex(0xFFE9AFA6))
        val r1 = hex(0xFFF0A9A0); val r2 = hex(0xFFF9D3CB); val r3 = hex(0xFFD9786F)
        tl = art.pic(470f, 470f) { c -> bouquet(c, false, r1, r2, r3) }
        br = art.pic(470f, 470f) { c -> c.rotate(180f, 235f, 235f); bouquet(c, false, r2, r1, r3) }
        petal = art.petal(hex(0xFFF2AFA6))
    }

    /** soft folds of satin */
    private fun silk(): Bitmap {
        val w = 270; val h = 480; val px = IntArray(w * h); val a = hex(0xFFFFF1EC); val b = hex(0xFFE3A294); val d = hex(0xFFC98172)
        for (y in 0 until h) for (x in 0 until w) {
            val u = x / w.toDouble(); val v = y / h.toDouble() * 1.78
            val f = sin(5.2 * (u * .9 + .42 * v + .30 * sin(2.6 * v + 1.1) + .10 * sin(6.5 * v + 3 * u))) * .5 + .5
            val g = sin(11 * (u * .5 - .35 * v + .14 * sin(4 * v))) * .5 + .5
            val z = (.72 * f + .28 * g).toFloat()
            px[y * w + x] = if (z > .45f) mix(b, a, smooth((z - .45f) / .55f)) else mix(d, b, smooth(z / .45f))
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    override fun back(c: Canvas, t: Float) {
        c.drawBitmap(bg.bmp, null, full, null)
        val a = seg(t, beat(3.4f), beat(5f))
        for (i in 0 until 6) { val left = i % 2 == 0; val e = easeOut(clamp01(a * 1.6f - i * .1f)); val x = (if (left) 96f else W - 96f) + 40 * (rnd(i, 1) - .5f) + 13 * wave(t, 3.6f, rnd(i, 2)); val y = lerp(H + 400, 900f + 250f * (i / 2) + 90f * rnd(i, 3) + (if (left) 80 else 0), e) + 16 * wave(t, 3f, rnd(i, 4)); art.put(c, if (i % 3 == 0) heart2 else heart, x, y, .62f + .2f * rnd(i, 5), 1f, 6f * wave(t, 3.2f, rnd(i, 6))) }
        art.put(c, br, W - 205f, H - 215f, 1f, 1f, .8f * wave(t, 5f)); art.put(c, tl, 215f, 205f, 1f, 1f, .8f * wave(t, 5.5f, .4f))
        for (i in 0 until 30) { val s = max(0f, wave(t, 1.1f + rnd(i, 31) * 1.5f, rnd(i, 32))); art.put(c, art.glint(hex(0xFFFFF4EE)), rnd(i, 33) * W, if (i % 2 == 0) H - 380 * rnd(i, 34) else 420 * rnd(i, 34), .16f + .34f * rnd(i, 36), s) }
        if (t > beat(4f)) conf.rain(c, t, seg(t, beat(4.4f), beat(6f)) * .9f, .7f)
        val e = t - beat(12f); conf.shot(c, e, 0f, 1500f, 64f, 40f, 2300f, 40, 700); conf.shot(c, e, W, 1500f, 116f, 40f, 2300f, 40, 900)
    }

    override fun intro(c: Canvas, t: Float) {
        // a foil heart grows with every beat and bursts
        val d = t - BEAT * .95f; if (d < 0) return
        val hit = beat(4f); val n = seg(t, beat(1f), hit)
        val burst = t - hit
        if (burst < 0f) { val s = backOut(clamp01(d / .3f)) * (1.25f + .9f * n + .16f * pulse(t, 4f)); art.put(c, art.glow(hex(0xFFFFD9CE)), CX, 860f, 8f, .8f * n + .2f); art.put(c, heart, CX + 5f * wave(t, .13f) * n * n, 860f + 170f * s, s, 1f, 2.4f * wave(t, .9f)) }
        else if (burst < .3f) art.put(c, art.glow(Color.WHITE), CX, 860f, 10f + 30f * burst, 1 - burst / .3f)
    }

    override fun front(c: Canvas, t: Float) {
        val d = t - beat(4f); conf.shot(c, d, CX, 880f, 90f, 360f, 2300f, 110, 100, 2.4f)
        if (d in 0f..2.4f) for (i in 0 until 22) { val a = rnd(i, 51) * 6.283f; val e = (1 - exp(-2.2f * d)) / 2.2f; val v = 500 + 1500 * rnd(i, 52); art.put(c, petal, CX + cos(a) * v * e, 880f + sin(a) * v * e + 260 * d * d, .5f + .5f * rnd(i, 53), clamp01((2.4f - d) / .6f), d * 200 * (rnd(i, 54) - .5f), sx = .3f + .7f * kotlin.math.abs(wave(d, 1.1f, rnd(i, 55)))) }
    }
}

/** roses with leaves for a corner (upper left), 470 x 470 */
internal fun bouquet(c: Canvas, big: Boolean, a: Int, b: Int, d: Int, green: Int = hex(0xFF7F9A7C), green2: Int = hex(0xFF9FB59A)) {
    val l = listOf(floatArrayOf(150f, 170f, 230f, 14f), floatArrayOf(160f, 150f, 240f, 42f), floatArrayOf(130f, 190f, 250f, 68f), floatArrayOf(110f, 200f, 210f, 96f), floatArrayOf(230f, 110f, 200f, -8f), floatArrayOf(250f, 120f, 180f, 24f), floatArrayOf(90f, 260f, 170f, 74f), floatArrayOf(300f, 80f, 150f, 6f), floatArrayOf(60f, 300f, 150f, 100f), floatArrayOf(190f, 190f, 190f, 50f))
    for ((i, q) in l.withIndex()) leaf(c, q[0], q[1], q[2], q[3], if (i % 2 == 0) green else green2)
    // thin twigs with berries
    for ((i, q) in listOf(floatArrayOf(300f, 200f, 20f), floatArrayOf(210f, 290f, 62f), floatArrayOf(330f, 130f, 2f)).withIndex()) { c.save(); c.translate(q[0], q[1]); c.rotate(q[2]); c.drawLine(-60f, 0f, 90f, 0f, pen(green, 3f)); for (k in 0..4) { c.drawCircle(-10f + k * 25f, (if (k % 2 == 0) -13f else 13f), 7f, solid(mix(d, Color.WHITE, .25f + .1f * i))); c.drawLine(-22f + k * 25f, 0f, -10f + k * 25f, (if (k % 2 == 0) -10f else 10f), pen(green, 2f)) }; c.restore() }
    rose(c, 250f, 92f, 74f, b, 3); rose(c, 92f, 262f, 78f, d, 4); rose(c, 236f, 214f, 66f, a, 5); rose(c, 346f, 62f, 50f, d, 7); rose(c, 58f, 372f, 50f, b, 8)
    rose(c, 118f, 118f, if (big) 122f else 112f, a, 1)
}

// ================================================================================================ Crescent (Eid)

/** Night with a golden crescent and swinging lanterns over a mosque. */
internal class CrescentNight(art: WishArt, input: WishInput) : WishScene(art, input) {
    override val titleLook = TextLook("wish_script", GOLD, GOLD_STOPS, outline = hex(0xFFE2AE45), outlineW = .008f, shadow = hex(0xCC021018), shadowR = .10f, shadowDy = .03f, glow = hex(0x66FFB547), glowR = .16f, shine = true)
    override val nameLook = TextLook("wish_brush", intArrayOf(Color.WHITE, hex(0xFFFFF0C9)), shadow = hex(0xD9021018), shadowR = .12f, shadowDy = .03f, glow = hex(0x8055E0C0), glowR = .16f, shine = true)
    override val textLook = TextLook("wish_text", hex(0xFFF1FBF6), shadow = hex(0xE6021018), shadowR = .22f, line = 1.4f)
    override val fromLook = TextLook("wish_brush", hex(0xFFFFDF9A), shadow = hex(0xE6021018), shadowR = .22f)
    override val titleSize = 230f
    override val nameSize = 220f
    override val accent = hex(0xFFFFD98A)
    override val flash = hex(0xFFFFE9B8)
    override val top = 540f
    override val bottom = 1350f
    override val photoSize = 360f

    private lateinit var bg: Sprite
    private lateinit var moon: Sprite
    private lateinit var mosque: Sprite
    private lateinit var star: Sprite
    private val lamps = ArrayList<Sprite>()
    // x, chain, size, on which beat it comes down
    private val spotsL = listOf(floatArrayOf(112f, 190f, .90f, 1f), floatArrayOf(968f, 235f, .90f, 2f), floatArrayOf(276f, 40f, .72f, 3f), floatArrayOf(806f, 70f, .72f, 3.4f))

    override fun build() {
        bg = art.pic(W, H, opaque = true) { c ->
            art.vertical(c, 0f, H, intArrayOf(hex(0xFF020C18), hex(0xFF06263A), hex(0xFF0B4A55), hex(0xFF1B7A72), hex(0xFF8FBF8A), hex(0xFF0A2A30)), floatArrayOf(0f, .32f, .62f, .82f, .925f, 1f))
            art.starPattern(c, W, 1500f, hex(0x0FFFE9B0)); art.radial(c, CX, 330f, 760f, hex(0x5CFFD98A), hex(0x00FFD98A)); art.radial(c, CX, 1700f, 700f, hex(0x73FFD58A), hex(0x00FFD58A), 1.3f, .5f)
            art.stars(c, 210, 1300f, 41, hex(0xFFFFF6DC)); art.grain(c)
        }
        moon = art.pic(460f, 460f) { c ->
            art.radial(c, 230f, 230f, 228f, hex(0x73FFD27A), hex(0x00FFD27A))
            val p = crescentPath(230f, 236f, 150f, .80f, .30f, -.16f)
            c.drawPath(p, solid(hex(0xB3FFB547)).apply { maskFilter = BlurMaskFilter(24f, BlurMaskFilter.Blur.NORMAL) })
            c.drawPath(p, solid().apply { shader = LinearGradient(110f, 90f, 330f, 390f, GOLD, GOLD_STOPS, Shader.TileMode.CLAMP) })
            c.drawPath(p, pen(hex(0xB3FFF6D0), 2.4f))
        }
        star = art.pic(150f, 150f) { c -> val s = starPath(75f, 75f, 48f, 5, .44f); c.drawPath(s, solid(hex(0xCCFFB547)).apply { maskFilter = BlurMaskFilter(14f, BlurMaskFilter.Blur.NORMAL) }); c.drawPath(s, solid().apply { shader = LinearGradient(40f, 30f, 110f, 120f, hex(0xFFFFF7D1), hex(0xFFE2A93A), Shader.TileMode.CLAMP) }) }
        mosque = art.mosque(hex(0xFF0A3A46), hex(0xFF03141C), hex(0xFFFFC765), hex(0x40FFE3A0))
        for (q in spotsL) lamps.add(art.fanous(q[1], if (lamps.size % 2 == 0) hex(0xFFFFB84A) else hex(0xFFFF9A5A)))
    }

    override fun back(c: Canvas, t: Float) {
        c.drawBitmap(bg.bmp, null, full, null)
        for (i in 0 until 18) { val a = max(0f, wave(t, 1.5f + 2 * rnd(i, 91), rnd(i, 92))); art.put(c, art.glint(hex(0xFFFFF1CC)), rnd(i, 93) * W, 40 + rnd(i, 94) * 1050, .14f + .2f * rnd(i, 95), a * .9f, add = true) }
        art.put(c, mosque, CX, 1820f - 280f)
        c.drawRect(0f, 1819f, W, H, ground)
        // golden dust rises
        for (i in 0 until 26) { val y = 1700 - ((rnd(i, 21) * 1500 + t * (26 + 50 * rnd(i, 22))).mod(1500f)); art.put(c, art.glow(hex(0xFFFFD27A)), rnd(i, 23) * W + 26 * wave(t, 5f, rnd(i, 24)), y, .05f + .09f * rnd(i, 25), .75f * (.6f + .4f * wave(t, 1.7f, rnd(i, 26))), add = true) }
        val m = seg(t, BEAT, beat(2f)); val e = backOut(m, 1.2f)
        if (m > 0f) {
            art.put(c, art.glow(hex(0xFFFFC765)), CX, 330f, 4.6f + .3f * wave(t, 4f), .5f * m, add = true)
            art.put(c, moon, CX, 330f, e.coerceAtLeast(.01f), clamp01(m * 3), (1 - easeOut(m)) * -70f + 1.5f * wave(t, 6f))
            val s = seg(t, beat(3f), beat(3.6f)); if (s > 0f) art.put(c, star, CX + 58f, 296f, backOut(s), 1f, (1 - s) * 180 + 6f * wave(t, 5f))
        }
        for ((i, q) in spotsL.withIndex()) {
            val d = t - beat(q[3]); if (d < 0) continue
            val p = clamp01(d / .9f); val drop = lerp(-(q[1] + 420f), -10f, elastic(p))
            art.hang(c, lamps[i], q[0], drop, (2.2f + 5f * exp(-1.2f * d)) * wave(t, 2.6f, i * .27f), q[2])
        }
    }
    private val ground = solid(hex(0xFF03141C))
}

// ================================================================================================ Sunrise (Jumma)

/** The night turns into a clear morning behind a mosque. */
internal class Sunrise(art: WishArt, input: WishInput) : WishScene(art, input) {
    private val green = hex(0xFF0B4F47)
    override val titleLook = TextLook("wish_script", intArrayOf(hex(0xFF17806F), hex(0xFF0B5A4F), hex(0xFF063F38)), outline = hex(0xFF0B5A4F), outlineW = .008f, glow = hex(0xE6FFFDF2), glowR = .16f, shadow = hex(0x33003A30), shadowR = .05f, shadowDy = .02f, shine = true)
    override val nameLook = TextLook("wish_brush", intArrayOf(hex(0xFFE0A02E), hex(0xFFB9761A), hex(0xFF8E5510)), glow = hex(0xF2FFFDF2), glowR = .16f, shadow = hex(0x40603000), shadowR = .05f, shadowDy = .025f, shine = true)
    override val textLook = TextLook("wish_text", green, line = 1.4f, glow = hex(0xE6FFFDF2), glowR = .2f)
    override val fromLook = TextLook("wish_brush", hex(0xFF9A5F14), glow = hex(0xE6FFFDF2), glowR = .2f)
    override val titleSize = 200f
    override val nameSize = 230f
    override val accent = hex(0xFFFFD27A)
    override val flash = hex(0xFFFFF6DC)
    override val shineAlpha = .5f
    override val top = 190f
    override val bottom = 1230f
    override val photoSize = 400f
    override val endDim = .84f
    override val endColor = hex(0xFF220B40)

    private lateinit var night: Sprite
    private lateinit var day: Sprite
    private lateinit var mosque: Sprite
    private lateinit var dark: Sprite
    private lateinit var sun: Sprite
    private lateinit var cloud: Sprite
    private val p = solid(); private val path = Path()
    private val bird = pen(hex(0xFF2E6A62), 4.4f)

    override fun photo(p: Bitmap?) = roundPhoto(p!!, photoSize, 14f, intArrayOf(hex(0xFFFFE9A6), hex(0xFFC98A1E), hex(0xFFFFF3C4)), hex(0x40204038))

    override fun build() {
        night = art.pic(W, H, opaque = true) { c -> art.vertical(c, 0f, H, intArrayOf(hex(0xFF03182A), hex(0xFF0A3B4C), hex(0xFF1F6F70), hex(0xFFE9A25E)), floatArrayOf(0f, .45f, .72f, .95f)); art.stars(c, 200, 1300f, 7); art.grain(c) }
        day = art.pic(W, H, opaque = true) { c -> art.vertical(c, 0f, H, intArrayOf(hex(0xFFBFE6E0), hex(0xFFE3F4EA), hex(0xFFFFF8E2), hex(0xFFFFE4AE), hex(0xFFFFC777)), floatArrayOf(0f, .26f, .52f, .74f, .92f)); art.starPattern(c, W, 1250f, hex(0x141F8A78)); art.radial(c, CX, 700f, 760f, hex(0xA6FFFEF6), hex(0x00FFFEF6), .95f, 1f); art.grain(c, strength = 5) }
        mosque = art.mosque(hex(0xFF23927E), hex(0xFF0A4F46), hex(0xFFFFE08A), hex(0x66FFF3C4)); dark = art.mosque(hex(0xFF0A3440), hex(0xFF03161E), hex(0xFFFFC765))
        sun = art.pic(700f, 700f) { c -> art.radial(c, 350f, 350f, 348f, hex(0xE6FFE9A6), hex(0x00FFD27A)); c.drawCircle(350f, 350f, 170f, solid().apply { shader = RadialGradient(350f, 350f, 170f, intArrayOf(hex(0xFFFFFDF0), hex(0xFFFFF0B8), hex(0xFFFFD36A)), null, Shader.TileMode.CLAMP) }) }
        cloud = art.pic(520f, 200f, detail = .6f) { c -> for (i in 0 until 9) { val u = i / 8f; c.drawCircle(80f + u * 360f, 120f - 34f * sin(u * PI).toFloat() - 14f * (i % 2), 34f + 32f * sin(u * PI).toFloat(), solid(hex(0xCCFFFFFF)).apply { maskFilter = BlurMaskFilter(14f, BlurMaskFilter.Blur.NORMAL) }) } }
    }

    override fun back(c: Canvas, t: Float) {
        val m = smooth(seg(t, BEAT, beat(4.3f)))
        if (m < 1f) c.drawBitmap(night.bmp, null, full, null)
        if (m > 0f) { p.alpha = (m * 255).toInt(); p.shader = null; c.drawBitmap(day.bmp, null, full, p); p.alpha = 255 }
        val sy = lerp(1960f, 1335f, easeOut(seg(t, BEAT, beat(5f))))
        // slow rays
        if (m > .1f) { for (i in 0 until 14) { val a0 = (i * 360.0 / 14 + t * 3.2) * PI / 180; val a1 = a0 + .13; path.rewind(); path.moveTo(CX, sy); path.lineTo((CX + cos(a0) * 1500).toFloat(), (sy + sin(a0) * 1500).toFloat()); path.lineTo((CX + cos(a1) * 1500).toFloat(), (sy + sin(a1) * 1500).toFloat()); path.close(); p.color = argb(.20f * m, hex(0xFFFFF6D0)); c.drawPath(path, p) } }
        art.put(c, sun, CX, sy, 1.12f + .02f * wave(t, 3f), .35f + .65f * m)
        for (i in 0 until 5) { val x = (rnd(i, 3) * 1500 + t * (12 + 16 * rnd(i, 4))).mod(1560f) - 240; art.put(c, cloud, x, 150f + 250f * i * .8f + 60 * rnd(i, 5), .6f + .6f * rnd(i, 6), .75f * m) }
        art.put(c, dark, CX, 1800f - 280f, 1f, 1f); if (m > 0f) art.put(c, mosque, CX, 1800f - 280f, 1f, m)
        p.color = mix(hex(0xFF03161E), hex(0xFF0A4F46), m); c.drawRect(0f, 1799f, W, H, p)
        // birds
        if (m > .3f) for (i in 0 until 9) { val g = i / 5; val x = -160 + ((t * (92f + 10 * g) + 330f + g * 560 - (i % 5) * 62f).mod(1500f)); val y = 1110f - g * 330 + (i % 5) * 26f * (if (i % 2 == 0) 1 else -1) + 14 * wave(t, 2.4f, i * .13f); val f = wave(t, .55f, i * .21f); val s = 15f + 5 * rnd(i, 8)
            path.rewind(); path.moveTo(x - s * 1.5f, y - s * .5f * f); path.quadTo(x - s * .6f, y - s * (.5f + .4f * f), x, y); path.quadTo(x + s * .6f, y - s * (.5f + .4f * f), x + s * 1.5f, y - s * .5f * f); bird.color = argb((m - .3f) * 1.2f, hex(0xFF2E6A62)); bird.strokeWidth = s * .24f; c.drawPath(path, bird) }
    }
}

// ================================================================================================ Rose Petals (wedding)

/** A card with a wax seal opens: roses, rings and falling petals. */
internal class RosePetals(art: WishArt, input: WishInput) : WishScene(art, input) {
    private val brown = hex(0xFF5F3A36)
    private val gold = intArrayOf(hex(0xFFD9AE5A), hex(0xFFB07F2A), hex(0xFF84590F), hex(0xFFB98A33), hex(0xFFE3BD6E), hex(0xFF966A1C)); private val goldS = floatArrayOf(0f, .28f, .5f, .6f, .8f, 1f)
    override val titleLook = TextLook("wish_script", gold, goldS, outline = hex(0xFFAE7F2B), outlineW = .008f, glow = hex(0xE6FFFBF5), glowR = .16f, shine = true)
    override val nameLook = TextLook("wish_script", intArrayOf(hex(0xFFC22F57), hex(0xFF96183F), hex(0xFF6B0D2C)), outline = hex(0xFF9A1B42), outlineW = .009f, glow = hex(0xE6FFFBF5), glowR = .14f, shadow = hex(0x33600A20), shadowR = .05f, shadowDy = .02f, shine = true)
    override val textLook = TextLook("wish_text", brown, line = 1.42f, glow = hex(0xCCFFFBF5), glowR = .18f)
    override val fromLook = TextLook("wish_brush", hex(0xFF9A6B1C), glow = hex(0xCCFFFBF5), glowR = .18f)
    override val titleSize = 176f
    override val nameSize = 270f
    override val nameWidth = 840f
    override val markColor = hex(0xFF5F2A2A)
    override val textSize = 54f
    override val fromSize = 50f
    override val accent = hex(0xFFFFD08A)
    override val flash = hex(0xFFFFF3E8)
    override val shineAlpha = .55f
    override val top = 520f
    override val bottom = 1480f
    override val photoSize = 420f
    override val endDim = .84f
    override val endColor = hex(0xFF220B40)

    private lateinit var bg: Sprite
    private lateinit var tl: Sprite
    private lateinit var br: Sprite
    private lateinit var rings: Sprite
    private lateinit var door: Sprite
    private lateinit var seal: Sprite
    private val petals = ArrayList<Sprite>()

    override fun photo(p: Bitmap?) = roundPhoto(p!!, photoSize, 14f, gold, hex(0x40501820))

    override fun build() {
        val a = hex(0xFFD93A5E); val b = hex(0xFFF7B8C0); val d = hex(0xFFB0193F)
        bg = art.pic(W, H, opaque = true) { c ->
            art.vertical(c, 0f, H, intArrayOf(hex(0xFFFFFCF6), hex(0xFFFDF3EB), hex(0xFFFBE7E1)))
            for (i in 0 until 16) art.radial(c, rnd(i, 3) * W, rnd(i, 4) * H, 160f + 260f * rnd(i, 5), argb(.10f + .14f * rnd(i, 6), if (i % 3 == 0) hex(0xFFF3C27A) else hex(0xFFF29AA6)), hex(0x00F29AA6), 1f, .7f + .6f * rnd(i, 7))
            val g = LinearGradient(0f, 0f, W, H, intArrayOf(hex(0xFFE3BD6E), hex(0xFF966A1C), hex(0xFFF0D59A), hex(0xFFA8791F)), null, Shader.TileMode.CLAMP)
            c.drawRoundRect(56f, 86f, W - 56, H - 86, 46f, 46f, pen(Color.WHITE, 5f).apply { shader = g }); c.drawRoundRect(74f, 104f, W - 74, H - 104, 34f, 34f, pen(Color.WHITE, 2.2f).apply { shader = g })
            art.grain(c, strength = 5)
        }
        tl = art.pic(470f, 470f) { c -> bouquet(c, true, a, b, d, hex(0xFF5F8A5F), hex(0xFF86A97C)) }
        br = art.pic(470f, 470f) { c -> c.rotate(180f, 235f, 235f); bouquet(c, true, a, b, d, hex(0xFF5F8A5F), hex(0xFF86A97C)) }
        for (col in intArrayOf(a, b, hex(0xFFE8697F))) petals.add(art.petal(col))
        rings = art.pic(360f, 260f) { c ->
            val g1 = LinearGradient(40f, 40f, 320f, 230f, intArrayOf(hex(0xFFFFF0B8), hex(0xFFD49A2E), hex(0xFF8F5E10), hex(0xFFF0C868), hex(0xFFFFF3C4), hex(0xFFB07F2A)), null, Shader.TileMode.CLAMP)
            fun ring(x: Float) { c.drawCircle(x, 158f, 74f, pen(hex(0x33502000), 20f).apply { maskFilter = BlurMaskFilter(6f, BlurMaskFilter.Blur.NORMAL) }); c.drawCircle(x, 154f, 74f, pen(Color.WHITE, 17f).apply { shader = g1 }); c.drawCircle(x, 154f, 79f, pen(hex(0x99FFFBE6), 2.6f)) }
            ring(134f); ring(226f)
            // the left ring lies over the right one at the lower crossing
            c.save(); c.clipRect(160f, 160f, 210f, 230f); c.drawCircle(134f, 154f, 74f, pen(Color.WHITE, 17f).apply { shader = g1 }); c.restore()
            val dm = Path().apply { moveTo(226f, 86f); lineTo(194f, 48f); lineTo(208f, 26f); lineTo(244f, 26f); lineTo(258f, 48f); close() }
            c.drawPath(dm, solid().apply { shader = LinearGradient(194f, 26f, 258f, 86f, intArrayOf(Color.WHITE, hex(0xFFBFE6FF), hex(0xFFF3FBFF), hex(0xFF8FC6EE)), null, Shader.TileMode.CLAMP) })
            for (q in listOf(floatArrayOf(194f, 48f, 258f, 48f), floatArrayOf(208f, 26f, 216f, 48f), floatArrayOf(244f, 26f, 236f, 48f), floatArrayOf(216f, 48f, 226f, 86f), floatArrayOf(236f, 48f, 226f, 86f))) c.drawLine(q[0], q[1], q[2], q[3], pen(hex(0x8078AEDC), 2f))
        }
        door = art.pic(W / 2, H, opaque = true) { c ->
            c.drawRect(0f, 0f, W / 2, H, solid().apply { shader = LinearGradient(0f, 0f, W / 2, 0f, intArrayOf(hex(0xFFF9DDDA), hex(0xFFF4C9C8), hex(0xFFE9AFB2)), null, Shader.TileMode.CLAMP) })
            for (y in 0 until 13) for (x in 0 until 5) { val cx = x * 135f + (if (y % 2 == 0) 0f else 67f); c.drawPath(starPath(cx, y * 160f, 34f, 4, .30f), pen(hex(0x40FFFFFF), 2.4f)) }
            c.drawRect(W / 2 - 12, 0f, W / 2, H, solid().apply { shader = LinearGradient(W / 2 - 12, 0f, W / 2, 0f, hex(0xFFF0D59A), hex(0xFFA8791F), Shader.TileMode.CLAMP) })
            c.drawRect(34f, 60f, W / 2 - 40, H - 60, pen(hex(0xB3B98A33), 3f)); art.grain(c, strength = 4)
        }
        seal = art.pic(360f, 360f) { c ->
            val wax = Path(); for (i in 0..72) { val q = i * 5 * PI / 180; val r = 140f + 9f * sin(q * 7).toFloat() + 5f * sin(q * 12 + 1).toFloat(); val x = (180 + cos(q) * r).toFloat(); val y = (180 + sin(q) * r).toFloat(); if (i == 0) wax.moveTo(x, y) else wax.lineTo(x, y) }; wax.close()
            c.drawPath(wax, solid(hex(0x66400010)).apply { maskFilter = BlurMaskFilter(16f, BlurMaskFilter.Blur.NORMAL) })
            c.drawPath(wax, solid().apply { shader = RadialGradient(130f, 120f, 240f, intArrayOf(hex(0xFFE8486A), hex(0xFFB0193F), hex(0xFF74092A)), null, Shader.TileMode.CLAMP) })
            c.drawCircle(180f, 180f, 104f, pen(hex(0x66400012), 7f)); c.drawCircle(180f, 177f, 104f, pen(hex(0x66FFC0CC), 3f))
            c.drawPath(heartPath(180f, 184f, 56f), solid(hex(0x66400012))); c.drawPath(heartPath(180f, 178f, 56f), solid().apply { shader = LinearGradient(120f, 120f, 240f, 240f, hex(0xFFFFB3C0), hex(0xFFD93A5E), Shader.TileMode.CLAMP) })
        }
    }

    override fun back(c: Canvas, t: Float) {
        c.drawBitmap(bg.bmp, null, full, null)
        art.put(c, tl, 205f, 205f, 1.12f, 1f, .7f * wave(t, 5f)); art.put(c, br, W - 205f, H - 205f, 1.12f, 1f, .7f * wave(t, 5.6f, .4f))
        val r = seg(t, beat(4.4f), beat(5.2f)); if (r > 0f) { art.put(c, rings, CX, 395f, backOut(r).coerceAtLeast(.01f), clamp01(r * 3), 2f * wave(t, 4f)); val tw = max(0f, wave(t, 1.7f)); art.put(c, art.glint(Color.WHITE), CX + 46f, 312f, .7f * tw, tw * clamp01(r * 2)) }
        fall(c, t, 0, 16)
    }

    private fun fall(c: Canvas, t: Float, from: Int, to: Int) {
        val a = seg(t, beat(3.8f), beat(5.5f)); if (a <= 0f) return
        for (i in from until to) { val v = 110f + 120f * rnd(i, 11); val y = (rnd(i, 12) * 2200 + v * t).mod(2200f) - 140; val x = (if (from == 0) rnd(i, 13) * W else if (i % 2 == 0) 60f + 60 * rnd(i, 13) else W - 60f - 60 * rnd(i, 13)) + 70 * wave(t, 3.4f + 2 * rnd(i, 14), rnd(i, 15)); art.put(c, petals[i % 3], x, y, .45f + .55f * rnd(i, 16), a * .95f, rnd(i, 17) * 360 + t * 70 * (rnd(i, 18) - .5f), sx = .25f + .75f * kotlin.math.abs(wave(t, 2.2f + rnd(i, 19), rnd(i, 20)))) }
    }

    override fun front(c: Canvas, t: Float) {
        fall(c, t, 16, 21)
        // the two halves of the card
        val hit = beat(4f); if (t > hit + .75f) return
        val o = easeIn(seg(t, hit - .1f, hit + .7f)); val k = 1 - .10f * o
        val sh = o * (W / 2 + 60)
        if (t > BEAT * .9f || t < BEAT) {
            art.put(c, door, W / 4 - sh, H / 2, 1f, 1f); art.put(c, door, W * .75f + sh, H / 2, 1f, 1f, sx = -1f)
            val pl = 1 + .10f * pulse(t, 4f)
            val s = backOut(clamp01((t - BEAT * .95f) / .3f)) * pl * k
            if (t < hit) art.put(c, seal, CX, 900f, s.coerceAtLeast(.01f), 1f) else { val d = t - hit; art.put(c, seal, CX - sh, 900f + 300 * d * d, k, 1 - seg(d, .3f, .7f), -40f * d); art.put(c, art.glow(hex(0xFFFFE9C8)), CX, 900f, 9f, clamp01(1 - d / .5f)) }
        }
    }
}
