package com.clipverse.app.feature.play

import android.opengl.GLES20
import com.clipverse.app.feature.glam.GlPicture
import com.clipverse.app.feature.glam.GlProgram
import com.clipverse.app.feature.glam.HEAD
import kotlin.math.max
import kotlin.math.min

/** What is behind the person: the real wall, or a painted one with a lamp on it. */
enum class ShadowWall(val id: String, val label: String, val color: Int) {
    MINE("mine", "My wall", 0), CREAM("cream", "Cream", 0xFFE9D3AE.toInt()), PINK("pink", "Pink", 0xFFE58FA8.toInt()), TEAL("teal", "Teal", 0xFF5FB3A8.toInt()), SUN("sun", "Orange", 0xFFF0A050.toInt()), SKY("sky", "Blue", 0xFF6C9BE0.toInt())
}

/** the person's outline, bent like a dancer; vT = the canvas (v up), everything else in faces around the middle of the face */
private const val BODY_FS = HEAD + """
uniform sampler2D uM; uniform vec2 uSize; uniform vec2 uAt; uniform float uW; uniform vec2 uFrom; uniform float uW0; uniform vec4 uBend; uniform float uThin; uniform float uFlip; varying vec2 vT;
void main() {
  vec2 r = (vec2(vT.x, 1.0 - vT.y) * uSize - uAt) / uW; float dip = uBend.z * (1.0 - clamp(r.y / 6.0, 0.0, 1.0)); float y = r.y - dip;
  float v = y / 6.0; float x = (r.x - uBend.x * (1.0 - 1.25 * v) - uBend.y * sin(3.14159 * clamp(v / 1.05, 0.0, 1.0))) / uThin * uFlip;
  vec2 q = (uFrom + vec2(x, y) * uW0) / uSize; float inside = step(0.0, q.x) * step(q.x, 1.0) * step(0.0, q.y); q.y = min(q.y, 0.995);
  gl_FragColor = vec4(vec3(smoothstep(0.34, 0.62, texture2D(uM, q).r) * inside), 1.0);
}"""

/** one part of an arm: a line that gets thinner */
private const val ARM_FS = HEAD + """
uniform vec2 uSize; uniform vec2 uA; uniform vec2 uB; uniform vec2 uR; uniform float uAlpha; varying vec2 vT;
void main() {
  vec2 p = vec2(vT.x, 1.0 - vT.y) * uSize; vec2 d = uB - uA; float k = clamp(dot(p - uA, d) / max(dot(d, d), 0.01), 0.0, 1.0);
  float a = 1.0 - smoothstep(-1.5, 1.5, length(p - uA - d * k) - mix(uR.x, uR.y, k)); gl_FragColor = vec4(vec3(a * uAlpha), 1.0);
}"""

private const val DARK_FS = HEAD + """
uniform sampler2D uS; uniform float uDark; varying vec2 vT;
void main() { gl_FragColor = vec4(texture2D(uS, vT).rgb * uDark, 1.0); }"""

/** wall, shadow, person */
private const val STAGE_FS = HEAD + """
uniform sampler2D uS; uniform sampler2D uP; uniform sampler2D uD; uniform vec2 uLight; uniform vec3 uWall; uniform float uOwn; uniform float uLamp; varying vec2 vT;
float h(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }
float n(vec2 p) { vec2 i = floor(p); vec2 f = fract(p); f = f * f * (3.0 - 2.0 * f); return mix(mix(h(i), h(i + vec2(1.0, 0.0)), f.x), mix(h(i + vec2(0.0, 1.0)), h(i + vec2(1.0, 1.0)), f.x), f.y); }
void main() {
  vec3 c = texture2D(uS, vT).rgb; float a = texture2D(uP, vT).r; float s = texture2D(uD, vT).r;
  vec2 d = (vT - uLight) * vec2(0.86, 1.0); float spot = 1.0 - smoothstep(0.22, 0.86, length(d)); vec2 w = vT * vec2(720.0, 1280.0);
  vec3 paint = uWall * (0.93 + 0.05 * n(w / 90.0) + 0.03 * n(w / 17.0) + 0.02 * n(w / 3.0));
  vec3 wall = mix(c, paint, uOwn); float lamp = mix(mix(1.0, 0.60, uLamp), mix(1.0, 1.10, uLamp), spot);
  wall *= lamp * mix(vec3(1.0), mix(vec3(0.94, 0.93, 1.0), vec3(1.03, 1.0, 0.94), spot), uLamp); wall *= 1.0 - s * vec3(1.0, 0.985, 0.93);
  vec3 man = c * mix(1.0, mix(0.86, 1.03, spot), uLamp);
  // a painted wall: the light of the old wall at the edge of the person is taken away
  float e = mix(a, smoothstep(0.35, 0.95, a), uOwn);
  gl_FragColor = vec4(mix(wall, man, e), 1.0);
}"""

/** Living Shadow: the camera's picture with a shadow that has its own life. */
class ShadowScene : PlayScene<PersonMask> {
    @Volatile var move = ShadowMove.BHANGRA
    @Volatile var wall = ShadowWall.MINE
    @Volatile var on = false
    /** runs something on the engine's thread */
    var post: (() -> Unit) -> Unit = {}
    /** (engine's thread) the moment (the pictures' own time) at which the shadow comes alive */
    var onBorn: (Long) -> Unit = {}
    /** (engine's thread) a person is seen, and how: 0 = nobody, 1 = good, 2 = too close */
    var onSeen: (Int) -> Unit = {}
    val finder = PersonFinder({ post(it) })

    private lateinit var body: GlProgram; private lateinit var arm: GlProgram; private lateinit var dark: GlProgram; private lateinit var stage: GlProgram
    private lateinit var cut: Cutout; private lateinit var one: GlPicture; private lateinit var all: GlPicture; private lateinit var tmp: GlPicture; private lateinit var soft: GlPicture
    private val old = IntArray(1); private var ow = 0; private var oh = 0
    private var first = 0L; private var seenWas = -1

    /** when the shadow came alive; it lies still until then */
    private var born = 0f; private var restart = true; private var wait = .7f; private var now = 0f
    /** begins the dance again, [still] seconds later: until then it is a normal shadow */
    fun restart(still: Float) = post { restart = true; wait = still }

    // ---- masks of the last second, and the moves that were taught
    private class Past(val t: Float, val m: PersonMask); private val past = ArrayDeque<Past>()
    private var taught: List<Past> = emptyList(); private var learning: ArrayList<Past>? = null
    @Volatile var canDance = false; private set
    fun learn() = post { learning = ArrayList(); canDance = false }
    /** the end of the lesson; true = enough was seen */
    fun learned(done: (Boolean) -> Unit) = post { val l = learning; learning = null; val ok = l != null && l.size > 12; if (ok) taught = l!!; canDance = ok; done(ok) }
    val teaching: Boolean get() = learning != null

    override val keep: Boolean get() = on

    override fun open(gl: PlayGl) {
        body = gl.program(BODY_FS); arm = gl.program(ARM_FS); dark = gl.program(DARK_FS); stage = gl.program(STAGE_FS)
        cut = Cutout(gl); one = GlPicture(SW, SH); all = GlPicture(SW, SH); tmp = GlPicture(SW, SH); soft = GlPicture(SW, SH); GLES20.glGenTextures(1, old, 0)
    }
    override fun look(gl: PlayGl, pic: GlPicture, time: Long, answer: (PersonMask?) -> Unit) = finder.look(gl, pic, time, answer)
    override fun between(a: PersonMask?, b: PersonMask?, k: Float): PersonMask? = if (k < .5f) a ?: b else b ?: a

    private var face: FaceBox? = null; private var side = 1f; private var sideNow = 1f; private var placed = false; private var outer = true
    /** the face, or a guess from the outline when it is hidden */
    private fun faceOf(m: PersonMask): FaceBox? {
        m.face?.let { return it }
        for (y in 0 until m.h * 3 / 4) {
            var n = 0; var sum = 0; for (x in 0 until m.w) if (m.data[y * m.w + x] < 0) { n++; sum += x }
            if (n > m.w / 30) { val k = PlayEngine.W / m.w.toFloat(); val w = face?.w ?: 170f; return FaceBox(sum / n.toFloat() * k, y * PlayEngine.H / m.h.toFloat() + .85f * w, w, w * 1.25f) }
        }
        return null
    }

    override fun draw(gl: PlayGl, pic: GlPicture, seen: PersonMask?, time: Long, into: GlPicture) {
        if (first == 0L) first = time; val t = (time - first) / 1e9f; now = t; if (restart) { restart = false; born = t + wait; onBorn(time + (wait * 1e9f).toLong()) }
        val m = seen?.takeIf { it.part > .015f }; val f = m?.let { faceOf(it) }
        // the place moves softly, so the shadow does not tremble
        if (f != null) face = face?.to(f, .35f) ?: f
        if (m != null && (past.isEmpty() || past.last().m !== m)) { past.addLast(Past(t, m)); while (past.size > 2 && t - past.first().t > 1.2f) past.removeFirst(); learning?.let { l -> if (l.size < 400) l += Past(t, m) } }
        val s = if (m == null || f == null) 0 else if (f.w > 330f) 2 else 1; if (s != seenWas) { seenWas = s; onSeen(s) }

        val at = face; all.into(); GLES20.glClearColor(0f, 0f, 0f, 1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (m != null && at != null) {
            val life = t - born
            // the shadow falls to the side that has more room
            if (life < 0f || !placed) { placed = true; if (at.cx > 410f) side = -1f else if (at.cx < 330f) side = 1f }
            sideNow += (side - sideNow) * .14f
            val poses = if (learning != null || life < 0f || move == ShadowMove.MINE && !canDance) listOf(ShadowMind.poses(ShadowMove.WAVE, 0f)[0]) else ShadowMind.poses(move, life)
            for (p in poses) shadow(gl, p, m, at, life)
            gl.blur(all.tex, tmp, soft, 1.35f, 2)
        } else { soft.into(); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT) }
        val person = if (m != null) cut.clean(pic, m) else null
        if (person == null) { cut.out.into(); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT) }

        into.into(); gl.solid(); val w = wall; stage.use(); stage.tex("uS", 0, pic.tex); stage.tex("uP", 1, cut.out.tex); stage.tex("uD", 2, soft.tex)
        val lx = if (at != null) (at.cx / PlayEngine.W + .10f).coerceIn(.3f, .8f) else .55f; val ly = if (at != null) (1f - (at.cy + at.w * .9f) / PlayEngine.H).coerceIn(.35f, .75f) else .58f; light[0] += (lx - light[0]) * .06f; light[1] += (ly - light[1]) * .06f
        stage.f2("uLight", light[0], light[1]); stage.f3("uWall", floatArrayOf((w.color shr 16 and 255) / 255f, (w.color shr 8 and 255) / 255f, (w.color and 255) / 255f)); stage.f("uOwn", if (w == ShadowWall.MINE) 0f else 1f); stage.f("uLamp", 1f)
        gl.quad(stage); GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    }
    private val light = floatArrayOf(.55f, .58f)

    /** one shadow goes onto the canvas */
    private fun shadow(gl: PlayGl, p: ShadowPose, m: PersonMask, at: FaceBox, life: Float) {
        // which outline: this one, an older one, or one of the lesson
        var use = m; var from = m.face ?: at; var x = at.cx; var y = at.cy; val w = at.w
        if (p.own && taught.isNotEmpty()) {
            val l = taught; val long = l.last().t - l.first().t; if (long > .3f) {
                // forwards and backwards, so there is no jump at the end
                val k = (life / long) % 2f; val q = l.first().t + long * (if (k < 1f) k else 2f - k); val e = l.minByOrNull { kotlin.math.abs(it.t - q) }!!; use = e.m
                val e0 = l.firstOrNull { it.m.face != null }?.m?.face; val f = e.m.face ?: e0 ?: at; from = f; val mid = middle(l); x = at.cx + (f.cx - mid.cx) * w / mid.w; y = at.cy + (f.cy - mid.cy) * w / mid.w
            }
        } else if (p.back > 0f) { val e = past.lastOrNull { now - it.t >= p.back } ?: past.first(); use = e.m; from = e.m.face ?: at; x = from.cx; y = from.cy }
        run { cut.put(old[0], use, use.w != ow || use.h != oh); ow = use.w; oh = use.h }
        val fw = w * p.scale; val px = x + p.dx * sideNow * w; val py = y + p.dy * w
        // one single arm: the outer one, but only when its hand stays inside the picture
        var la = p.left; var ra = p.right
        if (la == null && ra != null) { if (ra.shown < .02f) outer = px + side * 2.35f * fw in 30f..(PlayEngine.W - 30f); if ((side > 0f) != outer) { la = ra; ra = null } }
        one.into(); gl.solid(); body.use(); body.tex("uM", 0, old[0]); body.f2("uSize", PlayEngine.W.toFloat(), PlayEngine.H.toFloat()); body.f2("uAt", px, py); body.f("uW", fw); body.f2("uFrom", from.cx, from.cy); body.f("uW0", from.w)
        body.f4("uBend", p.sway, p.hip, p.dip, 0f); body.f("uThin", max(.3f, p.thin)); body.f("uFlip", if (p.flip) -1f else 1f); gl.quad(body)
        // arms: light parts are added, never more than white
        GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFuncSeparate(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_COLOR, GLES20.GL_ZERO, GLES20.GL_ONE); arm.use(); arm.f2("uSize", PlayEngine.W.toFloat(), PlayEngine.H.toFloat())
        for ((a, hand) in listOf(la to -1, ra to 1)) {
            if (a == null || a.shown < .02f || a.lift < .03f) continue
            val l = ShadowMind.arm(p, a, hand); arm.f("uAlpha", a.shown)
            for (i in 0 until l.size / 6) {
                val ax = px + l[6 * i] * fw; val ay = py + l[6 * i + 1] * fw; val bx = px + l[6 * i + 2] * fw; val by = py + l[6 * i + 3] * fw; val r1 = l[6 * i + 4] * fw; val r2 = l[6 * i + 5] * fw; val r = max(r1, r2) + 3f
                arm.f2("uA", ax, ay); arm.f2("uB", bx, by); arm.f2("uR", r1, r2)
                val x0 = (min(ax, bx) - r) / PlayEngine.W; val x1 = (max(ax, bx) + r) / PlayEngine.W; val y0 = (min(ay, by) - r) / PlayEngine.H; val y1 = (max(ay, by) + r) / PlayEngine.H
                gl.quad(arm, floatArrayOf(2 * x0 - 1, 1 - 2 * y1, x0, 1 - y1, 2 * x1 - 1, 1 - 2 * y1, x1, 1 - y1, 2 * x0 - 1, 1 - 2 * y0, x0, 1 - y0, 2 * x1 - 1, 1 - 2 * y0, x1, 1 - y0))
            }
        }
        all.into(); dark.use(); dark.tex("uS", 0, one.tex); dark.f("uDark", p.dark); gl.quad(dark); gl.solid()
    }
    private var midOf: List<Past>? = null; private var mid = FaceBox(360f, 400f, 170f, 210f)
    private fun middle(l: List<Past>): FaceBox { if (midOf !== l) { midOf = l; val f = l.mapNotNull { it.m.face }; if (f.isNotEmpty()) mid = FaceBox(f.map { it.cx }.average().toFloat(), f.map { it.cy }.average().toFloat(), f.map { it.w }.average().toFloat(), f.map { it.h }.average().toFloat()) }; return mid }

    override fun close() { finder.close(); runCatching { cut.release(); one.release(); all.release(); tmp.release(); soft.release(); GLES20.glDeleteTextures(1, old, 0) } }

    companion object { private const val SW = 360; private const val SH = 640 }
}
