package com.clipverse.app.feature.glam

import android.graphics.Bitmap
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/*
 * Draws one camera picture with make-up, jewellery or a hidden face (OpenGL ES 2, works on every phone the app runs on).
 * It does not know the camera: it gets a picture as a texture and the face points that belong to exactly this picture.
 */

internal const val QUAD_VS = """
attribute vec2 aPos; attribute vec2 aTex; varying vec2 vT;
void main() { gl_Position = vec4(aPos, 0.0, 1.0); vT = aTex; }"""

private const val OES_VS = """
attribute vec2 aPos; attribute vec2 aTex; uniform mat4 uTex; varying vec2 vT;
void main() { gl_Position = vec4(aPos, 0.0, 1.0); vT = (uTex * vec4(aTex, 0.0, 1.0)).xy; }"""

private const val TRI_VS = """
attribute vec3 aV; uniform mat3 uMap; varying vec2 vT; varying float vA; varying vec2 vPx;
void main() { vec2 p = (uMap * vec3(aV.xy, 1.0)).xy; gl_Position = vec4(p, 0.0, 1.0); vT = p * 0.5 + 0.5; vA = aV.z; vPx = aV.xy; }"""

internal const val HEAD = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
"""

private const val OES_FS = "#extension GL_OES_EGL_image_external : require\n" + HEAD + """
uniform samplerExternalOES uS; varying vec2 vT;
void main() { gl_FragColor = vec4(texture2D(uS, vT).rgb, 1.0); }"""

/**
 * Light for a dark picture (see [Light]). Colour noise goes first (the colour comes from a wider circle, the light stays sharp), then the picture
 * gets its light, then everything that stands still is mixed with the picture before it: that takes the grain away without smearing what moves.
 */
private const val LIGHT_BODY = """
uniform sampler2D uP; uniform mat4 uTex; uniform vec2 uPx; uniform vec2 uPy; uniform float uLight; uniform float uQuiet; uniform float uKeep; varying vec2 vT;
const vec3 L = vec3(0.2126, 0.7152, 0.0722); const vec3 G = vec3(0.299, 0.587, 0.114);
vec3 at(float x, float y) { vec2 p = vT + uPx * x + uPy * y; return texture2D(uS, (uTex * vec4(p, 0.0, 1.0)).xy).rgb; }
vec3 light(vec3 c) {
  c = clamp(c, 0.0, 1.0); vec3 x = c * (c * (c * 0.305306 + 0.682171) + 0.012523);
  x *= uLight / (1.0 + (uLight - 1.0) * dot(x, L));
  return clamp(1.055 * pow(max(x, vec3(0.00001)), vec3(0.416667)) - 0.055, 0.0, 1.0);
}
void main() {
  vec3 o = at(0.0, 0.0); vec3 c = o;
  vec3 n = at(1.6, 0.7) + at(-0.7, 1.6) + at(-1.6, -0.7) + at(0.7, -1.6);
  vec3 w = at(4.2, -1.9) + at(1.9, 4.2) + at(-4.2, 1.9) + at(-1.9, -4.2);
  vec3 m = (c * 2.0 + n) / 6.0; vec3 a = (c + n + w) / 9.0;
  float y = dot(c, G); float ym = dot(m, G); float ya = dot(a, G);
  // the light: small differences from the neighbours are noise, big ones are edges
  float s = 0.012 + 0.055 * sqrt(max(ya, 0.0)); float d = (ym - ya) / s; float e = exp(-d * d);
  y = mix(y, mix(ym, ya, e * 0.75), uQuiet * (0.45 + 0.55 * e));
  // the colour: from the wider circle, but not over the border of something else
  vec3 k = mix(m - vec3(ym), a - vec3(ya), 0.35 + 0.65 * e);
  c = mix(c, vec3(y) + k, uQuiet);
  c = light(c);
  if (uKeep > 0.0) {
    // the same place in the picture before. The more it differs, the less of it is used, without a step: with a border ("same" or "moved") a moving face got flat
    // patches. In the dark the noise is louder, so there a bigger difference is still the same place.
    vec3 b = texture2D(uP, vT).rgb;
    vec3 q = (b + texture2D(uP, vT + uPx * 4.2 - uPy * 1.9).rgb + texture2D(uP, vT + uPx * 1.9 + uPy * 4.2).rgb + texture2D(uP, vT - uPx * 4.2 + uPy * 1.9).rgb + texture2D(uP, vT - uPx * 1.9 - uPy * 4.2).rgb) * 0.2;
    vec3 z = light((o + w) * 0.2) - q; float g = 1.0 - dot(q, G); vec3 u = abs(z);
    float move = (abs(dot(z, G)) + 0.3 * max(u.r, max(u.g, u.b))) / (0.012 + 0.034 * g * g);
    c = mix(c, b, uKeep / (1.0 + move * move));
  }
  gl_FragColor = vec4(c, 1.0);
}"""
private const val OES_LIGHT_FS = "#extension GL_OES_EGL_image_external : require\n" + HEAD + "uniform samplerExternalOES uS;" + LIGHT_BODY
private const val LIGHT_FS = HEAD + "uniform sampler2D uS;" + LIGHT_BODY

private const val COPY_FS = HEAD + """
uniform sampler2D uS; varying vec2 vT;
void main() { gl_FragColor = vec4(texture2D(uS, vT).rgb, 1.0); }"""

/** a quarter of the size: every pixel is the mean of 4 x 4 */
private const val DOWN_FS = HEAD + """
uniform sampler2D uS; uniform vec2 uPx; varying vec2 vT;
void main() {
  vec4 c = texture2D(uS, vT + uPx) + texture2D(uS, vT - uPx) + texture2D(uS, vT + vec2(uPx.x, -uPx.y)) + texture2D(uS, vT + vec2(-uPx.x, uPx.y));
  gl_FragColor = c * 0.25;
}"""

private const val BLUR_FS = HEAD + """
uniform sampler2D uS; uniform vec2 uStep; varying vec2 vT;
void main() {
  vec4 c = texture2D(uS, vT) * 0.1964;
  c += (texture2D(uS, vT + uStep) + texture2D(uS, vT - uStep)) * 0.1746;
  c += (texture2D(uS, vT + 2.0 * uStep) + texture2D(uS, vT - 2.0 * uStep)) * 0.1210;
  c += (texture2D(uS, vT + 3.0 * uStep) + texture2D(uS, vT - 3.0 * uStep)) * 0.0676;
  c += (texture2D(uS, vT + 4.0 * uStep) + texture2D(uS, vT - 4.0 * uStep)) * 0.0386;
  // a picture has only 256 steps: rounded the same way in every line, soft skin got a pattern like cloth. So the rounding is left to chance.
  vec3 q = fract(vec3(gl_FragCoord.xyx) * 0.1031); q += dot(q, q.yzx + 33.33);
  gl_FragColor = c + (fract((q.x + q.y) * q.z) - 0.5) / 255.0;
}"""

/** how much detail is there? (little = skin, much = an edge that must stay) */
private const val DETAIL_FS = HEAD + """
uniform sampler2D uS; uniform sampler2D uM; varying vec2 vT;
void main() { vec3 d = texture2D(uS, vT).rgb - texture2D(uM, vT).rgb; gl_FragColor = vec4(min(d * d * 50.0, 1.0), 1.0); }"""

private const val FLAT_FS = HEAD + """
uniform vec4 uColor; varying float vA;
void main() { gl_FragColor = vec4(uColor.rgb, uColor.a * vA); }"""

/** lipstick: the colour with the light, the shadow and the shine of the real lips */
private const val LIP_FS = HEAD + """
uniform sampler2D uS; uniform sampler2D uM; uniform vec4 uColor; varying vec2 vT; varying float vA;
const vec3 L = vec3(0.299, 0.587, 0.114);
void main() {
  vec3 c = texture2D(uS, vT).rgb; vec3 m = texture2D(uM, vT).rgb;
  float lm = max(dot(m, L), 0.04);
  float r = clamp(dot(c, L) / lm, 0.25, 2.0);
  float fac = mix(1.0, lm / 0.55, 0.45);
  vec3 t = uColor.rgb * pow(r, 0.95) * fac;
  t += vec3(1.0, 0.94, 0.92) * smoothstep(1.12, 1.75, r) * 0.34 * fac;
  gl_FragColor = vec4(clamp(t, 0.0, 1.0), vA * uColor.a);
}"""

/** blush (uKind 0), eye shadow (1), light (2): the colour follows the tone of the skin under it */
private const val SKIN_FS = HEAD + """
uniform sampler2D uM; uniform vec4 uColor; uniform float uKind; uniform float uShimmer; uniform float uSize;
varying vec2 vT; varying float vA; varying vec2 vPx;
float hash(vec2 p) { p = fract(p * vec2(0.1031, 0.1030)); p += dot(p, p.yx + 33.33); return fract((p.x + p.y) * p.x); }
void main() {
  vec3 m = texture2D(uM, vT).rgb; float l = dot(m, vec3(0.299, 0.587, 0.114));
  float a = vA * vA * (3.0 - 2.0 * vA);
  vec3 t;
  if (uKind < 0.5) { a = vA * vA * (1.5 - 0.5 * vA); t = mix(m * mix(vec3(1.0), uColor.rgb * 1.35, 0.75), uColor.rgb, 0.30); }
  else if (uKind < 1.5) {
    a = vA * (0.5 + 0.5 * vA);
    t = uColor.rgb * (0.36 + 0.92 * l);
    float s = hash(floor(vPx / uSize));
    t += vec3(1.0, 0.93, 0.80) * (0.12 * vA + 0.40 * smoothstep(0.93, 1.0, s)) * uShimmer * (0.35 + 0.8 * l);
  }
  else t = min(m * 1.30 + 0.07, vec3(1.0));
  gl_FragColor = vec4(clamp(t, 0.0, 1.0), a * uColor.a);
}"""

/** hides: big soft (uSoft 1) or hard squares made from the 1/16 picture; the face cannot be brought back from them */
private const val HIDE_FS = HEAD + """
uniform sampler2D uL; uniform vec2 uCell; uniform vec2 uOrg; uniform float uSoft; uniform float uAlpha; varying vec2 vT; varying float vA;
vec3 cell(vec2 g) {
  vec2 c = (g + 0.5) * uCell + uOrg; vec2 q = uCell * 0.25;
  return 0.25 * (texture2D(uL, c + q).rgb + texture2D(uL, c - q).rgb + texture2D(uL, c + vec2(q.x, -q.y)).rgb + texture2D(uL, c + vec2(-q.x, q.y)).rgb);
}
void main() {
  vec2 g = (vT - uOrg) / uCell; vec3 c;
  if (uSoft < 0.5) c = cell(floor(g));
  else {
    vec2 b = floor(g - 0.5); vec2 f = g - 0.5 - b; f = f * f * (3.0 - 2.0 * f);
    c = mix(mix(cell(b), cell(b + vec2(1.0, 0.0)), f.x), mix(cell(b + vec2(0.0, 1.0)), cell(b + vec2(1.0, 1.0)), f.x), f.y);
  }
  gl_FragColor = vec4(c, vA * uAlpha);
}"""

private const val SPRITE_FS = HEAD + """
uniform sampler2D uS; uniform float uAlpha; uniform float uGain; varying vec2 vT;
void main() { vec4 c = texture2D(uS, vT); gl_FragColor = vec4(min(c.rgb * uGain, vec3(c.a)), c.a) * uAlpha; }"""

class GlamGlException(message: String) : RuntimeException(message)

class GlProgram(vs: String, fs: String) {
    val id: Int
    private val u = HashMap<String, Int>(); private val a = HashMap<String, Int>()
    init {
        val v = shader(GLES20.GL_VERTEX_SHADER, vs); val f = shader(GLES20.GL_FRAGMENT_SHADER, fs)
        id = GLES20.glCreateProgram()
        GLES20.glAttachShader(id, v); GLES20.glAttachShader(id, f); GLES20.glLinkProgram(id)
        val ok = IntArray(1); GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) throw GlamGlException("link: " + GLES20.glGetProgramInfoLog(id))
        GLES20.glDeleteShader(v); GLES20.glDeleteShader(f)
    }
    private fun shader(kind: Int, src: String): Int {
        val s = GLES20.glCreateShader(kind); GLES20.glShaderSource(s, src.trimStart()); GLES20.glCompileShader(s)
        val ok = IntArray(1); GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) throw GlamGlException("shader: " + GLES20.glGetShaderInfoLog(s))
        return s
    }
    fun use() = GLES20.glUseProgram(id)
    fun loc(n: String) = u.getOrPut(n) { GLES20.glGetUniformLocation(id, n) }
    fun attr(n: String) = a.getOrPut(n) { GLES20.glGetAttribLocation(id, n) }
    fun f(n: String, v: Float) = GLES20.glUniform1f(loc(n), v)
    fun f2(n: String, x: Float, y: Float) = GLES20.glUniform2f(loc(n), x, y)
    fun f3(n: String, v: FloatArray) = GLES20.glUniform3f(loc(n), v[0], v[1], v[2])
    fun f4(n: String, x: Float, y: Float, z: Float, w: Float) = GLES20.glUniform4f(loc(n), x, y, z, w)
    fun color(n: String, rgb: Int, alpha: Float) = GLES20.glUniform4f(loc(n), ((rgb shr 16) and 255) / 255f, ((rgb shr 8) and 255) / 255f, (rgb and 255) / 255f, alpha)
    fun tex(n: String, unit: Int, texture: Int, target: Int = GLES20.GL_TEXTURE_2D) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit); GLES20.glBindTexture(target, texture); GLES20.glUniform1i(loc(n), unit)
    }
    fun release() = GLES20.glDeleteProgram(id)
}

/** A picture on the graphics chip that can be drawn into. */
class GlPicture(val w: Int, val h: Int) {
    val tex: Int; val fbo: Int
    init {
        val t = IntArray(1); GLES20.glGenTextures(1, t, 0); tex = t[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        for ((k, v) in listOf(GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE))
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, k, v)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        val f = IntArray(1); GLES20.glGenFramebuffers(1, f, 0); fbo = f[0]
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tex, 0)
        val st = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER)
        if (st != GLES20.GL_FRAMEBUFFER_COMPLETE) throw GlamGlException("picture $w x $h: $st")
    }
    fun into() { GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo); GLES20.glViewport(0, 0, w, h) }
    fun release() { GLES20.glDeleteFramebuffers(1, intArrayOf(fbo), 0); GLES20.glDeleteTextures(1, intArrayOf(tex), 0) }
}

/** What is known about the faces of one picture. */
class FaceFrame(
    /** 468 points for every face, in pixels of the upright picture */
    val faces: List<FloatArray>,
    /** places where a face was a moment ago but is not found now: they stay hidden */
    val stale: List<FaceGeometry.Cover> = emptyList(),
    /** 1 = the whole picture is hidden (no face found: nothing may be seen by mistake), 0 = only the faces */
    val veil: Float = 0f
)

class GlamRenderer(private val art: (String) -> Bitmap) {
    private val oes by lazy { GlProgram(OES_VS, OES_FS) }
    private val oesLight by lazy { GlProgram(QUAD_VS, OES_LIGHT_FS) }
    private val pictureLight by lazy { GlProgram(QUAD_VS, LIGHT_FS) }
    private val copy = GlProgram(QUAD_VS, COPY_FS)
    private val down = GlProgram(QUAD_VS, DOWN_FS)
    private val blur = GlProgram(QUAD_VS, BLUR_FS)
    private val detail = GlProgram(QUAD_VS, DETAIL_FS)
    private val beauty = GlProgram(QUAD_VS, BEAUTY_FS)
    private val flat = GlProgram(TRI_VS, FLAT_FS)
    private val lip = GlProgram(TRI_VS, LIP_FS)
    private val skin = GlProgram(TRI_VS, SKIN_FS)
    private val hide = GlProgram(TRI_VS, HIDE_FS)
    private val sprite = GlProgram(QUAD_VS, SPRITE_FS)
    private val weight = GlProgram(QUAD_VS, WEIGHT_FS)
    private val eye = GlProgram(TRI_VS, EYE_FS)
    private val conceal = GlProgram(TRI_VS, CONCEAL_FS)
    private val tint = GlProgram(TRI_VS, TINT_FS)
    private val finish by lazy { GlProgram(FINISH_VS, FINISH_FS) }
    private val trail by lazy { GlProgram(QUAD_VS, TRAIL_FS) }
    private val all = listOf(copy, down, blur, detail, beauty, flat, lip, skin, hide, sprite, weight, eye, conceal, tint)

    private var quarter: GlPicture? = null; private var mean: GlPicture? = null; private var tmp: GlPicture? = null
    private var det: GlPicture? = null; private var tiny: GlPicture? = null; private var look: GlPicture? = null
    // skin mask (1/4), wide skin tone and soft copy (1/8), the picture before the colours (full size), trails (1/2)
    private var mask: GlPicture? = null; private var wide: GlPicture? = null; private var eighth: GlPicture? = null; private var soft: GlPicture? = null; private var whole: GlPicture? = null; private var stage: GlPicture? = null
    private var now: GlPicture? = null; private var echo: GlPicture? = null; private var echoOld: GlPicture? = null; private var echoAt = 0L
    private var curveOf: LookFilter? = null; private var curve = 0; private var curveCalm = 0f
    /** at which ear the flower is, for each face, and since when */
    private class Ear { var left = true; var since = -1L }
    private val ears = List(4) { Ear() }

    /** the tone of this person's skin (r, g, b 0..1), found by whoever looks for the faces */
    var tone: FloatArray = FaceGeometry.TONE
    private var bytes: ByteBuffer? = null

    private var fb: FloatBuffer = floats(4096)
    private val sprites = HashMap<String, IntArray>()               // texture, width, height
    private val left = Swing(); private val right = Swing()

    private fun floats(n: Int): FloatBuffer = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private fun load(v: FloatArray, n: Int): FloatBuffer {
        if (fb.capacity() < n) fb = floats(n * 2)
        fb.clear(); fb.put(v, 0, n); fb.position(0); return fb
    }

    private val full = floatArrayOf(-1f, -1f, 0f, 0f, 1f, -1f, 1f, 0f, -1f, 1f, 0f, 1f, 1f, 1f, 1f, 1f)

    /** four corners: x, y, u, v */
    private fun quad(p: GlProgram, v: FloatArray = full, corners: Int = 4) {
        val b = load(v, corners * 4); val a = p.attr("aPos"); val t = p.attr("aTex")
        b.position(0); GLES20.glEnableVertexAttribArray(a); GLES20.glVertexAttribPointer(a, 2, GLES20.GL_FLOAT, false, 16, b)
        b.position(2); GLES20.glEnableVertexAttribArray(t); GLES20.glVertexAttribPointer(t, 2, GLES20.GL_FLOAT, false, 16, b)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, corners)
        GLES20.glDisableVertexAttribArray(a); GLES20.glDisableVertexAttribArray(t)
    }

    private fun tris(p: GlProgram, t: Tris, map: FloatArray) {
        if (t.vertices == 0) return
        val b = load(t.v, t.n); val a = p.attr("aV")
        GLES20.glUniformMatrix3fv(p.loc("uMap"), 1, false, map, 0)
        GLES20.glEnableVertexAttribArray(a); GLES20.glVertexAttribPointer(a, 3, GLES20.GL_FLOAT, false, 12, b)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, t.vertices)
        GLES20.glDisableVertexAttribArray(a)
    }

    /**
     * The camera's own texture -> [to], turned the way the camera library wants it. [light] = how much light it gets (1 = as it is), [quiet] and [keep] = how
     * much noise goes (see [Light]), [before] = the picture that was made before this one.
     */
    fun fromCamera(texture: Int, matrix: FloatArray, to: GlPicture, light: Float = 1f, quiet: Float = 0f, keep: Float = 0f, before: GlPicture? = null) {
        val much = light > 1.01f || quiet > .02f
        val p = if (much) oesLight else oes
        to.into(); GLES20.glDisable(GLES20.GL_BLEND); p.use(); p.tex("uS", 0, texture, GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
        GLES20.glUniformMatrix4fv(p.loc("uTex"), 1, false, matrix, 0)
        if (much) lightUp(p, to, light, quiet, keep, before)
        quad(p)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)
    }
    /** the same for a normal picture (a photo, a test) */
    fun lit(src: GlPicture, to: GlPicture, light: Float, quiet: Float, keep: Float = 0f, before: GlPicture? = null) {
        to.into(); GLES20.glDisable(GLES20.GL_BLEND); val p = pictureLight; p.use(); p.tex("uS", 0, src.tex)
        GLES20.glUniformMatrix4fv(p.loc("uTex"), 1, false, SAME, 0); lightUp(p, to, light, quiet, keep, before); quad(p)
    }
    private fun lightUp(p: GlProgram, to: GlPicture, light: Float, quiet: Float, keep: Float, before: GlPicture?) {
        // the noise of a phone's camera is about as big in every size of picture that is made here: a full-hd picture is the measure
        val k = (minOf(to.w, to.h) / 1080f).coerceIn(.6f, 2.2f); val old = before?.takeIf { it !== to && it.w == to.w && it.h == to.h }
        p.f("uLight", light); p.f("uQuiet", quiet); p.f("uKeep", if (old == null) 0f else keep); p.f2("uPx", k / to.w, 0f); p.f2("uPy", 0f, k / to.h)
        p.tex("uP", 1, (old ?: quarter ?: to).tex)
        if (old == null && quarter == null) { GLES20.glActiveTexture(GLES20.GL_TEXTURE1); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0) }
    }

    /** The small upright picture in which the face is searched: RGBA bytes, first row = top. [w] and [h] are the size of that picture. */
    fun smallUpright(src: GlPicture, turn: Int, w: Int, h: Int): ByteBuffer {
        val p = look?.takeIf { it.w == w && it.h == h } ?: GlPicture(w, h).also { look?.release(); look = it }
        val sideways = turn % 180 != 0
        val uw = if (sideways) src.h else src.w; val uh = if (sideways) src.w else src.h
        val m = uprightToGl(turn, src.w, src.h)
        val v = FloatArray(16); var i = 0
        for (ny in floatArrayOf(-1f, 1f)) for (nx in floatArrayOf(-1f, 1f)) {     // y = -1 is read first, so it is the top row
            val x = (nx + 1f) / 2f * uw; val y = (ny + 1f) / 2f * uh
            val gx = m[0] * x + m[3] * y + m[6]; val gy = m[1] * x + m[4] * y + m[7]
            v[i++] = nx; v[i++] = ny; v[i++] = gx * .5f + .5f; v[i++] = gy * .5f + .5f
        }
        p.into(); GLES20.glDisable(GLES20.GL_BLEND)
        // the mean of a few pixels, so small faces stay clear
        down.use(); down.tex("uS", 0, src.tex); down.f2("uPx", .25f * src.w / (if (sideways) h else w) / src.w, .25f * src.h / (if (sideways) w else h) / src.h)
        quad(down, v)
        val b = bytes?.takeIf { it.capacity() == w * h * 4 } ?: ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder()).also { bytes = it }
        b.clear(); GLES20.glPixelStorei(GLES20.GL_PACK_ALIGNMENT, 4)
        GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, b); b.position(0)
        return b
    }

    /** the small copy is a quarter of the picture; an eighth when a face is very large (photos), so the skin is worked on in the same measure */
    private var part = 4
    private var before: GlPicture? = null

    private fun sized(src: GlPicture, face: Float) {
        part = if (face > 1000f) 8 else 4
        val qw = maxOf(2, src.w / part); val qh = maxOf(2, src.h / part)
        if (quarter?.w == qw && quarter?.h == qh) return
        releasePictures()
        quarter = GlPicture(qw, qh); mean = GlPicture(qw, qh); tmp = GlPicture(qw, qh); det = GlPicture(qw, qh); mask = GlPicture(qw, qh)
        val ew = maxOf(2, qw / 2); val eh = maxOf(2, qh / 2)
        wide = GlPicture(ew, eh); eighth = GlPicture(ew, eh); soft = GlPicture(ew, eh); whole = GlPicture(ew, eh)
        tiny = GlPicture(maxOf(2, qw / 4), maxOf(2, qh / 4))
    }

    private fun blend(on: Boolean) {
        if (on) {
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFuncSeparate(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA, GLES20.GL_ZERO, GLES20.GL_ONE)
        } else GLES20.glDisable(GLES20.GL_BLEND)
    }

    /**
     * Draws [src] with everything the user chose. A target is called right before the finished picture is drawn: it must bind the screen
     * or the video and set its size; [after] is called when that target is finished.
     */
    fun draw(src: GlPicture, turn: Int, frame: FaceFrame, s: GlamSettings, timeNs: Long, targets: List<() -> Unit>, after: (Int) -> Unit = {}) {
        val fx = s.filter; val some = frame.faces.isNotEmpty(); val hiding = s.hiding
        val colours = (!fx.none && s.filterMix > .01f) || (!hiding && some && s.bright != .5f)
        if (!colours && frame.veil <= 0f && frame.stale.isEmpty() && (s.plain || !some)) { targets.forEachIndexed { i, t -> t(); plain(src); after(i) }; return }
        val size = if (some) frame.faces.maxOf { Pose(it).w } else 0f
        sized(src, size)
        val map = uprightToGl(turn, src.w, src.h)
        val q = quarter!!; val m = mean!!; val t = tmp!!; val d = det!!; val k = mask!!
        // small copy of the picture; its alpha = where the skin of a face can be
        blend(false); shrink(src, q)
        if (hiding || frame.veil > 0f) {
            tiny!!.into(); down.use(); down.tex("uS", 0, q.tex); down.f2("uPx", 1f / q.w, 1f / q.h); quad(down)
        }
        val skin = !hiding && some
        if (skin) {
            q.into(); GLES20.glColorMask(false, false, false, true); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT); flat.use()
            GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFuncSeparate(GLES20.GL_ONE, GLES20.GL_ZERO, GLES20.GL_ONE, GLES20.GL_ZERO)
            for (f in frame.faces) { t0.clear(); FaceGeometry.neck(f, t0); flat.color("uColor", 0xFFFFFF, .75f); tris(flat, t0, map) }
            for (f in frame.faces) {
                t0.clear(); FaceGeometry.wholeFace(f, t0); flat.color("uColor", 0xFFFFFF, 1f); tris(flat, t0, map)
                t0.clear(); FaceGeometry.features(f, t0); flat.color("uColor", 0xFFFFFF, 0f); tris(flat, t0, map)
            }
            blend(false); GLES20.glColorMask(true, true, true, true)
            val step = (size / part * .0115f).coerceIn(.45f, 2.6f)
            blur(q, t, m, step)
            t.into(); detail.use(); detail.tex("uS", 0, q.tex); detail.tex("uM", 1, m.tex); quad(detail); blur(t, k, d, step)
            // the tone of the skin in a wide circle, only from real skin
            val e = eighth!!; val w = wide!!; val far = (size / part / 2f * .030f).coerceIn(.6f, 3.5f)
            e.into(); weight.use(); weight.tex("uS", 0, q.tex); weight.f3("uTone", tone); quad(weight); blur(e, soft!!, w, far); blur(w, e, w, far)
            // and the middle of the whole face
            blur(w, e, whole!!, far * 2.6f); blur(whole!!, e, whole!!, far * 3.4f)
            t.into(); weight.use(); weight.tex("uS", 0, q.tex); weight.f3("uTone", tone); quad(weight); blur(t, q, k, step * .8f)
        } else if (colours) clear(k)
        if (!colours) { targets.forEachIndexed { i, target -> target(); people(src, map, frame, s, timeNs); after(i) }; blend(false); return }

        val st = stage?.takeIf { it.w == src.w && it.h == src.h } ?: GlPicture(src.w, src.h).also { stage?.release(); stage = it }
        st.into(); people(src, map, frame, s, timeNs); blend(false)
        // a soft copy for glow; its alpha = where the heads are
        shrink(st, q)
        GLES20.glColorMask(false, false, false, true); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT); flat.use(); flat.color("uColor", 0xFFFFFF, 1f)
        for (f in frame.faces) { t0.clear(); FaceGeometry.head(f, t0); tris(flat, t0, map) }
        GLES20.glColorMask(true, true, true, true)
        val e = eighth!!; val g = soft!!; val wide = minOf(src.w, src.h) / part / 2f * .020f * fx.radius
        e.into(); blur.use(); blur.tex("uS", 0, q.tex); blur.f2("uStep", .6f / q.w, 0f); quad(blur)
        blur(e, this.wide!!, g, wide); blur(g, this.wide!!, g, wide)

        val time = (timeNs % 600_000_000_000L) / 1e9f
        var old = st.tex
        if (fx.trail > 0f) {
            val hw = src.w / 2; val hh = src.h / 2
            if (now?.w != hw || now?.h != hh) { listOf(now, echo, echoOld).forEach { it?.release() }; now = GlPicture(hw, hh); echo = GlPicture(hw, hh); echoOld = GlPicture(hw, hh); echoAt = 0L }
            now!!.into(); finish(st, turn, s, time, st.tex, 0f)
            val gap = timeNs - echoAt; val keep = if (echoAt == 0L || gap < 0 || gap > 600_000_000L) 0f else .80f
            if (gap != 0L || echoAt == 0L) { val x = echo; echo = echoOld; echoOld = x }
            echo!!.into(); trail.use(); trail.tex("uS", 0, now!!.tex); trail.tex("uE", 1, echoOld!!.tex); trail.f("uKeep", keep); quad(trail)
            echoAt = timeNs; old = echo!!.tex
        }
        targets.forEachIndexed { i, target -> target(); finish(st, turn, s, time, old, fx.trail); after(i) }
        blend(false)
    }

    /** [from] in the size of [to] (a quarter or an eighth), every pixel the mean of what it covers */
    private fun shrink(from: GlPicture, to: GlPicture) {
        var s = from
        if (part == 8) { val w = from.w / 4; val h = from.h / 4; s = before?.takeIf { it.w == w && it.h == h } ?: GlPicture(w, h).also { before?.release(); before = it }; clear(s); down.use(); down.tex("uS", 0, from.tex); down.f2("uPx", 1f / from.w, 1f / from.h); quad(down) }
        val k = if (part == 8) .5f else 1f
        clear(to); down.use(); down.tex("uS", 0, s.tex); down.f2("uPx", k / s.w, k / s.h); quad(down)
    }

    private fun clear(p: GlPicture) { p.into(); GLES20.glClearColor(0f, 0f, 0f, 0f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT) }

    /** the people in the picture, still without the colours of the filter */
    private fun people(src: GlPicture, map: FloatArray, frame: FaceFrame, s: GlamSettings, timeNs: Long) {
        blend(false)
        if (s.hiding || frame.veil > 0f) { plain(src); hidden(src, map, frame, s); return }
        if (frame.faces.isEmpty() || (s.smooth <= 0f && s.filter.none)) plain(src) else {
            beauty.use(); beauty.tex("uS", 0, src.tex); beauty.tex("uM", 1, mean!!.tex); beauty.tex("uD", 2, det!!.tex); beauty.tex("uW", 3, wide!!.tex); beauty.tex("uK", 4, mask!!.tex); beauty.tex("uF", 5, whole!!.tex); beauty.f2("uSoft", .70f / mean!!.w, .70f / mean!!.h); beauty.f("uLevel", (s.smooth * 1.30f).coerceAtMost(.90f))
            beauty.f("uSmooth", s.smooth); beauty.f("uEven", s.smooth * .30f); beauty.f("uCrisp", if (s.filter.none) 0f else s.filter.crisp * (1f - dim))
            // in a dark room the finest lines on the skin are only noise
            beauty.f("uPores", .55f * (1f - .80f * dim)); quad(beauty)
        }
        for ((i, f) in frame.faces.withIndex()) { natural(src, map, f, s); glam(src, map, f, s, timeNs, i == 0); worn(map, f, s, timeNs, ears[i.coerceAtMost(3)]) }
    }

    /** what a filter does to the face itself: rested eyes, a little colour in the lips and cheeks; no make-up that can be seen as such */
    private fun natural(src: GlPicture, map: FloatArray, f: FloatArray, s: GlamSettings) {
        val fx = s.filter; if (fx.none) return
        val power = s.filterMix * s.makeup.coerceAtMost(1f); if (power <= .01f) return
        blend(true)
        t0.clear(); FaceGeometry.underEyes(f, t0); conceal.use(); conceal.tex("uS", 0, src.tex); conceal.tex("uM", 1, mean!!.tex); conceal.tex("uW", 2, wide!!.tex); conceal.f("uAlpha", .30f * power); tris(conceal, t0, map)
        t0.clear(); FaceGeometry.eyes(f, t0); eye.use(); eye.tex("uS", 0, src.tex); eye.tex("uM", 1, mean!!.tex); eye.f("uAlpha", .70f * power); tris(eye, t0, map)
        if (fx.blushA > 0f && s.look.blushA <= 0f) {
            t0.clear(); FaceGeometry.blush(f, t0); skin.use(); skin.tex("uM", 0, mean!!.tex); skin.color("uColor", fx.blush, fx.blushA * power); skin.f("uKind", 0f); skin.f("uShimmer", 0f); skin.f("uSize", 1f); tris(skin, t0, map)
        }
        if (fx.lipA > 0f && s.lipStrength <= .01f) { t0.clear(); FaceGeometry.lips(f, t0); tint.use(); tint.tex("uS", 0, src.tex); tint.color("uColor", fx.lip, fx.lipA * power); tris(tint, t0, map) }
    }

    /** a flower at the ear, glasses */
    private fun worn(map: FloatArray, f: FloatArray, s: GlamSettings, timeNs: Long, ear: Ear) {
        s.filter.flower?.let {
            // always at the ear that can be seen; when the head turns far enough it grows at the other one
            val turned = Pose(f).rz; val left = if (turned < -.17f) false else if (turned > .17f) true else ear.left
            if (left != ear.left || ear.since < 0 || timeNs < ear.since) { ear.since = if (ear.since < 0 || timeNs < ear.since) timeNs - 1_000_000_000L else timeNs; ear.left = left }
            val g = ((timeNs - ear.since) / 260_000_000f).coerceIn(0f, 1f)
            put(it, FaceGeometry.flower(f, aspect(it), left, g * (2f - g)), map)
        }
        s.filter.glasses?.let { id ->
            val v = FaceGeometry.glasses(f, aspect(id)); val n = v.size / 4
            for (i in 0 until n) { val x = v[4 * i]; val y = v[4 * i + 1]; v[4 * i] = map[0] * x + map[3] * y + map[6]; v[4 * i + 1] = map[1] * x + map[4] * y + map[7] }
            GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFuncSeparate(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA, GLES20.GL_ZERO, GLES20.GL_ONE)
            sprite.use(); sprite.tex("uS", 0, texture(id)[0]); sprite.f("uAlpha", 1f); sprite.f("uGain", gain()); quad(sprite, v, n)
            blend(true)
        }
    }

    /** 0..1: the picture is noisy (a dark room) */
    var dim = 0f

    /** colours, light on the skin, glow, leaks, grain: [st] -> the target that is bound now */
    private fun finish(st: GlPicture, turn: Int, s: GlamSettings, time: Float, old: Int, trails: Float) {
        val x = s.filter; val sideways = turn % 180 != 0; val p = finish
        // how bright is this skin already? (his or her own skin and the light together)
        val calm = smooth01((.299f * tone[0] + .587f * tone[1] + .114f * tone[2] - .60f) / .22f)
        blend(false); p.use()
        p.tex("uS", 0, st.tex); p.tex("uG", 1, soft!!.tex); p.tex("uK", 2, mask!!.tex); p.tex("uC", 3, curves(x, calm)); p.tex("uE", 4, old)
        // a picture of a dark room has noise: it is not made sharp
        val fine = (minOf(st.w, st.h) / 1080f).coerceIn(.72f, 2.4f) * 1.25f; p.f3("uSharp", floatArrayOf(if (x.none) 0f else x.sharp * s.filterMix * (1f - .75f * dim), fine / st.w, fine / st.h))
        GLES20.glUniformMatrix3fv(p.loc("uUp"), 1, false, glToUpright(turn), 0)
        p.f("uMix", if (x.none) 1f else s.filterMix); p.f("uSat", x.saturation); val up = (x.skin[0] * (1f - calm) + (if (x.none) 0f else .15f) * calm + (s.bright - .5f) * .9f).coerceIn(-.6f, 1.4f); val own = skinOf(x, calm, up)
        p.f4("uSkin", up, own[1], own[2], own[3]); p.f("uSkinSat", own[4]); p.f("uShape", if (x.none) 0f else .22f); p.f("uMid", own[0])
        p.f4("uGlow", x.haze, x.bloom, x.pearl, trails); p.f4("uFilm", x.grain, x.gsize * (minOf(st.w, st.h) / 1080f).coerceAtLeast(.7f), x.vig, x.fade); p.f4("uLeak", x.leak, x.leakKind.toFloat(), 0f, 0f)
        p.color("uDots", x.dotRgb, x.dots.toFloat()); val who = x.dots > 0 && bodyKnown && bodyTex != 0; p.f("uBody", if (who) 1f else 0f); p.tex("uB", 5, if (who) bodyTex else soft!!.tex); p.f2("uSize", (if (sideways) st.h else st.w).toFloat(), (if (sideways) st.w else st.h).toFloat()); p.f("uTime", time)
        quad(p)
    }

    private var bodyTex = 0; private var bodyKnown = false
    /** where the person is in the upright picture: [w] x [h] bytes, first row = top; null = not known (then only the head is left out) */
    fun body(mask: ByteBuffer?, w: Int, h: Int) {
        bodyKnown = mask != null; if (mask == null) return
        if (bodyTex == 0) {
            val t = IntArray(1); GLES20.glGenTextures(1, t, 0); bodyTex = t[0]; GLES20.glActiveTexture(GLES20.GL_TEXTURE5); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bodyTex)
            for ((k, v) in listOf(GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE))
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, k, v)
        }
        mask.position(0); GLES20.glActiveTexture(GLES20.GL_TEXTURE5); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bodyTex); GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, w, h, 0, GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, mask); GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4)
    }

    /**
     * This person's skin in the colours of the filter: how light it is, and what must be done so that it stays his or her skin. The colours of a look are made for a mean
     * skin and light; on brown skin under a warm lamp they become orange. So its colour is only as strong ([LookFilter.full]) and as yellow ([LookFilter.warm]) as the
     * look allows, or as it really is: brown skin stays brown and never turns pink.
     * Answer: light, tone r g b, saturation.
     */
    private fun skinOf(x: LookFilter, calm: Float, up: Float): FloatArray {
        val c = x.curves(calm); fun at(v: Float, sh: Int) = ((c[(v * 255f).toInt().coerceIn(0, 255)] shr sh) and 255) / 255f
        val r = at(tone[0], 16); val g = at(tone[1], 8); val b = at(tone[2], 0); val y = .299f * r + .587f * g + .114f * b
        fun lit(v: Float) = 1f - Math.pow((1f - (y + (v - y) * x.saturation).coerceIn(0f, 1f)).toDouble(), 1.0 + up).toFloat()
        val lr = lit(r); val lg = lit(g); val lb = lit(b); val ly = .299f * lr + .587f * lg + .114f * lb; val mid = ly.coerceIn(.12f, .82f)
        var sat = x.skin[4]; val t = floatArrayOf(x.skin[1], x.skin[2], x.skin[3]); if (x.none) return floatArrayOf(mid, t[0], t[1], t[2], sat)
        fun now() = floatArrayOf((ly + (lr - ly) * sat) * t[0], (ly + (lg - ly) * sat) * t[1], (ly + (lb - ly) * sat) * t[2])
        var s = now(); val big = s[0] - s[2]; val own = tone[0] - tone[2]; val real = own > .02f && tone[0] > tone[1]
        if (s[0] > s[1] && big > .02f) {
            val yellow = (s[1] - s[2]) / big; val warm = maxOf(x.warm, if (real) ((tone[1] - tone[2]) / own * .92f).coerceIn(0f, .5f) else 0f)
            if (yellow > warm) { val y0 = .299f * s[0] + .587f * s[1] + .114f * s[2]; val g1 = s[2] + warm * big; t[1] *= g1 / s[1]; val k = y0 / (y0 + .587f * (g1 - s[1])); for (i in 0..2) t[i] *= k; s = now() }
            val full = (s[0] - s[2]) / s[0].coerceAtLeast(.05f); val most = maxOf(x.full, if (real) (own / tone[0] * .92f).coerceIn(0f, .56f) else 0f); if (full > most) sat *= most / full
        }
        return floatArrayOf(mid, t[0], t[1], t[2], sat)
    }

    private fun curves(x: LookFilter, calm: Float): Int {
        if (curveOf === x && curve != 0 && kotlin.math.abs(calm - curveCalm) < .02f) return curve
        if (curve == 0) {
            val t = IntArray(1); GLES20.glGenTextures(1, t, 0); curve = t[0]; GLES20.glActiveTexture(GLES20.GL_TEXTURE3); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, curve)
            for ((k, v) in listOf(GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE))
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, k, v)
        }
        val b = ByteBuffer.allocateDirect(256 * 4).order(ByteOrder.nativeOrder()); for (c in x.curves(calm)) { b.put((c shr 16).toByte()); b.put((c shr 8).toByte()); b.put(c.toByte()); b.put(-1) }; b.position(0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE3); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, curve)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 256, 1, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, b)
        curveOf = x; curveCalm = calm; return curve
    }

    /** a picture of the camera as it came (no effect), upright, as a bitmap; [flip] = left and right change places */
    fun upright(src: GlPicture, turn: Int, flip: Boolean): Bitmap {
        val sideways = turn % 180 != 0; val w = if (sideways) src.h else src.w; val h = if (sideways) src.w else src.h; val p = GlPicture(w, h)
        try {
            val m = uprightToGl(turn, src.w, src.h); val v = FloatArray(16); var i = 0
            for (ny in floatArrayOf(-1f, 1f)) for (nx in floatArrayOf(-1f, 1f)) {          // y = -1 is read first, so it is the top row
                val x = (if (flip) 1f - nx else nx + 1f) / 2f * w; val y = (ny + 1f) / 2f * h
                v[i++] = nx; v[i++] = ny; v[i++] = (m[0] * x + m[3] * y + m[6]) * .5f + .5f; v[i++] = (m[1] * x + m[4] * y + m[7]) * .5f + .5f
            }
            p.into(); blend(false); copy.use(); copy.tex("uS", 0, src.tex); quad(copy, v)
            return pixels(p)
        } finally { p.release() }
    }

    /** a bitmap as a picture that stands upright (turn 0) */
    fun fromBitmap(b: Bitmap): GlPicture {
        val t = IntArray(1); GLES20.glGenTextures(1, t, 0); GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0])
        for ((k, v) in listOf(GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE))
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, k, v)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0)
        val p = GlPicture(b.width, b.height); p.into(); blend(false); copy.use(); copy.tex("uS", 0, t[0])
        quad(copy, floatArrayOf(-1f, -1f, 0f, 1f, 1f, -1f, 1f, 1f, -1f, 1f, 0f, 0f, 1f, 1f, 1f, 0f))          // a bitmap begins at the top, OpenGL at the bottom
        GLES20.glDeleteTextures(1, t, 0); return p
    }

    /** the pixels of a picture; its first row becomes the top row */
    fun pixels(p: GlPicture): Bitmap {
        p.into(); val b = ByteBuffer.allocateDirect(p.w * p.h * 4).order(ByteOrder.nativeOrder()); GLES20.glPixelStorei(GLES20.GL_PACK_ALIGNMENT, 4)
        GLES20.glReadPixels(0, 0, p.w, p.h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, b); b.position(0)
        return Bitmap.createBitmap(p.w, p.h, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(b) }
    }

    private fun plain(src: GlPicture) { blend(false); copy.use(); copy.tex("uS", 0, src.tex); quad(copy) }

    private fun blur(from: GlPicture, between: GlPicture, to: GlPicture, step: Float) {
        blur.use(); between.into(); blur.tex("uS", 0, from.tex); blur.f2("uStep", step / from.w, 0f); quad(blur)
        to.into(); blur.tex("uS", 0, between.tex); blur.f2("uStep", 0f, step / from.h); quad(blur)
    }

    private val t0 = Tris(6000)
    private fun glam(src: GlPicture, map: FloatArray, f: FloatArray, s: GlamSettings, timeNs: Long, first: Boolean) {
        val k = s.look; val power = s.makeup; val w = Pose(f).w
        blend(true)
        fun skinLayer(kind: Float, rgb: Int, a: Float, shimmer: Float = 0f, make: (Tris) -> Unit) {
            if (a <= .01f) return
            t0.clear(); make(t0); skin.use(); skin.tex("uM", 0, mean!!.tex); skin.color("uColor", rgb, a); skin.f("uKind", kind)
            skin.f("uShimmer", shimmer); skin.f("uSize", (w / 210f).coerceIn(1f, 5f)); tris(skin, t0, map)
        }
        fun ink(rgb: Int, a: Float, make: (Tris) -> Unit) {
            if (a <= .01f) return
            t0.clear(); make(t0); flat.use(); flat.color("uColor", rgb, a); tris(flat, t0, map)
        }
        skinLayer(0f, k.blush, k.blushA * power * .98f) { FaceGeometry.blush(f, it) }
        skinLayer(2f, 0xFFFFFF, k.glow * power * .50f) { FaceGeometry.glow(f, it) }
        skinLayer(1f, k.shadow, k.shadowA * power, k.shimmer * power) { FaceGeometry.shadow(f, it) }
        ink(0x1A1012, .80f * power.coerceAtMost(1f)) { FaceGeometry.kajal(f, k.kajal, it) }
        ink(0x150D10, .90f * power.coerceAtMost(1f)) { FaceGeometry.liner(f, k.liner, k.wing, it) }
        ink(0x120B0D, .82f * power.coerceAtMost(1f)) { FaceGeometry.lashes(f, k.lashes, it) }
        if (s.lipStrength > .01f) {
            t0.clear(); FaceGeometry.lips(f, t0)
            lip.use(); lip.tex("uS", 0, src.tex); lip.tex("uM", 1, mean!!.tex); lip.color("uColor", s.lipRgb, s.lipStrength.coerceAtMost(1f)); tris(lip, t0, map)
        }
        val j = s.jewel
        j.ear?.let { id ->
            val a = aspect(id); val h = Pose(f).h
            for (l in booleanArrayOf(true, false)) {
                val swing = if (l) left else right
                val angle = if (first) swing.step(FaceGeometry.lobe(f, l)[0], h * .35f, timeNs) else 0f
                put(id, FaceGeometry.earring(f, l, angle, a), map)
            }
        }
        j.tikka?.let { put(it, FaceGeometry.tikka(f, aspect(it)), map) }
        j.nath?.let { put(it, FaceGeometry.nath(f, aspect(it)), map) }
    }

    private fun hidden(src: GlPicture, map: FloatArray, frame: FaceFrame, s: GlamSettings) {
        val covers = frame.faces.map { FaceGeometry.cover(it) } + frame.stale
        val soft = s.hide != HideStyle.MOSAIC
        fun cells(cell: Float, ox: Float, oy: Float, a: Float) {
            hide.use(); hide.tex("uL", 0, tiny!!.tex)
            hide.f2("uCell", cell / src.w, cell / src.h)
            hide.f2("uOrg", (map[0] * ox + map[3] * oy + map[6]) * .5f + .5f, (map[1] * ox + map[4] * oy + map[7]) * .5f + .5f)
            hide.f("uSoft", if (soft) 1f else 0f); hide.f("uAlpha", a)
        }
        blend(true)
        for (c in covers) {
            t0.clear(); FaceGeometry.coverTris(c, !soft, t0)
            cells(c.a * 2f / (if (soft) 5f else 7f), c.cx, c.cy, 1f); tris(hide, t0, map)
        }
        if (frame.veil > 0f) {
            val short = minOf(src.w, src.h).toFloat(); val big = 2f * maxOf(src.w, src.h)
            t0.clear(); t0.tri(-big, -big, 1f, big * 2, -big, 1f, -big, big * 2, 1f)
            cells(short / 7f, 0f, 0f, frame.veil.coerceIn(0f, 1f)); tris(hide, t0, map)
        }
        s.hide.sprite?.let { id ->
            for (f in frame.faces) put(id, FaceGeometry.mask(f, aspect(id), GlamArt.maskScale(id)), map)
        }
    }

    private fun texture(id: String): IntArray = sprites.getOrPut(id) {
        val b = art(id); val t = IntArray(1); GLES20.glGenTextures(1, t, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0); GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
        intArrayOf(t[0], b.width, b.height).also { b.recycle() }
    }
    private fun aspect(id: String): Float = texture(id).let { it[1] / it[2].toFloat() }

    /** flowers, glasses and jewellery are as bright as the face they are on: a shining flower in a dark room looks glued on */
    private fun gain(): Float = (.50f + .95f * (.299f * tone[0] + .587f * tone[1] + .114f * tone[2])).coerceIn(.62f, 1f)

    private fun put(id: String, q: FaceGeometry.Quad, map: FloatArray) {
        if (q.alpha <= .02f) return
        val v = FloatArray(16)
        for (i in 0..3) {                                          // top left, top right, bottom left, bottom right
            val x = q.p[2 * i]; val y = q.p[2 * i + 1]
            v[4 * i] = map[0] * x + map[3] * y + map[6]; v[4 * i + 1] = map[1] * x + map[4] * y + map[7]
            v[4 * i + 2] = (i % 2).toFloat(); v[4 * i + 3] = (i / 2).toFloat()
        }
        GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFuncSeparate(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA, GLES20.GL_ZERO, GLES20.GL_ONE)
        sprite.use(); sprite.tex("uS", 0, texture(id)[0]); sprite.f("uAlpha", q.alpha); sprite.f("uGain", gain()); quad(sprite, v)
        blend(true)
    }

    private fun releasePictures() {
        listOf(quarter, mean, tmp, det, tiny, mask, wide, eighth, soft, whole, stage, now, echo, echoOld, before).forEach { it?.release() }
        quarter = null; mean = null; tmp = null; det = null; tiny = null; mask = null; wide = null; eighth = null; soft = null; whole = null; stage = null; now = null; echo = null; echoOld = null; before = null; echoAt = 0L
    }

    fun release() {
        releasePictures(); look?.release(); look = null
        for (t in sprites.values) GLES20.glDeleteTextures(1, intArrayOf(t[0]), 0); sprites.clear()
        if (curve != 0) { GLES20.glDeleteTextures(1, intArrayOf(curve), 0); curve = 0; curveOf = null }
        if (bodyTex != 0) { GLES20.glDeleteTextures(1, intArrayOf(bodyTex), 0); bodyTex = 0; bodyKnown = false }
        all.forEach { it.release() }
    }

    private companion object { val SAME = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f) }
}
