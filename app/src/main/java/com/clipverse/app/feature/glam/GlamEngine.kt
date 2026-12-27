package com.clipverse.app.feature.glam

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import androidx.camera.core.CameraEffect
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceProcessor
import androidx.camera.core.SurfaceRequest
import androidx.core.util.Consumer
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.facemesh.FaceMesh
import com.google.mlkit.vision.facemesh.FaceMeshDetection
import com.google.mlkit.vision.facemesh.FaceMeshDetector
import com.google.mlkit.vision.facemesh.FaceMeshDetectorOptions
import java.nio.ByteBuffer
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import kotlin.math.hypot

/*
 * The heart of the Glam Camera. Camera pictures come in, finished pictures go out (to the screen and into the video).
 *
 * A face can only be found in a picture that is already there, and that takes a moment. So the pictures wait in a short line
 * (about a tenth of a second) until the face points of exactly this picture are known. That is why lipstick does not lag behind
 * the lips, and why a hidden face is never seen, not even in one single picture:
 *  - no face found -> the whole picture is hidden,
 *  - the phone is too slow -> pictures are left out, but never shown without the check.
 */
class GlamEngine(private val art: (String) -> Bitmap = { GlamArt.bitmap(it) }, private val onError: (Throwable) -> Unit = {}) {
    private val thread = HandlerThread("clipverse-glam").apply { start() }
    private val handler = Handler(thread.looper)
    /** everything here runs on one thread; the camera library uses it as well */
    val executor = Executor { r -> if (!handler.post(r)) throw RejectedExecutionException("glam camera is closed") }
    /** for answers that may come after the camera was closed: they are simply dropped */
    private val quiet = Executor { r -> handler.post(r) }

    /** what the user chose; can be changed at any time */
    @Volatile var settings = GlamSettings()
    /** degrees clockwise that make the camera's picture upright, for the way the phone is held now */
    @Volatile var turn = 90
    /** how many faces are in the picture (-1 = not looked yet). Called on the engine's thread, only when it changes. */
    @Volatile var onFaces: ((Int) -> Unit)? = null
    /** longest side of the pictures this engine works with */
    @Volatile var maxSide = 1920

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY; private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var config: EGLConfig? = null; private var idle: EGLSurface = EGL14.EGL_NO_SURFACE
    private var renderer: GlamRenderer? = null
    private var closed = false; private var broken = false

    private class Input(val texture: Int, val st: SurfaceTexture, val surface: Surface)
    private class Output(val surface: Surface, val size: Size, val matrix: (FloatArray, FloatArray) -> Unit, var egl: EGLSurface = EGL14.EGL_NO_SURFACE, var missed: Int = 0)
    private var input: Input? = null
    private val outputs = LinkedHashMap<Any, Output>()

    /** [ready] = may be drawn; [checked] = faces were searched for this picture */
    private class Shot(val pic: GlPicture) { var time = 0L; var turn = 0; var ready = false; var checked = false; var frame = NOTHING; var light = 1f; var known = false }
    private val free = ArrayDeque<Shot>(); private val line = ArrayDeque<Shot>()
    private var made = 0

    // ---- the search for faces
    private var detector: FaceMeshDetector? = null
    private var searching = false
    private var drawnAt = 0L
    private var small: Bitmap? = null
    private class Found(val faces: List<FloatArray>, val time: Long, val turn: Int)
    private var last: Found? = null
    private val smoothers = listOf(FaceSmoother(), FaceSmoother())
    private var foundSince = 0L                                       // when faces came back (0 = none now)
    private class Lost(val cover: FaceGeometry.Cover, val until: Long)
    private var lost: List<Lost> = emptyList()
    private var told = -2
    /** the skin tone of the person as the camera gave it (without added light), followed slowly so the picture never flickers */
    private var tone: FloatArray? = null
    private var photo: Pair<Boolean, (Bitmap?) -> Unit>? = null
    /** a small upright picture as the camera sees it, without effects (for the pictures of the filter list) */
    @Volatile var peek: Bitmap? = null; private set
    /** the small picture is a square around the face: the eyes are at [EYES] of its height, the face is [FACE] of its width */
    @Volatile var peekFace = false; private set
    private var peekAt = 0L
    // ---- light for dark rooms (see Light)
    /** how much light the pictures get now (1 = none), and what the camera itself gives: the room and the face, in linear light */
    @Volatile var light = 1f; private set
    @Volatile var scene: Light.Scene? = null; private set
    /** 0..1: the camera says that it is dark (its own sensitivity is high), so its pictures are noisy */
    @Volatile var noisy = 0f
    private var lookedAt = 0L; private var faceAt = 0L; private var faceKnown = false; private var newest: GlPicture? = null; private var row = IntArray(0); private var grid = IntArray(0)
    /** called once, when the first picture that has its right light is on its way to the screen */
    @Volatile var onFirst: (() -> Unit)? = null
    private var firstAt = 0L
    // ---- the person, for patterns that belong behind (only when a filter has one)
    private var cutter: com.google.mlkit.vision.segmentation.Segmenter? = null; private var cutting = false; private var cutAt = 0L; private var mask: ByteBuffer? = null

    /** counts for tests: pictures in, out, left out */
    @Volatile var seen = 0; @Volatile var drawn = 0; @Volatile var skipped = 0; @Volatile var searches = 0
    /** milliseconds one picture takes here, followed slowly */
    @Volatile var cost = 0f; private set
    private var measured = 0

    // ---------------------------------------------------------------- start and end

    private fun ready(): GlamRenderer {
        renderer?.let { return it }
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val v = IntArray(2); if (!EGL14.eglInitialize(display, v, 0, v, 1)) throw GlamGlException("eglInitialize ${EGL14.eglGetError()}")
        val c = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
        fun pick(recordable: Boolean) = EGL14.eglChooseConfig(display, intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT) +
            (if (recordable) intArrayOf(EGLExt.EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE) else intArrayOf(EGL14.EGL_NONE)), 0, c, 0, 1, n, 0) && n[0] > 0
        if (!pick(true) && !pick(false)) throw GlamGlException("no EGL config")
        config = c[0]
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        if (context == EGL14.EGL_NO_CONTEXT) throw GlamGlException("no EGL context ${EGL14.eglGetError()}")
        idle = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        current(idle)
        return GlamRenderer(art).also { renderer = it }
    }
    private fun current(s: EGLSurface) { if (!EGL14.eglMakeCurrent(display, s, s, context)) throw GlamGlException("eglMakeCurrent ${EGL14.eglGetError()}") }

    private inline fun guarded(block: () -> Unit) {
        if (closed || broken) return
        try { block() } catch (t: Throwable) { broken = true; onError(t) }
    }

    /** runs on the engine's thread */
    fun post(block: () -> Unit) { handler.post(block) }

    /** The next camera picture without effects, upright, in full size ([flip] = left and right change places). [done] is called on the engine's thread; null = it did not work. */
    fun takePhoto(flip: Boolean, done: (Bitmap?) -> Unit) { handler.post { if (closed || broken || input == null) done(null) else { photo?.second?.invoke(null); photo = flip to done } } }

    fun close() {
        handler.post {
            if (closed) return@post
            closed = true; photo?.second?.invoke(null); photo = null
            runCatching { detector?.close() }; detector = null; runCatching { cutter?.close() }; cutter = null
            runCatching {
                if (renderer != null) {
                    current(idle); for (s in free + line) s.pic.release(); renderer?.release()
                    for (o in outputs.values) if (o.egl != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, o.egl)
                    EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                    EGL14.eglDestroySurface(display, idle); EGL14.eglDestroyContext(display, context); EGL14.eglReleaseThread()
                }
            }
            free.clear(); line.clear(); outputs.clear(); renderer = null
            // the camera may still have something to say to this thread
            handler.postDelayed({ thread.quitSafely() }, 1500)
        }
    }

    // ---------------------------------------------------------------- in and out (engine's thread)

    /** a surface for the camera (or a test) to write its pictures to; [gone] must be called when nobody writes any more */
    fun openInput(size: Size): Pair<Surface, () -> Unit>? {
        var r: Pair<Surface, () -> Unit>? = null
        guarded {
            ready(); current(idle)
            val t = IntArray(1); GLES20.glGenTextures(1, t, 0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, t[0])
            for ((k, v) in listOf(GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE))
                GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, k, v)
            val st = SurfaceTexture(t[0]); st.setDefaultBufferSize(size.width, size.height)
            val inp = Input(t[0], st, Surface(st)); input = inp
            forgetFaces(); scene = null; faceKnown = false; newest = null; firstAt = 0L                       // another camera: its light is measured again
            st.setOnFrameAvailableListener({ guarded { picture(inp) } }, handler)
            r = inp.surface to {
                st.setOnFrameAvailableListener(null); inp.surface.release(); st.release()
                if (!closed && renderer != null) runCatching { current(idle); GLES20.glDeleteTextures(1, intArrayOf(inp.texture), 0) }
                if (input === inp) input = null
            }
        }
        return r
    }

    /** a surface that gets the finished pictures; [matrix] turns the camera's texture matrix into the one for this surface */
    fun openOutput(key: Any, surface: Surface, size: Size, matrix: (FloatArray, FloatArray) -> Unit) { outputs[key] = Output(surface, size, matrix) }

    fun closeOutput(key: Any) {
        val o = outputs.remove(key) ?: return
        if (o.egl != EGL14.EGL_NO_SURFACE && !closed) runCatching { current(idle); EGL14.eglDestroySurface(display, o.egl) }
    }

    // ---------------------------------------------------------------- one camera picture

    private val camera = FloatArray(16); private val turned = FloatArray(16)

    private var cameAt = 0L; private var gap = 33f
    private fun picture(inp: Input) {
        val t = System.nanoTime(); if (cameAt != 0L) gap += (((t - cameAt) / 1e6f).coerceIn(10f, 120f) - gap) * .08f
        cameAt = t; work(inp); keepUp((System.nanoTime() - t) / 1e6f)
    }

    /** a phone that cannot draw the pictures in full size as fast as they come gets a little smaller ones: the camera stays smooth, the video keeps its size */
    private fun keepUp(ms: Float) {
        cost = if (measured == 0) ms else cost + (ms - cost) * .08f
        // (in a dark room the camera itself takes only 15 a second: then there is more time for each)
        if (++measured < 45 || cost < maxOf(30f, gap * .80f)) return
        maxSide = when { maxSide > 1600 -> 1600; maxSide > 1280 -> 1280; maxSide > 960 -> 960; else -> return }
        measured = 0
    }

    private fun work(inp: Input) {
        val r = ready(); current(idle)
        inp.st.updateTexImage(); inp.st.getTransformMatrix(camera)
        if (inp !== input) return
        val out = outputs.values.lastOrNull() ?: return
        seen++
        out.matrix(turned, camera)
        val s = settings
        val shot = shot(out.size, s) ?: run { skipped++; return }
        shot.time = inp.st.timestamp; shot.turn = turn; shot.ready = false; shot.checked = false; shot.frame = NOTHING; shot.light = light; shot.known = scene != null
        r.fromCamera(inp.texture, turned, shot.pic, light, Light.quiet(light, noisy), Light.keep(light, noisy), newest); newest = shot.pic
        photo?.let { (flip, done) -> photo = null; done(runCatching { r.upright(shot.pic, shot.turn, flip) }.getOrNull()); current(idle) }
        line.addLast(shot)
        if (s.plain) {
            for (x in line) if (!x.ready) { x.ready = true; x.frame = NOTHING }; if (last != null) forgetFaces(); tell(-1)
            // nobody looks for a face now: the light is measured in a very small picture, three times a second
            if (shot.time - lookedAt !in 0L..300_000_000L) { lookedAt = shot.time; val b = r.smallUpright(shot.pic, shot.turn, 54, 96); weigh(54 * 96, shot.light, null, shot.time) { i -> ((b.get(4 * i).toInt() and 255) shl 16) or ((b.get(4 * i + 1).toInt() and 255) shl 8) or (b.get(4 * i + 2).toInt() and 255) } }
        }
        else if (!searching) search(shot)
        // one picture in, one picture out: the screen stays smooth; two when the line gets long
        draw(if (line.count { it.ready } > 2) 2 else 1)
    }

    /** the camera's light is measured, and the light that is added follows it: at once the first time, then slowly, so nothing flickers */
    private fun weigh(n: Int, lit: Float, skin: FloatArray?, time: Long, at: (Int) -> Int) {
        // a face that is lost for a moment changes nothing
        if (skin == null && faceKnown && time - faceAt in 0L..1_500_000_000L) return
        val now = Light.look(n, lit, skin, at); val want = Light.wanted(now); val leap = scene == null || (skin != null && !faceKnown)
        if (skin != null) { faceKnown = true; faceAt = time }
        // far away from it (a lamp goes on, the camera has just started and still looks for its own light): quickly
        val far = maxOf(want / light, light / want) > 1.5f
        scene = now; light = if (leap) want else light + (want - light) * (if (far) .42f else if (skin == null) .30f else .14f)
        if (light < 1.02f) light = 1f
    }

    /** an empty picture for the next camera frame, or null = leave this frame out */
    private fun shot(size: Size, s: GlamSettings): Shot? {
        val k = minOf(1f, maxSide / maxOf(size.width, size.height).toFloat())
        val w = (size.width * k).toInt() and 1.inv(); val h = (size.height * k).toInt() and 1.inv()
        fun fits(x: Shot) = x.pic.w == w && x.pic.h == h
        // noise goes away from picture to picture: the one before must still be there, so at least two pictures take turns
        if (free.size == 1 && made < LINE && free.first().pic === newest && Light.keep(light, noisy) > .02f) { made++; return Shot(GlPicture(w, h)) }
        while (free.isNotEmpty()) { val x = free.removeFirst(); if (fits(x)) return x; drop(x); made-- }
        if (made < LINE) { made++; return Shot(GlPicture(w, h)) }
        // the line is full: the phone is slower than the camera
        val head = line.firstOrNull() ?: return null
        if (!head.ready) {
            if (s.hiding) {
                // never without the check: this new picture is left out. If nothing at all came out for a while (the search is only
                // just starting), the oldest picture is shown completely hidden instead of a frozen screen.
                if (android.os.SystemClock.elapsedRealtime() - drawnAt < 350) return null
                head.checked = false
            } else head.frame = FaceFrame(last?.takeIf { it.turn == head.turn }?.faces ?: emptyList())
            head.ready = true
        }
        draw(1)
        val x = free.removeFirstOrNull() ?: return null
        if (fits(x)) return x
        // the size was changed while this one was waiting
        drop(x); return Shot(GlPicture(w, h))
    }
    private fun drop(x: Shot) { if (newest === x.pic) newest = null; x.pic.release() }

    private fun draw(count: Int) {
        val r = renderer ?: return
        repeat(count) {
            val x = line.firstOrNull() ?: return
            if (!x.ready) return
            line.removeFirst()
            val s = settings
            val f = when {
                !s.hiding -> if (x.frame.veil > 0f || x.frame.stale.isNotEmpty()) FaceFrame(x.frame.faces) else x.frame
                // the choice was changed to "hide" while this picture was waiting: without a check it must not be seen
                !x.checked -> FaceFrame(emptyList(), veil = 1f)
                else -> x.frame
            }
            val dead = ArrayList<Any>()
            val list = outputs.entries.map { it.key to it.value }
            tone?.let { r.tone = Light.tone(it, 1f, x.light) }
            r.dim = Light.quiet(x.light, noisy)
            current(idle)
            // everything is worked out once; then each target (the screen, the video) is a surface of its own: draw, then show
            r.draw(x.pic, x.turn, f, s, x.time, list.map { (key, o) -> {
                // a surface can disappear at any moment (screen off, camera closed): then this target is left out, nothing else
                if (o.egl == EGL14.EGL_NO_SURFACE) o.egl = try { EGL14.eglCreateWindowSurface(display, config, o.surface, intArrayOf(EGL14.EGL_NONE), 0) ?: EGL14.EGL_NO_SURFACE } catch (e: IllegalArgumentException) { EGL14.EGL_NO_SURFACE }
                val ok = o.egl != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(display, o.egl, o.egl, context)
                if (!ok) { dead += key; current(idle) }
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); GLES20.glViewport(0, 0, if (ok) o.size.width else 1, if (ok) o.size.height else 1)
            } }) { i ->
                val (key, o) = list[i]
                if (key !in dead) {
                    EGLExt.eglPresentationTimeANDROID(display, o.egl, x.time)
                    if (!EGL14.eglSwapBuffers(display, o.egl)) dead += key
                }
            }
            current(idle)
            // not ready yet, or gone? It is tried again for a few seconds; the camera library says itself when a target is really over
            for ((key, o) in list) if (key !in dead) o.missed = 0 else {
                if (o.missed++ == 0) android.util.Log.w("ClipVerseGlam", "a target of ${o.size} could not be drawn: ${EGL14.eglGetError()}")
                if (o.missed > 120) closeOutput(key) else if (o.egl != EGL14.EGL_NO_SURFACE) { EGL14.eglDestroySurface(display, o.egl); o.egl = EGL14.EGL_NO_SURFACE }
            }
            drawn++; drawnAt = android.os.SystemClock.elapsedRealtime(); if (dead.size < list.size && onFirst != null) { if (firstAt == 0L) firstAt = drawnAt; if (x.known || drawnAt - firstAt > 700) onFirst?.let { onFirst = null; it() } }
            free.addLast(x)
        }
    }

    // ---------------------------------------------------------------- the search

    private fun forgetFaces() { last = null; foundSince = 0L; lost = emptyList(); smoothers.forEach { it.reset() } }
    private fun tell(n: Int) { if (n != told) { told = n; onFaces?.invoke(n) } }

    private fun search(shot: Shot) {
        val r = renderer ?: return
        val sideways = shot.turn % 180 != 0
        val uw = if (sideways) shot.pic.h else shot.pic.w; val uh = if (sideways) shot.pic.w else shot.pic.h
        val k = SEARCH / minOf(uw, uh).toFloat()
        val w = (uw * k).toInt() and 1.inv(); val h = (uh * k).toInt() and 1.inv()
        val bytes: ByteBuffer = r.smallUpright(shot.pic, shot.turn, w, h)
        val b = small?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { small = it }
        b.copyPixelsFromBuffer(bytes)
        val d = detector ?: FaceMeshDetection.getClient(FaceMeshDetectorOptions.Builder().setUseCase(FaceMeshDetectorOptions.FACE_MESH).build()).also { detector = it }
        // from here on the picture itself is not needed any more: it may be drawn and used again while the search is running
        val time = shot.time; val way = shot.turn; val lit = shot.light
        if (settings.filter.dots > 0) cut(b, time)
        searching = true; searches++
        d.process(InputImage.fromBitmap(b, 0)).addOnCompleteListener(quiet) { t ->
            guarded {
                searching = false
                current(idle)
                found(time, way, if (t.isSuccessful) t.result ?: emptyList() else emptyList(), uw / w.toFloat(), uh / h.toFloat(), lit)
                // the newest picture that still waits is next
                line.lastOrNull { !it.ready }?.let { search(it) }
                if (line.size >= LINE - 1) draw(1)
            }
        }
    }

    private fun points(m: FaceMesh, sx: Float, sy: Float): FloatArray? {
        val all = m.allPoints; if (all.size < FaceIdx.COUNT) return null
        val f = FloatArray(FaceIdx.COUNT * 3)
        for (p in all) if (p.index < FaceIdx.COUNT) { val q = p.position; f[3 * p.index] = q.x * sx; f[3 * p.index + 1] = q.y * sy; f[3 * p.index + 2] = q.z * sx }
        return f
    }

    /** where is the person? (a moment later than the picture; the patterns behind have soft borders) */
    private fun cut(b: Bitmap, time: Long) {
        if (cutting || time - cutAt in 0L..60_000_000L) return
        cutting = true; cutAt = time
        val c = cutter ?: com.google.mlkit.vision.segmentation.Segmentation.getClient(com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions.Builder()
            .setDetectorMode(com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions.STREAM_MODE).enableRawSizeMask().build()).also { cutter = it }
        c.process(InputImage.fromBitmap(b.copy(Bitmap.Config.ARGB_8888, false), 0)).addOnCompleteListener(quiet) { t ->
            guarded { cutting = false; current(idle); bytesOf(if (t.isSuccessful) t.result else null, mask)?.let { (m, w, h) -> mask = m; renderer?.body(m, w, h) } ?: renderer?.body(null, 0, 0) }
        }
    }

    private fun found(t: Long, way: Int, meshes: List<FaceMesh>, sx: Float, sy: Float, lit: Float) {
        val before = last?.takeIf { it.turn == way && t > it.time }
        if (before == null) smoothers.forEach { it.reset() }
        var now = meshes.mapNotNull { points(it, sx, sy) }.take(2)
        // the same person keeps the same place in the list
        if (before != null && before.faces.isNotEmpty() && now.size == 2) {
            val a = Pose(before.faces[0]); if (apart(a, Pose(now[1])) < apart(a, Pose(now[0]))) now = listOf(now[1], now[0])
        }
        if (before != null && before.faces.size == 2 && now.size == 1) {
            val n = Pose(now[0]); if (apart(Pose(before.faces[1]), n) < apart(Pose(before.faces[0]), n)) { /* the first one left */ smoothers[0].reset() }
        }
        now = now.mapIndexed { i, f -> smoothers[i].next(f) }
        small?.let { b ->
            val seen = now.firstOrNull()?.let { f -> FaceGeometry.tone(f) { x, y -> val a = (x / sx).toInt(); val c = (y / sy).toInt(); if (a in 0 until b.width && c in 0 until b.height) b.getPixel(a, c) and 0xFFFFFF else -1 } }
            // every 8th place of every 8th row says how light the picture is
            val nx = b.width / 8; val ny = b.height / 8; if (row.size < b.width) row = IntArray(b.width); if (grid.size < nx * ny) grid = IntArray(nx * ny)
            for (y in 0 until ny) { b.getPixels(row, 0, b.width, 0, y * 8 + 4, b.width, 1); for (x in 0 until nx) grid[y * nx + x] = row[x * 8 + 4] }
            weigh(nx * ny, lit, seen, t) { grid[it] }
            seen?.let { Light.tone(it, lit, 1f) }?.let { raw -> tone = tone?.let { o -> FloatArray(3) { o[it] + (raw[it] - o[it]) * .15f } } ?: raw }
            if (t - peekAt > 1_500_000_000L || t < peekAt) { peekAt = t; val near = now.firstOrNull()?.let { portrait(b, it, sx, sy) }; peek = near ?: b.copy(Bitmap.Config.ARGB_8888, false); peekFace = near != null }
        }
        if (now.size < 2) smoothers[1].reset(); if (now.isEmpty()) smoothers[0].reset()

        // whose face is gone? that place stays hidden for a second
        lost = lost.filter { it.until > t }
        if (before != null && now.isNotEmpty() && before.faces.size > now.size) {
            val gone = before.faces.maxByOrNull { b -> now.minOf { n -> apart(Pose(b), Pose(n)) } }
            if (gone != null) lost = lost + Lost(FaceGeometry.cover(gone).grown(1.25f), t + 1_000_000_000L)
        }
        if (now.isEmpty()) foundSince = 0L else if (foundSince == 0L) foundSince = t

        for (x in line) {
            if (x.ready || x.time > t) continue
            x.frame = frameFor(x.time, before, now, t); x.checked = true; x.ready = true
        }
        last = Found(now, t, way)
        tell(now.size)
    }

    /** only the face, for the small round pictures of the filters */
    private fun portrait(b: Bitmap, f: FloatArray, sx: Float, sy: Float): Bitmap? {
        val side = (Pose(f).w / sx / FACE).toInt(); if (side < 40) return null
        val ex = (f[3 * 33] + f[3 * 133] + f[3 * 263] + f[3 * 362]) / 4f / sx; val ey = (f[3 * 33 + 1] + f[3 * 133 + 1] + f[3 * 263 + 1] + f[3 * 362 + 1]) / 4f / sy
        val o = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(o); val x = (ex - side / 2f).toInt(); val y = (ey - side * EYES).toInt()
        // beside the edge of the picture its last colours go on
        c.drawBitmap(b, android.graphics.Rect(0, 0, b.width, b.height), android.graphics.Rect(0, 0, side, side), null); c.drawBitmap(b, -x.toFloat(), -y.toFloat(), null); return o
    }

    private fun apart(a: Pose, b: Pose) = hypot(a.cx - b.cx, a.cy - b.cy)

    private fun frameFor(time: Long, before: Found?, now: List<FloatArray>, t: Long): FaceFrame {
        val stale = lost.map { it.cover }
        if (now.isEmpty()) return FaceFrame(emptyList(), stale, 1f)
        if (time == t) return FaceFrame(now, stale, veil(t))
        if (before == null || before.faces.isEmpty()) return FaceFrame(emptyList(), now.map { FaceGeometry.cover(it).grown(1.3f) }, 1f)
        val k = (time - before.time) / (t - before.time).toFloat()
        if (before.faces.size == now.size) return FaceFrame(now.indices.map { mixFace(before.faces[it], now[it], k) }, stale, veil(time))
        // one more or one less than before: everything from both looks stays hidden
        val some = if (before.faces.size < now.size) now else before.faces
        return FaceFrame(if (now.size < before.faces.size) now else before.faces, stale + some.map { FaceGeometry.cover(it).grown(1.3f) }, veil(time))
    }

    /** after a face came back the whole picture becomes clear slowly */
    private fun veil(t: Long): Float = 1f - ((t - foundSince) / VEIL_NS.toFloat()).coerceIn(0f, 1f)

    companion object {
        private val NOTHING = FaceFrame(emptyList())
        /** see [peekFace] */
        internal const val EYES = .43f; internal const val FACE = .60f
        /** pictures that can wait at the same time */
        private const val LINE = 5
        /** short side of the picture in which faces are searched */
        private const val SEARCH = 360
        private const val VEIL_NS = 260_000_000L

        /** the answer of the person search as bytes (0 = room, 255 = person), with its width and height */
        internal fun bytesOf(m: com.google.mlkit.vision.segmentation.SegmentationMask?, old: ByteBuffer?): Triple<ByteBuffer, Int, Int>? {
            if (m == null || m.width <= 0 || m.height <= 0) return null
            val n = m.width * m.height; val o = old?.takeIf { it.capacity() == n } ?: ByteBuffer.allocateDirect(n); val f = m.buffer; f.rewind(); val v = f.asFloatBuffer(); if (v.remaining() < n) return null
            o.clear(); for (i in 0 until n) o.put((v.get(i) * 255f).toInt().coerceIn(0, 255).toByte()); o.position(0); return Triple(o, m.width, m.height)
        }
    }
}

/** Connects the engine to the camera library: one effect for the screen and the video together. */
class GlamEffect private constructor(val engine: GlamEngine, targets: Int, processor: SurfaceProcessor, onError: (Throwable) -> Unit) :
    CameraEffect(targets, engine.executor, processor, Consumer { onError(it) }) {
    companion object {
        /** [photo] = only the screen shows the effects, a photo is worked on afterwards in full size */
        fun of(engine: GlamEngine, photo: Boolean = false, onError: (Throwable) -> Unit): GlamEffect = GlamEffect(engine, if (photo) PREVIEW else PREVIEW or VIDEO_CAPTURE, object : SurfaceProcessor {
            override fun onInputSurface(request: SurfaceRequest) {
                val s = engine.openInput(request.resolution)
                if (s == null) { request.willNotProvideSurface(); return }
                request.provideSurface(s.first, engine.executor) { s.second() }
            }
            override fun onOutputSurface(output: SurfaceOutput) {
                val surface = output.getSurface(engine.executor) { engine.closeOutput(output); output.close() }
                engine.openOutput(output, surface, output.size) { to, from -> output.updateTransformMatrix(to, from) }
            }
        }, onError)
    }
}
