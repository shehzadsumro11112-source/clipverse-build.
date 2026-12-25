package com.clipverse.app.feature.play

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import com.clipverse.app.feature.glam.GlPicture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.min

/** One guest's video while the film is made: any moment of it as an OpenGL texture. */
private class Reel(file: File, handler: Handler) {
    private val ex = MediaExtractor(); private val codec: MediaCodec; private val surface: Surface; private val st: SurfaceTexture; val texture: Int; val matrix = FloatArray(16)
    private val came = Semaphore(0); private val info = MediaCodec.BufferInfo(); private var fed = false; private var ended = false; private var shown = -1L; private var started = false
    init {
        ex.setDataSource(file.path); val tr = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video") == true }; ex.selectTrack(tr); val fm = ex.getTrackFormat(tr)
        val t = IntArray(1); GLES20.glGenTextures(1, t, 0); texture = t[0]; GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        for ((k, v) in listOf(GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE)) GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, k, v)
        st = SurfaceTexture(texture); st.setOnFrameAvailableListener({ came.release() }, handler); surface = Surface(st)
        try { codec = MediaCodec.createDecoderByType(fm.getString(MediaFormat.KEY_MIME)!!) } catch (e: Throwable) { free(); throw e }
        try { codec.configure(fm, surface, null, 0); codec.start(); started = true } catch (e: Throwable) { runCatching { codec.release() }; free(); throw e }
    }
    private fun free() { runCatching { surface.release() }; runCatching { st.release() }; runCatching { ex.release() }; GLES20.glDeleteTextures(1, intArrayOf(texture), 0) }

    /** makes the picture of the moment [ms] the texture's content; false = it is still the same picture */
    fun show(ms: Long): Boolean {
        val us = ms * 1000
        if (shown >= 0 && shown in (us - 34_000)..(us + 20_000)) return false
        if (shown < 0 || us < shown - 20_000 || us > shown + 1_200_000) { ex.seekTo(us, MediaExtractor.SEEK_TO_PREVIOUS_SYNC); if (shown >= 0 || fed) codec.flush(); fed = false; ended = false; shown = -1L }
        var tries = 0
        while (tries++ < 600) {
            if (!fed) { val i = codec.dequeueInputBuffer(0); if (i >= 0) { val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0); if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() } } }
            if (ended) return false
            val o = codec.dequeueOutputBuffer(info, 4000); if (o < 0) continue
            val end = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0; val good = info.size > 0 && (info.presentationTimeUs >= us - 34_000 || end); if (end) ended = true
            came.drainPermits(); codec.releaseOutputBuffer(o, good)
            if (good) { if (!came.tryAcquire(2, TimeUnit.SECONDS)) throw IllegalStateException("no picture from the decoder"); st.updateTexImage(); st.getTransformMatrix(matrix); shown = info.presentationTimeUs; return true }
        }
        throw IllegalStateException("the decoder does not answer")
    }
    fun close() { if (started) runCatching { codec.stop() }; runCatching { codec.release() }; free() }
}

/** Makes the One Roof film out of the guests' videos. Everything happens on the phone. */
object RoofFilm {
    class Guest(val file: File, val info: GuestInfo, val name: String, val place: String)
    private const val FPS = 30
    /** the end card */
    private const val CARD = 2.0f
    /** the largest one that works on this phone is taken */
    internal var sizes = listOf(1080 to 1920, 720 to 1280, 540 to 960)

    suspend fun make(ctx: Context, room: Room, words: String, guests: List<Guest>, mark: Boolean, out: File, onProgress: (Int) -> Unit) {
        require(guests.isNotEmpty()); val single = Executors.newSingleThreadExecutor()
        try {
            withContext(single.asCoroutineDispatcher()) {
                var problem: Throwable? = null
                for ((w, h) in sizes) {
                    try { write(ctx.applicationContext, room, words, guests, mark, out, w, h, { ensureActive() }, onProgress); return@withContext }
                    catch (e: CancellationException) { out.delete(); throw e } catch (e: Throwable) { Log.w("RoofFilm", "$w x $h", e); problem = e; out.delete() }
                }
                throw IllegalStateException("The film could not be made on this phone", problem)
            }
        } finally { single.shutdown() }
    }

    private fun write(ctx: Context, room: Room, words: String, guests: List<Guest>, mark: Boolean, out: File, w: Int, h: Int, alive: () -> Unit, onProgress: (Int) -> Unit) {
        val time = RoofTime(guests.map { it.info }); val total = time.total + CARD; val frames = Math.round(total * FPS)
        // sound first: it needs only a moment
        val voices = guests.map { g -> alive(); runCatching { Pcm.file(g.file) }.getOrDefault(ShortArray(0)) }; val tune = runCatching { Pcm.asset(ctx, "wish/music/${room.tune}.m4a") }.getOrDefault(ShortArray(0)); val sound = Pcm.roof(time, voices, tune); onProgress(3)
        val calls = HandlerThread("roof-frames").apply { start() }; val handler = Handler(calls.looper)
        var enc: MediaCodec? = null; var surface: Surface? = null; var mux: PlayMux? = null; var aac: PlayAac? = null; var egl: Window? = null; var gl: PlayGl? = null; val reels = arrayOfNulls<Reel>(guests.size); val now = arrayOfNulls<GlPicture>(guests.size); val was = arrayOfNulls<GlPicture>(guests.size); var done = false
        try {
            val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply { setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface); setInteger(MediaFormat.KEY_BIT_RATE, if (w >= 1080) 6_000_000 else w * h * 4); setInteger(MediaFormat.KEY_FRAME_RATE, FPS); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1); if (Build.VERSION.SDK_INT >= 29) setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0) }
            val e = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC); enc = e; e.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); val s = e.createInputSurface(); surface = s; val win = Window(s); egl = win; e.start()
            val m = PlayMux(out, 2); mux = m; val a = PlayAac(m, Pcm.RATE, 1); aac = a; val g = PlayGl(); gl = g; val paint = RoofPainter(ctx, g, room, words); val info = MediaCodec.BufferInfo()
            fun drain(end: Boolean) {
                var idle = 0
                while (true) {
                    val i = e.dequeueOutputBuffer(info, if (end) 10_000L else 0L)
                    if (i == MediaCodec.INFO_TRY_AGAIN_LATER) { if (!end || ++idle > 500) return; continue }
                    if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { m.format(0, e.outputFormat); continue }
                    if (i < 0) continue; idle = 0; val b = e.getOutputBuffer(i)
                    if (b != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) { b.position(info.offset); b.limit(info.offset + info.size); m.sample(0, b, info.size, info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) }
                    e.releaseOutputBuffer(i, false); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
            for (i in guests.indices) { now[i] = GlPicture(RoofPainter.PW, RoofPainter.PH); was[i] = GlPicture(RoofPainter.PW, RoofPainter.PH) }
            val gains = guests.map { RoofPainter.gain(it.info, room) }; val tags = guests.map { t -> tag(ctx, t.name, t.place).let { b -> Triple(g.texture(b), b.width.toFloat(), b.height.toFloat()).also { _ -> b.recycle() } } }
            val card = card(ctx, room, guests, mark).let { b -> g.texture(b).also { b.recycle() } }; val logo = if (mark) logo().let { b -> Triple(g.texture(b), b.width.toFloat(), b.height.toFloat()).also { b.recycle() } } else null
            val last = arrayOfNulls<Act>(guests.size); val change = FloatArray(guests.size) { -9f }; var given = 0; var most = guests.size

            for (f in 0 until frames) {
                alive(); val t = f / FPS.toFloat(); val at = min(t, time.total - .04f); val who = time.speaker(at)
                // who speaks first: if the phone cannot open so many videos at once, the others stand still for a moment
                for (i in guests.indices.sortedByDescending { if (it == who) 1 else 0 }) {
                    if (i != who && f > 0 && (f + i) % 2 == 1 && last[i]?.part == 0) continue
                    val d = time.act(i, at); val l = last[i]; if (l != null && (l.part != d.part || d.ms < l.ms - 60)) { copy(g, now[i]!!, was[i]!!); change[i] = t }
                    if (reels[i] == null) {
                        if (reels.count { it != null } >= most) { val out1 = reels.indices.filter { it != who && it != i && reels[it] != null }.randomOrNull(); if (i == who && out1 != null) { reels[out1]!!.close(); reels[out1] = null } else if (l != null) { last[i] = d; continue } else { val any = reels.indices.first { reels[it] != null }; reels[any]!!.close(); reels[any] = null } }
                        try { reels[i] = Reel(guests[i].file, handler) } catch (x: Throwable) {
                            val open = reels.count { it != null }; Log.w("RoofFilm", "only $open videos at once", x); if (open == 0) throw x
                            most = open; val any = reels.indices.last { reels[it] != null && it != who }; reels[any]!!.close(); reels[any] = null; reels[i] = Reel(guests[i].file, handler)
                        }
                    }
                    val r = reels[i]!!; if (r.show(d.ms)) g.fromCamera(r.texture, r.matrix, RoofPainter.PW, RoofPainter.PH, now[i]!!); last[i] = d
                }
                win.current(); val cam = time.cam(at)
                paint.draw(cam, guests.indices.map { i -> val o = (1f - (t - change[i]) / .32f).coerceIn(0f, 1f); RoofPainter.Guest(PersonTex(now[i]!!.tex, RoofPainter.PACK_COLOR, now[i]!!.tex, RoofPainter.PACK_MASK, was[i]!!.tex, o), guests[i].info, time.seats[i], gains[i]) }, t) { GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); GLES20.glViewport(0, 0, w, h) }
                // who is speaking, and from where
                for ((i, tg) in tags.withIndex()) { val b = time.speaks(i); if (b < 0) continue; val x = min(t - b - .15f, b + guests[i].info.say / 1000f + .1f - t); val k = ease(x / .3f); if (k > 0f) g.sticker(tg.first, 720, 1280, 360f - tg.second / 2, 1085f + 26f * (1 - k), 360f + tg.second / 2, 1085f + 26f * (1 - k) + tg.third, k) }
                logo?.let { g.sticker(it.first, 720, 1280, 700f - it.second, 34f, 700f, 34f + it.third, .82f) }
                if (t > time.total - .5f) g.sticker(card, 720, 1280, 0f, 0f, 720f, 1280f, ease((t - time.total + .5f) / .6f))
                win.swap(f * 1_000_000_000L / FPS); drain(false)
                val until = min(sound.size, ((f + 1).toLong() * Pcm.RATE / FPS).toInt()); if (until > given) { a.write(sound, given, until - given); given = until } else if (given >= sound.size) { val z = ShortArray(Pcm.RATE / FPS); a.write(z, 0, z.size) }
                if (f % 6 == 0) onProgress(3 + f * 95 / frames)
            }
            a.end(); aac = null; e.signalEndOfInputStream(); drain(true); check(m.pictures >= frames * 9 / 10) { "only ${m.pictures} of $frames" }; done = m.end(); mux = null; check(done) { "mux" }; onProgress(100)
        } finally {
            reels.forEach { runCatching { it?.close() } }; runCatching { now.forEach { it?.release() }; was.forEach { it?.release() }; gl?.release() }; runCatching { aac?.release() }; runCatching { mux?.end() }; runCatching { egl?.close() }; runCatching { enc?.stop() }; runCatching { enc?.release() }; runCatching { surface?.release() }; calls.quitSafely()
        }
    }
    private fun copy(g: PlayGl, a: GlPicture, b: GlPicture) { b.into(); g.show(a) }

    /** the encoder's surface as an OpenGL window */
    private class Window(s: Surface) {
        private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY); private val context: android.opengl.EGLContext; private val window: android.opengl.EGLSurface
        init {
            val v = IntArray(2); check(EGL14.eglInitialize(display, v, 0, v, 1)) { "EGL" }; val c = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
            EGL14.eglChooseConfig(display, intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGLExt.EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE), 0, c, 0, 1, n, 0); check(n[0] > 0) { "no EGL config" }
            context = EGL14.eglCreateContext(display, c[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0); window = EGL14.eglCreateWindowSurface(display, c[0], s, intArrayOf(EGL14.EGL_NONE), 0); current()
        }
        fun current() { check(EGL14.eglMakeCurrent(display, window, window, context)) { "eglMakeCurrent" } }
        fun swap(ns: Long) { EGLExt.eglPresentationTimeANDROID(display, window, ns); check(EGL14.eglSwapBuffers(display, window)) { "eglSwapBuffers" } }
        fun close() { EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT); EGL14.eglDestroySurface(display, window); EGL14.eglDestroyContext(display, context); EGL14.eglReleaseThread() }
    }

    // ---------------------------------------------------------------- small pictures

    private fun ink(size: Float, color: Int, heavy: Boolean = true) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { textSize = size; this.color = color; typeface = Typeface.create(if (heavy) "sans-serif-black" else "sans-serif-medium", if (heavy) Typeface.BOLD else Typeface.NORMAL) }
    /** the name of who speaks, and from where */
    internal fun tag(ctx: Context, name: String, place: String): Bitmap {
        val n = name.trim().ifBlank { "Guest" }.take(22); val c = place.trim().take(24); val a = ink(44f, 0xFFFFFFFF.toInt()); val b = ink(29f, 0xFFFFD98A.toInt(), false); val wa = a.measureText(n); val wb = if (c.isEmpty()) 0f else b.measureText(c); val w = maxOf(wa, wb) + 84f; val h = if (c.isEmpty()) 84 else 118
        val o = Bitmap.createBitmap(w.toInt(), h, Bitmap.Config.ARGB_8888); val k = Canvas(o); val p = Paint(Paint.ANTI_ALIAS_FLAG); p.color = 0x9E0B0616.toInt(); k.drawRoundRect(RectF(0f, 0f, w, h.toFloat()), 34f, 34f, p); a.textAlign = Paint.Align.CENTER; b.textAlign = Paint.Align.CENTER; k.drawText(n, w / 2, 57f, a); if (c.isNotEmpty()) k.drawText(c, w / 2, 97f, b); return o
    }
    private fun logo(): Bitmap { val a = ink(27f, 0xFFFFFFFF.toInt()).apply { setShadowLayer(5f, 0f, 1.5f, 0xAA000000.toInt()) }; val w = a.measureText("ClipVerse") + 12f; val o = Bitmap.createBitmap(w.toInt(), 40, Bitmap.Config.ARGB_8888); Canvas(o).drawText("ClipVerse", 5f, 28f, a); return o }
    internal fun card(ctx: Context, room: Room, guests: List<Guest>, mark: Boolean): Bitmap {
        val o = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888); val c = Canvas(o); val p = Paint(Paint.ANTI_ALIAS_FLAG); p.shader = LinearGradient(0f, 0f, 0f, 1280f, intArrayOf(0xD90B0614.toInt(), 0xB30B0614.toInt(), 0xF20B0614.toInt()), null, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, 720f, 1280f, p); p.shader = null
        fun line(s: String, y: Float, a: Paint, wide: Float = 640f) { a.textAlign = Paint.Align.CENTER; while (a.measureText(s) > wide && a.textSize > 16f) a.textSize *= .95f; c.drawText(s, 360f, y, a) }
        val n = guests.size; val places = guests.map { it.place.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
        line(if (n == 1) "Come and sit with us" else "$n people", 500f, ink(if (n == 1) 62f else 96f, 0xFFFFFFFF.toInt())); if (places.size > 1) line("${places.size} places", 585f, ink(58f, 0xFFFFC93C.toInt())) else if (places.size == 1 && n > 1) line(places[0], 585f, ink(58f, 0xFFFFC93C.toInt()))
        line("One Roof", 720f, Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = RoofArt.font(ctx, room.font); textSize = 110f; color = 0xFFF2C14E.toInt() })
        if (mark) { p.shader = LinearGradient(110f, 0f, 610f, 0f, 0xFFD13FC8.toInt(), 0xFF8B3DF0.toInt(), Shader.TileMode.CLAMP); c.drawRoundRect(RectF(120f, 850f, 600f, 940f), 45f, 45f, p); line("Made with ClipVerse", 908f, ink(36f, 0xFFFFFFFF.toInt())); line("Free on Google Play", 990f, ink(29f, 0xFFB9B0CC.toInt(), false)) }
        return o
    }
}
