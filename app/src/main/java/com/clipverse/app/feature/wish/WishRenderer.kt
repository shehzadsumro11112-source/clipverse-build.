package com.clipverse.app.feature.wish

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import com.clipverse.app.R
import com.clipverse.app.feature.wish.WishTime.BEAT
import com.clipverse.app.feature.wish.WishTime.beat
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/** How a text comes in. */
internal enum class In { SLAM, WRITE, POP, RISE, FLICKER, DROP, JUMP, FADE }

/** What a design decides: letters, colours, background, small animations. The order of events is the same for all. */
internal abstract class WishScene(val art: WishArt, val input: WishInput) {
    abstract val titleLook: TextLook
    abstract val nameLook: TextLook
    abstract val textLook: TextLook
    open val fromLook: TextLook get() = textLook
    /** the big year of the New Year designs; null = no year */
    open val yearLook: TextLook? = null
    open val titleSize = 128f
    open val titleLines = 1
    open val titleWidth = 930f
    open val yearSize = 340f
    open val nameSize = 215f
    open val nameWidth = 900f
    /** weaker on bright designs, where white light would hide the letters */
    open val shineAlpha = 1f
    /** colour of the small "ClipVerse"; dark on bright designs */
    open val markColor: Int = Color.WHITE
    open val textSize = 60f
    open val fromSize = 50f
    /** the part of the picture where the texts stand */
    open val top = 230f
    open val bottom = 1600f
    open val titleIn = In.WRITE
    open val yearIn = In.SLAM
    open val nameIn = In.WRITE
    open val textIn = In.RISE
    open val yearFirst = false
    open val accent: Int = 0xFFFFD98A.toInt()
    /** colour of the short flash after the cover */
    open val flash: Int = Color.WHITE
    /** how dark the picture gets behind the end card */
    open val endDim = .62f
    /** black for dark designs; ClipVerse purple on bright ones, where black would look grey */
    open val endColor: Int = 0xFF07040F.toInt()

    val hasPhoto get() = input.photo != null
    open val photoSize = 470f
    open val photoTilt = 0f
    /** free space around the name for its ribbon or frame */
    open val namePad = 0f
    open val photoIn = In.POP

    /** where the texts ended up (title, year, photo, name, message, from); filled before the first frame */
    class Spot(val s: Sprite, val x: Float, val y: Float, val scale: Float, val at: Float)
    val spots = HashMap<String, Spot>()
    /** after the texts have their places */
    open fun placed() {}

    /** heavy pictures, once */
    abstract fun build()
    /** everything behind the texts */
    abstract fun back(c: Canvas, t: Float)
    /** beats 1 to 4, before the title */
    open fun intro(c: Canvas, t: Float) {}
    /** things in front of the texts */
    open fun front(c: Canvas, t: Float) {}
    /** true = the design shows a "photo" also when there is none (a polaroid with a drawing) */
    open val alwaysPhoto = false
    /** the friend's photo in its frame */
    open fun photo(p: Bitmap?): Sprite = roundPhoto(p!!, photoSize, 14f, intArrayOf(0xFFFFF3C4.toInt(), 0xFFD9A03A.toInt(), 0xFFFFE9A6.toInt()), 0x99000000.toInt())
    /** a card behind message and sender; out goes to 1 when the texts leave */
    open fun underText(c: Canvas, t: Float, out: Float) {}
    /** what the design draws around the name (ribbon, neon frame ...), under the letters */
    open fun underName(c: Canvas, x: Float, y: Float, w: Float, h: Float, p: Float, t: Float) {}

    protected fun roundPhoto(p: Bitmap, d: Float, ring: Float, colors: IntArray, shadow: Int): Sprite {
        val pad = 60f
        val s = art.pic(d + 2 * pad, d + 2 * pad) { c ->
            val m = d / 2 + pad
            art.radial(c, m, m + 14, d / 2 + 46, shadow, shadow and 0xFFFFFF)
            c.drawCircle(m, m, d / 2, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(pad, pad, pad + d, pad + d, colors, null, Shader.TileMode.CLAMP) })
            c.drawCircle(m, m, d / 2 - ring, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = fill(p, RectF(pad + ring, pad + ring, pad + d - ring, pad + d - ring)) })
        }
        return Sprite(s.bmp, d, d, s.dens)
    }

    /** the photo as "paint" that fills a rectangle */
    protected fun fill(p: Bitmap, r: RectF): Shader = BitmapShader(p, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        val s = max(r.width() / p.width, r.height() / p.height)
        setLocalMatrix(Matrix().apply { setScale(s, s); postTranslate(r.centerX() - p.width * s / 2, r.centerY() - p.height * s / 2) })
    }

    /** 1 at every beat of the music, then quickly down */
    protected fun pulse(t: Float, sharp: Float = 5f): Float { val b = t / BEAT; return exp(-sharp * (b - kotlin.math.floor(b))) }

    // ---- 3, 2, 1

    private var digits: List<Sprite> = emptyList()
    protected open val countLook: TextLook? get() = yearLook
    protected fun buildCount(size: Float) { countLook?.let { l -> digits = listOf("3", "2", "1").map { art.text(it, l, size, 900f) } } }

    protected fun countdown(c: Canvas, t: Float, x: Float = CX, y: Float = 860f, ring: Int = accent) {
        for (i in 0..2) {
            val d = t - beat(1f + i)
            if (d < 0f || d >= BEAT) continue
            val u = d / BEAT
            val s = digits.getOrNull(i) ?: return
            val scale = lerp(1.75f, 1f, easeOut(clamp01(d / .16f))) * (1 - .12f * smooth(clamp01((u - .6f) / .4f)))
            art.put(c, s, x, y, scale, clamp01(d / .08f) * (1 - smooth(clamp01((u - .72f) / .28f))))
            ringPaint.color = argb(.9f * (1 - u * u), ring); ringPaint.strokeWidth = 12f * (1 - u) + 2f
            c.drawCircle(x, y, 300f + 260f * easeOut(u), ringPaint)
            ringPaint.color = argb(.35f * (1 - u), ring); ringPaint.strokeWidth = 5f
            c.drawCircle(x, y, 270f, ringPaint)
            ringPaint.color = argb(.95f, ring); ringPaint.strokeWidth = 9f
            c.drawArc(x - 270f, y - 270f, x + 270f, y + 270f, -90f, 360f * u, false, ringPaint)
        }
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
}

/** Draws one wish video. Every picture depends only on the time, so the preview and the finished video are the same. */
class WishRenderer(ctx: Context, val input: WishInput, px: Int = 720, private val withEnd: Boolean = true) {
    private val art = WishArt(ctx, px)
    private val scene: WishScene = wishScene(art, input)

    private class Block(val id: String, val s: Sprite, val at: Float, val how: In, val pieces: List<Pair<Float, Sprite>>? = null, val rtl: Boolean = false, val name: Boolean = false, val shine: Float = 0f) {
        var x = CX; var y = 0f; var scale = 1f; var tilt = 0f
    }

    private val blocks = ArrayList<Block>()
    private val plain = Paint(Paint.ANTI_ALIAS_FLAG)

    private val brand = art.asset(R.drawable.cv_logo)
    private val mark: Sprite?
    private val card: EndCard?

    private class EndCard(val logo: Sprite?, val invite: Sprite, val pill: Sprite, val link: Sprite)

    init {
        scene.build()
        layOut()
        mark = if (!input.mark) null else {
            val txt = art.text("ClipVerse", TextLook("wish_text", scene.markColor, shadow = if (scene.markColor == Color.WHITE) 0xAA000000.toInt() else 0xAAFFFFFF.toInt(), shadowR = .12f), 34f, 400f)
            art.pic(txt.w + 100f, 70f) { c ->
                brand?.let { c.drawRoundRect(12f, 12f, 58f, 58f, 13f, 13f, brandPaint(it, 12f, 46f)) }
                art.put(c, txt, 70f + txt.w / 2, 36f)
            }
        }
        card = if (withEnd) endCard() else null
    }

    private fun brandPaint(b: Bitmap, at: Float, size: Float) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(size / b.width, size / b.height); postTranslate(at, at) }) }
    }

    /** the last 1.5 seconds: this is what brings the next person */
    private fun endCard(): EndCard {
        val logo = brand?.let { b ->
            art.pic(380f, 380f) { c ->
                art.radial(c, 190f, 190f, 190f, 0x88D13FC8.toInt(), 0x00D13FC8)
                c.drawRoundRect(40f, 40f, 340f, 340f, 66f, 66f, brandPaint(b, 40f, 300f))
                c.drawRoundRect(40f, 40f, 340f, 340f, 66f, 66f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f; color = 0x55FFFFFF })
            }
        }
        val white = TextLook("wish_bold", Color.WHITE, shadow = 0x99000000.toInt(), shadowR = .10f, shadowDy = .04f, line = 1.18f)
        val invite = art.text(input.lang.invite, white, 88f, 900f, 3)
        val inPill = art.text(input.lang.free, TextLook("wish_bold", Color.WHITE), 50f, 640f)
        val w = inPill.w + 190f
        val pill = art.pic(w, 128f) { c ->
            c.drawRoundRect(8f, 8f, w - 8f, 120f, 56f, 56f, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, 0f, w, 0f, 0xFFD13FC8.toInt(), 0xFF8B3DF0.toInt(), Shader.TileMode.CLAMP) })
            val tri = android.graphics.Path().apply { moveTo(58f, 40f); lineTo(58f, 88f); lineTo(98f, 64f); close() }
            c.drawPath(tri, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL_AND_STROKE; strokeWidth = 8f; strokeJoin = Paint.Join.ROUND })
            art.put(c, inPill, 126f + inPill.w / 2, 64f)
        }
        val link = art.text("v.clipverse.click/w", TextLook("wish_text", 0xFFEDE6FF.toInt(), shadow = 0x88000000.toInt(), shadowR = .1f), 46f, 800f)
        return EndCard(logo, invite, pill, link)
    }

    private fun layOut() {
        val s = scene
        val rtl = input.lang.rtl
        val withPhoto = s.hasPhoto
        val small = withPhoto || s.alwaysPhoto
        val rows = ArrayList<Pair<Block, Float>>()          // block and the free space above it
        fun tall(b: Block) = b.s.h + (if (b.name) 2 * s.namePad else 0f)
        val hit = beat(4f)
        val title = if (s.titleIn == In.JUMP) art.pieces(input.title, s.titleLook, s.titleSize, s.titleWidth) else null
        val titleBlock = Block("title", art.text(input.title, s.titleLook, s.titleSize, s.titleWidth, if (title != null) 1 else s.titleLines), hit, s.titleIn, title, rtl, shine = 2.5f)
        val year = if (input.design.occasion == WishOccasion.NEW_YEAR) s.yearLook?.let { Block("year", art.text(input.year.toString(), it, s.yearSize * (if (small) .72f else 1f), 940f), if (s.yearFirst) hit else beat(5f), s.yearIn, shine = .9f) } else null
        if (year != null && s.yearFirst) { rows.add(year to 0f); rows.add(titleBlock to 34f) } else { rows.add(titleBlock to 0f); year?.let { rows.add(it to 40f) } }
        if (withPhoto || s.alwaysPhoto) rows.add(Block("photo", s.photo(input.photo), beat(6f), s.photoIn) to 54f)
        if (input.to.isNotBlank()) {
            val size = s.nameSize * (if (small) .78f else 1f)
            val pc = if (s.nameIn == In.JUMP) art.pieces(input.to, s.nameLook, size, s.nameWidth) else null
            rows.add(Block("name", art.text(input.to, s.nameLook, size, s.nameWidth, if (pc != null) 1 else 2, 1.5f), beat(if (small) 7f else 6.5f), s.nameIn, pc, art.isRtl(input.to), name = true, shine = .9f) to (if (small) 56f else 84f))
        }
        if (input.message.isNotBlank()) rows.add(Block("message", art.text(input.message, s.textLook, s.textSize, 860f, 4), beat(9f), s.textIn, null, art.isRtl(input.message)) to 64f)
        if (input.from.isNotBlank()) rows.add(Block("from", art.text(input.lang.from(input.from), s.fromLook, s.fromSize, 800f), beat(11f), In.FADE, null, rtl) to 52f)

        val room = s.bottom - s.top
        val need = rows.sumOf { (tall(it.first) + it.second).toDouble() }.toFloat()
        val f = min(1f, room / need)
        // some air is good, but the texts stay together
        val extra = if (rows.size > 1) min(26f, max(0f, room - need) / (rows.size + 1)) else 0f
        var y = s.top + (room - need * f - extra * (rows.size - 1)) / 2
        rows.forEachIndexed { i, (b, gap) ->
            y += gap * f + (if (i > 0) extra else 0f)
            b.scale = f; b.y = y + tall(b) * f / 2
            y += tall(b) * f
            if (b.id == "photo") b.tilt = s.photoTilt
            blocks.add(b)
            s.spots[b.id] = WishScene.Spot(b.s, b.x, b.y, f, b.at)
        }
        s.placed()
    }

    @Volatile private var gone = false
    /** Not needed any more: frees its pictures (about 20 MB). Drawing afterwards does nothing. */
    fun release() { gone = true; art.release() }

    /** Draws the picture of this moment into w x h, starting at the upper left corner. */
    fun draw(c: Canvas, time: Float, w: Float = c.width.toFloat(), h: Float = c.height.toFloat()) {
        if (gone) return
        val t = time.coerceIn(0f, WishTime.TOTAL)
        c.save()
        c.scale(w / W, h / H)
        c.clipRect(0f, 0f, W, H)
        val cover = BEAT
        when {
            t < cover -> story(c, WishTime.POSTER + t)
            t < WishTime.END + .05f -> story(c, t)
            else -> scene.back(c, t)
        }
        // from the cover to the beginning: a short flash on the beat
        val fl = if (t < cover) easeIn(seg(t, cover - .12f, cover)) else 1 - easeOut(seg(t, cover, cover + .28f))
        if (fl > .01f && t < 1.2f) { plain.color = argb(fl * .92f, scene.flash); c.drawRect(0f, 0f, W, H, plain) }
        if (t >= WishTime.END - .1f) end(c, t)
        c.restore()
    }

    private fun story(c: Canvas, t: Float) {
        scene.back(c, t)
        if (t < beat(4.2f)) scene.intro(c, t)
        val out = smooth(seg(t, WishTime.END - .22f, WishTime.END + .04f))
        scene.underText(c, t, out)
        for (b in blocks) block(c, b, t, out)
        scene.front(c, t)
        mark?.let { art.put(c, it, CX, 1812f, 1f, .82f * (1 - out)) }
    }

    private fun block(c: Canvas, b: Block, t: Float, out: Float) {
        val d = t - b.at
        if (d < 0f || out >= 1f) return
        val idle = 1f + .008f * wave(t, 3.2f, b.y / H)
        val s = b.scale * idle * (1 - .08f * out)
        val a = 1 - out
        if (b.name) scene.underName(c, b.x, b.y, b.s.w * b.scale, b.s.h * b.scale, clamp01(d / .45f) * a, t)
        when (b.how) {
            In.SLAM -> {
                val p = clamp01(d / .22f)
                val shake = if (d in .2f..0.5f) (1 - seg(d, .2f, .5f)) * 9f else 0f
                art.put(c, b.s, b.x + shake * wave(t, .071f), b.y + shake * wave(t, .053f, .3f), s * lerp(2.3f, 1f, easeIn(p)), a * clamp01(p * 1.6f))
            }
            In.WRITE -> {
                val p = clamp01(d / .75f)
                val pen = art.wipe(c, b.s, b.x, b.y, s, smooth(p), b.rtl, a)
                if (p < 1f) {
                    val py = b.y + b.s.h * b.scale * .22f * wave(t, .22f)
                    if (pen in 0f..W) {
                        art.put(c, art.glow(scene.accent), pen, py, 1.5f, .9f, add = true)
                        art.put(c, art.glint(scene.accent), pen, py, 1.15f, 1f, t * 160, add = true)
                    }
                }
            }
            In.POP -> { val p = clamp01(d / .42f); art.put(c, b.s, b.x, b.y, s * backOut(p).coerceAtLeast(.01f), a * clamp01(p * 4), b.tilt + (1 - easeOut(p)) * -9f) }
            In.RISE -> { val p = easeOut(clamp01(d / .5f)); art.put(c, b.s, b.x, b.y + (1 - p) * 70f, s, a * p) }
            In.DROP -> { val p = clamp01(d / .7f); art.put(c, b.s, b.x, lerp(-620f, b.y, elastic(p)), s, a, b.tilt + (1 - easeOut(p)) * 14f) }
            In.FADE -> art.put(c, b.s, b.x, b.y, s, a * smooth(clamp01(d / .5f)))
            In.FLICKER -> {
                // a neon tube that has to warm up
                val on = if (d > .62f) (if (rnd((t * 30).toInt(), b.y.toInt()) > .985f) .55f else 1f) else if (rnd((d * 22).toInt(), b.y.toInt()) < .2f + d) .95f else .12f
                art.put(c, b.s, b.x, b.y, s, a * on)
            }
            In.JUMP -> {
                val list = b.pieces ?: emptyList()
                list.forEachIndexed { i, (dx, sp) ->
                    val q = clamp01((d - i * .035f) / .5f)
                    if (q > 0f) {
                        val hop = if (d > 1f) -14f * max(0f, wave(t, BEAT * 2, -i / 14f)) else 0f
                        val e = elastic(q)
                        art.put(c, sp, b.x + dx * b.scale, b.y + (1 - e) * 150f + hop, b.scale * (1 - .08f * out), a * clamp01(q * 5), (1 - e) * (if (i % 2 == 0) 24f else -24f))
                    }
                }
            }
        }
        // a strip of light runs over golden letters now and then
        if (b.s.mask != null && b.shine > 0f) {
            val since = d - b.shine
            if (since > 0f) art.shine(c, b.s, b.x, b.y, s, (since % 2.5f) / .9f, a * scene.shineAlpha)
        }
    }

    private fun end(c: Canvas, t: Float) {
        val k = card ?: return
        val d = t - WishTime.END
        plain.color = argb(scene.endDim * smooth(seg(t, WishTime.END - .1f, WishTime.END + .2f)), scene.endColor); c.drawRect(0f, 0f, W, H, plain)
        fun pop(at: Float) = backOut(clamp01((d - at) / .34f), 1.5f)
        fun a(at: Float) = clamp01((d - at) / .14f)
        val beatPulse = 1 + .02f * wave(t, BEAT * 2)
        k.logo?.let { if (d > 0f) { art.put(c, art.glow(0xFFD13FC8.toInt()), CX, 640f, 4.4f * pop(0f), .5f * a(0f), add = true); art.put(c, it, CX, 640f, pop(0f), a(0f)) } }
        // two lines of Urdu are high: they keep their distance from the logo
        val iy = maxOf(960f, 850f + k.invite.h / 2)
        if (d > .08f) art.put(c, k.invite, CX, iy, .8f + .2f * pop(.08f), a(.08f))
        val py = iy + k.invite.h / 2 + 130f
        if (d > .18f) art.put(c, k.pill, CX, py, pop(.18f) * beatPulse, a(.18f))
        if (d > .28f) art.put(c, k.link, CX, py + 130f, 1f, a(.28f))
    }
}

internal fun WishArt.isRtl(s: String): Boolean = s.firstOrNull { it.isLetter() }?.let { Character.getDirectionality(it).toInt() in listOf(1, 2) } ?: false

internal fun wishScene(art: WishArt, input: WishInput): WishScene = when (input.design.id) {
    "gold" -> GoldParty(art, input)
    "neon" -> Neon(art, input)
    "lanterns" -> Lanterns(art, input)
    "pop" -> PartyPop(art, input)
    "memories" -> Memories(art, input)
    "balloons" -> Balloons(art, input)
    "rosegold" -> RoseGold(art, input)
    "crescent" -> CrescentNight(art, input)
    "sunrise" -> Sunrise(art, input)
    "petals" -> RosePetals(art, input)
    "henna" -> HennaNight(art, input)
    "twohearts" -> TwoHearts(art, input)
    "littlestar" -> LittleStar(art, input)
    "formom" -> ForMom(art, input)
    else -> Midnight(art, input)
}
