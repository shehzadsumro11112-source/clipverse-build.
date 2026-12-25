package com.clipverse.app.feature.play

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES20
import com.clipverse.app.feature.glam.GlPicture
import com.clipverse.app.feature.glam.HEAD

/** where colours and outline of a person are: one texture with both, or two; every region = x, y, width, height with v upwards */
class PersonTex(val color: Int, val cr: FloatArray, val mask: Int, val mr: FloatArray, /** the same person a moment ago, for a soft change */ val old: Int = 0, val oldPart: Float = 0f)

/** A person in the room. vT = place in the person's own picture, y down, may go beyond the lower edge (then the last row goes on). */
private const val MAN_FS = HEAD + """
uniform sampler2D uC; uniform sampler2D uM; uniform sampler2D uO; uniform vec4 uCr; uniform vec4 uMr; uniform float uOld; uniform vec3 uGain; uniform float uFloor; varying vec2 vT;
vec2 at(vec4 r, vec2 p) { p = clamp(p, vec2(0.004), vec2(0.996)); return vec2(r.x + r.z * p.x, r.y + r.w * (1.0 - p.y)); }
void main() {
  vec2 p = vT; float side = smoothstep(0.0, 0.012, p.x) * smoothstep(0.0, 0.012, 1.0 - p.x) * step(0.0, p.y);
  vec3 c = texture2D(uC, at(uCr, p)).rgb; float a = texture2D(uM, at(uMr, p)).r;
  if (uOld > 0.0) { c = mix(c, texture2D(uO, at(uCr, p)).rgb, uOld); a = mix(a, texture2D(uO, at(uMr, p)).r, uOld); }
  a = smoothstep(0.28, 0.74, a) * side; c *= uGain * (1.0 - 0.34 * smoothstep(uFloor - 0.20, uFloor + 0.03, p.y));
  gl_FragColor = vec4(c, a);
}"""

/** the soft shadow of a person on what is behind */
private const val CAST_FS = HEAD + """
uniform sampler2D uM; uniform vec4 uMr; uniform vec2 uSoft; uniform float uDark; varying vec2 vT;
vec2 at(vec4 r, vec2 p) { p = clamp(p, vec2(0.004), vec2(0.996)); return vec2(r.x + r.z * p.x, r.y + r.w * (1.0 - p.y)); }
float m(vec2 p) { vec2 i = step(vec2(0.0, 0.0), p) * step(p, vec2(1.0, 9.0)); return texture2D(uM, at(uMr, p)).r * i.x * i.y; }
void main() {
  float a = 2.0 * m(vT);
  for (int i = 0; i < 12; i++) { float w = float(i) * 0.5236; vec2 d = vec2(cos(w), sin(w)) * uSoft; a += m(vT + d) * 0.7 + m(vT + d * 0.55); }
  gl_FragColor = vec4(0.02, 0.01, 0.03, clamp(a / 22.4, 0.0, 1.0) * uDark);
}"""

/** a warm light that is added */
private const val GLOW_FS = HEAD + """
uniform vec3 uC; varying vec2 vT;
void main() { vec2 d = vT * 2.0 - 1.0; float r = dot(d, d); float g = max(0.0, 1.0 - r); gl_FragColor = vec4(uC * g * g * g, 1.0); }"""

/** Draws the room with people in it, for the live camera and for the film. */
class RoofPainter(ctx: Context, private val gl: PlayGl, private val room: Room, words: String, small: Boolean = false) {
    private val man = gl.program(MAN_FS); private val cast = gl.program(CAST_FS); private val glow = gl.program(GLOW_FS)
    private fun put(b: Bitmap): Int { val t = gl.texture(b); b.recycle(); return t }
    private val wall = put(RoofArt.layer(ctx, room, "wall", small)); private val sofa = put(RoofArt.layer(ctx, room, "sofa", small)); private val table = put(RoofArt.layer(ctx, room, "table", small))
    private val title: Int; private val th: Float; private val tw: Float
    init { val b = RoofArt.title(ctx, room, words); tw = b.width / 2f; th = b.height / 2f; title = put(b) }

    /** one person of this picture */
    class Guest(val tex: PersonTex, val info: GuestInfo, val seat: Seat, val gain: FloatArray)

    private var w = 720; private var h = 1280; private var k = 1f
    /** a rectangle of the 720 x 1280 picture as corners of the target; [down] = it goes on below its lower edge (part of its height) */
    private fun corners(p: Place, down: Float = 0f): FloatArray {
        val x0 = 2 * p.x / 720f - 1; val x1 = 2 * (p.x + p.w) / 720f - 1; val y1 = 1 - 2 * p.y / 1280f; val b = 1f + down; val y0 = 1 - 2 * (p.y + p.h * b) / 1280f
        return floatArrayOf(x0, y0, 0f, b, x1, y0, 1f, b, x0, y1, 0f, 0f, x1, y1, 1f, 0f)
    }

    /** the whole picture; the target is bound already. [t] = seconds, for the lights */
    fun draw(cam: Cam, guests: List<Guest>, t: Float, into: () -> Unit) {
        into(); gl.solid(); val l = RoofPlan.seen(RoofPlan.LAYER, cam, RoofPlan.WALL); gl.copy.use(); gl.copy.tex("uS", 0, wall); gl.quad(gl.copy, corners(l))
        val q = RoofPlan.seen(Place(room.tx - tw / 2, room.ty - th / 2, tw, th), cam, RoofPlan.WALL); gl.sticker(title, 720, 1280, q.x, q.y, q.x + q.w, q.y + q.h)
        lights(cam, t, RoofPlan.WALL)
        for (g in guests) if (!g.seat.front) person(g, cam, RoofPlan.BACK, 46f, .055f, .30f)
        val s = RoofPlan.seen(RoofPlan.LAYER, cam, RoofPlan.SOFA); layer(sofa, s)
        // who sits further out is drawn first, so the ones in the middle lie in front
        for (g in guests.filter { it.seat.front }.sortedByDescending { kotlin.math.abs(it.seat.x) }) person(g, cam, RoofPlan.FRONT, 17f, .030f, .52f)
        layer(table, RoofPlan.seen(RoofPlan.LAYER, cam, RoofPlan.TABLE)); lights(cam, t, RoofPlan.TABLE); gl.solid()
    }
    private fun layer(tex: Int, p: Place) = gl.sticker(tex, 720, 1280, p.x, p.y, p.x + p.w, p.y + p.h)

    private fun person(g: Guest, cam: Cam, d: Float, off: Float, soft: Float, dark: Float) {
        val base = RoofPlan.place(g.info, g.seat); val p = RoofPlan.seen(base, cam, d); val need = RoofPlan.edge(g.seat); val down = ((need - (base.y + base.h)) / base.h).coerceIn(0f, .3f)
        // the lamp hangs at the front left: the shadow falls to the right and down
        val sh = RoofPlan.seen(Place(base.x + off, base.y + off * .55f, base.w, base.h), cam, if (g.seat.front) RoofPlan.SOFA else RoofPlan.WALL)
        cast.use(); gl.over(); cast.tex("uM", 0, g.tex.mask); cast.f4("uMr", g.tex.mr[0], g.tex.mr[1], g.tex.mr[2], g.tex.mr[3]); val k = g.info.face.w / 160f; cast.f2("uSoft", soft * k * 1.78f, soft * k); cast.f("uDark", dark)
        gl.quad(cast, corners(Place(sh.x - sh.w * .1f, sh.y - sh.h * .06f, sh.w * 1.2f, sh.h * 1.06f)).also { a -> for (i in 0 until 4) { a[4 * i + 2] = a[4 * i + 2] * 1.2f - .1f; a[4 * i + 3] = a[4 * i + 3] * 1.06f - .06f } })
        man.use(); gl.over(); man.tex("uC", 0, g.tex.color); man.tex("uM", 1, g.tex.mask); man.tex("uO", 2, if (g.tex.old != 0) g.tex.old else g.tex.color); man.f4("uCr", g.tex.cr[0], g.tex.cr[1], g.tex.cr[2], g.tex.cr[3]); man.f4("uMr", g.tex.mr[0], g.tex.mr[1], g.tex.mr[2], g.tex.mr[3])
        man.f("uOld", if (g.tex.old != 0) g.tex.oldPart else 0f); man.f3("uGain", g.gain); man.f("uFloor", (need - base.y) / base.h); gl.quad(man, corners(p, down)); GLES20.glActiveTexture(GLES20.GL_TEXTURE0); gl.solid()
    }

    private fun lights(cam: Cam, t: Float, d: Float) {
        if (room.glows.none { it.d == d }) return
        glow.use(); GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFuncSeparate(GLES20.GL_ONE, GLES20.GL_ONE, GLES20.GL_ZERO, GLES20.GL_ONE)
        room.glows.forEachIndexed { i, g ->
            if (g.d != d) return@forEachIndexed
            // little flames are never quiet
            val f = g.strong * (.80f + .11f * kotlin.math.sin(t * (5.1f + i % 3) + i * 1.7f) + .09f * kotlin.math.sin(t * (11.3f + i % 5) + i * 2.9f)); glow.f3("uC", floatArrayOf(.30f * f, .17f * f, .06f * f)); gl.quad(glow, corners(RoofPlan.seen(Place(g.x - g.r, g.y - g.r, 2 * g.r, 2 * g.r), cam, d)))
        }
        gl.solid()
    }

    companion object {
        /** Small corrections: a very dark or very bright recording comes nearer to the others, and everybody gets the light of the room. The colour of the skin stays. */
        fun gain(i: GuestInfo, room: Room): FloatArray {
            val l = i.light; val lum = (.3f * l[0] + .59f * l[1] + .11f * l[2]).coerceIn(.08f, .95f); val g = Math.pow((.50 / lum), .33).toFloat().coerceIn(.84f, 1.24f); return FloatArray(3) { g * room.warm[it] * .97f }
        }
        val WHOLE = floatArrayOf(0f, 0f, 1f, 1f)
        /** the picture that is recorded for a guest: colours above, outline below */
        const val PW = 576; const val PH = 1536; const val PART = 2f / 3f
        val PACK_COLOR = floatArrayOf(0f, 1f / 3f, 1f, 2f / 3f); val PACK_MASK = floatArrayOf(0f, 0f, 1f, 1f / 3f)
    }
}
