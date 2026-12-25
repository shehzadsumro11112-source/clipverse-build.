package com.clipverse.app.feature.style

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.clipverse.app.R
import com.clipverse.app.feature.wish.CX
import com.clipverse.app.feature.wish.GOLD
import com.clipverse.app.feature.wish.GOLD_STOPS
import com.clipverse.app.feature.wish.H
import com.clipverse.app.feature.wish.Sprite
import com.clipverse.app.feature.wish.TextLook
import com.clipverse.app.feature.wish.W
import com.clipverse.app.feature.wish.WishArt
import com.clipverse.app.feature.wish.WishTime.BEAT
import com.clipverse.app.feature.wish.argb
import com.clipverse.app.feature.wish.backOut
import com.clipverse.app.feature.wish.clamp01
import com.clipverse.app.feature.wish.easeIn
import com.clipverse.app.feature.wish.easeOut
import com.clipverse.app.feature.wish.heartPath
import com.clipverse.app.feature.wish.hex
import com.clipverse.app.feature.wish.leaf
import com.clipverse.app.feature.wish.lerp
import com.clipverse.app.feature.wish.marigold
import com.clipverse.app.feature.wish.petal
import com.clipverse.app.feature.wish.rnd
import com.clipverse.app.feature.wish.seg
import com.clipverse.app.feature.wish.smooth
import com.clipverse.app.feature.wish.wave
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

internal fun solid(color: Int = Color.WHITE) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.color = color }
internal fun pen(color: Int, w: Float) = solid(color).apply { style = Paint.Style.STROKE; strokeWidth = w; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

/** One design: how the background, the title, the photos and the end look. Times are seconds since the part began; [out] 0..1 = it is leaving. */
internal abstract class StyleLook(val art: WishArt, val inp: StyleInput, val plan: StylePlan) {
    val p = inp.colors; val photos = inp.photos
    abstract fun build()
    abstract fun back(c: Canvas, t: Float)
    abstract fun title(c: Canvas, d: Float, out: Float)
    abstract fun photo(c: Canvas, i: Int, d: Float, len: Float, out: Float)
    open fun list(c: Canvas, d: Float, out: Float) {}
    abstract fun last(c: Canvas, d: Float, out: Float)
    open fun front(c: Canvas, t: Float) {}
    open val markColor: Int get() = p.ink
    /** true = this part covers the whole picture with a photo: the small "ClipVerse" must be white there */
    open fun onPhoto(w: StylePlan.What) = false

    private val fill = solid(); private val m = Matrix()
    /** the photo as paint for the area [r]; [zoom] >= 1; the upper part of a tall photo is kept (heads and hands are there) */
    fun paint(b: Bitmap, r: RectF, zoom: Float = 1f, alpha: Float = 1f, high: Float = .42f): Paint {
        val s = max(r.width() / b.width, r.height() / b.height) * zoom
        m.setScale(s, s); m.postTranslate(r.centerX() - b.width * s / 2, r.top + (r.height() - b.height * s) * high)
        fill.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(m) }; fill.alpha = (255 * clamp01(alpha)).toInt(); return fill
    }
    /** 1 on every beat of the music, then quickly down */
    fun pulse(t: Float, sharp: Float = 5f): Float { val b = t / BEAT; return exp(-sharp * (b - kotlin.math.floor(b))) }
    fun text(s: String, look: TextLook, size: Float, w: Float, lines: Int = 1) = if (s.isBlank()) null else art.text(s, look, size, w, lines)
    fun pic(i: Int): Bitmap = photos[i.mod(photos.size)].bitmap
    fun textOf(i: Int): String = photos[i].text.trim()
}

/** Draws a style video at any moment; the preview and the finished file use the same code. */
class StyleRenderer(ctx: Context, val input: StyleInput, px: Int = 720) {
    val plan = StylePlan(input)
    val total: Float get() = plan.total
    private val art = WishArt(ctx, px)
    private val look: StyleLook = when (input.kind) {
        StyleKind.MEHNDI -> MehndiLook(art, input, plan); StyleKind.OUTFIT -> OutfitLook(art, input, plan)
        StyleKind.GLOW -> GlowLook(art, input, plan); StyleKind.RECIPE -> RecipeLook(art, input, plan)
    }
    private val brand = art.asset(R.drawable.cv_logo)
    private val mark: Sprite?; private val markWhite: Sprite?; private val logo: Sprite?; private val invite: Sprite; private val pill: Sprite; private val link: Sprite
    @Volatile private var gone = false
    private val plain = solid()

    init {
        look.build()
        fun logoPaint(b: Bitmap, at: Float, size: Float) = solid().apply { shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(size / b.width, size / b.height); postTranslate(at, at) }) } }
        fun markIn(col: Int): Sprite? = if (!input.mark) null else {
            val txt = art.text("ClipVerse", TextLook("wish_text", col, shadow = if (Color.luminance(col) > .5f) hex(0xAA000000) else hex(0xAAFFFFFF), shadowR = .12f), 34f, 400f)
            art.pic(txt.w + 100f, 70f) { c -> brand?.let { c.drawRoundRect(12f, 12f, 58f, 58f, 13f, 13f, logoPaint(it, 12f, 46f)) }; art.put(c, txt, 70f + txt.w / 2, 36f) }
        }
        mark = markIn(look.markColor); markWhite = if (look.onPhoto(StylePlan.What.TITLE)) markIn(Color.WHITE) else mark
        logo = brand?.let { b -> art.pic(300f, 300f) { c -> art.radial(c, 150f, 150f, 150f, hex(0x88D13FC8), hex(0x00D13FC8)); c.drawRoundRect(40f, 40f, 260f, 260f, 50f, 50f, logoPaint(b, 40f, 220f)) } }
        invite = art.text("Make your own video", TextLook("wish_bold", Color.WHITE, shadow = hex(0x99000000), shadowR = .10f, line = 1.18f), 84f, 900f, 2)
        val inPill = art.text("Free on Google Play", TextLook("wish_bold", Color.WHITE), 48f, 640f); val w = inPill.w + 180f
        pill = art.pic(w, 122f) { c ->
            c.drawRoundRect(8f, 8f, w - 8f, 114f, 53f, 53f, solid().apply { shader = LinearGradient(0f, 0f, w, 0f, hex(0xFFD13FC8), hex(0xFF8B3DF0), Shader.TileMode.CLAMP) })
            c.drawPath(Path().apply { moveTo(56f, 38f); lineTo(56f, 84f); lineTo(94f, 61f); close() }, solid().apply { style = Paint.Style.FILL_AND_STROKE; strokeWidth = 8f; strokeJoin = Paint.Join.ROUND }); art.put(c, inPill, 120f + inPill.w / 2, 61f)
        }
        link = art.text("clipverse.click", TextLook("wish_text", hex(0xFFEDE6FF), shadow = hex(0x88000000), shadowR = .1f), 46f, 800f)
    }

    fun release() { gone = true; art.release() }

    fun draw(c: Canvas, time: Float, w: Float = c.width.toFloat(), h: Float = c.height.toFloat()) {
        if (gone) return
        val t = time.coerceIn(0f, total - .001f)
        c.save(); c.scale(w / W, h / H); c.clipRect(0f, 0f, W, H)
        look.back(c, t)
        val k = plan.at(t); val part = plan.parts[k]; val d = t - part.at
        val over = .38f
        if (part.what != StylePlan.What.END) {
            if (k > 0 && d < over) one(c, plan.parts[k - 1], t - plan.parts[k - 1].at, d / over)
            one(c, part, d, 0f)
            look.front(c, t)
            (if (look.onPhoto(part.what)) markWhite else mark)?.let { art.put(c, it, CX, 1846f, 1f, .85f) }
        } else {
            one(c, plan.parts[k - 1], t - plan.parts[k - 1].at, 0f); look.front(c, t); end(c, d)
        }
        c.restore()
    }

    private fun one(c: Canvas, p: StylePlan.Part, d: Float, out: Float) = when (p.what) {
        StylePlan.What.TITLE -> look.title(c, d, out); StylePlan.What.LIST -> look.list(c, d, out)
        StylePlan.What.PHOTO -> look.photo(c, p.index, d, p.len, out); StylePlan.What.LAST -> look.last(c, d, out); StylePlan.What.END -> Unit
    }

    private fun end(c: Canvas, d: Float) {
        plain.color = argb(.87f * smooth(seg(d, 0f, .3f)), hex(0xFF0B0418)); c.drawRect(0f, 0f, W, H, plain)
        fun pop(at: Float) = backOut(clamp01((d - at) / .34f), 1.5f)
        fun a(at: Float) = clamp01((d - at) / .14f)
        logo?.let { art.put(c, it, CX, 690f, pop(.05f), a(.05f)) }
        if (d > .12f) art.put(c, invite, CX, 950f, .8f + .2f * pop(.12f), a(.12f)); val y = 950f + invite.h / 2 + 120f
        if (d > .22f) art.put(c, pill, CX, y, pop(.22f) * (1 + .02f * wave(d, BEAT * 2)), a(.22f)); if (d > .32f) art.put(c, link, CX, y + 124f, 1f, a(.32f))
    }
}

// ================================================================================================ Mehndi

internal class MehndiLook(art: WishArt, inp: StyleInput, plan: StylePlan) : StyleLook(art, inp, plan) {
    private lateinit var bg: Sprite; private lateinit var garland: Sprite; private val drops = ArrayList<Sprite>(); private lateinit var mandala: Sprite; private val petals = ArrayList<Sprite>()
    private var head: Sprite? = null; private var by: Sprite? = null; private var ask: Sprite? = null; private val names = ArrayList<Sprite?>(); private val notes = ArrayList<Sprite?>()
    private val gold = LinearGradient(120f, 300f, 960f, 1500f, GOLD, GOLD_STOPS, Shader.TileMode.CLAMP)
    override val markColor = Color.WHITE

    /** a window like in an old palace */
    private fun arch(cx: Float, top: Float, w: Float, h: Float) = Path().apply {
        val l = cx - w / 2; val r = cx + w / 2; val s = top + w * .40f
        moveTo(l, top + h); lineTo(l, s); cubicTo(l, s - w * .24f, cx - w * .17f, top + w * .13f, cx, top); cubicTo(cx + w * .17f, top + w * .13f, r, s - w * .24f, r, s); lineTo(r, top + h); close()
    }

    override fun build() {
        bg = art.pic(W, H, opaque = true) { c -> art.vertical(c, 0f, H, p.back); art.radial(c, CX, 880f, 900f, argb(.34f, p.accent2), argb(0f, p.accent2)); for (y in 0 until 14) for (x in 0 until 9) c.drawCircle(x * 135f + (if (y % 2 == 0) 0f else 67f), y * 146f, 5f, solid(argb(.12f, p.accent))); art.grain(c, strength = 5) }
        mandala = art.pic(1100f, 1100f) { c ->
            val g = pen(argb(.55f, p.accent), 4f)
            fun ring(n: Int, r: Float, w: Float, h: Float) { for (i in 0 until n) { c.save(); c.rotate(360f * i / n, 550f, 550f); c.drawPath(Path().apply { moveTo(550f, 550f - r + h / 2); cubicTo(550f - w, 550f - r + h * .1f, 550f - w * .6f, 550f - r - h * .3f, 550f, 550f - r - h / 2); cubicTo(550f + w * .6f, 550f - r - h * .3f, 550f + w, 550f - r + h * .1f, 550f, 550f - r + h / 2); close() }, g); c.drawCircle(550f, 550f - r - h * .5f - 16f, 5f, solid(argb(.55f, p.accent))); c.restore() } }
            for (r in floatArrayOf(80f, 176f, 300f, 410f)) c.drawCircle(550f, 550f, r, g); ring(12, 128f, 30f, 80f); ring(16, 236f, 40f, 106f); ring(24, 354f, 36f, 92f); ring(32, 462f, 34f, 84f)
        }
        garland = art.pic(W + 60f, 230f) { c -> val n = 24; for (i in 0..n) { val x = (W + 60f) * i / n; val y = 34f + 92f * abs(sin(i * PI / 8)).toFloat(); if (i % 2 == 1) { leaf(c, x, y + 12f, 66f, 76f + (i % 4) * 8f, hex(0xFF5F9A3A)); leaf(c, x, y + 12f, 62f, 104f, hex(0xFF3F7A2C)) }; if (i % 3 == 2) marigold(c, x, y, 32f, hex(0xFFFF9A5A), hex(0xFFE8501C), hex(0xFF8E2406)) else marigold(c, x, y, 32f) } }
        for (k in 0..1) drops.add(art.pic(70f, 230f + 120f * k) { c -> val hh = 230f + 120f * k; c.drawLine(35f, 0f, 35f, hh - 30f, pen(hex(0xFFD8B25A), 3f)); var y = 24f; var i = 0; while (y < hh - 40f) { if (i % 3 == 1) marigold(c, 35f, y, 20f, Color.WHITE, hex(0xFFFFF0D0), hex(0xFFC9A46A)) else marigold(c, 35f, y, 20f); y += 37f; i++ }; c.drawCircle(35f, hh - 24f, 13f, solid().apply { shader = LinearGradient(20f, 0f, 50f, 0f, GOLD, GOLD_STOPS, Shader.TileMode.CLAMP) }) })
        for (col in longArrayOf(0xFFFFC02E, 0xFFF2851C, 0xFFE23C74)) petals.add(art.petal(hex(col)))
        val goldText = TextLook("wish_script", GOLD, GOLD_STOPS, outline = hex(0xFF6E3E08), outlineW = .010f, shadow = hex(0xB3000000), shadowR = .10f, shadowDy = .04f, shine = true)
        val white = TextLook("wish_text", p.ink, line = 1.3f, shadow = hex(0xCC000000), shadowR = .14f)
        head = text(inp.title, goldText, 170f, 940f, 2); by = text(inp.by, TextLook("wish_brush", p.accent, shadow = hex(0xCC000000), shadowR = .14f), 58f, 800f)
        ask = text(inp.last, goldText, 124f, 940f, 2)
        for (i in photos.indices) { names.add(text(inp.kind.label(i), goldText, 118f, 700f)); notes.add(text(textOf(i), white, 52f, 900f, 2)) }
    }

    private fun frame(c: Canvas, b: Bitmap, cx: Float, top: Float, w: Float, h: Float, zoom: Float, a: Float) {
        val r = RectF(cx - w / 2, top, cx + w / 2, top + h); val path = arch(cx, top, w, h); val k = w / 800f
        c.drawPath(path, pen(argb(.45f * a, Color.BLACK), 40f * k).apply { maskFilter = BlurMaskFilter(24f * k, BlurMaskFilter.Blur.NORMAL) })
        c.drawPath(path, paint(b, r, zoom, a)); val line = pen(Color.WHITE, 17f * k).apply { shader = gold; alpha = (255 * a).toInt() }
        c.drawPath(path, line); c.drawPath(arch(cx, top + 34f * k, w - 52f * k, h - 60f * k), pen(argb(.75f * a, p.accent), 3.4f * k))
        for (s in intArrayOf(-1, 1)) for (i in 0..2) c.drawCircle(cx + s * (w / 2 - 34f * k - i * 24f * k), top + h - 34f * k, (9f - 2f * i) * k, solid(argb(.9f * a, p.accent)))
        c.drawCircle(cx, top - 4f * k, 15f * k, solid(argb(a, hex(0xFFFFF1C4))))
    }

    override fun back(c: Canvas, t: Float) {
        c.drawBitmap(bg.bmp, null, RectF(0f, 0f, W, H), null); art.put(c, mandala, CX, 880f, 1.16f + .02f * pulse(t), .42f, t * 5f)
        fall(c, t, 0, 12)
    }
    private fun fall(c: Canvas, t: Float, from: Int, to: Int) { for (i in from until to) { val v = 110f + 120f * rnd(i, 31); val y = (rnd(i, 32) * 2200 + v * t).mod(2200f) - 140; val x = rnd(i, 33) * W + 70 * wave(t, 3.1f + 2 * rnd(i, 34), rnd(i, 35)); art.put(c, petals[i % 3], x, y, .36f + .40f * rnd(i, 36), .95f, rnd(i, 37) * 360 + t * 80 * (rnd(i, 38) - .5f), sx = .3f + .7f * abs(wave(t, 2.1f + rnd(i, 39), rnd(i, 40)))) } }
    override fun front(c: Canvas, t: Float) {
        art.hang(c, drops[1], 60f, 40f, 3f * wave(t, 3.1f)); art.hang(c, drops[1], W - 60f, 40f, 3f * wave(t, 3.4f, .3f)); art.hang(c, drops[0], 190f, 60f, 3f * wave(t, 2.9f, .6f)); art.hang(c, drops[0], W - 190f, 60f, 3f * wave(t, 3.2f, .1f))
        art.hang(c, garland, CX, -18f, .3f * wave(t, 4.2f)); fall(c, t, 12, 15)
    }

    override fun title(c: Canvas, d: Float, out: Float) {
        val a = 1 - out; val z = 1f + .02f * d
        frame(c, pic(0), CX, 330f - 60f * out, 640f, 860f, z, a)
        head?.let { art.put(c, it, CX, 1370f, 1f + .012f * pulse(d), a); art.shine(c, it, CX, 1370f, 1f, (d - .5f) / .9f, a) }
        by?.let { art.put(c, it, CX, 1370f + (head?.h ?: 0f) / 2 + 90f, 1f, a) }
    }
    override fun photo(c: Canvas, i: Int, d: Float, len: Float, out: Float) {
        val e = easeOut(clamp01(d / .5f)); val a = clamp01(d / .22f) * (1 - out); val s = lerp(.84f, 1f, backOut(clamp01(d / .5f), 1.3f)) + .06f * out
        c.save(); c.scale(s, s, CX, 860f); c.rotate((1 - e) * (if (i % 2 == 0) -4f else 4f), CX, 860f); frame(c, pic(i), CX, 296f, 790f, 1130f, 1.02f + .035f * d, a); c.restore()
        val n = seg(d, .22f, .62f); val ny = 1540f; names[i]?.let { if (n > 0f) { art.put(c, it, CX, ny + (1 - easeOut(n)) * 50f, 1f, n * (1 - out)); art.shine(c, it, CX, ny, 1f, (d - .7f) / .8f, 1 - out) } }
        val m = seg(d, .4f, .8f); notes[i]?.let { if (m > 0f) art.put(c, it, CX, ny + 78f + it.h / 2 + (1 - easeOut(m)) * 40f, 1f, m * (1 - out)) }
        // a little gold where the new picture arrives
        val f = clamp01(1 - d / .55f); if (f > 0f) art.put(c, art.glow(p.accent), CX, 860f, 8f, .55f * f, add = true)
    }
    override fun last(c: Canvas, d: Float, out: Float) {
        val n = min(photos.size, 6); val cols = if (n == 1) 1 else if (n <= 4) 2 else 3; val rows = (n + cols - 1) / cols
        val w = if (cols == 1) 700f else if (cols == 2) 400f else 296f; val h = if (rows == 1) w * 1.42f else min(w * 1.36f, 1060f / rows - 40f); val y0 = 330f + (1080f - rows * (h + 44f)) / 2
        for (i in 0 until n) { val r = i / cols; val inRow = if (r == rows - 1) n - r * cols else cols; val cx = CX + (i % cols - (inRow - 1) / 2f) * (w + 36f); val q = backOut(clamp01((d - i * .09f) / .4f), 1.4f); if (q > 0f) { c.save(); val top = y0 + r * (h + 44f); c.scale(q, q, cx, top + h / 2); frame(c, pic(i), cx, top, w, h, 1.03f, 1 - out); c.restore() } }
        val a = seg(d, .35f, .75f); ask?.let { if (a > 0f) { art.put(c, it, CX, 1570f, 1f + .015f * pulse(d), a * (1 - out)); art.shine(c, it, CX, 1570f, 1f, (d - 1f) / .9f) } }; by?.let { if (a > 0f) art.put(c, it, CX, 1570f + (ask?.h ?: 0f) / 2 + 66f, .92f, a) }
    }
}

// ================================================================================================ Outfits

internal class OutfitLook(art: WishArt, inp: StyleInput, plan: StylePlan) : StyleLook(art, inp, plan) {
    private lateinit var bg: Sprite; private lateinit var word: Sprite; private var head: Sprite? = null; private var by: Sprite? = null; private lateinit var top: Sprite; private var ask: Sprite? = null
    private val nums = ArrayList<Sprite>(); private val notes = ArrayList<Sprite?>()
    private val dark get() = Color.luminance(p.back[0]) < .3f
    override val markColor: Int get() = p.ink
    override fun onPhoto(w: StylePlan.What) = w == StylePlan.What.TITLE || w == StylePlan.What.LAST

    override fun build() {
        bg = art.pic(W, H, opaque = true) { c -> art.vertical(c, 0f, H, p.back); c.drawRect(0f, 1290f, W, H, solid(argb(if (dark) .16f else .22f, p.accent2))); c.drawCircle(980f, 180f, 330f, solid(argb(.13f, p.accent))); c.drawCircle(60f, 1500f, 260f, solid(argb(.12f, p.accent2))); art.grain(c, strength = 4) }
        word = art.text("STYLE", TextLook("wish_bold", argb(if (dark) .10f else .13f, p.accent), caps = true, spacing = .06f), 330f, 1500f)
        val bold = TextLook("wish_bold", Color.WHITE, line = 1.02f, caps = true, shadow = hex(0x99000000), shadowR = .10f, shadowDy = .03f)
        head = text(inp.title, bold, 176f, 940f, 3); by = text(inp.by, TextLook("wish_text", Color.WHITE, shadow = hex(0x99000000), shadowR = .12f), 50f, 800f)
        top = art.text("LOOKBOOK", TextLook("wish_text", Color.WHITE, spacing = .42f, shadow = hex(0x99000000), shadowR = .14f), 44f, 900f)
        ask = text(inp.last, TextLook("wish_bold", p.paper.let { if (Color.luminance(p.accent) > .55f) hex(0xFF1B1A20) else Color.WHITE }, line = 1.16f), 70f, 820f, 3)
        val on = if (Color.luminance(p.accent) > .55f) hex(0xFF1B1A20) else Color.WHITE
        for (i in photos.indices) { nums.add(art.text("%02d".format(i + 1), TextLook("wish_bold", intArrayOf(p.accent), outline = if (dark) hex(0xFF1B1A20) else Color.WHITE, outlineW = .035f, shadow = hex(0x40000000), shadowR = .05f, shadowDy = .03f), 300f, 700f)); notes.add(text(textOf(i).ifBlank { inp.kind.label(i) }, TextLook("wish_bold", on, line = 1.15f), 56f, 780f, 2)) }
    }
    override fun back(c: Canvas, t: Float) { c.drawBitmap(bg.bmp, null, RectF(0f, 0f, W, H), null); for (r in 0..4) { val dir = if (r % 2 == 0) 1f else -1f; val w = word.w + 120f; var x = (dir * t * 46f).mod(w) - w; while (x < W + w) { art.put(c, word, x + w / 2, 250f + r * 380f, 1f, 1f); x += w } } }

    override fun title(c: Canvas, d: Float, out: Float) {
        val r = RectF(0f, 0f, W, H); c.save(); c.translate(-easeIn(out) * W * 1.05f, 0f)
        c.drawRect(r, paint(pic(0), r, 1.04f + .02f * d)); c.drawRect(0f, 900f, W, H, solid().apply { shader = LinearGradient(0f, 900f, 0f, H, hex(0x00000000), hex(0xD9000000), Shader.TileMode.CLAMP) }); c.drawRect(0f, 0f, W, 320f, solid().apply { shader = LinearGradient(0f, 0f, 0f, 320f, hex(0x80000000), hex(0x00000000), Shader.TileMode.CLAMP) })
        c.drawRect(40f, 40f, W - 40f, H - 40f, pen(hex(0xCCFFFFFF), 4f)); art.put(c, top, CX, 130f)
        val hh = head?.h ?: 0f; val y = 1610f - hh / 2; head?.let { art.put(c, it, CX, y, 1f + .01f * pulse(d)) }
        val bar = easeOut(seg(d, .15f, .7f)); c.drawRoundRect(CX - 170f * max(.55f, bar), 1656f, CX + 170f * max(.55f, bar), 1670f, 7f, 7f, solid(p.accent)); by?.let { art.put(c, it, CX, 1724f) }
        c.restore()
    }
    override fun photo(c: Canvas, i: Int, d: Float, len: Float, out: Float) {
        val e = backOut(clamp01(d / .52f), 1.1f); val tilt = if (i % 2 == 0) -1.8f else 1.8f; val dx = (1 - e) * 1150f - easeIn(out) * 1250f
        c.save(); c.translate(dx, 0f); c.rotate(tilt + (1 - e) * 7f, CX, 860f)
        val r = RectF(130f, 250f, 950f, 1470f); val off = if (i % 2 == 0) -1 else 1
        c.drawRect(r.left + off * 48f, r.top + 48f, r.right + off * 48f, r.bottom + 48f, solid(p.accent)); c.drawRect(r.left - 20f, r.top - 20f, r.right + 20f, r.bottom + 20f, solid(p.paper).apply { setShadowLayer(26f, 0f, 14f, hex(0x55000000)) }); c.drawRect(r, paint(pic(i), r, 1.02f + .035f * d)); c.restore()
        val n = backOut(clamp01((d - .16f) / .4f), 1.6f); if (d > .16f) art.put(c, nums[i], (if (i % 2 == 0) 230f else W - 230f) - easeIn(out) * 1250f, 300f, n, 1f, if (i % 2 == 0) -5f else 5f)
        val m = easeOut(seg(d, .26f, .66f)); notes[i]?.let { if (m > 0f) { val w = it.w + 110f; val hh = it.h + 66f; c.save(); c.translate(-easeIn(out) * 1250f, (1 - m) * 90f); c.drawRoundRect(CX - w / 2, 1600f - hh / 2, CX + w / 2, 1600f + hh / 2, min(hh / 2, 60f), min(hh / 2, 60f), solid(argb(m, p.accent))); art.put(c, it, CX, 1600f, 1f, m); c.restore() } }
    }
    override fun last(c: Canvas, d: Float, out: Float) {
        // all looks next to each other like pages of a magazine
        val n = min(photos.size, 4); val w = W / n
        for (i in 0 until n) { val e = easeOut(clamp01((d - i * .08f) / .5f)); val r = RectF(i * w, 0f, (i + 1) * w, H); c.save(); c.translate(0f, (1 - e) * (if (i % 2 == 0) H else -H)); c.drawRect(r, paint(pic(i), r, 1.03f + .02f * d)); if (i > 0) c.drawRect(r.left - 5f, 0f, r.left + 5f, H, solid(p.paper)); c.restore() }
        val a = backOut(clamp01((d - .4f) / .4f), 1.3f); if (d > .4f) { val hh = (ask?.h ?: 40f) + 120f; val w2 = min(940f, (ask?.w ?: 500f) + 140f); c.save(); c.scale(a, a, CX, 960f); c.drawRect(CX - w2 / 2, 960f - hh / 2, CX + w2 / 2, 960f + hh / 2, solid(p.accent).apply { setShadowLayer(30f, 0f, 12f, hex(0x66000000)) }); c.drawRect(CX - w2 / 2 + 16f, 960f - hh / 2 + 16f, CX + w2 / 2 - 16f, 960f + hh / 2 - 16f, pen(hex(0x99FFFFFF), 3f)); ask?.let { art.put(c, it, CX, 960f) }; c.restore() }
        by?.let { if (d > .7f) art.put(c, it, CX, 1700f, 1f, seg(d, .7f, 1f)) }
    }
}

// ================================================================================================ Before & After

internal class GlowLook(art: WishArt, inp: StyleInput, plan: StylePlan) : StyleLook(art, inp, plan) {
    private lateinit var bg: Sprite; private var head: Sprite? = null; private var by: Sprite? = null; private var ask: Sprite? = null; private lateinit var before: Sprite; private lateinit var after: Sprite; private val notes = ArrayList<Sprite?>()
    override val markColor = Color.WHITE
    private fun tag(s: String, bright: Boolean): Sprite { val dark = hex(0xFF3A0A24); val t = art.text(s, TextLook("wish_bold", if (bright) dark else Color.WHITE, caps = true, spacing = .06f), 46f, 700f); val w = t.w + 84f; return art.pic(w, 96f) { c -> c.drawRoundRect(4f, 8f, w - 4f, 88f, 40f, 40f, solid(if (bright) p.accent else hex(0xB3000000))); if (!bright) c.drawRoundRect(4f, 8f, w - 4f, 88f, 40f, 40f, pen(hex(0x66FFFFFF), 2.4f)); art.put(c, t, w / 2, 48f) } }

    override fun build() {
        bg = art.pic(W, H, opaque = true) { c -> art.vertical(c, 0f, H, p.back); art.radial(c, CX, 820f, 900f, argb(.45f, p.accent2), argb(0f, p.accent2)); art.grain(c, strength = 5) }
        val script = TextLook("wish_script", intArrayOf(Color.WHITE, p.paper, p.accent), shadow = hex(0x99000000), shadowR = .10f, shadowDy = .04f, glow = argb(.45f, p.accent2), glowR = .18f, shine = true)
        head = text(inp.title, script, 200f, 960f, 2); by = text(inp.by, TextLook("wish_brush", p.accent, shadow = hex(0x99000000), shadowR = .12f), 56f, 800f); ask = text(inp.last, script, 130f, 940f, 2)
        before = tag("Before", false); after = tag("After", true)
        // the text of the second photo of a pair belongs to the result; without one the text of the first
        for (i in 0 until photos.size / 2) notes.add(text(textOf(2 * i + 1).ifBlank { textOf(2 * i) }, TextLook("wish_text", Color.WHITE, line = 1.3f, shadow = hex(0x99000000), shadowR = .14f), 54f, 900f, 2))
    }
    override fun back(c: Canvas, t: Float) {
        c.drawBitmap(bg.bmp, null, RectF(0f, 0f, W, H), null)
        for (i in 0 until 16) { val y = (rnd(i, 61) * 2100f - t * (20f + 26f * rnd(i, 62))).mod(2100f) - 90f; art.put(c, art.bokeh(if (i % 2 == 0) p.accent else p.accent2), rnd(i, 63) * W + 20 * wave(t, 6f, rnd(i, 64)), y, .4f + rnd(i, 65), .12f + .20f * rnd(i, 66), add = true) }
    }
    override fun front(c: Canvas, t: Float) { for (i in 0 until 9) { val tw = max(0f, wave(t, 1.3f + rnd(i, 71), rnd(i, 72))); art.put(c, art.glint(Color.WHITE), 60f + rnd(i, 73) * 960f, 200f + rnd(i, 74) * 1500f, .25f + .5f * rnd(i, 75) * tw, tw * .85f, add = true) } }

    private fun card(c: Canvas, r: RectF, a: Float) { c.drawRoundRect(r.left - 12f, r.top - 12f, r.right + 12f, r.bottom + 12f, 66f, 66f, solid(argb(a, Color.WHITE)).apply { setShadowLayer(34f, 0f, 16f, argb(.5f * a, Color.BLACK)) }) }

    override fun title(c: Canvas, d: Float, out: Float) {
        val a = 1 - out; val z = 1.03f + .02f * d; val r = RectF(90f, 520f, 990f, 1500f)
        c.save(); val s = 1 + .06f * out; c.scale(s, s, CX, 1000f); card(c, r, a)
        val sl = 90f; val clip = Path().apply { addRoundRect(r, 54f, 54f, Path.Direction.CW) }
        c.save(); c.clipPath(clip)
        // each half shows the middle of its photo
        val left = Path().apply { moveTo(r.left, r.top); lineTo(CX + sl, r.top); lineTo(CX - sl, r.bottom); lineTo(r.left, r.bottom); close() }; val right = Path().apply { moveTo(CX + sl, r.top); lineTo(r.right, r.top); lineTo(r.right, r.bottom); lineTo(CX - sl, r.bottom); close() }
        c.drawPath(left, paint(pic(0), RectF(r.left, r.top, CX + sl, r.bottom), z, a)); c.drawPath(right, paint(pic(1), RectF(CX - sl, r.top, r.right, r.bottom), z, a))
        c.drawLine(CX + sl, r.top, CX - sl, r.bottom, pen(argb(a, Color.WHITE), 12f)); c.restore()
        art.put(c, before, r.left + 40f + before.w / 2, r.bottom - 80f, 1f, a); art.put(c, after, r.right - 40f - after.w / 2, r.bottom - 80f, 1f, a); c.restore()
        head?.let { art.put(c, it, CX, 330f, 1f + .012f * pulse(d), a); art.shine(c, it, CX, 330f, 1f, (d - .5f) / .9f, a) }; by?.let { art.put(c, it, CX, 1620f, 1f, a) }
    }
    override fun photo(c: Canvas, i: Int, d: Float, len: Float, out: Float) {
        val e = backOut(clamp01(d / .45f), 1.2f); val a = clamp01(d / .2f) * (1 - out); val r = RectF(80f, 250f, 1000f, 1500f)
        c.save(); val s = lerp(.86f, 1f, e) + .05f * out; c.scale(s, s, CX, 875f); card(c, r, a)
        val go = BEAT * 2.6f; val dur = BEAT * 1.5f; val q = clamp01((d - go) / dur); val x = lerp(r.left - 60f, r.right + 60f, smooth(q)); val done = q >= 1f
        c.drawRoundRect(r, 54f, 54f, paint(pic(2 * i), r, 1.02f + .03f * min(d, go + dur), a))
        if (q > 0f) { c.save(); c.clipRect(r.left, r.top, if (done) r.right else x, r.bottom); c.drawRoundRect(r, 54f, 54f, paint(pic(2 * i + 1), r, 1.02f + .025f * max(0f, d - go), a)); c.restore() }
        if (q > 0f && !done) { c.drawLine(x, r.top - 20f, x, r.bottom + 20f, pen(Color.WHITE, 9f)); art.put(c, art.glow(p.accent), x, r.centerY(), 5f, .8f, add = true, sy = 2.6f); for (k in 0..6) { val yy = lerp(r.top + 40f, r.bottom - 40f, (k / 6f + t2(d, k)).mod(1f)); art.put(c, art.glint(Color.WHITE), x + 26f * wave(d, .5f, k * .3f), yy, .5f + .4f * rnd(k, 81), 1f, d * 200f, add = true) } }
        val fl = clamp01(1 - (d - go - dur) / .5f); if (done && fl > 0f) { c.drawRoundRect(r, 54f, 54f, solid(argb(.38f * fl, Color.WHITE))); art.put(c, art.glow(p.accent), CX, 875f, 9f, .6f * fl, add = true) }
        val b1 = seg(d, .2f, .45f) * (1 - seg(q, .35f, .6f)); if (b1 > 0f) art.put(c, before, r.left + 44f + before.w / 2, r.top + 86f, 1f, b1 * (1 - out)); val b2 = backOut(clamp01((q - .75f) / .25f), 1.7f); if (q > .75f) art.put(c, after, r.right - 44f - after.w / 2, r.top + 86f, b2, 1 - out); c.restore()
        val m = seg(d, go + dur, go + dur + .4f); notes.getOrNull(i)?.let { if (m > 0f) art.put(c, it, CX, 1640f + (1 - easeOut(m)) * 40f, 1f, m * (1 - out)) }
        if (done) for (k in 0 until 18) { val dd = d - go - dur; val ang = rnd(k, 91) * 6.283f; val rr = 760f * (1 - exp(-3f * dd)) * (.5f + .5f * rnd(k, 92)); val aa = clamp01(1 - dd / 1.1f); if (aa > 0f) art.put(c, art.glint(if (k % 2 == 0) Color.WHITE else p.accent), CX + cos(ang) * rr, 875f + sin(ang) * rr + 120f * dd * dd, .5f + .5f * rnd(k, 93), aa, dd * 240f, add = true) }
    }
    private fun t2(d: Float, k: Int) = d * (.4f + .3f * rnd(k, 82))
    override fun last(c: Canvas, d: Float, out: Float) {
        val i = (photos.size / 2 - 1) * 2; val h = 1010f
        for (k in 0..1) { val e = backOut(clamp01((d - k * .14f) / .45f), 1.2f); val cx = if (k == 0) 292f else W - 292f; val r = RectF(cx - 232f, 330f, cx + 232f, 330f + h); c.save(); c.translate((1 - e) * (if (k == 0) -700f else 700f), 0f); c.rotate(if (k == 0) -2f else 2f, cx, 800f); card(c, r, 1f); c.drawRoundRect(r, 54f, 54f, paint(pic(i + k), r, 1.03f + .02f * d)); art.put(c, if (k == 0) before else after, cx, r.bottom - 74f, .9f); c.restore() }
        val a = seg(d, .4f, .8f); ask?.let { if (a > 0f) { art.put(c, it, CX, 1530f, 1f + .015f * pulse(d), a); art.shine(c, it, CX, 1530f, 1f, (d - 1f) / .9f) } }; by?.let { if (a > 0f) art.put(c, it, CX, 1530f + (ask?.h ?: 0f) / 2 + 74f, 1f, a) }
    }
}

// ================================================================================================ Recipe

internal class RecipeLook(art: WishArt, inp: StyleInput, plan: StylePlan) : StyleLook(art, inp, plan) {
    private lateinit var bg: Sprite; private var head: Sprite? = null; private var by: Sprite? = null; private var ask: Sprite? = null; private val chips = ArrayList<Sprite>(); private val nums = ArrayList<Sprite>(); private val notes = ArrayList<Sprite?>()
    private lateinit var paper: Sprite; private val items = ArrayList<Sprite>(); private lateinit var plate: Sprite; private lateinit var fork: Sprite; private lateinit var knife: Sprite

    override fun build() {
        bg = art.pic(W, H, opaque = true) { c ->
            art.vertical(c, 0f, H, p.back)
            // table cloth
            for (band in 0..1) { val y0 = if (band == 0) 0f else H - 176f; for (x in 0 until 14) for (y in 0 until 2) { val dark = (x % 2) + (y % 2); c.drawRect(x * 80f, y0 + y * 80f, x * 80f + 80f, y0 + y * 80f + 80f, solid(argb(if (dark == 0) .10f else if (dark == 1) .34f else .72f, p.accent))) }; c.drawRect(0f, if (band == 0) 160f else y0 - 0f, W, if (band == 0) 168f else y0 + 8f, solid(argb(.9f, p.accent))) }
            for (i in 0 until 18) { val x = rnd(i, 3) * W; val y = 240f + rnd(i, 4) * 1440f; if (i % 3 == 0) c.drawCircle(x, y, 9f + 9f * rnd(i, 5), solid(argb(.14f, p.accent))) else leaf(c, x, y, 46f + 34f * rnd(i, 6), rnd(i, 7) * 360f, argb(.22f, hex(0xFF5F9A4A))) }
            art.grain(c, strength = 4)
        }
        val title = TextLook("wish_brush", intArrayOf(p.accent), outline = Color.WHITE, outlineW = .045f, shadow = hex(0x33000000), shadowR = .07f, shadowDy = .04f, line = 1.30f)
        head = text(inp.title, title, 190f, 960f, 2); by = text(inp.by, TextLook("wish_bold", p.ink), 48f, 800f); ask = text(inp.last, title, 130f, 940f, 2)
        for (s in listOf(inp.time to "⏱", inp.serves to "🍽")) if (s.first.isNotBlank()) { val t = art.text(s.second + "  " + s.first.trim(), TextLook("wish_bold", p.ink), 48f, 460f); val w = t.w + 80f; chips.add(art.pic(w, 104f) { c -> c.drawRoundRect(8f, 8f, w - 8f, 96f, 44f, 44f, solid(Color.WHITE).apply { setShadowLayer(8f, 0f, 4f, hex(0x33000000)) }); art.put(c, t, w / 2, 52f) }) }
        val on = Color.WHITE
        for (i in photos.indices) { nums.add(art.pic(220f, 220f) { c -> c.drawCircle(110f, 110f, 92f, solid(p.accent).apply { setShadowLayer(12f, 0f, 6f, hex(0x55000000)) }); c.drawCircle(110f, 110f, 92f, pen(Color.WHITE, 10f)); art.put(c, art.text("${i + 1}", TextLook("wish_bold", on), 104f, 130f), 110f, 110f) }); notes.add(text(textOf(i).ifBlank { inp.kind.label(i) }, TextLook("wish_bold", p.ink, line = 1.26f), 60f, 830f, 4)) }
        plate = art.pic(1000f, 1000f) { c -> c.drawCircle(500f, 500f, 452f, solid(Color.WHITE).apply { setShadowLayer(34f, 0f, 20f, hex(0x55000000)) }); c.drawCircle(500f, 500f, 424f, pen(argb(.35f, p.accent), 5f)); for (i in 0 until 40) { val a = 2 * PI * i / 40; c.drawCircle(500f + cos(a).toFloat() * 438f, 500f + sin(a).toFloat() * 438f, 4f, solid(argb(.5f, p.accent2))) } }
        val steel = intArrayOf(hex(0xFFE9ECF0), hex(0xFFA9B0BA), hex(0xFFF7F9FB), hex(0xFF8B929C))
        fork = art.pic(110f, 760f) { c -> val g = solid().apply { shader = LinearGradient(10f, 0f, 100f, 0f, steel, null, Shader.TileMode.CLAMP) }; for (i in 0..3) c.drawRoundRect(14f + i * 23f, 10f, 26f + i * 23f, 190f, 6f, 6f, g); c.drawPath(Path().apply { moveTo(14f, 170f); lineTo(95f, 170f); cubicTo(95f, 260f, 72f, 270f, 66f, 300f); lineTo(43f, 300f); cubicTo(37f, 270f, 14f, 260f, 14f, 170f); close() }, g); c.drawRoundRect(42f, 290f, 67f, 750f, 13f, 13f, g) }
        knife = art.pic(110f, 760f) { c -> val g = solid().apply { shader = LinearGradient(10f, 0f, 100f, 0f, steel, null, Shader.TileMode.CLAMP) }; c.drawPath(Path().apply { moveTo(40f, 340f); lineTo(40f, 20f); cubicTo(90f, 40f, 88f, 260f, 78f, 340f); close() }, g); c.drawRoundRect(40f, 330f, 70f, 750f, 14f, 14f, g) }
        if (inp.ingredients.isNotEmpty()) {
            val list = inp.ingredients.take(12); val size = if (list.size <= 7) 60f else 48f; val row = if (list.size <= 7) 128f else 92f; val hh = 250f + row * list.size
            paper = art.pic(960f, hh) { c -> c.drawRoundRect(20f, 16f, 940f, hh - 24f, 40f, 40f, solid(Color.WHITE).apply { setShadowLayer(18f, 0f, 9f, hex(0x44000000)) }); for (i in list.indices) c.drawLine(80f, 226f + row * (i + 1) - 12f, 880f, 226f + row * (i + 1) - 12f, pen(argb(.16f, p.ink), 3f)); art.put(c, art.text("Ingredients", TextLook("wish_brush", p.accent), 100f, 800f), 480f, 128f) }
            for (s in list) items.add(art.text(s, TextLook("wish_bold", p.ink), size, 700f))
        }
    }
    override fun back(c: Canvas, t: Float) { c.drawBitmap(bg.bmp, null, RectF(0f, 0f, W, H), null) }

    private fun dish(c: Canvas, b: Bitmap, cx: Float, cy: Float, s: Float, z: Float, a: Float) {
        art.put(c, fork, cx - 500f * s, cy + 20f, s, a); art.put(c, knife, cx + 500f * s, cy + 20f, s, a); art.put(c, plate, cx, cy, s, a)
        val r = 396f * s; c.drawCircle(cx, cy, r, paint(b, RectF(cx - r, cy - r, cx + r, cy + r), z, a, .5f)); c.drawCircle(cx, cy, r, pen(argb(.25f * a, Color.BLACK), 3f))
    }
    override fun title(c: Canvas, d: Float, out: Float) {
        // a title of two lines needs more room: the plate gets smaller and moves up, nothing lies on top of each other
        val a = 1 - out; val th = head?.h ?: 0f; val under = (if (chips.isEmpty()) 0f else 128f) + (if (by == null) 0f else 80f); val top = min(1370f - th / 2, 1722f - under - th)
        val size = if (top >= 1165f) .94f else min(.9f, (top - 250f) / 904f); val dy = if (top >= 1165f) 730f else 236f + 452f * size
        dish(c, pic(0), CX, dy - 60f * out, size + .006f * pulse(d), 1.03f + .02f * d, a); steam(c, CX, dy - 425f * size, d, a)
        head?.let { art.put(c, it, CX, top + th / 2, 1f + .012f * pulse(d), a) }; var y = top + th
        if (chips.isNotEmpty()) { val sum = chips.sumOf { it.w.toDouble() }.toFloat() + 24f * max(0, chips.size - 1); var x = CX - sum / 2; for (k in chips) { art.put(c, k, x + k.w / 2, y + 74f, 1f, a); x += k.w + 24f }; y += 128f }
        by?.let { art.put(c, it, CX, y + 46f, 1f, a) }
    }
    private fun steam(c: Canvas, x: Float, y: Float, t: Float, a: Float) { for (k in -1..1) { val path = Path(); for (i in 0..14) { val u = i / 14f; val px = x + k * 90f + 26f * sin(u * 6f + t * 2.6f + k); val py = y - 130f * u + 40f; if (i == 0) path.moveTo(px, py) else path.lineTo(px, py) }; c.drawPath(path, pen(argb(.5f * a * (.6f + .4f * wave(t, 1.6f, k * .3f)), Color.WHITE), 16f).apply { maskFilter = BlurMaskFilter(9f, BlurMaskFilter.Blur.NORMAL) }) } }

    override fun list(c: Canvas, d: Float, out: Float) {
        if (items.isEmpty()) return
        val e = backOut(clamp01(d / .45f), 1.2f); val hh = paper.h; val y0 = 930f - hh / 2 + (1 - e) * 1500f - easeIn(out) * 1700f; c.save(); c.rotate(-1.2f * (1 - out), CX, 930f); art.put(c, paper, CX, y0 + hh / 2)
        val big = items.size <= 7; val row = if (big) 128f else 92f
        items.forEachIndexed { i, s -> val q = backOut(clamp01((d - .4f - i * BEAT * .5f) / .3f), 1.6f); if (q > 0f) { val y = y0 + 210f + row * i + row / 2; val r = (if (big) 26f else 20f) * q; c.drawCircle(140f, y, r, solid(p.accent)); c.drawPath(Path().apply { moveTo(140f - r * .45f, y); lineTo(140f - r * .1f, y + r * .38f); lineTo(140f + r * .5f, y - r * .38f) }, pen(Color.WHITE, r * .24f)); art.put(c, s, 200f + s.w / 2 + (1 - clamp01(q)) * 40f, y, 1f, clamp01(q)) } }
        c.restore()
    }
    override fun photo(c: Canvas, i: Int, d: Float, len: Float, out: Float) {
        val e = backOut(clamp01(d / .5f), 1.15f); val dx = (1 - e) * 1100f - easeIn(out) * 1200f; val r = RectF(80f, 250f, 1000f, 1270f)
        c.save(); c.translate(dx, 0f); c.rotate((1 - e) * 5f, CX, 760f); c.drawRoundRect(r.left - 14f, r.top - 14f, r.right + 14f, r.bottom + 14f, 70f, 70f, solid(Color.WHITE).apply { setShadowLayer(26f, 0f, 14f, hex(0x4D000000)) }); c.drawRoundRect(r, 58f, 58f, paint(pic(i), r, 1.02f + .03f * d, 1f, .5f)); c.restore()
        val n = backOut(clamp01((d - .2f) / .36f), 2f); if (d > .2f) art.put(c, nums[i], 138f - easeIn(out) * 1200f, 286f, n)
        notes[i]?.let { val m = easeOut(seg(d, .26f, .6f)); if (m > 0f) { val hh = max(170f, it.h + 100f); val cy = 1500f; c.save(); c.translate(-easeIn(out) * 1200f, (1 - m) * 110f); c.drawRoundRect(70f, cy - hh / 2, W - 70f, cy + hh / 2, 48f, 48f, solid(argb(m, Color.WHITE)).apply { setShadowLayer(16f, 0f, 8f, argb(.24f * m, Color.BLACK)) }); c.drawRoundRect(70f, cy - hh / 2 + 34f, 84f, cy + hh / 2 - 34f, 7f, 7f, solid(argb(m, p.accent))); art.put(c, it, CX, cy, 1f, m); c.restore() } }
        // how far the recipe is
        val k = photos.size; if (k > 1) for (q in 0 until k) c.drawCircle(CX + (q - (k - 1) / 2f) * 40f, 1700f, if (q == i) 11f else 7f, solid(argb(if (q <= i) 1f else .3f, p.accent)))
    }
    override fun last(c: Canvas, d: Float, out: Float) {
        val e = backOut(clamp01(d / .5f), 1.2f); dish(c, pic(photos.size - 1), CX, 760f, .94f * e.coerceAtLeast(.01f), 1.03f + .02f * d, clamp01(d / .2f)); steam(c, CX, 350f, d, clamp01(d / .6f))
        val a = seg(d, .35f, .7f); ask?.let { if (a > 0f) art.put(c, it, CX, 1410f, backOut(a, 1.4f) * (1 + .015f * pulse(d)), a) }; by?.let { if (a > 0f) art.put(c, it, CX, 1410f + (ask?.h ?: 0f) / 2 + 70f, 1f, a) }
        for (k in 0 until 7) { val b = d - .5f - k * .14f; if (b > 0f) { val y = 1240f - 300f * b; val x = CX + (rnd(k, 5) - .5f) * 760f + 24f * wave(b, 1.2f, rnd(k, 6)); val aa = clamp01(b * 4) * clamp01(1.5f - b); if (aa > 0f) c.drawPath(heartPath(x, y, 24f + 16f * rnd(k, 7)), solid(argb(aa, if (k % 2 == 0) p.accent else p.accent2))) } }
    }
}
