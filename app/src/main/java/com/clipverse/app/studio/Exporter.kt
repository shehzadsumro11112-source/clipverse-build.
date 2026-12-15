@file:Suppress("DEPRECATION")

package com.clipverse.app.studio

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.Surface
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder


/** Sends bitmaps to the video encoder's input surface with exact frame times. */
private class EncoderSurface(surface: Surface, private val width: Int, private val height: Int, turned: Boolean) {
    private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val context: android.opengl.EGLContext
    private val window: android.opengl.EGLSurface
    private val program: Int
    private val vertices = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer()

    init {
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "EGL init failed" }
        val attributes = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            0x3142 /* EGL_RECORDABLE_ANDROID */, 1,
            EGL14.EGL_NONE)
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        check(EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0) && count[0] > 0) { "No EGL config" }
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        window = EGL14.eglCreateWindowSurface(display, configs[0], surface, intArrayOf(EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(display, window, window, context)) { "EGL surface failed" }

        program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, shader(GLES20.GL_VERTEX_SHADER,
            "attribute vec2 p; attribute vec2 t; varying vec2 v; void main(){ v = t; gl_Position = vec4(p, 0.0, 1.0); }"))
        GLES20.glAttachShader(program, shader(GLES20.GL_FRAGMENT_SHADER,
            "precision mediump float; varying vec2 v; uniform sampler2D s; void main(){ gl_FragColor = texture2D(s, v); }"))
        GLES20.glLinkProgram(program)
        GLES20.glUseProgram(program)

        // x, y, u, v: the top row of the bitmap goes to the top of the video
        // turned: a tall picture is stored lying on its side, the file tells players to stand it up
        vertices.put(if (turned) floatArrayOf(-1f, -1f, 0f, 0f, 1f, -1f, 0f, 1f, -1f, 1f, 1f, 0f, 1f, 1f, 1f, 1f)
        else floatArrayOf(-1f, -1f, 0f, 1f, 1f, -1f, 1f, 1f, -1f, 1f, 0f, 0f, 1f, 1f, 1f, 0f))
        val texture = IntArray(1)
        GLES20.glGenTextures(1, texture, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    private fun shader(type: Int, code: String): Int {
        val id = GLES20.glCreateShader(type)
        GLES20.glShaderSource(id, code)
        GLES20.glCompileShader(id)
        return id
    }

    fun draw(picture: Bitmap, timeNs: Long) {
        GLES20.glViewport(0, 0, width, height)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, picture, 0)
        val p = GLES20.glGetAttribLocation(program, "p")
        val t = GLES20.glGetAttribLocation(program, "t")
        vertices.position(0)
        GLES20.glVertexAttribPointer(p, 2, GLES20.GL_FLOAT, false, 16, vertices)
        GLES20.glEnableVertexAttribArray(p)
        vertices.position(2)
        GLES20.glVertexAttribPointer(t, 2, GLES20.GL_FLOAT, false, 16, vertices)
        GLES20.glEnableVertexAttribArray(t)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        EGLExt.eglPresentationTimeANDROID(display, window, timeNs)
        EGL14.eglSwapBuffers(display, window)
    }

    fun release() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, window)
        EGL14.eglDestroyContext(display, context)
        EGL14.eglReleaseThread()
    }
}

private class Sample(val data: ByteArray, val timeUs: Long, val flags: Int)

/** Renders the timeline to an H.264 + AAC MP4 and saves it to the gallery. */
class Exporter(
    private val context: Context,
    private val scene: Scene,
    private val width: Int,
    private val height: Int,
    private val onProgress: (Int, String) -> Unit,
    private val onDone: (String?) -> Unit,
    private val from: Float = 0f,
    private val to: Float = scene.length(),
    private val audioOnly: Boolean = false,
    private val keep: File? = null,    // write here instead of the gallery (proxy files, posting)
    private val watermark: Boolean = false,   // free users: "ClipVerse" in the top right corner
    private val FPS: Int = 30,                // Project Settings → Frame rate
    private val preferHevc: Boolean = false   // User Settings › Export: H.265 for smaller files
) : Thread("export") {

    @Volatile var cancelled = false

    /** Size and codec of the finished video, for the "Export complete" message. */
    @Volatile var made = ""
        private set
    private var storedSize = ""

    private val audioSamples = ArrayList<Sample>()
    private var audioFormat: MediaFormat? = null
    private var audioWritten = 0
    private var muxer: MediaMuxer? = null
    private var videoTrack = -1
    private var audioTrackIndex = -1

    override fun run() {
        val file = File(studioCache(context), if (audioOnly) "export.wav" else "export.mp4")
        var error: String? = null
        try {
            onProgress(0, "Preparing audio…")
            for (clip in scene.clips) {
                val asset = scene.assets[clip.assetId] ?: continue
                AudioCache.prepare(context, asset)
            }
            if (audioOnly) writeWav(file)
            else {
                encodeAudio()
                encodeVideo(file)
            }
            if (!cancelled) {
                onProgress(99, "Saving…")
                val name = "ClipVerse_" + stamp()
                if (keep != null) file.copyTo(keep, true)
                else if (audioOnly) saveMedia(context, file, "$name.wav", "audio/wav", AUDIO)
                else saveMedia(context, file, "${name}_${Math.min(width, height)}p.mp4", "video/mp4", VIDEO)
            }
        } catch (e: OutOfMemoryError) {
            error = "Not enough memory. Try 1080p or 720p."
        } catch (e: Exception) {
            error = "Export failed: " + reason(e)
        } finally {
            file.delete()
        }
        onDone(if (cancelled) "Export cancelled" else error)
    }

    private fun drawMark(canvas: Canvas) {
        val size = Math.min(width, height) * 0.045f
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color = 0xD9FFFFFF.toInt()
        paint.textSize = size
        paint.isFakeBoldText = true
        paint.textAlign = android.graphics.Paint.Align.RIGHT
        paint.setShadowLayer(size * 0.15f, 0f, 0f, 0xB0000000.toInt())
        canvas.drawText("ClipVerse", width - size * 0.6f, size * 1.5f, paint)
    }

    private fun encodeAudio() {
        val format = MediaFormat.createAudioFormat("audio/mp4a-latm", SAMPLE_RATE, 2)
        format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        format.setInteger(MediaFormat.KEY_BIT_RATE, 160000)
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        val codec = MediaCodec.createEncoderByType("audio/mp4a-latm")
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val first = Math.round(from.toDouble() * SAMPLE_RATE)
            val total = Math.round(to.toDouble() * SAMPLE_RATE) - first
            val dsp = HashMap<Int, ClipDsp>()
            var done = 0L
            var inputDone = false
            val data = ShortArray(2048)
            val acc = FloatArray(2048)
            val info = MediaCodec.BufferInfo()
            while (!cancelled) {
                if (!inputDone) {
                    val index = codec.dequeueInputBuffer(10000)
                    if (index >= 0) {
                        val buffer = codec.getInputBuffer(index) ?: break
                        buffer.clear()
                        val count = Math.min(1024L, total - done).toInt()
                        val timeUs = done * 1000000L / SAMPLE_RATE
                        if (count <= 0) {
                            codec.queueInputBuffer(index, 0, 0, timeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            mixAudio(scene, AudioCache.lookup(scene), first + done, data, count, acc, dsp)
                            buffer.order(ByteOrder.nativeOrder()).asShortBuffer().put(data, 0, count * 2)
                            codec.queueInputBuffer(index, 0, count * 4, timeUs, 0)
                            done += count
                        }
                    }
                }
                val index = codec.dequeueOutputBuffer(info, 10000)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    audioFormat = codec.outputFormat
                } else if (index >= 0) {
                    val buffer = codec.getOutputBuffer(index)
                    if (buffer != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        val bytes = ByteArray(info.size)
                        buffer.position(info.offset)
                        buffer.get(bytes)
                        audioSamples.add(Sample(bytes, info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv()))
                    }
                    codec.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } finally {
            codec.release()
        }
    }

    private fun writeAudioUpTo(timeUs: Long) {
        val output = muxer ?: return
        if (audioTrackIndex < 0) return
        val info = MediaCodec.BufferInfo()
        while (audioWritten < audioSamples.size && audioSamples[audioWritten].timeUs <= timeUs) {
            val s = audioSamples[audioWritten++]
            info.set(0, s.data.size, s.timeUs, s.flags)
            output.writeSampleData(audioTrackIndex, ByteBuffer.wrap(s.data), info)
        }
    }

    private fun drainVideo(codec: MediaCodec, toEnd: Boolean) {
        val info = MediaCodec.BufferInfo()
        var idle = 0
        while (true) {
            val index = codec.dequeueOutputBuffer(info, if (toEnd) 10000L else 0L)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val output = muxer ?: return
                // the size the encoder really writes
                val written = codec.outputFormat
                val w = written.getInteger(MediaFormat.KEY_WIDTH)
                val h = written.getInteger(MediaFormat.KEY_HEIGHT)
                storedSize = Math.max(w, h).toString() + " x " + Math.min(w, h)
                if (height > width) storedSize = Math.min(w, h).toString() + " x " + Math.max(w, h)
                videoTrack = output.addTrack(written)
                val sound = audioFormat
                if (sound != null && audioSamples.isNotEmpty()) audioTrackIndex = output.addTrack(sound)
                output.start()
            } else if (index >= 0) {
                idle = 0
                val buffer = codec.getOutputBuffer(index)
                if (buffer != null && info.size > 0 && videoTrack >= 0 &&
                    info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    writeAudioUpTo(info.presentationTimeUs)
                    muxer?.writeSampleData(videoTrack, buffer, info)
                }
                codec.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
            } else {
                if (!toEnd) return
                check(++idle < 1000) { "The video encoder stopped responding" }
            }
        }
    }

    private fun reason(e: Throwable): String {
        val text = e.message
        return if (text == null || text.isEmpty()) e.javaClass.simpleName else text
    }

    private fun encodeVideo(file: File) {
        if (cancelled) return
        var failure = ""
        for (attempt in planAttempts(probeEncoders(width, height), width, height, preferHevc)) {
            if (cancelled) return
            muxer = null
            videoTrack = -1
            audioTrackIndex = -1
            audioWritten = 0
            storedSize = ""
            file.delete()
            try {
                encodeWith(attempt, file)
                made = storedSize + (if (attempt.mime == HEVC) "  •  H.265" else "  •  H.264")
                return
            } catch (e: Exception) {
                if (failure.isEmpty()) failure = (attempt.name ?: "default") + ": " + reason(e)
            }
        }
        val advice = if (Math.max(width, height) > 2560) "Choose 2K 1440p or 1080p." else "Choose a smaller size."
        throw IllegalStateException("This phone's video encoder refused " + width + "x" + height + ". " + advice + "\n" +
                failure + "\n\n" + encoderReport())
    }

    private fun encodeWith(attempt: Attempt, file: File) {
        val format = MediaFormat.createVideoFormat(attempt.mime, attempt.width, attempt.height)
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        format.setInteger(MediaFormat.KEY_BIT_RATE, attempt.bitrate)
        format.setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        val name = attempt.name
        val codec = if (name != null) MediaCodec.createByCodecName(name) else MediaCodec.createEncoderByType(attempt.mime)
        var surface: Surface? = null
        var target: EncoderSurface? = null
        val renderer = Renderer(context, Math.max(width, height))
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val input = codec.createInputSurface()
            surface = input
            codec.start()
            val gl = EncoderSurface(input, attempt.width, attempt.height, attempt.turned)
            target = gl
            val output = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = output
            if (attempt.turned) output.setOrientationHint(90)
            val picture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(picture)
            val frame = RectF(0f, 0f, width.toFloat(), height.toFloat())
            val total = Math.max(1, Math.ceil(((to - from) * FPS).toDouble() - 0.001).toInt())
            var shown = -1
            for (n in 0 until total) {
                if (cancelled) break
                renderer.render(canvas, frame, scene, from + n.toFloat() / FPS)
                if (watermark) drawMark(canvas)
                gl.draw(picture, n * 1000000000L / FPS)
                drainVideo(codec, false)
                val percent = n * 98 / total
                if (percent != shown) {
                    shown = percent
                    onProgress(percent, "Rendering frame ${n + 1} of $total")
                }
            }
            if (!cancelled) {
                codec.signalEndOfInputStream()
                drainVideo(codec, true)
                writeAudioUpTo(Long.MAX_VALUE)
                muxer?.stop()
            }
            picture.recycle()
        } finally {
            renderer.release()
            target?.release()
            try {
                codec.release()
            } catch (e: Exception) {
                // already released
            }
            surface?.release()
            try {
                muxer?.release()
            } catch (e: Exception) {
                // muxer was never started
            }
        }
    }

    /** Uncompressed stereo WAV of the timeline sound. */
    private fun writeWav(file: File) {
        val first = Math.round(from.toDouble() * SAMPLE_RATE)
        val total = Math.round(to.toDouble() * SAMPLE_RATE) - first
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray())
        header.putInt((36 + total * 4).toInt())
        header.put("WAVEfmt ".toByteArray())
        header.putInt(16)
        header.putShort(1)
        header.putShort(2)
        header.putInt(SAMPLE_RATE)
        header.putInt(SAMPLE_RATE * 4)
        header.putShort(4)
        header.putShort(16)
        header.put("data".toByteArray())
        header.putInt((total * 4).toInt())
        val data = ShortArray(8192)
        val acc = FloatArray(8192)
        val bytes = ByteBuffer.allocate(16384).order(ByteOrder.LITTLE_ENDIAN)
        val dsp = HashMap<Int, ClipDsp>()
        java.io.FileOutputStream(file).use { out ->
            out.write(header.array())
            var done = 0L
            while (done < total && !cancelled) {
                val count = Math.min(4096L, total - done).toInt()
                mixAudio(scene, AudioCache.lookup(scene), first + done, data, count, acc, dsp)
                bytes.clear()
                bytes.asShortBuffer().put(data, 0, count * 2)
                out.write(bytes.array(), 0, count * 4)
                done += count
                onProgress((done * 98 / total).toInt(), "Mixing audio…")
            }
        }
    }
}

fun stamp(): String = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())

/** Copies [file] into the phone's gallery: Movies, Pictures or Music / ClipVerse. */
fun saveMedia(context: Context, file: File, name: String, mime: String, type: Int) {
    val directory = when (type) {
        VIDEO -> Environment.DIRECTORY_MOVIES
        PHOTO -> Environment.DIRECTORY_PICTURES
        else -> Environment.DIRECTORY_MUSIC
    }
    if (Build.VERSION.SDK_INT >= 29) {
        val collection = when (type) {
            VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            PHOTO -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            else -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        val values = ContentValues()
        values.put("_display_name", name)
        values.put("mime_type", mime)
        values.put("relative_path", "$directory/ClipVerse")
        values.put("is_pending", 1)
        val resolver = context.contentResolver
        val uri: Uri = resolver.insert(collection, values)
            ?: throw IllegalStateException("Gallery refused the file")
        var saved = false
        try {
            val stream = resolver.openOutputStream(uri) ?: throw IllegalStateException("Cannot write to Gallery")
            stream.use { out -> FileInputStream(file).use { it.copyTo(out) } }
            val done = ContentValues()
            done.put("is_pending", 0)
            resolver.update(uri, done, null, null)
            saved = true
        } finally {
            if (!saved) resolver.delete(uri, null, null)
        }
    } else {
        val folder = File(Environment.getExternalStoragePublicDirectory(directory), "ClipVerse")
        folder.mkdirs()
        val out = File(folder, name)
        file.copyTo(out, true)
        MediaScannerConnection.scanFile(context, arrayOf(out.absolutePath), arrayOf(mime), null)
    }
}
