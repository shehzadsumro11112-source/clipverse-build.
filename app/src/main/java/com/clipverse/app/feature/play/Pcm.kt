package com.clipverse.app.feature.play

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Sound as numbers: 44.1 kHz, one channel. */
object Pcm {
    const val RATE = PlayRecorder.RATE

    fun file(f: File): ShortArray { val ex = MediaExtractor(); return try { ex.setDataSource(f.path); read(ex) } finally { ex.release() } }
    fun asset(ctx: Context, name: String): ShortArray { val ex = MediaExtractor(); return try { ctx.assets.openFd(name).use { ex.setDataSource(it.fileDescriptor, it.startOffset, it.length) }; read(ex) } finally { ex.release() } }

    private fun read(ex: MediaExtractor): ShortArray {
        val tr = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio") == true } ?: return ShortArray(0)
        ex.selectTrack(tr); val fm = ex.getTrackFormat(tr); val c = MediaCodec.createDecoderByType(fm.getString(MediaFormat.KEY_MIME)!!); var rate = fm.getInteger(MediaFormat.KEY_SAMPLE_RATE); var ch = fm.getInteger(MediaFormat.KEY_CHANNEL_COUNT); var float = false
        var out = ShortArray(RATE * 12); var n = 0; val info = MediaCodec.BufferInfo(); var eos = false; var idle = 0
        try {
            c.configure(fm, null, null, 0); c.start()
            while (idle < 400) {
                if (!eos) { val i = c.dequeueInputBuffer(5000); if (i >= 0) { val k = ex.readSampleData(c.getInputBuffer(i)!!, 0); if (k < 0) { c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); eos = true } else { c.queueInputBuffer(i, 0, k, max(0L, ex.sampleTime), 0); ex.advance() } } }
                val o = c.dequeueOutputBuffer(info, 5000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { val g = c.outputFormat; rate = g.getInteger(MediaFormat.KEY_SAMPLE_RATE); ch = g.getInteger(MediaFormat.KEY_CHANNEL_COUNT); float = g.containsKey(MediaFormat.KEY_PCM_ENCODING) && g.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT }
                if (o < 0) { idle++; continue }; idle = 0
                val b = c.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder()); b.position(info.offset); b.limit(info.offset + info.size)
                val frames = info.size / ((if (float) 4 else 2) * ch); if (n + frames > out.size) out = out.copyOf(max(out.size * 2, n + frames))
                if (float) { val s = b.asFloatBuffer(); repeat(frames) { var v = 0f; repeat(ch) { v += s.get() }; out[n++] = (v / ch * 32767f).coerceIn(-32768f, 32767f).toInt().toShort() } } else { val s = b.asShortBuffer(); repeat(frames) { var v = 0; repeat(ch) { v += s.get() }; out[n++] = (v / ch).toShort() } }
                c.releaseOutputBuffer(o, false); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        } finally { runCatching { c.stop() }; c.release() }
        val s = out.copyOf(n); return if (rate == RATE) s else resample(s, rate)
    }
    fun resample(s: ShortArray, rate: Int): ShortArray { val n = (s.size.toLong() * RATE / rate).toInt(); return ShortArray(n) { i -> val p = i.toDouble() * rate / RATE; val k = p.toInt(); val f = (p - k).toFloat(); val a = s[min(k, s.size - 1)]; val b = s[min(k + 1, s.size - 1)]; (a + (b - a) * f).toInt().toShort() } }

    /** how loud somebody speaks: the middle strength of the louder tenths of a second */
    fun loud(s: ShortArray, from: Int, to: Int): Float {
        val step = RATE / 10; val l = ArrayList<Float>(); var i = max(0, from); while (i + step <= min(to, s.size)) { var q = 0.0; for (j in i until i + step) q += s[j].toDouble() * s[j]; l += sqrt(q / step).toFloat(); i += step }
        if (l.isEmpty()) return 0f; l.sortDescending(); return l.take(max(1, l.size / 2)).average().toFloat()
    }

    /**
     * The sound of a One Roof film. Everybody is equally loud, the music steps back while somebody speaks, and at the end all are heard together.
     */
    fun roof(time: RoofTime, voices: List<ShortArray>, music: ShortArray): ShortArray {
        val n = (time.total * RATE).toInt(); val mix = FloatArray(n); val soft = RATE * 40 / 1000
        fun add(v: ShortArray, from: Int, to: Int, at: Int, gain: Float) { val len = min(to, v.size) - from; for (i in 0 until len) { val o = at + i; if (o !in 0 until n) continue; mix[o] += v[from + i] * gain * min(1f, min(i, len - 1 - i) / soft.toFloat()) } }
        val talk = BooleanArray(n / 441 + 2)
        for ((i, v) in voices.withIndex()) {
            val g = time.guests[i]; val a = (g.parts[1] * RATE / 1000).toInt(); val b = (g.parts[2] * RATE / 1000).toInt(); val c = (g.parts[3] * RATE / 1000).toInt(); if (v.isEmpty()) continue
            val s = time.speaks(i); if (s >= 0) { val l = loud(v, a, b); add(v, a, b, (s * RATE).toInt(), if (l < 60f) 1f else (4300f / l).coerceIn(.5f, 7f)); for (k in ((s - .15f) * 100).toInt()..((s + g.say / 1000f + .1f) * 100).toInt()) if (k in talk.indices) talk[k] = true }
            val l = loud(v, b, c); add(v, b, c, (time.finale * RATE).toInt(), if (l < 60f) .6f else (3000f / l).coerceIn(.3f, 3f) / sqrt(max(1f, voices.size / 2f)))
        }
        if (music.size > RATE) {
            // the tune begins again softly when it is over
            val cross = RATE / 2; val loop = music.size - cross; var level = 0f
            for (i in 0 until n) {
                val p = i % loop; var m = music[p].toFloat(); if (i >= loop && p < cross) { val k = p / cross.toFloat(); m = m * k + music[loop + p] * (1 - k) }
                val want = if (talk[i / 441]) .085f else .30f; level += (want - level) * (if (want < level) .00035f else .00006f); mix[i] += m * level * min(1f, (n - i) / (RATE * 1.4f))
            }
        }
        return ShortArray(n) { PlayRecorder.mix(0, mix[it]) }
    }
    /** the loudest number */
    fun peak(s: ShortArray): Int = s.maxOfOrNull { abs(it.toInt()) } ?: 0
}
