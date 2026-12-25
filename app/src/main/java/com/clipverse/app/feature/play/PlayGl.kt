package com.clipverse.app.feature.play

import android.graphics.Bitmap
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import com.clipverse.app.feature.glam.GlPicture
import com.clipverse.app.feature.glam.GlProgram
import com.clipverse.app.feature.glam.HEAD
import com.clipverse.app.feature.glam.QUAD_VS
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.cos
import kotlin.math.sin

/*
 * Drawing tools of Catch It, One Roof and Living Shadow (OpenGL ES 2).
 * All pictures stand upright. Places are pixels from the top left corner, like everywhere else in Android; this file alone knows that
 * OpenGL counts from the bottom.
 */

private const val CAM_VS = """
attribute vec2 aPos; attribute vec2 aTex; uniform mat4 uTex; varying vec2 vT;
void main() { gl_Position = vec4(aPos, 0.0, 1.0); vT = (uTex * vec4(aTex, 0.0, 1.0)).xy; }"""

private const val CAM_FS = "#extension GL_OES_EGL_image_external : require\n" + HEAD + """
uniform samplerExternalOES uS; varying vec2 vT;
void main() { gl_FragColor = vec4(texture2D(uS, vT).rgb, 1.0); }"""

private const val COPY_FS = HEAD + """
uniform sampler2D uS; varying vec2 vT;
void main() { gl_FragColor = texture2D(uS, vT); }"""

private const val BLUR_FS = HEAD + """
uniform sampler2D uS; uniform vec2 uStep; varying vec2 vT;
void main() {
  vec4 c = texture2D(uS, vT) * 0.1964;
  c += (texture2D(uS, vT + uStep) + texture2D(uS, vT - uStep)) * 0.1746;
  c += (texture2D(uS, vT + 2.0 * uStep) + texture2D(uS, vT - 2.0 * uStep)) * 0.1210;
  c += (texture2D(uS, vT + 3.0 * uStep) + texture2D(uS, vT - 3.0 * uStep)) * 0.0676;
  c += (texture2D(uS, vT + 4.0 * uStep) + texture2D(uS, vT - 4.0 * uStep)) * 0.0386;
  gl_FragColor = c;
}"""

/** One cell of a sheet of pictures (colours already multiplied with their alpha), with the blur of a quick movement. vT = 0..1 inside the cell, y down. */
private const val CELL_FS = HEAD + """
uniform sampler2D uS; uniform vec4 uCell; uniform vec4 uCell2; uniform float uNext; uniform vec2 uMove; uniform float uZoom; uniform vec3 uTint; uniform float uAlpha; varying vec2 vT;
vec4 at(vec2 p, vec4 cell) { vec2 i = step(vec2(0.0), p) * step(p, vec2(1.0)); return texture2D(uS, cell.xy + cell.zw * clamp(p, 0.006, 0.994)) * i.x * i.y; }
void main() {
  vec4 c = vec4(0.0);
  for (int i = 0; i < 13; i++) {
    float k = (float(i) - 6.0) / 12.0; vec2 p = vT + uMove * k + (vT - 0.5) * uZoom * k;
    c += mix(at(p, uCell), at(p, uCell2), uNext);
  }
  c /= 13.0; gl_FragColor = vec4(c.rgb * uTint, c.a) * uAlpha;
}"""

/** the soft shadow of the same cell */
private const val SHADE_FS = HEAD + """
uniform sampler2D uS; uniform vec4 uCell; uniform float uSoft; uniform float uAlpha; varying vec2 vT;
float at(vec2 p) { vec2 i = step(vec2(0.0), p) * step(p, vec2(1.0)); return texture2D(uS, uCell.xy + uCell.zw * clamp(p, 0.006, 0.994)).a * i.x * i.y; }
void main() {
  float a = at(vT) * 2.0;
  for (int i = 0; i < 12; i++) { float w = float(i) * 0.5236; vec2 d = vec2(cos(w), sin(w)) * uSoft; a += at(vT + d) * 0.8 + at(vT + d * 0.5); }
  gl_FragColor = vec4(0.0, 0.0, 0.0, a / 23.6 * uAlpha);
}"""

/** a picture with its own alpha (colours already multiplied) */
private const val STICKER_FS = HEAD + """
uniform sampler2D uS; uniform float uAlpha; varying vec2 vT;
void main() { gl_FragColor = texture2D(uS, vT) * uAlpha; }"""

/** one colour over everything, a little lighter in the middle: what a thing looks like that covers the lens */
private const val COVER_FS = HEAD + """
uniform vec3 uC; uniform float uAlpha; varying vec2 vT;
void main() { vec2 d = (vT - vec2(0.42, 0.62)) * vec2(0.75, 1.0); gl_FragColor = vec4(uC * clamp(1.10 - 0.62 * dot(d, d), 0.0, 1.15), uAlpha); }"""

/**
 * The picture of the camera once more, only inside a thick line from A to B: fingers that lie in front of a thing. Near the edge of the line only
 * what has the colour of the finger is kept, so no wall is seen around it.
 */
private const val LIMB_FS = HEAD + """
uniform sampler2D uS; uniform vec2 uA; uniform vec2 uB; uniform float uR; uniform float uAlpha; uniform vec2 uSize; varying vec2 vT;
vec3 at(vec2 q) { return texture2D(uS, vec2(q.x / uSize.x, 1.0 - q.y / uSize.y)).rgb; }
void main() {
  vec2 p = vec2(vT.x, 1.0 - vT.y) * uSize; vec2 d = uB - uA; float k = clamp(dot(p - uA, d) / max(dot(d, d), 1.0), 0.0, 1.0);
  float r = length(p - uA - d * k) / uR; vec3 c = texture2D(uS, vT).rgb;
  vec3 e = c - (at(mix(uA, uB, 0.2)) + at(mix(uA, uB, 0.5)) + at(mix(uA, uB, 0.8))) / 3.0; float l = dot(e, vec3(0.299, 0.587, 0.114));
  float far = length(e - l) * 3.2 + max(l, -0.45 * l) * 1.1;
  gl_FragColor = vec4(c, (1.0 - smoothstep(0.86, 1.04, r)) * (1.0 - smoothstep(0.50, 0.80, r) * smoothstep(0.13, 0.26, far)) * uAlpha);
}"""

class PlayGl {
    private val cam by lazy { GlProgram(CAM_VS, CAM_FS) }
    val copy by lazy { GlProgram(QUAD_VS, COPY_FS) }
    private val blurP by lazy { GlProgram(QUAD_VS, BLUR_FS) }
    private val cellP by lazy { GlProgram(QUAD_VS, CELL_FS) }
    private val shadeP by lazy { GlProgram(QUAD_VS, SHADE_FS) }
    private val limbP by lazy { GlProgram(QUAD_VS, LIMB_FS) }
    private val stickP by lazy { GlProgram(QUAD_VS, STICKER_FS) }
    private val coverP by lazy { GlProgram(QUAD_VS, COVER_FS) }
    private val made = ArrayList<GlProgram>()
    /** a program of one scene, let go together with everything else */
    fun program(fs: String): GlProgram = GlProgram(QUAD_VS, fs).also { made += it }

    private var fb: FloatBuffer = floats(64)
    private fun floats(n: Int): FloatBuffer = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    /** four corners (x, y, u, v) as a strip; x and y in OpenGL's own measure */
    fun quad(p: GlProgram, v: FloatArray = FULL) {
        fb.clear(); fb.put(v, 0, 16); val a = p.attr("aPos"); val t = p.attr("aTex")
        fb.position(0); GLES20.glEnableVertexAttribArray(a); GLES20.glVertexAttribPointer(a, 2, GLES20.GL_FLOAT, false, 16, fb)
        fb.position(2); GLES20.glEnableVertexAttribArray(t); GLES20.glVertexAttribPointer(t, 2, GLES20.GL_FLOAT, false, 16, fb)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(a); GLES20.glDisableVertexAttribArray(t)
    }

    fun over() { GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFuncSeparate(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA, GLES20.GL_ZERO, GLES20.GL_ONE) }
    /** for colours that are already multiplied with their alpha */
    fun overPre() { GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFuncSeparate(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA, GLES20.GL_ZERO, GLES20.GL_ONE) }
    fun solid() = GLES20.glDisable(GLES20.GL_BLEND)

    /** The camera's texture ([w] x [h] as it stands upright) fills [to]; what is too much at the sides is cut off. */
    fun fromCamera(texture: Int, matrix: FloatArray, w: Int, h: Int, to: GlPicture) {
        to.into(); solid()
        val want = to.w / to.h.toFloat(); val have = w / h.toFloat(); val kx = if (have > want) want / have else 1f; val ky = if (have > want) 1f else have / want
        cam.use(); cam.tex("uS", 0, texture, GLES11Ext.GL_TEXTURE_EXTERNAL_OES); GLES20.glUniformMatrix4fv(cam.loc("uTex"), 1, false, matrix, 0)
        val l = .5f - kx / 2; val r = .5f + kx / 2; val b = .5f - ky / 2; val t = .5f + ky / 2
        quad(cam, floatArrayOf(-1f, -1f, l, b, 1f, -1f, r, b, -1f, 1f, l, t, 1f, 1f, r, t))
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)
    }

    /** one picture into the target that is bound now */
    fun show(tex: Int) { solid(); copy.use(); copy.tex("uS", 0, tex); quad(copy) }
    fun show(p: GlPicture) = show(p.tex)

    /** softens [from] into [to]; [tmp] and [to] have the same size; [step] in pixels of that size */
    fun blur(from: Int, tmp: GlPicture, to: GlPicture, step: Float, passes: Int = 1) {
        solid(); blurP.use(); var src = from
        repeat(passes) {
            tmp.into(); blurP.tex("uS", 0, src); blurP.f2("uStep", step / to.w, 0f); quad(blurP)
            to.into(); blurP.tex("uS", 0, tmp.tex); blurP.f2("uStep", 0f, step / to.h); quad(blurP); src = to.tex
        }
    }

    /** A turned square out of a picture: [n] x [n] RGBA bytes, first row = top. The middle ([cx], [cy]) and [size] are pixels, [angle] is clockwise. Outside the picture the edge goes on. */
    fun cut(from: GlPicture, cx: Float, cy: Float, size: Float, angle: Float, n: Int): ByteBuffer {
        val to = small.getOrPut(n) { GlPicture(n, n) }; val ca = cos(angle); val sa = sin(angle); val v = FloatArray(16); var i = 0
        for (ny in floatArrayOf(-1f, 1f)) for (nx in floatArrayOf(-1f, 1f)) {         // y = -1 is read first, so it is the top row
            val x = nx * size / 2; val y = ny * size / 2
            v[i++] = nx; v[i++] = ny; v[i++] = (cx + ca * x - sa * y) / from.w; v[i++] = 1f - (cy + sa * x + ca * y) / from.h
        }
        to.into(); solid(); copy.use(); copy.tex("uS", 0, from.tex); quad(copy, v)
        val b = bytes.getOrPut(n) { ByteBuffer.allocateDirect(n * n * 4).order(ByteOrder.nativeOrder()) }
        b.clear(); GLES20.glPixelStorei(GLES20.GL_PACK_ALIGNMENT, 4); GLES20.glReadPixels(0, 0, n, n, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, b); b.position(0); return b
    }
    /** the whole picture, smaller: [w] x [h] RGBA bytes, first row = top */
    fun small(from: GlPicture, w: Int, h: Int): ByteBuffer {
        val key = w * 10000 + h; val to = small.getOrPut(key) { GlPicture(w, h) }
        to.into(); solid(); copy.use(); copy.tex("uS", 0, from.tex); quad(copy, floatArrayOf(-1f, -1f, 0f, 1f, 1f, -1f, 1f, 1f, -1f, 1f, 0f, 0f, 1f, 1f, 1f, 0f))
        val b = bytes.getOrPut(key) { ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder()) }
        b.clear(); GLES20.glPixelStorei(GLES20.GL_PACK_ALIGNMENT, 4); GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, b); b.position(0); return b
    }
    private val small = HashMap<Int, GlPicture>(); private val bytes = HashMap<Int, ByteBuffer>()

    /** where a turned rectangle lies: middle, width and height in pixels, angle clockwise; [pad] = how much larger than the picture on it (0.5 = half a picture on every side) */
    private fun corners(w: Int, h: Int, cx: Float, cy: Float, pw: Float, ph: Float, angle: Float, pad: Float): FloatArray {
        val ca = cos(angle); val sa = sin(angle); val v = FloatArray(16); var i = 0; val e = 1f + 2f * pad
        for (ny in floatArrayOf(1f, -1f)) for (nx in floatArrayOf(-1f, 1f)) {
            val x = nx * pw / 2 * e; val y = ny * ph / 2 * e; val px = cx + ca * x - sa * y; val py = cy + sa * x + ca * y
            v[i++] = 2f * px / w - 1f; v[i++] = 1f - 2f * py / h; v[i++] = .5f + nx * .5f * e; v[i++] = .5f + ny * .5f * e
        }
        return v
    }

    /** How a cell of a sheet is drawn. All sizes in pixels of the picture it goes to. */
    class Cell(val sheet: Sheet, val turn: Float, val cx: Float, val cy: Float, val size: Float, val angle: Float, val alpha: Float = 1f,
               /** the way it goes while the shutter is open */ val dx: Float = 0f, val dy: Float = 0f, /** it comes closer: part of its size */ val zoom: Float = 0f, val tint: FloatArray = WHITE)

    /** draws into the picture that is bound now ([w] x [h]) */
    fun cell(c: Cell, w: Int, h: Int) {
        val s = c.sheet; val ca = cos(c.angle); val sa = sin(c.angle)
        // the movement as seen from the turned picture
        val mx = (c.dx * ca + c.dy * sa) / c.size; val my = (-c.dx * sa + c.dy * ca) / c.size
        val p = cellP; p.use(); overPre(); p.tex("uS", 0, s.tex)
        val n = s.count; val f = ((c.turn % 1f) + 1f) % 1f * n; val i = f.toInt() % n; val r = s.rect(i); val q = s.rect((i + 1) % n)
        // between two pictures of the turn: only when it is slow, a quick turn is blurred by itself
        p.f4("uCell", r[0], r[1], r[2], r[3]); p.f4("uCell2", q[0], q[1], q[2], q[3]); p.f("uNext", if (n < 2) 0f else (f - i).let { k -> if (k < .5f) 0f else 1f })
        p.f2("uMove", mx, my); p.f("uZoom", c.zoom); p.f3("uTint", c.tint); p.f("uAlpha", c.alpha)
        quad(p, corners(w, h, c.cx, c.cy, c.size, c.size, c.angle, .5f * (kotlin.math.abs(mx) + kotlin.math.abs(my) + c.zoom) + .01f)); solid()
    }
    fun shade(c: Cell, w: Int, h: Int, ox: Float, oy: Float, soft: Float, alpha: Float) {
        val s = c.sheet; val p = shadeP; p.use(); overPre(); p.tex("uS", 0, s.tex); val n = s.count; val r = s.rect((((c.turn % 1f) + 1f) % 1f * n + .5f).toInt() % n)
        p.f4("uCell", r[0], r[1], r[2], r[3]); p.f("uSoft", soft); p.f("uAlpha", alpha * c.alpha)
        quad(p, corners(w, h, c.cx + ox, c.cy + oy, c.size, c.size, c.angle, soft + .02f)); solid()
    }

    /** the camera's picture again inside thick lines: x1, y1, x2, y2, radius, alpha ... (so fingers lie in front) */
    fun limbs(from: GlPicture, w: Int, h: Int, lines: FloatArray) {
        val p = limbP; p.use(); over(); p.tex("uS", 0, from.tex); p.f2("uSize", w.toFloat(), h.toFloat())
        for (i in 0 until lines.size / 6) {
            val ax = lines[6 * i]; val ay = lines[6 * i + 1]; val bx = lines[6 * i + 2]; val by = lines[6 * i + 3]; val r = lines[6 * i + 4]; if (lines[6 * i + 5] < .02f) continue
            p.f2("uA", ax, ay); p.f2("uB", bx, by); p.f("uR", r); p.f("uAlpha", lines[6 * i + 5])
            val l = (minOf(ax, bx) - r - 2) / w; val t = (minOf(ay, by) - r - 2) / h; val rr = (maxOf(ax, bx) + r + 2) / w; val b = (maxOf(ay, by) + r + 2) / h
            quad(p, floatArrayOf(2 * l - 1, 1 - 2 * b, l, 1 - b, 2 * rr - 1, 1 - 2 * b, rr, 1 - b, 2 * l - 1, 1 - 2 * t, l, 1 - t, 2 * rr - 1, 1 - 2 * t, rr, 1 - t))
        }
        solid()
    }

    /** The whole picture [p] as a rectangle (left, top, right, bottom in pixels of the target, which is [w] x [h]). */
    fun rect(p: GlPicture, w: Int, h: Int, l: Float, t: Float, r: Float, b: Float) { solid(); copy.use(); copy.tex("uS", 0, p.tex); quad(copy, box(w, h, l, t, r, b, false)) }
    /** a bitmap's texture with its own alpha; [angle] clockwise around its middle */
    fun sticker(tex: Int, w: Int, h: Int, l: Float, t: Float, r: Float, b: Float, alpha: Float = 1f, angle: Float = 0f) {
        if (alpha <= .003f) return
        val p = stickP; p.use(); overPre(); p.tex("uS", 0, tex); p.f("uAlpha", alpha)
        quad(p, if (angle == 0f) box(w, h, l, t, r, b, true) else corners(w, h, (l + r) / 2, (t + b) / 2, r - l, b - t, angle, 0f)); solid()
    }
    /** one part of a texture (x, y, width, height as 0..1), turned */
    fun part(tex: Int, u: Float, v: Float, uw: Float, vh: Float, w: Int, h: Int, cx: Float, cy: Float, pw: Float, ph: Float, angle: Float, alpha: Float) {
        val p = stickP; p.use(); overPre(); p.tex("uS", 0, tex); p.f("uAlpha", alpha); val q = corners(w, h, cx, cy, pw, ph, angle, 0f)
        for (i in 0 until 4) { q[4 * i + 2] = u + uw * q[4 * i + 2]; q[4 * i + 3] = v + vh * q[4 * i + 3] }; quad(p, q); solid()
    }
    fun cover(color: Int, alpha: Float) {
        if (alpha <= .003f) return
        val p = coverP; p.use(); over(); p.f3("uC", floatArrayOf((color shr 16 and 255) / 255f, (color shr 8 and 255) / 255f, (color and 255) / 255f)); p.f("uAlpha", alpha); quad(p); solid()
    }
    /** corners of an upright rectangle; [top0] = the texture's first row is its top (bitmaps) */
    fun box(w: Int, h: Int, l: Float, t: Float, r: Float, b: Float, top0: Boolean): FloatArray {
        val x0 = 2 * l / w - 1; val x1 = 2 * r / w - 1; val y0 = 1 - 2 * b / h; val y1 = 1 - 2 * t / h; val lo = if (top0) 1f else 0f
        return floatArrayOf(x0, y0, 0f, lo, x1, y0, 1f, lo, x0, y1, 0f, 1f - lo, x1, y1, 1f, 1f - lo)
    }

    /** a bitmap as a texture: first row = v 0 */
    fun texture(b: Bitmap): Int {
        val t = IntArray(1); GLES20.glGenTextures(1, t, 0); GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0])
        for ((k, v) in listOf(GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE))
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, k, v)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0); textures += t[0]; return t[0]
    }
    fun drop(tex: Int) { if (textures.remove(tex)) GLES20.glDeleteTextures(1, intArrayOf(tex), 0) }
    private val textures = ArrayList<Int>()

    fun release() {
        runCatching { small.values.forEach { it.release() }; small.clear(); if (textures.isNotEmpty()) GLES20.glDeleteTextures(textures.size, textures.toIntArray(), 0); textures.clear(); made.forEach { it.release() }; made.clear() }
    }

    companion object {
        val FULL = floatArrayOf(-1f, -1f, 0f, 0f, 1f, -1f, 1f, 0f, -1f, 1f, 0f, 1f, 1f, 1f, 1f, 1f)
        val WHITE = floatArrayOf(1f, 1f, 1f)
    }
}

/** A sheet with the same thing seen from all sides ([cols] x [rows] cells), or one single picture. */
class Sheet(val tex: Int, val cols: Int, val rows: Int) {
    val count: Int get() = cols * rows
    /** place of a cell in the texture: x, y, width, height (0..1) */
    fun rect(i: Int): FloatArray { val w = 1f / cols; val h = 1f / rows; return floatArrayOf((i % cols) * w, (i / cols) * h, w, h) }
}
