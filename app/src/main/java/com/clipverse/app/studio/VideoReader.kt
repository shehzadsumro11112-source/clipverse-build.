package com.clipverse.app.studio

import android.content.Context
import android.graphics.Bitmap
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteBuffer

/** Gives the picture of a video at any time. Fast when the times move forward. */
class VideoReader(context: Context, val uri: String, private val maxSide: Int) {
    private val extractor = MediaExtractor()
    private var codec: MediaCodec? = null
    private var format: MediaFormat? = null
    private var durationUs = 0L
    private var lastUs = -1L
    private var fed = false
    private var gotOutput = false
    private var inputDone = false
    private var outputDone = false
    private var bitmap: Bitmap? = null
    private var pixels = IntArray(0)
    private val planes = YuvPlanes()
    private val info = MediaCodec.BufferInfo()

    /** Degrees the picture must be turned clockwise (phone videos). */
    var rotation = 0
        private set

    init {
        try {
            extractor.setDataSource(context, Uri.parse(uri), null)
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("video/")) {
                    extractor.selectTrack(i)
                    format = f
                    if (f.containsKey(MediaFormat.KEY_DURATION)) durationUs = f.getLong(MediaFormat.KEY_DURATION)
                    if (f.containsKey("rotation-degrees")) rotation = f.getInteger("rotation-degrees")
                    break
                }
            }
            val retriever = android.media.MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, Uri.parse(uri))
                val r = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                if (r != null) rotation = r.toInt()
            } finally {
                retriever.release()
            }
            startCodec()
        } catch (e: Exception) {
            release()
        }
    }

    private fun startCodec() {
        val f = format ?: return
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        val decoder = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME) ?: "video/avc")
        codec = decoder
        decoder.configure(f, null, null, 0)
        decoder.start()
        fed = false
        gotOutput = false
        inputDone = false
        outputDone = false
    }

    private fun seek(us: Long) {
        extractor.seekTo(us, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val decoder = codec
        if (decoder != null && fed) {
            if (gotOutput) {
                decoder.flush()
            } else {
                decoder.release()
                codec = null
                startCodec()
            }
        }
        fed = false
        inputDone = false
        outputDone = false
        lastUs = -1L
    }

    fun frameAt(seconds: Float): Bitmap? {
        if (codec == null) return bitmap
        var us = Math.max(0L, (seconds * 1000000L).toLong())
        if (durationUs > 0) us = Math.min(us, Math.max(0L, durationUs - 50000))
        try {
            if (bitmap == null || lastUs < 0 || us < lastUs - 50000 || us > lastUs + 2000000) {
                seek(us)
            } else if (us <= lastUs + 15000 || outputDone) {
                return bitmap
            }
            decodeUntil(us)
        } catch (e: Exception) {
            release()
        }
        return bitmap
    }

    private fun decodeUntil(us: Long) {
        val decoder = codec ?: return
        var idle = 0
        while (!outputDone && idle < 200) {
            if (!inputDone) {
                val index = decoder.dequeueInputBuffer(0)
                if (index >= 0) {
                    val buffer: ByteBuffer = decoder.getInputBuffer(index) ?: return
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) {
                        decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                    fed = true
                }
            }
            val out = decoder.dequeueOutputBuffer(info, 10000)
            if (out >= 0) {
                idle = 0
                gotOutput = true
                val end = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                if (end) outputDone = true
                val time = info.presentationTimeUs
                val wanted = info.size > 0 &&
                        (end || time >= us - 20000 || (durationUs > 0 && time >= durationUs - 100000))
                if (wanted) {
                    val image = decoder.getOutputImage(out)
                    if (image != null) {
                        convert(image)
                        image.close()
                    }
                    lastUs = time
                }
                decoder.releaseOutputBuffer(out, false)
                if (wanted) return
            } else {
                idle++
            }
        }
    }

    private fun copy(plane: Image.Plane, old: ByteArray): ByteArray {
        val buffer = plane.buffer
        val size = buffer.remaining()
        // a few spare bytes: the last row of a chroma plane can be shorter than the others
        val array = if (old.size >= size + 4) old else ByteArray(size + 4)
        buffer.get(array, 0, size)
        return array
    }

    private fun convert(image: Image) {
        val crop = image.cropRect
        val y = image.planes[0]
        val u = image.planes[1]
        val v = image.planes[2]
        planes.y = copy(y, planes.y)
        planes.u = copy(u, planes.u)
        planes.v = copy(v, planes.v)
        planes.yRow = y.rowStride
        planes.yPixel = y.pixelStride
        planes.uRow = u.rowStride
        planes.uPixel = u.pixelStride
        planes.vRow = v.rowStride
        planes.vPixel = v.pixelStride
        planes.high = if (y.pixelStride == 2) 1 else 0
        val w = crop.width()
        val h = crop.height()
        val scale = Math.min(1f, maxSide.toFloat() / Math.max(w, h))
        val outW = Math.max(2, (w * scale).toInt())
        val outH = Math.max(2, (h * scale).toInt())
        if (pixels.size != outW * outH) pixels = IntArray(outW * outH)
        yuvToArgb(planes, crop.left, crop.top, w, h, outW, outH, pixels, h >= 720)
        val old = bitmap
        val target: Bitmap = if (old != null && old.width == outW && old.height == outH) old
        else Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        bitmap = target
        target.setPixels(pixels, 0, outW, 0, 0, outW, outH)
    }

    fun release() {
        try {
            codec?.release()
        } catch (e: Exception) {
            // already released
        }
        codec = null
        extractor.release()
    }
}
