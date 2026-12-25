package com.clipverse.app.feature.photofx

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import com.clipverse.app.feature.glam.FilterArt
import com.clipverse.app.feature.style.BrandCard
import com.clipverse.app.feature.style.pen
import com.clipverse.app.feature.style.solid
import com.clipverse.app.feature.wish.CX
import com.clipverse.app.feature.wish.H
import com.clipverse.app.feature.wish.Sprite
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
import com.clipverse.app.feature.wish.lerp
import com.clipverse.app.feature.wish.rnd
import com.clipverse.app.feature.wish.seg
import com.clipverse.app.feature.wish.wave
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

private const val CY = H / 2

/** slow at both ends */
private fun io(x: Float): Float { val t = clamp01(x); return if (t < .5f) 4 * t * t * t else 1 - (-2 * t + 2).pow(3) / 2 }

/** One photo, prepared: filling the picture (three sizes, so small cards are smooth and quick) and as a dark, soft background. */
private class Shot(art: WishArt, b: Bitmap) {
    val big: Sprite = art.pic(W, H, opaque = true) { c -> cover(c, b) }
    val half: Sprite = art.pic(W, H, opaque = true, detail = .5f) { c -> shrink(c, big) }
    val small: Sprite = art.pic(W, H, opaque = true, detail = .25f) { c -> shrink(c, half) }
    val back: Sprite = art.pic(W, H, opaque = true, detail = .125f) { c ->
        val t = Bitmap.createBitmap(18, 32, Bitmap.Config.ARGB_8888); Canvas(t).drawBitmap(small.bmp, null, Rect(0, 0, 18, 32), PP); val u = Bitmap.createBitmap(72, 128, Bitmap.Config.ARGB_8888); Canvas(u).drawBitmap(t, null, Rect(0, 0, 72, 128), PP)
        c.drawBitmap(u, null, RectF(-40f, -40f, W + 40f, H + 40f), PP); c.drawColor(hex(0xA8120C18)); t.recycle(); u.recycle()
    }

    private fun shrink(c: Canvas, s: Sprite) = c.drawBitmap(s.bmp, null, RectF(0f, 0f, W, H), PP)

    /** a standing photo fills the picture (the upper part is kept, faces are there); a lying one stands in front of its own soft copy */
    private fun cover(c: Canvas, b: Bitmap) {
        fun fill(k: Float, high: Float, p: Paint) { val s = max(W / b.width, H / b.height) * k; val x = (W - b.width * s) / 2; val y = (H - b.height * s) * high; c.drawBitmap(b, null, RectF(x, y, x + b.width * s, y + b.height * s), p) }
        if (b.width <= b.height * .82f) { fill(1f, .36f, PP); return }
        val t = Bitmap.createBitmap(20, 20 * b.height / b.width + 1, Bitmap.Config.ARGB_8888); Canvas(t).drawBitmap(b, null, Rect(0, 0, t.width, t.height), PP)
        val s = max(W / t.width, H / t.height) * 1.1f; c.drawBitmap(t, null, RectF(CX - t.width * s / 2, CY - t.height * s / 2, CX + t.width * s / 2, CY + t.height * s / 2), PP); c.drawColor(hex(0x55000000)); t.recycle()
        val k = min(W / b.width * (if (b.width > b.height * 1.2f) 1.22f else 1.12f), H / b.height); c.drawBitmap(b, null, RectF(CX - b.width * k / 2, CY - b.height * k / 2, CX + b.width * k / 2, CY + b.height * k / 2), PP)
    }
    private companion object { val PP = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG) }
}

/** Draws a photo effect at any moment; the preview and the finished file use the same code. */
class PhotoFxRenderer(ctx: Context, val input: PhotoFxInput, px: Int = 720) {
    val plan = PhotoFxPlan(input)
    val total: Float get() = plan.total
    private val art = WishArt(ctx, px)
    private val shots = input.photos.map { Shot(art, it.bitmap) }
    private val brand = BrandCard(art)
    private val mark = if (input.mark) brand.mark(Color.WHITE) else null
    private val over: Overlay = when (input.kind) {
        PhotoFxKind.ROSES -> RoseOverlay(art); PhotoFxKind.HEARTS -> HeartOverlay(art); PhotoFxKind.GARDEN -> GardenOverlay(art); else -> Overlay()
    }
    @Volatile private var gone = false

    private val shade = art.pic(300f, 480f, detail = .25f) { c -> c.drawRect(60f, 60f, 240f, 420f, Paint().apply { color = hex(0xB0000000); maskFilter = BlurMaskFilter(26f, BlurMaskFilter.Blur.NORMAL) }) }
    private val m = Matrix(); private val sp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val frame = pen(Color.WHITE, 10f).apply { strokeJoin = Paint.Join.MITER; strokeCap = Paint.Cap.SQUARE }
    private val white = solid()

    fun release() { gone = true; art.release() }

    private fun shot(i: Int) = shots[i.mod(shots.size)]

    /** the photo over the whole picture */
    private fun full(c: Canvas, i: Int, zoom: Float = 1f, rot: Float = 0f, x: Float = CX, y: Float = CY, alpha: Float = 1f) = art.put(c, shot(i).big, x, y, zoom, alpha, rot)
    private fun back(c: Canvas, i: Int, alpha: Float = 1f) = art.put(c, shot(i).back, CX, CY, 1f, alpha)

    /** A photo in a white frame. [s] = size (1 = the whole picture), [sx] = turned around its upright axis (1 = seen from the front). The frame goes when it fills the picture. */
    private fun card(c: Canvas, i: Int, x: Float, y: Float, s: Float, rot: Float = 0f, sx: Float = 1f, alpha: Float = 1f, line: Float = 1f, dark: Float = 1f) {
        if (s <= .004f || abs(sx) < .012f || alpha <= .01f) return
        val r = max(W * s, H * s) * .62f; if (x < -r || x > W + r || y < -r || y > H + r) return
        val q = shot(i); val b = if (s * art.k * abs(sx).coerceAtLeast(.6f) > .52f * art.k) q.big else if (s > .25f) q.half else q.small
        if (s < .97f && dark > .02f) art.put(c, shade, x + 10f * s, y + 22f * s, s * H / 360f, .62f * dark * alpha * (1 - seg(s, .8f, .97f)), rot, sx * (W / H) * 2f)
        c.save(); c.translate(x, y); c.rotate(rot); c.scale(sx * s, s)
        m.setScale(1f / b.dens, 1f / b.dens); m.postTranslate(-CX, -CY); sp.alpha = (alpha * 255).toInt(); c.drawBitmap(b.bmp, m, sp)
        val w = 9f * line * (.55f + .45f * s)
        if (w > .2f) { frame.alpha = (alpha * 255).toInt(); frame.strokeWidth = w / s; val h = w / s / 2; c.drawRect(-CX + h, -CY + h, CX - h, CY - h, frame) }
        c.restore()
    }

    fun draw(c: Canvas, time: Float, w: Float = c.width.toFloat(), h: Float = c.height.toFloat()) {
        if (gone) return
        val t = time.coerceIn(0f, total - .001f)
        c.save(); c.scale(w / W, h / H); c.clipRect(0f, 0f, W, H)
        val s = plan.steps[plan.at(min(t, plan.end - .001f))]; val b = ((min(t, plan.end - .001f) - s.at) / BEAT)
        move(c, s, b)
        over.draw(c, t, t / BEAT)
        mark?.let { art.put(c, it, CX, 1846f, 1f, .85f) }
        if (t > plan.end) brand.end(c, t - plan.end)
        c.restore()
    }

    /** a short flash of light, [b] = beats since it began */
    private fun flash(c: Canvas, b: Float, strong: Float = .55f) { if (b in 0f..1f) { white.color = argb(strong * exp(-7f * b), Color.WHITE); c.drawRect(0f, 0f, W, H, white) } }

    private fun move(c: Canvas, s: PhotoFxPlan.Step, b: Float) {
        val i = s.from; val j = s.to; val side = if (s.n % 2 == 0) 1f else -1f; val end = s.move.beats
        when (s.move) {
            // pictures fall on a pile, then they turn into each other and open
            Move.PILE -> {
                back(c, j); val out = io(b / .9f)
                if (b < 1f) { if (out < .01f) full(c, i) else card(c, i, CX - side * 260f * out, CY - 2300f * out * out, 1f - .30f * out, -side * 14f * out) }
                val n = 6; val fold = io((b - 2.7f) / 1.5f); val open = io((b - 4.1f) / .85f)
                for (k in 0 until n) {
                    val p = clamp01((b - .45f - k * .30f) / .85f); if (p <= 0f) continue
                    val q = backOut(p, 1.1f); val x0 = CX + (rnd(k, 5 + s.n) - .5f) * 520f; val y0 = CY + (rnd(k, 6 + s.n) - .5f) * 720f + 40f; val r0 = (if (k % 2 == 0) 1 else -1) * (16f + 58f * rnd(k, 7 + s.n)) * side
                    val nest = .97f - .085f * k; val size = lerp(lerp(.62f, nest, fold), 1f, open)
                    val turn = r0 * (1 - fold) + side * (k * 9f) * sin(fold * PI.toFloat()) * (1 - open)
                    val x = lerp(CX + (x0 - CX) * 2.1f, x0, q); val y = lerp(-1500f, y0, q)
                    card(c, if (k == n - 1) j else i + 1 + k, lerp(x, CX, fold), lerp(y, CY, fold), size, turn + (1 - q) * 70f * side, line = 1f - (if (k == n - 1) open else 0f))
                }
            }
            // frames in frames turn until they lie straight, then the inner one opens
            Move.NEST -> {
                full(c, i, 1f + .05f * io(b / 2f)); val n = 6; val open = io((b - 1.75f) / 1.05f)
                for (k in 0 until n) {
                    val p = io((b - .08f * k) / 1.55f); if (p <= 0f) continue
                    val size = lerp(lerp(.10f, .955f - .095f * k, p), 1f, open); card(c, if (k == n - 1) j else if (k % 2 == 0) j else i, CX, CY, size, side * (1 - p) * (95f + 14f * k), line = 1f - open)
                }
            }
            // four pictures go apart, the middle one spins away, the new one comes out of the dark
            Move.SPLIT -> {
                back(c, j); val a = io(b / .9f); val away = io((b - 1.15f) / 1.15f); val spin = easeIn(clamp01((b - 1.05f) / 1.25f)); val come = clamp01((b - 2.15f) / 1.35f)
                if (b < 1.25f && a < 1f) full(c, i)
                for (k in 0 until 4) { val dx = if (k % 2 == 0) -1f else 1f; val dy = if (k < 2) -1f else 1f; val d = lerp(1.6f, .5f, a) + 1.15f * away; card(c, if (k % 3 == 0) i else i + 1, CX + dx * W * .5f * d, CY + dy * H * .5f * d, .5f, dx * dy * 10f * away) }
                card(c, i, CX, CY, lerp(1f, .52f, a) * (1 - spin), side * (10f * a + 560f * spin), line = a)
                if (come > 0f) { val q = easeOut(come); card(c, j, CX, CY, q, -side * 260f * (1 - q), line = 1 - seg(come, .7f, 1f)) }
            }
            // one picture goes to the side, the next one comes from behind it
            Move.DOOR -> {
                back(c, i, 1f); if (b > 1f) back(c, j, seg(b, 1f, 1.6f)); val p = io(b / 1.9f); val open = io((b - 1.45f) / 1.4f)
                val nx = CX - side * 520f * sin(p * PI.toFloat()) * (1 - .35f * p); val next = lerp(.50f, .86f, p)
                val ox = CX + side * 1120f * p * p; val old = 1f - .24f * io(b / .9f) - .10f * p
                if (b < 2.4f) { if (p < .42f) { card(c, j, nx, CY, next, side * 3f); card(c, i, ox, CY, old, side * 5f * p, 1f - .22f * p, line = seg(b, 0f, .3f)) } else { card(c, i, ox, CY, old, side * 5f * p, 1f - .22f * p); card(c, j, nx, CY, lerp(next, 1f, open), side * 3f * (1 - open), line = 1 - open) } }
                else card(c, j, lerp(nx, CX, open), CY, lerp(next, 1f, open), side * 3f * (1 - open), line = 1 - open)
            }
            // the picture turns around like a card, the new photo is on its back
            Move.FLIP -> {
                back(c, i); if (b > .9f) back(c, j, seg(b, .9f, 1.5f)); val a = io(b / .8f); val p = io((b - .45f) / 1.55f); val open = io((b - 1.95f) / 1.0f)
                for (k in 3 downTo 0) {
                    val q = io((b - .45f - k * .13f) / 1.55f); val z = cos(q * PI.toFloat()); val size = (lerp(1f, .74f, a) + k * .055f * a) * lerp(1f, 1f / .74f, open)
                    if (k > 0 && (a < .5f || open > .6f)) continue
                    if (k > 0) { val f = 9f; frame.alpha = (150 * (1 - k * .22f) * (1 - open)).toInt(); frame.strokeWidth = f; c.save(); c.translate(CX, CY); c.scale(max(.02f, abs(z)), 1f); c.drawRect(-CX * size, -CY * size, CX * size, CY * size, frame); c.restore() }
                    else card(c, if (p < .5f) i else j, CX, CY, min(size, 1f), 0f, max(.02f, abs(z)), line = min(1f, a * 3) * (1 - open))
                }
            }
            // the new photo is there at once, close and turned, and unwinds
            Move.WHIP -> { val p = easeOut(clamp01(b / 1.7f)); full(c, j, lerp(2.7f, 1f, p) + .035f * seg(b, 1.6f, end), side * 104f * (1 - p), CX + side * 260f * (1 - p)); flash(c, b, .8f) }
            // small pictures go around the middle one
            Move.RING -> {
                back(c, i); if (b > 1.6f) back(c, j, seg(b, 1.6f, 2.4f)); val a = io(b / 1f); val close = io((b - 3.35f) / .8f); val open = io((b - 3.75f) / 1.15f); val n = 6
                val far = io((b - .35f) / 1.1f) * (1 - close); val mid = if (b < 2.2f) i else j; val beat = exp(-5f * (b - floor(b)))
                fun small(front: Boolean) { for (k in 0 until n) { val w = 2 * PI * (k / n.toDouble() + side * b * .085 + .04); val sn = sin(w).toFloat(); if ((sn > 0) != front) continue; val z = 1f + .16f * sn; if (far > .02f) card(c, i + 1 + k, CX + cos(w).toFloat() * 345f * far, CY + sn * 610f * far, .285f * z, side * 6f * cos(w).toFloat()) } }
                small(false)
                val turn = 1f - 2f * io((b - 1.9f) / .6f); card(c, mid, CX, CY, lerp(lerp(1f, .47f, a) * (1 + .035f * beat * (1 - open)), 1f, open), 0f, if (b in 1.9f..2.5f) max(.03f, abs(turn)) else 1f, line = min(1f, a * 3) * (1 - open))
                if (close < .98f) small(true)
            }
            // the new photo comes in strips from above and below
            Move.STRIPS -> {
                full(c, i, 1f + .04f * b); val n = 6
                for (k in 0 until n) {
                    val p = easeOut(clamp01((b - .17f * (if (side > 0) k else n - 1 - k)) / .95f)); if (p <= 0f) continue; val x = W * k / n; val dy = (if (k % 2 == 0) -1f else 1f) * (1 - p) * (H + 60f)
                    c.save(); c.clipRect(x, 0f, x + W / n + .6f, H); full(c, j, 1f + .03f * seg(b, 1f, end), 0f, CX, CY + dy)
                    val a = 1 - seg(b, 1.35f, 1.9f); if (a > 0f) { white.color = argb(a, Color.WHITE); c.drawRect(x, dy, x + 5f, H + dy, white); c.drawRect(x + W / n - 5f, dy, x + W / n, H + dy, white); c.drawRect(x, dy, x + W / n, dy + 9f, white); c.drawRect(x, H + dy - 9f, x + W / n, H + dy, white) }
                    c.restore()
                }
            }
            // a wall of pictures: away from one, over the wall, into the next one
            Move.GRID -> {
                val far = 3.05f; val go = io((b - 1.05f) / 2.1f); val z = 1f / lerp(1f, far, io(b / 1.5f) * (1 - io((b - 2.75f) / 1.9f))); val tx = side * go; val ty = go
                c.drawColor(hex(0xFF15101C)); c.save(); c.translate(CX, CY); c.rotate(-side * 7f * sin(clamp01(b / 4.65f) * PI.toFloat())); c.scale(z, z); c.translate(-tx * (W + 46f), -ty * (H + 46f))
                for (y in -2..3) for (x in -3..3) {
                    val px = (x - tx) * (W + 46f) * z; val py = (y - ty) * (H + 46f) * z; if (abs(px) > W * (.62f + .75f * z) || abs(py) > H * (.62f + .75f * z)) continue
                    val here = x == 0 && y == 0; val there = x == side.toInt() && y == 1; val q = shot(if (here) i else if (there) j else i + x * 3 + y * 5 + 40); val b0 = if (z > .52f) q.big else if (z > .25f) q.half else q.small
                    m.setScale(1f / b0.dens, 1f / b0.dens); m.postTranslate(x * (W + 46f) - CX, y * (H + 46f) - CY); sp.alpha = 255; c.drawBitmap(b0.bmp, m, sp)
                    frame.alpha = 255; frame.strokeWidth = 9f / z.coerceAtLeast(.4f); c.drawRect(x * (W + 46f) - CX, y * (H + 46f) - CY, x * (W + 46f) + CX, y * (H + 46f) + CY, frame)
                }
                c.restore(); val e = seg(b, 4.55f, 4.9f); if (e > 0f) full(c, j, 1f, alpha = e)
            }
            // a staircase of pictures opens and closes
            Move.FAN -> {
                full(c, i, 1f + .05f * io(b / 3f)); if (b > 1.2f) full(c, j, 1f + .10f * (1 - io((b - 1.2f) / 3f)), alpha = seg(b, 1.2f, 2f)); val n = 7; val come = io(b / .9f); val wide = sin(io((b - .3f) / 3.3f) * PI.toFloat()); val open = io((b - 3.7f) / 1.15f)
                for (k in 0 until n) { val o = k - (n - 1) / 2f; val last = k == n - 1; if (open > .5f && !last) continue
                    card(c, if (last) j else i + k, lerp(CX + side * o * 118f * wide, CX, open), lerp(CY + o * 128f * wide + (1 - come) * H, CY, open), lerp(.40f, 1f, if (last) open else 0f), side * o * 2.2f * wide, alpha = if (last) 1f else 1 - open * 2, line = 1 - open, dark = if (k == 0) 1f else wide) }
            }
            // pictures leave the middle to all four sides
            Move.CROSS -> {
                full(c, i, 1.05f - .05f * io(b / 2f)); if (b > 1.5f) full(c, j, 1.04f, alpha = seg(b, 1.5f, 2.3f)); val come = backOut(clamp01(b / .8f), 1.2f); val p = io((b - .75f) / 1.2f); val off = io((b - 2.6f) / 1.1f); val open = io((b - 3.7f) / 1.15f)
                for (k in 0 until 4) { val dx = floatArrayOf(-1f, 1f, 0f, 0f)[k]; val dy = floatArrayOf(0f, 0f, -1f, 1f)[k]; val d = p + 1.5f * off; card(c, i + k + 1, CX + dx * 372f * d, CY + dy * 640f * d, .33f * come, dx * 4f * p + dy * 3f * p) }
                card(c, j, CX, CY, lerp(.40f * come * (1 + .04f * exp(-5f * (b - floor(b))) * (1 - open)), 1f, open), 0f, line = 1 - open)
            }
            Move.STILL -> { if (i != j && b < 1f) { full(c, i); full(c, j, 1.08f - .08f * easeOut(clamp01(b / 1.4f)), alpha = seg(b, 0f, .6f)) } else full(c, j, 1f + .05f * b / end) }
        }
    }
}

/** What lies over the photos the whole time. [b] = time in beats. */
private open class Overlay { open fun draw(c: Canvas, t: Float, b: Float) {} }

private fun WishArt.stored(id: String, w: Float): Sprite { val b = FilterArt.bitmap(ctx, id); return pic(w, w * b.height / b.width) { c -> c.drawBitmap(b, null, RectF(0f, 0f, w, w * b.height / b.width), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)) }.also { b.recycle() } }

/** petals that sail down and turn */
private class Petals(private val art: WishArt, ids: List<String>, private val n: Int) {
    private val p = ids.map { art.stored(it, 120f) }
    fun draw(c: Canvas, t: Float, alpha: Float = 1f) {
        for (i in 0 until n) {
            val far = .45f + .75f * rnd(i, 1); val y = (rnd(i, 2) * (H + 260f) + t * (150f + 170f * far)) % (H + 260f) - 130f; val x = rnd(i, 3) * W + 90f * far * wave(t, 2.6f + 1.8f * rnd(i, 4), rnd(i, 5))
            art.put(c, p[i % p.size], x, y, .42f + .62f * far * .8f, alpha * (.75f + .25f * far), 360f * rnd(i, 6) + t * 42f * (rnd(i, 7) - .5f), .35f + .65f * abs(wave(t, 2.2f + rnd(i, 8), rnd(i, 9))))
        }
    }
}

/** Glowing hearts that grow out of the middle, two roses that travel to the corners and back, petals. */
private class RoseOverlay(private val art: WishArt) : Overlay() {
    private val heart = art.pic(900f, 860f, detail = .6f) { c ->
        val h = heartPath(450f, 440f, 330f); // strong at the edge, clear inside: the face must be seen through it
        val glow = pen(argb(.72f, hex(0xFFE0185A)), 74f).apply { maskFilter = BlurMaskFilter(40f, BlurMaskFilter.Blur.NORMAL) }
        c.save(); c.clipPath(h); c.drawPath(h, glow); c.drawPath(h, pen(argb(.80f, hex(0xFFE8205F)), 26f).apply { maskFilter = BlurMaskFilter(11f, BlurMaskFilter.Blur.NORMAL) }); c.restore()
        c.drawPath(h, pen(hex(0xFFF23A76), 9f)); c.drawPath(h, pen(argb(.55f, Color.WHITE), 2.5f))
    }
    private val rose = art.stored("fl_rose", 372f); private val petals = Petals(art, listOf("fl_petalred", "fl_petalred2"), 14)
    private val edge = art.pic(W, H, detail = .1f) { c -> c.drawRect(0f, 0f, W, H, Paint().apply { shader = RadialGradient(CX, CY, 1150f, intArrayOf(0, 0, hex(0x66C0104A)), floatArrayOf(0f, .62f, 1f), Shader.TileMode.CLAMP) }) }
    override fun draw(c: Canvas, t: Float, b: Float) {
        art.put(c, edge, CX, CY)
        val every = 2f; val life = 2.9f; var k = floor(b / every).toInt()
        while (k >= 0 && b - k * every < life) { val u = (b - k * every) / life; art.put(c, heart, CX, CY + 30f, .12f + 3.9f * u.pow(1.12f), (seg(u, 0f, .10f) * (1 - seg(u, .66f, .95f)))); k-- }
        petals.draw(c, t, .95f)
        // from the middle to two corners and back, the next time to the other two
        val r = (.5f - .5f * cos(b * PI.toFloat() / 4f)).pow(.6f); val up = 55f - 7f * wave(b, 16f); val a = (if ((b / 8f).toInt() % 2 == 0) up else 180f - up) * PI.toFloat() / 180f
        for (s in floatArrayOf(-1f, 1f)) art.put(c, rose, CX + s * cos(a) * 530f * r, CY - s * (100f * (1 - r) + sin(a) * 830f * r), .86f + .10f * wave(b, 4f, .25f * s), 1f, s * (14f + 18f * wave(b, 8f)))
    }
}

/** Hearts drawn with a brush: a white and a red line, one after the other. */
private class HeartOverlay(private val art: WishArt) : Overlay() {
    private val heart = art.pic(900f, 860f) { c ->
        val h = heartPath(450f, 440f, 330f); c.drawPath(h, pen(argb(.92f, Color.WHITE), 40f)); c.drawPath(h, pen(argb(.90f, hex(0xFFD23A4E)), 24f)); c.drawPath(h, pen(argb(.55f, hex(0xFFFF9AA8)), 6f))
        // a few dry strokes, like a real brush
        val inner = heartPath(450f, 440f, 300f); c.drawPath(inner, pen(argb(.75f, Color.WHITE), 7f)); c.drawPath(heartPath(450f, 440f, 288f), pen(argb(.55f, hex(0xFFD23A4E)), 5f))
    }
    private val mini = art.stored("fl_heart", 120f); private val pink = art.stored("fl_heartpink", 120f)
    override fun draw(c: Canvas, t: Float, b: Float) {
        val every = 2f; val life = 3.2f; var k = floor(b / every).toInt()
        while (k >= 0 && b - k * every < life) { val u = (b - k * every) / life; art.put(c, heart, CX, CY, .08f + 3.0f * u.pow(1.25f), .88f * seg(u, 0f, .08f) * (1 - seg(u, .74f, 1f)), 3f * wave(b, 6f)); k-- }
        for (i in 0 until 12) { val far = .5f + .6f * rnd(i, 11); val y = H + 90f - (rnd(i, 12) * (H + 200f) + t * (170f + 120f * far)) % (H + 200f); art.put(c, if (i % 3 == 0) mini else pink, rnd(i, 13) * W + 40f * wave(t, 2.4f + rnd(i, 14), rnd(i, 15)), y, .30f + .40f * far, .92f, 14f * wave(t, 2f + rnd(i, 16), rnd(i, 17))) }
    }
}

/** Flowers bloom in two corners, light and petals in the air. */
private class GardenOverlay(private val art: WishArt) : Overlay() {
    private class F(val s: Sprite, val x: Float, val y: Float, val size: Float, val rot: Float, val at: Float)
    private val all: List<F>
    private val petals = Petals(art, listOf("fl_petalpink"), 9)
    private val light = art.bokeh(hex(0xFFFFE9C4))
    private val veil = art.pic(W, H, detail = .1f) { c -> c.drawRect(0f, 0f, W, H, Paint().apply { shader = LinearGradient(0f, H, 760f, 900f, intArrayOf(hex(0x99FFF1E6), 0x00FFF1E6), null, Shader.TileMode.CLAMP) }); c.drawRect(0f, 0f, W, H, Paint().apply { shader = LinearGradient(W, 0f, 380f, 860f, intArrayOf(hex(0x88FFF1E6), 0x00FFF1E6), null, Shader.TileMode.CLAMP) }) }
    init {
        val f = listOf("fl_frangipani", "fl_lily", "fl_cosmos", "fl_daisy", "fl_rosepink", "fl_jasmine").associateWith { art.stored(it, 420f) }
        fun g(id: String, x: Float, y: Float, size: Float, rot: Float, at: Float) = F(f.getValue("fl_$id"), x, y, size, rot, at)
        all = listOf(
            // lower left
            g("jasmine", 330f, 1840f, .70f, 20f, 1.4f), g("daisy", 40f, 1470f, .52f, -12f, 1.7f), g("lily", 250f, 1640f, .86f, 24f, .9f), g("rosepink", 60f, 1690f, .92f, -14f, .3f), g("frangipani", 470f, 1880f, .62f, 40f, 1.9f), g("cosmos", 150f, 1860f, .74f, 8f, 1.1f),
            // upper right
            g("cosmos", 780f, 60f, .58f, 30f, 1.6f), g("frangipani", 1020f, 330f, .74f, 12f, .8f), g("daisy", 890f, 210f, .50f, 0f, 1.3f), g("rosepink", 1010f, 90f, .84f, 150f, .4f), g("jasmine", 1050f, 520f, .50f, 70f, 2f)
        )
    }
    override fun draw(c: Canvas, t: Float, b: Float) {
        art.put(c, veil, CX, CY, 1f, seg(b, 0f, 1.5f))
        for (i in 0 until 9) art.put(c, light, rnd(i, 21) * W + 50f * wave(t, 6f, rnd(i, 22)), rnd(i, 23) * H - 40f * wave(t, 7f, rnd(i, 24)), .7f + 1.1f * rnd(i, 25), .05f + .11f * (.5f + .5f * wave(t, 3f + 2 * rnd(i, 26), rnd(i, 27))), add = true)
        petals.draw(c, t, .9f)
        for ((i, f) in all.withIndex()) {
            val p = clamp01((b - f.at) / 1.3f); if (p <= 0f) continue; val q = backOut(p, 1.6f); val bow = exp(-4f * (b / 4f - floor(b / 4f)) * 4f)
            art.put(c, f.s, f.x + 7f * wave(t, 3.4f, i * .17f), f.y + 6f * wave(t, 2.9f, i * .23f), f.size * q * (1 + .035f * bow), min(1f, p * 4), f.rot + 5f * wave(t, 4.2f, i * .13f) - 60f * (1 - easeOut(p)))
        }
    }
}
