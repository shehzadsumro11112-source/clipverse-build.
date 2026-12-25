package com.clipverse.app.feature.play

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
import android.os.SystemClock
import android.util.Size
import android.view.Surface
import androidx.camera.core.CameraEffect
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceProcessor
import androidx.camera.core.SurfaceRequest
import androidx.core.util.Consumer
import com.clipverse.app.feature.glam.GlPicture
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

/**
 * What one of the play cameras does with the pictures. Everything but [between] runs on the engine's thread, with OpenGL ready.
 * [R] = what is found in a picture (a hand, the outline of a person).
 */
interface PlayScene<R : Any> {
    fun open(gl: PlayGl)
    /** Looks at a picture. [answer] must be called exactly once, from any thread; the picture itself may be used again as soon as this returns. */
    fun look(gl: PlayGl, pic: GlPicture, time: Long, answer: (R?) -> Unit)
    /** what is true between two looks, [k] = 0..1 */
    fun between(a: R?, b: R?, k: Float): R?
    /** draws the finished picture into [into]. Called for every picture, in the order of time (nanoseconds). */
    fun draw(gl: PlayGl, pic: GlPicture, seen: R?, time: Long, into: GlPicture)
    /** what [record] needs from other targets: runs right before it, when nothing of the recorder is bound yet */
    fun prepare(gl: PlayGl, pic: GlPicture, seen: R?, time: Long) {}
    /** Draws what is recorded into the target that is bound ([w] x [h]); false = the same as on the screen. */
    fun record(gl: PlayGl, pic: GlPicture, seen: R?, time: Long, w: Int, h: Int): Boolean = false
    /** asked after every [draw]: does this picture belong into the recording? */
    val keep: Boolean get() = true
    fun close() {}
}

/**
 * Camera pictures come in, finished pictures go to the screen and into the recorder. The same idea as the Glam Camera's engine: finding a hand
 * or a person takes a moment, so the pictures wait in a short line until it is known what is in exactly this picture. Things stay in the hand.
 */
class PlayEngine<R : Any>(private val scene: PlayScene<R>, private val onError: (Throwable) -> Unit = {}) {
    private val thread = HandlerThread("clipverse-play").apply { start() }
    private val handler = Handler(thread.looper)
    val executor = Executor { r -> if (!handler.post(r)) throw RejectedExecutionException("play camera is closed") }

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY; private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var config: EGLConfig? = null; private var idle: EGLSurface = EGL14.EGL_NO_SURFACE
    private var gl: PlayGl? = null
    private var closed = false; private var broken = false

    private class Input(val texture: Int, val st: SurfaceTexture, val surface: Surface)
    private class Output(val surface: Surface, val size: Size, val matrix: (FloatArray, FloatArray) -> Unit, var egl: EGLSurface = EGL14.EGL_NO_SURFACE, var missed: Int = 0)
    private var input: Input? = null
    private val outputs = LinkedHashMap<Any, Output>()

    private class Shot(val pic: GlPicture) { var time = 0L; var ready = false; var seen: Any? = null }
    private val free = ArrayDeque<Shot>(); private val line = ArrayDeque<Shot>(); private var made = 0
    private var out: GlPicture? = null

    private var looking = false; private var lastTime = 0L; private var lastSeen: Any? = null
    /** counts for tests */
    @Volatile var came = 0; @Volatile var drawn = 0; @Volatile var skipped = 0; @Volatile var looks = 0

    // ---- the recorder
    private var rec: PlayRecorder? = null; private var recEgl: EGLSurface = EGL14.EGL_NO_SURFACE
    /** camera time -> System.nanoTime(): the camera counts from another moment on some phones */
    private var shift = Long.MIN_VALUE

    private fun ready(): PlayGl {
        gl?.let { return it }
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val v = IntArray(2); check(EGL14.eglInitialize(display, v, 0, v, 1)) { "eglInitialize ${EGL14.eglGetError()}" }
        val c = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
        fun pick(recordable: Boolean) = EGL14.eglChooseConfig(display, intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT) +
            (if (recordable) intArrayOf(EGLExt.EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE) else intArrayOf(EGL14.EGL_NONE)), 0, c, 0, 1, n, 0) && n[0] > 0
        check(pick(true) || pick(false)) { "no EGL config" }
        config = c[0]
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "no EGL context ${EGL14.eglGetError()}" }
        idle = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        current(idle)
        return PlayGl().also { gl = it; scene.open(it) }
    }
    private fun current(s: EGLSurface) { check(EGL14.eglMakeCurrent(display, s, s, context)) { "eglMakeCurrent ${EGL14.eglGetError()}" } }
    private inline fun guarded(block: () -> Unit) { if (closed || broken) return; try { block() } catch (t: Throwable) { broken = true; onError(t) } }

    /** runs on the engine's thread; nothing happens after [close] */
    fun post(block: () -> Unit) { handler.post { guarded { block() } } }

    fun close() {
        handler.post {
            if (closed) return@post
            closed = true
            runCatching { rec?.cancel() }; rec = null
            runCatching { scene.close() }
            runCatching {
                if (gl != null) {
                    current(idle); for (s in free + line) s.pic.release(); out?.release(); gl?.release()
                    for (o in outputs.values) if (o.egl != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, o.egl)
                    if (recEgl != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, recEgl)
                    EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                    EGL14.eglDestroySurface(display, idle); EGL14.eglDestroyContext(display, context); EGL14.eglReleaseThread()
                }
            }
            free.clear(); line.clear(); outputs.clear(); gl = null
            handler.postDelayed({ thread.quitSafely() }, 1500)          // the camera may still have something to say to this thread
        }
    }

    // ---------------------------------------------------------------- in and out

    /** a surface for the camera (or a test) to write its pictures to; the second part must be called when nobody writes any more */
    fun openInput(size: Size): Pair<Surface, () -> Unit>? {
        var r: Pair<Surface, () -> Unit>? = null
        guarded {
            ready(); current(idle)
            val t = IntArray(1); GLES20.glGenTextures(1, t, 0); GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, t[0])
            for ((k, v) in listOf(GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE))
                GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, k, v)
            val st = SurfaceTexture(t[0]); st.setDefaultBufferSize(size.width, size.height)
            val inp = Input(t[0], st, Surface(st)); input = inp; lastSeen = null; lastTime = 0L; shift = Long.MIN_VALUE
            st.setOnFrameAvailableListener({ guarded { picture(inp) } }, handler)
            r = inp.surface to {
                st.setOnFrameAvailableListener(null); inp.surface.release(); st.release()
                if (!closed && gl != null) runCatching { current(idle); GLES20.glDeleteTextures(1, intArrayOf(inp.texture), 0) }
                if (input === inp) input = null
            }
        }
        return r
    }
    fun openOutput(key: Any, surface: Surface, size: Size, matrix: (FloatArray, FloatArray) -> Unit) { outputs[key] = Output(surface, size, matrix) }
    fun closeOutput(key: Any) { val o = outputs.remove(key) ?: return; if (o.egl != EGL14.EGL_NO_SURFACE && !closed) runCatching { current(idle); EGL14.eglDestroySurface(display, o.egl) } }

    /** From now on the pictures that the scene keeps go into [r]. */
    fun record(r: PlayRecorder) = post { stopRecording(); ready(); recEgl = EGL14.eglCreateWindowSurface(display, config, r.surface, intArrayOf(EGL14.EGL_NONE), 0); check(recEgl != EGL14.EGL_NO_SURFACE) { "recorder surface" }; rec = r }
    /** the last picture was given; the recorder finishes its file by itself */
    fun endRecord() = post { stopRecording() }
    private fun stopRecording() {
        val r = rec ?: return; rec = null
        current(idle); if (recEgl != EGL14.EGL_NO_SURFACE) { EGL14.eglDestroySurface(display, recEgl); recEgl = EGL14.EGL_NO_SURFACE }
        r.finish()
    }
    /** a moment of the pictures (their own time) as System.nanoTime() */
    fun clock(time: Long): Long = time + (if (shift == Long.MIN_VALUE) 0L else shift)

    // ---------------------------------------------------------------- one picture

    private val camera = FloatArray(16); private val turned = FloatArray(16)

    private fun picture(inp: Input) {
        val g = ready(); current(idle)
        inp.st.updateTexImage(); inp.st.getTransformMatrix(camera)
        if (inp !== input) return
        val o = outputs.values.lastOrNull() ?: return
        came++; val time = inp.st.timestamp
        if (shift == Long.MIN_VALUE) {
            // which clock does the camera use? The one that says "a moment ago"
            val mono = System.nanoTime() - time; val boot = SystemClock.elapsedRealtimeNanos() - time
            shift = if (mono in 0..1_000_000_000L) 0L else if (boot in 0..1_000_000_000L) System.nanoTime() - SystemClock.elapsedRealtimeNanos() else mono - 50_000_000L
        }
        o.matrix(turned, camera)
        val s = shot() ?: run { skipped++; return }
        s.time = time; s.ready = false; s.seen = null
        g.fromCamera(inp.texture, turned, o.size.width, o.size.height, s.pic)
        line.addLast(s)
        if (!looking) look(s)
        // one picture in, one picture out: the screen stays smooth
        draw(if (line.count { it.ready } > 2) 2 else 1)
    }

    private fun shot(): Shot? {
        free.removeFirstOrNull()?.let { return it }
        if (made < LINE) { made++; return Shot(GlPicture(W, H)) }
        // the line is full, this phone is slower than its camera: the oldest picture goes on with what was seen last
        val head = line.firstOrNull() ?: return null
        if (!head.ready) { head.seen = lastSeen; head.ready = true }
        draw(1); return free.removeFirstOrNull()
    }

    private fun look(s: Shot) {
        val g = gl ?: return; val time = s.time; looking = true; looks++
        var said = false
        scene.look(g, s.pic, time) { r -> handler.post { guarded { if (!said) { said = true; current(idle); found(time, r) } } } }
    }

    @Suppress("UNCHECKED_CAST")
    private fun found(t: Long, now: R?) {
        looking = false
        val t0 = lastTime; val before = lastSeen as R?
        for (x in line) if (!x.ready && x.time <= t) {
            x.seen = if (x.time == t || t0 == 0L || t0 >= x.time) now else scene.between(before, now, (x.time - t0) / (t - t0).toFloat()); x.ready = true
        }
        lastSeen = now; lastTime = t
        line.lastOrNull { !it.ready }?.let { look(it) }
        if (line.size >= LINE - 1) draw(1)
    }

    @Suppress("UNCHECKED_CAST")
    private fun draw(count: Int) {
        val g = gl ?: return
        repeat(count) {
            val x = line.firstOrNull() ?: return
            if (!x.ready) return
            line.removeFirst()
            val o = out ?: GlPicture(W, H).also { out = it }
            scene.draw(g, x.pic, x.seen as R?, x.time, o)
            for ((key, t) in outputs.entries.map { it.key to it.value }) {
                // a surface can disappear at any moment (screen off, camera closed): then this target is left out, nothing else
                if (t.egl == EGL14.EGL_NO_SURFACE) t.egl = try { EGL14.eglCreateWindowSurface(display, config, t.surface, intArrayOf(EGL14.EGL_NONE), 0) ?: EGL14.EGL_NO_SURFACE } catch (e: IllegalArgumentException) { EGL14.EGL_NO_SURFACE }
                var ok = t.egl != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(display, t.egl, t.egl, context)
                if (ok) {
                    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); fit(t.size.width, t.size.height); g.show(o)
                    EGLExt.eglPresentationTimeANDROID(display, t.egl, x.time); ok = EGL14.eglSwapBuffers(display, t.egl)
                }
                if (ok) t.missed = 0 else { current(idle); if (t.missed++ > 120) closeOutput(key) else if (t.egl != EGL14.EGL_NO_SURFACE) { EGL14.eglDestroySurface(display, t.egl); t.egl = EGL14.EGL_NO_SURFACE } }
            }
            current(idle)
            val r = rec
            if (r != null && scene.keep) {
                scene.prepare(g, x.pic, x.seen as R?, x.time)
                if (EGL14.eglMakeCurrent(display, recEgl, recEgl, context)) {
                    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); GLES20.glViewport(0, 0, r.w, r.h)
                    if (!scene.record(g, x.pic, x.seen as R?, x.time, r.w, r.h)) g.show(o)
                    EGLExt.eglPresentationTimeANDROID(display, recEgl, r.picture(clock(x.time))); EGL14.eglSwapBuffers(display, recEgl)
                }
                current(idle)
            }
            drawn++; free.addLast(x)
        }
    }

    /** the whole picture without changing its shape; a screen of another shape gets black bars */
    private fun fit(w: Int, h: Int) {
        val k = minOf(w / W.toFloat(), h / H.toFloat()); val pw = Math.round(W * k).let { if (w - it < 6) w else it }; val ph = Math.round(H * k).let { if (h - it < 6) h else it }
        if (pw != w || ph != h) { GLES20.glViewport(0, 0, w, h); GLES20.glClearColor(0f, 0f, 0f, 1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT) }
        GLES20.glViewport((w - pw) / 2, (h - ph) / 2, pw, ph)
    }

    companion object {
        /** size of the pictures all three features work with */
        const val W = 720; const val H = 1280
        /** pictures that can wait at the same time */
        private const val LINE = 5
    }
}

/** Connects the engine to the camera library: only the screen, the recording is our own. The pictures arrive upright. */
class PlayEffect private constructor(engine: PlayEngine<*>, processor: SurfaceProcessor, onError: (Throwable) -> Unit) :
    CameraEffect(PREVIEW, engine.executor, processor, Consumer { onError(it) }) {
    companion object {
        fun of(engine: PlayEngine<*>, onError: (Throwable) -> Unit): PlayEffect = PlayEffect(engine, object : SurfaceProcessor {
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
