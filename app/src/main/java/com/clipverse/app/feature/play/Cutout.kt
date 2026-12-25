package com.clipverse.app.feature.play

import android.graphics.Bitmap
import android.opengl.GLES20
import com.clipverse.app.feature.glam.GlPicture
import com.clipverse.app.feature.glam.GlProgram
import com.clipverse.app.feature.glam.HEAD
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.facemesh.FaceMeshDetection
import com.google.mlkit.vision.facemesh.FaceMeshDetector
import com.google.mlkit.vision.facemesh.FaceMeshDetectorOptions
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.Segmenter
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Where a person is in a picture: one number (0 = wall, 255 = person) for each of [w] x [h] places, first row = top. */
class PersonMask(val w: Int, val h: Int, val data: ByteArray, /** the face, in pixels of the 720 x 1280 picture; null = not known */ val face: FaceBox?) {
    /** how much of the picture is a person (0..1) */
    val part: Float by lazy { var n = 0; for (b in data) if (b < 0) n++; n / data.size.toFloat() }
}
class FaceBox(val cx: Float, val cy: Float, val w: Float, val h: Float) { fun to(o: FaceBox, k: Float) = FaceBox(cx + (o.cx - cx) * k, cy + (o.cy - cy) * k, w + (o.w - w) * k, h + (o.h - h) * k) }

/**
 * A picture of people on the wall, a television, somebody far behind: small pieces of the mask that lie apart from the person are taken away.
 * A hand next to the body stays, and so does a second person who sits next to the first one.
 */
internal class MaskTidy {
    private var label = ShortArray(0); private var row = IntArray(0); private var far = ByteArray(0); private val size = IntArray(MOST + 1); private val near = BooleanArray(MOST + 1)

    fun clean(d: ByteArray, w: Int, h: Int) {
        val n = w * h; if (d.size < n || n == 0) return; if (label.size != n) { label = ShortArray(n); row = IntArray(n); far = ByteArray(n) } else label.fill(0)
        var parts = 0
        for (s in 0 until n) if (label[s] == NONE && (d[s].toInt() and 255) > IN) {
            if (parts == MOST) break; parts++; val k = parts.toShort(); var a = 0; var top = 0; row[top++] = s; label[s] = k
            while (top > 0) {
                val i = row[--top]; a++; val x = i % w
                fun go(j: Int) { if (label[j] == NONE && (d[j].toInt() and 255) > IN) { label[j] = k; row[top++] = j } }
                if (x > 0) go(i - 1); if (x < w - 1) go(i + 1); if (i >= w) go(i - w); if (i < n - w) go(i + w)
            }
            size[parts] = a
        }
        if (parts < 2) return
        val main = (1..parts).maxByOrNull { size[it] }!!; val least = size[main] * BIG; for (k in 1..parts) near[k] = k == main || size[k] >= least; if ((1..parts).all { near[it] }) return
        // what lies within a hand's breadth of the big pieces belongs to them
        val reach = w / 13; far.fill(-1); var head = 0; var tail = 0; for (i in 0 until n) if (label[i] != NONE && near[label[i].toInt()]) { far[i] = 0; row[tail++] = i }
        while (head < tail) {
            val i = row[head++]; val f = far[i] + 1; if (f > reach) break; val x = i % w
            fun go(j: Int) { if (far[j] < 0) { far[j] = f.toByte(); row[tail++] = j; val k = label[j].toInt(); if (k > 0) near[k] = true } }
            if (x > 0) go(i - 1); if (x < w - 1) go(i + 1); if (i >= w) go(i - w); if (i < n - w) go(i + w)
        }
        for (i in 0 until n) { val k = label[i].toInt(); if (k > 0 && !near[k]) { val x = i % w; val y = i / w; for (yy in maxOf(0, y - 3)..minOf(h - 1, y + 3)) for (xx in maxOf(0, x - 3)..minOf(w - 1, x + 3)) { val j = yy * w + xx; val o = label[j].toInt(); if (o == 0 || !near[o]) d[j] = 0 } } }
    }
    companion object { private const val MOST = 60; private const val NONE: Short = 0; private const val IN = 105; private const val BIG = .22f }
}

/** Finds the person and the face in every picture, with the models the app already has. */
class PersonFinder(private val post: (() -> Unit) -> Unit, private val stream: Boolean = true) {
    private var seg: Segmenter? = null; private var mesh: FaceMeshDetector? = null; private var bmp: Bitmap? = null; private var faceBmp: Bitmap? = null
    private val tidy = MaskTidy(); private var faceBusy = false; private var faceAt = 0L; private var face: FaceBox? = null; private var faceGone = 0
    @Volatile var problem: Throwable? = null; private set
    @Volatile var cost = 0L; private set
    /** the middle colour of the face (0..1), null = not known yet */
    @Volatile var light: FloatArray? = null; private set
    private fun measure(b: Bitmap) {
        val f = face ?: return; val k = b.width / PlayEngine.W.toFloat(); var r = 0f; var g = 0f; var u = 0f; var n = 0
        for (iy in -3..3) for (ix in -3..3) { val x = ((f.cx + ix * f.w * .11f) * k).toInt(); val y = ((f.cy + iy * f.h * .11f) * k).toInt(); if (x in 0 until b.width && y in 0 until b.height) { val c = b.getPixel(x, y); r += c shr 16 and 255; g += c shr 8 and 255; u += c and 255; n++ } }
        if (n > 20) { val v = floatArrayOf(r / n / 255f, g / n / 255f, u / n / 255f); light = light?.let { o -> FloatArray(3) { o[it] + (v[it] - o[it]) * .2f } } ?: v }
    }

    fun look(gl: PlayGl, pic: GlPicture, time: Long, answer: (PersonMask?) -> Unit) {
        val w = 288; val h = 512; val b = bmp ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bmp = it }; b.copyPixelsFromBuffer(gl.small(pic, w, h))
        val t0 = System.nanoTime(); if (!faceBusy && (time - faceAt > 260_000_000L || time < faceAt)) { faceAt = time; measure(b); findFace(b) }
        try {
            val s = seg ?: Segmentation.getClient(SelfieSegmenterOptions.Builder().setDetectorMode(if (stream) SelfieSegmenterOptions.STREAM_MODE else SelfieSegmenterOptions.SINGLE_IMAGE_MODE).enableRawSizeMask().build()).also { seg = it }
            s.process(InputImage.fromBitmap(b, 0)).addOnCompleteListener({ it.run() }) { r ->
                val m = if (r.isSuccessful) r.result else null; cost = (System.nanoTime() - t0) / 1_000_000; if (m == null) { problem = r.exception; answer(null) } else {
                    val f = m.buffer.order(ByteOrder.nativeOrder()); f.rewind(); val n = m.width * m.height; val d = ByteArray(n); for (i in 0 until n) d[i] = (f.float.coerceIn(0f, 1f) * 255f).toInt().toByte(); tidy.clean(d, m.width, m.height); answer(PersonMask(m.width, m.height, d, face))
                }
            }
        } catch (e: Throwable) { problem = e; answer(null) }
    }
    private fun findFace(b: Bitmap) {
        // its own copy: the next picture is written into the first one while the face is still searched
        val c = faceBmp ?: Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888).also { faceBmp = it }; android.graphics.Canvas(c).drawBitmap(b, 0f, 0f, null); faceBusy = true
        try {
            val d = mesh ?: FaceMeshDetection.getClient(FaceMeshDetectorOptions.Builder().setUseCase(FaceMeshDetectorOptions.BOUNDING_BOX_ONLY).build()).also { mesh = it }
            d.process(InputImage.fromBitmap(c, 0)).addOnCompleteListener { r ->
                val q = if (r.isSuccessful) r.result?.maxByOrNull { it.boundingBox.width() }?.boundingBox else null
                post { faceBusy = false; val k = PlayEngine.W / b.width.toFloat(); if (q != null) { val n = FaceBox(q.exactCenterX() * k, q.exactCenterY() * k, q.width() * k, q.height() * k); face = face?.to(n, .6f) ?: n; faceGone = 0 } else if (++faceGone > 12) face = null }
            }
        } catch (e: Throwable) { faceBusy = false; faceAt = Long.MAX_VALUE / 2 }
    }
    fun close() { runCatching { seg?.close() }; runCatching { mesh?.close() }; seg = null; mesh = null }
}

/**
 * The model's mask is coarse. This looks at the colours of the picture: a point belongs to the person when points of the same colour near it do.
 * So the edge follows shoulders, hands and clothes.
 */
private const val EDGE_FS = HEAD + """
uniform sampler2D uS; uniform sampler2D uM; uniform vec2 uStep; varying vec2 vT;
void main() {
  vec3 c = texture2D(uS, vT).rgb; float a = 0.0; float n = 0.0001;
  for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++) {
    vec2 q = vT + vec2(float(x), float(y)) * uStep; vec3 d = texture2D(uS, q).rgb - c; float w = exp(-dot(d, d) * 42.0 - 0.10 * float(x * x + y * y));
    a += w * texture2D(uM, vec2(q.x, 1.0 - q.y)).r; n += w;
  }
  gl_FragColor = vec4(vec3(smoothstep(0.30, 0.72, a / n)), 1.0);
}"""

/** Turns masks into textures and gives them clean edges. */
class Cutout(private val gl: PlayGl, private val w: Int = 360, private val h: Int = 640) {
    private val edge = gl.program(EDGE_FS); private val raw = IntArray(1); private var rw = 0; private var rh = 0; private var buf: ByteBuffer? = null
    val out = GlPicture(w, h)
    init { GLES20.glGenTextures(1, raw, 0) }

    /** the mask as it is; first row = v 0 */
    fun raw(m: PersonMask): Int { put(raw[0], m, m.w != rw || m.h != rh); rw = m.w; rh = m.h; return raw[0] }
    fun put(tex: Int, m: PersonMask, fresh: Boolean) {
        val b = buf?.takeIf { it.capacity() >= m.data.size } ?: ByteBuffer.allocateDirect(m.data.size).order(ByteOrder.nativeOrder()).also { buf = it }; b.clear(); b.put(m.data); b.position(0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex); GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
        if (fresh) {
            for ((k, v) in listOf(GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, k, v)
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, m.w, m.h, 0, GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, b)
        } else GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, m.w, m.h, GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, b)
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4)
    }
    /** the person of this picture with clean edges, as a picture (white = person) */
    fun clean(pic: GlPicture, m: PersonMask): GlPicture {
        val t = raw(m); out.into(); gl.solid(); edge.use(); edge.tex("uS", 0, pic.tex); edge.tex("uM", 1, t); edge.f2("uStep", 1.5f / 160f, 1.5f / 284f); gl.quad(edge); GLES20.glActiveTexture(GLES20.GL_TEXTURE0); return out
    }
    fun release() { GLES20.glDeleteTextures(1, raw, 0); out.release() }
}
