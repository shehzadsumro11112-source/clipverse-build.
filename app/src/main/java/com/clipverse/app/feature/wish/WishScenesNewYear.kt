package com.clipverse.app.feature.wish

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.clipverse.app.feature.wish.WishTime.beat
import com.clipverse.app.feature.wish.WishTime.BEAT
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// ================================================================================================ Midnight

/** Fireworks over a city at the water, gold on deep blue. */
internal class Midnight(art: WishArt, input: WishInput) : WishScene(art, input) {
    override val titleLook = TextLook("wish_royal", SOFT_GOLD, shadow = 0xCC050716.toInt(), shadowR = .16f, shadowDy = .04f, caps = true, spacing = .03f, shine = true)
    override val yearLook = TextLook("wish_royal", GOLD, GOLD_STOPS, shadow = 0xB3050716.toInt(), shadowR = .10f, shadowDy = .03f, glow = 0x66FFB547, glowR = .13f, bevel = true, shine = true)
    override val nameLook = TextLook("wish_brush", intArrayOf(Color.WHITE, 0xFFFFF1CF.toInt()), shadow = 0xD9050716.toInt(), shadowR = .13f, shadowDy = .04f, glow = 0x80FF7AC8.toInt(), glowR = .16f)
    override val textLook = TextLook("wish_text", 0xFFF3EEFF.toInt(), shadow = 0xE6050716.toInt(), shadowR = .22f, shadowDy = .03f, line = 1.36f)
    override val fromLook = TextLook("wish_brush", 0xFFFFDF9A.toInt(), shadow = 0xE6050716.toInt(), shadowR = .22f)
    override val titleSize = 112f
    override val nameSize = 250f
    override val titleIn = In.RISE
    override val bottom = 1470f
    override val top = 190f

    private lateinit var sky: Sprite
    private lateinit var city: Sprite
    private lateinit var water: Sprite
    private lateinit var fire: Fireworks
    private val shore = 1745f

    override fun build() {
        buildCount(620f)
        sky = art.pic(W, H, opaque = true) { c ->
            art.vertical(c, 0f, H, intArrayOf(0xFF040614.toInt(), 0xFF0A1036.toInt(), 0xFF1D1A5A.toInt(), 0xFF4A2670.toInt(), 0xFF8A3F72.toInt(), 0xFF2A1A44.toInt()), floatArrayOf(0f, .3f, .55f, .74f, .905f, 1f))
            art.radial(c, 200f, 1500f, 760f, 0x3DFF7AB8, 0x00FF7AB8, 1.3f, .6f)
            art.radial(c, 900f, 1560f, 700f, 0x3BFFB056, 0x00FFB056, 1.3f, .55f)
            art.radial(c, 640f, 330f, 900f, 0x304B5CFF, 0x004B5CFF)
            art.stars(c, 260, 1350f, 11)
            art.grain(c)
        }
        city = art.pic(W, 430f) { c ->
            skyline(c, 430f, 21, 150f, 330f, 0xFF2A2358.toInt(), 0xFF45306F.toInt(), .20f, 0x99FFD59A.toInt())
            skyline(c, 430f, 5, 90f, 235f, 0xFF0C0D26.toInt(), 0xFF141233.toInt(), .42f, 0xFFFFD48C.toInt())
        }
        water = art.pic(W, H - shore, opaque = true) { c ->
            c.drawBitmap(sky.bmp, null, RectF(0f, 0f, W, H - shore), Paint())
            art.vertical(c, 0f, H - shore, intArrayOf(0xFF3A2358.toInt(), 0xFF0B0A22.toInt()))
            c.save(); c.scale(1f, -1f)
            c.drawBitmap(city.bmp, null, RectF(0f, -215f, W, 6f), Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = 120 })
            c.restore()
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            for (i in 0 until 120) { val y = rnd(i, 71) * (H - shore); p.color = argb(.05f + .13f * rnd(i, 72), if (i % 3 == 0) 0xFFFFC98A.toInt() else 0xFFB9A7FF.toInt()); val x = rnd(i, 73) * W; val l = 20 + 90 * rnd(i, 74); c.drawRoundRect(x, y, x + l, y + 2.4f, 2f, 2f, p) }
            art.grain(c)
        }
        val gold = 0xFFFFC44D.toInt(); val pink = 0xFFFF5FA8.toInt(); val blue = 0xFF63B4FF.toInt(); val white = 0xFFFFF0D0.toInt(); val violet = 0xFFB07BFF.toInt(); val green = 0xFF6BFFB8.toInt(); val red = 0xFFFF6A5A.toInt()
        fire = Fireworks(art, listOf(
            Burst(beat(4f), 540f, 520f, 470f, gold, white, 130, 0, 1), Burst(beat(4.35f), 190f, 380f, 300f, pink, violet, 90, 0, 2), Burst(beat(4.7f), 900f, 420f, 320f, blue, white, 90, 0, 3),
            Burst(beat(5.6f), 300f, 760f, 280f, green, gold, 80, 2, 4), Burst(beat(6.3f), 850f, 700f, 330f, gold, gold, 90, 1, 5), Burst(beat(7.2f), 170f, 520f, 330f, violet, pink, 100, 0, 6),
            Burst(beat(8f), 760f, 330f, 380f, red, gold, 110, 0, 7), Burst(beat(9f), 260f, 300f, 330f, gold, gold, 96, 1, 8), Burst(beat(9.8f), 930f, 620f, 260f, blue, violet, 80, 4, 9),
            Burst(beat(10.8f), 480f, 260f, 330f, pink, white, 100, 0, 10), Burst(beat(11.6f), 140f, 700f, 270f, green, blue, 80, 0, 11), Burst(beat(12.4f), 840f, 380f, 380f, gold, white, 110, 0, 12),
            Burst(beat(13.45f), 850f, 610f, 330f, gold, gold, 96, 1, 14), Burst(beat(13.75f), 200f, 330f, 370f, pink, gold, 120, 0, 15), Burst(beat(14.0f), 880f, 270f, 360f, blue, white, 116, 0, 16),
            Burst(beat(14.9f), 170f, 720f, 300f, green, blue, 96, 0, 13), Burst(beat(15.3f), 560f, 230f, 300f, violet, pink, 96, 0, 21),
            Burst(beat(16f), 300f, 420f, 380f, gold, white, 120, 0, 17), Burst(beat(16.5f), 860f, 360f, 340f, pink, violet, 100, 0, 18), Burst(beat(17.2f), 540f, 260f, 300f, green, gold, 90, 0, 19), Burst(beat(17.6f), 180f, 700f, 280f, blue, white, 90, 0, 20)
        ), shore - 60f)
    }

    /** houses from left to right, with lit windows */
    private fun skyline(c: Canvas, base: Float, seed: Int, minH: Float, maxH: Float, dark: Int, top: Int, lit: Float, win: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG); val w = Paint()
        var x = -20f; var i = 0
        while (x < W + 20) {
            val bw = 46f + 74f * rnd(i, seed); val h = minH + (maxH - minH) * rnd(i, seed + 1) * (.6f + .4f * rnd(i / 3, seed + 6))
            p.shader = LinearGradient(0f, base - h, 0f, base, top, dark, Shader.TileMode.CLAMP)
            c.drawRect(x, base - h, x + bw, base, p)
            when ((rnd(i, seed + 2) * 6).toInt()) {
                0 -> { c.drawRect(x + bw * .2f, base - h - 26, x + bw * .8f, base - h, p); c.drawRect(x + bw / 2 - 2f, base - h - 80, x + bw / 2 + 2f, base - h - 20, p) }
                1 -> { val t = Path().apply { moveTo(x, base - h + 1); lineTo(x + bw / 2, base - h - bw * .32f); lineTo(x + bw, base - h + 1); close() }; c.drawPath(t, p) }
                2 -> c.drawRect(x + bw * .12f, base - h - 18, x + bw * .5f, base - h, p)
                3 -> { c.drawArc(x + bw * .1f, base - h - bw * .4f, x + bw * .9f, base - h + bw * .4f, 180f, 180f, true, p) }
            }
            var wy = base - h + 14; var r = 0
            while (wy < base - 12) {
                var wx = x + 8f; var q = 0
                while (wx < x + bw - 10) { if (rnd(i * 131 + r * 17 + q, seed + 4) < lit) { w.color = argb(.35f + .6f * rnd(i * 31 + r * 7 + q, seed + 5), win); c.drawRect(wx, wy, wx + 5.5f, wy + 8.5f, w) }; wx += 13f; q++ }
                wy += 18f; r++
            }
            x += bw + (if (rnd(i, seed + 3) < .2f) 12f else -1f); i++
        }
    }

    override fun back(c: Canvas, t: Float) {
        c.drawBitmap(sky.bmp, null, full, null)
        for (i in 0 until 14) { val a = max(0f, wave(t, 1.6f + 2 * rnd(i, 91), rnd(i, 92))); art.put(c, art.glint(0xFFCFE0FF.toInt()), rnd(i, 93) * W, 60 + rnd(i, 94) * 900, .14f + .14f * rnd(i, 95), a * .8f, add = true) }
        val l = fire.light(t)
        if (l > .02f) art.put(c, art.glow(0xFFFF9C6A.toInt()), CX, 700f, 13f, l * .30f, add = true)
        fire.draw(c, t)
        art.put(c, city, CX, shore - 215f)
        art.put(c, water, CX, shore + (H - shore) / 2)
        if (l > .02f) art.put(c, art.glow(0xFFFFB37A.toInt()), CX, shore + 30, 5.4f, l * .42f, sy = .34f, add = true)
        // light on the waves
        for (i in 0 until 26) { val y = shore + 8 + rnd(i, 81) * 150; val a = max(0f, wave(t, 1.1f + rnd(i, 82), rnd(i, 83))); art.put(c, art.glow(0xFFFFD9A0.toInt()), rnd(i, 84) * W, y, .32f, a * (.16f + .4f * l), sy = .12f, add = true) }
    }

    override fun intro(c: Canvas, t: Float) = countdown(c, t)
}


internal val full = RectF(0f, 0f, W, H)
private fun pen(color: Int, w: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.STROKE; strokeWidth = w; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

// ================================================================================================ Gold Party

/** Black and gold: a clock runs to midnight, then glitter numbers and golden confetti. */
internal class GoldParty(art: WishArt, input: WishInput) : WishScene(art, input) {
    private val glit = intArrayOf(hex(0xFFFFF3B0), hex(0xFFF8D66B), hex(0xFFE0A83A), hex(0xFFB9791A), hex(0xFF8A5510))
    override val titleLook = TextLook("wish_script", SOFT_GOLD, outline = hex(0xFFEBC066), outlineW = .007f, shadow = hex(0xD9000000), shadowR = .10f, shadowDy = .03f, shine = true)
    override val yearLook = TextLook("wish_bold", GOLD, glow = hex(0x73FFA928), glowR = .16f, shadow = hex(0xCC000000), shadowR = .05f, shadowDy = .03f, shine = true, tile = glitterTile(glit), outline = hex(0xFFFFF0B5), outlineW = .012f)
    override val countLook = TextLook("wish_royal", GOLD, GOLD_STOPS, shadow = hex(0xCC000000), shadowR = .08f, bevel = true)
    override val nameLook = TextLook("wish_script", intArrayOf(Color.WHITE, hex(0xFFFFF0C9), hex(0xFFFFD98A)), outline = hex(0xFFFFEFC4), outlineW = .007f, shadow = hex(0xE6000000), shadowR = .08f, shadowDy = .03f, glow = hex(0x66FFB13D), glowR = .12f, shine = true)
    override val textLook = TextLook("wish_text", hex(0xFFFFF4DA), shadow = hex(0xE6000000), shadowR = .2f, line = 1.38f)
    override val fromLook = TextLook("wish_brush", hex(0xFFFFDC8C), shadow = hex(0xE6000000), shadowR = .2f)
    override val titleSize = 178f
    override val yearSize = 350f
    override val nameSize = 290f
    override val top = 230f
    override val bottom = 1600f
    override val flash = hex(0xFFFFE9B0)

    private lateinit var bg: Sprite
    private lateinit var beam: Sprite
    private lateinit var clock: Sprite
    private var dots = FloatArray(0)
    private val conf = Confetti(intArrayOf(hex(0xFFFFE28A), hex(0xFFE9B23F), hex(0xFFFFF6D0), hex(0xFFC98A1E)), 62, 5)
    private val hand = pen(hex(0xFFFFE9A8), 16f)

    override fun build() {
        buildCount(330f)
        bg = art.pic(W, H, opaque = true) { c ->
            art.vertical(c, 0f, H, intArrayOf(hex(0xFF0B0603), hex(0xFF1C1107), hex(0xFF120A04), hex(0xFF050302)), floatArrayOf(0f, .35f, .7f, 1f))
            art.radial(c, CX, 640f, 900f, hex(0x7AB9761B), hex(0x00B9761B), 1f, 1.1f)
            art.radial(c, CX, 1960f, 900f, hex(0x73D08A24), hex(0x00D08A24), 1.2f, .55f)
            glitterDust(c, H, -430f, 15000, glit, 3)
            glitterDust(c, 0f, 210f, 5000, glit, 8)
            art.grain(c)
            // art deco frame
            val g = LinearGradient(0f, 0f, W, H, intArrayOf(hex(0xFFFFF0B5), hex(0xFFB67A1C), hex(0xFFFFE08A), hex(0xFF9A6212), hex(0xFFFFF0B5)), null, Shader.TileMode.CLAMP)
            val p = pen(Color.WHITE, 5f).apply { shader = g }; val q = pen(Color.WHITE, 2.2f).apply { shader = g }
            fun frame(o: Float, cut: Float, pt: Paint) { val l = o; val r = W - o; val t = o + 40; val b = H - o - 40
                c.drawPath(Path().apply { moveTo(l + cut, t); lineTo(r - cut, t); lineTo(r - cut, t + cut / 2); lineTo(r - cut / 2, t + cut / 2); lineTo(r - cut / 2, t + cut); lineTo(r, t + cut); lineTo(r, b - cut); lineTo(r - cut / 2, b - cut); lineTo(r - cut / 2, b - cut / 2); lineTo(r - cut, b - cut / 2); lineTo(r - cut, b); lineTo(l + cut, b); lineTo(l + cut, b - cut / 2); lineTo(l + cut / 2, b - cut / 2); lineTo(l + cut / 2, b - cut); lineTo(l, b - cut); lineTo(l, t + cut); lineTo(l + cut / 2, t + cut); lineTo(l + cut / 2, t + cut / 2); lineTo(l + cut, t + cut / 2); close() }, pt) }
            frame(38f, 84f, p); frame(56f, 84f, q)
            for (sx in listOf(1f, -1f)) for (sy in listOf(1f, -1f)) { c.save(); c.translate(if (sx > 0) 0f else W, if (sy > 0) 0f else H); c.scale(sx, sy)
                for (i in 0..5) { val a = (i * 18) * PI / 180; c.drawLine(56f, 96f, (56 + cos(a) * 104).toFloat(), (96 + sin(a) * 104).toFloat(), q) }
                c.restore() }
        }
        beam = art.pic(620f, 1700f, detail = .35f) { c ->
            c.drawPath(Path().apply { moveTo(290f, 0f); lineTo(330f, 0f); lineTo(600f, 1700f); lineTo(20f, 1700f); close() }, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, 0f, 0f, 1700f, hex(0x66FFD98A), hex(0x00FFD98A), Shader.TileMode.CLAMP); maskFilter = android.graphics.BlurMaskFilter(26f, android.graphics.BlurMaskFilter.Blur.NORMAL) })
        }
        clock = art.pic(860f, 860f) { c ->
            val m = 430f
            art.radial(c, m, m, 430f, hex(0x66FFB03A), hex(0x00FFB03A))
            c.drawCircle(m, m, 360f, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(100f, 80f, 760f, 780f, intArrayOf(hex(0xFFFFF3BE), hex(0xFFB2741A), hex(0xFFFFE48E), hex(0xFF8F5A10), hex(0xFFFFE9A6)), null, Shader.TileMode.CLAMP) })
            c.drawCircle(m, m, 326f, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(m, m - 60, 340f, hex(0xFF3A230C), hex(0xFF0E0703), Shader.TileMode.CLAMP) })
            val num = arrayOf("XII", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X", "XI")
            for (i in 0 until 12) { val a = (i * 30 - 90) * PI / 180; art.put(c, art.text(num[i], TextLook("wish_royal", hex(0xFFFFE39A)), if (i % 3 == 0) 62f else 44f, 200f), (m + cos(a) * 254).toFloat(), (m + sin(a) * 254).toFloat()) }
            for (i in 0 until 60) { val a = i * 6 * PI / 180; val r0 = if (i % 5 == 0) 296 else 306; c.drawLine((m + cos(a) * r0).toFloat(), (m + sin(a) * r0).toFloat(), (m + cos(a) * 316).toFloat(), (m + sin(a) * 316).toFloat(), pen(hex(0xFFE9BE5C), if (i % 5 == 0) 6f else 2.6f)) }
        }
    }

    override fun placed() { spots["year"]?.let { dots = art.sparkPoints(it.s, 46, 3) } }

    override fun back(c: Canvas, t: Float) {
        c.drawBitmap(bg.bmp, null, full, null)
        art.hang(c, beam, 60f, -60f, -24f + 9f * wave(t, 5f), 1f, .55f); art.hang(c, beam, 1020f, -60f, 24f + 9f * wave(t, 5.6f, .4f), 1f, .55f)
        for (i in 0 until 16) {
            val z = rnd(i, 21); val y = (rnd(i, 22) * 2300 - t * (22 + 50 * z)).mod(2300f) - 190; val x = rnd(i, 23) * W + 40 * wave(t, 6f, rnd(i, 24))
            art.put(c, art.bokeh(if (i % 3 == 0) hex(0xFFFFE3A0) else hex(0xFFE39A2E)), x, y, .22f + .85f * z, (.20f + .26f * rnd(i, 25)) * (.7f + .3f * wave(t, 2.4f, rnd(i, 26))), add = true)
        }
        for (i in 0 until 26) { val a = max(0f, wave(t, 1f + rnd(i, 31) * 1.6f, rnd(i, 32))); val low = i % 3 != 0; art.put(c, art.glint(hex(0xFFFFE7A8)), rnd(i, 33) * W, if (low) H - 330 * rnd(i, 34) * rnd(i, 35) - 10 else 150 * rnd(i, 34), .18f + .32f * rnd(i, 36), a, add = true) }
        val e = t - beat(12f)
        conf.shot(c, e, 90f, 1560f, 70f, 46f, 2300f, 46, 700); conf.shot(c, e, 990f, 1560f, 110f, 46f, 2300f, 46, 900)
        if (t > beat(4f)) conf.rain(c, t - beat(4f) + 3f, .92f * seg(t, beat(4f), beat(5f)), .8f)
    }

    override fun intro(c: Canvas, t: Float) {
        val b = t / BEAT
        val a = seg(t, BEAT, BEAT + .15f) * (1 - seg(t, beat(3.92f), beat(4.12f)))
        if (a <= 0f) return
        // each beat the hands jump one step towards twelve
        val n = floor(b).coerceIn(1f, 3f); val jump = elastic(clamp01((b - n) / .7f))
        val left = 4f - (n - 1 + jump)                      // 4 .. 1 steps before twelve
        val zoom = lerp(1.0f, 1.1f, seg(t, BEAT, beat(4f))) + .5f * easeIn(seg(t, beat(3.8f), beat(4.1f)))
        art.put(c, clock, CX, 760f, zoom, a)
        c.save(); c.translate(CX, 760f); c.scale(zoom, zoom)
        fun arm(deg: Float, len: Float, w: Float, col: Int) { hand.color = argb(a, col); hand.strokeWidth = w; val r = (deg - 90) * PI / 180; c.drawLine((-cos(r) * 36).toFloat(), (-sin(r) * 36).toFloat(), (cos(r) * len).toFloat(), (sin(r) * len).toFloat(), hand) }
        arm(-left * 6f, 158f, 20f, hex(0xFFFFE39A)); arm(-left * 6f * 2.2f, 236f, 11f, hex(0xFFFFF4CF))
        hand.color = argb(a, hex(0xFFFFE39A)); hand.strokeWidth = 44f; c.drawPoint(0f, 0f, hand)
        c.restore()
        countSmall(c, t, 1390f)
    }
    private val nums by lazy { listOf("3", "2", "1").map { art.text(it, countLook, 330f, 900f) } }
    private fun countSmall(c: Canvas, t: Float, y: Float) {
        for (i in 0..2) { val d = t - beat(1f + i); if (d < 0 || d >= BEAT) continue; art.put(c, nums[i], CX, y, lerp(1.6f, 1f, easeOut(clamp01(d / .16f))), clamp01(d / .07f) * (1 - smooth(seg(d, .42f, BEAT)))) }
    }

    override fun front(c: Canvas, t: Float) {
        spots["year"]?.let { s ->
            if (t < s.at + .25f) return@let
            val out = 1 - seg(t, WishTime.END - .22f, WishTime.END)
            for (i in 0 until dots.size / 2) { val a = max(0f, wave(t, .7f + rnd(i, 41), rnd(i, 42))); art.put(c, art.glint(hex(0xFFFFF2C6)), s.x + dots[i * 2] * s.scale, s.y + dots[i * 2 + 1] * s.scale, .16f + .36f * rnd(i, 43), a * a * out, add = true) }
        }
        val d = t - beat(4f)
        conf.shot(c, d, 90f, 1500f, 68f, 50f, 2500f, 70, 100); conf.shot(c, d, 990f, 1500f, 112f, 50f, 2500f, 70, 400)
    }
}

// ================================================================================================ Neon

/** Neon signs on a dark brick wall; they flicker on with the beat. */
internal class Neon(art: WishArt, input: WishInput) : WishScene(art, input) {
    private val cyan = hex(0xFF35E9FF); private val pink = hex(0xFFFF3DAE); private val lime = hex(0xFFFFE14A)
    private fun tube(col: Int, font: String = "wish_neon", caps: Boolean = false, sp: Float = 0f) = TextLook(font, intArrayOf(mix(col, Color.WHITE, .82f)), outline = argb(.95f, col), outlineW = .018f, glow = col, glowR = .20f, glowTimes = 3, caps = caps, spacing = sp)
    override val titleLook = tube(cyan)
    override val yearLook = tube(pink)
    override val nameLook = TextLook("wish_script", intArrayOf(mix(lime, Color.WHITE, .80f)), outline = hex(0xFFFFC91F), outlineW = .016f, glow = hex(0xFFFFB800), glowR = .11f, glowTimes = 3)
    override val textLook = TextLook("wish_neon", hex(0xFFF7F0FF), glow = hex(0xCCB48CFF), glowR = .18f, shadow = hex(0xCC05020C), shadowR = .2f, line = 1.34f)
    override val fromLook = tube(cyan)
    override val titleSize = 136f
    override val yearSize = 370f
    override val nameSize = 300f
    override val namePad = 58f
    override val textSize = 62f
    override val titleIn = In.FLICKER
    override val yearIn = In.FLICKER
    override val nameIn = In.FLICKER
    override val textIn = In.FADE
    override val accent = cyan
    override val flash = hex(0xFFBFF6FF)
    override val top = 315f
    override val bottom = 1570f

    private lateinit var wall: Sprite
    private lateinit var floor: Sprite
    private val burst = ArrayList<Sprite>()
    private lateinit var frame: Sprite
    private lateinit var starC: Sprite
    private var frameH = 0f

    override fun build() {
        buildCount(620f)
        val ground = 1690f
        wall = art.pic(W, H, opaque = true) { c ->
            c.drawColor(hex(0xFF0A0614))
            val p = Paint(Paint.ANTI_ALIAS_FLAG); val bw = 118f; val bh = 46f
            var y = -10f; var r = 0
            while (y < ground) { var x = if (r % 2 == 0) -30f else -30f - bw / 2; var q = 0
                while (x < W) { val v = rnd(r * 57 + q, 3); val base = mix(hex(0xFF33224F), hex(0xFF523877), v)
                    p.shader = LinearGradient(0f, y, 0f, y + bh, mix(base, Color.WHITE, .07f), mix(base, Color.BLACK, .35f), Shader.TileMode.CLAMP)
                    c.drawRoundRect(x + 3, y + 3, x + bw - 3, y + bh - 3, 5f, 5f, p); p.shader = null
                    for (k in 0 until 5) { p.color = argb(if (k % 2 == 0) .16f else .05f, if (k % 2 == 0) Color.BLACK else Color.WHITE); c.drawCircle(x + 8 + rnd(r * 91 + q * 7 + k, 5) * (bw - 16), y + 8 + rnd(r * 91 + q * 7 + k, 6) * (bh - 16), 1.5f + 3 * rnd(k + q, 7), p) }
                    x += bw; q++ }
                y += bh; r++ }
            art.vertical(c, 0f, H, intArrayOf(hex(0xB3050210), hex(0x59050210), hex(0x66050210), hex(0xD9050210)), floatArrayOf(0f, .25f, .7f, 1f))
            art.radial(c, CX, 860f, 1250f, 0, hex(0xB3050210), .8f, 1.1f)
            art.grain(c, strength = 6)
        }
        floor = art.pic(W, H - ground, opaque = true) { c -> art.vertical(c, 0f, H - ground, intArrayOf(hex(0xFF1A0F2E), hex(0xFF07040F))); art.grain(c, W, H - ground) }
        for (col in intArrayOf(pink, cyan, lime)) burst.add(art.pic(360f, 360f) { c ->
            fun rays(pt: Paint) { for (i in 0 until 12) { val a = i * PI / 6; val r0 = if (i % 2 == 0) 46 else 64; val r1 = if (i % 2 == 0) 140 else 108; c.drawLine((180 + cos(a) * r0).toFloat(), (180 + sin(a) * r0).toFloat(), (180 + cos(a) * r1).toFloat(), (180 + sin(a) * r1).toFloat(), pt) } }
            rays(pen(argb(.85f, col), 13f).apply { maskFilter = android.graphics.BlurMaskFilter(22f, android.graphics.BlurMaskFilter.Blur.NORMAL) })
            rays(pen(argb(.9f, col), 12f).apply { maskFilter = android.graphics.BlurMaskFilter(7f, android.graphics.BlurMaskFilter.Blur.NORMAL) }); rays(pen(col, 9f)); rays(pen(mix(col, Color.WHITE, .85f), 4.5f))
        })
        starC = art.pic(180f, 180f) { c -> val s = starPath(90f, 90f, 54f); c.drawPath(s, pen(argb(.9f, cyan), 10f).apply { maskFilter = android.graphics.BlurMaskFilter(16f, android.graphics.BlurMaskFilter.Blur.NORMAL) }); c.drawPath(s, pen(cyan, 7f)); c.drawPath(s, pen(mix(cyan, Color.WHITE, .85f), 3.4f)) }
    }

    override fun placed() {
        val s = spots["name"] ?: return
        val w = min(980f, s.s.w * s.scale + 170f); val h = s.s.h * s.scale + 104f; frameH = h
        frame = art.pic(w + 120f, h + 120f) { c ->
            val r = RectF(60f, 60f, 60f + w, 60f + h); val rad = min(h / 2, 90f)
            c.drawRoundRect(r, rad, rad, pen(argb(.85f, pink), 13f).apply { maskFilter = android.graphics.BlurMaskFilter(26f, android.graphics.BlurMaskFilter.Blur.NORMAL) })
            c.drawRoundRect(r, rad, rad, pen(argb(.9f, pink), 12f).apply { maskFilter = android.graphics.BlurMaskFilter(8f, android.graphics.BlurMaskFilter.Blur.NORMAL) })
            c.drawRoundRect(r, rad, rad, pen(pink, 10f)); c.drawRoundRect(r, rad, rad, pen(mix(pink, Color.WHITE, .85f), 4.6f))
        }
    }

    private fun on(t: Float, at: Float, salt: Int): Float { val d = t - at; return if (d < 0) 0f else if (d > .62f) (if (rnd((t * 30).toInt(), salt) > .985f) .5f else 1f) else if (rnd((d * 22).toInt(), salt) < .2f + d) .95f else .1f }

    override fun back(c: Canvas, t: Float) {
        c.drawBitmap(wall.bmp, null, full, null)
        art.put(c, floor, CX, 1690f + (H - 1690f) / 2)
        val y1 = spots["title"]?.y ?: 500f; val y2 = spots["year"]?.y ?: 700f; val y3 = spots["name"]?.y ?: 1000f
        val a1 = on(t, spots["title"]?.at ?: 0f, y1.toInt()); val a2 = on(t, spots["year"]?.at ?: 0f, y2.toInt()); val a3 = on(t, spots["name"]?.at ?: 0f, y3.toInt())
        val out = 1 - .75f * seg(t, WishTime.END - .2f, WishTime.END)
        // coloured light on the bricks
        art.put(c, art.glow(cyan), CX, y1, 6.6f, .30f * a1 * out, sy = .72f, add = true); art.put(c, art.glow(pink), CX, y2, 7.6f, .42f * a2 * out, sy = .8f, add = true)
        art.put(c, art.glow(pink), CX, y3, 6.8f, .30f * a3 * out, sy = .75f, add = true)
        // and on the wet floor
        art.put(c, art.glow(pink), CX, 1760f, 6.4f, .40f * a2 * out, sy = .16f, add = true); art.put(c, art.glow(cyan), CX, 1716f, 5.6f, .34f * a1 * out, sy = .09f, add = true)
        spots["year"]?.let { art.put(c, it.s, CX, 1786f, it.scale, .13f * a2 * out, sy = -.42f) }
        val beatNo = (t / BEAT).toInt()
        val s0 = on(t, beat(4f), 7)
        for ((i, q) in listOf(Triple(150f, 190f, .72f), Triple(930f, 170f, .82f), Triple(120f, 1560f, .62f), Triple(962f, 1540f, .7f)).withIndex())
            art.put(c, burst[(beatNo + i) % 3], q.first, q.second, q.third * (.92f + .14f * pulse(t)), s0 * out * (if ((beatNo + i) % 2 == 0) 1f else .45f), i * 11f)
        for ((i, q) in listOf(Pair(330f, 118f), Pair(770f, 110f), Pair(560f, 150f)).withIndex()) art.put(c, starC, q.first, q.second, .5f + .1f * i, s0 * out * (if ((beatNo + i) % 3 == 0) .35f else 1f), i * 20f - 14f)
    }

    override fun underName(c: Canvas, x: Float, y: Float, w: Float, h: Float, p: Float, t: Float) { art.put(c, frame, x, y, 1f, on(t, spots["name"]!!.at, 55) * min(1f, p * 3)) }

    override fun intro(c: Canvas, t: Float) {
        val k = ((t / BEAT).toInt() - 1).coerceIn(0, 2)
        val a = seg(t, BEAT, BEAT + .1f) * (1 - seg(t, beat(3.9f), beat(4.1f)))
        art.put(c, art.glow(if (k % 2 == 0) pink else cyan), CX, 860f, 8f, .5f * a * (.6f + .4f * pulse(t, 2.5f)), add = true)
        countdown(c, t, ring = if (k % 2 == 0) cyan else lime)
    }
}

// ================================================================================================ Lanterns

/** Sky lanterns rise from a lake at dusk. */
internal class Lanterns(art: WishArt, input: WishInput) : WishScene(art, input) {
    override val titleLook = TextLook("wish_script", intArrayOf(Color.WHITE), outline = Color.WHITE, outlineW = .006f, shadow = hex(0xB31B0A33), shadowR = .10f, shadowDy = .03f, glow = hex(0x80FFB06A), glowR = .16f)
    override val yearLook = TextLook("wish_royal", intArrayOf(hex(0xFFFFFDF0), hex(0xFFFFE9B0), hex(0xFFFFC765)), shadow = hex(0x991B0A33), shadowR = .10f, shadowDy = .02f, glow = hex(0x8CFF9A4A), glowR = .16f, shine = true)
    override val nameLook = TextLook("wish_script", intArrayOf(Color.WHITE, hex(0xFFFFF3D6)), outline = hex(0xFFFFFAEE), outlineW = .007f, shadow = hex(0xCC1B0A33), shadowR = .09f, shadowDy = .03f, glow = hex(0x99FF9A4A), glowR = .16f, shine = true)
    override val textLook = TextLook("wish_text", hex(0xFFFFF7EC), shadow = hex(0xD91B0A33), shadowR = .22f, line = 1.38f)
    override val fromLook = TextLook("wish_brush", hex(0xFFFFE6B8), shadow = hex(0xE61B0A33), shadowR = .24f)
    override val titleSize = 172f
    override val yearSize = 250f
    override val nameSize = 300f
    override val yearIn = In.RISE
    override val accent = hex(0xFFFFC27A)
    override val flash = hex(0xFFFFE2BC)
    override val top = 210f
    override val bottom = 1440f

    private lateinit var sky: Sprite
    private lateinit var lake: Sprite
    private lateinit var lan: Sprite
    private lateinit var smear: Sprite
    private val shore = 1500f
    private var numbers: List<Sprite> = emptyList()

    override fun build() {
        numbers = listOf("3", "2", "1").map { art.text(it, TextLook("wish_royal", hex(0xFF7A2A08), glow = hex(0x66FFF3C0), glowR = .1f), 230f, 400f) }
        val colors = intArrayOf(hex(0xFF14123A), hex(0xFF2F1F5C), hex(0xFF6A3278), hex(0xFFB64F78), hex(0xFFF08A62), hex(0xFFFFC987)); val st = floatArrayOf(0f, .28f, .55f, .74f, .90f, 1f)
        fun hills(c: Canvas, base: Float) {
            for (l in 0..2) { val p = Paint(Paint.ANTI_ALIAS_FLAG); val hh = floatArrayOf(250f, 165f, 84f)[l]; val col = intArrayOf(hex(0xFF9A4C7C), hex(0xFF5E2E66), hex(0xFF2B1840))[l]
                p.shader = LinearGradient(0f, base - hh, 0f, base, mix(col, hex(0xFFFFB07A), .10f), mix(col, hex(0xFFFFB07A), if (l == 0) .55f else if (l == 1) .22f else 0f), Shader.TileMode.CLAMP)
                val q = Path().apply { moveTo(-10f, base + 2); var x = -10f; while (x <= W + 10) { val u = x / W; lineTo(x, base - hh * (.42f + .30f * sin(u * (5.1 + l * 2.3) + l * 1.9).toFloat() + .16f * sin(u * (13.7 + l * 5) + l).toFloat() + .05f * sin(u * 41 + l * 3).toFloat())); x += 6f }; lineTo(W + 10, base + 2); close() }
                c.drawPath(q, p) }
        }
        sky = art.pic(W, H, opaque = true) { c ->
            art.vertical(c, 0f, shore, colors, st); art.radial(c, 700f, shore - 40, 760f, hex(0x80FFD9A0), hex(0x00FFD9A0), 1.2f, .5f)
            art.stars(c, 170, 900f, 31); hills(c, shore); art.grain(c)
        }
        lake = art.pic(W, H - shore, opaque = true) { c ->
            val h = H - shore
            art.vertical(c, 0f, h, intArrayOf(hex(0xFFE88C66), hex(0xFF9A4574), hex(0xFF3A2260), hex(0xFF171338)), floatArrayOf(0f, .22f, .62f, 1f))
            c.save(); c.scale(1f, -.62f); hills(c, 0f); c.restore()
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            for (i in 0 until 190) { val y = h * rnd(i, 61); p.color = argb(.05f + .14f * rnd(i, 62), if (i % 2 == 0) hex(0xFFFFD2A0) else hex(0xFF2A1650)); val l = 24 + 150 * rnd(i, 63) * (.4f + y / h); val x = rnd(i, 64) * (W + 100) - 50; c.drawRoundRect(x, y, x + l, y + 1.6f + 2.4f * y / h, 2f, 2f, p) }
            art.grain(c)
        }
        lan = art.skyLantern()
        smear = art.pic(90f, 420f, detail = .5f) { c -> art.radial(c, 45f, 210f, 45f, hex(0xCCFFB45E), hex(0x00FF8A3C), 1f, 4.6f) }
    }

    /** lantern i: x, y, size; all rise, near ones faster */
    private fun one(c: Canvas, i: Int, t: Float, mirror: Boolean, a: Float) {
        val z = rnd(i, 51).let { it * it }                                        // 0 far .. 1 near
        val span = 1900f; val v = 34f + 120f * z
        val y = shore + 60 - ((rnd(i, 52) * span + v * t).mod(span))
        // near ones stay at the sides, so the texts are free
        val u = rnd(i, 53); val x0 = if (z > .28f) (if (u < .5f) u * 2 * 190f else W - (u - .5f) * 2 * 190f) else u * W
        val x = x0 + (10 + 26 * z) * wave(t, 5f + 3 * rnd(i, 54), rnd(i, 55)); val s = .15f + .78f * z
        val f = clamp01((shore + 40 - y) / 160f) * clamp01((y + 260) / 200f)
        if (mirror) { val my = shore + (shore - y) * .26f; if (my < H + 60) art.put(c, smear, x, my, s * 1.0f, a * f * .55f * (1 - (my - shore) / (H - shore) * .6f), sx = .9f + .3f * wave(t, .9f, rnd(i, 56)), add = true) }
        else art.put(c, lan, x, y, s, a * f * (.88f + .12f * wave(t, .8f, rnd(i, 57))), 5f * wave(t, 4f, rnd(i, 58)))
    }

    override fun back(c: Canvas, t: Float) {
        c.drawBitmap(sky.bmp, null, full, null)
        art.put(c, lake, CX, shore + (H - shore) / 2)
        val many = smooth(seg(t, beat(3.6f), beat(6f)))
        for (i in 0 until 34) one(c, i, t + 40f, true, if (i < 9) .8f + .2f * many else many)
        for (i in 0 until 34) one(c, i, t + 40f, false, if (i < 9) .8f + .2f * many else many)
    }

    override fun intro(c: Canvas, t: Float) {
        // one big lantern rises and counts
        val d = seg(t, BEAT * .9f, beat(4.2f)); if (d <= 0f) return
        val y = lerp(1330f, 640f, smooth(min(1f, d * 1.05f))) - 900f * easeIn(seg(t, beat(3.75f), beat(4.2f)))
        val a = seg(t, BEAT * .9f, BEAT * 1.2f) * (1 - seg(t, beat(4f), beat(4.2f)))
        art.put(c, smear, CX, shore + (shore - y) * .26f, 3f, .5f * a, add = true)
        art.put(c, lan, CX, y, 3.1f, a, 2.5f * wave(t, 3f))
        for (i in 0..2) { val q = t - beat(1f + i); if (q < 0 || q >= BEAT) continue; art.put(c, numbers[i], CX + 3, y + 10, lerp(1.35f, 1f, easeOut(clamp01(q / .15f))), a * clamp01(q / .07f) * (1 - smooth(seg(q, .44f, BEAT)))) }
    }
}

// ================================================================================================ Party Pop

/** Bright and loud: turning rays, sticker letters that jump, party poppers. */
internal class PartyPop(art: WishArt, input: WishInput) : WishScene(art, input) {
    private val purple = hex(0xFF5B1FA8); private val pink = hex(0xFFFF2F86)
    override val titleLook = TextLook("wish_fun", intArrayOf(hex(0xFFFFFFFF)), outline = purple, outlineW = .075f, deep = hex(0xFF3A0F78), deepDy = .10f, caps = true, spacing = .02f, shadow = hex(0x55300060), shadowR = .06f, shadowDy = .05f)
    override val yearLook = TextLook("wish_fun", intArrayOf(hex(0xFFFF7AB8), hex(0xFFFF2F86), hex(0xFFE0116B)), outline = Color.WHITE, outlineW = .045f, outline2 = purple, outline2W = .078f, deep = hex(0xFF3A0F78), deepDy = .075f, shadow = hex(0x55300060), shadowR = .05f, shadowDy = .04f, shine = true)
    override val nameLook = TextLook("wish_fun", intArrayOf(Color.WHITE), shadow = hex(0x66200050), shadowR = .03f, shadowDy = .045f)
    override val textLook = TextLook("wish_bold", purple, line = 1.3f)
    override val fromLook = TextLook("wish_fun", hex(0xFFE0116B))
    override val titleSize = 140f
    override val titleWidth = 900f
    override val markColor = hex(0xFF3A0F78)
    override val yearSize = 400f
    override val nameSize = 200f
    override val namePad = 56f
    override val textSize = 56f
    override val fromSize = 62f
    override val titleIn = In.JUMP
    override val yearIn = In.POP
    override val nameIn = In.POP
    override val textIn = In.POP
    override val accent = purple
    override val top = 230f
    override val bottom = 1500f
    override val endDim = .84f
    override val endColor = hex(0xFF220B40)

    private lateinit var over: Sprite
    private lateinit var pop: Sprite
    private lateinit var band: Sprite
    private var card: Sprite? = null
    private val bal = ArrayList<Sprite>()
    private val conf = Confetti(intArrayOf(hex(0xFFFF2F86), hex(0xFF5B1FA8), hex(0xFF19C3FF), hex(0xFF2BD66B), hex(0xFFFFFFFF), hex(0xFFFF7A1A)), 40, 9, 1.15f)
    private val ray = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sun = Paint()
    private val path = Path()

    override fun photo(p: android.graphics.Bitmap?) = roundPhoto(p!!, photoSize, 20f, intArrayOf(Color.WHITE, Color.WHITE), hex(0x66300060))

    override fun build() {
        buildCount(700f)
        over = art.pic(W, H) { c ->
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            // comic dots in two corners
            for (iy in 0 until 26) for (ix in 0 until 26) { val x = ix * 34f + (iy % 2) * 17f; val y = iy * 30f; val d = (x + y) / 900f; val r = 13f * (1 - d); if (r > 1f) { p.color = hex(0x66FF8A00); c.drawCircle(W - x, y, r, p); c.drawCircle(x, H - y, r, p) } }
            art.radial(c, CX, 860f, 1000f, hex(0x59FFFFFF), hex(0x00FFFFFF), .9f, 1.2f)
        }
        pop = art.popper(hex(0xFFFF2F86), hex(0xFFFFD21F))
        for (col in intArrayOf(hex(0xFFFF2F86), hex(0xFF19B5FF), hex(0xFF7A3BEF), hex(0xFF27C76A))) bal.add(art.balloon(col))
    }

    override fun placed() {
        spots["name"]?.let { band = art.ribbon(it.s.w * it.scale, it.s.h * it.scale + 78f, purple) }
        val m = spots["message"]; val f = spots["from"]
        val a = m ?: f; val b = f ?: m
        if (a != null && b != null) {
            val top = a.y - a.s.h * a.scale / 2 - 44f; val bot = b.y + b.s.h * b.scale / 2 + 40f; val w = max(a.s.w * a.scale, b.s.w * b.scale) + 110f
            card = art.pic(w + 60f, bot - top + 60f) { c -> val r = RectF(30f, 30f, 30f + w, 30f + bot - top)
                c.drawRoundRect(r.left, r.top + 12, r.right, r.bottom + 12, 46f, 46f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = argb(.30f, purple) })
                c.drawRoundRect(r, 46f, 46f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hex(0xF7FFFFFF) }) }
            cardY = (top + bot) / 2
        }
    }
    private var cardY = 0f

    override fun back(c: Canvas, t: Float) {
        sun.color = hex(0xFFFFCB1A); c.drawRect(full, sun)
        ray.color = hex(0xFFFFDD4A)
        val turn = t * 9f; val cy = 860f
        for (i in 0 until 12) { val a0 = (i * 30 + turn) * PI / 180; val a1 = (i * 30 + 15 + turn) * PI / 180; path.rewind(); path.moveTo(CX, cy); path.lineTo((CX + cos(a0) * 1500).toFloat(), (cy + sin(a0) * 1500).toFloat()); path.lineTo((CX + cos(a1) * 1500).toFloat(), (cy + sin(a1) * 1500).toFloat()); path.close(); c.drawPath(path, ray) }
        c.drawBitmap(over.bmp, null, full, null)
        val up = seg(t, beat(4f), beat(9f))
        for (i in 0 until 8) { val left = i % 2 == 0; val x = (if (left) 78f else W - 78f) + 60 * (rnd(i, 71) - .5f) + 16 * wave(t, 3.4f, rnd(i, 72)); val y = lerp(H + 420, 300f + 210f * i, easeOut(clamp01(up * 1.9f - i * .06f))) + 20 * wave(t, 2.8f, rnd(i, 73)); art.put(c, bal[i % bal.size], x, y, .72f + .22f * rnd(i, 74), 1f, 6f * wave(t, 3f, rnd(i, 75))) }
        if (t > beat(4f)) conf.rain(c, t, seg(t, beat(4.5f), beat(6f)), 1.1f)
        // later shots fly behind the texts, so everything can be read
        shots(c, t, 8f, 1); shots(c, t, 12f, 2)
    }
    private fun shots(c: Canvas, t: Float, at: Float, i: Int) { val d = t - beat(at); conf.shot(c, d, 210f, 1660f, 66f, 44f, 2900f, 54, 1000 + i * 200); conf.shot(c, d, W - 210f, 1660f, 114f, 44f, 2900f, 54, 1100 + i * 200) }

    override fun intro(c: Canvas, t: Float) = countdown(c, t, ring = purple)

    override fun underName(c: Canvas, x: Float, y: Float, w: Float, h: Float, p: Float, t: Float) { art.put(c, band, x, y + 6f, 1f, min(1f, p * 4), sx = lerp(.2f, 1f, backOut(clamp01(p)))) }

    override fun front(c: Canvas, t: Float) {
        val a = 1 - seg(t, WishTime.END - .2f, WishTime.END)
        val hit = seg(t, beat(3f), beat(3.6f))
        for (s in 0..1) {
            val kick = listOf(4f, 8f, 12f).maxOf { b -> val d = t - beat(b); if (d < 0) 0f else kotlin.math.exp(-7f * d) }
            val x = if (s == 0) 118f - 30 * kick else W - 118f + 30 * kick; val y = lerp(H + 300, 1770f + 30 * kick, easeOut(hit))
            art.put(c, pop, x, y, 1.12f, a, sx = if (s == 0) 1f else -1f)
        }
        shots(c, t, 4f, 0)
    }

    override fun underText(c: Canvas, t: Float, out: Float) { val s = spots["message"] ?: spots["from"] ?: return; val d = t - s.at + .12f; if (d > 0) card?.let { art.put(c, it, CX, cardY, backOut(clamp01(d / .4f)).coerceAtLeast(.01f), clamp01(d * 6) * (1 - out)) } }
}

// ================================================================================================ Memories

/** Polaroids under fairy lights: the old years fall on the table, then the new one. */
internal class Memories(art: WishArt, input: WishInput) : WishScene(art, input) {
    override val titleLook = TextLook("wish_hand", hex(0xFFFFF3DC), shadow = hex(0xCC120603), shadowR = .10f, shadowDy = .04f, glow = hex(0x66FFB45E), glowR = .16f)
    override val nameLook = TextLook("wish_hand", intArrayOf(Color.WHITE, hex(0xFFFFE9BD)), shadow = hex(0xD9120603), shadowR = .09f, shadowDy = .03f, glow = hex(0x80FFA04A), glowR = .16f)
    override val textLook = TextLook("wish_hand", hex(0xFFFFF1DA), shadow = hex(0xD9120603), shadowR = .14f, line = 1.06f)
    override val fromLook = TextLook("wish_hand", hex(0xFFFFCF8A), shadow = hex(0xD9120603), shadowR = .14f)
    override val titleSize = 168f
    override val nameSize = 250f
    override val textSize = 78f
    override val fromSize = 74f
    override val alwaysPhoto = true
    override val photoIn = In.DROP
    override val photoSize = 600f
    override val photoTilt = -3.2f
    override val accent = hex(0xFFFFD08A)
    override val flash = hex(0xFFFFE9C8)
    override val top = 350f
    override val bottom = 1690f

    private lateinit var table: Sprite
    private lateinit var bulb: Sprite
    private var old: List<Sprite> = emptyList()
    private val wire = pen(hex(0xFF1C0F0A), 5f)
    private val path = Path()

    private fun scene(c: Canvas, r: RectF, k: Int) {
        // small drawings for polaroids without a photo
        c.save(); c.clipRect(r)
        val skies = listOf(intArrayOf(hex(0xFF7FC8F0), hex(0xFFFFE8C2)), intArrayOf(hex(0xFFFF9E7A), hex(0xFFFFE0A6)), intArrayOf(hex(0xFF5B4A9A), hex(0xFFFFA68A)), intArrayOf(hex(0xFF0C1240), hex(0xFF7A3A8A)))[k]
        c.drawRect(r, Paint().apply { shader = LinearGradient(0f, r.top, 0f, r.bottom, skies, null, Shader.TileMode.CLAMP) })
        val w = r.width(); val h = r.height(); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        if (k < 3) { p.color = hex(0xFFFFF6D8); c.drawCircle(r.left + w * floatArrayOf(.72f, .5f, .3f)[k], r.top + h * floatArrayOf(.26f, .5f, .56f)[k], w * floatArrayOf(.09f, .15f, .12f)[k], p) }
        val far = intArrayOf(hex(0xFF7FA98A), hex(0xFFB4627A), hex(0xFF5A3A7A), hex(0xFF2A1F5A))[k]; val near = intArrayOf(hex(0xFF3F7A5A), hex(0xFF6A3458), hex(0xFF2C1F4F), hex(0xFF0D0B28))[k]
        for (l in 0..1) { p.color = if (l == 0) far else near; val q = Path().apply { moveTo(r.left, r.bottom); var x = 0f; while (x <= w) { lineTo(r.left + x, r.bottom - h * ((if (l == 0) .34f else .18f) + .09f * sin(x / w * (6 + 3 * l) + k * 2 + l).toFloat())); x += 4f }; lineTo(r.right, r.bottom); close() }; c.drawPath(q, p) }
        if (k == 3) {
            c.translate(r.left, r.top)
            val f = Fireworks(art, listOf(Burst(0f, w * .28f, h * .30f, w * .26f, hex(0xFFFFC44D), hex(0xFFFFF0D0), 80, 0, 3), Burst(0f, w * .74f, h * .24f, w * .22f, hex(0xFFFF5FA8), hex(0xFFB07BFF), 80, 0, 5)), h)
            f.draw(c, .42f)
        }
        c.restore()
    }

    private fun polaroid(size: Float, caption: String, p: android.graphics.Bitmap?, k: Int, big: String? = null): Sprite {
        val w = size; val inner = w - 2 * w * .065f; val h = inner + w * .30f; val pad = 40f
        val s = art.pic(w + 2 * pad, h + 2 * pad) { c ->
            c.drawRoundRect(pad + 4, pad + 14, pad + w - 4, pad + h + 10, 8f, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hex(0x99000000); maskFilter = android.graphics.BlurMaskFilter(18f, android.graphics.BlurMaskFilter.Blur.NORMAL) })
            c.drawRoundRect(pad, pad, pad + w, pad + h, 8f, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, pad, w, pad + h, hex(0xFFFFFDF6), hex(0xFFF0E6D4), Shader.TileMode.CLAMP) })
            val r = RectF(pad + w * .065f, pad + w * .065f, pad + w * .065f + inner, pad + w * .065f + inner)
            if (p != null) c.drawRect(r, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = fill(p, r) }) else scene(c, r, k)
            big?.let { art.put(c, art.text(it, TextLook("wish_royal", SOFT_GOLD, shadow = hex(0xB3000010), shadowR = .08f, glow = hex(0x80FFB547), glowR = .12f), inner * .34f, inner * .9f), r.centerX(), r.top + inner * .56f) }
            c.drawRect(r, pen(hex(0x33000000), 2f))
            art.put(c, art.text(caption, TextLook("wish_hand", hex(0xFF4A3428)), w * .155f, inner), pad + w / 2, r.bottom + w * .115f)
        }
        return Sprite(s.bmp, w, h, s.dens)
    }

    override fun photo(p: android.graphics.Bitmap?): Sprite = polaroid(photoSize, if (p != null) input.year.toString() else "hello, ${input.year}!", p, 3, if (p == null) input.year.toString() else null)

    override fun build() {
        old = (3 downTo 1).mapIndexed { i, n -> polaroid(520f, (input.year - n).toString(), null, i) }
        table = art.pic(W, H, opaque = true) { c ->
            art.vertical(c, 0f, H, intArrayOf(hex(0xFF3A2116), hex(0xFF2A160E), hex(0xFF170B07)))
            // wooden boards
            val n = 6; val bw = W / n
            for (i in 0 until n) { val x = i * bw; val v = rnd(i, 5) - .5f
                c.drawRect(x, 0f, x + bw, H, Paint().apply { color = argb(.22f * kotlin.math.abs(v) * 2, if (v > 0) hex(0xFF8A5A3A) else Color.BLACK) })
                for (g in 0 until 26) { val gx = x + rnd(i * 40 + g, 6) * bw; val q = Path().apply { moveTo(gx, -10f); var y = -10f; while (y < H + 40) { lineTo(gx + 7 * sin(y / (150.0 + 200 * rnd(i * 40 + g, 7)) + g).toFloat(), y); y += 40f } }; c.drawPath(q, pen(argb(.05f + .10f * rnd(i * 40 + g, 8), if (g % 3 == 0) hex(0xFFB9855A) else Color.BLACK), 1.4f + 2.4f * rnd(i * 40 + g, 9))) }
                c.drawRect(x - 2.5f, 0f, x + 2.5f, H, Paint().apply { color = hex(0xB3080302) }) }
            art.radial(c, CX, 420f, 1000f, hex(0x66FFB45E), hex(0x00FFB45E), 1f, .9f)
            art.vertical(c, 900f, H, intArrayOf(0, hex(0x99080302)))
            art.grain(c)
        }
        bulb = art.pic(60f, 84f) { c ->
            c.drawRoundRect(21f, 2f, 39f, 24f, 4f, 4f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hex(0xFF2A1A12) })
            c.drawOval(12f, 20f, 48f, 78f, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(30f, 52f, 32f, intArrayOf(hex(0xFFFFFDF0), hex(0xFFFFDE8E), hex(0xFFF09A3A)), null, Shader.TileMode.CLAMP) })
        }
    }

    override fun back(c: Canvas, t: Float) {
        c.drawBitmap(table.bmp, null, full, null)
        for (i in 0 until 9) art.put(c, art.bokeh(if (i % 2 == 0) hex(0xFFFFB45E) else hex(0xFFFF8A5A)), rnd(i, 81) * W + 30 * wave(t, 7f, rnd(i, 82)), 1300 + rnd(i, 83) * 640, .5f + .9f * rnd(i, 84), .16f + .10f * wave(t, 3f, rnd(i, 85)), add = true)
        // three strings of lamps
        for ((n, q) in listOf(floatArrayOf(-30f, 40f, 640f, 10f, 120f, 7f), floatArrayOf(470f, 0f, 1110f, 60f, 140f, 7f), floatArrayOf(-30f, 170f, 1110f, 140f, 78f, 11f)).withIndex()) {
            val (x0, y0, x1, y1, sag) = q; val cnt = q[5].toInt()
            path.rewind(); path.moveTo(x0, y0); path.quadTo((x0 + x1) / 2, (y0 + y1) / 2 + 2 * sag, x1, y1); c.drawPath(path, wire)
            for (i in 0 until cnt) { val u = (i + .5f) / cnt; val x = lerp(x0, x1, u); val y = lerp(y0, y1, u) + sag * 4 * u * (1 - u)
                val on = .72f + .28f * wave(t, 1.6f + rnd(i, 91 + n), rnd(i, 95 + n)) + .15f * pulse(t)
                art.put(c, art.glow(hex(0xFFFFA84A)), x, y + 44, 1.15f, .62f * on, add = true); art.hang(c, bulb, x, y - 4, 7f * wave(t, 3.4f, i * .13f), .82f) }
        }
    }

    override fun intro(c: Canvas, t: Float) {
        for (i in 0..2) { val d = t - beat(1f + i); if (d < 0) continue
            val p = clamp01(d / .30f); val away = easeIn(seg(t, beat(3.75f), beat(4.25f)))
            val dir = floatArrayOf(-1f, 1f, 0f)[i]
            art.put(c, old[i], CX + dir * 130f + dir * away * 900f, floatArrayOf(800f, 900f, 1010f)[i] + away * (if (i == 2) 1300f else 200f), lerp(1.7f, 1f, easeOut(p)), clamp01(p * 2.4f), floatArrayOf(-11f, 9f, -3f)[i] + (1 - easeOut(p)) * 16f + away * 50f * dir) }
    }
}
