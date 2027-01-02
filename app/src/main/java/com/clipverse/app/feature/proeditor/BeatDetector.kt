package com.clipverse.app.feature.proeditor

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Finds the beat of a song on the phone (no server): decodes the first minute of the sound, measures how its
 * loudness jumps, finds the most regular pulse (60-180 BPM) and returns the beat times in ms inside the file.
 */
object BeatDetector {

    fun detect(context: Context, uri: Uri, fromMs: Long, maxMs: Long = 90_000L): List<Long> = runCatching {
        val (rms, hopMs) = loudness(context, uri, fromMs, maxMs) ?: return emptyList()
        if (rms.size < 100) return emptyList()
        // onset strength = how much louder than just before
        val flux = FloatArray(rms.size)
        for (i in 1 until rms.size) flux[i] = max(0f, rms[i] - rms[i - 1])
        // remove the slow average so quiet and loud parts count the same
        val n = flux.size
        val norm = FloatArray(n)
        val w = (500f / hopMs).toInt().coerceAtLeast(4)
        var run = 0f
        for (i in 0 until n) {
            run += flux[i]; if (i >= 2 * w) run -= flux[i - 2 * w]
            val avg = run / minOf(i + 1, 2 * w)
            norm[i] = max(0f, flux[i] - avg)
        }
        val minLag = (60_000f / 180f / hopMs).toInt().coerceAtLeast(2)
        val maxLag = (60_000f / 60f / hopMs).toInt().coerceAtMost(n / 2)
        if (maxLag <= minLag) return emptyList()
        var bestLag = minLag; var best = -1f
        for (lag in minLag..maxLag) {
            var s = 0f
            for (i in 0 until n - lag) s += norm[i] * norm[i + lag]
            // a small push to 80-160 BPM, the usual range of songs
            val bpm = 60_000f / (lag * hopMs)
            val weight = if (bpm in 80f..160f) 1.15f else 1f
            if (s * weight > best) { best = s * weight; bestLag = lag }
        }
        var bestPhase = 0; var bestScore = -1f
        for (ph in 0 until bestLag) {
            var s = 0f; var i = ph
            while (i < n) { s += norm[i]; i += bestLag }
            if (s > bestScore) { bestScore = s; bestPhase = ph }
        }
        val out = ArrayList<Long>()
        var i = bestPhase
        while (i < n) { out += fromMs + (i * hopMs).toLong(); i += bestLag }
        out
    }.getOrDefault(emptyList())

    /** Loudness (RMS) per hop of about 12 ms; returns the values and the hop length in ms. */
    internal fun loudness(context: Context, uri: Uri, fromMs: Long, maxMs: Long): Pair<FloatArray, Float>? {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(context, uri, null)
            var track = -1
            for (i in 0 until ex.trackCount) if (ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; break }
            if (track < 0) return null
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return null
            ex.seekTo(fromMs * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            codec = MediaCodec.createDecoderByType(mime).also { it.configure(fmt, null, null, 0); it.start() }
            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            val hop = (rate * 0.012f).toInt().coerceAtLeast(64)
            var values = FloatArray(4096); var count = 0          // (a film of three hours has almost a million of them)
            var acc = 0.0; var cnt = 0
            val info = MediaCodec.BufferInfo()
            var inDone = false; var outDone = false
            val limitUs = maxMs * 1000L
            val startUs = ex.sampleTime.coerceAtLeast(0L)
            while (!outDone) {
                if (!inDone) {
                    val ii = codec.dequeueInputBuffer(5000)
                    if (ii >= 0) {
                        val buf = codec.getInputBuffer(ii)!!
                        val size = ex.readSampleData(buf, 0)
                        if (size < 0 || ex.sampleTime - startUs > limitUs) {
                            codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true
                        } else { codec.queueInputBuffer(ii, 0, size, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val oi = codec.dequeueOutputBuffer(info, 5000)
                if (oi >= 0) {
                    val ob = codec.getOutputBuffer(oi)!!.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer()
                    val frames = info.size / 2 / ch
                    for (f in 0 until frames) {
                        var m = 0f
                        for (c in 0 until ch) m += abs(ob.get().toInt()).toFloat()
                        val v = m / ch / 32768f
                        acc += v * v; cnt++
                        if (cnt >= hop) { if (count == values.size) values = values.copyOf(count * 2); values[count++] = sqrt(acc / cnt).toFloat(); acc = 0.0; cnt = 0 }
                    }
                    codec.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val nf = codec.outputFormat
                    rate = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE); ch = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                }
            }
            return values.copyOf(count) to (hop * 1000f / rate)
        } finally {
            runCatching { codec?.stop() }; runCatching { codec?.release() }; runCatching { ex.release() }
        }
    }
}
