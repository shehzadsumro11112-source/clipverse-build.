package com.clipverse.app.feature.play

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.clipverse.app.feature.glam.GlPicture
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.facemesh.FaceMeshDetection
import com.google.mlkit.vision.facemesh.FaceMeshDetector
import com.google.mlkit.vision.facemesh.FaceMeshDetectorOptions
import kotlin.math.max
import kotlin.math.min

/** Who is in this clip: drawn into the video, so a film of many clips tells its own story. */
class ClipLabel(val name: String, val city: String, /** 1 = the first one */ val number: Int)

/** small texts that are drawn into the videos */
internal object PlayText {
    private fun paint(size: Float, color: Int = Color.WHITE, heavy: Boolean = true) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { textSize = size; this.color = color; typeface = Typeface.create(if (heavy) "sans-serif-black" else "sans-serif-medium", if (heavy) Typeface.BOLD else Typeface.NORMAL) }

    /** a round dark label: name, and the city next to it */
    fun label(l: ClipLabel): Bitmap {
        val name = l.name.trim().ifBlank { "Player ${l.number}" }.take(22); val city = l.city.trim().take(22)
        val a = paint(34f); val b = paint(28f, 0xFFFFD98A.toInt(), false); val wa = a.measureText(name); val wb = if (city.isEmpty()) 0f else b.measureText(city) + 34f
        val w = (56f + wa + wb + 26f).toInt(); val o = Bitmap.createBitmap(w, 62, Bitmap.Config.ARGB_8888); val c = Canvas(o); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0x8C0B0616.toInt(); c.drawRoundRect(RectF(0f, 0f, w.toFloat(), 62f), 31f, 31f, p); p.color = 0xFFFF3D6E.toInt(); c.drawCircle(31f, 31f, 9f, p)
        c.drawText(name, 52f, 43f, a)
        if (city.isNotEmpty()) { p.color = 0x66FFFFFF; c.drawCircle(52f + wa + 17f, 32f, 3.5f, p); c.drawText(city, 52f + wa + 34f, 41f, b) }
        return o
    }
    /** a word like in a comic */
    fun shout(text: String, fill: Int): Bitmap {
        val p = paint(118f).apply { textSkewX = -.12f; strokeJoin = Paint.Join.ROUND; letterSpacing = .01f }; val w = p.measureText(text) + 90f; val o = Bitmap.createBitmap(w.toInt(), 176, Bitmap.Config.ARGB_8888); val c = Canvas(o)
        p.style = Paint.Style.STROKE; p.color = 0xFF1C0B2E.toInt(); p.strokeWidth = 30f; c.drawText(text, 42f, 128f, p); p.color = Color.WHITE; p.strokeWidth = 13f; c.drawText(text, 42f, 124f, p); p.style = Paint.Style.FILL; p.color = fill; c.drawText(text, 42f, 124f, p)
        return o
    }
}

/** Catch It on the screen and in the recording: the camera's picture with a thing that lies in the hand, is thrown and is caught. */
class CatchScene(ctx: Context, val thing: Thing, entry: Leave?, @Volatile private var label: ClipLabel?, private val finder: HandFinder) : PlayScene<Hand> {
    private val app = ctx.applicationContext
    val mind = CatchMind(thing, entry); private val comes = entry != null
    /** what happens, on the engine's thread, with the moment (the pictures' own time) */
    var onEvent: (CatchMind.Event, Long) -> Unit = { _, _ -> }
    /** a hand is seen or not (engine's thread) */
    var onHand: (Boolean) -> Unit = {}
    /** runs something on the engine's thread */
    var post: (() -> Unit) -> Unit = {}
    /** the clip is being recorded */
    @Volatile var on = false
    private var last = false; private var first = 0L; private var now = 0L; private var sees = false; private var seenAt = 0f

    private lateinit var turn: Sheet; private lateinit var big: Sheet; private var bits = 0; private var tag = 0; private var tagW = 0f; private var tagH = 0f
    private class Word(val tex: Int, val w: Float, val h: Float); private var caught: Word? = null; private var ouch: Word? = null
    private var word: Word? = null; private var wordAt = 0f; private var wordX = 0f; private var wordY = 0f
    private var faces: FaceMeshDetector? = null; private var faceBusy = false; private var faceAt = -9f

    override val keep: Boolean get() = on && (mind.phase != CatchMind.Phase.AWAY) && (mind.phase != CatchMind.Phase.GONE || last)

    override fun open(gl: PlayGl) {
        fun put(b: Bitmap): Int { val t = gl.texture(b); b.recycle(); return t }
        turn = Sheet(put(ThingArt.turn(app, thing)), Thing.COLS, Thing.ROWS); big = Sheet(put(ThingArt.big(app, thing)), 1, 1); bits = put(ThingArt.bits(app, thing.bits))
        fun say(s: String, c: Int): Word { val b = PlayText.shout(s, c); val w = b.width.toFloat(); val h = b.height.toFloat(); return Word(put(b), w, h) }
        if (comes) { caught = say("CAUGHT!", 0xFFFFC21F.toInt()); ouch = say("OUCH!", 0xFFFF4666.toInt()) }
        mind.onEvent = { e ->
            when (e) {
                CatchMind.Event.CAUGHT -> say(caught)
                CatchMind.Event.HIT -> say(ouch)
                CatchMind.Event.GONE -> last = true
                else -> Unit
            }
            onEvent(e, now)
        }
    }
    /** who is in this clip; can be set at any time */
    fun name(l: ClipLabel) { label = l }
    private var tagged: ClipLabel? = null
    private fun tag(gl: PlayGl) {
        val l = label; if (l === tagged) return
        tagged = l; if (tag != 0) gl.drop(tag); tag = 0
        if (l != null) { val b = PlayText.label(l); tagW = b.width.toFloat(); tagH = b.height.toFloat(); tag = gl.texture(b); b.recycle() }
    }
    /** the thing stays here: from now on nothing is thrown */
    fun keepIt() { mind.armed = false }
    private fun say(w: Word?) { word = w; wordAt = (now - first) / 1e9f; val half = (w?.w ?: 0f) * .5f + 6f; wordX = mind.x.coerceIn(half, W - half); wordY = (mind.y - mind.size * .75f).coerceIn(230f, H - 420f) }

    override fun look(gl: PlayGl, pic: GlPicture, time: Long, answer: (Hand?) -> Unit) {
        val t = (time - first) / 1e9f
        // the head is needed only when something comes and there is no hand
        if (comes && !faceBusy && t - faceAt > .6f && (mind.phase == CatchMind.Phase.AWAY || mind.phase == CatchMind.Phase.COMING)) { faceAt = t; head(gl, pic) }
        finder.look(gl, pic, answer)
    }
    private fun head(gl: PlayGl, pic: GlPicture) {
        val w = 360; val h = 640; val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); b.copyPixelsFromBuffer(gl.small(pic, w, h)); faceBusy = true
        try {
            val d = faces ?: FaceMeshDetection.getClient(FaceMeshDetectorOptions.Builder().setUseCase(FaceMeshDetectorOptions.BOUNDING_BOX_ONLY).build()).also { faces = it }
            d.process(InputImage.fromBitmap(b, 0)).addOnCompleteListener { r ->
                val f = if (r.isSuccessful) r.result?.maxByOrNull { it.boundingBox.width() } else null
                post { faceBusy = false; if (f != null) { val k = W / w.toFloat(); val q = f.boundingBox; mind.head(q.exactCenterX() * k, (q.top + q.height() * .28f) * k, q.width() * k) } }
            }
        } catch (e: Throwable) { faceBusy = false; faceAt = 1e9f }
    }

    override fun between(a: Hand?, b: Hand?, k: Float): Hand? = if (a == null || b == null) (if (k < .5f) a else b) else Hand.mix(a, b, k)

    override fun draw(gl: PlayGl, pic: GlPicture, seen: Hand?, time: Long, into: GlPicture) {
        if (first == 0L) first = time; now = time; val t = (time - first) / 1e9f
        if (mind.phase == CatchMind.Phase.GONE) last = false
        mind.step(t, seen)
        if (seen != null) seenAt = t; val s = seen != null || t - seenAt < .25f; if (s != sees) { sees = s; onHand(s) }
        into.into(); val m = mind; val sx = m.shakeX; val sy = m.shakeY
        if (sx == 0f && sy == 0f) gl.show(pic) else gl.rect(pic, W, H, -26f + sx, -46f + sy, W + 26f + sx, H + 46f + sy)
        if (m.visible) {
            val held = m.phase == CatchMind.Phase.HELD || m.phase == CatchMind.Phase.FREE
            val c = PlayGl.Cell(if (held && m.turn < .015f) big else turn, m.turn, m.x + sx, m.y + sy, m.size, m.angle, 1f, m.dx, m.dy, m.zoom)
            if (m.touch > 0f) gl.shade(c, W, H, m.size * .025f, m.size * .045f, .055f, .50f * m.touch)
            // the wall and the clothes behind get a very soft shadow while it flies close to them
            else if (m.phase == CatchMind.Phase.FREE) gl.shade(c, W, H, m.size * .05f, m.size * .13f, .11f, .22f)
            gl.cell(c, W, H)
            if (seen != null && m.phase == CatchMind.Phase.HELD) gl.limbs(pic, W, H, front(seen, m.touch))
        }
        for (b in m.bits) { val age = (t - b.born) / b.life; gl.part(bits, b.kind * .25f, 0f, .25f, 1f, W, H, b.x, b.y, b.size, b.size, b.a, min(1f, (1 - age) * 3f)) }
        word?.let { w ->
            val a = t - wordAt; if (a > 1.0f || a < 0f) { if (a > 1f) word = null } else {
                val k = (if (a < .12f) .4f + .8f * a / .12f else if (a < .2f) 1.2f - .2f * (a - .12f) / .08f else 1f) * .92f; val al = ((1.0f - a) / .25f).coerceIn(0f, 1f)
                gl.sticker(w.tex, W, H, wordX - w.w / 2 * k, wordY - w.h / 2 * k, wordX + w.w / 2 * k, wordY + w.h / 2 * k, al, -.09f)
            }
        }
        if (m.cover > 0f) gl.cover(thing.cover, m.cover)
        tag(gl); if (tag != 0) gl.sticker(tag, W, H, 24f, TAG_Y, 24f + tagW, TAG_Y + tagH)
    }

    private val bent = FloatArray(4)
    /** the parts of the hand that lie in front of the thing it holds */
    private fun front(h: Hand, k: Float): FloatArray {
        val o = ArrayList<Float>(); val s = h.size
        fun line(a: Int, b: Int, r: Float, alpha: Float) { o += h.x[a]; o += h.y[a]; o += h.x[b]; o += h.y[b]; o += r * s; o += alpha * k }
        // every finger decides for itself; a little slower than the picture, so it does not flicker
        for (i in 0 until 4) bent[i] += (h.bent(i) - bent[i]) * .5f
        if (h.palm > -.25f) {
            for (i in 0 until 4) { val f = 5 + 4 * i; val r = if (i == 3) .125f else .145f; val a = ease((bent[i] - .25f) / .5f); line(f + 1, f + 2, r, a); line(f + 2, f + 3, r * .95f, a) }
            val a = ease((maxOf(bent[0], bent[1], bent[2]) - .25f) / .5f); line(2, 3, .17f, a); line(3, 4, .15f, a)
        } else {
            // the back of the hand: all of it
            for (i in 0 until 4) { val f = 5 + 4 * i; val r = if (i == 3) .14f else .16f; line(f, f + 1, r, 1f); line(f + 1, f + 2, r, 1f) }
            line(0, 5, .26f, 1f); line(0, 9, .28f, 1f); line(0, 13, .28f, 1f); line(0, 17, .26f, 1f); line(5, 9, .2f, 1f); line(9, 13, .2f, 1f); line(13, 17, .2f, 1f); line(1, 2, .2f, 1f)
        }
        return o.toFloatArray()
    }

    override fun close() { runCatching { faces?.close() } }

    companion object { private const val W = PlayEngine.W; private const val H = PlayEngine.H; /** below the buttons of the camera page */ private const val TAG_Y = 118f }
}
