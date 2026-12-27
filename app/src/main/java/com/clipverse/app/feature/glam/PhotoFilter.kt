package com.clipverse.app.feature.glam

import android.content.Context
import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.facemesh.FaceMeshDetection
import com.google.mlkit.vision.facemesh.FaceMeshDetectorOptions
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.coroutines.resume

/**
 * The camera's filters on a photo. The faces are searched once, after that every filter is drawn in a moment.
 * Same drawing code as the live camera; it works on a thread and with an OpenGL context of its own.
 */
class PhotoFilter(ctx: Context, photo: Bitmap, max: Int = MAX) {
    private val app = ctx.applicationContext
    private val worker = Executors.newSingleThreadExecutor()
    private val on = worker.asCoroutineDispatcher()

    /** the photo in working size: OpenGL needs a plain picture with an even number of pixels */
    val photo: Bitmap = run {
        val k = minOf(1f, max / maxOf(photo.width, photo.height).toFloat()); val w = maxOf(2, (photo.width * k).toInt() and 1.inv()); val h = maxOf(2, (photo.height * k).toInt() and 1.inv())
        val b = if (w == photo.width && h == photo.height) photo else Bitmap.createScaledBitmap(photo, w, h, true)
        if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false)
    }
    /** 468 points for every face, in pixels of [photo]; empty = no face, then only the colours change */
    @Volatile var faces: List<FloatArray> = emptyList(); private set

    private var display: EGLDisplay? = null; private var context: EGLContext? = null; private var idle: EGLSurface? = null
    private var renderer: GlamRenderer? = null; private var src: GlPicture? = null; private var out: GlPicture? = null
    private var closed = false
    /** a dark photo gets light before a filter (see [Light]); 1 = it is light enough */
    private var light = 0f; private var lit: GlPicture? = null
    private var askedBody = false

    /** Looks for faces (up to four). Returns how many there are. */
    suspend fun findFaces(): Int {
        val k = minOf(1f, 1280f / maxOf(photo.width, photo.height)); val small = if (k < 1f) Bitmap.createScaledBitmap(photo, (photo.width * k).toInt(), (photo.height * k).toInt(), true) else photo
        val d = FaceMeshDetection.getClient(FaceMeshDetectorOptions.Builder().setUseCase(FaceMeshDetectorOptions.FACE_MESH).build())
        try {
            val found = suspendCancellableCoroutine { c -> d.process(InputImage.fromBitmap(small, 0)).addOnCompleteListener { t -> c.resume(if (t.isSuccessful) t.result ?: emptyList() else emptyList()) } }
            faces = found.take(4).mapNotNull { m ->
                val all = m.allPoints; if (all.size < FaceIdx.COUNT) null else FloatArray(FaceIdx.COUNT * 3).also { f -> for (p in all) if (p.index < FaceIdx.COUNT) { val q = p.position; f[3 * p.index] = q.x / k; f[3 * p.index + 1] = q.y / k; f[3 * p.index + 2] = q.z / k } }
            }
        } finally { runCatching { d.close() } }
        return faces.size
    }

    /** for tests and for photos whose faces are known already */
    fun useFaces(f: List<FloatArray>) { faces = f; light = 0f }

    private fun toneOf(f: FloatArray, k: Float) = FaceGeometry.tone(f) { x, y -> if (x in 0 until photo.width && y in 0 until photo.height) Light.colour(photo.getPixel(x, y), k) and 0xFFFFFF else -1 }
    private fun howDark(): Float {
        val step = maxOf(4, minOf(photo.width, photo.height) / 60); val nx = photo.width / step; val ny = photo.height / step
        return Light.wanted(Light.look(nx * ny, 1f, faces.firstOrNull()?.let { toneOf(it, 1f) }) { i -> photo.getPixel(i % nx * step, i / nx * step) }).coerceAtMost(4.5f)
    }
    /** where is the person? Only asked for filters with a pattern behind him or her. */
    private suspend fun findBody(r: GlamRenderer) {
        askedBody = true; val k = minOf(1f, 640f / maxOf(photo.width, photo.height)); val small = Bitmap.createScaledBitmap(photo, maxOf(2, (photo.width * k).toInt()), maxOf(2, (photo.height * k).toInt()), true)
        val c = com.google.mlkit.vision.segmentation.Segmentation.getClient(com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions.Builder().setDetectorMode(com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions.SINGLE_IMAGE_MODE).enableRawSizeMask().build())
        try {
            val m = suspendCancellableCoroutine { x -> c.process(InputImage.fromBitmap(small, 0)).addOnCompleteListener { t -> x.resume(if (t.isSuccessful) t.result else null) } }
            GlamEngine.bytesOf(m, null)?.let { (b, w, h) -> r.body(b, w, h) }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { } finally { runCatching { c.close() } }
    }

    private fun ready(): GlamRenderer {
        renderer?.let { return it }
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY); val v = IntArray(2); if (!EGL14.eglInitialize(display, v, 0, v, 1)) throw GlamGlException("eglInitialize")
        val c = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
        EGL14.eglChooseConfig(display, intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE), 0, c, 0, 1, n, 0)
        if (n[0] <= 0) throw GlamGlException("no EGL config")
        context = EGL14.eglCreateContext(display, c[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0); if (context == null || context == EGL14.EGL_NO_CONTEXT) throw GlamGlException("no EGL context")
        idle = EGL14.eglCreatePbufferSurface(display, c[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        if (!EGL14.eglMakeCurrent(display, idle, idle, context)) throw GlamGlException("eglMakeCurrent")
        return GlamRenderer { FilterArt.bitmap(app, it) }.also { r -> renderer = r; src = r.fromBitmap(photo) }
    }

    /** The photo with [s]. [size] = longest side of the result (smaller = quicker, for the preview). */
    suspend fun draw(s: GlamSettings, size: Int = MAX): Bitmap = withContext(on) {
        check(!closed) { "closed" }
        val r = ready(); val p = src!!; val k = minOf(1f, size / maxOf(p.w, p.h).toFloat()); val w = maxOf(2, (p.w * k).toInt()); val h = maxOf(2, (p.h * k).toInt())
        val o = out?.takeIf { it.w == w && it.h == h } ?: GlPicture(w, h).also { out?.release(); out = it }
        if (light == 0f) { light = howDark(); lit?.release(); lit = null }
        val more = light > 1.05f && !s.plain
        if (more && lit == null) lit = GlPicture(p.w, p.h).also { r.lit(p, it, light, Light.quiet(light)) }
        if (s.filter.dots > 0 && !askedBody && faces.isNotEmpty()) findBody(r)
        faces.firstOrNull()?.let { f -> toneOf(f, if (more) light else 1f) }?.let { r.tone = it }
        r.dim = if (more) Light.quiet(light) else 0f
        r.draw(if (more) lit!! else p, 0, FaceFrame(faces), s, 1_000_000_000L, listOf({ o.into() }))
        r.upright(o, 0, false)
    }

    fun close() {
        worker.execute {
            if (closed) return@execute; closed = true
            runCatching {
                if (renderer != null) {
                    src?.release(); lit?.release(); out?.release(); renderer?.release()
                    EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT); EGL14.eglDestroySurface(display, idle); EGL14.eglDestroyContext(display, context); EGL14.eglReleaseThread()
                }
            }
            renderer = null
        }
        worker.shutdown()
    }

    companion object {
        /** longest side of a finished photo */
        const val MAX = 2560
    }
}
