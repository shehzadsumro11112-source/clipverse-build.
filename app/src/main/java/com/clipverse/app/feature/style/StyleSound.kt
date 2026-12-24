package com.clipverse.app.feature.style

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import com.clipverse.app.feature.wish.WishTime
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Cuts one of our tunes to the length of the video: longer videos repeat the middle part (it is composed so that it fits),
 * and the last second gets quieter. Works on raw sound, so there is no click and no gap where it repeats.
 */
object StyleSound {
    /** the part that repeats: from beat 4 to beat 52 */
    val LOOP_FROM = WishTime.beat(4f); val LOOP_TO = WishTime.beat(52f)
    private const val FADE = 1.3f

    fun cut(ctx: Context, tune: StyleTune, seconds: Float, dir: File): File? {
        val asset = tune.asset ?: return null
        val src = File.createTempFile("bed", ".m4a", dir); val out = File.createTempFile("tune", ".m4a", dir)
        try {
            ctx.assets.open(asset).use { i -> src.outputStream().use { i.copyTo(it) } }
            val (pcm, rate, ch) = decode(src)
            encode(arrange(pcm, rate, ch, seconds), rate, ch, out); return out
        } catch (e: Throwable) { out.delete(); throw e } finally { src.delete() }
    }

    /** where in the tune the music is at second [t] of the video (also used by the preview) */
    fun place(t: Float): Float = if (t < LOOP_TO) t else LOOP_FROM + (t - LOOP_TO) % (LOOP_TO - LOOP_FROM)

    internal fun arrange(pcm: ShortArray, rate: Int, ch: Int, seconds: Float): ShortArray {
        val n = (seconds * rate).toInt(); val out = ShortArray(n * ch); val have = pcm.size / ch
        val a = Math.round(LOOP_FROM * rate); val b = minOf(Math.round(LOOP_TO * rate), have); val fade = (FADE * rate).toInt()
        // where the tune starts again, the old sound goes over into the new one within a quarter of a second: no click
        val mix = minOf((.25f * rate).toInt(), have - b, b - a)
        for (i in 0 until n) {
            val k = if (i < b) -1 else (i - b) % maxOf(1, b - a); val s = if (k < 0) i else a + k; val x = if (k in 0 until mix) k / mix.toFloat() else 1f
            val g = if (i > n - fade) { val y = (n - i) / fade.toFloat(); y * y * (3 - 2 * y) } else 1f
            for (c in 0 until ch) {
                val new = if (s < have) pcm[s * ch + c].toFloat() else 0f
                out[i * ch + c] = ((if (x < 1f) pcm[(b + k) * ch + c] * (1 - x) + new * x else new) * g).toInt().toShort()
            }
        }
        return out
    }

    private fun decode(f: File): Triple<ShortArray, Int, Int> {
        val ex = MediaExtractor(); ex.setDataSource(f.path); ex.selectTrack(0); val fmt = ex.getTrackFormat(0)
        val c = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!); val bytes = ByteArrayOutputStream(6_000_000)
        var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE); var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        try {
            c.configure(fmt, null, null, 0); c.start(); val info = MediaCodec.BufferInfo(); var eos = false; var idle = 0
            while (true) {
                if (!eos) { val i = c.dequeueInputBuffer(5_000); if (i >= 0) { val n = ex.readSampleData(c.getInputBuffer(i)!!, 0); if (n < 0) { c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); eos = true } else { c.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() } } }
                val o = c.dequeueOutputBuffer(info, 5_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { rate = c.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE); ch = c.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }
                if (o >= 0) { idle = 0; val b = c.getOutputBuffer(o)!!; b.position(info.offset); b.limit(info.offset + info.size); val a = ByteArray(info.size); b.get(a); bytes.write(a); c.releaseOutputBuffer(o, false); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break }
                else if (o == MediaCodec.INFO_TRY_AGAIN_LATER && eos && ++idle > 400) break
            }
        } finally { runCatching { c.stop() }; c.release(); ex.release() }
        val b = bytes.toByteArray(); val s = ShortArray(b.size / 2); ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(s); return Triple(s, rate, ch)
    }

    private fun encode(pcm: ShortArray, rate: Int, ch: Int, out: File) {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, ch).apply { setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC); setInteger(MediaFormat.KEY_BIT_RATE, 128_000); setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 shl 14) }
        val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC); val mux = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); var track = -1; var at = 0; var eos = false
        try {
            c.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); c.start(); val info = MediaCodec.BufferInfo(); var idle = 0
            while (true) {
                if (!eos) {
                    val i = c.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val b = c.getInputBuffer(i)!!; b.clear(); val s = b.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer(); val n = minOf(s.remaining(), pcm.size - at) / ch * ch; val time = at / ch * 1_000_000L / rate
                        if (n <= 0) { c.queueInputBuffer(i, 0, 0, time, MediaCodec.BUFFER_FLAG_END_OF_STREAM); eos = true } else { s.put(pcm, at, n); at += n; c.queueInputBuffer(i, 0, n * 2, time, 0) }
                    }
                }
                val o = c.dequeueOutputBuffer(info, 5_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = mux.addTrack(c.outputFormat); mux.start() }
                else if (o >= 0) {
                    idle = 0; val b = c.getOutputBuffer(o)!!
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0 && track >= 0) { b.position(info.offset); b.limit(info.offset + info.size); mux.writeSampleData(track, b, info) }
                    c.releaseOutputBuffer(o, false); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                } else if (eos && ++idle > 400) break
            }
            check(track >= 0) { "no sound" }
        } finally { runCatching { c.stop() }; c.release(); runCatching { if (track >= 0) mux.stop() }; runCatching { mux.release() } }
    }
}
