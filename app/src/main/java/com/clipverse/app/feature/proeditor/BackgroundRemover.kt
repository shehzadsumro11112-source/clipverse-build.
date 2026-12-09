package com.clipverse.app.feature.proeditor

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.view.Surface
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max

/**
 * Background Remove (real, on the phone, no server): Google ML Kit "selfie segmentation" finds the person in every frame,
 * everything else is replaced and the result is written as a NEW video clip (H.264) with the original sound copied over.
 * An MP4 cannot hold transparency, so the background becomes blur, black, white or green (green = key it out with Chroma
 * on an Overlay to place the person on another video).
 * It works on people (the model is made for selfies / people). Clips up to [MAX_SEC] seconds.
 */
object BackgroundRemover {
    const val MAX_SEC = 20
    private const val FPS = 20
    private const val MAX_SIDE = 1280
    private const val GREEN = 0xFF00B140.toInt()

    val modeNames = listOf("Blur", "Black", "White", "Green screen")

    /** Returns true when the new clip has sound. [onProgress] gets 0..100. */
    suspend fun make(
        ctx: Context, uri: Uri, startMs: Long, endMs: Long, mode: Int, out: File, onProgress: (Int) -> Unit
    ): Boolean = withContext(Dispatchers.Default) {
        val retriever = MediaMetadataRetriever()
        val segmenter = Segmentation.getClient(
            SelfieSegmenterOptions.Builder().setDetectorMode(SelfieSegmenterOptions.STREAM_MODE).build()
        )
        var encoder: MediaCodec? = null
        var surface: Surface? = null
        var muxer: MediaMuxer? = null
        var audioEx: MediaExtractor? = null
        var started = false
        try {
            retriever.setDataSource(ctx, uri)
            val total = ((endMs - startMs) * FPS / 1000L).toInt().coerceAtLeast(1)
            fun frameAt(i: Int): Bitmap? =
                retriever.getFrameAtTime(startMs * 1000L + i * 1_000_000L / FPS, MediaMetadataRetriever.OPTION_CLOSEST)

            var last = frameAt(0) ?: throw IllegalStateException("Could not read the video")
            val scale = minOf(1f, MAX_SIDE.toFloat() / max(last.width, last.height))
            val w = max(2, (last.width * scale).toInt() and 1.inv())
            val h = max(2, (last.height * scale).toInt() and 1.inv())

            // the sound of the original clip (copied at the end)
            val aEx = MediaExtractor()
            audioEx = aEx
            aEx.setDataSource(ctx, uri, null)
            val audioTrack = (0 until aEx.trackCount).firstOrNull {
                aEx.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }

            val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, (w * h * 6).coerceIn(2_000_000, 12_000_000))
                setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder = enc
            enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surf = enc.createInputSurface()
            surface = surf
            enc.start()
            val mux = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mux
            var videoDst = -1
            var audioDst = -1
            var written = 0L
            val info = MediaCodec.BufferInfo()

            fun startMuxer() {
                if (started) return
                videoDst = mux.addTrack(enc.outputFormat)
                if (audioTrack != null) {
                    audioDst = runCatching { mux.addTrack(aEx.getTrackFormat(audioTrack)) }.getOrDefault(-1)
                }
                mux.start(); started = true
            }

            // takes what the encoder has finished; the time stamps are our own (frame number / FPS)
            fun drain(end: Boolean) {
                var idle = 0
                while (true) {
                    val i = enc.dequeueOutputBuffer(info, if (end) 10_000L else 0L)
                    if (i == MediaCodec.INFO_TRY_AGAIN_LATER) { if (!end || ++idle > 300) return; continue }
                    if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { startMuxer(); continue }
                    if (i < 0) continue
                    val buf = enc.getOutputBuffer(i)!!
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (info.size > 0 && started) {
                        buf.position(info.offset); buf.limit(info.offset + info.size)
                        info.presentationTimeUs = written * 1_000_000L / FPS
                        written++
                        mux.writeSampleData(videoDst, buf, info)
                    }
                    enc.releaseOutputBuffer(i, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }

            val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val px = IntArray(w * h)
            val bg = IntArray(w * h)
            for (i in 0 until total) {
                ensureActive()
                val src = if (i == 0) last else (frameAt(i) ?: last)
                val frame = if (src.width != w || src.height != h) Bitmap.createScaledBitmap(src, w, h, true) else src
                composite(frame, segmenter, mode, w, h, px, bg, result)
                val c = surf.lockCanvas(null)
                try { c.drawBitmap(result, 0f, 0f, null) } finally { surf.unlockCanvasAndPost(c) }
                if (frame !== src) frame.recycle()
                if (src !== last) { last.recycle(); last = src }
                drain(false)
                onProgress(((i + 1) * 100L / total).toInt())
            }
            enc.signalEndOfInputStream()
            drain(true)
            check(started && written > 0) { "The video could not be written" }

            var hasAudio = false
            if (audioTrack != null && audioDst >= 0) {
                aEx.selectTrack(audioTrack)
                aEx.seekTo(startMs * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                val buf = ByteBuffer.allocate(1 shl 20)
                val ai = MediaCodec.BufferInfo()
                while (true) {
                    val t = aEx.sampleTime
                    if (t < 0 || t > endMs * 1000L) break
                    val size = aEx.readSampleData(buf, 0)
                    if (size < 0) break
                    if (t >= startMs * 1000L) {
                        val flags = if (aEx.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                        ai.set(0, size, t - startMs * 1000L, flags)
                        mux.writeSampleData(audioDst, buf, ai)
                        hasAudio = true
                    }
                    aEx.advance()
                }
            }
            mux.stop(); started = false
            hasAudio
        } finally {
            runCatching { segmenter.close() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { surface?.release() }
            runCatching { if (started) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { audioEx?.release() }
            runCatching { retriever.release() }
        }
    }

    /** Person from [frame] over the chosen background, written into [result]. */
    private fun composite(
        frame: Bitmap, segmenter: com.google.mlkit.vision.segmentation.Segmenter, mode: Int,
        w: Int, h: Int, px: IntArray, bg: IntArray, result: Bitmap
    ) {
        val mask = Tasks.await(segmenter.process(InputImage.fromBitmap(frame, 0)))
        val mb = mask.buffer
        mb.rewind()
        val mw = mask.width
        val mh = mask.height
        frame.getPixels(px, 0, w, 0, 0, w, h)
        when (mode) {
            0 -> {   // blur: tiny copy blown up again
                val small = Bitmap.createScaledBitmap(frame, max(2, w / 16), max(2, h / 16), true)
                val big = Bitmap.createScaledBitmap(small, w, h, true)
                big.getPixels(bg, 0, w, 0, 0, w, h)
                small.recycle(); if (big !== frame) big.recycle()
            }
            1 -> bg.fill(0xFF000000.toInt())
            2 -> bg.fill(0xFFFFFFFF.toInt())
            else -> bg.fill(GREEN)
        }
        for (y in 0 until h) {
            val my = (y * mh / h).coerceAtMost(mh - 1)
            for (x in 0 until w) {
                val mx = (x * mw / w).coerceAtMost(mw - 1)
                val m = mb.get(my * mw + mx)
                val idx = y * w + x
                val a = ((m - 0.35f) / 0.30f).coerceIn(0f, 1f)      // soft edge between "background" and "person"
                if (a >= 0.999f) continue
                if (a <= 0.001f) { px[idx] = bg[idx]; continue }
                val ia = (a * 256f).toInt()
                val s = px[idx]
                val b = bg[idx]
                val r = (((s shr 16) and 255) * ia + ((b shr 16) and 255) * (256 - ia)) shr 8
                val g = (((s shr 8) and 255) * ia + ((b shr 8) and 255) * (256 - ia)) shr 8
                val bl = ((s and 255) * ia + (b and 255) * (256 - ia)) shr 8
                px[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
            }
        }
        result.setPixels(px, 0, w, 0, 0, w, h)
    }
}
