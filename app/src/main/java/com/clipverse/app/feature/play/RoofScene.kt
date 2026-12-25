package com.clipverse.app.feature.play

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES20
import com.clipverse.app.feature.glam.GlPicture
import com.clipverse.app.feature.glam.GlProgram
import com.clipverse.app.feature.glam.HEAD
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** colours of the person only, multiplied with the outline (for the soft filling around the edges) */
private const val PRE_FS = HEAD + """
uniform sampler2D uC; uniform sampler2D uM; varying vec2 vT;
void main() { float a = smoothstep(0.45, 0.95, texture2D(uM, vT).r); gl_FragColor = vec4(texture2D(uC, vT).rgb * a, a); }"""

/** The upper part of a guest's video: the person; around it the person's own colours go on, so no old wall shines at the edges and nothing of the real room is sent. */
private const val FILL_FS = HEAD + """
uniform sampler2D uC; uniform sampler2D uM; uniform sampler2D uN; uniform sampler2D uF; varying vec2 vT;
void main() {
  vec4 n = texture2D(uN, vT); vec4 f = texture2D(uF, vT); vec3 far = mix(vec3(0.24), f.rgb / max(f.a, 0.004), smoothstep(0.004, 0.03, f.a));
  vec3 near = mix(far, n.rgb / max(n.a, 0.01), smoothstep(0.02, 0.18, n.a)); gl_FragColor = vec4(mix(near, texture2D(uC, vT).rgb, smoothstep(0.50, 0.94, texture2D(uM, vT).r)), 1.0);
}"""

/** A guest sits in the room while the camera runs: this is what is seen. What is recorded is the person alone, colours and outline. */
class RoofScene(ctx: Context, private val room: Room, private val words: String, private val seat: Seat, /** the others who are there already */ private val others: List<Other> = emptyList()) : PlayScene<PersonMask> {
    /** somebody who was recorded before, as a still picture with alpha */
    class Other(val still: Bitmap, val info: GuestInfo, val seat: Seat)

    private val app = ctx.applicationContext
    @Volatile var on = false; @Volatile var child = false
    var post: (() -> Unit) -> Unit = {}
    /** 0 = nobody, 1 = good, 2 = too close, 3 = too far away, 4 = not in the middle */
    var onSeen: (Int) -> Unit = {}
    val finder = PersonFinder({ post(it) })
    private lateinit var paint: RoofPainter; private lateinit var cut: Cutout; private lateinit var pre: GlProgram; private lateinit var fill: GlProgram
    private lateinit var a: GlPicture; private lateinit var b: GlPicture; private lateinit var n: GlPicture; private lateinit var f: GlPicture
    private var face: FaceBox? = null; private var first = 0L; private var seen = -1; private var told = -1; private var toldAt = 0f; private var have = false
    private val stills = ArrayList<Triple<PersonTex, GuestInfo, Seat>>()

    // ---- the parts of the recording
    private val marks = ArrayList<Long>(); private var recFirst = 0L; private var recLast = 0L; private var want = 0; private val sum = FloatArray(4); private var sums = 0
    /** a new part begins with the next picture */
    fun mark() = post { want++ }
    /** after the last picture: how the guest was recorded */
    fun info(): GuestInfo? {
        if (marks.size < 3 || sums == 0) return null
        val p = LongArray(4) { i -> if (i == 0) 0L else if (i < 3) (marks[i] - recFirst) / 1_000_000 else (recLast - recFirst) / 1_000_000 + 30 }; if (p[3] <= p[2]) return null
        return GuestInfo(FaceBox(sum[0] / sums, sum[1] / sums, sum[2] / sums, sum[3] / sums), p, finder.light ?: floatArrayOf(.6f, .48f, .42f), child)
    }
    /** taken in the middle of the smile: a still picture of the person with alpha */
    var onStill: (Bitmap) -> Unit = {}
    private var stillDone = false

    override val keep: Boolean get() = on

    override fun open(gl: PlayGl) {
        val mem = Runtime.getRuntime().maxMemory() < 200_000_000L
        paint = RoofPainter(app, gl, room, words, mem); cut = Cutout(gl); pre = gl.program(PRE_FS); fill = gl.program(FILL_FS); a = GlPicture(180, 320); b = GlPicture(180, 320); n = GlPicture(180, 320); f = GlPicture(180, 320)
        for (o in others) { val t = gl.texture(o.still); stills += Triple(PersonTex(t, FLIP, alphaOf(gl, o.still), FLIP), o.info, o.seat) }
    }
    private fun alphaOf(gl: PlayGl, s: Bitmap): Int { val w = s.width; val h = s.height; val px = IntArray(w * h); s.getPixels(px, 0, w, 0, 0, w, h); for (i in px.indices) { val v = px[i] ushr 24; px[i] = (255 shl 24) or (v * 0x10101) }; val m = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888); val t = gl.texture(m); m.recycle(); return t }

    override fun look(gl: PlayGl, pic: GlPicture, time: Long, answer: (PersonMask?) -> Unit) = finder.look(gl, pic, time, answer)
    override fun between(a: PersonMask?, b: PersonMask?, k: Float): PersonMask? = if (k < .5f) a ?: b else b ?: a

    override fun draw(gl: PlayGl, pic: GlPicture, seen: PersonMask?, time: Long, into: GlPicture) {
        if (first == 0L) first = time; val t = (time - first) / 1e9f; val m = seen?.takeIf { it.part > .015f }; have = m != null
        m?.face?.let { q -> face = face?.to(q, .10f) ?: q }
        val q = m?.face; tell(t, if (m == null || q == null) 0 else if (q.w > 215f) 2 else if (q.w < 92f) 3 else if (q.cx < 215f || q.cx > 505f || q.cy < 230f || q.cy > 760f) 4 else 1)
        val list = stills.map { RoofPainter.Guest(it.first, it.second, it.third, RoofPainter.gain(it.second, room)) }.toMutableList()
        val at = face; if (m != null && at != null) { cut.clean(pic, m); val i = GuestInfo(at, NONE, finder.light ?: floatArrayOf(.6f, .48f, .42f), child); list += RoofPainter.Guest(PersonTex(pic.tex, RoofPainter.WHOLE, cut.out.tex, RoofPainter.WHOLE), i, seat, RoofPainter.gain(i, room)) }
        val near = RoofPlan.close(seat); val cam = RoofPlan.safe(Cam(near.zoom * .88f, near.x, near.y)); paint.draw(cam, list, t) { into.into() }
    }
    private fun tell(t: Float, s: Int) { if (s != seen) { seen = s; toldAt = t }; if (told != seen && (t - toldAt > .35f || told < 0)) { told = seen; onSeen(seen) } }

    /** the person alone goes into the file: colours above, outline below */
    override fun record(gl: PlayGl, pic: GlPicture, seen: PersonMask?, time: Long, w: Int, h: Int): Boolean {
        if (recFirst == 0L) { recFirst = time; marks += time; want = 0 } else if (want > 0) { want = 0; marks += time }
        recLast = time; seen?.face?.let { q -> if (marks.size == 1) { sum[0] += q.cx; sum[1] += q.cy; sum[2] += q.w; sum[3] += q.h; sums++ } }
        // the engine has bound the recorder's surface; the filling needs other targets, so it was prepared in draw() of this picture
        if (have) {
            GLES20.glClearColor(0f, 0f, 0f, 1f); GLES20.glViewport(0, 0, w, h); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT); GLES20.glViewport(0, h / 3, w, h - h / 3); gl.solid()
            fill.use(); fill.tex("uC", 0, pic.tex); fill.tex("uM", 1, cut.out.tex); fill.tex("uN", 2, n.tex); fill.tex("uF", 3, f.tex); gl.quad(fill); GLES20.glViewport(0, 0, w, h / 3); gl.copy.use(); gl.copy.tex("uS", 0, cut.out.tex); gl.quad(gl.copy)
        } else { GLES20.glClearColor(0f, 0f, 0f, 1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT) }
        return true
    }
    /** what [record] needs from other targets; runs before the recorder's surface is bound */
    override fun prepare(gl: PlayGl, pic: GlPicture, seen: PersonMask?, time: Long) {
        if (!have) return
        a.into(); gl.solid(); pre.use(); pre.tex("uC", 0, pic.tex); pre.tex("uM", 1, cut.out.tex); gl.quad(pre); gl.blur(a.tex, b, n, 1.2f); gl.blur(n.tex, b, f, 5f, 3)
        if (!stillDone && marks.size == 1 && time - recFirst > 1_200_000_000L) { stillDone = true; onStill(still(gl, pic)) }
    }
    private fun still(gl: PlayGl, pic: GlPicture): Bitmap {
        val w = 360; val h = 640; val c = gl.small(pic, w, h); val col = ByteArray(w * h * 4); c.get(col); val m = gl.small(cut.out, w, h); val px = IntArray(w * h)
        for (i in px.indices) { val v = ((m.get(4 * i).toInt() and 255) / 255f).let { e -> val q = ((e - .28f) / .46f).coerceIn(0f, 1f); q * q * (3 - 2 * q) }; px[i] = ((v * 255).toInt() shl 24) or ((col[4 * i].toInt() and 255) shl 16) or ((col[4 * i + 1].toInt() and 255) shl 8) or (col[4 * i + 2].toInt() and 255) }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    override fun close() { finder.close(); runCatching { cut.release(); a.release(); b.release(); n.release(); f.release() } }

    companion object {
        private val NONE = longArrayOf(0, 1000, 1000, 2000)
        /** a bitmap's first row is v = 0 */
        val FLIP = floatArrayOf(0f, 1f, 1f, -1f)

        /** a still picture with alpha out of a guest's video (both parts in one picture) */
        fun unpack(p: Bitmap): Bitmap {
            val s = Bitmap.createScaledBitmap(p, 360, 960, true); val w = 360; val h = 640; val px = IntArray(w * 960); s.getPixels(px, 0, w, 0, 0, w, 960); val o = IntArray(w * h)
            for (y in 0 until h) for (x in 0 until w) { val m = px[(h + (y / 2).coerceAtMost(319)) * w + x] shr 8 and 255; val q = ((m / 255f - .28f) / .46f).coerceIn(0f, 1f); o[y * w + x] = ((q * q * (3 - 2 * q) * 255).toInt() shl 24) or (px[y * w + x] and 0xFFFFFF) }
            return Bitmap.createBitmap(o, w, h, Bitmap.Config.ARGB_8888)
        }
    }
}
