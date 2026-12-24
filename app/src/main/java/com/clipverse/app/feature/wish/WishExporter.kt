package com.clipverse.app.feature.wish

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Build
import android.view.Surface
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * Writes a wish video as MP4 (H.264 + AAC) on the phone. No server.
 *
 * The frames are drawn by [WishRenderer], the same code as the preview, on one or two threads; this thread hands them to the
 * phone's video encoder through OpenGL (the way Android asks for: every frame carries its own time) and adds the music.
 */
object WishExporter {
    /** sizes to try: some old phones cannot record 720 x 1280 */
    private val SIZES = listOf(720 to 1280, 540 to 960)

    suspend fun make(ctx: Context, input: WishInput, tune: WishTune, out: File, onProgress: (Int) -> Unit) =
        movie(ctx, WishTime.TOTAL, { dir -> tune.asset?.let { a -> File.createTempFile("tune", ".m4a", dir).also { f -> ctx.assets.open(a).use { i -> f.outputStream().use { i.copyTo(it) } } } } }, out, { w -> WishRenderer(ctx.applicationContext, input, w).let { Artist(it::draw, it::release) } }, onProgress)

    /** something that can draw any moment of a video */
    class Artist(val draw: (Canvas, Float) -> Unit, val release: () -> Unit)

    /** [sound] makes the music file (m4a with one AAC track, deleted afterwards) or gives null; [artist] is made once for each drawing thread. */
    suspend fun movie(ctx: Context, seconds: Float, sound: (File) -> File?, out: File, artist: (Int) -> Artist, onProgress: (Int) -> Unit) {
        val single = Executors.newSingleThreadExecutor()
        try {
            withContext(single.asCoroutineDispatcher()) {
                var problem: Throwable? = null
                for ((w, h) in SIZES) {
                    try {
                        write(ctx.applicationContext, seconds, sound, out, w, h, artist, { ensureActive() }, onProgress)
                        return@withContext
                    } catch (e: kotlinx.coroutines.CancellationException) { out.delete(); throw e } catch (e: Throwable) { problem = e; out.delete() }
                }
                throw IllegalStateException("The video could not be made on this phone", problem)
            }
        } finally { single.shutdown() }
    }

    private fun write(ctx: Context, seconds: Float, sound: (File) -> File?, out: File, w: Int, h: Int, artist: (Int) -> Artist, alive: () -> Unit, onProgress: (Int) -> Unit) {
        val total = Math.round(seconds * WishTime.FPS)
        val workers = workers(ctx)
        val pool: ExecutorService = Executors.newFixedThreadPool(workers)
        var enc: MediaCodec? = null
        var gl: Gl? = null
        var muxer: MediaMuxer? = null
        var audio: MediaExtractor? = null
        var tmp: File? = null
        var started = false
        var renderers: List<Artist> = emptyList()
        try {
            // every thread has its own renderer: a renderer keeps working memory between the shapes
            renderers = (0 until workers).map { pool.submit(Callable { artist(w) }) }.map { it.get() }
            alive()

            sound(ctx.cacheDir)?.let { f ->
                tmp = f
                audio = MediaExtractor().apply { setDataSource(f.path); selectTrack(0) }
            }

            val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, w * h * 48 / 10)    // 4.4 Mbit/s: glitter and confetti stay sharp, about 6 MB
                setInteger(MediaFormat.KEY_FRAME_RATE, WishTime.FPS)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
                if (Build.VERSION.SDK_INT >= 29) setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
            }
            val e = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC); enc = e
            e.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val g = Gl(e.createInputSurface(), w, h); gl = g
            e.start()
            val mux = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); muxer = mux
            var videoTrack = -1; var audioTrack = -1; var written = 0
            val info = MediaCodec.BufferInfo()

            fun drain(end: Boolean) {
                var idle = 0
                while (true) {
                    val i = e.dequeueOutputBuffer(info, if (end) 10_000L else 0L)
                    if (i == MediaCodec.INFO_TRY_AGAIN_LATER) { if (!end || ++idle > 500) return; continue }
                    if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        videoTrack = mux.addTrack(e.outputFormat)
                        audio?.let { audioTrack = mux.addTrack(it.getTrackFormat(0)) }
                        mux.start(); started = true; continue
                    }
                    if (i < 0) continue
                    val buf = e.getOutputBuffer(i)
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (buf != null && info.size > 0 && started) { buf.position(info.offset); buf.limit(info.offset + info.size); mux.writeSampleData(videoTrack, buf, info); written++ }
                    e.releaseOutputBuffer(i, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }

            // two sets of pictures: while one goes to the encoder, the next one is drawn
            val sets = Array(2) { Array(workers) { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) } }
            val artists = renderers
            fun drawSet(from: Int, set: Array<Bitmap>): List<Future<*>> = (0 until workers).filter { from + it < total }.map { k ->
                pool.submit { artists[k].draw(Canvas(set[k]), (from + k) / WishTime.FPS.toFloat()) }
            }
            var from = 0; var s = 0
            var jobs = drawSet(0, sets[0])
            while (from < total) {
                alive()
                jobs.forEach { it.get() }
                val ready = sets[s]; val at = from; val n = jobs.size
                from += workers; s = 1 - s
                jobs = if (from < total) drawSet(from, sets[s]) else emptyList()
                for (k in 0 until n) { g.frame(ready[k], (at + k) * 1_000_000_000L / WishTime.FPS); drain(false) }
                onProgress((minOf(from, total) * 97 / total).coerceAtMost(97))
            }
            e.signalEndOfInputStream()
            drain(true)
            check(started && written >= total * 9 / 10) { "only $written of $total pictures were written" }

            audio?.let { ex ->
                val end = (seconds * 1_000_000L).toLong()
                val buf = ByteBuffer.allocate(1 shl 18); val ai = MediaCodec.BufferInfo()
                while (true) {
                    val size = ex.readSampleData(buf, 0); val t = ex.sampleTime
                    if (size < 0 || t > end) break
                    ai.set(0, size, maxOf(0L, t), MediaCodec.BUFFER_FLAG_KEY_FRAME)
                    mux.writeSampleData(audioTrack, buf, ai)
                    ex.advance()
                }
            }
            started = false
            mux.stop()
            onProgress(100)
        } finally {
            pool.shutdownNow()
            // after a cancel a picture may still be on its way
            runCatching { pool.awaitTermination(3, java.util.concurrent.TimeUnit.SECONDS) }
            renderers.forEach { runCatching { it.release() } }
            runCatching { gl?.release() }
            runCatching { enc?.stop() }
            runCatching { enc?.release() }
            runCatching { if (started) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { audio?.release() }
            runCatching { tmp?.delete() }
        }
    }

    /** two drawing threads on phones that have the room for it */
    private fun workers(ctx: Context): Int {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val mem = ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
        val small = am?.isLowRamDevice == true || mem.totalMem < 2_600_000_000L || mem.lowMemory
        return if (small || Runtime.getRuntime().availableProcessors() < 4) 1 else 2
    }

    /** The encoder's surface as an OpenGL window: a bitmap goes in, with its time. */
    private class Gl(private val surface: Surface, w: Int, h: Int) {
        private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        private val context: android.opengl.EGLContext
        private val window: android.opengl.EGLSurface
        private val program: Int
        private val texture: Int
        private val quad = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(floatArrayOf(-1f, -1f, 0f, 1f, 1f, -1f, 1f, 1f, -1f, 1f, 0f, 0f, 1f, 1f, 1f, 0f)); position(0)
        }
        private var first = true

        init {
            val v = IntArray(2)
            check(EGL14.eglInitialize(display, v, 0, v, 1)) { "EGL" }
            val conf = arrayOfNulls<EGLConfig>(1); val num = IntArray(1)
            EGL14.eglChooseConfig(display, intArrayOf(
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE), 0, conf, 0, 1, num, 0)
            check(num[0] > 0) { "no EGL config" }
            context = EGL14.eglCreateContext(display, conf[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            window = EGL14.eglCreateWindowSurface(display, conf[0], surface, intArrayOf(EGL14.EGL_NONE), 0)
            check(EGL14.eglMakeCurrent(display, window, window, context)) { "eglMakeCurrent" }
            program = GLES20.glCreateProgram()
            fun shader(type: Int, src: String) { val s = GLES20.glCreateShader(type); GLES20.glShaderSource(s, src); GLES20.glCompileShader(s); GLES20.glAttachShader(program, s) }
            shader(GLES20.GL_VERTEX_SHADER, "attribute vec4 a; varying vec2 t; void main() { gl_Position = vec4(a.xy, 0.0, 1.0); t = a.zw; }")
            shader(GLES20.GL_FRAGMENT_SHADER, "precision mediump float; varying vec2 t; uniform sampler2D s; void main() { gl_FragColor = vec4(texture2D(s, t).rgb, 1.0); }")
            GLES20.glLinkProgram(program)
            val ok = IntArray(1); GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, ok, 0); check(ok[0] == GLES20.GL_TRUE) { "shader" }
            GLES20.glUseProgram(program)
            val id = IntArray(1); GLES20.glGenTextures(1, id, 0); texture = id[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            for ((k, p) in listOf(GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE))
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, k, p)
            val a = GLES20.glGetAttribLocation(program, "a")
            GLES20.glEnableVertexAttribArray(a); GLES20.glVertexAttribPointer(a, 4, GLES20.GL_FLOAT, false, 16, quad)
            GLES20.glViewport(0, 0, w, h)
        }

        fun frame(b: Bitmap, timeNs: Long) {
            if (first) { GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0); first = false } else GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, b)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            EGLExt.eglPresentationTimeANDROID(display, window, timeNs)
            check(EGL14.eglSwapBuffers(display, window)) { "eglSwapBuffers" }
        }

        fun release() {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, window); EGL14.eglDestroyContext(display, context)
            EGL14.eglReleaseThread()
            surface.release()
        }

        companion object { const val EGL_RECORDABLE_ANDROID = 0x3142 }
    }
}
