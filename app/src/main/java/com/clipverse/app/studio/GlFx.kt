package com.clipverse.app.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.util.Log
import com.clipverse.app.core.util.CrashReport
import java.nio.ByteBuffer
import java.nio.ByteOrder

/*
 * Runs the app's own GPU effects (assets/fx, assets/anim, assets/trans) on a picture, away from the screen, so the
 * preview and the export of Studio show the same effects as the other editor. One instance belongs to one Renderer.
 */

private const val VERTEX = "attribute vec4 aPosition;\nvarying vec2 vTexSamplingCoord;\nvoid main() {\n" +
        "  gl_Position = vec4(aPosition.x, -aPosition.y, 0.0, 1.0);\n  vTexSamplingCoord = aPosition.xy * 0.5 + 0.5;\n}\n"

class GlFx(private val context: Context) {
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var glContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private val programs = HashMap<String, Int>()     // 0 = did not compile
    private val textures = IntArray(3)                // input, second input, output
    private val buffer = IntArray(1)
    private var outW = 0
    private var outH = 0
    private var flipped: Bitmap? = null
    private var out: Bitmap? = null
    private var bytes: ByteBuffer? = null
    private var broken = false
    private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
        put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0)
    }
    private val draw = Paint(Paint.FILTER_BITMAP_FLAG)

    // what the calling thread had bound (the export draws into the video encoder with its own GL context)
    private var oldDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var oldDraw: EGLSurface = EGL14.EGL_NO_SURFACE
    private var oldRead: EGLSurface = EGL14.EGL_NO_SURFACE
    private var oldContext: EGLContext = EGL14.EGL_NO_CONTEXT

    private fun remember() {
        oldDisplay = EGL14.eglGetCurrentDisplay()
        oldDraw = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
        oldRead = EGL14.eglGetCurrentSurface(EGL14.EGL_READ)
        oldContext = EGL14.eglGetCurrentContext()
    }

    private fun current(): Boolean {
        if (broken) return false
        remember()
        if (display == EGL14.EGL_NO_DISPLAY) {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val version = IntArray(2)
            if (!EGL14.eglInitialize(display, version, 0, version, 1)) return fail("no display")
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            val wanted = intArrayOf(EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_NONE)
            EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, count, 0)
            val config = configs[0] ?: return fail("no config")
            glContext = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            surface = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
            if (!EGL14.eglMakeCurrent(display, surface, surface, glContext)) return fail("no context")
            GLES20.glGenTextures(3, textures, 0)
            for (t in textures) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            }
            GLES20.glGenFramebuffers(1, buffer, 0)
            return true
        }
        return EGL14.eglMakeCurrent(display, surface, surface, glContext) || fail("lost context")
    }

    private fun fail(why: String): Boolean {
        Log.w("StudioGl", why)
        if (display != EGL14.EGL_NO_DISPLAY) detach()
        broken = true
        return false
    }

    /** Gives the thread back exactly what it had before. */
    private fun detach() {
        if (oldContext == EGL14.EGL_NO_CONTEXT) EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        else EGL14.eglMakeCurrent(oldDisplay, oldDraw, oldRead, oldContext)
    }

    private fun asset(path: String) = context.assets.open(path).bufferedReader().use { it.readText() }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] != 0) return shader
        val log = GLES20.glGetShaderInfoLog(shader)
        GLES20.glDeleteShader(shader)
        throw IllegalStateException(log)
    }

    /** kind: "fx", "anim" or "trans". */
    private fun program(kind: String, id: String): Int = programs.getOrPut("$kind/$id") {
        try {
            val source = when (kind) {
                "fx" -> asset("fx/HEAD.glsl") + asset("fx/$id.glsl") + asset("fx/TAIL.glsl")
                "anim" -> asset("anim/HEAD.glsl") + asset("trans/$id.glsl") + asset("anim/TAIL.glsl")
                else -> asset("trans/HEAD.glsl") + asset("trans/$id.glsl") + asset("trans/TAIL.glsl")
            }
            val program = GLES20.glCreateProgram()
            GLES20.glAttachShader(program, compile(GLES20.GL_VERTEX_SHADER, VERTEX))
            GLES20.glAttachShader(program, compile(GLES20.GL_FRAGMENT_SHADER, source))
            GLES20.glBindAttribLocation(program, 0, "aPosition")
            GLES20.glLinkProgram(program)
            val ok = IntArray(1)
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, ok, 0)
            if (ok[0] == 0) throw IllegalStateException(GLES20.glGetProgramInfoLog(program))
            program
        } catch (e: Exception) {
            Log.w("StudioGl", "effect $kind/$id failed: ${e.message}")
            CrashReport.crumb("studio shader FAILED $kind/$id: ${e.message?.take(160)}")
            0
        }
    }

    /** True when the effect can run on this phone. */
    fun works(kind: String, id: String): Boolean {
        if (!current()) return false
        try {
            return program(kind, id) != 0
        } finally {
            detach()
        }
    }

    private fun upload(unit: Int, picture: Bitmap) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures[unit])
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, picture, 0)
    }

    /** The first input goes in bottom-up, the way the video pipeline of the app feeds these shaders. */
    private fun upsideDown(picture: Bitmap): Bitmap {
        var f = flipped
        if (f == null || f.width != picture.width || f.height != picture.height) {
            f = Bitmap.createBitmap(picture.width, picture.height, Bitmap.Config.ARGB_8888)
            flipped = f
        }
        f.eraseColor(Color.BLACK)
        val m = Matrix()
        m.setScale(1f, -1f)
        m.postTranslate(0f, picture.height.toFloat())
        Canvas(f).drawBitmap(picture, m, draw)
        return f
    }

    /** Runs a shader over [picture] (and [next] for a transition). The result is reused by the next call. */
    private fun run(kind: String, id: String, picture: Bitmap, next: Bitmap?, values: Map<String, FloatArray>): Bitmap? {
        if (!current()) return null
        try {
            val program = program(kind, id)
            if (program == 0) return null
            val w = picture.width
            val h = picture.height
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, buffer[0])
            if (w != outW || h != outH) {
                GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures[2])
                GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
                GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, textures[2], 0)
                outW = w
                outH = h
                out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bytes = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
            }
            upload(0, upsideDown(picture))
            if (next != null) upload(1, next)
            GLES20.glViewport(0, 0, w, h)
            GLES20.glUseProgram(program)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uTexSampler"), 0)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uNext"), 1)
            for ((name, v) in values) {
                val at = GLES20.glGetUniformLocation(program, name)
                if (at < 0) continue
                if (v.size == 1) GLES20.glUniform1f(at, v[0]) else GLES20.glUniform2f(at, v[0], v[1])
            }
            quad.position(0)
            GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, quad)
            GLES20.glEnableVertexAttribArray(0)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            val data = bytes ?: return null
            data.position(0)
            GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, data)
            data.position(0)
            val result = out ?: return null
            result.copyPixelsFromBuffer(data)
            return result
        } catch (e: Exception) {
            Log.w("StudioGl", "run $kind/$id: ${e.message}")
            return null
        } finally {
            detach()
        }
    }

    fun effect(id: String, picture: Bitmap, seconds: Float, amount: Float): Bitmap? = run("fx", id, picture, null, mapOf(
        "time" to floatArrayOf(seconds), "amount" to floatArrayOf(amount),
        "ratio" to floatArrayOf(picture.width.toFloat() / picture.height),
        "px" to floatArrayOf(1f / picture.width, 1f / picture.height)))

    /** Clip animation: [closing] = false opens the clip from black, true closes it to black. */
    fun anim(id: String, picture: Bitmap, progress: Float, closing: Boolean): Bitmap? = run("anim", id, picture, null, mapOf(
        "progress" to floatArrayOf(progress), "uDir" to floatArrayOf(if (closing) 1f else 0f),
        "ratio" to floatArrayOf(picture.width.toFloat() / picture.height)))

    fun transition(id: String, from: Bitmap, to: Bitmap, progress: Float): Bitmap? = run("trans", id, from, to, mapOf(
        "progress" to floatArrayOf(progress), "uCover" to floatArrayOf(1f, 1f),
        "ratio" to floatArrayOf(from.width.toFloat() / from.height)))

    fun release() {
        remember()
        if (display != EGL14.EGL_NO_DISPLAY && !broken && EGL14.eglMakeCurrent(display, surface, surface, glContext)) {
            for (p in programs.values) if (p != 0) GLES20.glDeleteProgram(p)
            GLES20.glDeleteTextures(3, textures, 0)
            GLES20.glDeleteFramebuffers(1, buffer, 0)
            detach()
        }
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglDestroySurface(display, surface)
            EGL14.eglDestroyContext(display, glContext)
        }
        // the display itself is shared with the rest of the app: it is not terminated
        display = EGL14.EGL_NO_DISPLAY
        surface = EGL14.EGL_NO_SURFACE
        glContext = EGL14.EGL_NO_CONTEXT
        programs.clear()
        outW = 0
        outH = 0
        out = null
        flipped = null
        bytes = null
    }
}
