package com.clipverse.app.feature.proeditor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.view.TextureView
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil

/**
 * Draws a transition ON TOP of the preview player, from the pictures [PreviewHeadFrames] read ahead (end of clip 1 + start of
 * clip 2). Used while the preview has no effect pipeline: the player then just plays the clips one after the other (which never
 * freezes at a cut), and this view shows the transition over it. Same shaders as the export, so it looks the same.
 * Transparent (alpha 0) when no transition is on screen.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class TransitionOverlayView(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {
    private val thread = HandlerThread("transition-overlay").apply { start() }
    private val gl = Handler(thread.looper)
    private val main = Handler(context.mainLooper)
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglCtx: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var vw = 1
    private var vh = 1
    private var classic: GlProgram? = null
    private val glProgs = HashMap<Int, GlProgram?>()
    private var texA = 0
    private var texB = 0
    private var keyA = ""
    private var keyB = ""
    private var bw = 1
    private var bh = 1
    private class Req(val kind: Int, val a: Pair<String, ByteArray>, val b: Pair<String, ByteArray>, val p: Float)
    @Volatile private var latest: Req? = null
    @Volatile private var posted = false
    @Volatile private var shown = false
    @Volatile var broken = false; private set

    init {
        isOpaque = false
        // (alpha stays 1: a TextureView with alpha 0 is never drawn, so its surface would never be created.
        //  "Hidden" = the GL surface is cleared to fully transparent.)
        surfaceTextureListener = this
    }

    /** Draw transition [kind] at progress [p] (0..1). Called on the main thread, every frame while a transition is on screen. */
    fun draw(kind: Int, a: Pair<String, ByteArray>, b: Pair<String, ByteArray>, p: Float) {
        if (broken) return
        latest = Req(kind, a, b, p)
        if (!posted) { posted = true; gl.post { posted = false; latest?.let { render(it) } } }
    }

    /** No transition on screen: the player shows through. */
    fun hide() {
        if (!shown) return
        shown = false
        latest = null
        gl.post { clear() }
    }

    private fun clear() {
        if (surface == EGL14.EGL_NO_SURFACE || shown) return
        runCatching {
            GLES20.glViewport(0, 0, vw, vh)
            GLES20.glClearColor(0f, 0f, 0f, 0f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            EGL14.eglSwapBuffers(display, surface)
        }
    }

    fun release() {
        surfaceTextureListener = null
        gl.post { tearDown() }
        thread.quitSafely()
    }

    // ---------------------------------------------------------------- TextureView
    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
        gl.post { setUp(st, width, height) }
    }

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
        gl.post { vw = width.coerceAtLeast(1); vh = height.coerceAtLeast(1) }
    }

    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        gl.post { tearDown(); st.release() }
        return false
    }

    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}

    // ---------------------------------------------------------------- OpenGL (own thread)
    private fun setUp(st: SurfaceTexture, width: Int, height: Int) {
        try {
            vw = width.coerceAtLeast(1); vh = height.coerceAtLeast(1)
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val ver = IntArray(2)
            EGL14.eglInitialize(display, ver, 0, ver, 1)
            val cfgs = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
            EGL14.eglChooseConfig(display, intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_NONE
            ), 0, cfgs, 0, 1, n, 0)
            val cfg = cfgs[0] ?: throw IllegalStateException("no EGL config")
            eglCtx = EGL14.eglCreateContext(display, cfg, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            surface = EGL14.eglCreateWindowSurface(display, cfg, st, intArrayOf(EGL14.EGL_NONE), 0)
            if (!EGL14.eglMakeCurrent(display, surface, surface, eglCtx)) throw IllegalStateException("eglMakeCurrent")
            classic = build(OVERLAP_FRAGMENT)
            val ids = IntArray(2)
            GLES20.glGenTextures(2, ids, 0)
            texA = ids[0]; texB = ids[1]
            for (t in ids) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            }
            keyA = ""; keyB = ""
            clear()
        } catch (e: Throwable) {
            broken = true
            com.clipverse.app.core.util.CrashReport.crumb("transition overlay: GL setup failed ${e.message}")
            main.post { visibility = INVISIBLE }
        }
    }

    private fun build(fragment: String): GlProgram = GlProgram(GL_VERTEX, fragment).also { p ->
        p.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
        p.setFloatsUniform("uTransformationMatrix", GlUtil.create4x4IdentityMatrix())
        p.setFloatsUniform("uTexTransformationMatrix", GlUtil.create4x4IdentityMatrix())
    }

    private fun glProgram(kind: Int): GlProgram? = glProgs.getOrPut(kind) {
        val id = GlTransitions.idOf(kind) ?: return@getOrPut null
        try {
            fun a(n: String) = context.assets.open("trans/$n").bufferedReader().use { it.readText() }
            build(a("HEAD.glsl") + a("$id.glsl") + a("TAIL.glsl"))
        } catch (e: Throwable) {
            com.clipverse.app.core.util.CrashReport.crumb("transition overlay shader FAILED $id: ${e.message?.take(120)}")
            null
        }
    }

    private fun upload(tex: Int, bytes: ByteArray): Bitmap? {
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        return bmp
    }

    private fun render(r: Req) {
        if (surface == EGL14.EGL_NO_SURFACE || broken) return
        try {
            if (r.a.first != keyA) { upload(texA, r.a.second)?.let { it.recycle(); keyA = r.a.first } }
            if (r.b.first != keyB) { upload(texB, r.b.second)?.let { bw = it.width; bh = it.height; it.recycle(); keyB = r.b.first } }
            if (keyA.isEmpty() || keyB.isEmpty()) return
            GLES20.glViewport(0, 0, vw, vh)
            val fa = vw.toFloat() / vh.toFloat()
            val ba = bw.toFloat() / bh.toFloat().coerceAtLeast(1f)
            val cover = if (ba > fa) floatArrayOf(fa / ba, 1f) else floatArrayOf(1f, ba / fa)
            val gp = if (GlTransitions.isGl(r.kind)) glProgram(r.kind) else null
            if (gp != null) {
                gp.use()
                gp.setSamplerTexIdUniform("uTexSampler", texA, 0)
                runCatching { gp.setSamplerTexIdUniform("uNext", texB, 1) }
                runCatching { gp.setFloatUniform("progress", r.p) }
                runCatching { gp.setFloatUniform("ratio", fa) }
                runCatching { gp.setFloatsUniform("uCover", cover) }
                gp.bindAttributesAndUniforms()
            } else {
                val p = classic ?: return
                p.use()
                p.setSamplerTexIdUniform("uTexSampler", texA, 0)
                p.setSamplerTexIdUniform("uNext", texB, 1)
                p.setFloatUniform("uOn", if (r.kind in 1..transitionNames.lastIndex) 1f else 0f)
                p.setFloatUniform("uKind", r.kind.toFloat())
                p.setFloatUniform("uP", r.p)
                p.setFloatsUniform("uCover", cover)
                p.bindAttributesAndUniforms()
            }
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            EGL14.eglSwapBuffers(display, surface)
            shown = true
        } catch (e: Throwable) {
            broken = true
            com.clipverse.app.core.util.CrashReport.crumb("transition overlay: draw failed ${e.message}")
            main.post { visibility = INVISIBLE }
        }
    }

    private fun tearDown() {
        runCatching {
            classic?.delete(); classic = null
            glProgs.values.forEach { runCatching { it?.delete() } }; glProgs.clear()
            if (texA != 0) GLES20.glDeleteTextures(2, intArrayOf(texA, texB), 0)
            texA = 0; texB = 0
        }
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
            if (eglCtx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, eglCtx)
        }
        surface = EGL14.EGL_NO_SURFACE; eglCtx = EGL14.EGL_NO_CONTEXT
        keyA = ""; keyB = ""
    }
}
