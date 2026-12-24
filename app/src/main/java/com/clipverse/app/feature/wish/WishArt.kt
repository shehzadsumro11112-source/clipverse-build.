package com.clipverse.app.feature.wish

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * The drawing box of the wish videos. All sizes are in a 1080 x 1920 space, whatever the real size is.
 * Slow things (blur, gradients, texts) are drawn once into sprites; a frame only puts sprites and simple shapes,
 * so an ordinary phone draws a frame in a few milliseconds and the preview looks exactly like the video.
 */

internal const val W = 1080f
internal const val H = 1920f
internal const val CX = W / 2

// ------------------------------------------------------------------------------------------------ small maths

internal fun clamp01(x: Float) = if (x < 0f) 0f else if (x > 1f) 1f else x
/** 0 before a, 1 after b */
internal fun seg(t: Float, a: Float, b: Float) = clamp01((t - a) / (b - a))
internal fun smooth(x: Float) = x * x * (3 - 2 * x)
internal fun easeOut(x: Float) = 1 - (1 - x) * (1 - x) * (1 - x)
internal fun easeIn(x: Float) = x * x * x
internal fun backOut(x: Float, s: Float = 1.9f): Float { val y = x - 1; return 1 + y * y * ((s + 1) * y + s) }
internal fun elastic(x: Float): Float =
    if (x <= 0f) 0f else if (x >= 1f) 1f else (2.0.pow(-9.0 * x) * sin((x * 10 - 0.75) * (2 * PI / 3.2)) + 1).toFloat()
internal fun lerp(a: Float, b: Float, f: Float) = a + (b - a) * f
internal fun wave(t: Float, period: Float, phase: Float = 0f) = sin((t / period + phase) * 2 * PI).toFloat()
/** the same "random" number 0..1 for the same i, in the preview and in the video */
internal fun rnd(i: Int, salt: Int = 0): Float {
    var h = i * 374761393 + salt * 668265263
    h = (h xor (h ushr 13)) * 1274126177
    h = h xor (h ushr 16)
    return (h and 0xFFFFFF) / 16777216f
}
internal fun argb(a: Float, c: Int) = (c and 0xFFFFFF) or ((clamp01(a) * 255).toInt() shl 24)
internal fun mix(a: Int, b: Int, f: Float): Int {
    fun ch(s: Int) = (((a ushr s) and 255) + (((b ushr s) and 255) - ((a ushr s) and 255)) * f).toInt().coerceIn(0, 255) shl s
    return ch(24) or ch(16) or ch(8) or ch(0)
}
internal fun Long.c(): Int = toInt()

// ------------------------------------------------------------------------------------------------ sprites and texts

/** A picture that is drawn once. w and h = the visible part (without glow and shadow around it). */
internal class Sprite(val bmp: Bitmap, val w: Float, val h: Float, val dens: Float, val mask: Bitmap? = null)

/** How a text looks. Sizes of outline, glow and shadow are parts of the letter size. */
internal class TextLook(
    val font: String,
    val colors: IntArray,
    val stops: FloatArray? = null,
    val outline: Int = 0, val outlineW: Float = 0f,
    val outline2: Int = 0, val outline2W: Float = 0f,
    val glow: Int = 0, val glowR: Float = 0f, val glowTimes: Int = 1,
    val shadow: Int = 0, val shadowR: Float = 0f, val shadowDy: Float = 0f,
    val bevel: Boolean = false,
    /** solid block under the letters (sticker look), and how deep it is */
    val deep: Int = 0, val deepDy: Float = 0f,
    val caps: Boolean = false, val spacing: Float = 0f, val line: Float = 1.12f, val shine: Boolean = false,
    /** a picture as paint (glitter) instead of the colours */
    val tile: Bitmap? = null,
    /** every letter its own colour (only for letters that jump in one by one) */
    val rainbow: IntArray? = null
) {
    constructor(font: String, color: Int, shadow: Int = 0, shadowR: Float = 0f, shadowDy: Float = 0f, glow: Int = 0, glowR: Float = 0f,
                caps: Boolean = false, spacing: Float = 0f, line: Float = 1.12f) :
        this(font, intArrayOf(color), null, shadow = shadow, shadowR = shadowR, shadowDy = shadowDy, glow = glow, glowR = glowR, caps = caps, spacing = spacing, line = line)
}

internal val GOLD = intArrayOf(0xFFFFF7D1.c(), 0xFFF9DC83.c(), 0xFFE2A93A.c(), 0xFFB9770F.c(), 0xFFF3CC62.c(), 0xFFFFF4BF.c(), 0xFFDDA941.c())
internal val GOLD_STOPS = floatArrayOf(0f, .24f, .47f, .53f, .62f, .82f, 1f)
internal val SOFT_GOLD = intArrayOf(0xFFFFF8DC.c(), 0xFFF8DB8B.c(), 0xFFE0AC4B.c())
internal val ROSE = intArrayOf(0xFFFFEDE6.c(), 0xFFF3BFAE.c(), 0xFFD58C7C.c(), 0xFFB0655B.c(), 0xFFE9AB9B.c(), 0xFFFFE6DC.c(), 0xFFCF8878.c())

internal class WishArt(val ctx: Context, val px: Int) {
    val k = px / W
    private val made = java.util.Collections.synchronizedList(ArrayList<Bitmap>())
    /** gives the memory of all pictures back at once (nothing may be drawn with them afterwards) */
    fun release() { synchronized(made) { made.forEach { it.recycle() }; made.clear() } }
    private val faces = HashMap<String, Typeface>()

    fun face(name: String): Typeface = faces.getOrPut(name) {
        runCatching { Typeface.createFromAsset(ctx.assets, if (name == URDU) "fonts/NotoNastaliqUrdu.ttf" else "wish/fonts/$name.ttf") }
            .getOrDefault(Typeface.DEFAULT_BOLD)
    }

    /** A picture of w x h, drawn once. [detail] below 1 for soft things: fewer pixels to draw. */
    fun pic(w: Float, h: Float, opaque: Boolean = false, detail: Float = 1f, draw: (Canvas) -> Unit): Sprite {
        val d = k * detail
        val b = Bitmap.createBitmap(max(1, Math.round(w * d)), max(1, Math.round(h * d)), Bitmap.Config.ARGB_8888)
        made.add(b)
        val c = Canvas(b)
        c.scale(b.width / w, b.height / h)
        draw(c)
        if (opaque) b.setHasAlpha(false)
        return Sprite(b, w, h, d)
    }

    fun asset(resId: Int): Bitmap? = runCatching { BitmapFactory.decodeResource(ctx.resources, resId) }.getOrNull()

    // ---- putting sprites on a frame

    private val m = Matrix()
    private val sp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val plus = PorterDuffXfermode(PorterDuff.Mode.ADD)
    private val dstIn = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    private val dstOut = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)

    /** Puts a sprite with its middle at x, y. */
    fun put(c: Canvas, s: Sprite, x: Float, y: Float, scale: Float = 1f, alpha: Float = 1f, rot: Float = 0f, sx: Float = 1f, add: Boolean = false, sy: Float = 1f) {
        if (alpha <= 0.004f || scale == 0f || sx == 0f) return
        m.setTranslate(-s.bmp.width / 2f, -s.bmp.height / 2f)
        m.postScale(scale * sx / s.dens, scale * sy / s.dens)
        if (rot != 0f) m.postRotate(rot)
        m.postTranslate(x, y)
        sp.alpha = (clamp01(alpha) * 255).toInt()
        sp.xfermode = if (add) plus else null
        c.drawBitmap(s.bmp, m, sp)
        sp.xfermode = null
    }

    /** A sprite that hangs from the point x, y (lanterns, bunting): it swings around that point. */
    fun hang(c: Canvas, s: Sprite, x: Float, y: Float, rot: Float = 0f, scale: Float = 1f, alpha: Float = 1f) {
        m.setTranslate(-s.bmp.width / 2f, 0f)
        m.postScale(scale / s.dens, scale / s.dens)
        m.postRotate(rot)
        m.postTranslate(x, y)
        sp.alpha = (clamp01(alpha) * 255).toInt()
        c.drawBitmap(s.bmp, m, sp)
    }

    private val area = RectF()
    private val layer = Paint()
    private val band by lazy {
        pic(260f, 10f, detail = .6f) { cv ->
            cv.drawRect(0f, 0f, 260f, 10f, Paint().apply {
                shader = LinearGradient(0f, 0f, 260f, 0f, intArrayOf(0x00FFFFFF, 0x66FFFFFF, 0xF2FFFFFF.c(), 0x66FFFFFF, 0x00FFFFFF), floatArrayOf(0f, .32f, .5f, .68f, 1f), Shader.TileMode.CLAMP)
            })
        }
    }
    private val ramp by lazy {
        pic(120f, 4f) { cv -> cv.drawRect(0f, 0f, 120f, 4f, Paint().apply { shader = LinearGradient(0f, 0f, 120f, 0f, 0, 0xFF000000.c(), Shader.TileMode.CLAMP) }) }
    }

    /** A strip of light that runs over golden letters; p goes from 0 to 1. */
    fun shine(c: Canvas, s: Sprite, x: Float, y: Float, scale: Float, p: Float, alpha: Float = 1f) {
        val mk = s.mask ?: return
        if (p <= 0f || p >= 1f || alpha <= 0f) return
        val hw = s.bmp.width / s.dens / 2 * scale; val hh = s.bmp.height / s.dens / 2 * scale
        area.set(x - hw, y - hh, x + hw, y + hh)
        // only inside the picture of the letters, else its border would show as a thin line
        area.inset(2f / k, 2f / k)
        c.save(); c.clipRect(area)
        layer.alpha = (alpha * 230).toInt(); layer.xfermode = plus
        c.saveLayer(area, layer)
        val bx = lerp(x - hw - 160f, x + hw + 160f, p)
        m.setTranslate(-band.bmp.width / 2f, -band.bmp.height / 2f)
        m.postScale(1f / band.dens, hh * 3.2f / band.bmp.height)
        m.postRotate(20f); m.postTranslate(bx, y)
        sp.alpha = 255; sp.xfermode = null
        c.drawBitmap(band.bmp, m, sp)
        m.setTranslate(-mk.width / 2f, -mk.height / 2f); m.postScale(scale / s.dens, scale / s.dens); m.postTranslate(x, y)
        sp.xfermode = dstIn
        c.drawBitmap(mk, m, sp)
        sp.xfermode = null
        c.restore(); c.restore()
    }

    /** Shows a sprite from one side to the other, like writing. Returns the x of the "pen". */
    fun wipe(c: Canvas, s: Sprite, x: Float, y: Float, scale: Float, p: Float, rtl: Boolean, alpha: Float = 1f): Float {
        val hw = s.bmp.width / s.dens / 2 * scale; val hh = s.bmp.height / s.dens / 2 * scale
        if (p >= 1f) { put(c, s, x, y, scale, alpha); return x + (if (rtl) -hw else hw) }
        if (p <= 0f) return x + (if (rtl) hw else -hw)
        val inkHalf = s.w * scale / 2 + 30f
        val edge = 110f
        val pen = if (rtl) lerp(x + inkHalf + edge, x - inkHalf - edge, p) else lerp(x - inkHalf - edge, x + inkHalf + edge, p)
        area.set(max(0f, x - hw), y - hh, min(W, x + hw), y + hh)
        layer.alpha = 255; layer.xfermode = null
        c.saveLayer(area, layer)
        put(c, s, x, y, scale, alpha)
        // everything behind the pen goes away softly
        sp.alpha = 255; sp.xfermode = dstOut
        m.setScale(edge / ramp.bmp.width, hh * 2.4f / ramp.bmp.height)
        if (rtl) { m.postScale(-1f, 1f); m.postTranslate(pen + edge / 2, y - hh * 1.2f) } else m.postTranslate(pen - edge / 2, y - hh * 1.2f)
        c.drawBitmap(ramp.bmp, m, sp)
        layer.xfermode = dstOut; layer.alpha = 255
        if (rtl) c.drawRect(x - hw - 5, y - hh - 5, pen - edge / 2 + .5f, y + hh + 5, layer) else c.drawRect(pen + edge / 2 - .5f, y - hh - 5, x + hw + 5, y + hh + 5, layer)
        layer.xfermode = null
        sp.xfermode = null
        c.restore()
        return pen
    }

    // ---- texts

    private val tp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val box = Rect()

    private fun faceFor(text: String, look: TextLook, size: Float): Pair<Typeface, Float> {
        val urdu = text.any { it in '\u0600'..'\u06FF' || it in '\u0750'..'\u077F' || it in '\uFB50'..'\uFDFF' || it in '\uFE70'..'\uFEFC' }
        // Nastaliq letters are small for their size, above all in a message
        if (urdu) return face(URDU) to (if (size < 90f) 1.06f else .84f)
        // letters that our small font files do not have (Hindi, Bangla, Chinese ...) come from the phone's own bold font
        val latin = text.all { it.code < 0x180 || !it.isLetter() }
        return if (latin) face(look.font) to 1f else Typeface.DEFAULT_BOLD to .82f
    }

    /** [asked] = the size the text was asked for: it alone decides how big Urdu letters are drawn, so a text is measured exactly as it is drawn later */
    private fun style(p: Paint, text: String, look: TextLook, size: Float, asked: Float) {
        val (f, factor) = faceFor(text, look, asked)
        p.typeface = f
        p.textSize = size * factor
        p.letterSpacing = if (factor == 1f) look.spacing else 0f
        p.style = Paint.Style.FILL; p.shader = null; p.maskFilter = null
    }

    fun linesOf(text: String, look: TextLook, size: Float, maxW: Float, maxLines: Int, gain: Float = 1.12f): Pair<List<String>, Float> {
        val clean = text.trim().replace(Regex("\\s+"), " ")
        // "Ali & Sara" never breaks behind the "&"
        val words = ArrayList<String>()
        for (w in clean.split(' ')) if (words.isNotEmpty() && words.last() in listOf("&", "+", "and", "aur")) words[words.size - 1] = words.last() + " " + w else words.add(w)
        style(tp, clean, look, 100f, size)
        fun width(s: String) = tp.measureText(s)
        var best: Pair<List<String>, Float>? = null
        for (n in 1..min(maxLines, words.size)) {
            var lo = words.maxOf { width(it) }; var hi = max(lo, width(clean))
            fun wrap(limit: Float): List<String> {
                val out = ArrayList<String>(); var line = ""
                for (w in words) { val next = if (line.isEmpty()) w else "$line $w"; if (line.isNotEmpty() && width(next) > limit) { out.add(line); line = w } else line = next }
                out.add(line); return out
            }
            if (wrap(lo).size > n) { repeat(18) { val mid = (lo + hi) / 2; if (wrap(mid).size <= n) hi = mid else lo = mid } } else hi = lo
            val lines = wrap(hi + .01f)
            val s = min(size, maxW / max(1f, lines.maxOf { width(it) }) * 100f)
            val b = best
            if (b == null || s > b.second * gain) best = lines to s
        }
        return best!!
    }

    /** Draws a text with everything it wears (shadow, glow, outline, gradient) into a sprite. */
    fun text(text: String, look: TextLook, size: Float, maxW: Float, maxLines: Int = 1, gain: Float = 1.12f): Sprite {
        val str = (if (look.caps) text.uppercase() else text).ifBlank { " " }
        val (lines, sz) = linesOf(str, look, size, maxW, maxLines, gain)
        style(tp, str, look, sz, size)
        val rtl = tp.typeface == face(URDU)
        val boxes = lines.map { tp.getTextBounds(it, 0, it.length, box); Rect(box) }
        val step = sz * look.line * (if (rtl) 1.75f else 1f)
        val inkW = max(1, boxes.maxOf { it.width() }).toFloat()
        val top = boxes.first().top.toFloat(); val bottom = step * (lines.size - 1) + boxes.last().bottom
        val inkH = max(1f, bottom - top)
        val pad = 8f + sz * max(max(look.glowR * 2.2f, look.shadowR * 2f + abs(look.shadowDy)), max(look.outlineW, look.outline2W) + look.deepDy)
        val bw = inkW + 2 * pad; val bh = inkH + 2 * pad
        fun each(c: Canvas, dx: Float = 0f, dy: Float = 0f) = lines.forEachIndexed { i, l ->
            c.drawText(l, bw / 2 - boxes[i].width() / 2f - boxes[i].left + dx, pad - top + i * step + dy, tp)
        }
        var mask: Bitmap? = null
        val s = pic(bw, bh) { c ->
            tp.color = 0; tp.strokeJoin = Paint.Join.ROUND
            if (look.shadow != 0) {
                tp.color = look.shadow; tp.maskFilter = if (look.shadowR > 0) BlurMaskFilter(max(.5f, sz * look.shadowR), BlurMaskFilter.Blur.NORMAL) else null
                if (max(look.outlineW, look.outline2W) > 0) { tp.style = Paint.Style.FILL_AND_STROKE; tp.strokeWidth = sz * 2 * max(look.outlineW, look.outline2W) }
                each(c, 0f, sz * (look.shadowDy + look.deepDy)); tp.maskFilter = null; tp.style = Paint.Style.FILL
            }
            if (look.glow != 0) {
                for (i in 0 until look.glowTimes) {
                    tp.color = look.glow; tp.maskFilter = BlurMaskFilter(max(.5f, sz * look.glowR / (1 + i * 1.6f)), BlurMaskFilter.Blur.NORMAL); each(c)
                }
                tp.maskFilter = null
            }
            fun stroke(color: Int, width: Float, dy: Float = 0f) {
                tp.style = Paint.Style.FILL_AND_STROKE; tp.color = color; tp.strokeWidth = sz * 2 * width; each(c, 0f, dy); tp.style = Paint.Style.FILL
            }
            if (look.deep != 0) {
                val n = max(2, (sz * look.deepDy / 2).toInt())
                for (i in n downTo 1) { if (max(look.outlineW, look.outline2W) > 0) stroke(look.deep, max(look.outlineW, look.outline2W), sz * look.deepDy * i / n) else { tp.color = look.deep; each(c, 0f, sz * look.deepDy * i / n) } }
            }
            if (look.outline2 != 0) stroke(look.outline2, look.outline2W)
            if (look.outline != 0) stroke(look.outline, look.outlineW)
            if (look.bevel) {
                val e = max(1.2f, sz * .012f)
                tp.color = 0xCC3A1E00.c(); each(c, 0f, e * 1.3f)
                tp.color = 0xE6FFFFFF.c(); each(c, 0f, -e)
            }
            lines.forEachIndexed { i, l ->
                val y = pad - top + i * step
                if (look.tile != null) {
                    tp.color = Color.WHITE; tp.shader = BitmapShader(look.tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply { setLocalMatrix(Matrix().apply { setScale(1 / k, 1 / k) }) }
                } else if (look.colors.size == 1) { tp.shader = null; tp.color = look.colors[0] } else {
                    // the same height for "Ali" and "Gypsy": the gradient follows the letters, not the tails
                    val hi = y + min(boxes[i].top.toFloat(), -sz * .5f); val lo = y + max(boxes[i].bottom * .55f, 0f)
                    tp.color = Color.WHITE; tp.shader = LinearGradient(0f, hi, 0f, lo, look.colors, look.stops, Shader.TileMode.CLAMP)
                }
                c.drawText(l, bw / 2 - boxes[i].width() / 2f - boxes[i].left, y, tp)
            }
            tp.shader = null
        }
        if (look.shine) mask = pic(bw, bh) { c -> tp.color = Color.WHITE; each(c) }.bmp
        return Sprite(s.bmp, inkW, inkH, s.dens, mask)
    }

    /** Places on the letters where something can sparkle, counted from the middle of the sprite. */
    fun sparkPoints(s: Sprite, n: Int, seed: Int = 1): FloatArray {
        val mk = s.mask ?: s.bmp; val out = ArrayList<Float>(); val r = Random(seed.toLong())
        var tries = 0
        while (out.size < n * 2 && tries++ < n * 60) { val x = r.nextInt(mk.width); val y = r.nextInt(mk.height); if (Color.alpha(mk.getPixel(x, y)) > 200) { out.add((x - mk.width / 2f) / s.dens); out.add((y - mk.height / 2f) / s.dens) } }
        return out.toFloatArray()
    }

    /** The letters (or, in joined scripts, the words) of a line one by one, for texts that jump in. dx = place in the line. */
    fun pieces(text: String, look: TextLook, size: Float, maxW: Float): List<Pair<Float, Sprite>> {
        val str = if (look.caps) text.uppercase() else text
        val (_, sz) = linesOf(str, look, size, maxW, 1)
        style(tp, str, look, sz, size)
        val joined = str.any { it.isLetter() && it.code >= 0x250 } || str.any { it.isSurrogate() || it.code in 0x2600..0x27BF || it.code == 0xFE0F }
        val parts = ArrayList<Pair<Int, String>>()
        if (joined) { var i = 0; for (w in str.split(' ')) { if (w.isNotEmpty()) parts.add(i to w); i += w.length + 1 } }
        else str.forEachIndexed { i, ch -> if (ch != ' ') parts.add(i to ch.toString()) }
        val total = tp.measureText(str)
        val rtl = tp.typeface == face(URDU)
        val out = ArrayList<Pair<Float, Sprite>>()
        val whole = Rect().also { tp.getTextBounds(str, 0, str.length, it) }
        for ((nr, pp) in parts.withIndex()) {
            val (i, part) = pp
            style(tp, str, look, sz, size)
            val before = tp.measureText(str, 0, i); val w = tp.measureText(part)
            val pad = 8f + sz * max(max(look.glowR * 2.2f, look.shadowR * 2f + abs(look.shadowDy)), max(look.outlineW, look.outline2W) + look.deepDy)
            val b = one(part, look, sz, w, whole, pad, look.rainbow?.let { it[nr % it.size] })
            out.add((if (rtl) total - before - w / 2 else before + w / 2) - total / 2 to b)
        }
        return out
    }

    private fun one(part: String, look: TextLook, sz: Float, adv: Float, whole: Rect, pad: Float, own: Int?): Sprite {
        val bw = adv + 2 * pad; val bh = whole.height() + 2 * pad
        val y = pad - whole.top
        val s = pic(bw, bh) { c ->
            tp.strokeJoin = Paint.Join.ROUND
            val o = max(look.outlineW, look.outline2W)
            if (look.shadow != 0) {
                tp.color = look.shadow; tp.maskFilter = if (look.shadowR > 0) BlurMaskFilter(max(.5f, sz * look.shadowR), BlurMaskFilter.Blur.NORMAL) else null
                if (o > 0) { tp.style = Paint.Style.FILL_AND_STROKE; tp.strokeWidth = sz * 2 * o }
                c.drawText(part, pad, y + sz * (look.shadowDy + look.deepDy), tp); tp.maskFilter = null; tp.style = Paint.Style.FILL
            }
            if (look.glow != 0) for (i in 0 until look.glowTimes) { tp.color = look.glow; tp.maskFilter = BlurMaskFilter(max(.5f, sz * look.glowR / (1 + i * 1.6f)), BlurMaskFilter.Blur.NORMAL); c.drawText(part, pad, y, tp); tp.maskFilter = null }
            fun stroke(color: Int, width: Float, dy: Float = 0f) { tp.style = Paint.Style.FILL_AND_STROKE; tp.color = color; tp.strokeWidth = sz * 2 * width; c.drawText(part, pad, y + dy, tp); tp.style = Paint.Style.FILL }
            if (look.deep != 0) { val n = max(2, (sz * look.deepDy / 2).toInt()); for (i in n downTo 1) stroke(look.deep, o, sz * look.deepDy * i / n) }
            if (look.outline2 != 0) stroke(look.outline2, look.outline2W)
            if (look.outline != 0) stroke(look.outline, look.outlineW)
            if (own != null) { tp.color = Color.WHITE; tp.shader = LinearGradient(0f, y + whole.top, 0f, y + whole.bottom, mix(own, Color.WHITE, .28f), own, Shader.TileMode.CLAMP) }
            else if (look.colors.size == 1) tp.color = look.colors[0] else { tp.color = Color.WHITE; tp.shader = LinearGradient(0f, y + whole.top, 0f, y + whole.bottom, look.colors, look.stops, Shader.TileMode.CLAMP) }
            c.drawText(part, pad, y, tp); tp.shader = null
        }
        return Sprite(s.bmp, adv, whole.height().toFloat(), s.dens)
    }

    // ---- light, sky, particles

    private val glows = HashMap<Int, Sprite>()
    /** soft round light, 200 wide */
    fun glow(color: Int): Sprite = glows.getOrPut(color) {
        pic(200f, 200f, detail = .7f) { c ->
            c.drawCircle(100f, 100f, 100f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(100f, 100f, 100f, intArrayOf(argb(1f, mix(color, Color.WHITE, .55f)), argb(.55f, color), argb(.16f, color), argb(0f, color)), floatArrayOf(0f, .16f, .5f, 1f), Shader.TileMode.CLAMP)
            })
        }
    }

    private val glints = HashMap<Int, Sprite>()
    /** star with four rays, 200 wide */
    fun glint(color: Int): Sprite = glints.getOrPut(color) {
        pic(200f, 200f) { c ->
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.shader = RadialGradient(100f, 100f, 46f, argb(.65f, color), argb(0f, color), Shader.TileMode.CLAMP); c.drawCircle(100f, 100f, 46f, p)
            p.shader = RadialGradient(100f, 100f, 98f, intArrayOf(Color.WHITE, argb(.9f, mix(color, Color.WHITE, .5f)), argb(0f, color)), floatArrayOf(0f, .25f, 1f), Shader.TileMode.CLAMP)
            val q = Path()
            for (i in 0 until 8) { val a = i * PI / 4 - PI / 2; val r = if (i % 2 == 0) 98.0 else 7.5; val x = (100 + cos(a) * r).toFloat(); val y = (100 + sin(a) * r).toFloat(); if (i == 0) q.moveTo(x, y) else q.lineTo(x, y) }; q.close()
            c.drawPath(q, p)
        }
    }

    private val bokehs = HashMap<Int, Sprite>()
    /** out-of-focus light, 200 wide */
    fun bokeh(color: Int): Sprite = bokehs.getOrPut(color) {
        pic(200f, 200f, detail = .7f) { c ->
            c.drawCircle(100f, 100f, 98f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(100f, 100f, 98f, intArrayOf(argb(.38f, color), argb(.42f, color), argb(.62f, mix(color, Color.WHITE, .25f)), argb(0f, color)), floatArrayOf(0f, .8f, .94f, 1f), Shader.TileMode.CLAMP)
            })
        }
    }

    /** A little noise keeps soft skies from showing stripes in the video. */
    fun grain(c: Canvas, w: Float = W, h: Float = H, strength: Int = 9) {
        val r = Random(5)
        val n = 160
        val px = IntArray(n * n) { val v = r.nextInt(strength * 2 + 1) - strength; if (v >= 0) Color.argb(v, 255, 255, 255) else Color.argb(-v, 0, 0, 0) }
        val b = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
        val sh = BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        sh.setLocalMatrix(Matrix().apply { setScale(1 / k, 1 / k) })
        c.drawRect(0f, 0f, w, h, Paint().apply { shader = sh })
    }

    fun vertical(c: Canvas, top: Float, bottom: Float, colors: IntArray, stops: FloatArray? = null, w: Float = W) =
        c.drawRect(0f, top, w, bottom, Paint(Paint.DITHER_FLAG).apply { shader = LinearGradient(0f, top, 0f, bottom, colors, stops, Shader.TileMode.CLAMP) })

    fun radial(c: Canvas, x: Float, y: Float, r: Float, inner: Int, outer: Int, sx: Float = 1f, sy: Float = 1f) {
        c.save(); c.translate(x, y); c.scale(sx, sy)
        c.drawCircle(0f, 0f, r, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply { shader = RadialGradient(0f, 0f, r, inner, outer, Shader.TileMode.CLAMP) })
        c.restore()
    }

    fun stars(c: Canvas, n: Int, bottom: Float, seed: Int, color: Int = Color.WHITE) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until n) {
            val y = rnd(i, seed) * bottom
            p.color = argb((.25f + .7f * rnd(i, seed + 1)) * (1 - .75f * y / bottom), color)
            c.drawCircle(rnd(i, seed + 2) * W, y, .8f + 2.1f * rnd(i, seed + 3).pow(3), p)
        }
    }

    companion object { const val URDU = "urdu" }
}

// ------------------------------------------------------------------------------------------------ fireworks

/** kind: 0 round, 1 willow (long golden rain), 2 ring, 3 heart, 4 crackling */
internal class Burst(val at: Float, val x: Float, val y: Float, val r: Float, val c1: Int, val c2: Int, val n: Int = 90, val kind: Int = 0, val seed: Int = 1)

internal class Fireworks(private val art: WishArt, private val bursts: List<Burst>, private val ground: Float) {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
    private val pts = FloatArray(4 * 260)
    private val heads = FloatArray(2 * 260)

    /** how bright the sky is lit right now, 0..1 */
    fun light(t: Float): Float {
        var s = 0f
        for (b in bursts) { val d = t - b.at; if (d in 0f..1.2f) s += exp(-4f * d) * b.r / 330f }
        return min(1f, s)
    }

    fun draw(c: Canvas, t: Float, alpha: Float = 1f) {
        for (b in bursts) one(c, b, t - b.at, alpha)
    }

    private fun one(c: Canvas, b: Burst, d: Float, alpha: Float) {
        val life = if (b.kind == 1) 2.3f else 1.65f
        if (d < -0.55f || d > life) return
        if (d < 0f) {
            // the rocket climbs
            val u = 1 + d / .55f; val e = 1 - (1 - u) * (1 - u)
            val y = lerp(ground, b.y, e); val y0 = lerp(ground, b.y, max(0f, e - .16f))
            val x = b.x + (1 - e) * (rnd(b.seed, 9) - .5f) * 160
            line.strokeWidth = 5f; line.color = argb(.75f * alpha * (1 - u * .5f), 0xFFFFE2A8.c()); c.drawLine(x, y0, x, y, line)
            art.put(c, art.glow(0xFFFFD48A.c()), x, y, .28f, alpha, add = true)
            return
        }
        // the flash
        if (d < .5f) art.put(c, art.glow(b.c1), b.x, b.y, b.r / 100f * (1.3f + d), alpha * .75f * exp(-7f * d), add = true)
        if (d < .22f) art.put(c, art.glow(Color.WHITE), b.x, b.y, b.r / 220f * (1 + d * 3), alpha * (1 - d / .22f), add = true)
        val drag = if (b.kind == 1) 2.2f else 3.6f
        val grav = if (b.kind == 1) 210f else 95f
        fun spread(x: Float) = (1 - exp(-drag * x))
        val fade = clamp01(1 - (d / life)).pow(if (b.kind == 1) .8f else 1.05f) * alpha
        val now = spread(d)
        val parts = if (b.kind == 1) 4 else 2
        val step = if (b.kind == 1) .085f else .055f
        for (group in 0..1) {
            val color = if (group == 0) b.c1 else b.c2
            // the trail: a few pieces, each one weaker
            for (q in parts - 1 downTo 0) {
                val d1 = max(0f, d - q * step); val d2 = max(0f, d - (q + 1) * step)
                if (d1 == 0f) continue
                val s1 = spread(d1); val s2 = spread(d2); val g1 = grav * d1 * d1; val g2 = grav * d2 * d2
                var j = 0
                for (i in 0 until b.n) {
                    if (i % 2 != group) continue
                    val sx = dirX(b, i); val sy = dirY(b, i)
                    pts[j++] = b.x + sx * s2; pts[j++] = b.y + sy * s2 + g2; pts[j++] = b.x + sx * s1; pts[j++] = b.y + sy * s1 + g1
                }
                line.strokeWidth = (if (b.kind == 1) 4.2f else 5f) * (1 - q * .2f) * (.55f + .45f * (1 - d / life))
                line.color = argb(fade * (1 - q / parts.toFloat() * .6f), mix(color, Color.WHITE, if (q == 0) .22f * (1 - d / life) else 0f))
                c.drawLines(pts, 0, j, line)
            }
            // bright heads; crackling ones blink at the end
            var h = 0
            for (i in 0 until b.n) {
                if (i % 2 != group) continue
                if ((b.kind == 4 || d > life * .55f) && rnd(i, (d * 24).toInt() + b.seed) < .45f) continue
                heads[h++] = b.x + dirX(b, i) * now; heads[h++] = b.y + dirY(b, i) * now + grav * d * d
            }
            line.strokeWidth = 8.5f * (.45f + .55f * (1 - d / life)); line.color = argb(fade, mix(color, Color.WHITE, .45f * exp(-1.6f * d) + .1f)); c.drawPoints(heads, 0, h, line)
        }
    }

    private fun len(b: Burst, i: Int) = b.r * (.82f + .18f * rnd(i, b.seed + 40)) * 1.06f
    private fun dirX(b: Burst, i: Int): Float = when (b.kind) {
        2 -> cos(i * 2 * PI / b.n + b.seed).toFloat() * b.r
        3 -> { val a = i * 2 * PI / b.n; (16 * sin(a).pow(3) / 16).toFloat() * b.r }
        else -> { val z = 1 - 2 * (i + .5f) / b.n; sqrt(1 - z * z) * cos(i * 2.39996 + b.seed).toFloat() * len(b, i) }
    }
    private fun dirY(b: Burst, i: Int): Float = when (b.kind) {
        2 -> sin(i * 2 * PI / b.n + b.seed).toFloat() * b.r * .42f + cos(i * 2 * PI / b.n + b.seed).toFloat() * b.r * .25f
        3 -> { val a = i * 2 * PI / b.n; (-(13 * cos(a) - 5 * cos(2 * a) - 2 * cos(3 * a) - cos(4 * a)) / 16).toFloat() * b.r }
        else -> (1 - 2 * (i + .5f) / b.n) * len(b, i)
    }
}

// ------------------------------------------------------------------------------------------------ confetti

/** Paper (or gold) pieces: a rain from above, and shots from any point. The same time gives the same picture. */
internal class Confetti(private val colors: IntArray, private val n: Int, private val seed: Int = 3, private val size: Float = 1f) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    fun rain(c: Canvas, t: Float, alpha: Float = 1f, speed: Float = 1f) {
        for (i in 0 until n) {
            val v = (190f + 210f * rnd(i, seed)) * speed
            val y = (rnd(i, seed + 1) * (H + 200) + v * t) % (H + 200) - 100
            val x = rnd(i, seed + 2) * W + wave(t, 2.2f + rnd(i, seed + 3), rnd(i, seed + 4)) * 46
            piece(c, i, x, y, t, alpha)
        }
    }

    /** a shot at time d after the bang; angles in degrees, 0 = right, 90 = up */
    fun shot(c: Canvas, d: Float, x: Float, y: Float, angle: Float, open: Float, power: Float, count: Int, salt: Int, life: Float = 3.2f) {
        if (d <= 0f || d > life) return
        val e = (1 - exp(-2.6f * d)) / 2.6f
        for (i in 0 until count) {
            val a = (angle + (rnd(i, salt) - .5f) * open) * PI / 180
            val v = power * (.35f + .85f * rnd(i, salt + 1))
            val px = x + (cos(a) * v * e).toFloat() + wave(d, 1.3f, rnd(i, salt + 5)) * 26 * clamp01(d)
            val py = y - (sin(a) * v * e).toFloat() + 340f * d * d * .62f / (1 + .5f * d)
            if (py > H + 60 || px < -60 || px > W + 60) continue
            piece(c, i + salt, px, py, d, clamp01((life - d) / .7f))
        }
    }

    private fun piece(c: Canvas, i: Int, x: Float, y: Float, t: Float, alpha: Float) {
        val s = (13f + 13f * rnd(i, seed + 5)) * size
        val turn = cos((t * (3f + 4f * rnd(i, seed + 6)) + rnd(i, seed + 7) * 6.28f).toDouble()).toFloat()
        val col = colors[(rnd(i, seed + 8) * colors.size).toInt().coerceAtMost(colors.size - 1)]
        // the side that turns away is darker: it looks like foil
        p.color = argb(alpha, mix(col, if (turn > 0) Color.WHITE else 0xFF000000.c(), if (turn > 0) .38f * turn * turn else .32f * -turn))
        c.save(); c.translate(x, y); c.rotate(rnd(i, seed + 9) * 360 + t * (60f - 120f * rnd(i, seed + 10))); c.scale(1f, .15f + .85f * abs(turn))
        when ((rnd(i, seed + 11) * 5).toInt()) {
            0 -> c.drawCircle(0f, 0f, s * .55f, p)
            1 -> { path.rewind(); path.moveTo(-s * .6f, s * .5f); path.lineTo(s * .6f, s * .5f); path.lineTo(0f, -s * .6f); path.close(); c.drawPath(path, p) }
            2 -> c.drawRoundRect(-s * .22f, -s, s * .22f, s, 3f, 3f, p)
            else -> c.drawRect(-s * .62f, -s * .4f, s * .62f, s * .4f, p)
        }
        c.restore()
    }
}
